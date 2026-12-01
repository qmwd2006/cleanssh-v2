package com.cleanssh.app.ssh

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.WindowManager

/** Applies the saved theme before the first activity is created. */
class CleansshApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        SshSettings.applyTheme(this)
        SshCredentialStore.migrate(this)
        SshSnippetStore.migrateHostSelections(this)
        SshForwardStore.migrateLegacy(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0

            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (PinLockManager.secureScreen(this@CleansshApplication)) {
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            override fun onActivityStarted(activity: Activity) {
                started++
            }

            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0) PinLockManager.markBackground(this@CleansshApplication)
            }

            override fun onActivityResumed(activity: Activity) {
                if (activity !is LockActivity) {
                    (activity as? androidx.appcompat.app.AppCompatActivity)?.let(PinLockManager::gate)
                }
            }

            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}