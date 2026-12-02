package com.cleanssh.app.ssh.v2

import android.app.Activity
import android.app.Application
import android.content.ContentValues
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import java.io.File

/** Applies the saved theme before the first activity is created. */
class CleansshApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        AppLog.init(this)
        runCatching { SshSettings.applyTheme(this) }
        runCatching { SshCredentialStore.migrate(this) }
        runCatching { SshSnippetStore.migrateHostSelections(this) }
        runCatching { SshForwardStore.migrateLegacy(this) }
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

    /** Keeps a copy of an uncaught crash in Downloads so a user can send it back. */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeCrash(error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun writeCrash(error: Throwable) {
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", java.util.Locale.US)
            .format(java.util.Date())
        val header = buildString {
            appendLine("==== CleanSSH-V2 crash ====")
            appendLine("time: $time")
            appendLine("version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("commit: ${BuildConfig.GIT_COMMIT}")
            appendLine("buildTime: ${BuildConfig.BUILD_TIME}")
            appendLine("package: ${packageName}")
            appendLine("==== stack trace ====")
        }
        val text = header + Log.getStackTraceString(error)
        runCatching { File(filesDir, "crash.txt").writeText(text) }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "cleanssh-crash-${System.currentTimeMillis()}.txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
    }
}