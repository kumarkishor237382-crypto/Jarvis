package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Streams 24 kHz mono 16-bit PCM audio on an urgent-audio thread with HD media output option,
 * ~80 ms jitter pre-buffering, zero-allocation 10 ms fade-in, and smooth fade-out barge-in.
 */
class PcmPlayer(
    private val hdAudio: Boolean = true,
    private val onLevel: (Float) -> Unit,
    private val onPlaybackStateChanged: (Boolean) -> Unit
) {

    private data class AudioChunk(val generation: Int, val pcm: ByteArray)

    private val generation = AtomicInteger(0)
    private val queue = LinkedBlockingQueue<AudioChunk>()
    private val bufferedBytes = AtomicInteger(0)
    private val turnEndSignaled = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val activelyWriting = AtomicBoolean(false)
    private val lastAudioEndMs = AtomicLong(0L)
    private val trackControlLock = Any()

    // Pre-allocated scratch buffer for zero-allocation 10 ms fade-in scaling.
    private val writeScratch = ByteArray(LEVEL_SLICE_BYTES)
    private var fadeInSamplesRemaining = 0

    private var track: AudioTrack? = null
    private var playThread: Thread? = null

    fun start() {
        if (running.get()) return
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 5)

        val usage = if (hdAudio) {
            AudioAttributes.USAGE_MEDIA
        } else {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        audioTrack.play()
        track = audioTrack
        running.set(true)

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var inTurnPlayback = false
            while (running.get()) {
                val chunk = queue.poll(50, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    if (activelyWriting.getAndSet(false)) {
                        inTurnPlayback = false
                        turnEndSignaled.set(false)
                        lastAudioEndMs.set(System.currentTimeMillis())
                        onLevel(0f)
                        onPlaybackStateChanged(false)
                    }
                    continue
                }
                bufferedBytes.addAndGet(-chunk.pcm.size)
                if (chunk.generation != generation.get()) {
                    inTurnPlayback = false
                    continue
                }

                if (!inTurnPlayback) {
                    // ~80 ms jitter pre-buffer before starting a new response turn.
                    val prebufferDeadline = SystemClock.elapsedRealtime() + PREBUFFER_MAX_WAIT_MS
                    val firstChunkGen = chunk.generation
                    while (running.get() &&
                        firstChunkGen == generation.get() &&
                        !turnEndSignaled.get() &&
                        (bufferedBytes.get() + chunk.pcm.size) < PREBUFFER_BYTES &&
                        SystemClock.elapsedRealtime() < prebufferDeadline
                    ) {
                        Thread.sleep(8)
                    }
                    if (!running.get() || firstChunkGen != generation.get()) {
                        continue
                    }
                    inTurnPlayback = true
                    fadeInSamplesRemaining = FADE_SAMPLES
                }

                if (!activelyWriting.getAndSet(true)) {
                    onPlaybackStateChanged(true)
                }
                writeChunk(audioTrack, chunk)
            }
            onLevel(0f)
            onPlaybackStateChanged(false)
        }, "JarvisPcmPlayer")
        playThread = thread
        thread.start()
    }

    fun enqueue(pcmBytes: ByteArray) {
        if (!running.get() || pcmBytes.isEmpty()) return
        turnEndSignaled.set(false)
        bufferedBytes.addAndGet(pcmBytes.size)
        queue.offer(AudioChunk(generation.get(), pcmBytes))
    }

    /**
     * Signals that the current response turn finished sending audio so short replies skip
     * waiting for the full 80 ms jitter pre-buffer.
     */
    fun markTurnComplete() {
        turnEndSignaled.set(true)
    }

    /**
     * Immediately interrupts playback on barge-in with a quick 10 ms volume fade-out ramp
     * before pause() + flush() + play() to eliminate speaker pops.
     */
    fun interrupt() {
        val wasActive = activelyWriting.get()
        generation.incrementAndGet()
        queue.clear()
        bufferedBytes.set(0)
        turnEndSignaled.set(false)

        synchronized(trackControlLock) {
            val t = track
            if (t != null && t.state == AudioTrack.STATE_INITIALIZED) {
                runCatching {
                    if (wasActive) {
                        // Thread-safe 10 ms linear fade-out ramp without concurrent write() calls.
                        t.setVolume(0.75f)
                        Thread.sleep(2)
                        t.setVolume(0.50f)
                        Thread.sleep(3)
                        t.setVolume(0.25f)
                        Thread.sleep(2)
                        t.setVolume(0.0f)
                        Thread.sleep(3)
                    }
                    t.pause()
                    t.flush()
                    t.setVolume(1.0f)
                    t.play()
                }
            }
        }
        activelyWriting.set(false)
        lastAudioEndMs.set(System.currentTimeMillis())
        onLevel(0f)
        onPlaybackStateChanged(false)
    }

    fun isPlaying(): Boolean = activelyWriting.get() || queue.isNotEmpty()

    fun awaitDrain(timeoutMs: Long = 8_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && running.get()) {
            if (!isPlaying()) return true
            Thread.sleep(40)
        }
        return !isPlaying()
    }

    fun stop() {
        running.set(false)
        generation.incrementAndGet()
        queue.clear()
        bufferedBytes.set(0)
        turnEndSignaled.set(false)
        runCatching { playThread?.join(500) }
        playThread = null
        synchronized(trackControlLock) {
            val t = track
            track = null
            if (t != null) {
                runCatching {
                    t.pause()
                    t.flush()
                    t.stop()
                    t.release()
                }
            }
        }
        activelyWriting.set(false)
        onLevel(0f)
        onPlaybackStateChanged(false)
    }

    private fun writeChunk(audioTrack: AudioTrack, chunk: AudioChunk) {
        var offset = 0
        val data = chunk.pcm
        while (offset < data.size && running.get() && chunk.generation == generation.get()) {
            val sliceLen = minOf(LEVEL_SLICE_BYTES, data.size - offset)
            val srcArray: ByteArray
            val srcOffset: Int

            if (fadeInSamplesRemaining > 0 && sliceLen >= 2) {
                System.arraycopy(data, offset, writeScratch, 0, sliceLen)
                var i = 0
                while (i + 1 < sliceLen && fadeInSamplesRemaining > 0) {
                    val done = FADE_SAMPLES - fadeInSamplesRemaining + 1
                    val gain = done.toFloat() / FADE_SAMPLES.toFloat()
                    val lo = writeScratch[i].toInt() and 0xFF
                    val hi = writeScratch[i + 1].toInt()
                    val sample = (hi shl 8) or lo
                    val scaled = (sample * gain).toInt().coerceIn(-32768, 32767)
                    writeScratch[i] = (scaled and 0xFF).toByte()
                    writeScratch[i + 1] = ((scaled ushr 8) and 0xFF).toByte()
                    fadeInSamplesRemaining--
                    i += 2
                }
                srcArray = writeScratch
                srcOffset = 0
            } else {
                srcArray = data
                srcOffset = offset
            }

            onLevel(computeRmsLevel(srcArray, srcOffset, sliceLen))
            var sliceWritten = 0
            while (sliceWritten < sliceLen && running.get() && chunk.generation == generation.get()) {
                val written = audioTrack.write(
                    srcArray,
                    srcOffset + sliceWritten,
                    sliceLen - sliceWritten,
                    AudioTrack.WRITE_BLOCKING
                )
                if (written <= 0) return
                sliceWritten += written
            }
            offset += sliceWritten
        }
    }

    private fun computeRmsLevel(pcm: ByteArray, offset: Int, length: Int): Float {
        val samples = length / 2
        if (samples <= 0) return 0f
        var sumSq = 0.0
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 3.6f).coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        private const val LEVEL_SLICE_BYTES = 960 // 20 ms @ 24 kHz mono 16-bit
        private const val PREBUFFER_BYTES = 3_840 // ~80 ms @ 24 kHz mono 16-bit
        private const val PREBUFFER_MAX_WAIT_MS = 100L
        private const val FADE_SAMPLES = 240 // 10 ms @ 24 kHz
    }
}
