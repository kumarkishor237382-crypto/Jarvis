package com.jarvis.assistant.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jarvis.assistant.tools.BlockedApps
import java.util.ArrayDeque

/**
 * Buffers recent non-sensitive notifications in memory so Jarvis can read and summarize
 * incoming WhatsApp, SMS, and app messages while excluding banking/OTP notifications.
 */
class JarvisNotificationListener : NotificationListenerService() {

    data class NotificationEntry(
        val appName: String,
        val packageName: String,
        val title: String,
        val text: String,
        val timestampMs: Long
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        runCatching {
            activeNotifications?.forEach { recordNotification(it) }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        recordNotification(sbn)
    }

    private fun recordNotification(sbn: StatusBarNotification) {
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return

        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val title = convTitle.ifBlank { rawTitle }

        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val text = bigText.ifBlank { rawText }

        if (title.isBlank() && text.isBlank()) return
        if (sbn.isOngoing && (notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return

        val appName = resolveAppLabel(pkg)
        if (BlockedApps.isSensitiveNotification(pkg, appName, title, text)) return

        val entry = NotificationEntry(
            appName = appName,
            packageName = pkg,
            title = title.take(80),
            text = text.take(280),
            timestampMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        addEntry(entry)
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val pm = applicationContext.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
    }

    companion object {
        private const val MAX_ENTRIES = 30
        private val bufferLock = Any()
        private val recentBuffer = ArrayDeque<NotificationEntry>(MAX_ENTRIES)

        @Volatile
        var isConnected: Boolean = false
            private set

        private fun addEntry(entry: NotificationEntry) {
            synchronized(bufferLock) {
                val last = recentBuffer.peekFirst()
                if (last != null &&
                    last.packageName == entry.packageName &&
                    last.title == entry.title &&
                    last.text == entry.text
                ) {
                    return
                }
                if (recentBuffer.size >= MAX_ENTRIES) {
                    recentBuffer.removeLast()
                }
                recentBuffer.addFirst(entry)
            }
        }

        fun getRecentNotifications(appFilter: String? = null, limit: Int = 12): List<NotificationEntry> {
            val filter = appFilter?.trim()?.lowercase().orEmpty()
            synchronized(bufferLock) {
                val items = if (filter.isEmpty()) {
                    recentBuffer.toList()
                } else {
                    recentBuffer.filter { entry ->
                        entry.appName.lowercase().contains(filter) ||
                            entry.packageName.lowercase().contains(filter) ||
                            entry.title.lowercase().contains(filter)
                    }
                }
                return items.take(limit.coerceIn(1, MAX_ENTRIES))
            }
        }

        fun isEnabled(context: Context): Boolean {
            if (isConnected) return true
            val expected = ComponentName(context, JarvisNotificationListener::class.java).flattenToString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
