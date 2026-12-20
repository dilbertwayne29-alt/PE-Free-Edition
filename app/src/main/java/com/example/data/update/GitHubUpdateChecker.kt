package com.example.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class GitHubReleaseInfo(
    val ownerRepo: String,
    val tagName: String,
    val title: String,
    val htmlUrl: String,
    val publishedAtMillis: Long?,
    val apkAssetName: String?,
    val apkDownloadUrl: String? = null,
    val apkSizeBytes: Long?,
    val body: String
) {
    fun formatPublishedDate(): String? {
        val millis = publishedAtMillis ?: return null
        return SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.US).format(Date(millis))
    }

    fun formatApkSize(): String? {
        val bytes = apkSizeBytes ?: return null
        if (bytes <= 0L) return null
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpdateAvailable(
        val release: GitHubReleaseInfo,
        val summary: String
    ) : UpdateCheckState
    data class UpToDate(
        val release: GitHubReleaseInfo?,
        val summary: String
    ) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

sealed interface ApkDownloadState {
    data object Idle : ApkDownloadState
    data class Downloading(
        val progress: Float?,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ApkDownloadState
    data class ReadyToInstall(
        val apkFile: File,
        val release: GitHubReleaseInfo
    ) : ApkDownloadState
    data class Failed(val message: String) : ApkDownloadState
}

/**
 * Checks GitHub Releases via the public REST API (over HTTPS using INTERNET).
 * Handles both semantic version tags (e.g. v1.2.0) and rolling CI release tags (e.g. "latest"
 * published by .github/workflows/android.yml). Supports opt-in APK downloading and launching
 * the Android package installer when explicitly approved by the user, plus browser links.
 */
class GitHubUpdateChecker(
    private val context: Context,
    private val okHttpClient: OkHttpClient = createDefaultClient()
) {

    private val downloadClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkLatestRelease(rawRepoInput: String): UpdateCheckState = withContext(Dispatchers.IO) {
        val parsed = parseGitHubOwnerRepo(rawRepoInput)
            ?: return@withContext UpdateCheckState.Error(
                "Enter a valid GitHub repository (for example, owner/repo or https://github.com/owner/repo)."
            )
        val (owner, repo) = parsed
        val ownerRepo = "$owner/$repo"
        val url = "https://api.github.com/repos/$owner/$repo/releases/latest"

        try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PE-Desk-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext UpdateCheckState.Error(
                        "No published GitHub release was found for $ownerRepo."
                    )
                    403 -> return@withContext UpdateCheckState.Error(
                        "GitHub rate limit reached. Please try again in a few minutes."
                    )
                    !in 200..299 -> return@withContext UpdateCheckState.Error(
                        "GitHub returned HTTP ${response.code} while checking $ownerRepo."
                    )
                }

                val jsonBody = response.body?.string().orEmpty()
                if (jsonBody.isBlank()) {
                    return@withContext UpdateCheckState.Error("Received an empty response from GitHub.")
                }

                val release = parseReleaseJson(ownerRepo, jsonBody)
                    ?: return@withContext UpdateCheckState.Error("Could not read release details from GitHub.")

                val installedAtMillis = readAppLastUpdateTimeMillis()
                evaluateRelease(
                    release = release,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    installedAtMillis = installedAtMillis
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            UpdateCheckState.Error(
                "Could not reach GitHub. Check your connection and try again."
            )
        }
    }

    suspend fun downloadApk(
        release: GitHubReleaseInfo,
        onProgress: (ApkDownloadState.Downloading) -> Unit
    ): ApkDownloadState = withContext(Dispatchers.IO) {
        val downloadUrl = release.apkDownloadUrl?.trim().orEmpty()
        if (!isAllowedGitHubDownloadUrl(downloadUrl)) {
            return@withContext ApkDownloadState.Failed(
                "No direct GitHub APK download link was found for this release."
            )
        }

        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        // Clear any older update files before starting a fresh download
        updatesDir.listFiles()?.forEach { file ->
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }

        val safeName = (release.apkAssetName ?: "PE-Desk-update.apk")
            .replace(Regex("""[^A-Za-z0-9._\-]"""), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val tempFile = File(updatesDir, "$safeName.tmp")
        val targetFile = File(updatesDir, safeName)

        try {
            val request = Request.Builder()
                .url(downloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "PE-Desk-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (response.code !in 200..299) {
                    return@withContext ApkDownloadState.Failed(
                        "Download failed (HTTP ${response.code}). You can open the release on GitHub instead."
                    )
                }

                val body = response.body
                    ?: return@withContext ApkDownloadState.Failed("Empty download response from GitHub.")

                val totalBytes = body.contentLength().takeIf { it > 0L }
                    ?: release.apkSizeBytes?.takeIf { it > 0L }
                    ?: -1L

                var downloadedBytes = 0L
                var lastReportTimeMs = 0L
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastReportTimeMs >= 100L) {
                                lastReportTimeMs = now
                                val progress = if (totalBytes > 0L) {
                                    (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                                onProgress(
                                    ApkDownloadState.Downloading(
                                        progress = progress,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }

                if (!isLikelyApkFile(tempFile)) {
                    tempFile.delete()
                    return@withContext ApkDownloadState.Failed(
                        "The downloaded file doesn't appear to be a valid APK."
                    )
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                ApkDownloadState.ReadyToInstall(
                    apkFile = targetFile,
                    release = release
                )
            }
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (_: Exception) {
            tempFile.delete()
            ApkDownloadState.Failed(
                "Could not download the update. Check your connection or open the release on GitHub."
            )
        }
    }

    fun clearDownloadedApks() {
        try {
            val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME)
            updatesDir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun readAppLastUpdateTimeMillis(): Long {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.lastUpdateTime
        } catch (_: Exception) {
            0L
        }
    }

    companion object {
        const val DEFAULT_GITHUB_REPO = "dilbertwayne29-alt/PE-Free-Edition"
        private const val UPDATES_DIR_NAME = "updates"
        private const val ROLLING_TIMESTAMP_GRACE_MS = 5 * 60 * 1000L
        private val OWNER_REPO_REGEX = Regex("""^[A-Za-z0-9_.\-]+/[A-Za-z0-9_.\-]+$""")
        private val SEMVER_REGEX = Regex("""^[vV]?(\d+(?:\.\d+)*)$""")
        private val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com"
        )

        fun isAllowedGitHubDownloadUrl(rawUrl: String?): Boolean {
            if (rawUrl.isNullOrBlank()) return false
            return try {
                val uri = java.net.URI(rawUrl.trim())
                val scheme = uri.scheme?.lowercase(Locale.US)
                val host = uri.host?.lowercase(Locale.US)
                scheme == "https" && host != null && host in ALLOWED_DOWNLOAD_HOSTS
            } catch (_: Exception) {
                false
            }
        }

        fun buildRepositoryUrl(rawRepoInput: String): String? {
            val parsed = parseGitHubOwnerRepo(rawRepoInput) ?: return null
            return "https://github.com/${parsed.first}/${parsed.second}"
        }

        fun createInstallIntent(context: Context, apkFile: File): Intent {
            val apkUri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        private fun isLikelyApkFile(file: File): Boolean {
            if (!file.exists() || file.length() < 4L) return false
            return try {
                file.inputStream().use { input ->
                    val b0 = input.read()
                    val b1 = input.read()
                    b0 == 0x50 && b1 == 0x4B // 'P', 'K' ZIP/APK magic bytes
                }
            } catch (_: Exception) {
                false
            }
        }

        /**
         * Accepts "owner/repo", "github.com/owner/repo", or full URLs like
         * "https://github.com/owner/repo/releases" (optionally ending in ".git").
         */
        fun parseGitHubOwnerRepo(rawInput: String): Pair<String, String>? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null

            var candidate = trimmed
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("www.")

            if (candidate.startsWith("github.com/", ignoreCase = true)) {
                candidate = candidate.substring("github.com/".length)
            }

            val segments = candidate
                .substringBefore('?')
                .substringBefore('#')
                .trim('/')
                .split('/')
                .filter { it.isNotBlank() }

            if (segments.size < 2) return null
            val owner = segments[0]
            val repo = segments[1].removeSuffix(".git")
            val combined = "$owner/$repo"
            return if (OWNER_REPO_REGEX.matches(combined)) owner to repo else null
        }

        /**
         * Parses a GitHub Releases API `/releases/latest` JSON payload.
         */
        fun parseReleaseJson(ownerRepo: String, json: String): GitHubReleaseInfo? {
            return try {
                val obj = JSONObject(json)
                val tagName = obj.optString("tag_name", "").trim()
                val title = obj.optString("name", "").trim().ifEmpty { tagName.ifEmpty { "Latest Release" } }
                val htmlUrl = obj.optString("html_url", "")
                    .trim()
                    .ifEmpty { "https://github.com/$ownerRepo/releases/latest" }
                val publishedAtIso = obj.optString("published_at", "").takeIf { it.isNotBlank() }
                val body = obj.optString("body", "").trim()

                var apkAssetName: String? = null
                var apkDownloadUrl: String? = null
                var apkSizeBytes: Long? = null
                var apkUpdatedAtIso: String? = null

                val assets = obj.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkAssetName = name
                            apkDownloadUrl = asset.optString("browser_download_url", "")
                                .trim()
                                .takeIf { isAllowedGitHubDownloadUrl(it) }
                            apkSizeBytes = asset.optLong("size", 0L).takeIf { it > 0L }
                            apkUpdatedAtIso = asset.optString("updated_at", "").takeIf { it.isNotBlank() }
                            break
                        }
                    }
                }

                // Prefer the APK asset's updated_at timestamp for rolling CI releases
                val timestampMillis = parseIso8601Millis(apkUpdatedAtIso)
                    ?: parseIso8601Millis(publishedAtIso)

                GitHubReleaseInfo(
                    ownerRepo = ownerRepo,
                    tagName = tagName,
                    title = title,
                    htmlUrl = htmlUrl,
                    publishedAtMillis = timestampMillis,
                    apkAssetName = apkAssetName,
                    apkDownloadUrl = apkDownloadUrl,
                    apkSizeBytes = apkSizeBytes,
                    body = body
                )
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Compares dotted numeric versions such as "1.0" and "v1.2.1".
         * Returns negative if current < latest, 0 if equal, positive if current > latest,
         * or null if either string is not a numeric version (e.g. rolling tag "latest").
         */
        fun compareSemanticVersions(current: String, latest: String): Int? {
            val curMatch = SEMVER_REGEX.matchEntire(current.trim()) ?: return null
            val latMatch = SEMVER_REGEX.matchEntire(latest.trim()) ?: return null
            val curParts = curMatch.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
            val latParts = latMatch.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
            val maxLen = maxOf(curParts.size, latParts.size)
            for (i in 0 until maxLen) {
                val c = curParts.getOrElse(i) { 0 }
                val l = latParts.getOrElse(i) { 0 }
                if (c != l) return c.compareTo(l)
            }
            return 0
        }

        fun evaluateRelease(
            release: GitHubReleaseInfo,
            currentVersionName: String,
            installedAtMillis: Long
        ): UpdateCheckState {
            val semverComparison = compareSemanticVersions(currentVersionName, release.tagName)
            val dateLabel = release.formatPublishedDate()

            if (semverComparison != null) {
                return if (semverComparison < 0) {
                    val summary = "Version ${release.tagName} is available (installed: $currentVersionName)."
                    UpdateCheckState.UpdateAvailable(release = release, summary = summary)
                } else {
                    val summary = if (dateLabel != null) {
                        "Version $currentVersionName is up to date (latest published $dateLabel)."
                    } else {
                        "Version $currentVersionName is up to date."
                    }
                    UpdateCheckState.UpToDate(release = release, summary = summary)
                }
            }

            // Rolling release (e.g. tag_name = "latest" from GitHub Actions CI)
            val publishedMillis = release.publishedAtMillis
            if (publishedMillis != null && installedAtMillis > 0L) {
                return if (publishedMillis > installedAtMillis + ROLLING_TIMESTAMP_GRACE_MS) {
                    UpdateCheckState.UpdateAvailable(
                        release = release,
                        summary = "A newer build was published ${dateLabel ?: "on GitHub"}."
                    )
                } else {
                    UpdateCheckState.UpToDate(
                        release = release,
                        summary = "Up to date with the latest build (${dateLabel ?: release.tagName})."
                    )
                }
            }

            // Fallback when timestamps are unavailable
            return UpdateCheckState.UpToDate(
                release = release,
                summary = "Latest release: ${release.title}${if (dateLabel != null) " ($dateLabel)" else ""}."
            )
        }

        fun createDefaultClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .build()
        }

        fun parseIso8601Millis(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            val trimmed = iso.trim()
            val normalized = Regex("""([+-]\d{2}):(\d{2})$""").replace(trimmed, "$1$2")
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ"
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                        isLenient = false
                    }
                    val parsed = sdf.parse(normalized)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
            return null
        }
    }
}
