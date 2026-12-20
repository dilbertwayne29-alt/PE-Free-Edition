package com.example.data.prefs

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.update.GitHubUpdateChecker

enum class AppThemeMode(val storageKey: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    SYSTEM("system", "System");

    companion object {
        fun fromKey(key: String?): AppThemeMode {
            return entries.firstOrNull { it.storageKey == key } ?: LIGHT
        }
    }
}

data class UserSettings(
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val customDownloadTreeUri: String? = null,
    val downloadFolderDisplayName: String = DEFAULT_DOWNLOAD_FOLDER_LABEL,
    val wifiOnlyDownloads: Boolean = true,
    val rememberLastPagePerEdition: Boolean = false,
    val githubRepo: String = GitHubUpdateChecker.DEFAULT_GITHUB_REPO
) {
    val isUsingCustomFolder: Boolean
        get() = !customDownloadTreeUri.isNullOrBlank()

    companion object {
        const val DEFAULT_DOWNLOAD_FOLDER_LABEL = "Downloads / PE Desk"
    }
}

class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): UserSettings {
        val themeMode = AppThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, AppThemeMode.LIGHT.storageKey))
        val treeUri = prefs.getString(KEY_DOWNLOAD_TREE_URI, null)?.takeIf { it.isNotBlank() }
        val displayName = if (treeUri != null) {
            prefs.getString(KEY_DOWNLOAD_FOLDER_LABEL, null)
                ?.takeIf { it.isNotBlank() }
                ?: formatTreeUriDisplayName(Uri.parse(treeUri))
        } else {
            UserSettings.DEFAULT_DOWNLOAD_FOLDER_LABEL
        }
        val wifiOnlyDownloads = prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, true)
        val rememberLastPage = prefs.getBoolean(KEY_REMEMBER_LAST_PAGE, false)
        val githubRepo = prefs.getString(KEY_GITHUB_REPO, null)
            ?.takeIf { it.isNotBlank() }
            ?: GitHubUpdateChecker.DEFAULT_GITHUB_REPO
        return UserSettings(
            themeMode = themeMode,
            customDownloadTreeUri = treeUri,
            downloadFolderDisplayName = displayName,
            wifiOnlyDownloads = wifiOnlyDownloads,
            rememberLastPagePerEdition = rememberLastPage,
            githubRepo = githubRepo
        )
    }

    fun setThemeMode(mode: AppThemeMode): UserSettings {
        prefs.edit().putString(KEY_THEME_MODE, mode.storageKey).apply()
        return loadSettings()
    }

    fun setWifiOnlyDownloads(enabled: Boolean): UserSettings {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, enabled).apply()
        return loadSettings()
    }

    fun setRememberLastPagePerEdition(enabled: Boolean): UserSettings {
        prefs.edit().putBoolean(KEY_REMEMBER_LAST_PAGE, enabled).apply()
        return loadSettings()
    }

    fun getSavedPageForEdition(dateKey: String): Int {
        return prefs.getInt(KEY_EDITION_LAST_PAGE_PREFIX + dateKey, 1).coerceAtLeast(1)
    }

    fun savePageForEdition(dateKey: String, page: Int) {
        prefs.edit().putInt(KEY_EDITION_LAST_PAGE_PREFIX + dateKey, page.coerceAtLeast(1)).apply()
    }

    fun setCustomDownloadFolder(treeUri: Uri): UserSettings {
        val label = formatTreeUriDisplayName(treeUri)
        prefs.edit()
            .putString(KEY_DOWNLOAD_TREE_URI, treeUri.toString())
            .putString(KEY_DOWNLOAD_FOLDER_LABEL, label)
            .apply()
        return loadSettings()
    }

    fun resetDownloadFolderToDefault(): UserSettings {
        prefs.edit()
            .remove(KEY_DOWNLOAD_TREE_URI)
            .remove(KEY_DOWNLOAD_FOLDER_LABEL)
            .apply()
        return loadSettings()
    }

    fun setGitHubRepo(repo: String): UserSettings {
        prefs.edit().putString(KEY_GITHUB_REPO, repo.trim()).apply()
        return loadSettings()
    }

    companion object {
        private const val PREFS_NAME = "pe_desk_user_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DOWNLOAD_TREE_URI = "download_tree_uri"
        private const val KEY_DOWNLOAD_FOLDER_LABEL = "download_folder_label"
        private const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
        private const val KEY_REMEMBER_LAST_PAGE = "remember_last_page_per_edition"
        private const val KEY_EDITION_LAST_PAGE_PREFIX = "edition_last_page_"
        private const val KEY_GITHUB_REPO = "github_update_repo"

        fun formatTreeUriDisplayName(treeUri: Uri): String {
            return try {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                formatDocumentIdForDisplay(docId)
            } catch (_: Exception) {
                treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { null }
                    ?: "Custom Folder"
            }
        }

        fun formatDocumentIdForDisplay(docId: String): String {
            val cleaned = docId.trim()
            if (cleaned.isEmpty()) return "Custom Folder"
            val parts = cleaned.split(":", limit = 2)
            val volume = parts[0]
            val relative = parts.getOrNull(1)?.trim('/') ?: ""
            return when {
                volume.equals("primary", ignoreCase = true) -> {
                    if (relative.isEmpty()) "Internal Storage" else relative.replace("/", " / ")
                }
                volume.equals("home", ignoreCase = true) -> {
                    if (relative.isEmpty()) "Documents" else "Documents / ${relative.replace("/", " / ")}"
                }
                relative.isEmpty() -> volume
                else -> "$volume / ${relative.replace("/", " / ")}"
            }
        }
    }
}
