package com.cleanssh.app.ssh.v2

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLConnection
import java.util.UUID
import kotlin.concurrent.thread

/** Serves one local file over loopback HTTP with a random path token. */
class HttpShareService : Service() {
    companion object {
        const val EXTRA_PATH = "file_path"
        const val EXTRA_NAME = "file_name"
        const val ACTION_STOP = "com.cleanssh.app.ssh.v2.HTTP_SHARE_STOP"
        private const val CHANNEL = "http_share"
        private const val NOTIFICATION_ID = 0x2201
    }

    private var server: ServerSocket? = null
    private var shared: File? = null
    private var token = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                getString(R.string.http_share_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val path = intent?.getStringExtra(EXTRA_PATH)
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "file"
        if (path.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(
            NOTIFICATION_ID,
            notification(getString(R.string.http_share_active), null),
        )
        thread(isDaemon = true, name = "cleanssh-http-share") {
            try {
                val source = File(path)
                val dir = File(filesDir, "http-share").apply { mkdirs() }
                val target = File(dir, name.replace(Regex("[\\\\/]"), "_"))
                source.copyTo(target, overwrite = true)
                shared = target
                token = UUID.randomUUID().toString().replace("-", "")
                val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
                server = socket
                val url = "http://127.0.0.1:${socket.localPort}/$token/${Uri.encode(target.name)}"
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, notification(getString(R.string.http_share_active), url))
                runCatching {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, url.toUri())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
                serve(socket, target)
            } catch (_: Exception) {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun serve(socket: ServerSocket, file: File) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            thread(isDaemon = true, name = "cleanssh-http-client") {
                client.use { connection ->
                    runCatching {
                        val reader = connection.getInputStream().bufferedReader()
                        val request = reader.readLine().orEmpty()
                        val output = connection.getOutputStream()
                        if (!request.startsWith("GET /$token/")) {
                            output.write(
                                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                    .toByteArray(),
                            )
                            output.flush()
                            return@use
                        }
                        val mime = URLConnection.guessContentTypeFromName(file.name)
                            ?: "application/octet-stream"
                        output.write(
                            (
                                "HTTP/1.1 200 OK\r\nContent-Type: $mime\r\n" +
                                    "Content-Length: ${file.length()}\r\nConnection: close\r\n\r\n"
                                ).toByteArray(),
                        )
                        file.inputStream().use { input -> input.copyTo(output) }
                        output.flush()
                    }
                }
            }
        }
    }

    private fun notification(text: String, url: String?): android.app.Notification {
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, HttpShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(getString(R.string.http_share_active))
            .setContentText(url ?: text)
            .setOngoing(true)
            .addAction(0, getString(R.string.http_share_stop), stop)
        if (url != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this,
                    2,
                    Intent(Intent.ACTION_VIEW, url.toUri()),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        return builder.build()
    }

    override fun onDestroy() {
        runCatching { server?.close() }
        shared?.delete()
        server = null
        shared = null
        super.onDestroy()
    }
}