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

/**
 * Maintient le processus Android en premier plan pendant une conversion native.
 * Le calcul reste dans le worker existant ; ce service empêche Android de traiter
 * l'application comme un simple écran en arrière-plan.
 */
class ConverterForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startAsForeground("Préparation de la conversion…", 0)
            ACTION_UPDATE -> updateNotification(
                intent.getStringExtra(EXTRA_STAGE) ?: "Conversion en cours…",
                intent.getIntExtra(EXTRA_PERCENT, 0)
            )
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf(startId)
            }
            else -> startAsForeground("Conversion en cours…", 0)
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(stage: String, percent: Int) {
        val notification = buildNotification(stage, percent)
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

    private fun updateNotification(stage: String, percent: Int) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(stage, percent))
    }

    private fun buildNotification(stage: String, percent: Int): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("PS PKG Freedom Hub — Conversion")
            .setContentText(stage)
            .setSmallIcon(R.drawable.ic_app_logo)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Conversion PKG",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progression de la conversion des dumps en PKG"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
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
        stopForegroundCompat()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.venice.pkgmerger.action.CONVERTER_START"
        const val ACTION_UPDATE = "com.venice.pkgmerger.action.CONVERTER_UPDATE"
        const val ACTION_STOP = "com.venice.pkgmerger.action.CONVERTER_STOP"

        private const val EXTRA_STAGE = "stage"
        private const val EXTRA_PERCENT = "percent"
        private const val CHANNEL_ID = "converter_foreground_channel"
        private const val NOTIFICATION_ID = 103

        fun update(context: Context, stage: String, percent: Int) {
            val intent = Intent(context, ConverterForegroundService::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(EXTRA_STAGE, stage)
                .putExtra(EXTRA_PERCENT, percent)
            runCatching { context.startService(intent) }
        }
    }
}
