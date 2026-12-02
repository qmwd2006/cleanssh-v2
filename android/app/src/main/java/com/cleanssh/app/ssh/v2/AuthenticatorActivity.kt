package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar

/** TOTP accounts with one-second code refresh. */
class AuthenticatorActivity : AppCompatActivity() {
    private lateinit var adapter: TotpAdapter
    private lateinit var empty: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            adapter.update()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_authenticator)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.main_actions)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_add) {
                startActivity(android.content.Intent(this, AddAuthenticatorActivity::class.java))
                true
            } else {
                false
            }
        }
        empty = findViewById(R.id.empty)
        adapter = TotpAdapter(
            this,
            onOpen = { account ->
                startActivity(
                    android.content.Intent(this, AddAuthenticatorActivity::class.java)
                        .putExtra(AddAuthenticatorActivity.EXTRA_ACCOUNT, account.id),
                )
            },
            onCopy = { code ->
                val manager = getSystemService(ClipboardManager::class.java)
                manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.authenticator_title), code))
                Toast.makeText(this, R.string.totp_copied, Toast.LENGTH_SHORT).show()
            },
        )
        findViewById<RecyclerView>(R.id.list).apply {
            layoutManager = LinearLayoutManager(this@AuthenticatorActivity)
            adapter = this@AuthenticatorActivity.adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(16))
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onResume() {
        super.onResume()
        val accounts = TotpStore.load(this)
        val secrets = accounts.associate { it.id to TotpStore.secret(this, it.id).orEmpty() }
        adapter.submit(accounts, secrets)
        empty.isVisible = accounts.isEmpty()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }
}