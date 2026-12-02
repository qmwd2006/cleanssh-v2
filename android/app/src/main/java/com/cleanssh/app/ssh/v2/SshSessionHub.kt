package com.cleanssh.app.ssh.v2

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.core.net.toUri
import net.schmizz.sshj.connection.channel.direct.Session
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Service-owned SSH tabs, chains and native terminals. The Activity only binds and renders them;
 * [SshSessionService] keeps the process alive while it is in the background.
 */
internal class SshSessionHub(context: Context) {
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
        var connectedOnce = false
    }

    private val tabs = mutableListOf<Tab>()
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val main = Handler(Looper.getMainLooper())
    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences("cleanssh_v2_sessions", Context.MODE_PRIVATE)
    private var nextId = 0L
    private var currentId: Long? = null
    private var lightTheme = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            AppLog.i("ssh-hub", "network available")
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

        override fun onLost(network: Network) {
            AppLog.w("ssh-hub", "network lost")
        }

        override fun onUnavailable() {
            AppLog.w("ssh-hub", "network unavailable")
        }
    }

    init {
        runCatching {
            appContext.getSystemService(ConnectivityManager::class.java)
                ?.registerDefaultNetworkCallback(networkCallback)
        }
        restore()
    }

    fun current(): Long? = currentId

    fun setCurrent(id: Long) {
        currentId = id
        save()
    }

    fun shutdown() {
        val empty = tabs.isEmpty()
        tabs.toList().forEach {
            cancelRetry(it)
            disconnect(it)
        }
        tabs.clear()
        currentId = null
        if (empty) {
            prefs.edit(commit = true) {
                remove(SAVED_TABS)
                remove(SAVED_CURRENT)
            }
        }
        runCatching {
            appContext.getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(networkCallback)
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
        tabs.forEach { it.session?.setTheme(themeFor(it.host, light)) }
    }

    private fun themeFor(host: SshHost, appLight: Boolean): Boolean = when (host.themeIndex) {
        0 -> true
        1 -> false
        else -> when (SshSettings.terminalThemeIndex(appContext)) {
            0 -> true
            1 -> false
            else -> appLight
        }
    }

    fun open(host: SshHost): Long {
        SshUsageStore.record(appContext, host.id)
        return add(host, persist = true)
    }

    private fun add(host: SshHost, persist: Boolean): Long {
        val tab = Tab(nextId++, host)
        tab.state = text(R.string.ssh_connecting)
        tabs += tab
        if (persist) save()
        sessionsChanged()
        connect(tab)
        return tab.id
    }

    fun close(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        cancelRetry(tab)
        disconnect(tab)
        tabs.remove(tab)
        if (currentId == id) currentId = null
        if (tabs.isEmpty()) {
            prefs.edit(commit = true) {
                remove(SAVED_TABS)
                remove(SAVED_CURRENT)
            }
        } else {
            save()
        }
        sessionsChanged()
    }

    fun closeHost(hostId: String) {
        tabs.toList().filter { it.host.id == hostId }.forEach { close(it.id) }
    }

    fun closeAll() {
        tabs.toList().forEach {
            cancelRetry(it)
            disconnect(it)
        }
        tabs.clear()
        currentId = null
        prefs.edit(commit = true) {
            remove(SAVED_TABS)
            remove(SAVED_CURRENT)
        }
        sessionsChanged()
    }

    fun reconnect(id: Long) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        cancelRetry(tab)
        tab.retryAttempt = 0
        disconnect(tab)
        tab.state = text(R.string.ssh_connecting)
        sessionsChanged()
        connect(tab)
    }

    fun resize(id: Long, cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
        tabs.firstOrNull { it.id == id }?.session?.resize(cols, rows, cellWidth, cellHeight)
    }

    /** Persists a forward toggle and starts/stops it on any connected tab for that host. */
    fun setForwardEnabled(id: String, enabled: Boolean) {
        val profile = SshForwardStore.load(appContext).firstOrNull { it.id == id } ?: return
        val updated = profile.copy(enabled = enabled)
        SshForwardStore.upsert(appContext, updated)
        val targets = tabs.filter { it.host.id == updated.hostId }
        thread(isDaemon = true, name = "cleanssh-forward-toggle") {
            try {
                val urls = mutableListOf<String>()
                targets.forEach { tab ->
                    tab.chain?.setForwardEnabled(updated)?.let(urls::addAll)
                }
                if (urls.isNotEmpty()) post { urls.forEach(::openBrowser) }
            } catch (e: Exception) {
                post {
                    listeners.forEach {
                        it.onNotice(text(R.string.ssh_failed, e.message ?: e.javaClass.simpleName))
                    }
                }
            }
        }
    }

    private fun openBrowser(url: String) {
        runCatching {
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun connect(tab: Tab) {
        if (!tabs.contains(tab) || tab.chain != null) return
        val context = appContext
        AppLog.i("ssh-hub", "connect ${tab.host.name}")
        tab.state = context.getString(R.string.ssh_connecting)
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
            onFailed(tab, opened, IllegalStateException(text(R.string.ssh_terminal_failed)))
            return
        }
        VtNative.setTheme(handle, themeFor(tab.host, lightTheme))
        val next = SshSession(handle, shell, opened, tab.host.backspaceMode)
        AppLog.i("ssh-hub", "connected ${tab.host.name} tab=$handle")
        val runSnippets = !tab.connectedOnce || tab.host.snippetOnReconnect
        tab.connectedOnce = true
        tab.session = next
        tab.retryAttempt = 0
        cancelRetry(tab)
        tab.state = text(R.string.ssh_connected)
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
                    AppLog.w("ssh-hub", "session ended ${tab.host.name}")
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
        opened.newHostKeys.forEach { listeners.forEach { l -> l.onNotice(text(R.string.ssh_host_key_first, it)) } }
        val autoSnippets = if (runSnippets) {
            SshSnippetStore.selected(appContext, tab.host.snippetIds)
                .filter { it.command.isNotBlank() }
        } else {
            emptyList()
        }
        if (autoSnippets.isNotEmpty()) {
            autoSnippets.forEach { snippet ->
                next.write((snippet.command.trimEnd() + "\r").toByteArray())
            }
            AppLog.i("ssh-hub", "ran ${autoSnippets.size} auto snippet(s) for ${tab.host.name}")
        }
        thread(isDaemon = true, name = "cleanssh-forwards") {
            try {
                val forwards = SshForwardStore.forHost(appContext, tab.host.id).filter { it.enabled }
                val urls = opened.startForwards()
                post {
                    if (forwards.isNotEmpty()) {
                        listeners.forEach { it.onNotice(text(R.string.ssh_forwards_started)) }
                    }
                    urls.forEach(::openBrowser)
                }
            } catch (e: Exception) {
                post {
                    listeners.forEach {
                        it.onNotice(text(R.string.ssh_failed, e.message ?: e.javaClass.simpleName))
                    }
                }
            }
        }
    }

    private fun onFailed(tab: Tab, opened: SshChain, error: Exception) {
        AppLog.w("ssh-hub", "connect failed for ${tab.host.name}", error)
        if (!tabs.contains(tab)) {
            opened.close()
            return
        }
        val message = opened.keyError ?: error.message ?: error.javaClass.simpleName
        if (tab.chain === opened) tab.chain = null
        opened.close()
        val retryable = opened.keyError == null &&
            (error is SocketException || error is UnknownHostException || error is InterruptedIOException)
        if (retryable) {
            AppLog.i("ssh-hub", "network-level connect failure; retrying ${tab.host.name}")
            tab.state = text(R.string.ssh_disconnected_tap)
            scheduleReconnect(tab)
        } else {
            tab.state = text(R.string.ssh_failed, message)
            sessionsChanged()
        }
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
        if (!tabs.contains(tab)) return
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
        AppLog.i("ssh-hub", "reconnect ${tab.host.name} in ${delay / 1_000L}s")
        tab.state = appContext.getString(R.string.ssh_reconnecting, delay / 1_000L)
        sessionsChanged()
    }

    private fun sessionsChanged() {
        listeners.forEach { it.onSessionsChanged() }
    }

    private fun restore() {
        val savedCurrent = prefs.getString(SAVED_CURRENT, null)
        val ids = prefs.getString(SAVED_TABS, null)
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toList()
            .orEmpty()
        ids.forEach { id ->
            SshHostStore.find(appContext, id)?.let { add(it, persist = false) }
        }
        currentId = tabs.firstOrNull { it.host.id == savedCurrent }?.id
        if (tabs.isNotEmpty()) {
            AppLog.i("ssh-hub", "restored ${tabs.size} session(s)")
            save()
            sessionsChanged()
        }
    }

    private fun save() {
        prefs.edit {
            putString(SAVED_TABS, tabs.joinToString("\n") { it.host.id })
            val currentHost = currentId?.let { id -> tabs.firstOrNull { it.id == id }?.host?.id }
            if (currentHost == null) remove(SAVED_CURRENT) else putString(SAVED_CURRENT, currentHost)
        }
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun text(id: Int, value: String): String = appContext.getString(id, value)

    private fun text(id: Int): String = appContext.getString(id)

    private companion object {
        const val SAVED_TABS = "tabs"
        const val SAVED_CURRENT = "current"
    }
}

/** Whether the service has a persisted tab set with at least one host still in the store. */
internal fun hasSavedSshSessions(context: Context): Boolean =
    context.getSharedPreferences("cleanssh_v2_sessions", Context.MODE_PRIVATE)
        .getString("tabs", null)
        ?.lineSequence()
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.any { SshHostStore.find(context, it) != null } == true