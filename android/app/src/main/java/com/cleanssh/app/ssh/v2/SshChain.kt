package com.cleanssh.app.ssh.v2

import android.content.Context
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.Channel
import net.schmizz.sshj.connection.channel.direct.DirectConnection
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.connection.channel.direct.PTYMode
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.connection.channel.forwarded.ConnectListener
import net.schmizz.sshj.connection.channel.forwarded.RemotePortForwarder
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Connects to [target] through its saved jump hosts (ProxyJump), authenticates every hop with
 * that host's own credential, and starts the host's `-L`/`-R` rules on the final connection.
 * Multi-hop uses sshj's `direct-tcpip` channels, not local sockets.
 */
internal class SshChain(private val context: Context, private val target: SshHost) : Closeable {
    private val clients = mutableListOf<SSHClient>()
    private val tunnels = mutableListOf<DirectConnection>()
    private val localForwards = mutableMapOf<String, Pair<ServerSocket, LocalPortForwarder>>()
    private val remoteForwards = mutableMapOf<String, RemotePortForwarder.Forward>()
    private val socksForwards = mutableMapOf<String, Socks5Server>()
    private val sockets = Collections.synchronizedSet(mutableSetOf<Socket>())
    private val verifiers = mutableListOf<TofuVerifier>()

    private var ssh: SSHClient? = null
    private var session: Session? = null
    private var shell: Session.Shell? = null

    /** A human-readable host-key mismatch, once a hop rejected its key. */
    var keyError: String? = null
        private set

    /** Fingerprints recorded on first use during the last connect. */
    val newHostKeys: List<String> get() = verifiers.filter { it.firstTrust }.mapNotNull { it.actual }

    fun connect(): Session.Shell {
        val client = openChain()
        val opened = client.startSession()
        session = opened
        opened.allocatePTY(SshSettings.terminalType(context), 80, 24, 0, 0, emptyMap<PTYMode, Int>())
        val started = opened.startShell()
        shell = started
        return started
    }

    /** Connects the same jump chain and returns an SFTP client without opening a shell. */
    fun connectSftp(): net.schmizz.sshj.sftp.SFTPClient = openChain().newSFTPClient()

    private fun openChain(): SSHClient {
        SshKeyTools.installBouncyCastle()
        val jumpNames = target.jumpNames()
        val jumps = jumpNames.map { name ->
            SshHostStore.findByName(context, name)
                ?: throw IOException(context.getString(R.string.ssh_unknown_jump, name))
        }
        val hops = jumps + target
        var via: DirectConnection? = null
        for ((index, hop) in hops.withIndex()) {
            val config = DefaultConfig().apply { setKeepAliveProvider(KeepAliveProvider.KEEP_ALIVE) }
            val client = SSHClient(config)
            client.setConnectTimeout(CONNECT_TIMEOUT_MS)
            // Enable keepalive before connect, as sshj requires; a NAT idle timeout otherwise
            // silently drops the shell.
            client.getConnection().getKeepAlive().setKeepAliveInterval(KEEPALIVE_SECONDS)
            val verifier = TofuVerifier(context, hop.id)
            verifiers += verifier
            client.addHostKeyVerifier(verifier)
            try {
                val previous = via
                if (previous == null) {
                    client.connect(hop.host, hop.port)
                } else {
                    client.connectVia(previous, hop.host, hop.port)
                }
            } catch (e: IOException) {
                if (verifier.expected != null && verifier.expected != verifier.actual) {
                    keyError = context.getString(
                        R.string.ssh_host_key_mismatch,
                        verifier.expected,
                        verifier.actual,
                    )
                }
                runCatching { client.close() }
                throw e
            }
            try {
                authenticate(client, hop)
            } catch (e: IOException) {
                runCatching { client.close() }
                throw e
            }
            clients += client
            if (index < hops.size - 1) {
                val next = hops[index + 1]
                val tunnel = client.newDirectConnection(next.host, next.port)
                tunnels += tunnel
                via = tunnel
            } else {
                ssh = client
            }
        }
        return ssh ?: throw IOException("no connection")
    }

    private fun authenticate(client: SSHClient, hop: SshHost) {
        val credential = SshCredentialStore.find(context, hop.credentialId)
        val user = credential?.username?.takeIf { it.isNotBlank() } ?: hop.user
        val key = if (credential != null) {
            SshSecretStore.get(context, credential.id, "key")
        } else {
            SshSecretStore.get(context, hop.id, "key")
        }
        if (key != null && key.isNotBlank()) {
            val file = File(context.cacheDir, "key-${hop.id}")
            try {
                file.writeText(key)
                file.setReadable(false, false)
                file.setReadable(true, true)
                val passphrase = if (credential != null) {
                    SshSecretStore.get(context, credential.id, "passphrase")
                } else {
                    SshSecretStore.get(context, hop.id, "passphrase")
                }
                val provider = if (passphrase == null || passphrase.isEmpty()) {
                    client.loadKeys(file.path)
                } else {
                    client.loadKeys(file.path, passphrase)
                }
                client.authPublickey(user, provider)
            } finally {
                file.delete()
            }
            return
        }
        val password = if (credential != null) {
            SshSecretStore.get(context, credential.id, "password")
        } else {
            SshSecretStore.get(context, hop.id, "password")
        }
        if (password == null || password.isEmpty()) throw IOException("no credentials for ${hop.name}")
        client.authPassword(user, password)
    }

    /** Starts the enabled forwarding profiles for this host; returns local URLs to open. */
    fun startForwards(): List<String> {
        val urls = mutableListOf<String>()
        SshForwardStore.forHost(context, target.id)
            .filter { it.enabled }
            .forEach { urls += startForward(it) }
        return urls
    }

    /** Starts or stops one profile on an already connected chain. */
    fun setForwardEnabled(profile: SshForwardProfile): List<String> {
        stopForward(profile.id)
        if (!profile.enabled) return emptyList()
        return startForward(profile)
    }

    private fun startForward(profile: SshForwardProfile): List<String> {
        val client = ssh ?: return emptyList()
        if (profile.socks) {
            if (socksForwards.containsKey(profile.id)) return emptyList()
            val socks = Socks5Server(client, profile.listenPort)
            socks.start()
            socksForwards[profile.id] = socks
            forwardStarted(profile)
            return emptyList()
        }
        val rule = profile.rule()
        if (rule.local) {
            if (localForwards.containsKey(profile.id)) return emptyList()
            val server = ServerSocket(rule.listenPort, 50, InetAddress.getByName("127.0.0.1"))
            val forwarder = try {
                client.newLocalPortForwarder(
                    Parameters("127.0.0.1", rule.listenPort, rule.host, rule.port),
                    server,
                )
            } catch (e: Exception) {
                runCatching { server.close() }
                throw e
            }
            localForwards[profile.id] = server to forwarder
            thread(isDaemon = true, name = "ssh-local-forward") {
                runCatching { forwarder.listen() }
            }
            forwardStarted(profile)
            return if (profile.openInBrowser) {
                listOf("http://127.0.0.1:${rule.listenPort}")
            } else {
                emptyList()
            }
        }
        if (remoteForwards.containsKey(profile.id)) return emptyList()
        val forward = RemotePortForwarder.Forward("127.0.0.1", rule.listenPort)
        val listener = object : ConnectListener {
            override fun gotConnect(chan: Channel.Forwarded) {
                try {
                    chan.confirm()
                    val socket = Socket(rule.host, rule.port)
                    sockets += socket
                    relay(chan, socket)
                } catch (_: IOException) {
                    runCatching { chan.close() }
                }
            }
        }
        remoteForwards[profile.id] = client.remotePortForwarder.bind(forward, listener)
        forwardStarted(profile)
        return emptyList()
    }

    private fun forwardStarted(profile: SshForwardProfile) {
        PortForwardNotifications.start(context, profile)
        PortForwardRegistry.register(profile.id) {
            SshForwardStore.load(context)
                .firstOrNull { it.id == profile.id }
                ?.let { SshForwardStore.upsert(context, it.copy(enabled = false)) }
            stopForward(profile.id)
        }
    }

    private fun stopForward(id: String) {
        PortForwardRegistry.unregister(id)
        PortForwardNotifications.stop(context, id)
        localForwards.remove(id)?.let { (server, forwarder) ->
            runCatching { forwarder.close() }
            runCatching { server.close() }
        }
        remoteForwards.remove(id)?.let { forward ->
            runCatching { ssh?.remotePortForwarder?.cancel(forward) }
        }
        socksForwards.remove(id)?.let { runCatching { it.close() } }
    }

    private fun relay(channel: Channel.Forwarded, socket: Socket) {
        fun copy(input: InputStream, output: OutputStream) = thread(isDaemon = true, name = "ssh-remote-forward") {
            try {
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    output.flush()
                }
            } catch (_: IOException) {
            } finally {
                runCatching { channel.close() }
                runCatching { socket.close() }
                sockets.remove(socket)
            }
        }
        copy(socket.getInputStream(), channel.outputStream)
        copy(channel.inputStream, socket.getOutputStream())
    }

    override fun close() {
        val forwardIds = localForwards.keys + remoteForwards.keys + socksForwards.keys
        forwardIds.forEach {
            PortForwardRegistry.unregister(it)
            PortForwardNotifications.stop(context, it)
        }
        localForwards.values.forEach { (server, forwarder) ->
            runCatching { forwarder.close() }
            runCatching { server.close() }
        }
        localForwards.clear()
        remoteForwards.values.forEach { runCatching { ssh?.remotePortForwarder?.cancel(it) } }
        remoteForwards.clear()
        socksForwards.values.forEach { runCatching { it.close() } }
        socksForwards.clear()
        synchronized(sockets) {
            sockets.forEach { runCatching { it.close() } }
            sockets.clear()
        }
        runCatching { session?.close() }
        session = null
        runCatching { shell?.close() }
        shell = null
        clients.asReversed().forEach { runCatching { it.close() } }
        clients.clear()
        tunnels.asReversed().forEach { runCatching { it.close() } }
        tunnels.clear()
        ssh = null
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val KEEPALIVE_SECONDS = 15
    }
}