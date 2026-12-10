package com.myname.xrayclient.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL

/** In-app updater: checks GitHub Releases, downloads the APK, opens the installer. */
object Updater {
    data class UpdateInfo(val version: String, val apkUrl: String, val notes: String)

    private const val LATEST =
        "https://api.github.com/repos/alimorade11/XrayClientPro/releases/latest"

    /** Returns update info when the latest GitHub release is newer than this install. */
    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = URL(LATEST).openConnection().apply {
            connectTimeout = 15000; readTimeout = 15000
            setRequestProperty("User-Agent", "XrayClientPro")
            setRequestProperty("Accept", "application/vnd.github+json")
        }.getInputStream().bufferedReader().readText()
        val json = JSONObject(body)
        val tag = json.optString("tag_name").removePrefix("v")
        val current = context.packageManager
            .getPackageInfo(context.packageName, 0).versionName ?: "0"
        if (!isNewer(tag, current)) return@withContext null
        val assets = json.optJSONArray("assets") ?: return@withContext null
        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) {
                apkUrl = a.optString("browser_download_url"); break
            }
        }
        if (apkUrl.isEmpty()) null
        else UpdateInfo(tag, apkUrl, json.optString("body"))
    }

    private fun isNewer(remote: String, current: String): Boolean {
        val r = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val c = current.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, c.size)) {
            val rv = r.getOrElse(i) { 0 }; val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    /** Downloads the APK into cache, reporting 0..100 progress. */
    suspend fun download(context: Context, info: UpdateInfo,
                         onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "Xray-Client-Pro-${info.version}.apk")
        val conn = URL(info.apkUrl).openConnection().apply {
            connectTimeout = 20000; readTimeout = 60000
            setRequestProperty("User-Agent", "XrayClientPro")
        }
        val total = conn.contentLengthLong
        conn.getInputStream().use { input ->
            out.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n); done += n
                    if (total > 0) onProgress((done * 100 / total).toInt())
                }
            }
        }
        out
    }

    /** Opens the system installer for the downloaded APK. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
