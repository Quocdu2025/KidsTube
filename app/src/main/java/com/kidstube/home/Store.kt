package com.kidstube.home

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Mọi thứ lưu trong máy: danh sách kênh, mã PIN, tùy chọn lọc, video bị ẩn, bộ nhớ tạm lưới video. */
class Store(ctx: Context) {

    private val p: SharedPreferences = ctx.getSharedPreferences("kidstube", Context.MODE_PRIVATE)
    private val cacheDir = File(ctx.cacheDir, "grid").apply { mkdirs() }

    companion object {
        const val CACHE_MS = 3 * 60 * 60 * 1000L

        /**
         * Danh sách mặc định (phụ huynh chọn, mã kênh đã kiểm ngày 2026-12-09).
         * Ảnh đại diện có sẵn; nếu sau này ảnh hỏng thì xóa đi để app tự tải lại.
         */
        val DEFAULTS = listOf(
            // Tiếng Việt
            Yt.Source("c", "UC5ezaYrzZpyItPSRG27MLpg", "POPS Kids",
                "https://yt3.googleusercontent.com/kJDmqJDRqEBVgHZ-vdtNGU9jeBN8vYqhfsUhCncj4h1-zBipcPbxgcbeTLGkVKA45H3hn6-kDQ=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCqan59B0AOEwggMWgezrNbg", "Vina Cartoon",
                "https://yt3.googleusercontent.com/ytc/AIdro_nxb-aMupv_3wwfFAaPaIYdOQlb0wS4y7Dx2Hjvug4N1b0=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCdnkYTAcF-TuAOERp_gccDQ", "Farmees Việt Nam",
                "https://yt3.googleusercontent.com/ytc/AIdro_kcxqWnGaHfJqCR38Xzgi8Zyd7bkGJnIBDmxvqxkhhnYuI=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCu1DnI5N0aDrzD3zEsOkipw", "Táy Máy Tò Mò",
                "https://yt3.googleusercontent.com/ytc/AIdro_l-aU_Wv4McMX5Tm0YO4JDchQ7zTPVvOeuetygvd3Ifxg=s240-c-k-c0x00ffffff-no-rj"),
            // Học tiếng Anh, toán, chữ
            Yt.Source("c", "UCPlwvN0w4qFSP1FllALB92w", "Numberblocks",
                "https://yt3.googleusercontent.com/lhZzvbA1gptFuwFBPKJBsyCS7eksCbOWdX0iLNZeUygKGysu6veWmSGFVNJTGd9qfvYXoPTJoIw=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UC_qs3c0ehDvZkbiEbOj6Drg", "Alphablocks",
                "https://yt3.googleusercontent.com/4hW2cvLDW8yX5v3O_PzzyfHhQ0MCv_URg_OFOdElQ0jJ-BmiS0zXMUwikr-D1WMkC2taQO-S=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCLsooMJoIpl_7ux2jvdPB-Q", "Super Simple Songs",
                "https://yt3.googleusercontent.com/x7yHOvSWKX_olv_pgx1Ou4SsHI_eOg27sXy9jbNO15rHMG3y425LnmFIyoxDyvLA8Qi3k_0rWw=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCoookXUzPciGrEZEXmh4Jjg", "Sesame Street",
                "https://yt3.googleusercontent.com/UqIbNSghcysIlsbnGUxGMcY1Me7_bJ_zCrjz1oy9PueZVo63d1CnIk1tz8sAmTMNX9ojl4MhDQ=s240-c-k-c0x00ffffff-no-rj"),
            // Khoa học, khám phá
            Yt.Source("c", "UCRFIPG2u1DxKLNuE3y2SjHA", "SciShow Kids",
                "https://yt3.googleusercontent.com/9RKKCG2JPialTt7Aks6PPjLuETae_Yf-_Und4NERTGdn4tHV7xCr1JzJQc0-ir63DYcvK_cYTA=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCxlJ45KjG4XVcQ_hd8j227A", "Peekaboo Kidz",
                "https://yt3.googleusercontent.com/ytc/AIdro_lTFIu2b6QlZMJHCQ2F3--ukEBs8fd_tEahtv38sm8WwME=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCXVCgDuD_QCkI7gTKU7-tpg", "Nat Geo Kids",
                "https://yt3.googleusercontent.com/GsBWcfJJbCKMQ-ndyaeLPqIwfqvU2dughQEl0eGRP8MfvML-HIl5HK_vamdjOWzbvMSLdLINGA=s240-c-k-c0x00ffffff-no-rj"),
            // Vận động, sáng tạo
            Yt.Source("c", "UC5uIZ2KOZZeQDQo_Gsi_qbQ", "Cosmic Kids Yoga",
                "https://yt3.googleusercontent.com/Yc9p76OfTXkdYN5f0iGJqpfmgTZxZkmwvwmL6S7s63QA8UTuBFyBfjL6xYpsX-XdGiKqxfGWkQ=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UC5XMF3Inoi8R9nSI8ChOsdQ", "Art for Kids Hub",
                "https://yt3.googleusercontent.com/2v2xIGZEuGhqBC5wVyqgal0UMtyClFzVVOw7brPTSPtR_Sii_k1BehSxI-e5X_FiKu7nkF36IR4=s240-c-k-c0x00ffffff-no-rj"),
            // Xe cảnh sát
            Yt.Source("c", "UCr-rCvgg21KqfrnGopaQeGw", "Robocar POLI",
                "https://yt3.googleusercontent.com/ytc/AIdro_nSvGziT98qNb1mgo1DXNaLL8NP-YjYVCy9jgVZ4gx8hqk=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCSVSJ1OCSv5ClFgKFTHIDew", "PAW Patrol",
                "https://yt3.googleusercontent.com/B1znwkl0tQLfw9AEBk3DfAl4YT2Xoju5ZbCGrQOzHsLAc0WDHTgfhyMhB01MCMiFetwQmdC8bg=s240-c-k-c0x00ffffff-no-rj"),
            // Đồ chơi lắp ráp
            Yt.Source("c", "UCP-Ng5SXUEt0VE-TXqRdL6g", "LEGO",
                "https://yt3.googleusercontent.com/gH8N9RvRWYqmXjYx9cs9OM5De_VA6w1-qxRYiEd2pJ1VvHvpT0iYhI7NQ8WAApIik0IANfuEoQ=s240-c-k-c0x00ffffff-no-rj"),
            Yt.Source("c", "UCP8LIBb7ohMJJCXc6CTmKpg", "PLAYMOBIL",
                "https://yt3.googleusercontent.com/oQGGbH66h_AfRetcNb0YGkTh2wMouIMrO8hEL2O_nXCr3nt7nI5JA4KmBt9eK_uTCFswGdQqGg=s240-c-k-c0x00ffffff-no-rj"),
            // Xe thật
            Yt.Source("c", "UC5PYHgAzJ1wLEidB58SK6Xw", "Blippi",
                "https://yt3.googleusercontent.com/5RLphM956w5pfV843mKs401NNeshKiq70_KBwHdLVAhdTl323Q_qc1fxZcvyilx7pL_Rij3V=s240-c-k-c0x00ffffff-no-rj"),
        )
    }

    // ---------- Kênh / danh sách phát ----------

    var sources: List<Yt.Source>
        get() {
            val s = p.getString("sources", null) ?: return DEFAULTS
            return try {
                val a = JSONArray(s)
                (0 until a.length()).map { Yt.Source.fromJson(a.getJSONObject(it)) }
            } catch (e: Exception) {
                DEFAULTS
            }
        }
        set(v) {
            p.edit().putString("sources", JSONArray(v.map { it.toJson() }).toString()).apply()
        }

    fun sourceByKey(key: String) = sources.firstOrNull { it.key == key }

    fun resetDefaults() {
        p.edit().remove("sources").apply()
    }

    // ---------- PIN phụ huynh ----------

    private fun hash(pin: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest("kidstube:$pin".toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    val hasPin get() = p.contains("pin")
    fun setPin(pin: String) = p.edit().putString("pin", hash(pin)).apply()
    fun checkPin(pin: String) = p.getString("pin", null) == hash(pin)

    // ---------- Lọc ----------

    var noLive: Boolean
        get() = p.getBoolean("noLive", true)
        set(v) = p.edit().putBoolean("noLive", v).apply()

    // ---------- Ẩn kênh, giới hạn phút mỗi ngày ----------

    /** Kênh bố mẹ tạm ẩn (vẫn giữ trong danh sách). */
    var hiddenSources: Set<String>
        get() = p.getStringSet("hiddenSrc", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("hiddenSrc", v).apply()

    /** Giới hạn phút mỗi ngày của từng kênh (0 / không có = không giới hạn). */
    private fun intMap(name: String): MutableMap<String, Int> {
        val o = try { JSONObject(p.getString(name, "{}")!!) } catch (e: Exception) { JSONObject() }
        return o.keys().asSequence().associateWith { o.optInt(it) }.toMutableMap()
    }
    private fun saveMap(name: String, m: Map<String, Int>) =
        p.edit().putString(name, JSONObject(m.filterValues { it > 0 }).toString()).apply()

    fun limitOf(key: String) = intMap("limits")[key] ?: 0
    fun setLimit(key: String, minutes: Int) = saveMap("limits", intMap("limits").apply { put(key, minutes) })

    /** Số giây đã xem hôm nay + số phút bố mẹ cho thêm hôm nay. Sang ngày mới tự về 0. */
    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    private fun dayMap(name: String): MutableMap<String, Int> {
        if (p.getString("usageDay", "") != today()) {
            p.edit().putString("usageDay", today()).remove("used").remove("bonus").apply()
        }
        return intMap(name)
    }

    fun usedSeconds(key: String) = dayMap("used")[key] ?: 0
    fun addUsed(key: String, seconds: Int) {
        if (seconds <= 0) return
        val m = dayMap("used")
        m[key] = (m[key] ?: 0) + seconds
        saveMap("used", m)
    }

    fun bonusOf(key: String) = dayMap("bonus")[key] ?: 0
    fun addBonus(key: String, minutes: Int) {
        val m = dayMap("bonus")
        m[key] = (m[key] ?: 0) + minutes
        saveMap("bonus", m)
    }

    /** Số giây còn được xem hôm nay; null = không giới hạn. */
    fun secondsLeft(key: String): Int? {
        val lim = limitOf(key)
        if (lim <= 0) return null
        return (lim + bonusOf(key)) * 60 - usedSeconds(key)
    }

    /** Bé không thấy kênh này: bố mẹ ẩn, hoặc hôm nay đã hết giờ. */
    fun blocked(key: String): Boolean = key in hiddenSources || (secondsLeft(key)?.let { it <= 0 } ?: false)

    /** Đã bấm nút xoay ngang khi xem video: nhớ cho các video sau. */
    var playLandscape: Boolean
        get() = p.getBoolean("playLand", false)
        set(v) = p.edit().putBoolean("playLand", v).apply()

    /** Bỏ video dài quá N phút; 0 = không giới hạn. */
    var maxMinutes: Int
        get() = p.getInt("maxMin", 0)
        set(v) = p.edit().putInt("maxMin", v).apply()

    /** Video không phát được (bị chặn ở Việt Nam, giới hạn tuổi…): không hiện nữa. */
    var hidden: Set<String>
        get() = p.getStringSet("hidden", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("hidden", v).apply()

    fun keep(v: Yt.Video): Boolean {
        if (v.upcoming) return false
        if (v.live && noLive) return false
        val max = maxMinutes
        if (max > 0 && v.seconds > max * 60) return false
        return v.id !in hidden
    }

    // ---------- Bộ nhớ tạm trang đầu của lưới video ----------

    private fun cacheFile(key: String) = File(cacheDir, key.replace(Regex("[^\\w-]"), "_") + ".json")

    fun readCache(key: String): Yt.Page? {
        val f = cacheFile(key)
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > CACHE_MS) return null
        return try {
            val o = JSONObject(f.readText())
            val a = o.getJSONArray("v")
            Yt.Page((0 until a.length()).map {
                val x = a.getJSONObject(it)
                Yt.Video(x.getString("id"), x.optString("t"), x.optInt("s"), x.optBoolean("l"), x.optBoolean("u"))
            }, o.optString("n").ifEmpty { null })
        } catch (e: Exception) {
            null
        }
    }

    fun writeCache(key: String, page: Yt.Page) {
        val a = JSONArray(page.videos.map {
            JSONObject().put("id", it.id).put("t", it.title).put("s", it.seconds).put("l", it.live).put("u", it.upcoming)
        })
        cacheFile(key).writeText(JSONObject().put("v", a).put("n", page.next ?: "").toString())
    }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { it.delete() }
    }
}
