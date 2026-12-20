package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.prefs.AppThemeMode
import com.example.data.prefs.UserSettings
import com.example.data.search.OcrModelState
import com.example.data.storage.EmbeddedTextVerdict
import com.example.data.storage.PdfEmbeddedTextReport
import com.example.data.storage.StorageStats
import com.example.data.update.ApkDownloadState
import com.example.data.update.GitHubReleaseInfo
import com.example.data.update.GitHubUpdateChecker
import com.example.data.update.UpdateCheckState
import java.io.File
import com.example.ui.theme.DarkHeaderCharcoal
import com.example.ui.theme.InkBlack
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.NewsprintCream
import com.example.ui.theme.PlayfairFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.StarBlue
import com.example.ui.theme.StarGreen
import com.example.ui.theme.StarRed
import com.example.ui.theme.StarYellow
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: UserSettings,
    storageStats: StorageStats,
    updateCheckState: UpdateCheckState = UpdateCheckState.Idle,
    apkDownloadState: ApkDownloadState = ApkDownloadState.Idle,
    ocrModelState: OcrModelState = OcrModelState.NotInstalled,
    isCheckingEmbeddedText: Boolean = false,
    embeddedTextReport: PdfEmbeddedTextReport? = null,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onToggleWifiOnlyDownloads: (Boolean) -> Unit,
    onToggleRememberLastPage: (Boolean) -> Unit,
    onPickDownloadFolder: () -> Unit,
    onResetDownloadFolder: () -> Unit,
    onClearTemporaryCache: () -> Unit,
    onDownloadOcrModel: () -> Unit = {},
    onCheckEmbeddedText: () -> Unit = {},
    onGitHubRepoChange: (String) -> Unit = {},
    onCheckForUpdates: (String) -> Unit = {},
    onDownloadAndInstallUpdate: (GitHubReleaseInfo) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onInstallDownloadedApk: (File) -> Unit = {},
    onOpenExternalUrl: (String) -> Unit = {},
    onLogoTap: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    val isDarkTheme = LocalIsDarkTheme.current
    val accentColor = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary

    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            title = {
                Text(
                    text = "Clear temporary cache?",
                    fontFamily = PlayfairFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes cached front-page thumbnails and temporary render copies. Your saved edition PDFs in ${settings.downloadFolderDisplayName} will not be deleted.",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheConfirm = false
                        onClearTemporaryCache()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = accentColor),
                    modifier = Modifier.testTag("settings_confirm_clear_cache_btn")
                ) {
                    Text("Clear Cache", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearCacheConfirm = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = accentColor)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("settings_screen_root")
    ) {
        // Editorial Settings Header matching the main Press Enterprise top bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .testTag("settings_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        text = "Settings",
                        fontFamily = PlayfairFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                HorizontalDivider(
                    thickness = EditorialBarDimensions.TopDividerThickness,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(EditorialBarDimensions.TopAccentThickness)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }

        // Scrollable Settings Body (centered max 600dp for tablets/foldables)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 1. APPEARANCE
                SettingsSectionBlock(title = "APPEARANCE") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "App Theme",
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Switch between classic light newsprint and dark editorial charcoal chrome.",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        ThemeModeSelectorRow(
                            selectedMode = settings.themeMode,
                            onSelectMode = onSelectThemeMode
                        )
                    }
                }

                // 2. DOWNLOADS & STORAGE
                SettingsSectionBlock(title = "DOWNLOADS & STORAGE") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "PDF Download Folder",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (settings.isUsingCustomFolder) {
                                        settings.downloadFolderDisplayName
                                    } else {
                                        "${settings.downloadFolderDisplayName} (Default)"
                                    },
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = accentColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("settings_download_folder_path")
                                )
                            }
                        }

                        Text(
                            text = "Downloaded editions are saved as PE-YYYYMMDD.pdf in this folder so you can read offline or access them in your file manager.",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val buttonBorderColor = MaterialTheme.colorScheme.onPrimaryContainer

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onPickDownloadFolder,
                                border = BorderStroke(1.5.dp, buttonBorderColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_choose_folder_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Choose Folder", maxLines = 1)
                            }

                            if (settings.isUsingCustomFolder) {
                                OutlinedButton(
                                    onClick = onResetDownloadFolder,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                                    border = BorderStroke(1.5.dp, buttonBorderColor),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("settings_reset_folder_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.RestartAlt,
                                        contentDescription = "Reset to default folder",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Default")
                                }
                            }
                        }

                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        )

                        SettingsToggleRow(
                            icon = Icons.Outlined.Wifi,
                            title = "Wi-Fi only downloads",
                            subtitle = "Ask before downloading full editions (15–25 MB) on mobile data, with one-tap override.",
                            checked = settings.wifiOnlyDownloads,
                            onCheckedChange = onToggleWifiOnlyDownloads,
                            switchTestTag = "settings_wifi_only_switch"
                        )

                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Saved Editions & Cache",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val editionLabel = if (storageStats.savedEditionCount == 1) {
                                    "1 edition saved"
                                } else {
                                    "${storageStats.savedEditionCount} editions saved"
                                }
                                Text(
                                    text = "$editionLabel · ${formatBytesReadable(storageStats.tempCacheBytes)} temp cache",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            val clearEnabled = storageStats.tempCacheBytes > 0L
                            OutlinedButton(
                                onClick = { showClearCacheConfirm = true },
                                enabled = clearEnabled,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = accentColor,
                                    disabledContentColor = accentColor.copy(alpha = 0.38f)
                                ),
                                border = BorderStroke(
                                    width = 1.5.dp,
                                    color = if (clearEnabled) {
                                        buttonBorderColor
                                    } else {
                                        buttonBorderColor.copy(alpha = 0.35f)
                                    }
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("settings_clear_cache_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clear")
                            }
                        }
                    }
                }

                // 3. READING
                SettingsSectionBlock(title = "READING") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        SettingsToggleRow(
                            icon = Icons.Outlined.BookmarkBorder,
                            title = "Remember last page per edition",
                            subtitle = "Reopen each edition on the page you left off instead of starting on page 1.",
                            checked = settings.rememberLastPagePerEdition,
                            onCheckedChange = onToggleRememberLastPage,
                            switchTestTag = "settings_remember_page_switch"
                        )
                    }
                }

                // 4. OFFLINE SEARCH (OCR)
                SettingsSectionBlock(title = "OFFLINE SEARCH (OCR)") {
                    OcrModelSettingsCardContent(
                        ocrModelState = ocrModelState,
                        isCheckingEmbeddedText = isCheckingEmbeddedText,
                        embeddedTextReport = embeddedTextReport,
                        accentColor = accentColor,
                        onDownloadOcrModel = onDownloadOcrModel,
                        onCheckEmbeddedText = onCheckEmbeddedText
                    )
                }

                // 5. UPDATES (GitHub Releases)
                SettingsSectionBlock(title = "UPDATES") {
                    GitHubUpdatesCardContent(
                        savedRepo = settings.githubRepo,
                        updateCheckState = updateCheckState,
                        apkDownloadState = apkDownloadState,
                        accentColor = accentColor,
                        onRepoChange = onGitHubRepoChange,
                        onCheckForUpdates = onCheckForUpdates,
                        onDownloadAndInstallUpdate = onDownloadAndInstallUpdate,
                        onCancelUpdateDownload = onCancelUpdateDownload,
                        onInstallDownloadedApk = onInstallDownloadedApk,
                        onOpenExternalUrl = onOpenExternalUrl
                    )
                }

                // 5. ABOUT
                SettingsSectionBlock(title = "ABOUT") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "PE Desk",
                                    fontFamily = PlayfairFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME}",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            PressEnterpriseStarLogo(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(42.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = onLogoTap
                                    )
                                    .testTag("about_pe_logo")
                            )
                        }

                        Text(
                            text = "A clean, fast daily reader for Press Enterprise (Bloomsburg, PA) complete editions—featuring pinch-to-zoom reading, smooth edition browsing, and offline PDF access.",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        )

                        AboutInfoRow(label = "Archive Range", value = "Oct 12, 2012 – Present")
                        AboutInfoRow(label = "Typical Drop", value = "Evenings after 9:00 PM ET")
                        AboutInfoRow(label = "Default Folder", value = UserSettings.DEFAULT_DOWNLOAD_FOLDER_LABEL)

                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Independent reader app. All newspaper content remains the property of Press Enterprise.",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GitHubUpdatesCardContent(
    savedRepo: String,
    updateCheckState: UpdateCheckState,
    apkDownloadState: ApkDownloadState,
    accentColor: Color,
    onRepoChange: (String) -> Unit,
    onCheckForUpdates: (String) -> Unit,
    onDownloadAndInstallUpdate: (GitHubReleaseInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallDownloadedApk: (File) -> Unit,
    onOpenExternalUrl: (String) -> Unit
) {
    var repoText by remember(savedRepo) { mutableStateOf(savedRepo) }
    val isChecking = updateCheckState is UpdateCheckState.Checking
    val repoUrl = remember(repoText) { GitHubUpdateChecker.buildRepositoryUrl(repoText) }
    val buttonBorderColor = MaterialTheme.colorScheme.onPrimaryContainer

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.SystemUpdate,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "GitHub app updates",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Automatically checks dilbertwayne29-alt/PE-Free-Edition on startup. Nothing downloads until you approve it.",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        OutlinedTextField(
            value = repoText,
            onValueChange = { updated ->
                repoText = updated
                onRepoChange(updated)
            },
            label = {
                Text(
                    text = "GitHub repository",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 12.5.sp
                )
            },
            placeholder = {
                Text(
                    text = "owner/repo or GitHub URL",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 13.sp
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (!isChecking) {
                        onCheckForUpdates(repoText)
                    }
                }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accentColor,
                focusedLabelColor = accentColor,
                cursorColor = accentColor
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_github_repo_input")
        )

        OutlinedButton(
            onClick = { onCheckForUpdates(repoText) },
            enabled = !isChecking,
            border = BorderStroke(1.25.dp, buttonBorderColor),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("settings_check_updates_btn")
        ) {
            if (isChecking) {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Checking GitHub...",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Check for Updates",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp
                )
            }
        }

        if (repoUrl != null) {
            TextButton(
                onClick = { onOpenExternalUrl(repoUrl) },
                colors = ButtonDefaults.textButtonColors(contentColor = accentColor),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .height(48.dp)
                    .testTag("settings_open_github_repo_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Open GitHub Repository",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                )
            }
        }

        when (val state = updateCheckState) {
            UpdateCheckState.Idle,
            UpdateCheckState.Checking -> Unit

            is UpdateCheckState.UpdateAvailable -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_update_available_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Update available",
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Text(
                            text = state.summary,
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        val assetDetails = listOfNotNull(
                            state.release.apkAssetName,
                            state.release.formatApkSize()
                        ).joinToString(" · ")
                        if (assetDetails.isNotEmpty()) {
                            Text(
                                text = assetDetails,
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (state.release.body.isNotBlank()) {
                            Text(
                                text = state.release.body,
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        val hasDirectApk = !state.release.apkDownloadUrl.isNullOrBlank()
                        if (hasDirectApk) {
                            when (apkDownloadState) {
                                is ApkDownloadState.Downloading -> {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val progress = apkDownloadState.progress
                                        if (progress != null) {
                                            LinearProgressIndicator(
                                                progress = { progress },
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                            )
                                        } else {
                                            LinearProgressIndicator(
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                            )
                                        }
                                        val progressLabel = if (apkDownloadState.totalBytes > 0L) {
                                            val pct = ((apkDownloadState.progress ?: 0f) * 100).toInt()
                                            "Downloading update… ${formatBytesReadable(apkDownloadState.downloadedBytes)} / ${formatBytesReadable(apkDownloadState.totalBytes)} ($pct%)"
                                        } else {
                                            "Downloading update… ${formatBytesReadable(apkDownloadState.downloadedBytes)}"
                                        }
                                        Text(
                                            text = progressLabel,
                                            fontFamily = PlusJakartaFontFamily,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        OutlinedButton(
                                            onClick = onCancelUpdateDownload,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.25.dp, buttonBorderColor),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("settings_cancel_update_download_btn")
                                        ) {
                                            Text(
                                                text = "Cancel Download",
                                                fontFamily = PlusJakartaFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }

                                is ApkDownloadState.ReadyToInstall -> {
                                    Button(
                                        onClick = { onInstallDownloadedApk(apkDownloadState.apkFile) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("settings_install_downloaded_apk_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.SystemUpdate,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Install Update",
                                            fontFamily = PlusJakartaFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }

                                is ApkDownloadState.Failed -> {
                                    Text(
                                        text = apkDownloadState.message,
                                        fontFamily = PlusJakartaFontFamily,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Button(
                                        onClick = { onDownloadAndInstallUpdate(state.release) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("settings_download_install_update_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Retry Download & Install",
                                            fontFamily = PlusJakartaFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }

                                ApkDownloadState.Idle -> {
                                    Button(
                                        onClick = { onDownloadAndInstallUpdate(state.release) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("settings_download_install_update_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Download & Install",
                                            fontFamily = PlusJakartaFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { onOpenExternalUrl(state.release.htmlUrl) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.25.dp, buttonBorderColor),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_open_github_release_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Open Release on GitHub",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            Button(
                                onClick = { onOpenExternalUrl(state.release.htmlUrl) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_open_github_release_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Open Release on GitHub",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }

            is UpdateCheckState.UpToDate -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("settings_update_up_to_date_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = StarGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.summary,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            is UpdateCheckState.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("settings_update_error_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun OcrModelSettingsCardContent(
    ocrModelState: OcrModelState,
    isCheckingEmbeddedText: Boolean,
    embeddedTextReport: PdfEmbeddedTextReport?,
    accentColor: Color,
    onDownloadOcrModel: () -> Unit,
    onCheckEmbeddedText: () -> Unit
) {
    val buttonBorderColor = MaterialTheme.colorScheme.onPrimaryContainer
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "On-demand OCR model",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Download text recognition only if you want to search inside downloaded PDF editions. Keeps the app installer much smaller.",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        when (ocrModelState) {
            OcrModelState.Checking -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    CircularProgressIndicator(
                        color = accentColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Checking availability…",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OcrModelState.NotInstalled -> {
                Button(
                    onClick = onDownloadOcrModel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.25.dp, buttonBorderColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_download_ocr_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Download OCR Model",
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                }
            }

            is OcrModelState.Downloading -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val progress = ocrModelState.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                    val pct = ocrModelState.progress?.let { " (${(it * 100).toInt()}%)" }.orEmpty()
                    Text(
                        text = "Downloading via Google Play Services…$pct",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OcrModelState.Installed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("settings_ocr_installed_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = StarGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Installed · Ready for offline scanning & indexing",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            is OcrModelState.Failed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = ocrModelState.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(
                    onClick = onDownloadOcrModel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.25.dp, buttonBorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_retry_ocr_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Retry OCR Download",
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                }
            }

            is OcrModelState.Unavailable -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = ocrModelState.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.75.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )

        OutlinedButton(
            onClick = onCheckEmbeddedText,
            enabled = !isCheckingEmbeddedText,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.25.dp, buttonBorderColor),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("settings_check_embedded_text_btn")
        ) {
            if (isCheckingEmbeddedText) {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Inspecting PDFs…",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            } else {
                Text(
                    text = "Test PDFs for Embedded Text",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
        }

        if (embeddedTextReport != null) {
            val isPositive = embeddedTextReport.verdict == EmbeddedTextVerdict.EMBEDDED_TEXT ||
                embeddedTextReport.verdict == EmbeddedTextVerdict.MIXED
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("settings_embedded_text_report"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = embeddedTextReport.summary,
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    color = if (isPositive) StarGreen else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = embeddedTextReport.details,
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!embeddedTextReport.sampleSnippet.isNullOrBlank()) {
                    Text(
                        text = "Sample: \"${embeddedTextReport.sampleSnippet}\"",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionBlock(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            fontFamily = PlusJakartaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp,
            letterSpacing = 1.1.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp)
                )
        ) {
            content()
        }
    }
}

@Composable
private fun ThemeModeSelectorRow(
    selectedMode: AppThemeMode,
    onSelectMode: (AppThemeMode) -> Unit
) {
    val items = listOf(
        Triple(AppThemeMode.LIGHT, Icons.Outlined.LightMode, "settings_theme_light"),
        Triple(AppThemeMode.DARK, Icons.Outlined.DarkMode, "settings_theme_dark"),
        Triple(AppThemeMode.SYSTEM, Icons.Outlined.BrightnessAuto, "settings_theme_system")
    )

    val isDarkTheme = LocalIsDarkTheme.current
    val selectedFillColor = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary
    val selectedContentColor = if (isDarkTheme) InkBlack else MaterialTheme.colorScheme.onPrimary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { (mode, icon, tag) ->
            val isSelected = mode == selectedMode
            val containerColor = if (isSelected) {
                selectedFillColor
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
            val contentColor = if (isSelected) {
                selectedContentColor
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            val selectedOutlineColor = MaterialTheme.colorScheme.onPrimaryContainer
            val pillShape = RoundedCornerShape(10.dp)

            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(pillShape)
                    .background(containerColor)
                    .then(
                        if (isSelected) {
                            Modifier.border(
                                width = 1.5.dp,
                                color = selectedOutlineColor,
                                shape = pillShape
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onSelectMode(mode) }
                    .testTag(tag),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = mode.label,
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String
) {
    val isDarkTheme = LocalIsDarkTheme.current
    val iconTint = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.5.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontFamily = PlusJakartaFontFamily,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        EditorialSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTestTag)
        )
    }
}

@Composable
private fun EditorialSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackWidth = 52.dp
    val trackHeight = 30.dp
    val thumbSize = 22.dp
    val thumbInset = 4.dp

    val isDarkTheme = LocalIsDarkTheme.current
    val borderColor = MaterialTheme.colorScheme.onPrimaryContainer
    val checkedTrackFill = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary
    val thumbFill = if (isDarkTheme) DarkHeaderCharcoal else MaterialTheme.colorScheme.onPrimary
    val thumbBorder = if (isDarkTheme) NewsprintCream else borderColor

    val trackColor by animateColorAsState(
        targetValue = if (checked) checkedTrackFill else Color.Transparent,
        label = "editorial_switch_track"
    )
    val thumbOffsetX by animateDpAsState(
        targetValue = if (checked) trackWidth - thumbSize - thumbInset else thumbInset,
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "editorial_switch_thumb_offset"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(width = trackWidth, height = trackHeight)
            .clip(CircleShape)
            .background(trackColor)
            .border(width = 1.5.dp, color = borderColor, shape = CircleShape)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetX)
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbFill)
                .border(width = 1.5.dp, color = thumbBorder, shape = CircleShape)
        )
    }
}

@Composable
private fun AboutInfoRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = PlusJakartaFontFamily,
            fontSize = 12.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = PlusJakartaFontFamily,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PressEnterpriseStarLogo(
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Press Enterprise logo"
        }
    ) {
        val strokeWidth = 1.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val rx = (size.width / 2f) - strokeWidth
        val ry = (size.height / 2f) - strokeWidth
        val sx = rx * 0.40f
        val sy = ry * 0.40f

        val topRed = Path().apply {
            moveTo(cx, cy)
            lineTo(cx, cy - ry)
            lineTo(cx + sx, cy)
            close()
        }
        val rightGreen = Path().apply {
            moveTo(cx, cy)
            lineTo(cx + rx, cy)
            lineTo(cx, cy + sy)
            close()
        }
        val bottomYellow = Path().apply {
            moveTo(cx, cy)
            lineTo(cx, cy + ry)
            lineTo(cx - sx, cy)
            close()
        }
        val leftBlue = Path().apply {
            moveTo(cx, cy)
            lineTo(cx - rx, cy)
            lineTo(cx, cy - sy)
            close()
        }

        val strokeStyle = Stroke(width = strokeWidth, join = StrokeJoin.Miter)
        val blades = listOf(
            topRed to StarRed,
            rightGreen to StarGreen,
            bottomYellow to StarYellow,
            leftBlue to StarBlue
        )
        blades.forEach { (path, fillColor) ->
            drawPath(path = path, color = fillColor)
            drawPath(path = path, color = InkBlack, style = strokeStyle)
        }
    }
}

private fun formatBytesReadable(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
