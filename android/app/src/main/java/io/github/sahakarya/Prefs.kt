package io.github.sahakarya

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small wrapper around the app's saved settings. */
class Prefs(context: Context) {
    private val p: SharedPreferences =
        context.getSharedPreferences("sahakarya", Context.MODE_PRIVATE)

    var relayUrl: String
        get() = p.getString("url", DEFAULT_URL) ?: DEFAULT_URL
        set(v) = p.edit().putString("url", v.trim().trimEnd('/')).apply()

    /** Short id the AI uses for this device, e.g. "phone" or "tablet". */
    var deviceId: String
        get() = p.getString("deviceId", "") ?: ""
        set(v) = p.edit().putString("deviceId", v.trim().lowercase()).apply()

    /** Per-device key from the dashboard. */
    var deviceKey: String
        get() = p.getString("deviceKey", "") ?: ""
        set(v) = p.edit().putString("deviceKey", v.trim()).apply()

    /** Name returned by the relay after a successful test. */
    var deviceName: String
        get() = p.getString("deviceName", "") ?: ""
        set(v) = p.edit().putString("deviceName", v).apply()

    val paired: Boolean get() = deviceId.isNotBlank() && deviceKey.isNotBlank()

    /** Remote control switch. */
    var enabled: Boolean
        get() = p.getBoolean("enabled", false)
        set(v) {
            p.edit().putBoolean("enabled", v)
                .putLong("activeAt", System.currentTimeMillis()).apply()
        }

    /** Last time the switch was turned on or a command ran (idle timeout + poll speed). */
    var activeAt: Long
        get() = p.getLong("activeAt", 0L)
        set(v) = p.edit().putLong("activeAt", v).apply()

    /** One-line status written by the service, shown in the app. */
    var status: String
        get() = p.getString("status", "") ?: ""
        set(v) = p.edit().putString("status", v).apply()

    /** Which AI sent the latest command ("Claude", "Gemini"…) and when; drives the tile and pill. */
    var controller: String
        get() = p.getString("controller", "") ?: ""
        set(v) = p.edit().putString("controller", v).putLong("controllerAt", System.currentTimeMillis()).apply()

    val controllerAt: Long get() = p.getLong("controllerAt", 0L)

    /** One activity-log row. [action] is the tool name ("tap", "open_app"…) or "stop"; [ai] who sent it. */
    data class LogItem(val time: String, val ok: Boolean, val action: String, val detail: String, val ai: String = "")

    /** Recent commands, newest first. Also reads the plain-text lines older versions saved. */
    val log: List<LogItem>
        get() = (p.getString("log", "") ?: "").split('\n').filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            if (f.size >= 4) LogItem(f[0], f[1] == "1", f[2], f[3], f.getOrElse(4) { "" })
            else LogItem(line.take(8), !line.contains("✗"), "legacy", line.drop(8).trim())
        }

    fun addLog(action: String, ok: Boolean, detail: String = "", ai: String = "") {
        val stamp = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val clean = detail.replace('\t', ' ').replace('\n', ' ')
        val row = "$stamp\t${if (ok) "1" else "0"}\t$action\t$clean\t${ai.replace('\t', ' ')}"
        val old = (p.getString("log", "") ?: "").split('\n').filter { it.isNotBlank() }.take(29)
        p.edit().putString("log", (listOf(row) + old).joinToString("\n")).apply()
    }

    fun register(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        p.registerOnSharedPreferenceChangeListener(l)

    fun unregister(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        p.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        /** Your own relay's address. Set it in the app (or change this default in your fork). */
        const val DEFAULT_URL = "https://your-relay.example.com"
    }
}
