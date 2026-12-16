package com.kidstube.home

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private lateinit var store: Store
    private lateinit var root: FrameLayout
    private lateinit var uiWeb: WebView

    // Trình phát
    private lateinit var playerBox: FrameLayout
    private lateinit var playerWeb: WebView
    private lateinit var cover: View
    private lateinit var spinner: ProgressBar
    private lateinit var controls: LinearLayout
    private lateinit var playBtn: TextView
    private lateinit var fullBtn: ImageView
    private lateinit var notice: TextView
    private lateinit var timeUpView: TextView
    private lateinit var progress: View
    private lateinit var progressTrack: FrameLayout
    private var pageScript = ""
    private var scriptHandler: androidx.webkit.ScriptHandler? = null

    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private val searchPool = Executors.newFixedThreadPool(6)

    /** Video được phép phát: mã video -> nguồn (kênh/danh sách) mà app đã lấy ra nó. */
    private val allowed = ConcurrentHashMap<String, String>()

    private class Playing(val videoId: String, val src: Yt.Source) {
        val started = System.currentTimeMillis()
        var verified = false        // đã xác nhận mã video + mã kênh đúng
        var shown = false
        var badSince = 0L
        var done = false
        var lastTick = 0L           // lần cuối thấy video đang chạy (để cộng thời gian xem)
        var unsaved = 0f            // giây đã xem chưa ghi
        var warned = false
    }
    private var cur: Playing? = null

    /** Tìm bằng giọng nói; kết quả gửi về trang qua sự kiện "voice". */
    private val voice = VoiceSearch(this) { event("voice", it) }

    private val hideControls = Runnable { if (cur?.shown == true) controls.visibility = View.GONE }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        Rules.applyFilters(this)
        pageScript = Rules.adblockJs(this) + "\n" + assets.open("kid.js").bufferedReader().use { it.readText() }

        root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#FFF6E5")) }
        setContentView(root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        immersive()

        buildUi()
        buildPlayer()

        Rules.refresh(this) { js ->
            pageScript = js + "\n" + assets.open("kid.js").bufferedReader().use { it.readText() }
            installPlayerScript()
        }
        Updater.autoCheck(this)
        fillMissingAvatars()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (cur != null) closePlayer() else uiWeb.evaluateJavascript("window.__kt && __kt.back()", null)
            }
        })
    }

    // ======================= Giao diện (HTML trong app) =======================

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun buildUi() {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        uiWeb = WebView(this)
        uiWeb.settings.javaScriptEnabled = true
        uiWeb.settings.domStorageEnabled = true
        uiWeb.settings.setSupportZoom(false)
        uiWeb.isLongClickable = false
        uiWeb.setOnLongClickListener { true }
        uiWeb.isHapticFeedbackEnabled = false
        uiWeb.setBackgroundColor(Color.parseColor("#FFF6E5"))
        uiWeb.addJavascriptInterface(Bridge(), "KT")
        uiWeb.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(req.url)

            // Không cho đi đâu khác ngoài trang của app
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = true
        }
        root.addView(uiWeb, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        uiWeb.loadUrl("https://appassets.androidplatform.net/assets/ui.html")
    }

    private fun toUi(js: String) = ui.post { uiWeb.evaluateJavascript(js, null) }

    private fun event(name: String, data: Any? = null) =
        toUi("window.__kt && __kt.event(${JSONObject.quote(name)}, ${data ?: "null"})")

    private fun videoJson(v: Yt.Video, key: String) = JSONObject()
        .put("id", v.id).put("t", v.title).put("s", v.seconds).put("l", v.live).put("key", key)

    /** Cầu nối: trang gọi KT.call(id, tên, thamSốJSON), kết quả trả về qua __kt.res(id, ok, dữLiệu). */
    inner class Bridge {
        @JavascriptInterface
        fun call(id: Int, method: String, arg: String) {
            pool.execute {
                val (ok, res) = try {
                    true to handle(method, if (arg.isBlank()) JSONObject() else JSONObject(arg))
                } catch (e: Exception) {
                    false to JSONObject.quote(e.message ?: "Lỗi")
                }
                toUi("__kt.res($id, $ok, $res)")
            }
        }
    }

    private fun stateJson(): String = JSONObject()
        .put("sources", JSONArray(store.sources.map { s ->
            s.toJson()
                .put("hidden", s.key in store.hiddenSources)
                .put("limit", store.limitOf(s.key))
                .put("bonus", store.bonusOf(s.key))
                .put("used", store.usedSeconds(s.key) / 60)
                .put("blocked", store.blocked(s.key))
        }))
        .put("hasPin", store.hasPin)
        .put("noLive", store.noLive)
        .put("maxMin", store.maxMinutes)
        .put("hidden", store.hidden.size)
        .put("version", BuildConfig.VERSION_NAME)
        .toString()

    /** Chạy ở luồng nền. Trả về chuỗi JSON. */
    private fun handle(method: String, a: JSONObject): String = when (method) {
        "state" -> stateJson()

        "videos" -> {
            val key = a.getString("key")
            val src = store.sourceByKey(key)?.takeIf { !store.blocked(key) } ?: throw Exception("Không có kênh này")
            val next = a.optString("next").ifEmpty { null }
            val page = if (next == null) {
                (if (a.optBoolean("refresh")) null else store.readCache(key))
                    ?: Yt.videos(src, null).also { store.writeCache(key, it) }
            } else Yt.videos(src, next)
            val items = page.videos.filter(store::keep)
            items.forEach { allowed[it.id] = key }
            JSONObject().put("items", JSONArray(items.map { videoJson(it, key) }))
                .put("next", page.next ?: "").toString()
        }

        "search" -> {
            val q = a.getString("q").trim()
            val srcs = store.sources.filter { !store.blocked(it.key) }
            val jobs = srcs.map { s ->
                searchPool.submit<List<Yt.Video>> {
                    try {
                        if (s.type == "c") Yt.searchChannel(s, q) else searchPlaylist(s, q)
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
            }
            val lists = srcs.zip(jobs.map {
                try { it.get(40, TimeUnit.SECONDS) } catch (e: Exception) { emptyList() }
            })
            // Xen kẽ kết quả các kênh cho công bằng
            val out = JSONArray()
            val seen = HashSet<String>()
            val maxLen = lists.maxOfOrNull { it.second.size } ?: 0
            for (i in 0 until maxLen) for ((s, l) in lists) {
                val v = l.getOrNull(i) ?: continue
                if (!store.keep(v) || !seen.add(v.id)) continue
                allowed[v.id] = s.key
                out.put(videoJson(v, s.key))
            }
            JSONObject().put("items", out).toString()
        }

        "voiceStart" -> {
            ui.post { voice.start() }
            "true"
        }

        "voiceStop" -> {
            ui.post { voice.cancel() }
            "true"
        }

        "play" -> {
            val key = a.getString("key")
            val id = a.getString("id")
            ui.post { startPlayer(key, id) }
            "true"
        }

        "resolve" -> Yt.resolve(a.getString("q")).toJson().toString()

        "saveSources" -> {
            val arr = a.getJSONArray("list")
            store.sources = (0 until arr.length()).map { Yt.Source.fromJson(arr.getJSONObject(it)) }
                .filter { it.type == "c" || it.type == "p" }
            stateJson()
        }

        "resetDefaults" -> {
            store.resetDefaults()
            fillMissingAvatars()
            stateJson()
        }

        "setPin" -> {
            val pin = a.getString("pin")
            if (!Regex("""\d{4}""").matches(pin)) throw Exception("Mã PIN gồm 4 số")
            store.setPin(pin)
            "true"
        }

        "checkPin" -> store.checkPin(a.getString("pin")).toString()

        "saveFilters" -> {
            store.noLive = a.optBoolean("noLive", true)
            store.maxMinutes = a.optInt("maxMin", 0).coerceIn(0, 600)
            stateJson()
        }

        "setSourceOpt" -> {
            val key = a.getString("key")
            if (store.sourceByKey(key) == null) throw Exception("Không có kênh này")
            if (a.has("hidden")) {
                store.hiddenSources = if (a.getBoolean("hidden")) store.hiddenSources + key else store.hiddenSources - key
            }
            if (a.has("limit")) store.setLimit(key, a.getInt("limit").coerceIn(0, 600))
            stateJson()
        }

        "addTime" -> {
            val key = a.getString("key")
            if (store.sourceByKey(key) == null) throw Exception("Không có kênh này")
            store.addBonus(key, a.optInt("min", 15).coerceIn(1, 240))
            stateJson()
        }

        "unhideAll" -> {
            store.hidden = emptySet()
            stateJson()
        }

        "checkUpdate" -> {
            ui.post { Updater.check(this, manual = true) }
            "true"
        }

        else -> throw Exception("Không rõ lệnh $method")
    }

    private val playlistTitles = ConcurrentHashMap<String, List<Yt.Video>>()

    /** Danh sách phát không có ô tìm riêng -> tìm theo tên trong ~300 video đầu. */
    private fun searchPlaylist(s: Yt.Source, q: String): List<Yt.Video> {
        val all = playlistTitles.getOrPut(s.key) {
            val acc = mutableListOf<Yt.Video>()
            var page = store.readCache(s.key) ?: Yt.videos(s, null).also { store.writeCache(s.key, it) }
            acc += page.videos
            repeat(2) {
                val n = page.next ?: return@repeat
                page = Yt.videos(s, n)
                acc += page.videos
            }
            acc
        }
        val words = fold(q).split(" ").filter { it.isNotBlank() }
        return all.filter { v -> val t = fold(v.title); words.all { t.contains(it) } }
    }

    /** Bỏ dấu tiếng Việt, chữ thường: "Gà Con" -> "ga con". */
    private fun fold(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd')

    /** Kênh chưa có ảnh đại diện (danh sách mặc định) -> tải ở nền rồi báo giao diện vẽ lại. */
    private fun fillMissingAvatars() {
        pool.execute {
            var changed = false
            val list = store.sources.map { s ->
                if (s.type == "c" && s.thumb.isEmpty()) {
                    try {
                        val info = Yt.channelInfo(s.id)
                        changed = true
                        s.copy(thumb = info.thumb)
                    } catch (e: Exception) {
                        s
                    }
                } else s
            }
            if (changed) {
                // Chỉ ghi nếu danh sách không bị đổi trong lúc tải
                if (store.sources.map { it.key } == list.map { it.key }) store.sources = list
                event("sources", stateJson())
            }
        }
    }

    // ======================= Trình phát =======================

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface", "ClickableViewAccessibility")
    private fun buildPlayer() {
        playerBox = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        playerWeb = WebView(this)
        playerWeb.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(false)
            setSupportMultipleWindows(false)
            userAgentString = WebSettings.getDefaultUserAgent(this@MainActivity)
                .replace("; wv)", ")").replace(Regex("Version/[0-9.]+ "), "")
        }
        playerWeb.isFocusable = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setCookie("https://m.youtube.com", "SOCS=CAI; domain=.youtube.com; path=/")
        playerWeb.addJavascriptInterface(PlayerJs(), "KTP")
        installPlayerScript()

        playerWeb.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                if (AdFilter.isAd(req.url.toString())) AdFilter.emptyResponse() else null

            // Chỉ cho mở đúng trang của video đang phát; mọi link khác (app YouTube, trình duyệt,
            // video khác, kênh khác…) đều bị chặn
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val p = cur ?: return true
                val u = req.url
                val host = u.host ?: return true
                val ok = (u.scheme == "https") && AdFilter.matches(host, "youtube.com") &&
                    u.path == "/watch" && u.getQueryParameter("v") == p.videoId
                return !ok
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (scriptHandler == null && isYoutube(url)) view.evaluateJavascript(pageScript, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (scriptHandler == null && isYoutube(url)) view.evaluateJavascript(pageScript, null)
            }
        }
        playerBox.addView(playerWeb, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Lớp che màu đen cho tới khi đã kiểm tra xong video
        cover = View(this).apply { setBackgroundColor(Color.BLACK) }
        playerBox.addView(cover, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Lớp trong suốt hứng mọi chạm: bé không bấm được gì của YouTube
        val shield = View(this).apply {
            isClickable = true
            setOnClickListener { showControls() }
        }
        playerBox.addView(shield, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        spinner = ProgressBar(this).apply { isIndeterminate = true }
        playerBox.addView(spinner, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))

        // Nhắc "sắp hết giờ" ở góc trên
        notice = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0xCCE07F00.toInt()) }
            visibility = View.GONE
        }
        playerBox.addView(notice, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(20) })

        // Màn hình "hết giờ" phủ kín video
        timeUpView = TextView(this).apply {
            text = "🌙\n\nHôm nay xem kênh này đủ rồi!\nMai xem tiếp nhé."
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setBackgroundColor(0xF2241A10.toInt())
            isClickable = true
            visibility = View.GONE
        }

        // Thanh tiến độ mỏng ở đáy
        progressTrack = FrameLayout(this).apply { setBackgroundColor(0x55FFFFFF) }
        progress = View(this).apply { setBackgroundColor(Color.parseColor("#FFA000")) }
        progressTrack.addView(progress, FrameLayout.LayoutParams(0, MATCH_PARENT))
        playerBox.addView(progressTrack, FrameLayout.LayoutParams(MATCH_PARENT, dp(6), Gravity.BOTTOM))

        // Nút cho bé: to, ít
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(bigButton("🏠") { closePlayer() })
        controls.addView(bigButton("⏪") { cmd("back10"); showControls() })
        playBtn = bigButton("⏸") { cmd("toggle"); showControls() }
        controls.addView(playBtn)
        controls.addView(bigButton("⏩") { cmd("fwd10"); showControls() })
        // Xoay ngang toàn màn hình (chạy được cả khi máy bật khóa xoay)
        fullBtn = iconButton(R.drawable.ic_fullscreen) { store.playLandscape = !store.playLandscape; applyPlayerOrientation(); showControls() }
        controls.addView(fullBtn)
        playerBox.addView(controls, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(28) })

        playerBox.addView(timeUpView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(playerBox, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    /** Chỗ cho mỗi nút (dp): co lại theo màn hình để 5 nút vừa một hàng khi dựng dọc. */
    private fun btnCell(): Int {
        val sw = resources.configuration.smallestScreenWidthDp
        return minOf(if (sw < 600) 88 else 132, (sw - 8) / 5)
    }
    private fun btnMargin() = dp(btnCell()) / 12
    private fun btnSize() = dp(btnCell()) - 2 * btnMargin()

    private fun roundBg() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0xB3000000.toInt())
        setStroke(dp(3), 0xCCFFFFFF.toInt())
    }

    private fun bigButton(label: String, onTap: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, btnSize() * 0.4f)
        setTextColor(Color.WHITE)
        background = roundBg()
        layoutParams = LinearLayout.LayoutParams(btnSize(), btnSize()).apply {
            marginStart = btnMargin(); marginEnd = btnMargin()
        }
        setOnClickListener { onTap() }
    }

    private fun iconButton(icon: Int, onTap: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = btnSize() / 4
        setPadding(pad, pad, pad, pad)
        background = roundBg()
        contentDescription = "Xoay ngang toàn màn hình"
        layoutParams = LinearLayout.LayoutParams(btnSize(), btnSize()).apply {
            marginStart = btnMargin(); marginEnd = btnMargin()
        }
        setOnClickListener { onTap() }
    }

    /** Đang xem video: xoay ngang nếu đã bấm nút, không thì xoay theo máy. */
    private fun applyPlayerOrientation() {
        val land = cur != null && store.playLandscape
        requestedOrientation = if (land) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        fullBtn.setImageResource(if (store.playLandscape) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen)
    }

    private fun installPlayerScript() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        scriptHandler?.remove()
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(
            playerWeb, pageScript, setOf("https://*.youtube.com", "https://youtube.com")
        )
    }

    private fun isYoutube(url: String?): Boolean {
        val host = url?.let { Uri.parse(it).host } ?: return false
        return AdFilter.matches(host, "youtube.com")
    }

    private fun cmd(c: String) = playerWeb.evaluateJavascript("window.__ktCmd && __ktCmd('$c')", null)

    private fun showControls() {
        controls.visibility = View.VISIBLE
        progressTrack.visibility = View.VISIBLE
        ui.removeCallbacks(hideControls)
        ui.postDelayed(hideControls, 4000)
    }

    private val watchdog = Runnable {
        val p = cur ?: return@Runnable
        if (!p.shown) closePlayer("Không mở được video, thử lại sau nhé")
    }

    private fun startPlayer(key: String, videoId: String) {
        val src = store.sourceByKey(key)
        // Lớp chặn: chỉ phát video mà app tự lấy ra từ một kênh/danh sách đang được phép
        if (src != null && store.blocked(key)) {
            toast("Hôm nay xem kênh này đủ rồi 🌙")
            event("sources", stateJson())
            return
        }
        if (src == null || allowed[videoId] != key || !Regex("""[\w-]{11}""").matches(videoId)) {
            toast("Video này không có trong danh sách")
            return
        }
        cur = Playing(videoId, src)
        playerBox.visibility = View.VISIBLE
        cover.visibility = View.VISIBLE
        spinner.visibility = View.VISIBLE
        controls.visibility = View.VISIBLE
        playBtn.text = "⏸"
        applyPlayerOrientation()
        setProgress(0f)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        playerWeb.loadUrl("https://m.youtube.com/watch?v=$videoId")
        ui.removeCallbacks(watchdog)
        ui.postDelayed(watchdog, 30_000)
    }

    private fun closePlayer(message: String? = null) {
        val p = cur ?: return
        flushUsage(p)
        cur = null
        notice.visibility = View.GONE
        timeUpView.visibility = View.GONE
        ui.removeCallbacks(watchdog)
        ui.removeCallbacks(hideControls)
        playerWeb.stopLoading()
        playerWeb.loadUrl("about:blank")
        playerBox.visibility = View.GONE
        applyPlayerOrientation() // về lưới video: lại xoay theo máy
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        message?.let { toast(it) }
        event("closed")
    }

    /** Ghi số giây vừa xem vào bộ nhớ (đếm theo kênh/danh sách phát). */
    private fun flushUsage(p: Playing) {
        val s = p.unsaved.toInt()
        if (s > 0) {
            store.addUsed(p.src.key, s)
            p.unsaved -= s
        }
    }

    private val hideNotice = Runnable { notice.visibility = View.GONE }
    private fun showNotice(text: String, ms: Long) {
        notice.text = text
        notice.visibility = View.VISIBLE
        ui.removeCallbacks(hideNotice)
        ui.postDelayed(hideNotice, ms)
    }

    /** Hết giờ: dừng video ngay, báo 3 giây rồi về lưới (kênh tự ẩn tới mai). */
    private fun timeUp() {
        cmd("pause")
        controls.visibility = View.GONE
        notice.visibility = View.GONE
        timeUpView.visibility = View.VISIBLE
        val p = cur
        ui.postDelayed({
            if (cur === p) closePlayer()
            pool.execute { event("sources", stateJson()) }
        }, 3500)
    }

    private fun setProgress(f: Float) {
        val w = progressTrack.width
        progress.layoutParams = (progress.layoutParams as FrameLayout.LayoutParams).apply {
            width = (w * f.coerceIn(0f, 1f)).toInt()
        }
    }

    /** Nhận trạng thái từ kid.js (khoảng 0,4 giây một lần). */
    private fun onPlayerState(s: JSONObject) {
        val p = cur ?: return
        if (p.done) return
        val ad = s.optBoolean("ad")
        val vid = s.optString("vid")
        val urlVid = s.optString("url")

        // 1. Trang đã chuyển sang video khác (tự phát tiếp, gợi ý…) -> dừng ngay
        if (urlVid.isNotEmpty() && urlVid != p.videoId) {
            p.done = true; closePlayer(); return
        }
        if (vid.isNotEmpty() && vid != p.videoId && !ad) {
            p.done = true; closePlayer(); return
        }

        // 2. Kiểm tra mã kênh của video trước khi cho bé thấy
        val ch = s.optString("ch")
        if (!p.verified && vid == p.videoId && ch.startsWith("UC")) {
            val okChannel = when (p.src.type) {
                "c" -> ch == p.src.id
                else -> true // danh sách phát do phụ huynh tự chọn: chấp nhận mọi video trong đó
            }
            if (!okChannel) {
                p.done = true
                closePlayer("Video này không thuộc kênh được phép")
                return
            }
            p.verified = true
        }

        // 3. Video không phát được (bị chặn ở Việt Nam, giới hạn tuổi…)
        val status = s.optString("status")
        val bad = (status.isNotEmpty() && status != "OK") || (s.has("playable") && !s.optBoolean("playable"))
        if (bad && vid == p.videoId) {
            if (p.badSince == 0L) p.badSince = System.currentTimeMillis()
            else if (System.currentTimeMillis() - p.badSince > 1500) {
                p.done = true
                store.hidden = store.hidden + p.videoId
                event("hidden", JSONObject.quote(p.videoId))
                closePlayer("Video này không xem được, đã ẩn đi")
                return
            }
        } else p.badSince = 0L

        val t = s.optDouble("t", 0.0)
        val d = s.optDouble("d", 0.0)
        val paused = s.optBoolean("paused", true)

        // 4. Hết video -> về lưới video của kênh
        if (!ad && p.shown && (s.optBoolean("ended") || s.optInt("ps", -1) == 0 || (d > 1 && t >= d - 0.3))) {
            p.done = true; closePlayer(); return
        }

        // 5. Đếm thời gian xem (chỉ lúc video thật sự chạy) và giới hạn mỗi ngày
        val now = System.currentTimeMillis()
        if (p.shown && !paused && !ad) {
            if (p.lastTick > 0) p.unsaved += ((now - p.lastTick).coerceIn(0, 2000)) / 1000f
            p.lastTick = now
        } else p.lastTick = 0
        if (p.unsaved >= 10f) flushUsage(p)
        val left = store.secondsLeft(p.src.key)?.let { it - p.unsaved.toInt() }
        if (left != null) {
            if (left <= 60 && !p.warned) {
                p.warned = true
                showNotice("⏰ Sắp hết giờ xem kênh này", 6000)
            }
            if (left <= 0) {
                p.done = true
                flushUsage(p)
                timeUp()
                return
            }
        }

        // 6. Hiện video khi đã kiểm tra xong và đang chạy
        if (p.verified && !ad && !paused && t > 0.05 && !p.shown) {
            p.shown = true
            cover.visibility = View.GONE
            spinner.visibility = View.GONE
            ui.removeCallbacks(watchdog)
            showControls()
        }
        if (p.shown) {
            playBtn.text = if (paused) "▶" else "⏸"
            if (paused) {
                controls.visibility = View.VISIBLE
                ui.removeCallbacks(hideControls)
            }
            if (d > 0) setProgress((t / d).toFloat())
        }
        spinner.visibility = if (!p.shown || (s.optInt("ready", 4) < 3 && !paused)) View.VISIBLE else View.GONE
    }

    inner class PlayerJs {
        @JavascriptInterface
        fun state(json: String) {
            val o = try { JSONObject(json) } catch (e: Exception) { return }
            ui.post { onPlayerState(o) }
        }

        @JavascriptInterface
        fun ended() {
            ui.post {
                val p = cur ?: return@post
                if (p.shown) { p.done = true; closePlayer() }
            }
        }
    }

    // ======================= Khác =======================

    private fun immersive() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onResume() {
        super.onResume()
        // Có thể đã sang ngày mới: kênh hết giờ hôm qua được xem lại
        if (::uiWeb.isInitialized) pool.execute { event("sources", stateJson()) }
    }

    override fun onStop() {
        super.onStop()
        voice.onStop()
        // Bé rời app thì dừng video (không phát nền)
        cur?.let { cmd("pause"); flushUsage(it); it.lastTick = 0 }
        CookieManager.getInstance().flush()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        voice.cancel()
        ui.removeCallbacksAndMessages(null)
        pool.shutdownNow()
        searchPool.shutdownNow()
        playerWeb.destroy()
        uiWeb.destroy()
        super.onDestroy()
    }
}
