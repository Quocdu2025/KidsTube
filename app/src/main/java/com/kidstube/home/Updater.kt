package com.kidstube.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kiểm tra bản mới trên GitHub (update.json), tải APK và mở màn hình cài đặt.
 * Người dùng chỉ cần bấm "Cài đặt" — không phải gỡ app, không mất đăng nhập.
 */
object Updater {

    private const val PREFS = "updater"
    private const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private val main = Handler(Looper.getMainLooper())

    private data class Info(val code: Int, val name: String, val apk: String, val notes: String)

    /** Tự kiểm tra (tối đa 6 giờ một lần). */
    fun autoCheck(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last", 0) < AUTO_INTERVAL_MS) return
        prefs.edit().putLong("last", now).apply()
        check(activity, manual = false)
    }

    /** Kiểm tra cập nhật. manual = true thì báo cả khi đã là bản mới nhất. */
    fun check(activity: Activity, manual: Boolean) {
        if (manual) toast(activity, "Đang kiểm tra cập nhật…")
        Thread {
            val info = fetchInfo()
            main.post {
                if (activity.isFinishing) return@post
                when {
                    info == null -> if (manual) toast(activity, "Không kiểm tra được, hãy thử lại sau")
                    info.code > BuildConfig.VERSION_CODE -> askUpdate(activity, info)
                    manual -> toast(activity, "Bạn đang dùng bản mới nhất (${BuildConfig.VERSION_NAME})")
                }
            }
        }.start()
    }

    private fun fetchInfo(): Info? = try {
        val text = Net.get(BuildConfig.UPDATE_BASE + "update.json") ?: throw Exception()
        val o = JSONObject(text)
        Info(o.getInt("versionCode"), o.getString("versionName"), o.getString("apk"), o.optString("notes"))
    } catch (e: Exception) {
        null
    }

    private fun askUpdate(activity: Activity, info: Info) {
        AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Có bản mới ${info.name}")
            .setMessage(
                "Bạn đang dùng bản ${BuildConfig.VERSION_NAME}.\n\n" +
                    info.notes.ifBlank { "Sửa lỗi và cải thiện." } +
                    "\n\nCập nhật không xoá danh sách kênh đã lưu."
            )
            .setPositiveButton("Cập nhật") { _, _ -> download(activity, info) }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun download(activity: Activity, info: Info) {
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val label = TextView(activity).apply { text = "Đang tải…" }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * activity.resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p / 2)
            addView(label)
            addView(bar)
        }
        val dialog = AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Đang tải bản ${info.name}")
            .setView(box)
            .setCancelable(false)
            .show()

        Thread {
            val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val out = File(dir, "KidsTube-${info.name}.apk")
            val ok = try {
                val c = URL(info.apk).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = true
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    main.post {
                                        bar.progress = pct
                                        label.text = "Đang tải… $pct% (${done / 1_048_576} / ${total / 1_048_576} MB)"
                                    }
                                }
                            }
                        }
                    }
                }
                c.disconnect()
                out.length() > 100_000
            } catch (e: Exception) {
                false
            }
            main.post {
                dialog.dismiss()
                if (ok) install(activity, out)
                else toast(activity, "Tải bản cập nhật thất bại, hãy thử lại")
            }
        }.start()
    }

    private fun install(activity: Activity, apk: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
            toast(activity, "Bấm \"Cài đặt\" để cập nhật. Lần đầu Android có thể hỏi cho phép cài từ app này.")
        } catch (e: Exception) {
            toast(activity, "Không mở được trình cài đặt")
        }
    }

    private fun toast(ctx: Context, msg: String) =
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}
