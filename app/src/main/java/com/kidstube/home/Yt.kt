package com.kidstube.home

import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Đọc dữ liệu YouTube không cần khóa API:
 *  - tìm kênh / danh sách phát từ link hoặc @tên,
 *  - lấy video của kênh (danh sách UULF… = video thường, không có Shorts) hay của danh sách phát,
 *    100 video một lần, có mã để tải tiếp video cũ hơn.
 */
object Yt {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val COOKIE = "SOCS=CAI; CONSENT=YES+1"
    private const val CLIENT_VERSION = "2.20241201.00.00"

    /** Một nguồn video: kênh (type "c", id UC…) hoặc danh sách phát (type "p", id PL…). */
    data class Source(val type: String, val id: String, val title: String, val thumb: String) {
        val key get() = "$type:$id"
        fun toJson() = JSONObject().put("type", type).put("id", id).put("title", title).put("thumb", thumb)
            .put("key", key)

        companion object {
            fun fromJson(o: JSONObject) =
                Source(o.getString("type"), o.getString("id"), o.optString("title"), o.optString("thumb"))
        }
    }

    data class Video(val id: String, val title: String, val seconds: Int, val live: Boolean, val upcoming: Boolean)
    data class Page(val videos: List<Video>, val next: String?)

    // ---------------- Mạng ----------------

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Cookie", COOKIE)
        c.setRequestProperty("Accept-Language", "vi,en;q=0.8")
        return c
    }

    private fun getPage(url: String): String {
        val c = open(url)
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    internal fun browse(body: JSONObject): JSONObject {
        body.put(
            "context", JSONObject().put(
                "client", JSONObject().put("clientName", "WEB").put("clientVersion", CLIENT_VERSION)
                    .put("hl", "vi").put("gl", "VN")
            )
        )
        val c = open("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false")
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    // ---------------- Duyệt cây JSON ----------------

    /** Mọi giá trị nằm dưới khóa [key] ở bất kỳ độ sâu nào (không đi tiếp vào bên trong giá trị tìm được). */
    private fun findAll(o: Any?, key: String, out: MutableList<Any> = mutableListOf()): MutableList<Any> {
        when (o) {
            is JSONObject -> for (k in o.keys()) {
                val v = o.get(k)
                if (k == key) out.add(v) else findAll(v, key, out)
            }
            is JSONArray -> for (i in 0 until o.length()) findAll(o.get(i), key, out)
        }
        return out
    }

    private fun findContinuation(o: Any?): String? {
        when (o) {
            is JSONObject -> {
                val t = o.opt("token")
                if (t is String && o.optString("request") == "CONTINUATION_REQUEST_TYPE_BROWSE") return t
                for (k in o.keys()) findContinuation(o.get(k))?.let { return it }
            }
            is JSONArray -> for (i in 0 until o.length()) findContinuation(o.get(i))?.let { return it }
        }
        return null
    }

    private fun parseDuration(s: String): Int? {
        if (!Regex("""\d+(:\d{1,2}){1,2}""").matches(s.trim())) return null
        return s.trim().split(":").fold(0) { acc, p -> acc * 60 + p.toInt() }
    }

    // ---------------- Video của một nguồn ----------------

    /** Lấy một trang video. [continuation] = null là trang đầu (mới nhất). */
    fun videos(src: Source, continuation: String?): Page {
        val data = if (continuation == null) {
            val pid = if (src.type == "c") "UULF" + src.id.removePrefix("UC") else src.id
            browse(JSONObject().put("browseId", "VL$pid"))
        } else {
            browse(JSONObject().put("continuation", continuation))
        }
        val out = mutableListOf<Video>()
        val seen = HashSet<String>()

        // Định dạng mới (2025–2026): lockupViewModel
        for (l in findAll(data, "lockupViewModel")) {
            val o = l as? JSONObject ?: continue
            if (o.optString("contentType") != "LOCKUP_CONTENT_TYPE_VIDEO") continue
            val id = o.optString("contentId")
            if (id.isEmpty() || !seen.add(id)) continue
            val raw = o.toString()
            if (raw.contains("reelWatchEndpoint") || raw.contains("/shorts/")) continue // Shorts
            val title = o.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                ?.optJSONObject("title")?.optString("content").orEmpty()
            val badges = findAll(o, "thumbnailBadgeViewModel").mapNotNull { (it as? JSONObject)?.optString("text") }
            val secs = badges.firstNotNullOfOrNull { parseDuration(it) }
            val upcoming = raw.contains("UPCOMING") || raw.contains("upcomingEventData")
            out += Video(id, title, secs ?: 0, live = secs == null && !upcoming, upcoming = upcoming)
        }
        // Định dạng cũ: playlistVideoRenderer
        for (r in findAll(data, "playlistVideoRenderer")) {
            val o = r as? JSONObject ?: continue
            val id = o.optString("videoId")
            if (id.isEmpty() || !seen.add(id)) continue
            if (o.has("isPlayable") && !o.optBoolean("isPlayable")) continue
            val title = o.optJSONObject("title")?.let { t ->
                t.optString("simpleText").ifEmpty { t.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty() }
            }.orEmpty()
            val secs = o.optString("lengthSeconds").toIntOrNull()
            val upcoming = o.has("upcomingEventData")
            out += Video(id, title, secs ?: 0, live = secs == null && !upcoming, upcoming = upcoming)
        }
        return Page(out, findContinuation(data))
    }

    // ---------------- Tìm video (chỉ trong kênh cho phép) ----------------

    private fun post(endpoint: String, body: JSONObject): JSONObject {
        if (endpoint == "browse") return browse(body)
        body.put(
            "context", JSONObject().put(
                "client", JSONObject().put("clientName", "WEB").put("clientVersion", CLIENT_VERSION)
                    .put("hl", "vi").put("gl", "VN")
            )
        )
        val c = open("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    /** Video trong kết quả tìm kiếm, kèm mã kênh chủ video (null nếu không đọc được). */
    private fun searchResults(data: JSONObject): List<Pair<Video, String?>> {
        val out = mutableListOf<Pair<Video, String?>>()
        val seen = HashSet<String>()
        for (r in findAll(data, "videoRenderer")) {
            val o = r as? JSONObject ?: continue
            val id = o.optString("videoId")
            if (id.isEmpty() || !seen.add(id)) continue
            val raw = o.toString()
            if (raw.contains("reelWatchEndpoint")) continue
            val title = o.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
            val secs = o.optJSONObject("lengthText")?.optString("simpleText")?.let(::parseDuration)
            val upcoming = o.has("upcomingEventData")
            val owner = (o.optJSONObject("ownerText") ?: o.optJSONObject("longBylineText"))?.let { t ->
                findAll(t, "browseId").firstOrNull { it is String && CHANNEL_ID.matches(it) } as String?
            }
            out += Video(id, title, secs ?: 0, live = secs == null && !upcoming, upcoming = upcoming) to owner
        }
        for (l in findAll(data, "lockupViewModel")) {
            val o = l as? JSONObject ?: continue
            if (o.optString("contentType") != "LOCKUP_CONTENT_TYPE_VIDEO") continue
            val id = o.optString("contentId")
            if (id.isEmpty() || !seen.add(id)) continue
            val raw = o.toString()
            if (raw.contains("reelWatchEndpoint") || raw.contains("/shorts/")) continue
            val title = o.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                ?.optJSONObject("title")?.optString("content").orEmpty()
            val secs = findAll(o, "thumbnailBadgeViewModel")
                .firstNotNullOfOrNull { (it as? JSONObject)?.optString("text")?.let(::parseDuration) }
            val upcoming = raw.contains("UPCOMING")
            val owner = findAll(o, "browseId").firstOrNull { it is String && CHANNEL_ID.matches(it) } as String?
            out += Video(id, title, secs ?: 0, live = secs == null && !upcoming, upcoming = upcoming) to owner
        }
        return out
    }

    /**
     * Tìm video của MỘT kênh. Thử ô tìm trong kênh trước; kênh nào tắt chức năng đó (như Peppa Pig)
     * thì tìm trên YouTube kèm tên kênh. Cả hai cách đều chỉ giữ video có mã kênh đúng bằng kênh này.
     */
    fun searchChannel(src: Source, query: String): List<Video> {
        val inChannel = try {
            val data = post("browse", JSONObject().put("browseId", src.id)
                .put("params", "EgZzZWFyY2jyBgQKAloA").put("query", query))
            // Chỉ tin khi tab "Tìm kiếm" thật sự được chọn; kênh tắt tìm kiếm sẽ trả về trang chủ kênh
            val tab = findAll(data, "expandableTabRenderer")
                .firstOrNull { (it as? JSONObject)?.optBoolean("selected") == true } as JSONObject?
            if (tab == null) emptyList() else searchResults(tab)
        } catch (e: Exception) {
            emptyList()
        }
        // Kết quả trong kênh có thể không ghi chủ video -> vẫn chấp nhận vì đã tìm trong kênh
        val a = inChannel.filter { it.second == null || it.second == src.id }.map { it.first }
        if (a.isNotEmpty()) return a
        val global = searchResults(post("search", JSONObject().put("query", "$query ${src.title}")))
        return global.filter { it.second == src.id }.map { it.first }
    }

    // ---------------- Tìm kênh / danh sách phát ----------------

    private fun unescape(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()

    private fun meta(html: String, prop: String) =
        Regex("""<meta property="$prop" content="([^"]*)"""").find(html)?.groupValues?.get(1)?.let(::unescape)

    /** Ảnh đại diện nhỏ hơn cho đỡ tốn mạng. */
    private fun smallAvatar(url: String) = url.replace(Regex("""=s\d+-"""), "=s240-")

    /** Đọc tên + ảnh đại diện của kênh. */
    fun channelInfo(id: String): Source {
        val html = getPage("https://www.youtube.com/channel/$id")
        val title = meta(html, "og:title") ?: throw Exception("Không đọc được kênh")
        return Source("c", id, title, smallAvatar(meta(html, "og:image").orEmpty()))
    }

    private fun playlistInfo(id: String): Source {
        val data = browse(JSONObject().put("browseId", "VL$id"))
        val title = findAll(data, "playlistMetadataRenderer").firstNotNullOfOrNull {
            (it as? JSONObject)?.optString("title")?.ifEmpty { null }
        } ?: findAll(data, "pageTitle").firstNotNullOfOrNull { it as? String }
        ?: throw Exception("Không đọc được danh sách phát")
        val first = videos(Source("p", id, title, ""), null).videos.firstOrNull()
            ?: throw Exception("Danh sách phát trống")
        return Source("p", id, title, "https://i.ytimg.com/vi/${first.id}/mqdefault.jpg")
    }

    private val CHANNEL_ID = Regex("""UC[\w-]{22}""")

    /**
     * Từ thứ phụ huynh dán/gõ (link kênh, link video, link danh sách phát, @tên, tên kênh, mã UC…)
     * tìm ra kênh hoặc danh sách phát.
     */
    fun resolve(input: String): Source {
        val s = input.trim()
        if (s.isEmpty()) throw Exception("Chưa nhập gì")

        // Danh sách phát (bỏ qua danh sách tự tạo của YouTube: RD…, LL, WL…)
        Regex("""[?&]list=([\w-]+)""").find(s)?.groupValues?.get(1)?.let { list ->
            if (!list.startsWith("RD") && list !in setOf("LL", "WL") && !list.startsWith("UL")) {
                return playlistInfo(list)
            }
        }
        if (Regex("""(PL|OLAK5uy_)[\w-]{10,}""").matches(s)) return playlistInfo(s)
        if (CHANNEL_ID.matches(s)) return channelInfo(s)

        val url = when {
            s.startsWith("@") -> "https://www.youtube.com/" + URLEncoder.encode(s, "UTF-8").replace("%40", "@")
            !s.contains("/") && !s.contains(".") ->
                "https://www.youtube.com/@" + URLEncoder.encode(s.replace(" ", ""), "UTF-8")
            s.startsWith("http") -> s
            else -> "https://$s"
        }
        Regex("""/channel/(UC[\w-]{22})""").find(url)?.let { return channelInfo(it.groupValues[1]) }

        val html = try {
            getPage(url)
        } catch (e: Exception) {
            throw Exception("Không tìm thấy kênh")
        }
        val isVideo = Regex("""youtu\.be/|/watch|/shorts/|/live/""").containsMatchIn(url)
        val id = if (isVideo) {
            val i = html.indexOf("\"videoDetails\"")
            if (i < 0) null else Regex(""""channelId":"(UC[\w-]{22})"""").find(html, i)?.groupValues?.get(1)
        } else {
            Regex("""<meta itemprop="identifier" content="(UC[\w-]{22})"""").find(html)?.groupValues?.get(1)
                ?: Regex(""""externalId":"(UC[\w-]{22})"""").find(html)?.groupValues?.get(1)
                ?: Regex("""<link rel="canonical" href="https://www\.youtube\.com/channel/(UC[\w-]{22})"""")
                    .find(html)?.groupValues?.get(1)
        } ?: throw Exception("Không tìm thấy kênh")
        return channelInfo(id)
    }
}
