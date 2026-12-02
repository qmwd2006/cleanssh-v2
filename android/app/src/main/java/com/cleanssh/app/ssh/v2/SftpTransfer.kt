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
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/** Progress notifications and cancellation for SFTP transfers. */
internal object SftpTransfer {
    const val ACTION_CANCEL = "com.cleanssh.app.ssh.v2.SFTP_CANCEL"
    const val EXTRA_ID = "transfer_id"
    private const val CHANNEL = "sftp_transfer"
    private val cancelled = ConcurrentHashMap.newKeySet<String>()
    private val lastUpdate = ConcurrentHashMap<String, Long>()

    fun cancel(id: String) {
        cancelled += id
    }

    fun isCancelled(id: String): Boolean = id in cancelled

    fun start(context: Context, id: String, name: String, upload: Boolean, total: Long) {
        cancelled -= id
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.sftp_transfer_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        progress(context, id, name, upload, 0, total, force = true)
    }

    fun progress(
        context: Context,
        id: String,
        name: String,
        upload: Boolean,
        bytes: Long,
        total: Long,
        force: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val previous = lastUpdate[id] ?: 0L
        if (!force && now - previous < 200L) return
        lastUpdate[id] = now
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(if (upload) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_download)
            .setContentTitle(
                context.getString(if (upload) R.string.sftp_uploading else R.string.sftp_downloading, name),
            )
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, context.getString(R.string.sftp_cancel), cancelIntent(context, id))
        if (total > 0) {
            val percent = ((bytes * 100) / total).toInt().coerceIn(0, 100)
            builder.setProgress(100, percent, false)
            builder.setContentText("$percent%")
        } else {
            builder.setProgress(0, 0, true)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId(id), builder.build())
        }
    }

    fun finish(context: Context, id: String) {
        cancelled -= id
        lastUpdate.remove(id)
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId(id)) }
    }

    fun input(context: Context, id: String, name: String, stream: InputStream, total: Long): InputStream =
        object : FilterInputStream(stream) {
            private var bytes = 0L

            override fun read(): Int {
                checkCancelled()
                val value = super.read()
                if (value >= 0) advance(1)
                return value
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                checkCancelled()
                val count = super.read(buffer, offset, length)
                if (count > 0) advance(count)
                return count
            }

            private fun advance(count: Int) {
                bytes += count
                progress(context, id, name, true, bytes, total)
            }

            private fun checkCancelled() {
                if (isCancelled(id)) throw IOException("cancelled")
            }
        }

    fun output(context: Context, id: String, name: String, stream: OutputStream, total: Long): OutputStream =
        object : FilterOutputStream(stream) {
            private var bytes = 0L

            override fun write(value: Int) {
                checkCancelled()
                out.write(value)
                advance(1)
            }

            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                checkCancelled()
                out.write(buffer, offset, length)
                advance(length)
            }

            private fun advance(count: Int) {
                bytes += count
                progress(context, id, name, false, bytes, total)
            }

            private fun checkCancelled() {
                if (isCancelled(id)) throw IOException("cancelled")
            }
        }

    private fun cancelIntent(context: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            notificationId(id),
            Intent(context, TransferCancelReceiver::class.java)
                .setAction(ACTION_CANCEL)
                .putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun notificationId(id: String): Int = 0x2400 + (id.hashCode() and 0x7fffffff) % 1000
}

class TransferCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == SftpTransfer.ACTION_CANCEL) {
            intent.getStringExtra(SftpTransfer.EXTRA_ID)?.let(SftpTransfer::cancel)
        }
    }
}