package com.cleanssh.app.ssh

import android.os.Bundle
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
        findViewById<MaterialButton>(R.id.unlock).setOnClickListener { unlock() }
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
        val value = pin.text.toString()
        if (PinLockManager.verify(this, value)) {
            finish()
        } else {
            error.text = getString(R.string.pin_wrong)
            error.visibility = View.VISIBLE
            pin.setText("")
            Toast.makeText(this, R.string.pin_wrong, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        PinLockManager.lockDismissed()
        super.onDestroy()
    }
}