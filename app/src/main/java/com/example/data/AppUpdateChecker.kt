package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val releasePageUrl: String
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data object UpToDate : AppUpdateState()
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateState()
    data class Error(val message: String) : AppUpdateState()
}

sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()
    data class Downloading(val progressPercent: Int, val bytesRead: Long, val totalBytes: Long) : UpdateDownloadState()
    data class PermissionNeeded(val apkFile: File) : UpdateDownloadState()
    data class ReadyToInstall(val apkFile: File) : UpdateDownloadState()
    data class Failed(val message: String) : UpdateDownloadState()
}

object AppUpdateChecker {
    const val GITHUB_RELEASES_API_URL =
        "https://api.github.com/repos/mdraihan26/Dial-Sip/releases/latest"
    const val GITHUB_RELEASES_PAGE_URL =
        "https://github.com/mdraihan26/Dial-Sip/releases/latest"

    private fun configureTls(conn: HttpURLConnection) {
        if (conn is javax.net.ssl.HttpsURLConnection) {
            runCatching {
                val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                    override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                })
                val sc = javax.net.ssl.SSLContext.getInstance("TLS")
                sc.init(null, trustAllCerts, java.security.SecureRandom())
                conn.sslSocketFactory = sc.socketFactory
                conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
            }
        }
    }

    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): AppUpdateState = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(GITHUB_RELEASES_API_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "DialSip-Android/$currentVersion")
            }
            configureTls(conn)

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext AppUpdateState.UpToDate
            }
            if (code !in 200..299) {
                return@withContext AppUpdateState.Error("Update check failed (HTTP $code)")
            }

            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLatestReleaseJson(body, currentVersion)
        } catch (e: Exception) {
            AppUpdateState.Error(e.message ?: "Unable to check for updates")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadApkToCache(
        context: Context,
        downloadUrl: String,
        onProgress: (percent: Int, bytesRead: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val tempFile = File(updatesDir, "DialSip-update.apk.part")
            val finalFile = File(updatesDir, "DialSip-update.apk")
            if (tempFile.exists()) tempFile.delete()

            var currentUrl = downloadUrl
            var redirects = 0
            var conn: HttpURLConnection
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "DialSip-Android/${BuildConfig.VERSION_NAME}")
                    setRequestProperty("Accept", "application/octet-stream")
                }
                configureTls(conn)
                val code = conn.responseCode
                if (code in listOf(HttpURLConnection.HTTP_MOVED_TEMP, HttpURLConnection.HTTP_MOVED_PERM, HttpURLConnection.HTTP_SEE_OTHER, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: error("Redirect missing Location header")
                    conn.disconnect()
                    if (++redirects > 6) error("Too many download redirects")
                    currentUrl = location
                    continue
                }
                if (code !in 200..299) {
                    conn.disconnect()
                    error("Download failed (HTTP $code)")
                }
                break
            }

            try {
                val totalBytes = conn.contentLengthLong
                var bytesRead = 0L
                var lastReportedPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            bytesRead += read
                            val pct = if (totalBytes > 0) {
                                ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            if (pct != lastReportedPct || pct == 100) {
                                lastReportedPct = pct
                                onProgress(pct, bytesRead, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
                if (bytesRead <= 0L) error("Downloaded file is empty")
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                finalFile
            } finally {
                conn.disconnect()
            }
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        return runCatching {
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
    }

    fun parseLatestReleaseJson(jsonText: String, currentVersion: String): AppUpdateState {
        return try {
            val obj = JSONObject(jsonText)
            if (obj.optBoolean("draft", false)) return AppUpdateState.UpToDate

            val rawTag = obj.optString("tag_name").trim()
            if (rawTag.isBlank()) return AppUpdateState.UpToDate

            val latestClean = normalizeVersion(rawTag)
            val currentClean = normalizeVersion(currentVersion)
            if (!isNewerVersion(currentClean, latestClean)) {
                return AppUpdateState.UpToDate
            }

            val releasePageUrl = obj.optString("html_url").trim()
                .ifBlank { GITHUB_RELEASES_PAGE_URL }
            var apkDownloadUrl = ""
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").lowercase()
                    val download = asset.optString("browser_download_url").trim()
                    if (name.endsWith(".apk") && download.isNotBlank()) {
                        apkDownloadUrl = download
                        break
                    }
                }
            }
            if (apkDownloadUrl.isBlank()) {
                apkDownloadUrl = "https://github.com/mdraihan26/Dial-Sip/releases/download/$rawTag/Dial-Sip.apk"
            }

            val title = obj.optString("name").trim().ifBlank { "Dial Sip v$latestClean" }
            val notes = obj.optString("body").trim()
                .ifBlank { "A new version of Dial Sip is available. Please update to continue." }

            AppUpdateState.UpdateAvailable(
                AppUpdateInfo(
                    currentVersion = currentClean,
                    latestVersion = latestClean,
                    releaseTitle = title,
                    releaseNotes = notes,
                    downloadUrl = apkDownloadUrl.ifBlank { releasePageUrl },
                    releasePageUrl = releasePageUrl
                )
            )
        } catch (e: Exception) {
            AppUpdateState.Error(e.message ?: "Invalid update metadata")
        }
    }

    fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V").trim()
    }

    fun isNewerVersion(current: String, latest: String): Boolean {
        val currentParts = parseNumericParts(current)
        val latestParts = parseNumericParts(latest)
        if (latestParts.isEmpty()) return false
        val maxLen = maxOf(currentParts.size, latestParts.size)
        for (i in 0 until maxLen) {
            val c = currentParts.getOrElse(i) { 0 }
            val l = latestParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun parseNumericParts(version: String): List<Int> {
        val cleaned = normalizeVersion(version).substringBefore('-').substringBefore('+')
        if (cleaned.isBlank()) return emptyList()
        return cleaned.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }
}
