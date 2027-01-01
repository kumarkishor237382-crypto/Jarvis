package com.jarvis.assistant.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.JsonParser
import com.jarvis.assistant.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data class Available(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String
    ) : UpdateState()
    data class Downloading(val percent: Int) : UpdateState()
    data class ReadyToInstall(val apkFile: File) : UpdateState()
    data class Error(val message: String) : UpdateState()
}

/**
 * Checks GitHub Releases (latest/download/version.json) for newer APK builds,
 * downloads the APK into cacheDir/updates/, and triggers Android's package installer.
 */
object AppUpdater {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _stateFlow = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val stateFlow: StateFlow<UpdateState> = _stateFlow.asStateFlow()

    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE
    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    suspend fun checkForUpdate(silent: Boolean = false) {
        if (_stateFlow.value is UpdateState.Checking || _stateFlow.value is UpdateState.Downloading) return
        if (!silent) {
            _stateFlow.value = UpdateState.Checking
        }
        val outcome = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(JarvisConstants.UPDATE_VERSION_JSON_URL)
                    .header("Cache-Control", "no-cache")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val hint = when (resp.code) {
                            404 -> "no release published yet (push to GitHub Actions first)"
                            403 -> "repo private or rate limited"
                            else -> "http ${resp.code}"
                        }
                        return@runCatching UpdateState.Error(hint)
                    }
                    val body = resp.body?.string().orEmpty()
                    val obj = JsonParser.parseString(body).asJsonObject
                    val remoteCode = obj.get("versionCode")?.asInt ?: 0
                    val remoteName = obj.get("versionName")?.asString?.ifBlank { "1.0.$remoteCode" }
                        ?: "1.0.$remoteCode"
                    val apkUrl = obj.get("apkUrl")?.asString.orEmpty()
                        .ifBlank { JarvisConstants.UPDATE_APK_FALLBACK_URL }

                    if (remoteCode > BuildConfig.VERSION_CODE && apkUrl.startsWith("https://")) {
                        UpdateState.Available(remoteCode, remoteName, apkUrl)
                    } else {
                        UpdateState.UpToDate
                    }
                }
            }.getOrElse { err ->
                UpdateState.Error(err.message?.take(80) ?: "update check failed")
            }
        }

        if (silent && outcome !is UpdateState.Available) {
            if (outcome is UpdateState.Error) {
                DiagnosticLog.log("UPDATE", "silent check: ${outcome.message}")
            }
            return
        }
        _stateFlow.value = outcome
    }

    suspend fun downloadAndInstall(context: Context, apkUrl: String) {
        val appContext = context.applicationContext
        _stateFlow.value = UpdateState.Downloading(0)

        val resultFile = withContext(Dispatchers.IO) {
            runCatching {
                val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                val targetFile = File(updatesDir, "Jarvis-update.apk")
                if (targetFile.exists()) targetFile.delete()

                val req = Request.Builder().url(apkUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("download failed (http ${resp.code})")
                    }
                    val body = resp.body ?: error("empty apk response")
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastPercent = -1

                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                if (total > 0L) {
                                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPercent) {
                                        lastPercent = pct
                                        _stateFlow.value = UpdateState.Downloading(pct)
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }
                if (!targetFile.exists() || targetFile.length() < 1024L) {
                    error("downloaded apk was invalid")
                }
                targetFile
            }
        }

        resultFile.onSuccess { file ->
            _stateFlow.value = UpdateState.ReadyToInstall(file)
            launchInstaller(appContext, file)
        }.onFailure { err ->
            val msg = err.message?.take(90) ?: "download failed"
            DiagnosticLog.log("UPDATE", msg)
            _stateFlow.value = UpdateState.Error(msg)
        }
    }

    fun launchInstaller(context: Context, apkFile: File) {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(permIntent) }
            return
        }

        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(installIntent) }.onFailure { err ->
            DiagnosticLog.log("UPDATE", "installer failed: ${err.message}")
            _stateFlow.value = UpdateState.Error("could not open installer")
        }
    }

    fun dismiss() {
        if (_stateFlow.value !is UpdateState.Downloading) {
            _stateFlow.value = UpdateState.Idle
        }
    }
}
