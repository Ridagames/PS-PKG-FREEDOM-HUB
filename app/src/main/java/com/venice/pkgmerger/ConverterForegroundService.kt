package com.venice.pkgmerger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Maintient le processus Android en premier plan pendant une conversion native.
 * Le calcul reste dans le worker existant ; ce service empêche Android de traiter
 * l'application comme un simple écran en arrière-plan.
 */
class ConverterForegroundService : Service() {

    private var operationWakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "PS PKG Freedom Hub — Opération"
                startAsForeground(title, intent.getStringExtra(EXTRA_STAGE) ?: "Préparation…", 0, "")
                runCatching { acquireOperationWakeLock() }
            }
            ACTION_UPDATE -> updateNotification(
                intent.getStringExtra(EXTRA_TITLE) ?: "PS PKG Freedom Hub — Opération",
                intent.getStringExtra(EXTRA_STAGE) ?: "Opération en cours…",
                intent.getIntExtra(EXTRA_PERCENT, 0),
                intent.getStringExtra(EXTRA_DETAILS) ?: ""
            )
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf(startId)
            }
            else -> startAsForeground("PS PKG Freedom Hub — Opération", "Opération en cours…", 0, "")
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(title: String, stage: String, percent: Int, details: String) {
        val notification = buildNotification(title, stage, percent, details)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, stage: String, percent: Int, details: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(title, stage, percent, details))
    }

    private fun buildNotification(title: String, stage: String, percent: Int, details: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val content = if (details.isBlank()) stage else "$stage • $details"
        return builder
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(Notification.BigTextStyle().bigText(content))
            .setSmallIcon(R.drawable.ic_app_logo)
            .setProgress(100, percent.coerceIn(0, 100), percent < 0)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Opérations et transferts",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progression des opérations de fichiers et conversions"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun acquireOperationWakeLock() {
        val current = operationWakeLock
        if (current?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java)
        operationWakeLock = power.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:FileOperation"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseOperationWakeLock() {
        val current = operationWakeLock
        operationWakeLock = null
        if (current?.isHeld == true) runCatching { current.release() }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        releaseOperationWakeLock()
        stopForegroundCompat()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.venice.pkgmerger.action.CONVERTER_START"
        const val ACTION_UPDATE = "com.venice.pkgmerger.action.CONVERTER_UPDATE"
        const val ACTION_STOP = "com.venice.pkgmerger.action.CONVERTER_STOP"

        private const val EXTRA_TITLE = "title"
        private const val EXTRA_STAGE = "stage"
        private const val EXTRA_DETAILS = "details"
        private const val EXTRA_PERCENT = "percent"
        private const val CHANNEL_ID = "file_operations_foreground_channel"
        private const val NOTIFICATION_ID = 103

        fun startOperation(context: Context, title: String, stage: String = "Préparation…") {
            val intent = Intent(context, ConverterForegroundService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_STAGE, stage)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            }
        }

        fun updateOperation(context: Context, title: String, stage: String, percent: Int, details: String) {
            val intent = Intent(context, ConverterForegroundService::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_STAGE, stage)
                .putExtra(EXTRA_PERCENT, percent)
                .putExtra(EXTRA_DETAILS, details)
            runCatching { context.startService(intent) }
        }

        fun finishOperation(context: Context) {
            // stopService is allowed when the app has moved to the background;
            // ACTION_STOP via startService could be rejected on Android 8+.
            runCatching { context.stopService(Intent(context, ConverterForegroundService::class.java)) }
        }

        fun update(context: Context, stage: String, percent: Int) {
            updateOperation(context, "PS PKG Freedom Hub — Conversion", stage, percent, "")
        }
    }
}
