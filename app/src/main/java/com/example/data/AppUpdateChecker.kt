package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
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

object AppUpdateChecker {
    const val GITHUB_RELEASES_API_URL =
        "https://api.github.com/repos/mdraihan26/Dial-Sip/releases/latest"
    const val GITHUB_RELEASES_PAGE_URL =
        "https://github.com/mdraihan26/Dial-Sip/releases/latest"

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

    /**
     * Compares dotted numeric version strings (e.g. "1.1" vs "1.1.2" or "1.1.10").
     * Returns true strictly when [latest] represents a newer release than [current].
     */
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
