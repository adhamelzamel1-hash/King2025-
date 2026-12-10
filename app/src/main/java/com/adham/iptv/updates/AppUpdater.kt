package com.adham.iptv.updates

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.adham.iptv.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object AppUpdater {

    private const val REPO = "adhamelzamel1-hash/King2025-"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val USER_AGENT = "King2025-Updater"

    data class ReleaseInfo(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val sizeBytes: Long
    )

    sealed class CheckResult {
        data class Available(val release: ReleaseInfo) : CheckResult()
        data object UpToDate : CheckResult()
        data class Failed(val message: String) : CheckResult()
    }

    fun isConfigured(): Boolean =
        REPO.isNotBlank() && !REPO.contains("OWNER", ignoreCase = true)

    suspend fun check(): CheckResult {
        if (!isConfigured()) {
            return CheckResult.Failed("لم يتم ضبط ريبو GitHub بعد")
        }
        return try {
            val body = requestJson(API_URL)
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v").trim()
            if (tag.isBlank()) return CheckResult.Failed("لا يوجد إصدار على GitHub")

            val current = BuildConfig.VERSION_NAME
            if (compareVersions(tag, current) <= 0) return CheckResult.UpToDate

            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            var size = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url")
                        size = asset.optLong("size", 0L)
                        break
                    }
                }
            }
            if (apkUrl.isNullOrBlank()) {
                return CheckResult.Failed("الإصدار الجديد لا يحتوي على ملف APK")
            }

            CheckResult.Available(
                ReleaseInfo(
                    version = tag,
                    notes = json.optString("body").trim(),
                    apkUrl = apkUrl,
                    sizeBytes = size
                )
            )
        } catch (e: Exception) {
            CheckResult.Failed(e.message ?: "تعذر الاتصال بـ GitHub")
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { context.startActivity(intent) }
    }

    suspend fun download(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit
    ): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "king2025-update.apk")
        val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            if (connection.url.protocol != "https") throw IOException("اتصال غير آمن")

            val total = connection.contentLengthLong
            var copied = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) {
                            onProgress(((copied * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            if (target.length() < 1024) throw IOException("ملف التحديث غير صالح")
            return target
        } finally {
            connection.disconnect()
        }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun requestJson(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code == 404) throw IOException("الريبو غير موجود أو غير عام")
            if (code !in 200..299) throw IOException("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        fun parts(value: String) = value
            .split(Regex("[^0-9]+"))
            .filter { it.isNotEmpty() }
            .map { it.toIntOrNull() ?: 0 }

        val left = parts(a)
        val right = parts(b)
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val l = left.getOrElse(i) { 0 }
            val r = right.getOrElse(i) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }
}
