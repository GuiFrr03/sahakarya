package io.github.sahakarya

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The "hands and eyes" of Sahakarya.
 * While Remote control is ON it stays armed until the user turns it off:
 *  - active (Claude used it in the last 2 min): long-polls the relay, answers instantly;
 *  - armed-idle: checks every 15 s with the screen on, every 60 s with it off;
 *  - no internet: waits quietly and reconnects the moment the network is back.
 */
class AgentService : AccessibilityService() {

    private data class Result(val ok: Boolean, val text: String? = null, val image: String? = null)

    private lateinit var prefs: Prefs
    private lateinit var overlay: ControlOverlay
    /** Last time the UI on screen changed (for "wait until the screen settles"). */
    @Volatile private var uiChangedAt = 0L
    /** When the current action started (to report whether the screen changed). */
    @Volatile private var actionAt = 0L
    /** Elements from the latest read_screen, so Claude can tap "e12" instead of coordinates. */
    private data class Element(val node: AccessibilityNodeInfo, val sig: String)
    private var elements: List<Element> = emptyList()
    private var snapshot = 0
    @Volatile private var running = false
    @Volatile private var foregroundApp = ""
    private var worker: Thread? = null
    @Volatile private var hasInternet = true
    /** Released to wake the polling loop early (internet back). */
    private val wake = java.util.concurrent.Semaphore(0)
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "enabled") {
            updateNotification()
            if (!prefs.enabled && ::overlay.isInitialized) overlay.stop()
        }
        if (key == "enabled" || key == "controller") SahakaryaTile.refresh(this)
    }

    // ---------- lifecycle ----------

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        overlay = ControlOverlay(this) { stopFromPill() }
        prefs.register(prefListener)
        createChannel()
        updateNotification()
        setStatus("Accessibility service connected")
        watchNetwork()
        running = true
        worker = Thread({ loop() }, "sahakarya-poll").also { it.start() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        // Our own overlays (glow + status pill) are neither "the app in front" nor a UI change.
        if (pkg == packageName && event.className?.toString() != MainActivity::class.java.name) return
        uiChangedAt = SystemClock.uptimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            pkg != "com.android.systemui" && pkg !in keyboardPackages()
        ) foregroundApp = pkg
    }

    /** Stop pressed on the floating pill: switch remote control off at once. */
    private fun stopFromPill() {
        if (!::prefs.isInitialized) return
        prefs.enabled = false
        prefs.addLog("stop", true)
        setStatus("Stopped by you")
        overlay.stop()
    }

    override fun onInterrupt() {}

    private var imePackages: Set<String> = emptySet()
    private var imeCheckedAt = 0L

    /** Packages of installed keyboards, so they're never reported as "the app in front". */
    private fun keyboardPackages(): Set<String> {
        if (System.currentTimeMillis() - imeCheckedAt > 60_000) {
            imePackages = getSystemService(InputMethodManager::class.java)
                .enabledInputMethodList.map { it.packageName }.toSet()
            imeCheckedAt = System.currentTimeMillis()
        }
        return imePackages
    }

    /** The app the user is looking at right now (falls back to the last window event). */
    private fun currentApp(): String {
        val pkg = try {
            windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
                ?.root?.packageName?.toString()
                ?: rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
            null
        }
        if (pkg != null && pkg != "com.android.systemui" && pkg !in keyboardPackages()) foregroundApp = pkg
        return foregroundApp
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        netCallback?.let {
            try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } catch (_: Exception) {}
        }
        if (::overlay.isInitialized) overlay.stop()
        if (::prefs.isInitialized) {
            prefs.unregister(prefListener)
            setStatus("Accessibility service stopped")
        }
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        super.onDestroy()
    }

    // ---------- polling loop ----------

    private fun loop() {
        var backoff = 1500L
        while (running) {
            try {
                if (!prefs.enabled || !prefs.paired) {
                    Thread.sleep(2000)
                    continue
                }
                if (!hasInternet) {
                    setStatus("No internet · will reconnect by itself")
                    nap(30_000)
                    continue
                }

                val relay = Relay(prefs.relayUrl, prefs.deviceId, prefs.deviceKey)
                // Right after activity the relay holds the request open and answers the moment
                // Claude sends something (long-poll). Later, check less often to save battery
                // and relay credits, but stay armed until the user turns it off.
                val hot = System.currentTimeMillis() - prefs.activeAt < HOT_MS
                val idleGap = idleGapMs()
                val info = deviceInfo() + mapOf("idle" to (if (hot) "0" else idleGap.toString()))
                val cmd = relay.poll(info, if (hot) LONG_POLL_MS else 0L)
                backoff = 1500L
                if (cmd == null) {
                    if (!hot) Updates.maybeNotify(this, prefs.relayUrl)
                    setStatus(if (hot) "Online · waiting for an AI" else "Armed · checks every ${idleGap / 1000} s")
                    if (!hot) nap(idleGap)
                    continue
                }

                prefs.activeAt = System.currentTimeMillis()
                val action = cmd.getString("action")
                val args = cmd.optJSONObject("args") ?: JSONObject()
                // Newer relays say which AI sent the command; older ones don't (→ plain "AI").
                val ai = AiTheme.from(cmd.optString("ai").ifBlank { cmd.optString("client") })
                if (prefs.controller != ai.name || System.currentTimeMillis() - prefs.controllerAt > 30_000) {
                    prefs.controller = ai.name
                }
                setStatus("Running: $action")
                overlay.kick(liveLabel(action, args), ai)

                val result = try {
                    execute(action, args)
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    Result(false, "Error in $action: ${e.message ?: e.javaClass.simpleName}")
                }

                val json = JSONObject()
                    .put("id", cmd.getString("cmdId"))
                    .put("ok", result.ok)
                result.text?.let { json.put("text", it) }
                result.image?.let { json.put("image", it).put("mime", "image/jpeg") }
                relay.sendResult(json)
                prefs.addLog(action, result.ok, describe(action, args), if (ai.name == "AI") "" else ai.name)
                setStatus("Done: $action")
                overlay.settle()
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                setStatus("Connection problem: ${e.message ?: e.javaClass.simpleName}")
                try {
                    Thread.sleep(backoff)
                } catch (_: InterruptedException) {
                    return
                }
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    /** Sleeps up to [ms], or less if something wakes the loop. */
    private fun nap(ms: Long) {
        wake.drainPermits()
        wake.tryAcquire(ms, TimeUnit.MILLISECONDS)
    }

    /** Armed-idle check interval: quicker while the screen is on. */
    private fun idleGapMs(): Long =
        if (getSystemService(PowerManager::class.java).isInteractive) IDLE_SCREEN_ON_MS else IDLE_SCREEN_OFF_MS

    /** Knows when the internet comes and goes, and wakes the loop the moment it is back. */
    private fun watchNetwork() = try {
        watchNetworkUnsafe()
    } catch (_: Exception) {
        hasInternet = true // never let the network watcher stop remote control
    }

    private fun watchNetworkUnsafe() {
        val cm = getSystemService(ConnectivityManager::class.java)
        hasInternet = cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != false
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                hasInternet = true
                wake.release()
            }
            override fun onLost(network: Network) {
                hasInternet = cm.activeNetwork != null && cm.activeNetwork != network
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (_: Exception) {
            hasInternet = true // can't watch; just try and back off on errors
        }
    }

    /** What the floating pill says while an action runs. */
    private fun liveLabel(action: String, a: JSONObject): String = when (action) {
        "screenshot" -> "Looking at the screen"
        "read_screen" -> "Reading the screen"
        "tap" -> "Tapping"
        "long_press" -> "Long-pressing"
        "swipe" -> "Scrolling"
        "tap_text" -> "Tapping “${a.optString("text").take(28)}”"
        "type_text" -> "Typing"
        "press_key" -> "Pressing ${a.optString("key").replace('_', ' ')}"
        "open_app" -> "Opening ${a.optString("name").take(28)}"
        "list_apps" -> "Checking your apps"
        "do_steps" -> "Running ${a.optJSONArray("steps")?.length() ?: 0} steps"
        "tap_element" -> "Tapping"
        "open_url" -> "Opening a link"
        "play_youtube" -> "Playing on YouTube"
        else -> "Working"
    }

    private fun describe(action: String, a: JSONObject): String = when (action) {
        "tap", "long_press" -> "${a.optInt("x")},${a.optInt("y")}"
        "tap_text" -> "\"${a.optString("text").take(24)}\""
        "open_app" -> a.optString("name").take(24)
        "press_key" -> a.optString("key")
        "type_text" -> "(${a.optString("text").length} chars)"
        "do_steps" -> "(${a.optJSONArray("steps")?.length() ?: 0})"
        "play_youtube" -> "(${a.optJSONArray("videos")?.length() ?: 0})"
        "open_url" -> Uri.parse(a.optString("url")).host.orEmpty()
        else -> ""
    }

    private fun setStatus(s: String) {
        if (::prefs.isInitialized && prefs.status != s) prefs.status = s
    }

    // ---------- screen geometry ----------

    private fun screenSize(): Pair<Int, Int> {
        val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return b.width() to b.height()
    }

    /** Screenshot pixels per real screen pixel. */
    private fun scale(): Float {
        val w = screenSize().first
        return min(SHOT_WIDTH, w).toFloat() / w
    }

    private fun deviceInfo(): Map<String, String> {
        val (w, h) = screenSize()
        val s = scale()
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val batScale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        return mapOf(
            "model" to "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            "android" to Build.VERSION.RELEASE,
            "battery" to (if (level >= 0) (level * 100 / batScale).toString() else ""),
            "charging" to (if (plugged) "1" else "0"),
            "v" to APP_VERSION,
            "w" to w.toString(),
            "h" to h.toString(),
            "sw" to (w * s).roundToInt().toString(),
            "sh" to (h * s).roundToInt().toString(),
            "app" to currentApp(),
        )
    }

    /** Converts screenshot coordinates from Claude into real screen pixels. */
    private fun point(a: JSONObject, kx: String, ky: String): Pair<Float, Float> {
        val s = scale()
        val (w, h) = screenSize()
        val x = (a.getDouble(kx) / s).toFloat().coerceIn(0f, (w - 1).toFloat())
        val y = (a.getDouble(ky) / s).toFloat().coerceIn(0f, (h - 1).toFloat())
        return x to y
    }

    // ---------- command dispatch ----------

    private fun execute(action: String, a: JSONObject): Result {
        actionAt = SystemClock.uptimeMillis()
        return dispatch(action, a)
    }

    private fun dispatch(action: String, a: JSONObject): Result = when (action) {
        "screenshot" -> screenshot()
        "read_screen" -> Result(true, readScreen())
        "tap" -> {
            val (x, y) = point(a, "x", "y")
            settle(gesture(Path().apply { moveTo(x, y) }, 60), "Tapped", Wait.TAP)
        }
        "long_press" -> {
            val (x, y) = point(a, "x", "y")
            settle(gesture(Path().apply { moveTo(x, y) }, a.optLong("ms", 800)), "Long-pressed", Wait.TAP)
        }
        "swipe" -> {
            val (x1, y1) = point(a, "x1", "y1")
            val (x2, y2) = point(a, "x2", "y2")
            val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            settle(gesture(p, a.optLong("ms", 350)), "Swiped", Wait.SCROLL)
        }
        "tap_text" -> tapText(a.getString("text"), a.optInt("index", 0))
        "type_text" -> typeText(a.getString("text"), a.optBoolean("append"), a.optBoolean("submit"))
        "press_key" -> pressKey(a.getString("key"))
        "open_app" -> openApp(a.getString("name"))
        "list_apps" -> Result(true, launchables().joinToString("\n") { "${it.first} — ${it.second}" })
        "do_steps" -> doSteps(a.getJSONArray("steps"), a.optString("then", "read_screen"))
        "tap_element" -> tapElement(a.getString("id"), a.optInt("snapshot", 0))
        "open_url" -> openUrl(a.getString("url"), a.optString("package").ifBlank { null })
        "play_youtube" -> playYoutube(a)
        else -> Result(false, "Unknown action: $action")
    }

    /**
     * Several actions in one round trip (e.g. tap a field → type → enter), then one look at
     * the screen. Stops at the first failure, or if Stop is pressed on the pill.
     */
    private fun doSteps(steps: JSONArray, then: String): Result {
        val allowed = setOf(
            "tap", "long_press", "swipe", "tap_text", "type_text", "press_key", "open_app",
            "tap_element", "open_url",
        )
        val sb = StringBuilder()
        var ok = true
        for (i in 0 until minOf(steps.length(), MAX_STEPS)) {
            val step = steps.getJSONObject(i)
            val act = step.optString("action")
            if (!prefs.enabled) {
                sb.append("Stopped by the user before step ${i + 1}.\n")
                ok = false
                break
            }
            if (act !in allowed) {
                sb.append("${i + 1}. ✗ '$act' can't be used inside do_steps.\n")
                ok = false
                break
            }
            overlay.kick(liveLabel(act, step))
            val r = try {
                execute(act, step)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                Result(false, "Error in $act: ${e.message ?: e.javaClass.simpleName}")
            }
            sb.append("${i + 1}. ${if (r.ok) "✓" else "✗"} ${r.text ?: act}\n")
            if (!r.ok) {
                ok = false
                break
            }
            // Optional check after the step, e.g. {"expect": {"package": "...", "text": "Settings"}}
            val miss = step.optJSONObject("expect")?.let { unmetExpectation(it) }
            if (miss != null) {
                sb.append("   ✗ Expected $miss — stopped here so nothing goes wrong.\n")
                ok = false
                break
            }
        }
        if (steps.length() > MAX_STEPS) sb.append("(only the first $MAX_STEPS steps were run)\n")
        return when (then) {
            "screenshot" -> screenshot().let { it.copy(ok = ok && it.ok, text = sb.toString() + (it.text ?: "")) }
            "none" -> Result(ok, sb.toString().trimEnd())
            else -> Result(ok, sb.toString() + "\n" + readScreen())
        }
    }

    /** How long to wait for the screen to react before Claude looks again. */
    private enum class Wait(val minMs: Long, val quietMs: Long, val maxMs: Long) {
        TYPE(60, 150, 700),
        TAP(120, 220, 1300),
        SCROLL(150, 260, 1600),
        APP(350, 400, 2800),
    }

    /** Waits until the UI has been still for a moment, instead of a fixed pause. */
    private fun waitForUi(w: Wait) {
        val start = SystemClock.uptimeMillis()
        Thread.sleep(w.minMs)
        while (true) {
            val now = SystemClock.uptimeMillis()
            if (now - uiChangedAt >= w.quietMs || now - start >= w.maxMs) return
            Thread.sleep(40)
        }
    }

    private fun settle(ok: Boolean, what: String, w: Wait): Result {
        waitForUi(w) // let the UI react before Claude looks again
        return if (ok) Result(true, "$what. ${afterAction()}")
        else Result(false, "$what failed (gesture was cancelled)")
    }

    /** Short report after every action, so Claude can check it worked before the next step. */
    private fun afterAction(): String {
        val changed = uiChangedAt > actionAt
        return "Foreground app: ${currentApp()}. " +
            if (changed) "Screen changed — read it again before tapping by position."
            else "No visible change on screen."
    }

    /** null if all expectations hold, else a description of the first one that failed. */
    private fun unmetExpectation(e: JSONObject): String? {
        val pkg = e.optString("package")
        if (pkg.isNotBlank() && !currentApp().equals(pkg, true)) return "app $pkg, but ${currentApp()} is in front"
        val want = e.optString("text")
        if (want.isNotBlank() && !screenHasText(want)) return "to see \"$want\" on screen"
        val not = e.optString("text_absent")
        if (not.isNotBlank() && screenHasText(not)) return "\"$not\" to be gone"
        return null
    }

    private fun screenHasText(q: String): Boolean = roots().flatMap { allNodes(it) }.any { n ->
        n.isVisibleToUser && (n.text?.toString()?.contains(q, true) == true ||
            n.contentDescription?.toString()?.contains(q, true) == true)
    }

    // ---------- gestures ----------

    private fun gesture(path: Path, durationMs: Long): Boolean {
        val duration = durationMs.coerceIn(1L, 10_000L)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
            .build()
        val latch = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        // The status pill lets touches through while the gesture runs, so it never eats Claude's tap.
        val sent = overlay.passThrough {
            val dispatched = dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    ok.set(true); latch.countDown()
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    latch.countDown()
                }
            }, null)
            if (dispatched) latch.await(duration + 3000, TimeUnit.MILLISECONDS)
            dispatched
        }
        if (!sent) return false
        return ok.get()
    }

    private fun pressKey(key: String): Result {
        val action = when (key) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "lock_screen" -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
            else -> return Result(false, "Unknown key: $key")
        }
        return settle(performGlobalAction(action), "Pressed $key", Wait.SCROLL)
    }

    // ---------- screenshot ----------

    private fun screenshot(): Result {
        val latch = CountDownLatch(1)
        val out = AtomicReference<Bitmap?>(null)
        val err = AtomicReference<String?>(null)
        overlay.hiddenFor {
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                try {
                    val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)
                    out.set(hw?.copy(Bitmap.Config.ARGB_8888, false))
                    hw?.recycle()
                } catch (e: Exception) {
                    err.set(e.message)
                } finally {
                    r.hardwareBuffer.close()
                    latch.countDown()
                }
            }
            override fun onFailure(errorCode: Int) {
                err.set("Screenshot failed (code $errorCode). Secure screens like banking apps block screenshots.")
                latch.countDown()
            }
        })
        latch.await(5, TimeUnit.SECONDS)
        }
        val bmp = out.get() ?: return Result(false, err.get() ?: "Screenshot timed out")

        val s = scale()
        val scaled = Bitmap.createScaledBitmap(
            bmp, (bmp.width * s).roundToInt(), (bmp.height * s).roundToInt(), true
        )
        val bytes = ByteArrayOutputStream().also {
            scaled.compress(Bitmap.CompressFormat.JPEG, 60, it)
        }.toByteArray()
        val text = "Screenshot ${scaled.width}x${scaled.height}. Foreground app: ${currentApp()}"
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        return Result(true, text, Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    // ---------- reading the UI tree ----------

    /** Root nodes of visible windows, top-most first. Skips the keyboard. */
    private fun roots(): List<AccessibilityNodeInfo> {
        val list = windows
            .filter {
                it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                    !(it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                        it.root?.packageName == packageName)
            }
            .sortedByDescending { it.layer }
            .mapNotNull { it.root }
        if (list.isNotEmpty()) return list
        return listOfNotNull(rootInActiveWindow)
    }

    private fun allNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && out.size < 3000) {
            val n = stack.removeLast()
            out.add(n)
            for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { stack.addLast(it) }
        }
        return out
    }

    private fun label(n: AccessibilityNodeInfo): String {
        val t = if (n.isShowingHintText) "" else n.text?.toString()?.trim().orEmpty()
        val d = n.contentDescription?.toString()?.trim().orEmpty()
        return t.ifEmpty { d }
    }

    private fun readScreen(): String {
        val s = scale()
        val found = ArrayList<Element>()
        snapshot++
        val sb = StringBuilder("Foreground app: ${currentApp()} · snapshot $snapshot\n")
        val keyboardOpen = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        if (keyboardOpen) sb.append("(keyboard is open)\n")
        var count = 0
        for (root in roots()) {
            for (n in allNodes(root)) {
                if (!n.isVisibleToUser) continue
                val t = if (n.isShowingHintText) "" else n.text?.toString()?.trim().orEmpty()
                val d = n.contentDescription?.toString()?.trim().orEmpty()
                val tags = buildList {
                    if (n.isClickable) add("tap")
                    if (n.isLongClickable) add("hold")
                    if (n.isEditable) add("edit")
                    if (n.isScrollable) add("scroll")
                    if (n.isCheckable) add(if (n.isChecked) "on" else "off")
                    if (n.isFocused) add("focused")
                }
                if (t.isEmpty() && d.isEmpty() && tags.isEmpty()) continue
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.width() <= 0 || r.height() <= 0) continue

                found.add(Element(n, signature(n)))
                sb.append("- e").append(found.size).append(' ')
                when {
                    t.isNotEmpty() -> sb.append('"').append(t.take(80)).append('"')
                    d.isNotEmpty() -> sb.append('(').append(d.take(80)).append(')')
                    n.isEditable && !n.hintText.isNullOrBlank() -> sb.append("field: ").append(n.hintText)
                    else -> sb.append(
                        n.viewIdResourceName?.substringAfter('/')
                            ?: n.className?.toString()?.substringAfterLast('.') ?: "?"
                    )
                }
                if (t.isNotEmpty() && d.isNotEmpty() && d != t) sb.append(" (").append(d.take(60)).append(')')
                if (tags.isNotEmpty()) sb.append(" [").append(tags.joinToString(",")).append(']')
                sb.append(" @")
                    .append((r.exactCenterX() * s).roundToInt()).append(',')
                    .append((r.exactCenterY() * s).roundToInt()).append('\n')

                if (++count >= 250) {
                    sb.append("…(truncated)\n")
                    elements = found
                    return sb.toString()
                }
            }
        }
        elements = found
        if (count == 0) sb.append("(no readable elements — try screenshot)\n")
        return sb.toString()
    }

    private fun signature(n: AccessibilityNodeInfo): String {
        val r = Rect()
        n.getBoundsInScreen(r)
        return "${label(n)}|${n.className}|${r.toShortString()}"
    }

    /**
     * Taps element "e12" from the latest read_screen, but only if it is still exactly where it
     * was. If the list moved (ads, previews loading), it refuses and returns the fresh screen.
     */
    private fun tapElement(id: String, snap: Int): Result {
        val idx = id.trim().removePrefix("e").toIntOrNull()?.minus(1)
            ?: return Result(false, "Element ids look like e12 (from read_screen).")
        if (snap != 0 && snap != snapshot) {
            return Result(false, "STALE: that was snapshot $snap but the latest is $snapshot. Fresh screen:\n" + readScreen())
        }
        val el = elements.getOrNull(idx)
            ?: return Result(false, "No element $id in the latest read_screen. Fresh screen:\n" + readScreen())
        val node = el.node
        if (!node.refresh() || !node.isVisibleToUser || signature(node) != el.sig) {
            return Result(false, "STALE: $id moved or changed since read_screen, so I did not tap. Fresh screen:\n" + readScreen())
        }
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        val ok = if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) true else {
            val r = Rect()
            node.getBoundsInScreen(r)
            gesture(Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }, 60)
        }
        return settle(ok, "Tapped $id \"${label(node).take(40)}\"", Wait.TAP)
    }

    private fun tapText(query: String, index: Int): Result {
        val q = query.trim().lowercase()
        val matches = roots().flatMap { allNodes(it) }.filter { n ->
            n.isVisibleToUser && n.packageName != SYSTEM_UI && (
                n.text?.toString()?.lowercase()?.contains(q) == true ||
                    n.contentDescription?.toString()?.lowercase()?.contains(q) == true
                )
        }.sortedBy { if (label(it).equals(query.trim(), ignoreCase = true)) 0 else 1 }

        val node = matches.getOrNull(index)
            ?: return Result(false, "No visible element contains \"$query\" (found ${matches.size}). Try read_screen.")

        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        val clicked = target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        if (!clicked) {
            val r = Rect()
            node.getBoundsInScreen(r)
            gesture(Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }, 60)
        }
        waitForUi(Wait.TAP)
        return Result(true, "Tapped \"${label(node)}\" (${matches.size} match(es)). Foreground app: ${currentApp()}")
    }

    private fun typeText(text: String, append: Boolean, submit: Boolean): Result {
        val node = roots().firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            ?: return Result(false, "No text field is focused. Tap the field first, then type.")
        if (node.isPassword) {
            return Result(false, "Refused: this is a password field. Ask the user to type passwords themselves.")
        }
        val current = if (node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val newText = if (append) current + text else text
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return Result(false, "This field does not accept typed text.")
        }
        if (submit) {
            Thread.sleep(80)
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            waitForUi(Wait.TAP)
        } else {
            waitForUi(Wait.TYPE)
        }
        return Result(true, "Typed ${text.length} characters" + if (submit) " and pressed enter" else "")
    }

    // ---------- apps ----------

    private fun launchables(): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return packageManager.queryIntentActivities(intent, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }

    private fun openApp(name: String): Result {
        val q = name.trim()
        val apps = launchables()
        val match = apps.firstOrNull { it.second.equals(q, true) }
            ?: apps.firstOrNull { it.first.equals(q, true) }
            ?: apps.firstOrNull { it.first.contains(q, true) }
            ?: return Result(false, "No app called \"$q\". Use list_apps to see installed apps.")
        val launch = packageManager.getLaunchIntentForPackage(match.second)
            ?: return Result(false, "${match.first} can't be opened directly.")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        waitForUi(Wait.APP)
        return Result(true, "Opened ${match.first} (${match.second}). Foreground app: ${currentApp()}")
    }

    // ---------- links (skip the UI: more reliable than tapping) ----------

    private fun openUrl(url: String, pkg: String?): Result {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null) intent.setPackage(pkg)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            if (pkg == null) return Result(false, "No app can open $url")
            try {
                startActivity(intent.setPackage(null))
            } catch (_: ActivityNotFoundException) {
                return Result(false, "No app can open $url")
            }
        }
        waitForUi(Wait.APP)
        return Result(true, "Opened $url. ${afterAction()}")
    }

    /**
     * Plays one YouTube video, or several in order as a temporary queue, straight from links/ids.
     * The relay turns several ids into a ready-made queue link ("url") when it can.
     */
    private fun playYoutube(a: JSONObject): Result {
        val raw = a.optJSONArray("videos") ?: JSONArray()
        val ids = (0 until raw.length()).mapNotNull { youtubeId(raw.optString(it)) }
        if (ids.isEmpty()) return Result(false, "Couldn't find a YouTube video id in those links.")
        val queueUrl = a.optString("url").ifBlank { null }
        val uri = when {
            queueUrl != null -> queueUrl
            ids.size == 1 -> "vnd.youtube:${ids[0]}"
            else -> "https://www.youtube.com/watch_videos?video_ids=${ids.joinToString(",")}"
        }
        val opened = openUrl(uri, YOUTUBE)
        if (!opened.ok) return opened
        // Wait (up to ~5 s) for YouTube to actually come to the front, then let the title load.
        val until = SystemClock.uptimeMillis() + 5_000
        while (currentApp() != YOUTUBE && SystemClock.uptimeMillis() < until) Thread.sleep(250)
        Thread.sleep(1200)
        val inYoutube = currentApp() == YOUTUBE
        val titles = roots().flatMap { allNodes(it) }
            .filter { it.isVisibleToUser && it.packageName == YOUTUBE }
            .mapNotNull { n -> n.text?.toString()?.trim()?.takeIf { it.length in 12..120 } }
            .distinct().take(5)
        val sb = StringBuilder()
        sb.append(if (ids.size == 1) "Started 1 video" else "Started a queue of ${ids.size} videos (they play in order)")
        sb.append(" in the YouTube app: ${ids.joinToString(", ")}.\n")
        sb.append(if (inYoutube) "YouTube is in front." else "WARNING: YouTube is not in front (${currentApp()}).")
        if (titles.isNotEmpty()) sb.append("\nOn screen: ").append(titles.joinToString(" | "))
        sb.append("\nDo not tap or search inside YouTube now unless the user asks — it would change what is playing.")
        return Result(inYoutube, sb.toString())
    }

    // ---------- "AI is in control" notification ----------

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "Remote control", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        if (!::prefs.isInitialized || !prefs.enabled) {
            nm.cancel(NOTIF_ID)
            return
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sahakarya)
            .setContentTitle("AI can control this device")
            .setContentText("Armed until you turn it off${if (prefs.deviceName.isNotBlank()) " · ${prefs.deviceName}" else ""}")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    null as android.graphics.drawable.Icon?, "Turn off",
                    PendingIntent.getActivity(
                        this, 1,
                        Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_STOP, true),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                ).build()
            )
            .build()
        try {
            nm.notify(NOTIF_ID, n)
        } catch (_: SecurityException) {
            // Notification permission not granted; the app screen still shows the state.
        }
    }

    companion object {
        private const val SHOT_WIDTH = 720
        private const val HOT_MS = 120_000L     // long-poll for 2 min after activity
        private const val IDLE_SCREEN_ON_MS = 15_000L
        private const val IDLE_SCREEN_OFF_MS = 60_000L
        private const val LONG_POLL_MS = 6_000L
        private const val MAX_STEPS = 12
        private const val YOUTUBE = "com.google.android.youtube"
        private const val SYSTEM_UI = "com.android.systemui"

        private val YT_ID = Regex("""(?:youtu\.be/|[?&]v=|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})""")

        /** Video id from any YouTube link, or the id itself. */
        fun youtubeId(s: String): String? {
            val t = s.trim()
            if (Regex("^[A-Za-z0-9_-]{11}$").matches(t)) return t
            return YT_ID.find(t)?.groupValues?.get(1)
        }
        private const val CHANNEL = "remote"
        private const val NOTIF_ID = 7
        const val APP_VERSION = "0.6.0"
    }
}
