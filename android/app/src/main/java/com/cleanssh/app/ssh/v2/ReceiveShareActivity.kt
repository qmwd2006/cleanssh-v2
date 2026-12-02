package com.cleanssh.app.ssh.v2

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import kotlin.concurrent.thread

/** Receives ACTION_SEND/SEND_MULTIPLE/VIEW content and saves it to the configured download folder. */
class ReceiveShareActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = when (intent.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            else -> emptyList()
        }.distinct()
        if (uris.isEmpty()) {
            Toast.makeText(this, R.string.share_none, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        thread(isDaemon = true, name = "cleanssh-share-save") {
            var saved = 0
            var error: String? = null
            uris.forEach { uri ->
                runCatching { save(uri) }
                    .onSuccess { saved++ }
                    .onFailure { if (error == null) error = it.message ?: it.javaClass.simpleName }
            }
            runOnUiThread {
                if (saved > 0) {
                    Toast.makeText(this, R.string.share_saved, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        getString(R.string.share_failed, error.orEmpty()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                finish()
            }
        }
    }

    private fun save(uri: Uri) {
        val name = displayName(uri)?.replace(Regex("[\\\\/]"), "_")
            ?: "shared-${System.currentTimeMillis()}"
        val mime = contentResolver.getType(uri) ?: "application/octet-stream"
        val tree = SshSettings.downloadTreeUri(this)
        if (tree.isNotBlank()) {
            val root = DocumentFile.fromTreeUri(this, tree.toUri())
                ?: error("download folder is unavailable")
            val file = root.createFile(mime, uniqueName(root, name)) ?: error("cannot create file")
            contentResolver.openOutputStream(file.uri)?.use { output ->
                contentResolver.openInputStream(uri)?.use { input -> input.copyTo(output) }
                    ?: error("cannot read shared file")
            } ?: error("cannot open destination")
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val target = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("cannot create download")
        try {
            contentResolver.openOutputStream(target)?.use { output ->
                contentResolver.openInputStream(uri)?.use { input -> input.copyTo(output) }
                    ?: error("cannot read shared file")
            } ?: error("cannot open destination")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(target, values, null, null)
        } catch (e: Exception) {
            contentResolver.delete(target, null, null)
            throw e
        }
    }

    private fun uniqueName(root: DocumentFile, name: String): String {
        if (root.findFile(name) == null) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$extension"
            if (root.findFile(candidate) == null) return candidate
            index++
        }
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
}