package com.cleanssh.app.ssh.v2

import android.os.SystemClock
import net.schmizz.sshj.connection.channel.direct.Session
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * One SSH shell as a [TerminalSession]: reads the channel into the standalone terminal, sends
 * the terminal's replies back, and serializes input and window changes on a writer thread.
 */
internal class SshSession(
    override val tab: Long,
    private val shell: Session.Shell,
    private val chain: SshChain,
    override val backspaceMode: Int = 0,
) : TerminalSession {
    override var view: VtView? = null

    @Volatile
    private var running = true
    override val isRunning: Boolean get() = running

    private val input = shell.inputStream
    private val output = shell.outputStream
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "ssh-writer") }
    private val ended = AtomicBoolean()
    private val closed = AtomicBoolean()
    private var lastTitle: String? = null
    private var lastOutputNotice = 0L

    override fun write(data: ByteArray) {
        if (!running) return
        try {
            writer.execute {
                if (!running) return@execute
                synchronized(output) {
                    output.write(data)
                    output.flush()
                }
            }
        } catch (_: RejectedExecutionException) {
            // Closed meanwhile
        }
    }

    /** Updates the native terminal's light/dark palette without recreating the tab. */
    fun setTheme(light: Boolean) {
        if (tab == 0L) return
        VtNative.setTheme(tab, light)
        view?.invalidate()
    }

    override fun resize(cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
        if (!running || tab == 0L) return
        val replies = VtNative.resize(tab, cols, rows, cellWidth, cellHeight)
        if (replies != null && replies.isNotEmpty()) write(replies)
        try {
            writer.execute {
                if (!running) return@execute
                runCatching { shell.changeWindowDimensions(cols, rows, cellWidth, cellHeight) }
            }
        } catch (_: RejectedExecutionException) {
            // Closed meanwhile
        }
    }

    /** Reads the channel from now on; [onTitle], [onEnd] and [onOutput] run on this thread. */
    fun startPump(onTitle: (String) -> Unit, onEnd: () -> Unit, onOutput: () -> Unit = {}) {
        AppLog.i("ssh-session", "pump start tab=$tab")
        thread(isDaemon = true, name = "ssh-pump") {
            try {
                val buffer = ByteArray(64 * 1024)
                while (running) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    val packet = if (n == buffer.size) buffer.copyOf() else buffer.copyOf(n)
                    val replies = VtNative.feed(tab, packet)
                    if (replies != null && replies.isNotEmpty()) {
                        synchronized(output) {
                            output.write(replies)
                            output.flush()
                        }
                    }
                    val now = SystemClock.uptimeMillis()
                    if (now - lastOutputNotice >= OUTPUT_NOTICE_MS) {
                        lastOutputNotice = now
                        onOutput()
                    }
                    view?.postInvalidateOnAnimation()
                    val title = VtNative.title(tab)
                    if (!title.isNullOrBlank() && title != lastTitle) {
                        lastTitle = title
                        onTitle(title)
                    }
                }
            } catch (e: IOException) {
                AppLog.w("ssh-session", "pump ended tab=$tab", e)
            } finally {
                running = false
                AppLog.i("ssh-session", "pump finished tab=$tab running=$running")
                if (ended.compareAndSet(false, true)) onEnd()
            }
        }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        AppLog.i("ssh-session", "close tab=$tab")
        running = false
        writer.shutdownNow()
        runCatching { shell.close() }
        chain.close()
        VtNative.destroy(tab)
    }

    private companion object {
        const val OUTPUT_NOTICE_MS = 80L
    }
}