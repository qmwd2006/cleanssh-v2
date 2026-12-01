package com.cleanssh.app.ssh

import android.app.Application

/** Applies the saved theme before the first activity is created. */
class CleansshApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        SshSettings.applyTheme(this)
        SshCredentialStore.migrate(this)
        SshSnippetStore.migrateHostSelections(this)
        SshForwardStore.migrateLegacy(this)
    }
}