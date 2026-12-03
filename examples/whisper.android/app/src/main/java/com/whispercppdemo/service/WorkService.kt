package com.whispercppdemo.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.whispercppdemo.MainActivity
import com.whispercppdemo.R
import com.whispercppdemo.appGraph
import com.whispercppdemo.data.Kind
import com.whispercppdemo.jobs.JobStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service that keeps the process alive (with an ongoing notification) while a recording is running or
 * files are being transcribed, so work continues with the screen off. It stops itself when everything is idle.
 */
class WorkService : Service() {
    private var loop: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastType = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = appGraph
        if (intent?.action == ACTION_STOP_RECORDING) {
            graph.recorder.stop()
        }
        createChannel()
        updateNotification(force = true)
        if (loop?.isActive != true) {
            loop = graph.scope.launch {
                var idleTicks = 0
                while (isActive) {
                    val busy = graph.recorder.isRecording || graph.jobs.active
                    if (busy) {
                        idleTicks = 0
                        acquireWakeLock()
                    } else {
                        idleTicks++
                        releaseWakeLock()
                        if (idleTicks >= 3) {
                            break
                        }
                    }
                    withContext(Dispatchers.Main) { updateNotification(force = false) }
                    delay(1000)
                }
                withContext(Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        loop?.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "whisperlive:work").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Recording and transcription", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    /**
     * startForeground() is only called when the foreground type changes (microphone <-> data sync); every other update
     * is a plain notify(), because Android 14 restricts starting a microphone service from the background.
     */
    private fun updateNotification(force: Boolean) {
        val type = if (appGraph.recorder.isRecording) 1 else 0
        val notification = buildNotification()
        if (force || type != lastType) {
            lastType = type
            showForeground(notification)
        } else {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun showForeground(notification: Notification) {
        val recording = appGraph.recorder.isRecording
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val type = if (recording) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // The system refused (e.g. started from the background); work continues while the app is visible.
        }
    }

    private fun buildNotification(): Notification {
        val graph = appGraph
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (graph.recorder.isRecording) {
            val label = if (graph.recorder.kind == Kind.MEETING) "Recording meeting" else "Recording voice note"
            builder.setContentTitle(label).setContentText(formatClock(graph.recorder.elapsedMs))
            val stop = PendingIntent.getService(
                this, 1, Intent(this, WorkService::class.java).setAction(ACTION_STOP_RECORDING),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notification), "Stop", stop).build())
        } else {
            val jobs = graph.jobs.jobs
            val running = jobs.firstOrNull { it.status == JobStatus.RUNNING }
            val waiting = jobs.count { it.status == JobStatus.WAITING || it.status == JobStatus.COPYING }
            builder.setContentTitle("Transcribing audio")
            if (running != null) {
                builder.setContentText(running.title + if (waiting > 0) " (+" + waiting + " waiting)" else "")
                if (running.progress >= 0f) {
                    builder.setProgress(100, (running.progress * 100).toInt(), false)
                } else {
                    builder.setProgress(0, 0, true)
                }
            } else {
                builder.setContentText(if (waiting > 0) "$waiting waiting" else "Finishing...")
            }
        }
        return builder.build()
    }

    private fun formatClock(ms: Long): String {
        val total = ms / 1000
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    }

    companion object {
        const val ACTION_STOP_RECORDING = "com.whispercppdemo.STOP_RECORDING"
        private const val CHANNEL_ID = "work"
        private const val NOTIFICATION_ID = 42

        fun ensureRunning(context: Context) {
            try {
                context.startForegroundService(Intent(context, WorkService::class.java))
            } catch (e: Exception) {
                // Not allowed right now (app in the background); queued work still runs while the process is alive.
            }
        }
    }
}
