package com.cleanssh.app.ssh.v2

import android.content.Intent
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
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.SFTPClient
import java.io.File
import java.util.EnumSet
import kotlin.concurrent.thread

/** Browse and transfer a host's remote files over SFTP using the current sshj chain. */
class RemoteFilePickerActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
        const val EXTRA_PICK_PATH = "pick_path"
        const val EXTRA_RESULT_PATH = "result_path"
    }

    private var chain: SshChain? = null
    private var sftp: SFTPClient? = null
    private var home = "/"
    private var path = "/"
    private var hostId = ""
    private var destroyed = false
    private var transferId = ""
    private var pickPath = false
    private lateinit var adapter: SftpAdapter
    private lateinit var pathView: TextView
    private lateinit var pathInput: android.widget.AutoCompleteTextView
    private lateinit var pathInputRow: android.view.View
    private lateinit var showHidden: com.google.android.material.checkbox.MaterialCheckBox
    private lateinit var list: RecyclerView
    private lateinit var progress: CircularProgressIndicator
    private lateinit var empty: TextView

    private val upload = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::uploadFile)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val host = (intent ?: Intent()).getStringExtra(EXTRA_HOST)?.let { SshHostStore.find(this, it) }
        pickPath = (intent ?: Intent()).getBooleanExtra(EXTRA_PICK_PATH, false)
        if (host == null) {
            finish()
            return
        }
        hostId = host.id
        setContentView(R.layout.activity_remote_file_picker)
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
        pathInput = findViewById(R.id.path_input)
        pathInputRow = findViewById(R.id.path_input_row)
        showHidden = findViewById(R.id.show_hidden)
        pathView.setOnClickListener {
            pathInput.setText(path)
            pathInputRow.visibility = android.view.View.VISIBLE
            pathInput.requestFocus()
        }
        pathInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                val target = pathInput.text.toString().trim()
                pathInputRow.visibility = android.view.View.GONE
                if (target.isNotEmpty()) open(target)
                true
            } else {
                false
            }
        }
        showHidden.setOnCheckedChangeListener { _, _ -> open(path) }
        val last = SftpHistoryStore.last(this, hostId)
        val lastView = findViewById<TextView>(R.id.last_download)
        if (last != null) {
            lastView.visibility = android.view.View.VISIBLE
            lastView.text = getString(R.string.last_download, last.second)
            lastView.setOnClickListener {
                startActivity(
                    Intent(this, RemoteFilePreviewActivity::class.java)
                        .putExtra(RemoteFilePreviewActivity.EXTRA_HOST, hostId)
                        .putExtra(RemoteFilePreviewActivity.EXTRA_PATH, last.first)
                        .putExtra(RemoteFilePreviewActivity.EXTRA_NAME, last.second),
                )
            }
        }
        list = findViewById(R.id.list)
        progress = findViewById(R.id.progress)
        empty = findViewById(R.id.empty)
        adapter = SftpAdapter(this) { item ->
            if (item.directory) {
                open(item.path)
            } else if (pickPath) {
                setResult(
                    android.app.Activity.RESULT_OK,
                    Intent().putExtra(EXTRA_RESULT_PATH, item.path),
                )
                finish()
            } else {
                startActivity(
                    Intent(this, RemoteFilePreviewActivity::class.java)
                        .putExtra(RemoteFilePreviewActivity.EXTRA_HOST, hostId)
                        .putExtra(RemoteFilePreviewActivity.EXTRA_PATH, item.path)
                        .putExtra(RemoteFilePreviewActivity.EXTRA_NAME, item.name),
                )
            }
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
                }.filter { showHidden.isChecked || !it.name.startsWith(".") }
                    .sortedWith(compareByDescending<SftpItem> { it.directory }.thenBy { it.name.lowercase() })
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
                    val suggestions = entries.map { it.path }
                    pathInput.setAdapter(
                        android.widget.ArrayAdapter(
                            this,
                            android.R.layout.simple_dropdown_item_1line,
                            suggestions,
                        ),
                    )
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

    private fun uploadFile(uri: Uri) {
        val client = sftp ?: return
        val targetPath = path
        val name = displayName(uri) ?: "upload-${System.currentTimeMillis()}"
        val target = if (targetPath.endsWith("/")) "$targetPath$name" else "$targetPath/$name"
        progress.isVisible = true
        val id = "upload-${System.nanoTime()}"
        transferId = id
        thread(isDaemon = true, name = "cleanssh-sftp-upload") {
            val temp = File(cacheDir, "sftp-${System.nanoTime()}")
            val result = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: error("cannot open source")
                val total = temp.length()
                SftpTransfer.start(this, id, name, upload = true, total = total)
                synchronized(client) {
                    val remoteFile = client.open(
                        target,
                        EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC),
                    )
                    try {
                        SftpTransfer.input(this, id, name, temp.inputStream(), total).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var offset = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                remoteFile.write(offset, buffer, 0, count)
                                offset += count
                            }
                        }
                    } finally {
                        runCatching { remoteFile.close() }
                    }
                }
            }
            val wasCancelled = SftpTransfer.isCancelled(id)
            SftpTransfer.finish(this, id)
            temp.delete()
            runOnUiThread {
                if (destroyed) return@runOnUiThread
                progress.isVisible = false
                if (transferId == id) transferId = ""
                when {
                    wasCancelled -> Toast.makeText(this, R.string.sftp_cancelled, Toast.LENGTH_SHORT).show()
                    result.isSuccess -> {
                        Toast.makeText(this, R.string.sftp_uploaded, Toast.LENGTH_SHORT).show()
                        open(targetPath)
                    }
                    else -> {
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
        if (transferId.isNotEmpty()) {
            SftpTransfer.cancel(transferId)
            SftpTransfer.finish(this, transferId)
        }
        runCatching { sftp?.close() }
        runCatching { chain?.close() }
        sftp = null
        chain = null
        super.onDestroy()
    }
}