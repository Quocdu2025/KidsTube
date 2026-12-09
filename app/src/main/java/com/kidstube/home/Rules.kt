package com.kidstube.home

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Chặn request quảng cáo ở tầng mạng (giống YT AdFree). Danh sách lấy từ filters.json. */
object AdFilter {
    @Volatile private var blockedHosts: List<String> = emptyList()
    @Volatile private var blockedYoutubePaths: List<String> = emptyList()

    fun load(json: String) {
        val o = JSONObject(json)
        blockedHosts = o.getJSONArray("blockedHosts").toList()
        blockedYoutubePaths = o.getJSONArray("blockedYoutubePaths").toList()
    }

    private fun JSONArray.toList() = (0 until length()).map { getString(it) }.filter { it.isNotBlank() }

    fun matches(host: String, domain: String) = host == domain || host.endsWith(".$domain")

    fun isAd(url: String): Boolean {
        val uri = Uri.parse(url)
        val host = uri.host ?: return false
        if (blockedHosts.any { matches(host, it) }) return true
        if (matches(host, "youtube.com")) {
            val path = uri.path ?: return false
            if (blockedYoutubePaths.any { path.startsWith(it) }) return true
        }
        return false
    }

    fun emptyResponse() =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}

/**
 * Bộ lọc quảng cáo (adblock.js + filters.json) tự cập nhật từ repo YT AdFree:
 * sửa bộ lọc một lần là cả hai app cùng nhận, không cần cài lại.
 */
object Rules {
    private const val JS = "adblock.js"
    private const val FILTERS = "filters.json"
    private const val REMOTE_DIR = "app/src/main/assets/"

    private fun cacheFile(ctx: Context, name: String) = File(File(ctx.filesDir, "rules"), name)

    fun read(ctx: Context, name: String): String {
        val f = cacheFile(ctx, name)
        if (f.exists()) {
            val text = f.readText()
            if (isValid(name, text)) return text
        }
        return ctx.assets.open(name).bufferedReader().use { it.readText() }
    }

    fun adblockJs(ctx: Context) = read(ctx, JS)

    fun applyFilters(ctx: Context) {
        try {
            AdFilter.load(read(ctx, FILTERS))
        } catch (e: Exception) {
            AdFilter.load(ctx.assets.open(FILTERS).bufferedReader().use { it.readText() })
        }
    }

    private fun isValid(name: String, text: String): Boolean = when (name) {
        JS -> text.contains("__ytAdFree") && text.length > 200
        FILTERS -> try { JSONObject(text).getJSONArray("blockedHosts"); true } catch (e: Exception) { false }
        else -> false
    }

    /** Tải bộ lọc mới ở luồng nền. Gọi [onJsChanged] (luồng chính) nếu adblock.js đổi. */
    fun refresh(ctx: Context, onJsChanged: (String) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            var jsChanged: String? = null
            for (name in listOf(FILTERS, JS)) {
                val text = Net.get(BuildConfig.RULES_BASE + REMOTE_DIR + name) ?: continue
                if (!isValid(name, text) || text == read(app, name)) continue
                val f = cacheFile(app, name)
                f.parentFile?.mkdirs()
                f.writeText(text)
                if (name == FILTERS) applyFilters(app) else jsChanged = text
            }
            jsChanged?.let { js -> Handler(Looper.getMainLooper()).post { onJsChanged(js) } }
        }.start()
    }
}

/** Tiện ích tải văn bản qua HTTPS. */
object Net {
    fun get(url: String, timeoutMs: Int = 10_000): String? = try {
        val c = URL("$url?t=${System.currentTimeMillis() / 60_000}").openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }
}
