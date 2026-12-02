package com.cleanssh.app.ssh.v2

import net.schmizz.sshj.SSHClient
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Minimal SOCKS5 CONNECT server; each request is a fresh sshj direct-tcpip channel. */
internal class Socks5Server(private val ssh: SSHClient, port: Int) : Closeable {
    private val server = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
    val localPort: Int get() = server.localPort
    private val closed = AtomicBoolean()
    private val sockets = Collections.synchronizedSet(mutableSetOf<Socket>())

    fun start() {
        thread(isDaemon = true, name = "cleanssh-socks-accept") {
            while (!closed.get()) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                sockets += socket
                thread(isDaemon = true, name = "cleanssh-socks-client") {
                    try {
                        handle(socket)
                    } finally {
                        sockets.remove(socket)
                        runCatching { socket.close() }
                    }
                }
            }
        }
    }

    private fun handle(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        if (input.read() != 5) return
        val methods = ByteArray(input.read().coerceAtLeast(0))
        readFully(input, methods)
        output.write(byteArrayOf(5, 0))
        output.flush()

        val head = ByteArray(4)
        readFully(input, head)
        if (head[0].toInt() != 5 || head[1].toInt() != 1) return
        val host = when (head[3].toInt()) {
            1 -> {
                val address = ByteArray(4)
                readFully(input, address)
                InetAddress.getByAddress(address).hostAddress
            }
            3 -> {
                val length = input.read()
                if (length < 0) return
                val name = ByteArray(length)
                readFully(input, name)
                String(name, Charsets.UTF_8)
            }
            4 -> {
                val address = ByteArray(16)
                readFully(input, address)
                InetAddress.getByAddress(address).hostAddress
            }
            else -> return
        }
        val port = (input.read() shl 8) or input.read()
        if (port <= 0) return
        val remote = runCatching { ssh.newDirectConnection(host, port) }.getOrNull() ?: return
        try {
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            output.flush()
            val up = thread(isDaemon = true, name = "cleanssh-socks-up") {
                copy(socket.getInputStream(), remote.outputStream)
            }
            val down = thread(isDaemon = true, name = "cleanssh-socks-down") {
                copy(remote.inputStream, socket.getOutputStream())
            }
            up.join()
            down.join()
        } finally {
            runCatching { remote.close() }
        }
    }

    private fun copy(input: InputStream, output: OutputStream) {
        try {
            val buffer = ByteArray(16 * 1024)
            while (!closed.get()) {
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                output.flush()
            }
        } catch (_: IOException) {
        } finally {
            runCatching { output.close() }
            runCatching { input.close() }
        }
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val n = input.read(target, offset, target.size - offset)
            if (n < 0) throw IOException("unexpected end of SOCKS request")
            offset += n
        }
    }

    override fun close() {
        closed.set(true)
        runCatching { server.close() }
        synchronized(sockets) {
            sockets.forEach { runCatching { it.close() } }
            sockets.clear()
        }
    }
}