package io.github.sahakarya

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Sahakarya companion screen: status, setup checklist, pairing and activity. */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_STOP = "stop"
    }

    private lateinit var prefs: Prefs

    // Palette (light / dark, accent follows the system colour on Android 12+)
    private var dark = false
    private var bg = 0; private var surface = 0; private var border = 0
    private var textCol = 0; private var muted = 0; private var accent = 0; private var onAccent = 0
    private val green = Color.parseColor("#16A34A")
    private val amber = Color.parseColor("#D97706")
    private val red = Color.parseColor("#DC2626")

    private lateinit var pill: TextView
    private lateinit var subtitle: TextView
    private lateinit var toggle: Switch
    private lateinit var statusText: TextView
    private lateinit var checklist: LinearLayout
    private lateinit var logBox: LinearLayout
    private lateinit var urlInput: EditText
    private lateinit var idInput: EditText
    private lateinit var keyInput: EditText
    private lateinit var testResult: TextView

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { refresh() }
    }

    private val onToggle = CompoundButton.OnCheckedChangeListener { _, checked ->
        if (checked) {
            val problem = when {
                !prefs.paired -> "Pair this device first (Connection below)."
                !serviceEnabled() -> "Turn on the Sahakarya accessibility service first."
                else -> null
            }
            if (problem != null) {
                toast(problem)
                setToggle(false)
                return@OnCheckedChangeListener
            }
        }
        prefs.enabled = checked
        prefs.status = if (checked) "Connecting…" else "Remote control is off"
    }

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        handleStop(intent)
        setupPalette()
        requestWindowFeature(Window.FEATURE_NO_TITLE) // no extra title bar above our own header
        setContentView(buildUi())
        setupWindow() // must run after setContentView: the window decor has to exist first
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleStop(intent)
    }

    override fun onResume() {
        super.onResume()
        prefs.register(prefListener)
        refresh()
        Updates.checkAndPrompt(this, prefs.relayUrl)
    }

    override fun onPause() {
        super.onPause()
        prefs.unregister(prefListener)
    }

    private fun handleStop(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_STOP, false) == true) {
            prefs.enabled = false
            prefs.status = "Remote control is off"
        }
    }

    // ---------- look & feel ----------

    private fun setupPalette() {
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (dark) {
            bg = Color.parseColor("#0E1117"); surface = Color.parseColor("#171B24")
            border = Color.parseColor("#262C3A"); textCol = Color.parseColor("#E8EAF0")
            muted = Color.parseColor("#98A0B3")
        } else {
            bg = Color.parseColor("#F6F7FB"); surface = Color.WHITE
            border = Color.parseColor("#E3E6EE"); textCol = Color.parseColor("#141824")
            muted = Color.parseColor("#626B80")
        }
        accent = if (Build.VERSION.SDK_INT >= 31) {
            getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
        } else {
            Color.parseColor(if (dark) "#818CF8" else "#4F46E5")
        }
        onAccent = if (dark) Color.parseColor("#0E1117") else Color.WHITE
    }

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else lightBars, lightBars)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radius: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }

    private fun text(t: String, size: Float = 15f, color: Int = textCol, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun card(title: String, vararg kids: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(surface, 18, border)
        setPadding(dp(18), dp(16), dp(18), dp(18))
        layoutParams = lp(top = 14)
        addView(text(title, 13f, muted, bold = true).apply { letterSpacing = 0.06f; setAllCaps(true) })
        kids.forEach { addView(it) }
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (primary) onAccent else textCol)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        val shape = rounded(if (primary) accent else surface, 12, if (primary) null else border)
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(40, 128, 128, 128)), shape, null)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun input(hint: String, value: String, variation: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or variation
        textSize = 15f
        setTextColor(textCol)
        setHintTextColor(muted)
        background = rounded(bg, 12, border)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = lp(top = 6)
    }

    private fun label(t: String) = text(t, 13f, muted).apply { layoutParams = lp(top = 12) }

    // ---------- screen ----------

    private fun buildUi(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(28))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = lp(top = 8)
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(text("Sahakarya", 26f, textCol, bold = true))
            subtitle = text("", 14f, muted)
            addView(subtitle)
        }
        pill = text("", 13f, textCol, bold = true).apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        header.addView(titles)
        header.addView(pill)
        content.addView(header)

        // Remote control
        toggle = Switch(this).apply {
            text = "Let AI control this device"
            textSize = 16f
            setTextColor(textCol)
            setPadding(0, dp(10), 0, dp(4))
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(accent, if (dark) muted else Color.WHITE))
            trackTintList = ColorStateList(states, intArrayOf(Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent)), border))
        }
        statusText = text("", 14f, muted).apply { layoutParams = lp(top = 4) }
        val remote = card(
            "Remote control", toggle, statusText,
            text("Any connected AI (Claude, Gemini…) can use it while this is on. Stays on until you turn it off. Tip: add the Sahakarya tile to Quick Settings for one-tap on/off.", 13f, muted).apply { layoutParams = lp(top = 6) },
        )

        // Setup checklist
        checklist = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val setup = card("Setup", checklist)

        // Connection
        urlInput = input("Relay URL", prefs.relayUrl, InputType.TYPE_TEXT_VARIATION_URI)
        idInput = input("phone or tablet", prefs.deviceId, InputType.TYPE_TEXT_VARIATION_NORMAL)
        keyInput = input("Paste the key from the dashboard", prefs.deviceKey, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        testResult = text("", 14f, muted).apply { layoutParams = lp(top = 10) }
        val connection = card(
            "Connection",
            label("Relay URL"), urlInput,
            label("Device ID"), idInput,
            label("Device key"), keyInput,
            button("Save & test connection", true) { saveAndTest() }.apply { layoutParams = lp(top = 16) },
            testResult,
        )

        // Activity
        logBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = lp(top = 6) }
        val activity = card("Recent activity", logBox)

        // Phone: one column. Tablet: two columns.
        if (resources.configuration.smallestScreenWidthDp >= 600) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun column(vararg v: View) = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                v.forEach { addView(it) }
            }
            row.addView(column(remote, setup).apply { (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(8) })
            row.addView(column(connection, activity).apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(8) })
            content.addView(row)
        } else {
            listOf(remote, setup, connection, activity).forEach { content.addView(it) }
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            addView(content)
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        return scroll
    }

    // ---------- state ----------

    private fun refresh() {
        val on = prefs.enabled
        val status = prefs.status
        subtitle.text = when {
            prefs.deviceName.isNotBlank() -> "${prefs.deviceName} · ${prefs.deviceId}"
            prefs.deviceId.isNotBlank() -> "Device: ${prefs.deviceId}"
            else -> "Not paired yet"
        }
        val (pillText, pillColor) = when {
            !on -> "Off" to muted
            status.startsWith("Online") || status.startsWith("Running") || status.startsWith("Done") -> "Connected" to green
            status.startsWith("Connection problem") -> "Problem" to red
            else -> "Connecting" to amber
        }
        pill.text = "●  $pillText"
        pill.setTextColor(pillColor)
        pill.background = rounded(Color.argb(30, Color.red(pillColor), Color.green(pillColor), Color.blue(pillColor)), 999)

        setToggle(on)
        statusText.text = status.ifEmpty { "Remote control is off" }
        statusText.setTextColor(if (status.startsWith("Connection problem")) red else muted)

        renderChecklist()
        renderLog()
    }

    private fun setToggle(on: Boolean) {
        toggle.setOnCheckedChangeListener(null)
        toggle.isChecked = on
        toggle.setOnCheckedChangeListener(onToggle)
    }

    private fun renderChecklist() {
        checklist.removeAllViews()
        val service = serviceEnabled()
        row("Paired with relay", prefs.paired && prefs.deviceName.isNotBlank(),
            "Enter the device ID and key below, then test") { idInput.requestFocus() }
        row("Accessibility service", service, "Settings → Accessibility → Sahakarya → On") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        if (!service && Build.VERSION.SDK_INT >= 33) {
            row("Allow restricted settings", false,
                "Only if the switch is greyed out: App info → ⋮ → Allow restricted settings", warnOnly = true) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
        row("Notifications", notificationsOk(), "Shows when an AI is in control") { askNotifications() }
        if (Build.VERSION.SDK_INT >= 33) {
            val p = getSharedPreferences("sahakarya", MODE_PRIVATE)
            row("Quick Settings tile", p.getBoolean("tileAdded", false),
                "Add Sahakarya next to Wi-Fi and Bluetooth for one-tap on/off", warnOnly = true) { askAddTile() }
        }
        row("Battery: no restrictions", batteryOk(), "Stops the system from pausing Sahakarya") { askBattery() }
        // Some makers (e.g. OnePlus/OPPO/realme, Lenovo) have their own extra battery killers Android can't report on.
        val maker = Build.MANUFACTURER.lowercase()
        val tip = when {
            maker in setOf("oneplus", "oppo", "realme") ->
                "Battery → Advanced: turn off Deep optimization and Sleep standby optimization. Then lock Sahakarya in Recents (pull its card down)."
            maker == "lenovo" -> "App info → Battery → Unrestricted. Then lock Sahakarya in Recents."
            else -> null
        }
        if (tip != null) {
            val p = getSharedPreferences("sahakarya", MODE_PRIVATE)
            row("Phone maker battery settings", p.getBoolean("oemTipDone", false), tip, warnOnly = true) {
                p.edit().putBoolean("oemTipDone", true).apply()
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun row(title: String, ok: Boolean, hint: String, warnOnly: Boolean = false, action: () -> Unit) {
        val color = if (ok) green else if (warnOnly) muted else amber
        val icon = text(if (ok) "✓" else "!", 14f, color, bold = true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.argb(32, Color.red(color), Color.green(color), Color.blue(color)), 999)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) }
        }
        val words = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(text(title, 15f, textCol, bold = true))
            if (!ok) addView(text(hint, 13f, muted))
        }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            addView(icon)
            addView(words)
            if (!ok) {
                addView(text("Fix ›", 14f, accent, bold = true))
                background = RippleDrawable(ColorStateList.valueOf(Color.argb(30, 128, 128, 128)), null, null)
                setOnClickListener { action() }
            }
        }
        checklist.addView(r)
    }

    private fun renderLog() {
        logBox.removeAllViews()
        val lines = prefs.log
        if (lines.isEmpty()) {
            logBox.addView(text("Nothing yet. Commands from your AI will appear here.", 14f, muted).apply { layoutParams = lp(top = 4) })
            return
        }
        lines.take(15).forEachIndexed { i, item -> logBox.addView(logRow(item, first = i == 0)) }
    }

    /** Icon + plain-words sentence for one activity entry, e.g. "Opened YouTube". */
    private fun friendly(item: Prefs.LogItem): Pair<String, String> {
        val d = item.detail.trim()
        val unquoted = d.removeSurrounding("\"")
        val count = d.removeSurrounding("(", ")").substringBefore(' ')
        return when (item.action) {
            "tap" -> "●" to "Tapped the screen"
            "long_press" -> "●" to "Pressed and held"
            "tap_text" -> "●" to "Tapped “$unquoted”"
            "swipe" -> "↕" to "Scrolled"
            "type_text" -> "Aa" to "Typed $count characters"
            "press_key" -> "↵" to "Pressed ${d.replace('_', ' ').replaceFirstChar { it.uppercase() }}"
            "open_app" -> "▢" to "Opened $d"
            "list_apps" -> "☰" to "Checked your apps"
            "screenshot" -> "◎" to "Looked at the screen"
            "read_screen" -> "≡" to "Read the screen"
            "do_steps" -> "⋯" to "Did $count steps in one go"
            "tap_element" -> "●" to "Tapped a button"
            "open_url" -> "↗" to if (d.isNotEmpty()) "Opened a link ($d)" else "Opened a link"
            "play_youtube" -> "▶" to if (count == "1" || count.isEmpty()) "Played a YouTube video" else "Played $count YouTube videos"
            "stop" -> "■" to "You pressed Stop"
            else -> "•" to d.ifEmpty { item.action } // entries saved by older versions
        }
    }

    private fun logRow(item: Prefs.LogItem, first: Boolean): View {
        val (glyph, words) = friendly(item)
        val tint = when {
            !item.ok -> red
            item.action == "stop" -> amber
            else -> accent
        }
        val icon = text(glyph, 15f, tint, bold = true).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.argb(30, Color.red(tint), Color.green(tint), Color.blue(tint)), 10)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(12) }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(text(words, 15f, textCol).apply { maxLines = 2 })
            val by = if (item.ai.isNotBlank()) "by ${item.ai}" else ""
            val note = listOf(if (!item.ok) "Didn't work" else "", by).filter { it.isNotEmpty() }.joinToString(" · ")
            if (note.isNotEmpty()) addView(text(note, 13f, if (!item.ok) red else muted))
        }
        val time = text(item.time, 13f, muted).apply { setPadding(dp(8), 0, 0, 0) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            layoutParams = lp(top = if (first) 2 else 0)
            addView(icon)
            addView(body)
            addView(time)
        }
    }

    // ---------- actions ----------

    private fun saveAndTest() {
        val url = urlInput.text.toString().trim()
        if (url.startsWith("https://")) prefs.relayUrl = url
        prefs.deviceId = idInput.text.toString()
        prefs.deviceKey = keyInput.text.toString()
        if (!prefs.paired) {
            testResult.setTextColor(amber)
            testResult.text = "Enter both the device ID and key."
            return
        }
        testResult.setTextColor(muted)
        testResult.text = "Testing…"
        val relay = Relay(prefs.relayUrl, prefs.deviceId, prefs.deviceKey)
        Thread {
            val started = System.currentTimeMillis()
            val outcome = try {
                val name = relay.ping()
                prefs.deviceName = name
                Result.success("Connected as “$name” · ${System.currentTimeMillis() - started} ms")
            } catch (e: Exception) {
                prefs.deviceName = ""
                Result.failure<String>(e)
            }
            runOnUiThread {
                outcome.onSuccess { testResult.setTextColor(green); testResult.text = "✓ $it" }
                outcome.onFailure { testResult.setTextColor(red); testResult.text = "✗ ${it.message ?: "Couldn't reach the relay"}" }
                refresh()
            }
        }.start()
    }

    private fun serviceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return enabled.split(':').any { it.startsWith("$packageName/", ignoreCase = true) }
    }

    private fun notificationsOk(): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun batteryOk(): Boolean =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun askBattery() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    /** Android 13+: the system's own "Add tile to Quick Settings?" dialog. */
    private fun askAddTile() {
        if (Build.VERSION.SDK_INT < 33) return
        try {
            val sbm = getSystemService(android.app.StatusBarManager::class.java)
            sbm.requestAddTileService(
                android.content.ComponentName(this, SahakaryaTile::class.java),
                "Sahakarya",
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_sahakarya_tile),
                mainExecutor,
            ) { result ->
                if (result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                    result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                ) {
                    getSharedPreferences("sahakarya", MODE_PRIVATE).edit().putBoolean("tileAdded", true).apply()
                    refresh()
                }
            }
        } catch (_: Exception) {
            toast("Pull down Quick Settings, tap the pencil (edit) and drag Sahakarya in.")
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
