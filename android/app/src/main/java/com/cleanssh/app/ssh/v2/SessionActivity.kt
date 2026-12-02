package com.cleanssh.app.ssh.v2

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.abs

/**
 * The terminal UI. SSH chains, native tabs and retries live in [SshSessionHub], so recreating
 * this Activity (theme, locale, configuration) only re-attaches the existing sessions.
 */
class SessionActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host"
        const val EXTRA_QUICK_HOST = "quick_host"
        const val EXTRA_QUICK_PORT = "quick_port"
        const val EXTRA_QUICK_USER = "quick_user"
        const val EXTRA_QUICK_PASSWORD = "quick_password"
        const val EXTRA_QUICK_CREDENTIAL = "quick_credential"
        private const val STATE_TAB = "session_tab"
    }

    private var currentId: Long? = null
    private var volumeFontDp: Int? = null
    private var destroyed = false
    private var leaving = false
    private var service: SshSessionService? = null
    private var bound = false
    private var requestedHost: SshHost? = null
    private val hub get() = service?.hub
    private lateinit var status: TextView
    private lateinit var terminal: VtView
    private lateinit var tabBar: SshTabBar
    private lateinit var switcher: TextView
    private lateinit var subSwitch: TextView
    private lateinit var subMenu: TextView
    private var switcherExpanded = false
    private var switcherDragging = false
    private var sheetOpen = false
    private var switcherInitialized = false
    private var switcherDownX = 0f
    private var switcherDownY = 0f
    private var switcherStartX = 0f
    private var switcherStartY = 0f
    private var switcherLongPressed = false
    private val switcherHandler = Handler(Looper.getMainLooper())
    private val switcherLongPress = Runnable {
        if (!SshSettings.fabExpand(this)) {
            switcherLongPressed = true
            finish()
        }
    }
    private lateinit var overlay: View
    private lateinit var overlayMessage: TextView
    private lateinit var extraKeys: ExtraKeysView

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            AppLog.i("ssh-ui", "service connected")
            if (destroyed || isFinishing) return
            val connected = (binder as SshSessionService.LocalBinder).service
            service = connected
            bound = true
            connected.hub.setLightTheme(isLightTheme())
            connected.hub.addListener(hubListener)
            adopt(requestedHost)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            AppLog.w("ssh-ui", "service disconnected")
            service = null
            bound = false
        }
    }

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startForegroundService(Intent(this, SshSessionService::class.java))
        }

    private val pickRemotePath =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
            val path = result.data?.getStringExtra(RemoteFilePickerActivity.EXTRA_RESULT_PATH)
            if (!path.isNullOrEmpty()) {
                currentId?.let { hub?.session(it)?.write(path.toByteArray()) }
            }
        }

    private val hubListener = object : SshSessionHub.Listener {
        override fun onSessionsChanged() {
            if (!destroyed) render()
        }

        override fun onTitle(id: Long, title: String) {
            if (!destroyed) tabBar.updateTitle(id, title)
        }

        override fun onOutput(id: Long) {
            if (!destroyed) tabBar.output(id)
        }

        override fun onNotice(text: String) {
            if (!destroyed && !isFinishing) {
                Toast.makeText(this@SessionActivity, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentId = savedInstanceState?.getLong(STATE_TAB, -1L)?.takeIf { it >= 0 }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        if (intent == null) {
            AppLog.w("session", "null launch intent; savedState=${savedInstanceState != null}")
        }
        val requestedId = launchIntent.getStringExtra(EXTRA_HOST)
        requestedHost = quickHost(launchIntent) ?: requestedId?.let { SshHostStore.find(this, it) }
        buildUi()
        requestNotificationPermission()
        val serviceIntent = Intent(this, SshSessionService::class.java)
        startForegroundService(serviceIntent)
        bound = bindService(serviceIntent, connection, BIND_AUTO_CREATE)
        if (!bound) returnToHosts()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        setIntent(intent)
        val requestedId = intent.getStringExtra(EXTRA_HOST)
        requestedHost = quickHost(intent) ?: requestedId?.let { SshHostStore.find(this, it) }
        adopt(requestedHost)
    }

    private fun quickHost(intent: Intent): SshHost? {
        val address = intent.getStringExtra(EXTRA_QUICK_HOST) ?: return null
        val user = intent.getStringExtra(EXTRA_QUICK_USER).orEmpty()
        val password = intent.getStringExtra(EXTRA_QUICK_PASSWORD).orEmpty()
        val credentialId = intent.getStringExtra(EXTRA_QUICK_CREDENTIAL).orEmpty()
        val port = intent.getIntExtra(EXTRA_QUICK_PORT, 22)
        val id = "quick-${java.util.UUID.randomUUID()}"
        if (credentialId.isBlank()) {
            SshSecretStore.put(this, id, "password", password)
        }
        return SshHost(
            id = id,
            name = address,
            host = address,
            port = port,
            user = user,
            jumps = "",
            forwards = "",
            credentialId = credentialId,
        )
    }

    override fun onResume() {
        super.onResume()
        if (!::terminal.isInitialized) return
        applyKeepScreenOn()
        terminal.setFontSize(fontSizePx())
        terminal.setBellMode(SshSettings.bellMode(this).value)
        terminal.setTapShowsKeyboard(SshSettings.tapTerminalShowsKeyboard(this))
        extraKeys.setLayoutMode(SshSettings.keyboardLayout(this))
        hub?.setLightTheme(isLightTheme())
        render()
        if (SshSettings.showKeyboardOnResume(this)) {
            terminal.post {
                terminal.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(terminal, 0)
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                    adjustFont(1)
                    return true
                }
                android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    adjustFont(-1)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun adjustFont(delta: Int) {
        val host = hub?.entries()?.firstOrNull { it.id == currentId }?.host
        val base = volumeFontDp
            ?: host?.fontSizeDp?.takeIf { it > 0 }
            ?: SshSettings.fontSizeDp(this)
        val next = (base + delta).coerceIn(SshSettings.FONT_SIZE_MIN_DP, SshSettings.FONT_SIZE_MAX_DP)
        if (next == base) return
        volumeFontDp = next
        if (host != null && SshHostStore.find(this, host.id) != null) {
            SshHostStore.upsert(this, host.copy(fontSizeDp = next))
        } else {
            SshSettings.setFontSizeDp(this, next)
        }
        if (::terminal.isInitialized) {
            terminal.setFontSize(
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    next.toFloat(),
                    resources.displayMetrics,
                ),
            )
        }
    }

    private fun applyKeepScreenOn() {
        if (SshSettings.keepScreenOn(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun fontSizePx(host: SshHost? = null): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        (host?.fontSizeDp?.takeIf { it > 0 } ?: SshSettings.fontSizeDp(this)).toFloat(),
        resources.displayMetrics,
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        setContentView(R.layout.activity_session)
        val tabHost = findViewById<FrameLayout>(R.id.tab_bar_host)
        val terminalInner = findViewById<FrameLayout>(R.id.terminal_inner)
        val keysHost = findViewById<FrameLayout>(R.id.extra_keys_host)
        tabBar = SshTabBar(this, Tabs())
        status = findViewById<TextView>(R.id.status).apply {
            setText(R.string.ssh_connecting)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            contentDescription = getString(R.string.ssh_reconnect)
            setOnClickListener { reconnectCurrent() }
        }
        extraKeys = ExtraKeysView(this, Keys(), SshSettings.keyboardLayout(this))
        tabBar.visibility = View.GONE
        switcher = TextView(this).apply {
            text = "⋮"
            gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            background = AppCompatResources.getDrawable(this@SessionActivity, R.drawable.bg_session_switcher)
            contentDescription = getString(R.string.session_switcher_btn_desc)
            elevation = dp(4).toFloat()
            isClickable = true
            isFocusable = true
        }
        subSwitch = TextView(this).apply {
            text = "→"
            gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            background = AppCompatResources.getDrawable(this@SessionActivity, R.drawable.bg_session_switcher)
            contentDescription = getString(R.string.switch_connection)
            elevation = dp(3).toFloat()
            isClickable = true
            isFocusable = true
            alpha = 0f
            visibility = View.GONE
        }
        subMenu = TextView(this).apply {
            text = "≡"
            gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            background = AppCompatResources.getDrawable(this@SessionActivity, R.drawable.bg_session_switcher)
            contentDescription = getString(R.string.session_menu)
            elevation = dp(3).toFloat()
            isClickable = true
            isFocusable = true
            alpha = 0f
            visibility = View.GONE
        }
        terminal = VtView(this, Host()).apply {
            setBackgroundColor(getColor(R.color.terminal_background))
            setFontSize(fontSizePx())
            isFocusable = true
            isFocusableInTouchMode = true
        }
        tabHost.addView(tabBar)
        keysHost.addView(extraKeys)
        val margin = dp(SshSettings.terminalMarginDp(this@SessionActivity))
        terminalInner.setPadding(margin, margin, margin, margin)
        terminalInner.addView(
            terminal,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP,
            ),
        )
        terminalInner.addView(
            switcher,
            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply {
                setMargins(0, 0, 0, 0)
            },
        )
        terminalInner.addView(
            subSwitch,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.START).apply {
                setMargins(0, 0, 0, 0)
            },
        )
        terminalInner.addView(
            subMenu,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.START).apply {
                setMargins(0, 0, 0, 0)
            },
        )
        switcher.setOnTouchListener { _, event -> onSwitcherTouch(event) }
        subSwitch.setOnClickListener {
            collapseSwitcher()
            finish()
        }
        subMenu.setOnClickListener {
            collapseSwitcher()
            showMenu(subMenu)
        }
        terminalInner.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            clampSwitcherToBounds(v)
            if (!switcherInitialized) applySwitcherSavedPosition(v)
        }
        switcher.post {
            val parent = switcher.parent as? View
            if (parent != null) {
                clampSwitcherToBounds(parent)
                if (!switcherInitialized) applySwitcherSavedPosition(parent)
                updateSwitcherVisibility()
            }
        }
        var downX = 0f
        var downY = 0f
        var downAt = 0L
        terminal.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downAt = event.eventTime
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    val swipeMode = SshSettings.horizontalSwipeMode(this@SessionActivity)
                    if (swipeMode != SshSettings.HorizontalSwipeMode.DISABLED &&
                        event.eventTime - downAt < 500L &&
                        abs(dx) > dp(48) &&
                        abs(dx) > abs(dy) * 1.5f
                    ) {
                        val toRight = dx > 0
                        val data = when (swipeMode) {
                            SshSettings.HorizontalSwipeMode.IRSSI ->
                                byteArrayOf(if (toRight) 0x0e else 0x10)
                            SshSettings.HorizontalSwipeMode.WEECHAT ->
                                (if (toRight) "\u001b[1;3C" else "\u001b[1;3D").toByteArray()
                            SshSettings.HorizontalSwipeMode.TMUX ->
                                byteArrayOf(0x02, (if (toRight) 'n' else 'p').code.toByte())
                            SshSettings.HorizontalSwipeMode.SCREEN ->
                                byteArrayOf(0x01, (if (toRight) 'n' else 'p').code.toByte())
                            else -> null
                        }
                        data?.let { currentId?.let { id -> hub?.session(id)?.write(it) } }
                    }
                }
            }
            false
        }
        val overlayView = findViewById<View>(R.id.connecting_overlay)
        overlay = overlayView
        overlayMessage = overlayView.findViewById(R.id.overlay_message)
        overlayView.findViewById<com.google.android.material.button.MaterialButton>(R.id.overlay_retry)
            .setOnClickListener { currentId?.let { hub?.reconnect(it) } }
        overlayView.findViewById<com.google.android.material.button.MaterialButton>(R.id.overlay_cancel)
            .setOnClickListener {
                currentId?.let(::closeTab)
            }
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val bottom = if (SshSettings.lockTerminalHeight(this@SessionActivity)) {
                bars.bottom
            } else {
                maxOf(bars.bottom, imeBottom)
            }
            view.setPadding(bars.left, bars.top, bars.right, bottom)
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (switcherExpanded) {
                    collapseSwitcher()
                    return
                }
                val id = currentId
                if (id == null) {
                    finish()
                    return
                }
                val connected = hub?.entries()?.firstOrNull { it.id == id }?.state ==
                    getString(R.string.ssh_connected)
                if (!connected) {
                    val h = hub
                    if (h != null) h.close(id) else finish()
                    return
                }
                MaterialAlertDialogBuilder(this@SessionActivity)
                    .setMessage(R.string.keep_session_running)
                    .setPositiveButton(R.string.disconnect_and_close) { _, _ ->
                        val h = hub
                        if (h != null) h.close(id) else finish()
                    }
                    .setNegativeButton(R.string.background_session) { _, _ -> finish() }
                    .show()
            }
        })
        terminal.post { terminal.requestFocus() }
    }

    private fun switcherMaxX(parent: View): Float =
        maxOf(
            0,
            parent.width - parent.paddingLeft - parent.paddingRight -
                switcher.width - dp(2),
        ).toFloat()

    private fun switcherMaxY(parent: View): Float =
        maxOf(
            0,
            parent.height - parent.paddingTop - parent.paddingBottom - switcher.height,
        ).toFloat()

    private fun clampFloat(value: Float, min: Float, max: Float): Float =
        maxOf(min, minOf(max, value))

    private fun updateSwitcherVisibility() {
        if (!::switcher.isInitialized) return
        val overlayVisible = ::overlay.isInitialized && overlay.visibility == View.VISIBLE
        switcher.visibility = if (sheetOpen || overlayVisible) View.GONE else View.VISIBLE
    }

    private fun clampSwitcherToBounds(parent: View) {
        if (!::switcher.isInitialized || parent.width <= 0 || parent.height <= 0) return
        val nx = clampFloat(switcher.translationX, dp(2).toFloat(), switcherMaxX(parent))
        val ny = clampFloat(switcher.translationY, 0f, switcherMaxY(parent))
        if (nx != switcher.translationX || ny != switcher.translationY) {
            switcher.translationX = nx
            switcher.translationY = ny
        }
    }

    private fun applySwitcherSavedPosition(parent: View) {
        if (switcherInitialized || switcher.width <= 0 ||
            parent.width <= 0 || parent.height <= 0
        ) {
            return
        }
        val sx = SshSettings.switcherX(this)
        val sy = SshSettings.switcherY(this)
        if (sx >= 0 && sy >= 0) {
            switcher.translationX = clampFloat(sx.toFloat(), dp(2).toFloat(), switcherMaxX(parent))
            switcher.translationY = clampFloat(sy.toFloat(), 0f, switcherMaxY(parent))
        } else {
            switcher.translationX = maxOf(dp(2).toFloat(), switcherMaxX(parent) - dp(14))
            switcher.translationY = minOf(parent.height * 0.55f, switcherMaxY(parent))
        }
        switcherInitialized = true
    }

    private fun saveSwitcherPosition() {
        if (!::switcher.isInitialized || !switcherInitialized) return
        SshSettings.setSwitcherPosition(
            this,
            Math.round(switcher.translationX),
            Math.round(switcher.translationY),
        )
    }

    private fun onSwitcherTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                switcherDragging = false
                switcherLongPressed = false
                switcherDownX = event.rawX
                switcherDownY = event.rawY
                switcherStartX = switcher.translationX
                switcherStartY = switcher.translationY
                switcherHandler.postDelayed(switcherLongPress, 500L)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - switcherDownX
                val dy = event.rawY - switcherDownY
                if (!switcherDragging && Math.hypot(dx.toDouble(), dy.toDouble()) > 16.0) {
                    switcherDragging = true
                    switcherHandler.removeCallbacks(switcherLongPress)
                    if (switcherExpanded) collapseSwitcher()
                }
                if (switcherDragging) {
                    val parent = switcher.parent as? View
                    if (parent != null) {
                        switcher.translationX =
                            clampFloat(switcherStartX + dx, dp(2).toFloat(), switcherMaxX(parent))
                        switcher.translationY =
                            clampFloat(switcherStartY + dy, 0f, switcherMaxY(parent))
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                switcherHandler.removeCallbacks(switcherLongPress)
                if (switcherDragging) {
                    snapSwitcher()
                } else if (switcherLongPressed) {
                    switcherLongPressed = false
                } else if (!SshSettings.fabExpand(this)) {
                    collapseSwitcher()
                    showMenu(switcher)
                } else if (switcherExpanded) {
                    collapseSwitcher()
                } else {
                    expandSwitcher()
                }
            }
            MotionEvent.ACTION_CANCEL -> switcherHandler.removeCallbacks(switcherLongPress)
        }
        return true
    }

    private fun expandSwitcher() {
        if (switcherExpanded) return
        switcherExpanded = true
        val baseX = switcher.translationX
        val baseY = switcher.translationY
        val step = dp(44).toFloat()
        subSwitch.translationX = baseX + (switcher.width - dp(36)) / 2f
        subSwitch.translationY = baseY - step
        subSwitch.alpha = 0f
        subSwitch.visibility = View.VISIBLE
        subMenu.translationX = baseX + (switcher.width - dp(36)) / 2f
        subMenu.translationY = baseY - step * 2
        subMenu.alpha = 0f
        subMenu.visibility = View.VISIBLE
        subSwitch.animate().alpha(1f).setDuration(150).start()
        subMenu.animate().alpha(1f).setDuration(150).setStartDelay(50).start()
        switcher.animate().rotation(45f).setDuration(150).start()
    }

    private fun collapseSwitcher() {
        if (!switcherExpanded) return
        switcherExpanded = false
        subSwitch.animate().alpha(0f).setDuration(120)
            .withEndAction { subSwitch.visibility = View.GONE }.start()
        subMenu.animate().alpha(0f).setDuration(120)
            .withEndAction { subMenu.visibility = View.GONE }.start()
        switcher.animate().rotation(0f).setDuration(150).start()
    }

    private fun snapSwitcher() {
        val parent = switcher.parent as? View ?: return
        val centerX = switcher.translationX + switcher.width / 2f
        val targetX = if (centerX < parent.width / 2f) dp(2).toFloat() else switcherMaxX(parent)
        switcher.animate().translationX(targetX).setDuration(180)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .withEndAction { saveSwitcherPosition() }.start()
    }

    private fun adopt(host: SshHost?) {
        val h = hub ?: return
        if (destroyed || isFinishing) return
        if (currentId == null) currentId = h.current()
        val entries = h.entries()
        if (entries.isEmpty()) {
            if (host == null) {
                returnToHosts()
                return
            }
            currentId = h.open(host)
        } else {
            val existing = host?.let { requested -> entries.firstOrNull { it.host.id == requested.id } }
            if (existing != null) {
                currentId = existing.id
            } else if (host != null) {
                currentId = h.open(host)
            }
        }
        render()
    }

    private fun render() {
        if (destroyed || isFinishing) return
        val h = hub ?: return
        val entries = h.entries()
        if (entries.isEmpty()) {
            returnToHosts()
            return
        }
        val entry = entries.firstOrNull { it.id == currentId } ?: entries.last()
        currentId = entry.id
        h.setCurrent(entry.id)
        tabBar.render(entries.map { SshTabBar.Entry(it.id, it.title) }, currentId)
        terminal.attach(h.session(entry.id))
        terminal.setFontSize(fontSizePx(entry.host))
        status.visibility = View.GONE
        val connected = entry.state == getString(R.string.ssh_connected)
        overlay.visibility = if (connected) View.GONE else View.VISIBLE
        overlayMessage.text = entry.state
        updateSwitcherVisibility()
    }

    private fun openTab(host: SshHost) {
        val h = hub ?: return
        currentId = h.open(host)
        render()
    }

    private fun selectTab(id: Long) {
        currentId = id
        volumeFontDp = null
        render()
    }

    private fun closeTab(id: Long) {
        val h = hub ?: return
        h.close(id)
        if (h.entries().isEmpty()) {
            returnToHosts()
            return
        }
        if (currentId == id) currentId = null
        render()
    }

    private fun returnToHosts() {
        if (leaving) return
        leaving = true
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_KEEP_LIST, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    private fun reconnectCurrent() {
        currentId?.let { hub?.reconnect(it) }
    }

    private fun chooseHost() {
        val hosts = SshHostStore.load(this)
        if (hosts.isEmpty()) {
            Toast.makeText(this, R.string.ssh_empty, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ssh_hosts)
            .setItems(hosts.map { "${it.name}  ${it.user}@${it.host}:${it.port}" }.toTypedArray()) { _, which ->
                openTab(hosts[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun listTabs() {
        val entries = hub?.entries() ?: return
        if (entries.isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ssh_tabs)
            .setItems(entries.map { it.title }.toTypedArray()) { _, which ->
                selectTab(entries[which].id)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSwitcher() {
        collapseSwitcher()
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        sheetOpen = true
        switcher.visibility = View.GONE
        dialog.setOnDismissListener {
            sheetOpen = false
            updateSwitcherVisibility()
        }
        val view = layoutInflater.inflate(R.layout.session_switcher, FrameLayout(this), false)
        dialog.setContentView(view)
        val list = view.findViewById<LinearLayout>(R.id.sessions)
        hub?.entries().orEmpty().forEach { entry ->
            list.addView(TextView(this).apply {
                text = entry.title
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(
                    themeColor(
                        if (entry.id == currentId) {
                            androidx.appcompat.R.attr.colorPrimary
                        } else {
                            com.google.android.material.R.attr.colorOnSurface
                        },
                    ),
                )
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = touchFeedback()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    selectTab(entry.id)
                }
            })
        }
        view.findViewById<TextView>(R.id.new_tab).setOnClickListener {
            dialog.dismiss()
            chooseHost()
        }
        view.findViewById<TextView>(R.id.hosts).setOnClickListener {
            dialog.dismiss()
            startActivity(
                Intent(this@SessionActivity, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_KEEP_LIST, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        view.findViewById<TextView>(R.id.menu).setOnClickListener {
            dialog.dismiss()
            switcher.post { showMenu(switcher) }
        }
        dialog.show()
    }

    private fun showMenu(anchor: View) {
        val id = currentId ?: return
        collapseSwitcher()
        sheetOpen = true
        switcher.visibility = View.GONE
        MenuSheet.show(
            this,
            getString(R.string.terminal),
            listOf(
                MenuSheet.Item(R.drawable.ic_copy, R.string.copy_whole_session) {
                    copyWholeSession(id)
                },
                MenuSheet.Item(R.drawable.ic_paste, R.string.paste) { pasteClipboard(id) },
                MenuSheet.Item(R.drawable.ic_download, R.string.download_file_to_device) {
                    openRemoteFiles(id)
                },
                MenuSheet.Item(R.drawable.ic_upload, R.string.upload_file_to_remote) {
                    openRemoteFiles(id)
                },
                MenuSheet.Item(R.drawable.ic_file, R.string.send_file_to_remote) {
                    openRemoteFiles(id)
                },
                MenuSheet.Item(R.drawable.ic_eye, R.string.preview_remote_file) {
                    openRemoteFiles(id)
                },
                MenuSheet.Item(R.drawable.ic_file, R.string.send_remote_path) {
                    openRemotePath(id)
                },
                MenuSheet.Item(R.drawable.ic_file, R.string.save_transcript) {
                    showTranscript(id)
                },
                MenuSheet.Item(R.drawable.ic_share, R.string.share_transcript) {
                    shareTranscript(id)
                },
                MenuSheet.Item(
                    R.drawable.ic_accept,
                    R.string.keep_screen_on,
                    SshSettings.keepScreenOn(this),
                ) {
                    SshSettings.setKeepScreenOn(this, !SshSettings.keepScreenOn(this))
                    applyKeepScreenOn()
                },
                MenuSheet.Item(R.drawable.ic_terminal, R.string.nav_snippets) {
                    showSnippets(id)
                },
                MenuSheet.Item(R.drawable.ic_clear, R.string.clear) { clearTerminal(id) },
            ),
            onDismiss = {
                sheetOpen = false
                updateSwitcherVisibility()
            },
        )
    }

    private fun transcriptText(id: Long): String? =
        hub?.session(id)?.let { VtNative.transcript(it.tab) }

    private fun copyWholeSession(id: Long) {
        showTranscript(id)
    }

    private fun pasteClipboard(id: Long) {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return
        val text = clip.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isEmpty()) return
        terminal.pasteText(text)
        terminal.requestFocus()
    }

    private fun shareTranscript(id: Long) {
        val text = transcriptText(id).orEmpty()
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.transcript_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.terminal))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_transcript)))
    }

    private fun openRemoteFiles(id: Long) {
        val host = hub?.entries()?.firstOrNull { it.id == id }?.host
        if (host == null || SshHostStore.find(this, host.id) == null) {
            Toast.makeText(this, R.string.remote_files_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(
            Intent(this, RemoteFilePickerActivity::class.java)
                .putExtra(RemoteFilePickerActivity.EXTRA_HOST, host.id),
        )
    }

    private fun openRemotePath(id: Long) {
        val host = hub?.entries()?.firstOrNull { it.id == id }?.host
        if (host == null || SshHostStore.find(this, host.id) == null) {
            Toast.makeText(this, R.string.remote_files_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        pickRemotePath.launch(
            Intent(this, RemoteFilePickerActivity::class.java)
                .putExtra(RemoteFilePickerActivity.EXTRA_HOST, host.id)
                .putExtra(RemoteFilePickerActivity.EXTRA_PICK_PATH, true),
        )
    }

    private fun clearTerminal(id: Long) {
        val session = hub?.session(id) ?: return
        VtNative.clear(session.tab)
        terminal.invalidate()
    }

    private fun showTranscript(id: Long) {
        val text = transcriptText(id)
        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.transcript_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val file = java.io.File(cacheDir, "transcript-${System.nanoTime()}.txt")
        file.writeText(text)
        val title = hub?.entries()?.firstOrNull { it.id == id }?.title ?: "transcript"
        startActivity(
            Intent(this, TranscriptActivity::class.java)
                .putExtra(TranscriptActivity.EXTRA_PATH, file.path)
                .putExtra(TranscriptActivity.EXTRA_NAME, "$title.txt"),
        )
    }

    private fun showSnippets(id: Long) {
        val items = mutableListOf(
            MenuSheet.Item(R.drawable.ic_add, R.string.snippet_new) {
                val text = transcriptText(id).orEmpty().trim().take(64 * 1024)
                startActivity(
                    Intent(this, SnippetEditorActivity::class.java)
                        .putExtra(SnippetEditorActivity.EXTRA_COMMAND, text),
                )
            },
        )
        SshSnippetStore.load(this)
            .sortedBy { it.name.lowercase() }
            .forEach { snippet ->
                items += MenuSheet.Item(
                    R.drawable.ic_terminal,
                    0,
                    labelText = snippet.name,
                ) {
                    hub?.session(id)?.write((snippet.command.trimEnd() + "\r").toByteArray())
                }
            }
        MenuSheet.show(this, getString(R.string.snippets_title), items)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_TAB, currentId ?: -1L)
    }

    override fun onDestroy() {
        AppLog.i("ssh-ui", "onDestroy finishing=$isFinishing changing=$isChangingConfigurations")
        destroyed = true
        val h = hub
        h?.removeListener(hubListener)
        if (::terminal.isInitialized) terminal.attach(null)
        // Only stop the service when this activity actually holds the hub and it is empty.
        // A null hub means binding was not established yet; stopping there can kill a live session.
        if (h != null && h.entries().isEmpty()) {
            stopService(Intent(this, SshSessionService::class.java))
        }
        if (bound) {
            unbindService(connection)
            bound = false
        }
        service = null
        super.onDestroy()
    }

    private inner class Tabs : SshTabBar.Target {
        override fun listTabs() = showSwitcher()

        override fun select(id: Long) = selectTab(id)

        override fun closeCurrent() {
            currentId?.let(::closeTab)
        }

        override fun newTab() = chooseHost()

        override fun hosts() {
            startActivity(
                Intent(this@SessionActivity, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_KEEP_LIST, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }

        override fun menu(anchor: View) = showMenu(anchor)
    }

    private inner class Keys : ExtraKeysView.Target {
        override fun key(keyCode: Int) {
            terminal.press(keyCode)
            terminal.requestFocus()
        }

        override fun text(text: String) {
            terminal.type(text)
            terminal.requestFocus()
        }

        override fun notice(text: String) {
            Toast.makeText(this@SessionActivity, text, Toast.LENGTH_SHORT).show()
        }
    }

    private inner class Host : VtView.Host {
        override fun onGrid(cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
            currentId?.let { hub?.resize(it, cols, rows, cellWidth, cellHeight) }
        }

        override fun onInput(data: ByteArray) {
            currentId?.let { hub?.session(it)?.write(data) }
        }

        override fun onFocus(session: TerminalSession, data: ByteArray) {
            session.write(data)
        }

        override fun onZoom(fontPx: Int) = Unit

        override val ctrl: Boolean get() = extraKeys.ctrl
        override val alt: Boolean get() = extraKeys.alt
        override val shift: Boolean get() = extraKeys.shift

        override fun modifiersUsed() = extraKeys.modifiersUsed()

        override fun onLink(uri: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
            } catch (_: ActivityNotFoundException) {
                // No browser
            }
        }

        override fun onSearchCount(total: Int, selected: Int) = Unit
    }
}