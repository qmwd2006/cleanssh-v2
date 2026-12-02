package com.cleanssh.app.ssh.v2

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/** Active-forward notifications and stop routing. */
internal object PortForwardNotifications {
    const val ACTION_STOP = "com.cleanssh.app.ssh.v2.PORT_FORWARD_STOP"
    const val EXTRA_ID = "forward_id"
    private const val CHANNEL = "port_forward"

    fun start(context: Context, profile: SshForwardProfile) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.port_forward_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val summary = profile.summary()
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(profile.name.ifBlank { summary })
            .setContentText(summary)
            .setSubText(context.getString(R.string.port_forward_active))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    notificationId(profile.id),
                    Intent(context, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_PAGE, "FORWARDS")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .addAction(0, context.getString(R.string.port_forward_stop), stopIntent(context, profile.id))
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId(profile.id), builder.build())
        }
    }

    fun stop(context: Context, id: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId(id)) }
    }

    private fun stopIntent(context: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            notificationId(id),
            Intent(context, PortForwardCancelReceiver::class.java)
                .setAction(ACTION_STOP)
                .putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun notificationId(id: String): Int = 0x2500 + (id.hashCode() and 0x7fffffff) % 1000
}

internal object PortForwardRegistry {
    private val stops = ConcurrentHashMap<String, () -> Unit>()

    fun register(id: String, stop: () -> Unit) {
        stops[id] = stop
    }

    fun stop(id: String) {
        stops[id]?.invoke()
    }

    fun unregister(id: String) {
        stops.remove(id)
    }
}

class PortForwardCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PortForwardNotifications.ACTION_STOP) {
            intent.getStringExtra(PortForwardNotifications.EXTRA_ID)?.let(PortForwardRegistry::stop)
        }
    }
}