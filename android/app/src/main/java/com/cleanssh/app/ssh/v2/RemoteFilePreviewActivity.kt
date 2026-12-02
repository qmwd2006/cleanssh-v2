package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.progressindicator.CircularProgressIndicator
import net.schmizz.sshj.sftp.SFTPClient
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

/** Clone-style remote preview for images, text/code and the first PDF page. */
class RemoteFilePreviewActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
        const val EXTRA_PATH = "remote_path"
        const val EXTRA_NAME = "remote_name"
        private const val MAX_PREVIEW_BYTES = 8L * 1024 * 1024
        private val IMAGE = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
        private val TEXT = setOf(
            "txt", "md", "json", "xml", "yml", "yaml", "toml", "ini", "conf", "cfg",
            "log", "kt", "java", "py", "sh", "bash", "zsh", "rs", "c", "h", "cpp",
            "js", "ts", "html", "css", "sql",
        )
    }

    private var chain: SshChain? = null
    private var sftp: SFTPClient? = null
    private var cacheFile: File? = null
    private var remoteName = ""
    private var hostId = ""
    private var remotePath = ""
    private var wrap = true
    private var transferId = ""
    private var pdfFile: File? = null
    private var pdfPage = 0
    private var pdfPages = 0
    private var destroyed = false
    private lateinit var textScroll: ScrollView
    private lateinit var text: TextView
    private lateinit var image: ImageView
    private lateinit var message: TextView
    private lateinit var progress: CircularProgressIndicator

    private val save = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri?.let(::writeSaved)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        val host = launchIntent.getStringExtra(EXTRA_HOST)?.let { SshHostStore.find(this, it) }
        val remote = launchIntent.getStringExtra(EXTRA_PATH)
        val name = launchIntent.getStringExtra(EXTRA_NAME) ?: remote?.substringAfterLast('/')
        if (host == null || remote.isNullOrBlank() || name.isNullOrBlank()) {
            finish()
            return
        }
        remoteName = name
        hostId = host.id
        remotePath = remote
        setContentView(R.layout.activity_remote_file_preview)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = name
        toolbar.setNavigationOnClickListener { finish() }
        findViewById<TextView>(R.id.preview_path).text = remote
        findViewById<TextView>(R.id.preview_meta).text = name
        toolbar.inflateMenu(R.menu.sftp_preview_actions)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_save -> {
                    cacheFile?.let { save.launch(name) }
                    true
                }
                R.id.action_http_share -> {
                    startHttpShare()
                    true
                }
                R.id.action_copy_path -> {
                    copyToClipboard(remotePath)
                    true
                }
                R.id.action_copy_all -> {
                    if (::text.isInitialized) copyToClipboard(text.text.toString())
                    true
                }
                R.id.action_reload -> {
                    recreate()
                    true
                }
                R.id.action_wrap -> {
                    if (::text.isInitialized) {
                        wrap = !wrap
                        text.setHorizontallyScrolling(!wrap)
                    }
                    true
                }
                R.id.action_fit -> {
                    if (::image.isInitialized) image.scaleType = ImageView.ScaleType.FIT_CENTER
                    true
                }
                R.id.action_original -> {
                    if (::image.isInitialized) image.scaleType = ImageView.ScaleType.CENTER
                    true
                }
                R.id.action_prev_page -> {
                    if (pdfPage > 0) {
                        pdfPage--
                        renderPdfPage()
                    }
                    true
                }
                R.id.action_next_page -> {
                    if (pdfPage + 1 < pdfPages) {
                        pdfPage++
                        renderPdfPage()
                    }
                    true
                }
                else -> false
            }
        }
        textScroll = findViewById(R.id.text_scroll)
        text = findViewById(R.id.text)
        image = findViewById(R.id.image)
        message = findViewById(R.id.message)
        progress = findViewById(R.id.progress)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        progress.isVisible = true
        thread(isDaemon = true, name = "cleanssh-sftp-preview") {
            try {
                val opened = SshChain(this, host)
                chain = opened
                val client = opened.connectSftp()
                sftp = client
                val size = synchronized(client) { client.stat(remote).size }
                runOnUiThread {
                    if (!destroyed) {
                        findViewById<TextView>(R.id.preview_meta).text =
                            getString(R.string.preview_meta, name, size)
                    }
                }
                if (size > MAX_PREVIEW_BYTES) {
                    runOnUiThread { showMessage(getString(R.string.sftp_too_large)) }
                    return@thread
                }
                val file = File(cacheDir, "preview-${System.nanoTime()}")
                val id = "download-${System.nanoTime()}"
                transferId = id
                SftpTransfer.start(this, id, name, upload = false, total = size)
                synchronized(client) {
                    val remoteFile = client.open(remote)
                    try {
                        SftpTransfer.output(this, id, name, FileOutputStream(file), size).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var offset = 0L
                            while (true) {
                                val count = remoteFile.read(offset, buffer, 0, buffer.size)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                offset += count
                            }
                        }
                    } finally {
                        runCatching { remoteFile.close() }
                    }
                }
                val wasCancelled = SftpTransfer.isCancelled(id)
                SftpTransfer.finish(this, id)
                if (transferId == id) transferId = ""
                if (wasCancelled) {
                    file.delete()
                    runOnUiThread { if (!destroyed) showMessage(getString(R.string.sftp_cancelled)) }
                    return@thread
                }
                cacheFile = file
                runOnUiThread {
                    if (!destroyed) {
                        SftpHistoryStore.record(this, hostId, remote, name)
                        show(file, name)
                    }
                }
            } catch (e: Exception) {
                val wasCancelled = transferId.isNotEmpty() && SftpTransfer.isCancelled(transferId)
                if (transferId.isNotEmpty()) {
                    SftpTransfer.finish(this, transferId)
                    transferId = ""
                }
                runOnUiThread {
                    if (!destroyed) {
                        showMessage(
                            if (wasCancelled) getString(R.string.sftp_cancelled)
                            else getString(R.string.sftp_preview_failed, e.message ?: e.javaClass.simpleName),
                        )
                    }
                }
            }
        }
    }

    private fun show(file: File, name: String) {
        progress.isVisible = false
        val ext = name.substringAfterLast('.', "").lowercase()
        when {
            ext in IMAGE -> {
                val bitmap = BitmapFactory.decodeFile(file.path)
                if (bitmap == null) showMessage(getString(R.string.sftp_preview_failed, name))
                else {
                    image.setImageBitmap(bitmap)
                    image.isVisible = true
                }
            }
            ext == "pdf" -> {
                pdfFile = file
                pdfPages = pdfPageCount(file)
                pdfPage = 0
                renderPdfPage()
            }
            ext in TEXT -> {
                text.text = file.readText()
                textScroll.isVisible = true
            }
            else -> showMessage(getString(R.string.sftp_unsupported))
        }
    }

    private fun pdfPageCount(file: File): Int = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val renderer = PdfRenderer(descriptor)
            try {
                renderer.pageCount
            } finally {
                renderer.close()
            }
        }
    }.getOrDefault(0)

    private fun renderPdfPage() {
        val file = pdfFile ?: return
        val bitmap = renderPdf(file, pdfPage)
        if (bitmap == null) {
            showMessage(getString(R.string.sftp_preview_failed, remoteName))
            return
        }
        image.setImageBitmap(bitmap)
        image.isVisible = true
        val page = findViewById<TextView>(R.id.preview_page)
        page.visibility = android.view.View.VISIBLE
        page.text = getString(R.string.preview_page_format, pdfPage + 1, pdfPages)
    }

    private fun renderPdf(file: File, index: Int): Bitmap? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val renderer = PdfRenderer(descriptor)
            try {
                if (renderer.pageCount == 0) return@runCatching null
                val page = renderer.openPage(index.coerceIn(0, renderer.pageCount - 1))
                try {
                    val width = minOf(page.width, 1600)
                    val height = (width * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
                    val bitmap = createBitmap(width, height)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                } finally {
                    page.close()
                }
            } finally {
                renderer.close()
            }
        }
    }.getOrNull()

    private fun showMessage(value: String) {
        progress.isVisible = false
        textScroll.isVisible = false
        image.isVisible = false
        message.text = value
        message.isVisible = true
    }

    private fun copyToClipboard(value: String) {
        if (value.isEmpty()) return
        val manager = getSystemService(ClipboardManager::class.java)
        manager.setPrimaryClip(ClipData.newPlainText(remoteName, value))
        Toast.makeText(this, R.string.preview_copied, Toast.LENGTH_SHORT).show()
    }

    private fun startHttpShare() {
        val file = cacheFile ?: return
        ContextCompat.startForegroundService(
            this,
            Intent(this, HttpShareService::class.java)
                .putExtra(HttpShareService.EXTRA_PATH, file.path)
                .putExtra(HttpShareService.EXTRA_NAME, remoteName),
        )
    }

    private fun writeSaved(uri: Uri) {
        val file = cacheFile ?: return
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            } ?: error("cannot open destination")
        }.isSuccess
        Toast.makeText(
            this,
            if (ok) R.string.sftp_downloaded else R.string.sftp_save_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }

    override fun onDestroy() {
        destroyed = true
        if (transferId.isNotEmpty()) {
            SftpTransfer.cancel(transferId)
            SftpTransfer.finish(this, transferId)
        }
        runCatching { sftp?.close() }
        runCatching { chain?.close() }
        cacheFile?.delete()
        sftp = null
        chain = null
        super.onDestroy()
    }
}