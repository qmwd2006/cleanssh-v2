package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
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
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_authenticator)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }
        val fab = com.google.android.material.floatingactionbutton.FloatingActionButton(this).apply {
            setImageResource(R.drawable.ic_add)
            contentDescription = getString(R.string.totp_new)
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest),
            )
            imageTintList = android.content.res.ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorOnSurface),
            )
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(56), dp(56), android.view.Gravity.BOTTOM or android.view.Gravity.END).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            }
            setOnClickListener {
                startActivity(android.content.Intent(this@AuthenticatorActivity, AddAuthenticatorActivity::class.java))
            }
        }
        (findViewById<android.view.View>(R.id.list).parent as android.view.ViewGroup).addView(fab)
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
            onLongPress = ::showAccountSheet,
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

    private fun showAccountSheet(account: TotpAccount) {
        MenuSheet.show(
            this,
            account.account.ifBlank { account.issuer },
            listOf(
                MenuSheet.Item(R.drawable.ic_question, R.string.authenticator_verify) {
                    verifyCode(account)
                },
                MenuSheet.Item(R.drawable.ic_delete, R.string.ssh_delete) {
                    confirmDelete(account)
                },
            ),
        )
    }

    private fun verifyCode(account: TotpAccount) {
        val input = EditText(this).apply {
            hint = getString(R.string.authenticator_verify_input)
            inputType = InputType.TYPE_CLASS_NUMBER
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            setSingleLine()
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.authenticator_verify_title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val secret = TotpStore.secret(this, account.id).orEmpty()
                val expected = TotpGenerator.code(
                    secret,
                    System.currentTimeMillis() / 1000,
                    account.digits,
                    account.period,
                    account.algorithm,
                )
                val ok = secret.isNotEmpty() && input.text.toString().trim() == expected
                Toast.makeText(
                    this,
                    if (ok) R.string.authenticator_verify_ok else R.string.authenticator_verify_bad,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(account: TotpAccount) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.totp_delete)
            .setMessage(account.account)
            .setPositiveButton(R.string.totp_delete) { _, _ ->
                TotpStore.delete(this, account.id)
                onResume()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}