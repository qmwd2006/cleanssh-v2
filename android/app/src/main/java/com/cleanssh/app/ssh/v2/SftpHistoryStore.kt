package com.cleanssh.app.ssh.v2

import android.content.Context
import androidx.core.content.edit

/** Last previewed remote file per host, shown above the file list. */
internal object SftpHistoryStore {
    private const val PREFS = "cleanssh_v2_sftp_history"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun record(context: Context, hostId: String, path: String, name: String) {
        prefs(context).edit {
            putString("$hostId/path", path)
            putString("$hostId/name", name)
        }
    }

    fun last(context: Context, hostId: String): Pair<String, String>? {
        val path = prefs(context).getString("$hostId/path", null) ?: return null
        val name = prefs(context).getString("$hostId/name", null) ?: path.substringAfterLast('/')
        return path to name
    }
}
