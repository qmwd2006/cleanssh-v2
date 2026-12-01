package com.cleanssh.app.ssh

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.progressindicator.CircularProgressIndicator
import net.schmizz.sshj.sftp.SFTPClient
import java.io.File
import kotlin.concurrent.thread

/** Browse and transfer a host's remote files over SFTP using the current sshj chain. */
class SftpBrowserActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
    }

    private var chain: SshChain? = null
    private var sftp: SFTPClient? = null
    private var home = "/"
    private var path = "/"
    private var destroyed = false
    private var pendingDownload: SftpItem? = null
    private lateinit var adapter: SftpAdapter
    private lateinit var pathView: TextView
    private lateinit var list: RecyclerView
    private lateinit var progress: CircularProgressIndicator
    private lateinit var empty: TextView

    private val upload = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::uploadFile)
    }
    private val download = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri?.let(::downloadFile)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val host = intent.getStringExtra(EXTRA_HOST)?.let { SshHostStore.find(this, it) }
        if (host == null) {
            finish()
            return
        }
        setContentView(R.layout.activity_sftp_browser)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = host.name
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        toolbar.inflateMenu(R.menu.sftp_actions)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_upload) {
                upload.launch(arrayOf("*/*"))
                true
            } else {
                false
            }
        }
        pathView = findViewById(R.id.path)
        list = findViewById(R.id.list)
        progress = findViewById(R.id.progress)
        empty = findViewById(R.id.empty)
        adapter = SftpAdapter(this) { item ->
            if (item.directory) open(item.path) else startDownload(item)
        }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (path != home && path != "/") {
                    open(parent(path))
                } else {
                    finish()
                }
            }
        })
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        progress.isVisible = true
        thread(isDaemon = true, name = "cleanssh-sftp-connect") {
            try {
                val opened = SshChain(this, host)
                chain = opened
                val client = opened.connectSftp()
                sftp = client
                home = client.canonicalize(".")
                runOnUiThread { open(home) }
            } catch (e: Exception) {
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    progress.isVisible = false
                    empty.isVisible = true
                    empty.text = getString(R.string.sftp_failed, e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private fun open(target: String) {
        val client = sftp ?: return
        progress.isVisible = true
        empty.isVisible = false
        thread(isDaemon = true, name = "cleanssh-sftp-list") {
            val result = runCatching {
                val entries = synchronized(client) { client.ls(target) }.map { item ->
                    SftpItem(
                        name = item.name,
                        path = item.path,
                        directory = item.isDirectory,
                        size = item.attributes.size,
                    )
                }.sortedWith(compareByDescending<SftpItem> { it.directory }.thenBy { it.name.lowercase() })
                target to entries
            }
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                progress.isVisible = false
                result.onSuccess { (resolved, entries) ->
                    path = resolved
                    pathView.text = resolved
                    val items = mutableListOf<SftpItem>()
                    if (resolved != home && resolved != "/") {
                        items += SftpItem("..", parent(resolved), true, 0)
                    }
                    items += entries
                    adapter.submit(items)
                    empty.isVisible = items.isEmpty()
                }.onFailure { error ->
                    empty.isVisible = true
                    empty.text = getString(
                        R.string.sftp_failed,
                        error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    private fun startDownload(item: SftpItem) {
        pendingDownload = item
        download.launch(item.name)
    }

    private fun downloadFile(uri: Uri) {
        val item = pendingDownload ?: return
        pendingDownload = null
        val client = sftp ?: return
        progress.isVisible = true
        thread(isDaemon = true, name = "cleanssh-sftp-download") {
            val temp = File(cacheDir, "sftp-${System.nanoTime()}")
            val result = runCatching {
                synchronized(client) { client.get(item.path, temp.path) }
                contentResolver.openOutputStream(uri)?.use { output ->
                    temp.inputStream().use { input -> input.copyTo(output) }
                } ?: error("cannot open destination")
            }
            temp.delete()
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                progress.isVisible = false
                if (result.isSuccess) {
                    Toast.makeText(this, R.string.sftp_downloaded, Toast.LENGTH_SHORT).show()
                } else {
                    val error = result.exceptionOrNull()
                    Toast.makeText(
                        this,
                        getString(R.string.sftp_transfer_failed, error?.message ?: error?.javaClass?.simpleName.orEmpty()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun uploadFile(uri: Uri) {
        val client = sftp ?: return
        val targetPath = path
        val name = displayName(uri) ?: "upload-${System.currentTimeMillis()}"
        val target = if (targetPath.endsWith("/")) "$targetPath$name" else "$targetPath/$name"
        progress.isVisible = true
        thread(isDaemon = true, name = "cleanssh-sftp-upload") {
            val temp = File(cacheDir, "sftp-${System.nanoTime()}")
            val result = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: error("cannot open source")
                synchronized(client) { client.put(temp.path, target) }
            }
            temp.delete()
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                progress.isVisible = false
                if (result.isSuccess) {
                    Toast.makeText(this, R.string.sftp_uploaded, Toast.LENGTH_SHORT).show()
                    open(targetPath)
                } else {
                    val error = result.exceptionOrNull()
                    Toast.makeText(
                        this,
                        getString(R.string.sftp_transfer_failed, error?.message ?: error?.javaClass?.simpleName.orEmpty()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()

    private fun parent(value: String): String {
        val trimmed = value.trimEnd('/')
        val index = trimmed.lastIndexOf('/')
        return if (index <= 0) "/" else trimmed.substring(0, index)
    }

    override fun onDestroy() {
        destroyed = true
        runCatching { sftp?.close() }
        runCatching { chain?.close() }
        sftp = null
        chain = null
        super.onDestroy()
    }
}