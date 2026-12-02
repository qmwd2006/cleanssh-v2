package com.cleanssh.app.ssh.v2

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Full-screen PIN gate with the target app's keypad and dots. */
class LockActivity : AppCompatActivity() {
    private companion object {
        const val MIN_PIN = 4
        const val MAX_PIN = 6
    }

    private val input = StringBuilder()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var message: TextView
    private lateinit var dots: List<View>
    private var locked = false

    private val tick = object : Runnable {
        override fun run() {
            val seconds = PinLockManager.lockoutRemainingSeconds(this@LockActivity)
            if (seconds <= 0) {
                locked = false
                message.setText(R.string.lock_message)
                return
            }
            message.text = getString(R.string.lock_error_locked, seconds)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!PinLockManager.isEnabled(this)) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_lock)
        message = findViewById(R.id.lock_message)
        dots = listOf(
            findViewById(R.id.lock_dot_0),
            findViewById(R.id.lock_dot_1),
            findViewById(R.id.lock_dot_2),
            findViewById(R.id.lock_dot_3),
            findViewById(R.id.lock_dot_4),
            findViewById(R.id.lock_dot_5),
        )
        bindDigits()
        findViewById<View>(R.id.lock_key_ok).setOnClickListener { confirm() }
        findViewById<View>(R.id.lock_key_backspace).setOnClickListener { backspace() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        updateDots()
        if (PinLockManager.lockoutRemainingSeconds(this) > 0) {
            locked = true
            handler.post(tick)
        }
    }

    private fun bindDigits() {
        val ids = listOf(
            R.id.lock_key_0 to "0",
            R.id.lock_key_1 to "1",
            R.id.lock_key_2 to "2",
            R.id.lock_key_3 to "3",
            R.id.lock_key_4 to "4",
            R.id.lock_key_5 to "5",
            R.id.lock_key_6 to "6",
            R.id.lock_key_7 to "7",
            R.id.lock_key_8 to "8",
            R.id.lock_key_9 to "9",
        )
        ids.forEach { (id, digit) ->
            findViewById<View>(id).setOnClickListener { append(digit) }
        }
    }

    private fun append(digit: String) {
        if (locked || input.length >= MAX_PIN) return
        input.append(digit)
        message.setText(R.string.lock_message)
        updateDots()
        if (input.length == MAX_PIN) confirm()
    }

    private fun backspace() {
        if (locked || input.isEmpty()) return
        input.deleteCharAt(input.length - 1)
        message.setText(R.string.lock_message)
        updateDots()
    }

    private fun confirm() {
        if (locked) return
        val pin = input.toString()
        if (pin.length < MIN_PIN) {
            message.setText(R.string.lock_error_short)
            return
        }
        if (PinLockManager.verify(this, pin)) {
            finish()
            return
        }
        input.setLength(0)
        updateDots()
        if (PinLockManager.lockoutRemainingSeconds(this) > 0) {
            locked = true
            handler.post(tick)
        } else {
            message.setText(R.string.lock_error_incorrect)
        }
    }

    private fun updateDots() {
        val on = themeColor(com.google.android.material.R.attr.colorOnSurface)
        val off = themeColor(com.google.android.material.R.attr.colorOutlineVariant)
        dots.forEachIndexed { index, dot ->
            val filled = input.length > index
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (filled) on else off)
            }
            dot.alpha = if (filled) 1f else 0.45f
        }
    }

    override fun onStart() {
        super.onStart()
        if (!::message.isInitialized) return
        handler.removeCallbacks(tick)
        if (PinLockManager.lockoutRemainingSeconds(this) > 0) {
            locked = true
            input.setLength(0)
            updateDots()
            handler.post(tick)
        } else {
            locked = false
            message.setText(R.string.lock_message)
        }
    }

    override fun onPause() {
        super.onPause()
        if (::message.isInitialized) {
            input.setLength(0)
            updateDots()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::message.isInitialized) {
            handler.removeCallbacks(tick)
            input.setLength(0)
            updateDots()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }
}
