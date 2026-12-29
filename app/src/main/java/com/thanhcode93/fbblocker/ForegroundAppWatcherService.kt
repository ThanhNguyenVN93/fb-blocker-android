package com.thanhcode93.fbblocker

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat

/**
 * Foreground service that polls which app is currently in the foreground (via
 * UsageStatsManager — needs the "Usage access" special permission, granted once in
 * Settings) and, while the "auto on/off Accessibility" feature is enabled in Prefs, turns
 * our own FbAccessibilityService ON at the OS level the instant Facebook or TikTok comes
 * to the front, and OFF the instant the user leaves it for any other app.
 *
 * Polling (rather than a push callback) is used because UsageStatsManager has no
 * "foreground app changed" listener on API 24+; a ~1s poll is a reasonable trade-off
 * between responsiveness and battery use. The low-importance, silent notification below is
 * required by Android for any foreground service.
 */
class ForegroundAppWatcherService : Service() {

    companion object {
        private const val CHANNEL_ID = "fbblocker_watcher"
        private const val NOTIFICATION_ID = 1002
        private const val POLL_INTERVAL_MS = 1000L
        private const val QUERY_WINDOW_MS = 10_000L
    }

    private var pollThread: Thread? = null
    @Volatile private var running = false
    @Volatile private var weEnabledIt = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification("Đang theo dõi app đang mở…"))
        startPolling()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.isAutoToggleEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        pollThread?.interrupt()
        super.onDestroy()
    }

    private fun startPolling() {
        running = true
        val thread = Thread {
            while (running) {
                try {
                    tick()
                } catch (_: Exception) {
                    // Never let a transient error (e.g. a Settings write race) kill the loop.
                }
                try {
                    Thread.sleep(POLL_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }
        thread.isDaemon = true
        thread.start()
        pollThread = thread
    }

    private fun tick() {
        if (!Prefs.isAutoToggleEnabled(this)) {
            stopSelf()
            return
        }
        val fg = currentForegroundPackage()
        val shouldBeOn = fg != null && fg in MonitoredApps.PACKAGES
        if (shouldBeOn && !weEnabledIt) {
            if (AccessibilitySecureSettings.enableOurs(this)) {
                weEnabledIt = true
                DebugLog.log(this, "WATCHER auto-enabled accessibility (fg=$fg)")
            }
        } else if (!shouldBeOn && weEnabledIt) {
            if (AccessibilitySecureSettings.disableOurs(this)) {
                weEnabledIt = false
                DebugLog.log(this, "WATCHER auto-disabled accessibility (fg=$fg)")
            }
        }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun currentForegroundPackage(): String? {
        if (!hasUsageAccess()) return null
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val begin = end - QUERY_WINDOW_MS
        val events = usm.queryEvents(begin, end)
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        var lastTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isForegroundEvent = event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED)
            if (isForegroundEvent && event.timeStamp >= lastTime) {
                lastTime = event.timeStamp
                lastPkg = event.packageName
            }
        }
        return lastPkg
    }

    private fun buildNotification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "Theo dõi app đang mở", NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Cần hiển thị liên tục để tự động bật/tắt Accessibility theo app"
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("FB Blocker")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
    }
}
