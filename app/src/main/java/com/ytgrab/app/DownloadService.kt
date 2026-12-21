package com.ytgrab.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Foreground service that keeps the process alive while downloads are queued/running. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW)
        )
        try {
            startForeground(NOTIF_ID, buildNotification("Starting…", 0, true), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Throwable) {
            // Android refused (a background start). The queue is kept; the user can start it again from the app.
            stopSelf()
            return
        }
        scope.launch {
            DownloadCenter.tasks.collect { list ->
                val active = list.filter { DownloadCenter.isActive(it) }
                val working = active.count { it.state == TaskState.RUNNING }
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val avg = (active.map { it.progress }.average() * 100).toInt()
                    val text = when {
                        working > 0 -> "Downloading · ${active.size} in line"
                        active.all { it.state == TaskState.PAUSED } -> "Paused · ${active.size} item(s)"
                        else -> "Waiting · ${active.size} item(s)"
                    }
                    nm.notify(NOTIF_ID, buildNotification(text, avg, false))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ALL) DownloadCenter.cancelAll()
        return START_NOT_STICKY
    }

    /** Android 15 limits data-sync services to about 6 hours a day: pause what is running and stop cleanly. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        DownloadCenter.tasks.value.filter { DownloadCenter.isActive(it) }.forEach { DownloadCenter.pause(it.id) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancelAll = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("YTGrab")
            .setContentText(text)
            .setProgress(100, progress, indeterminate)
            .addAction(0, "Cancel all", cancelAll)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 1
        const val ACTION_CANCEL_ALL = "com.ytgrab.app.CANCEL_ALL"
    }
}
