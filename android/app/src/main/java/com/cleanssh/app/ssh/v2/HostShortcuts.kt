package com.cleanssh.app.ssh.v2

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/** Publishes up to four saved connections as launcher shortcuts. */
internal object HostShortcuts {
    const val ACTION_OPEN_HOST = "com.cleanssh.app.ssh.v2.OPEN_HOST"
    const val EXTRA_HOST_ID = "host_id"

    fun publish(context: Context) {
        runCatching {
            val shortcuts = SshHostStore.load(context).take(4).map { host ->
                ShortcutInfoCompat.Builder(context, "host-${host.id}")
                    .setShortLabel(host.name)
                    .setLongLabel(host.name)
                    .setIcon(IconCompat.createWithResource(context, R.drawable.ic_terminal))
                    .setIntent(
                        Intent(context, MainActivity::class.java)
                            .setAction(ACTION_OPEN_HOST)
                            .putExtra(EXTRA_HOST_ID, host.id),
                    )
                    .build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }
    }
}