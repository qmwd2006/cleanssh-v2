package com.cleanssh.app.ssh

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager

/**
 * Owns the SSH hub while it is running and keeps the process at foreground priority in the
 * background/Doze; the activity only binds to render it.
 */
class SshSessionService : Service() {
    companion object {
        @Volatile
        internal var active: SshSessionService? = null
    }

    internal lateinit var hub: SshSessionHub
    private val binder = LocalBinder()
    private lateinit var wakeLock: PowerManager.WakeLock
    private var wifiLock: WifiManager.WifiLock? = null

    inner class LocalBinder : Binder() {
        val service: SshSessionService get() = this@SshSessionService
    }

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        AppLog.i("ssh-service", "onCreate")
        hub = SshSessionHub(this)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cleanssh:ssn")
            .apply {
                setReferenceCounted(false)
                acquire()
            }
        wifiLock = getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "cleanssh:wifi")
            ?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
        AppLog.i("ssh-service", "locks acquired wake=${wakeLock.isHeld} wifi=${wifiLock?.isHeld == true}")
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                getString(R.string.ssh_service_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.ssh_service_channel_description)
                setShowBadge(false)
            },
        )
        active = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AppLog.i("ssh-service", "onStartCommand startId=$startId")
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, SshTerminalActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ssh)
            .setContentTitle(getString(R.string.ssh_demo_app))
            .setContentText(getString(R.string.ssh_service_active))
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onTaskRemoved(rootIntent: Intent?) {
        AppLog.w("ssh-service", "onTaskRemoved: closing all sessions")
        hub.closeAll()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        AppLog.w("ssh-service", "onDestroy")
        if (active === this) active = null
        hub.shutdown()
        if (::wakeLock.isInitialized && wakeLock.isHeld) wakeLock.release()
        wifiLock?.let { if (it.isHeld) it.release() }
        wifiLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "ssh_session"
        const val NOTIFICATION_ID = 1
    }
}