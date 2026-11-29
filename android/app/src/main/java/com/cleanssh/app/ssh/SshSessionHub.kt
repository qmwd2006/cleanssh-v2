package com.cleanssh.app.ssh

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import net.schmizz.sshj.connection.channel.direct.Session
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Process-wide owner of the SSH tabs, their chains and native terminals. An Activity may be
 * recreated (theme, locale, process configuration) without closing a shell; [SshSessionService]
 * keeps the process alive while it is in the background.
 */
internal object SshSessionHub {
    interface Listener {
        fun onSessionsChanged()
        fun onTitle(id: Long, title: String)
        fun onOutput(id: Long)
        fun onNotice(text: String)
    }

    data class Entry(val id: Long, val host: SshHost, val title: String, val state: String)

    private class Tab(val id: Long, val host: SshHost) {
        var chain: SshChain? = null
        var session: SshSession? = null
        var title: String = host.name
        var state: String = ""
        var retryAttempt = 0
        var retryRunnable: Runnable? = null
        var everConnected = false
    }

    private val tabs = mutableListOf<Tab>()
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var nextId = 0L
    private var lightTheme = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            post {
                tabs.toList().forEach { tab ->
                    if (tab.chain == null && tab.session?.isRunning != true) {
                        cancelRetry(tab)
                        tab.retryAttempt = 0
                        disconnect(tab)
                        connect(tab)
                    }
                }
            }
        }
    }

    fun start(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        runCatching {
            appContext?.getSystemService(ConnectivityManager::class.java)
                ?.registerDefaultNetworkCallback(networkCallback)
        }
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners += listener
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    fun entries(): List<Entry> = tabs.map { Entry(it.id, it.host, it.title, it.state) }

    fun session(id: Long): SshSession? = tabs.firstOrNull { it.id == id }?.session

    fun setLightTheme(light: Boolean) {
        lightTheme = light
        tabs.forEach { it.session?.setTheme(light) }
    }

    fun open(host: SshHost): Long {
        val tab = Tab(nextId++, host)
        tab.state = text(R.string.ssh_demo_connecting)
        tabs += tab
        sessionsChanged()
        connect(tab)
        return tab.id
    }

    fun close(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        cancelRetry(tab)
        disconnect(tab)
        tabs.remove(tab)
        sessionsChanged()
    }

    fun closeAll() {
        tabs.toList().forEach {
            cancelRetry(it)
            disconnect(it)
        }
        tabs.clear()
        sessionsChanged()
    }

    fun reconnect(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        cancelRetry(tab)
        tab.retryAttempt = 0
        disconnect(tab)
        tab.state = text(R.string.ssh_demo_connecting)
        sessionsChanged()
        connect(tab)
    }

    fun resize(id: Long, cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
        tabs.firstOrNull { it.id == id }?.session?.resize(cols, rows, cellWidth, cellHeight)
    }

    private fun connect(tab: Tab) {
        if (!tabs.contains(tab) || tab.chain != null) return
        val context = appContext ?: return
        tab.state = context.getString(R.string.ssh_demo_connecting)
        sessionsChanged()
        val opened = SshChain(context, tab.host)
        tab.chain = opened
        thread(isDaemon = true, name = "cleanssh-connect") {
            try {
                val shell = opened.connect()
                post { onConnected(tab, opened, shell) }
            } catch (e: Exception) {
                post { onFailed(tab, opened, e) }
            }
        }
    }

    private fun onConnected(tab: Tab, opened: SshChain, shell: Session.Shell) {
        if (!tabs.contains(tab) || tab.chain !== opened) {
            opened.close()
            return
        }
        val handle = VtNative.createStandalone(80, 24, 8, 16)
        if (handle == 0L) {
            onFailed(tab, opened, IllegalStateException(text(R.string.ssh_demo_terminal_failed)))
            return
        }
        VtNative.setTheme(handle, lightTheme)
        val next = SshSession(handle, shell, opened)
        tab.session = next
        tab.everConnected = true
        tab.retryAttempt = 0
        cancelRetry(tab)
        tab.state = text(R.string.ssh_demo_connected)
        sessionsChanged()
        next.startPump(
            onTitle = { title ->
                post {
                    if (!tabs.contains(tab) || tab.session !== next) return@post
                    tab.title = title
                    listeners.forEach { it.onTitle(tab.id, title) }
                }
            },
            onEnd = {
                post {
                    if (!tabs.contains(tab) || tab.session !== next) return@post
                    disconnect(tab)
                    scheduleReconnect(tab)
                }
            },
            onOutput = {
                post {
                    if (tabs.contains(tab)) listeners.forEach { it.onOutput(tab.id) }
                }
            },
        )
        opened.newHostKeys.forEach { listeners.forEach { l -> l.onNotice(text(R.string.ssh_demo_host_key_first, it)) } }
        thread(isDaemon = true, name = "cleanssh-forwards") {
            try {
                opened.startForwards()
                if (tab.host.rules().isNotEmpty()) {
                    post { listeners.forEach { it.onNotice(text(R.string.ssh_demo_forwards_started)) } }
                }
            } catch (e: Exception) {
                post {
                    listeners.forEach {
                        it.onNotice(text(R.string.ssh_demo_failed, e.message ?: e.javaClass.simpleName))
                    }
                }
            }
        }
    }

    private fun onFailed(tab: Tab, opened: SshChain, error: Exception) {
        if (!tabs.contains(tab)) {
            opened.close()
            return
        }
        val message = opened.keyError ?: error.message ?: error.javaClass.simpleName
        tab.state = text(R.string.ssh_demo_failed, message)
        if (tab.chain === opened) tab.chain = null
        opened.close()
        sessionsChanged()
    }

    private fun disconnect(tab: Tab) {
        cancelRetry(tab)
        tab.session?.close()
        tab.session = null
        tab.chain?.close()
        tab.chain = null
    }

    private fun cancelRetry(tab: Tab) {
        tab.retryRunnable?.let(main::removeCallbacks)
        tab.retryRunnable = null
    }

    private fun scheduleReconnect(tab: Tab) {
        if (!tabs.contains(tab) || appContext == null) return
        cancelRetry(tab)
        val delay = (1_000L shl minOf(tab.retryAttempt, 4)).coerceAtMost(30_000L)
        tab.retryAttempt++
        val runnable = Runnable {
            tab.retryRunnable = null
            if (!tabs.contains(tab)) return@Runnable
            if (tab.chain == null && tab.session?.isRunning != true) {
                disconnect(tab)
                connect(tab)
            }
        }
        tab.retryRunnable = runnable
        main.postDelayed(runnable, delay)
        tab.state = text(R.string.ssh_demo_reconnecting, delay / 1_000L)
        sessionsChanged()
    }

    private fun sessionsChanged() {
        listeners.forEach { it.onSessionsChanged() }
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun text(id: Int, value: String): String =
        appContext?.getString(id, value) ?: appContext?.getString(id).orEmpty()

    private fun text(id: Int): String = appContext?.getString(id).orEmpty()
}