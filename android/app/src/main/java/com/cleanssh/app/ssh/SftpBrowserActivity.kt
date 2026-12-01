package com.cleanssh.app.ssh

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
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
import kotlin.concurrent.thread

/** Phase 4a: browse a host's remote files over SFTP using the current sshj chain. */
class SftpBrowserActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
    }

    private var chain: SshChain? = null
    private var sftp: SFTPClient? = null
    private var home = "/"
    private var path = "/"
    private var destroyed = false
    private lateinit var adapter: SftpAdapter
    private lateinit var pathView: TextView
    private lateinit var list: RecyclerView
    private lateinit var progress: CircularProgressIndicator
    private lateinit var empty: TextView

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
        pathView = findViewById(R.id.path)
        list = findViewById(R.id.list)
        progress = findViewById(R.id.progress)
        empty = findViewById(R.id.empty)
        adapter = SftpAdapter(this) { item ->
            if (item.directory) open(item.path) else Toast.makeText(this, item.path, Toast.LENGTH_SHORT).show()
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
                val entries = client.ls(target).map { item ->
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