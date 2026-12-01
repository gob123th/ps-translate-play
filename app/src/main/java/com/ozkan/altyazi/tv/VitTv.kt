package com.ozkan.altyazi.tv

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A TV running the VI Translator TV app (Google TV / Android TV), found or paired. */
data class VitTvDevice(val host: String, val id: String, val name: String, val token: String = "")

/** Why pairing with a TV failed. */
enum class VitPairError { WRONG_CODE, NEW_CODE, UNREACHABLE, NO_NETWORK }

/**
 * Shows the subtitles on a Google TV / Android TV through the VI Translator TV app
 * (https://github.com/vi-translator/vi-translator-android-tv, MIT): the TV app draws a transparent
 * page from this phone over the console's HDMI picture.
 *
 * - The TV waits for a code on port 8792 (`GET /vit-tv` to find it, `POST /vit-tv/pair` with the
 *   6-digit code, this phone's address and a key for that TV). Only requests with the `X-VIT`
 *   header are answered.
 * - Once paired, the TV loads `http://<phone>:<port>/tv?t=<key>` and checks `/tv.json` every 10 s.
 *   Both are served by [com.ozkan.altyazi.couchsubs.core.SubtitleServer].
 */
class VitTv(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("vit_tv", Context.MODE_PRIVATE)
    private val random = SecureRandom()
    private val forgotten = ConcurrentHashMap.newKeySet<String>()

    /** TVs paired with this phone. */
    fun paired(): List<VitTvDevice> {
        val raw = prefs.getString(KEY_TVS, null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                VitTvDevice(o.getString("host"), o.optString("id"), o.optString("name"), o.getString("token"))
            }
        }.getOrDefault(emptyList())
    }

    /** The keys the TV page may use (checked on every `/tv` and `/tv.json` request). */
    fun tokens(): Set<String> = paired().map { it.token }.filterNot { it in forgotten }.toSet()

    /** The TV said it disconnected (`/tv/forget`): its key stops working. */
    fun forgetToken(token: String) {
        forgotten += token
        save(paired().filterNot { it.token == token })
    }

    fun remove(tv: VitTvDevice) = forgetToken(tv.token)

    /** TVs on this /24 network that are showing their pairing code. Blocks (~2 s). */
    fun discover(): List<VitTvDevice> {
        val mine = localAddress() ?: return emptyList()
        val prefix = mine.substringBeforeLast('.') + "."
        val found = ConcurrentHashMap<String, VitTvDevice>()
        val pool = Executors.newFixedThreadPool(48)
        for (i in 1..254) {
            val host = "$prefix$i"
            if (host == mine) continue
            pool.execute {
                val o = runCatching { request("GET", "http://$host:$TV_PORT/vit-tv", null, 350, 900) }.getOrNull() ?: return@execute
                if (o.first != 200) return@execute
                val j = runCatching { JSONObject(o.second) }.getOrNull() ?: return@execute
                if (j.optString("app") == "vi-translator-tv") found[host] = VitTvDevice(host, j.optString("id"), j.optString("name").ifBlank { host })
            }
        }
        pool.shutdown()
        pool.awaitTermination(6, TimeUnit.SECONDS)
        pool.shutdownNow()
        return found.values.sortedBy { it.name }
    }

    /**
     * Sends the [code] shown on the TV at [host]. On success the TV loads this phone's page on [port].
     * Blocks. Returns the paired TV, or the reason it failed.
     */
    fun pair(host: String, code: String, port: Int): Result<VitTvDevice> {
        val me = localAddress() ?: return Result.failure(PairException(VitPairError.NO_NETWORK))
        val token = ByteArray(24).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val body = JSONObject()
            .put("code", code.trim())
            .put("pc", "$me:$port")
            .put("token", token)
            .put("pc_name", "PSTranslatePlay (${Build.MODEL})")
            .toString()
        val reply = runCatching { request("POST", "http://${host.trim()}:$TV_PORT/vit-tv/pair", body, 2000, 4000) }.getOrNull()
            ?: return Result.failure(PairException(VitPairError.UNREACHABLE))
        return when (reply.first) {
            200 -> {
                val j = runCatching { JSONObject(reply.second) }.getOrDefault(JSONObject())
                val tv = VitTvDevice(host.trim(), j.optString("id"), j.optString("name").ifBlank { host.trim() }, token)
                save(paired().filterNot { it.host == tv.host || (tv.id.isNotEmpty() && it.id == tv.id) } + tv)
                Result.success(tv)
            }
            429 -> Result.failure(PairException(VitPairError.NEW_CODE))
            403 -> Result.failure(PairException(VitPairError.WRONG_CODE))
            else -> Result.failure(PairException(VitPairError.UNREACHABLE))
        }
    }

    private fun save(list: List<VitTvDevice>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("host", it.host).put("id", it.id).put("name", it.name).put("token", it.token)) }
        prefs.edit().putString(KEY_TVS, a.toString()).apply()
    }

    private fun request(method: String, url: String, body: String?, connectMs: Int, readMs: Int): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.useCaches = false
            c.setRequestProperty("X-VIT", "1")
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.use { s ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) {
                    val n = s.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 65536) break
                }
                out.toString("UTF-8")
            }.orEmpty()
            return code to text
        } finally {
            c.disconnect()
        }
    }

    class PairException(val error: VitPairError) : Exception(error.name)

    companion object {
        /** Port the VI Translator TV app listens on while it shows its code. */
        const val TV_PORT = 8792
        private const val KEY_TVS = "tvs"

        /** This phone's Wi-Fi IPv4 address. */
        fun localAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
