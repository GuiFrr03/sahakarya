package io.github.sahakarya

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Talks to the Sahakarya relay (Cloudflare Worker since v0.6). All calls are blocking: run them off the main thread. */
class Relay(
    private val baseUrl: String,
    private val deviceId: String,
    private val deviceKey: String,
) {

    /** Checks the pairing. Returns the device name the dashboard gave this device. */
    fun ping(): String {
        val conn = open("$baseUrl/api/device/ping", "GET")
        try {
            val code = conn.responseCode
            check(code, conn)
            return JSONObject(conn.inputStream.bufferedReader().readText()).optString("name", deviceId)
        } finally {
            conn.disconnect()
        }
    }

    /** Returns the next command, or null if there is none. Throws on network/auth errors. */
    fun poll(info: Map<String, String>, waitMs: Long = 0L): JSONObject? {
        val query = info.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") } +
            if (waitMs > 0) "&wait=$waitMs" else ""
        val conn = open("$baseUrl/api/device/poll?$query", "GET")
        try {
            val code = conn.responseCode
            if (code == 204) return null
            check(code, conn)
            return JSONObject(conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }

    fun sendResult(result: JSONObject) {
        val conn = open("$baseUrl/api/device/result", "POST")
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(result.toString().toByteArray()) }
            check(conn.responseCode, conn)
        } finally {
            conn.disconnect()
        }
    }

    private fun check(code: Int, conn: HttpURLConnection) {
        when {
            code in 200..299 -> return
            code == 401 -> throw IllegalStateException("Wrong device ID or key")
            code == 403 -> throw IllegalStateException("This device was removed in the dashboard")
            else -> throw IllegalStateException("Relay answered $code ${conn.responseMessage ?: ""}".trim())
        }
    }

    private fun open(url: String, method: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("x-device-id", deviceId)
        conn.setRequestProperty("x-device-key", deviceKey)
        return conn
    }
}
