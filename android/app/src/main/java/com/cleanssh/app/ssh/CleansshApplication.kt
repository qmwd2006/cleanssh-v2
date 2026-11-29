package com.cleanssh.app.ssh

import android.app.Application

/** Applies the saved theme before the first activity is created. */
class CleansshApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SshSettings.applyTheme(this)
    }
}