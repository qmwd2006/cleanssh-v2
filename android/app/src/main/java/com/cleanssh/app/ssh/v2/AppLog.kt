package com.cleanssh.app.ssh.v2

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small persistent ring log for diagnosing disconnects. Messages are also mirrored to Logcat
 * under the `CleanSSH` tag; credentials must never be passed here.
 */
internal object AppLog {
    private const val MAX_BYTES = 256 * 1024L
    private const val MAX_LINES = 2000
    private const val TAG = "CleanSSH"
    private val format = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val lock = Any()
    private var file: File? = null

    fun init(context: Context) {
        if (file != null) return
        synchronized(lock) {
            file = File(context.applicationContext.filesDir, "cleanssh.log")
            trimIfNeeded()
        }
    }

    fun i(tag: String, message: String) = write(Log.INFO, tag, message, null)
    fun w(tag: String, message: String, error: Throwable? = null) = write(Log.WARN, tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) = write(Log.ERROR, tag, message, error)

    fun read(): List<String> {
        synchronized(lock) {
            return file?.takeIf { it.isFile }?.readLines()?.takeLast(MAX_LINES).orEmpty()
        }
    }

    fun clear() {
        synchronized(lock) {
            file?.writeText("")
        }
    }

    private fun write(level: Int, tag: String, message: String, error: Throwable?) {
        val line = buildString {
            append(format.format(Date()))
            append(' ')
            append(
                when (level) {
                    Log.ERROR -> "E"
                    Log.WARN -> "W"
                    else -> "I"
                },
            )
            append('/')
            append(tag)
            append(": ")
            append(message)
            error?.let {
                append(": ")
                append(it.javaClass.simpleName)
                it.message?.let { text -> append(": ").append(text) }
            }
        }
        Log.println(level, TAG, line)
        if (error != null) Log.println(level, TAG, Log.getStackTraceString(error))
        synchronized(lock) {
            val target = file ?: return
            target.appendText(line + "\n")
            trimIfNeeded()
        }
    }

    private fun trimIfNeeded() {
        val target = file ?: return
        if (!target.isFile || target.length() <= MAX_BYTES) return
        val lines = target.readLines().takeLast(MAX_LINES)
        target.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}