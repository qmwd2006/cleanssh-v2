package com.cleanssh.app.ssh.v2

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/** Full-screen PIN gate for an already-running app. */
class LockActivity : AppCompatActivity() {
    private lateinit var pin: TextInputEditText
    private lateinit var error: TextView
    private lateinit var unlockButton: MaterialButton
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            updateLockout()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!PinLockManager.isEnabled(this) || !PinLockManager.requiresUnlock(this)) {
            finish()
            return
        }
        PinLockManager.lockShown()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_lock)
        pin = findViewById(R.id.pin)
        error = findViewById(R.id.error)
        unlockButton = findViewById(R.id.unlock)
        unlockButton.setOnClickListener { unlock() }
        updateLockout()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun unlock() {
        if (PinLockManager.lockoutRemainingSeconds(this) > 0) {
            updateLockout()
            return
        }
        val value = pin.text.toString()
        if (PinLockManager.verify(this, value)) {
            finish()
        } else {
            error.text = getString(R.string.pin_wrong)
            error.visibility = View.VISIBLE
            pin.setText("")
            Toast.makeText(this, R.string.pin_wrong, Toast.LENGTH_SHORT).show()
            updateLockout()
        }
    }

    private fun updateLockout() {
        val remaining = PinLockManager.lockoutRemainingSeconds(this)
        if (remaining > 0) {
            error.text = getString(R.string.pin_locked_out, remaining)
            error.visibility = View.VISIBLE
            unlockButton.isEnabled = false
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, 1000)
        } else {
            unlockButton.isEnabled = true
            handler.removeCallbacks(tick)
            if (error.text.toString().startsWith(getString(R.string.pin_locked_out, 1).takeWhile { !it.isDigit() })) {
                error.visibility = View.GONE
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        PinLockManager.lockDismissed()
        super.onDestroy()
    }
}