package com.example.ui.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewQuilt
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.browser.AdFilterListUi
import com.example.browser.AdFilterUiState
import com.example.browser.FilterRulesSectionState
import com.example.browser.MenuAnimationSpeed
import com.example.browser.MenuStyle
import com.example.browser.SearchEngine
import com.example.data.db.CustomBlockRuleEntity
import com.example.data.prefs.BrowserSettingsState
import com.example.manga.DirectoryAccessStatus
import com.example.manga.DirectoryHealthSnapshot
import com.example.manga.SafLibrarySaver
import com.example.manga.SystemDirectoryRoleStatus
import com.example.manga.formatBytes
import io.github.edsuns.adfilter.DownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SettingsCardRadius = 20.dp

@Immutable
private data class SettingsPalette(
    val background: Color,
    val card: Color,
    val cardElevated: Color,
    val border: Color,
    val accent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val green: Color,
    val red: Color,
    val onAccent: Color,
)

@Composable
private fun rememberSettingsPalette(isDark: Boolean): SettingsPalette {
    val scheme = MaterialTheme.colorScheme
    return remember(isDark, scheme) {
        if (isDark) {
            SettingsPalette(
                background = Color(0xFF0F1923),
                card = Color(0xFF162331),
                cardElevated = Color(0xFF1C2C3D),
                border = Color(0xFF24374B),
                accent = Color(0xFF00A9E8),
                textPrimary = Color(0xFFF1F5F9),
                textSecondary = Color(0xFF9FB0C0),
                green = Color(0xFF7EE2A8),
                red = Color(0xFFFF8A93),
                onAccent = Color(0xFF041C2C),
            )
        } else {
            SettingsPalette(
                background = scheme.background,
                card = scheme.surface,
                cardElevated = scheme.surfaceVariant,
                border = scheme.outline.copy(alpha = 0.55f),
                accent = scheme.primary,
                textPrimary = scheme.onBackground,
                textSecondary = scheme.onSurfaceVariant,
                green = scheme.secondary,
                red = scheme.error,
                onAccent = scheme.onPrimary,
            )
        }
    }
}

private enum class SettingsCategory {
    GENERAL,
    APPEARANCE,
    PRIVACY,
    MANGA,
    DATA,
}

@Composable
internal fun RedesignedSettingsScreen(
    settings: BrowserSettingsState,
    adFilterState: AdFilterUiState,
    customBlockRules: List<CustomBlockRuleEntity>,
    onSaveHomepage: (String) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onToggleFilterList: (String, Boolean) -> Unit,
    onUpdateAllFilters: () -> Unit,
    onDownloadFilterList: (String) -> Unit,
    onAddFilterUrl: (String) -> Boolean,
    onRemoveFilterList: (String) -> Unit,
    onRemoveCustomBlockRule: (Long) -> Unit,
    onTogglePopupBlocker: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectMenuStyle: (MenuStyle) -> Unit,
    onToggleMenuAnimation: (Boolean) -> Unit,
    onSelectMenuAnimationSpeed: (MenuAnimationSpeed) -> Unit,
    onToggleConfirmBeforeExitingGroup: (Boolean) -> Unit,
    onOpenCustomLayout: () -> Unit,
    onOpenCustomDesign: () -> Unit,
    directoryHealth: DirectoryHealthSnapshot?,
    onChooseMangaLibraryFolder: () -> Unit,
    onChooseConverterOutputFolder: () -> Unit,
    onChooseExcluderMangaFolder: () -> Unit,
    onOpenInitialSetup: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
    onClearCookies: () -> Unit,
    onClearAllData: () -> Unit,
    onDismiss: () -> Unit,
    onOpenProcessCenter: () -> Unit = {},
    onToggleProcessCenterEnabled: (Boolean) -> Unit = {},
    onToggleProcessCenterIdleCapsule: (Boolean) -> Unit = {},
    onToggleProcessCenterGlassStyle: (Boolean) -> Unit = {},
    onToggleProcessCenterCompactRows: (Boolean) -> Unit = {},
    onToggleProcessCenterAutoCollapse: (Boolean) -> Unit = {},
    onToggleProcessCenterCompletedCount: (Boolean) -> Unit = {},
    onToggleProcessCenterAnimations: (Boolean) -> Unit = {},
    onSetProcessCenterRetentionDays: (Int) -> Unit = {},
    onOpenEnhancementCenter: () -> Unit = {},
    blockingLogEntries: List<com.example.browser.SanitizedBlockLogEntry> = emptyList(),
    onSelectProtectionMode: (com.example.browser.AdBlockProtectionMode) -> Unit = {},
    onSelectFilterUpdateFrequency: (com.example.browser.FilterUpdateFrequency) -> Unit = {},
    onToggleCosmeticFiltering: (Boolean) -> Unit = {},
    onToggleTrackingProtection: (Boolean) -> Unit = {},
    onToggleRedirectBlocking: (Boolean) -> Unit = {},
    onToggleExternalAppBlocking: (Boolean) -> Unit = {},
    onClearBlockingLog: () -> Unit = {},
    onToggleMediaAutoDetect: (Boolean) -> Unit = {},
    onToggleMediaBackgroundPlay: (Boolean) -> Unit = {},
    onToggleMediaMiniControls: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val palette = rememberSettingsPalette(settings.darkThemeEnabled)

    var activeCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var homepageText by remember(settings.homepageUrl) { mutableStateOf(settings.homepageUrl) }
    var customFilterUrl by remember { mutableStateOf("") }
    var filterRulesSectionState by remember { mutableStateOf(FilterRulesSectionState(isExpanded = false)) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var cacheRefreshToken by remember { mutableIntStateOf(0) }
    val filterDateFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    val cacheSizeBytes by produceState<Long?>(initialValue = null, key1 = cacheRefreshToken) {
        value = withContext(Dispatchers.IO) {
            computeAppCacheSizeBytes(context)
        }
    }

    val enabledFilterCount = remember(adFilterState.filters) {
        adFilterState.filters.count { it.isEnabled }
    }
    val readyDirectoryCount = remember(directoryHealth) {
        listOfNotNull(
            directoryHealth?.mangaFolder,
            directoryHealth?.cbzConverterPath,
            directoryHealth?.excluderManga,
        ).count { it.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED }
    }
    val allMangaReady = directoryHealth != null && readyDirectoryCount == 3

    BackHandler {
        if (searchQuery.isNotBlank()) {
            searchQuery = ""
        } else if (activeCategory != null) {
            activeCategory = null
        } else {
            onDismiss()
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            containerColor = palette.card,
            title = {
                Text(
                    text = stringResource(R.string.confirm_clear_title),
                    color = palette.textPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.confirm_clear_all_msg),
                    color = palette.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        onClearAllData()
                        cacheRefreshToken++
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_confirm),
                        color = palette.red,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = palette.textSecondary,
                    )
                }
            },
        )
    }

    Surface(
        color = palette.background,
        contentColor = palette.textPrimary,
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .testTag("settings_screen_root"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        if (searchQuery.isNotBlank()) {
                            searchQuery = ""
                        } else if (activeCategory != null) {
                            activeCategory = null
                        } else {
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = palette.textPrimary,
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                ) {
                    Text(
                        text = if (activeCategory != null && searchQuery.isBlank()) {
                            settingsCategoryTitle(activeCategory!!)
                        } else {
                            stringResource(R.string.settings_title)
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (activeCategory != null && searchQuery.isBlank()) {
                            stringResource(R.string.settings_title)
                        } else {
                            stringResource(R.string.settings_subtitle_brand)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                    )
                }

                // Subtle theme indicator pill
                Surface(
                    shape = CircleShape,
                    color = palette.card,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Text(
                        text = if (settings.darkThemeEnabled) {
                            stringResource(R.string.settings_theme_dark_label)
                        } else {
                            stringResource(R.string.settings_theme_light_label)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Search bar (shown on Home hub or whenever searching)
            if (activeCategory == null || searchQuery.isNotBlank()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.settings_search_hint),
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = palette.accent,
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.settings_search_clear_cd),
                                    tint = palette.textSecondary,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(SettingsCardRadius),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.card,
                        unfocusedContainerColor = palette.card,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        cursorColor = palette.accent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("settings_search_input"),
                )
            }

            AnimatedContent(
                targetState = if (searchQuery.isNotBlank()) "search" else (activeCategory?.name ?: "home"),
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                label = "settings_navigation",
                modifier = Modifier.weight(1f),
            ) { screenKey ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (screenKey) {
                        "home" -> {
                            SettingsStatusOverviewCard(
                                palette = palette,
                                adBlockEnabled = settings.globalAdBlockEnabled,
                                enabledFilterCount = enabledFilterCount,
                                readyDirectoryCount = readyDirectoryCount,
                                allMangaReady = allMangaReady,
                                cacheSizeBytes = cacheSizeBytes,
                                onPrivacyClick = { activeCategory = SettingsCategory.PRIVACY },
                                onMangaClick = { activeCategory = SettingsCategory.MANGA },
                                onDataClick = { activeCategory = SettingsCategory.DATA },
                            )

                            Spacer(modifier = Modifier.height(2.dp))

                            SettingsCategoryCard(
                                palette = palette,
                                icon = Icons.Rounded.Tune,
                                iconTint = palette.accent,
                                title = stringResource(R.string.settings_cat_general_title),
                                subtitle = stringResource(R.string.settings_cat_general_desc),
                                badgeText = settings.searchEngine.label,
                                badgeColor = palette.accent,
                                testTag = "settings_cat_general",
                                onClick = { activeCategory = SettingsCategory.GENERAL },
                            )
                            SettingsCategoryCard(
                                palette = palette,
                                icon = Icons.Rounded.Palette,
                                iconTint = palette.accent,
                                title = stringResource(R.string.settings_cat_appearance_title),
                                subtitle = stringResource(R.string.settings_cat_appearance_desc),
                                badgeText = if (settings.menuStyle == MenuStyle.CARD) "Card" else "List",
                                badgeColor = palette.textSecondary,
                                testTag = "settings_cat_appearance",
                                onClick = { activeCategory = SettingsCategory.APPEARANCE },
                            )
                            SettingsCategoryCard(
                                palette = palette,
                                icon = Icons.Rounded.Shield,
                                iconTint = if (settings.globalAdBlockEnabled) palette.green else palette.textSecondary,
                                title = stringResource(R.string.settings_cat_privacy_title),
                                subtitle = stringResource(R.string.settings_cat_privacy_desc),
                                badgeText = if (settings.globalAdBlockEnabled) {
                                    stringResource(R.string.settings_status_adblock_on, enabledFilterCount)
                                } else {
                                    stringResource(R.string.settings_status_adblock_off)
                                },
                                badgeColor = if (settings.globalAdBlockEnabled) palette.green else palette.textSecondary,
                                testTag = "settings_cat_privacy",
                                onClick = { activeCategory = SettingsCategory.PRIVACY },
                            )
                            SettingsCategoryCard(
                                palette = palette,
                                icon = Icons.Rounded.LibraryBooks,
                                iconTint = if (allMangaReady) palette.green else palette.red,
                                title = stringResource(R.string.settings_cat_manga_title),
                                subtitle = stringResource(R.string.settings_cat_manga_desc),
                                badgeText = if (allMangaReady) {
                                    stringResource(R.string.settings_status_manga_ready, readyDirectoryCount)
                                } else {
                                    stringResource(R.string.settings_status_manga_attention, readyDirectoryCount)
                                },
                                badgeColor = if (allMangaReady) palette.green else palette.red,
                                testTag = "settings_cat_manga",
                                onClick = { activeCategory = SettingsCategory.MANGA },
                            )
                            SettingsCategoryCard(
                                palette = palette,
                                icon = Icons.Rounded.Backup,
                                iconTint = palette.accent,
                                title = stringResource(R.string.settings_cat_data_title),
                                subtitle = stringResource(R.string.settings_cat_data_desc),
                                badgeText = cacheSizeBytes?.let { formatBytes(it) } ?: "…",
                                badgeColor = palette.textSecondary,
                                testTag = "settings_cat_data",
                                onClick = { activeCategory = SettingsCategory.DATA },
                            )
                        }

                        "search" -> {
                            SettingsSearchResultsContent(
                                query = searchQuery,
                                palette = palette,
                                settings = settings,
                                adFilterState = adFilterState,
                                customBlockRules = customBlockRules,
                                directoryHealth = directoryHealth,
                                cacheSizeBytes = cacheSizeBytes,
                                homepageText = homepageText,
                                onHomepageTextChange = { homepageText = it },
                                onSaveHomepage = onSaveHomepage,
                                onSelectSearchEngine = onSelectSearchEngine,
                                onToggleDarkTheme = onToggleDarkTheme,
                                onSelectMenuStyle = onSelectMenuStyle,
                                onToggleMenuAnimation = onToggleMenuAnimation,
                                onSelectMenuAnimationSpeed = onSelectMenuAnimationSpeed,
                                onToggleConfirmBeforeExitingGroup = onToggleConfirmBeforeExitingGroup,
                                onOpenCustomLayout = onOpenCustomLayout,
                                onOpenCustomDesign = onOpenCustomDesign,
                                onToggleGlobalAdBlock = onToggleGlobalAdBlock,
                                onTogglePopupBlocker = onTogglePopupBlocker,
                                onChooseMangaLibraryFolder = onChooseMangaLibraryFolder,
                                onChooseConverterOutputFolder = onChooseConverterOutputFolder,
                                onChooseExcluderMangaFolder = onChooseExcluderMangaFolder,
                                onOpenInitialSetup = onOpenInitialSetup,
                                onExportBackup = onExportBackup,
                                onImportBackup = onImportBackup,
                                onClearHistory = onClearHistory,
                                onClearCache = {
                                    onClearCache()
                                    cacheRefreshToken++
                                },
                                onClearCookies = onClearCookies,
                                onRequestClearAll = { confirmClearAll = true },
                                onJumpToCategory = { cat ->
                                    searchQuery = ""
                                    activeCategory = cat
                                },
                                onOpenEnhancementCenter = onOpenEnhancementCenter,
                            )
                        }

                        SettingsCategory.GENERAL.name -> {
                            SettingsGeneralSection(
                                palette = palette,
                                settings = settings,
                                homepageText = homepageText,
                                onHomepageTextChange = { homepageText = it },
                                onSaveHomepage = onSaveHomepage,
                                onSelectSearchEngine = onSelectSearchEngine,
                                onToggleDarkTheme = onToggleDarkTheme,
                            )
                        }

                        SettingsCategory.APPEARANCE.name -> {
                            SettingsAppearanceSection(
                                palette = palette,
                                settings = settings,
                                onSelectMenuStyle = onSelectMenuStyle,
                                onToggleMenuAnimation = onToggleMenuAnimation,
                                onSelectMenuAnimationSpeed = onSelectMenuAnimationSpeed,
                                onToggleConfirmBeforeExitingGroup = onToggleConfirmBeforeExitingGroup,
                                onOpenCustomLayout = onOpenCustomLayout,
                                onOpenCustomDesign = onOpenCustomDesign,
                                onOpenProcessCenter = onOpenProcessCenter,
                                onToggleProcessCenterEnabled = onToggleProcessCenterEnabled,
                                onToggleProcessCenterIdleCapsule = onToggleProcessCenterIdleCapsule,
                                onToggleProcessCenterGlassStyle = onToggleProcessCenterGlassStyle,
                                onToggleProcessCenterCompactRows = onToggleProcessCenterCompactRows,
                                onToggleProcessCenterAutoCollapse = onToggleProcessCenterAutoCollapse,
                                onToggleProcessCenterCompletedCount = onToggleProcessCenterCompletedCount,
                                onToggleProcessCenterAnimations = onToggleProcessCenterAnimations,
                                onSetProcessCenterRetentionDays = onSetProcessCenterRetentionDays,
                            )
                        }

                        SettingsCategory.PRIVACY.name -> {
                            SettingsPrivacySection(
                                palette = palette,
                                settings = settings,
                                adFilterState = adFilterState,
                                customBlockRules = customBlockRules,
                                customFilterUrl = customFilterUrl,
                                onCustomFilterUrlChange = { customFilterUrl = it },
                                filterRulesSectionState = filterRulesSectionState,
                                onToggleFilterRulesExpanded = {
                                    filterRulesSectionState = filterRulesSectionState.toggled()
                                },
                                filterDateFormatter = filterDateFormatter,
                                onToggleGlobalAdBlock = onToggleGlobalAdBlock,
                                onTogglePopupBlocker = onTogglePopupBlocker,
                                onToggleFilterList = onToggleFilterList,
                                onUpdateAllFilters = onUpdateAllFilters,
                                onDownloadFilterList = onDownloadFilterList,
                                onAddFilterUrl = onAddFilterUrl,
                                onRemoveFilterList = onRemoveFilterList,
                                onRemoveCustomBlockRule = onRemoveCustomBlockRule,
                                blockingLogEntries = blockingLogEntries,
                                onSelectProtectionMode = onSelectProtectionMode,
                                onSelectFilterUpdateFrequency = onSelectFilterUpdateFrequency,
                                onToggleCosmeticFiltering = onToggleCosmeticFiltering,
                                onToggleTrackingProtection = onToggleTrackingProtection,
                                onToggleRedirectBlocking = onToggleRedirectBlocking,
                                onToggleExternalAppBlocking = onToggleExternalAppBlocking,
                                onClearBlockingLog = onClearBlockingLog,
                                onToggleMediaAutoDetect = onToggleMediaAutoDetect,
                                onToggleMediaBackgroundPlay = onToggleMediaBackgroundPlay,
                                onToggleMediaMiniControls = onToggleMediaMiniControls,
                            )
                        }

                        SettingsCategory.MANGA.name -> {
                            SettingsMangaSection(
                                context = context,
                                palette = palette,
                                settings = settings,
                                directoryHealth = directoryHealth,
                                onChooseMangaLibraryFolder = onChooseMangaLibraryFolder,
                                onChooseConverterOutputFolder = onChooseConverterOutputFolder,
                                onChooseExcluderMangaFolder = onChooseExcluderMangaFolder,
                                onOpenInitialSetup = onOpenInitialSetup,
                                onOpenEnhancementCenter = onOpenEnhancementCenter,
                            )
                        }

                        SettingsCategory.DATA.name -> {
                            SettingsDataSection(
                                palette = palette,
                                cacheSizeBytes = cacheSizeBytes,
                                onExportBackup = onExportBackup,
                                onImportBackup = onImportBackup,
                                onClearHistory = onClearHistory,
                                onClearCache = {
                                    onClearCache()
                                    cacheRefreshToken++
                                },
                                onClearCookies = onClearCookies,
                                onClearAllDataConfirmed = {
                                    onClearAllData()
                                    cacheRefreshToken++
                                },
                                onOpenClearAllDialogFallback = { confirmClearAll = true },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsStatusOverviewCard(
    palette: SettingsPalette,
    adBlockEnabled: Boolean,
    enabledFilterCount: Int,
    readyDirectoryCount: Int,
    allMangaReady: Boolean,
    cacheSizeBytes: Long?,
    onPrivacyClick: () -> Unit,
    onMangaClick: () -> Unit,
    onDataClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(SettingsCardRadius),
        color = palette.card,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_status_overview_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_status_overview_title),
                style = MaterialTheme.typography.titleSmall,
                color = palette.textSecondary,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusTile(
                    label = stringResource(R.string.settings_cat_privacy_title).substringBefore("และ"),
                    value = if (adBlockEnabled) {
                        stringResource(R.string.settings_status_adblock_on, enabledFilterCount)
                    } else {
                        stringResource(R.string.settings_status_adblock_off)
                    },
                    valueColor = if (adBlockEnabled) palette.green else palette.textSecondary,
                    palette = palette,
                    onClick = onPrivacyClick,
                    modifier = Modifier.weight(1f),
                )
                StatusTile(
                    label = "SAF",
                    value = if (allMangaReady) {
                        stringResource(R.string.settings_status_manga_ready, readyDirectoryCount)
                    } else {
                        "$readyDirectoryCount/3"
                    },
                    valueColor = if (allMangaReady) palette.green else palette.red,
                    palette = palette,
                    onClick = onMangaClick,
                    modifier = Modifier.weight(1f),
                )
                StatusTile(
                    label = stringResource(R.string.settings_status_cache_label),
                    value = cacheSizeBytes?.let { formatBytes(it) }
                        ?: stringResource(R.string.settings_status_cache_calculating),
                    valueColor = palette.accent,
                    palette = palette,
                    onClick = onDataClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StatusTile(
    label: String,
    value: String,
    valueColor: Color,
    palette: SettingsPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = valueColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SettingsCategoryCard(
    palette: SettingsPalette,
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    badgeText: String,
    badgeColor: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(SettingsCardRadius),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SettingsCardContainer(
    palette: SettingsPalette,
    borderColor: Color = palette.border,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(SettingsCardRadius),
        color = palette.card,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsStyledSwitchRow(
    palette: SettingsPalette,
    icon: ImageVector? = null,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) palette.accent else palette.textSecondary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.textPrimary,
                fontWeight = FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.cardElevated,
                uncheckedBorderColor = palette.border,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun SettingsGeneralSection(
    palette: SettingsPalette,
    settings: BrowserSettingsState,
    homepageText: String,
    onHomepageTextChange: (String) -> Unit,
    onSaveHomepage: (String) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
) {
    SettingsCardContainer(palette) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Home, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.settings_homepage_label),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
        }
        OutlinedTextField(
            value = homepageText,
            onValueChange = onHomepageTextChange,
            placeholder = { Text(stringResource(R.string.settings_homepage_hint), color = palette.textSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = palette.cardElevated,
                unfocusedContainerColor = palette.cardElevated,
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.border,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_homepage_input"),
        )
        Button(
            onClick = { onSaveHomepage(homepageText) },
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.accent,
                contentColor = palette.onAccent,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("settings_homepage_save"),
        ) {
            Text(stringResource(R.string.settings_homepage_save), fontWeight = FontWeight.SemiBold)
        }
    }

    SettingsCardContainer(palette) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.settings_search_engine),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
        }
        SearchEngine.entries.forEach { engine ->
            val selected = settings.searchEngine == engine
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) palette.accent.copy(alpha = 0.14f) else palette.cardElevated,
                border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onSelectSearchEngine(engine) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { onSelectSearchEngine(engine) },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = palette.accent,
                            unselectedColor = palette.textSecondary,
                        ),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = engine.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (selected) palette.textPrimary else palette.textSecondary,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }

    SettingsCardContainer(palette) {
        SettingsStyledSwitchRow(
            palette = palette,
            icon = Icons.Rounded.DarkMode,
            title = stringResource(R.string.settings_dark_theme),
            subtitle = null,
            checked = settings.darkThemeEnabled,
            onCheckedChange = onToggleDarkTheme,
            testTag = "settings_dark_theme_switch",
        )
    }
}

@Composable
private fun SettingsAppearanceSection(
    palette: SettingsPalette,
    settings: BrowserSettingsState,
    onSelectMenuStyle: (MenuStyle) -> Unit,
    onToggleMenuAnimation: (Boolean) -> Unit,
    onSelectMenuAnimationSpeed: (MenuAnimationSpeed) -> Unit,
    onToggleConfirmBeforeExitingGroup: (Boolean) -> Unit,
    onOpenCustomLayout: () -> Unit,
    onOpenCustomDesign: () -> Unit,
    onOpenProcessCenter: () -> Unit = {},
    onToggleProcessCenterEnabled: (Boolean) -> Unit = {},
    onToggleProcessCenterIdleCapsule: (Boolean) -> Unit = {},
    onToggleProcessCenterGlassStyle: (Boolean) -> Unit = {},
    onToggleProcessCenterCompactRows: (Boolean) -> Unit = {},
    onToggleProcessCenterAutoCollapse: (Boolean) -> Unit = {},
    onToggleProcessCenterCompletedCount: (Boolean) -> Unit = {},
    onToggleProcessCenterAnimations: (Boolean) -> Unit = {},
    onSetProcessCenterRetentionDays: (Int) -> Unit = {},
) {
    SettingsCardContainer(palette) {
        Text(
            text = stringResource(R.string.settings_menu_style),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MenuStyle.entries.forEach { style ->
                val selected = settings.menuStyle == style
                val label = if (style == MenuStyle.CARD) {
                    stringResource(R.string.settings_menu_style_card)
                } else {
                    stringResource(R.string.settings_menu_style_list)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.cardElevated,
                    border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clickable { onSelectMenuStyle(style) }
                        .testTag("settings_menu_style_${style.id}"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) palette.accent else palette.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    SettingsCardContainer(palette) {
        SettingsStyledSwitchRow(
            palette = palette,
            title = stringResource(R.string.settings_menu_animation_enable),
            subtitle = stringResource(R.string.settings_menu_animation_enable_desc),
            checked = settings.menuAnimationEnabled,
            onCheckedChange = onToggleMenuAnimation,
            testTag = "settings_menu_animation_switch",
        )
        Text(
            text = stringResource(R.string.settings_menu_animation_speed),
            style = MaterialTheme.typography.labelLarge,
            color = if (settings.menuAnimationEnabled) palette.textPrimary else palette.textSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MenuAnimationSpeed.entries.forEach { speed ->
                val selected = settings.menuAnimationSpeed == speed
                val speedLabel = when (speed) {
                    MenuAnimationSpeed.SLOW -> stringResource(R.string.settings_menu_animation_slow)
                    MenuAnimationSpeed.NORMAL -> stringResource(R.string.settings_menu_animation_normal)
                    MenuAnimationSpeed.FAST -> stringResource(R.string.settings_menu_animation_fast)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected && settings.menuAnimationEnabled) {
                        palette.accent.copy(alpha = 0.16f)
                    } else {
                        palette.cardElevated
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected && settings.menuAnimationEnabled) palette.accent else palette.border,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(enabled = settings.menuAnimationEnabled) {
                            onSelectMenuAnimationSpeed(speed)
                        }
                        .testTag("settings_menu_animation_speed_${speed.id}"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = speedLabel.substringBefore(" "),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!settings.menuAnimationEnabled) {
                                palette.textSecondary.copy(alpha = 0.5f)
                            } else if (selected) {
                                palette.accent
                            } else {
                                palette.textPrimary
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    SettingsCardContainer(palette) {
        SettingsStyledSwitchRow(
            palette = palette,
            title = stringResource(R.string.settings_confirm_exit_group),
            subtitle = stringResource(R.string.settings_confirm_exit_group_desc),
            checked = settings.confirmBeforeExitingGroup,
            onCheckedChange = onToggleConfirmBeforeExitingGroup,
            testTag = "settings_confirm_exit_group_switch",
        )
    }

    // Direct links to existing Custom Layout & Custom Design (untouched screens)
    SettingsLinkCard(
        palette = palette,
        icon = Icons.Rounded.ViewQuilt,
        title = stringResource(R.string.settings_custom_layout),
        subtitle = stringResource(R.string.settings_custom_layout_desc),
        testTag = "settings_custom_layout_button",
        onClick = onOpenCustomLayout,
    )
    SettingsLinkCard(
        palette = palette,
        icon = Icons.Rounded.Palette,
        title = stringResource(R.string.settings_custom_design),
        subtitle = stringResource(R.string.settings_custom_design_desc),
        testTag = "settings_custom_design_button",
        onClick = onOpenCustomDesign,
    )

    SettingsCardContainer(palette) {
        Text(
            text = stringResource(R.string.pc_settings_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        SettingsStyledSwitchRow(
            palette = palette,
            title = stringResource(R.string.pc_settings_integrated_enabled),
            subtitle = stringResource(R.string.pc_settings_integrated_desc),
            checked = settings.processCenterEnabled,
            onCheckedChange = onToggleProcessCenterEnabled,
            testTag = "settings_pc_enabled_switch",
        )
        SettingsStyledSwitchRow(
            palette = palette,
            title = stringResource(R.string.pc_settings_compact),
            subtitle = stringResource(R.string.pc_settings_compact_desc),
            checked = settings.processCenterCompactRows,
            onCheckedChange = onToggleProcessCenterCompactRows,
            testTag = "settings_pc_compact_switch",
        )
        SettingsStyledSwitchRow(
            palette = palette,
            title = stringResource(R.string.pc_settings_animations),
            subtitle = stringResource(R.string.pc_settings_animations_desc),
            checked = settings.processCenterAnimationsEnabled,
            onCheckedChange = onToggleProcessCenterAnimations,
            testTag = "settings_pc_animations_switch",
        )
        Text(
            text = stringResource(R.string.pc_settings_retention, settings.processCenterLogRetentionDays),
            style = MaterialTheme.typography.labelLarge,
            color = palette.textPrimary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(30, 90, 180, 365).forEach { days ->
                val selected = settings.processCenterLogRetentionDays == days
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.cardElevated,
                    border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable { onSetProcessCenterRetentionDays(days) }
                        .testTag("settings_pc_retention_$days"),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            text = "${days}d",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) palette.accent else palette.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.accent.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onOpenProcessCenter)
                .testTag("settings_pc_open_now_button"),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                Text(
                    text = stringResource(R.string.pc_settings_open_now),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun SettingsLinkCard(
    palette: SettingsPalette,
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(SettingsCardRadius),
        color = palette.card,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = palette.accent,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPrivacySection(
    palette: SettingsPalette,
    settings: BrowserSettingsState,
    adFilterState: AdFilterUiState,
    customBlockRules: List<CustomBlockRuleEntity>,
    customFilterUrl: String,
    onCustomFilterUrlChange: (String) -> Unit,
    filterRulesSectionState: FilterRulesSectionState,
    onToggleFilterRulesExpanded: () -> Unit,
    filterDateFormatter: SimpleDateFormat,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onTogglePopupBlocker: (Boolean) -> Unit,
    onToggleFilterList: (String, Boolean) -> Unit,
    onUpdateAllFilters: () -> Unit,
    onDownloadFilterList: (String) -> Unit,
    onAddFilterUrl: (String) -> Boolean,
    onRemoveFilterList: (String) -> Unit,
    onRemoveCustomBlockRule: (Long) -> Unit,
    blockingLogEntries: List<com.example.browser.SanitizedBlockLogEntry> = emptyList(),
    onSelectProtectionMode: (com.example.browser.AdBlockProtectionMode) -> Unit = {},
    onSelectFilterUpdateFrequency: (com.example.browser.FilterUpdateFrequency) -> Unit = {},
    onToggleCosmeticFiltering: (Boolean) -> Unit = {},
    onToggleTrackingProtection: (Boolean) -> Unit = {},
    onToggleRedirectBlocking: (Boolean) -> Unit = {},
    onToggleExternalAppBlocking: (Boolean) -> Unit = {},
    onClearBlockingLog: () -> Unit = {},
    onToggleMediaAutoDetect: (Boolean) -> Unit = {},
    onToggleMediaBackgroundPlay: (Boolean) -> Unit = {},
    onToggleMediaMiniControls: (Boolean) -> Unit = {},
) {
    SettingsCardContainer(palette) {
        SettingsStyledSwitchRow(
            palette = palette,
            icon = Icons.Rounded.Shield,
            title = stringResource(R.string.settings_adblock_global),
            subtitle = stringResource(R.string.settings_adblock_global_desc),
            checked = settings.globalAdBlockEnabled,
            onCheckedChange = onToggleGlobalAdBlock,
            testTag = "settings_adblock_switch",
        )
        HorizontalDivider(color = palette.border)
        SettingsStyledSwitchRow(
            palette = palette,
            icon = Icons.Rounded.Security,
            title = stringResource(R.string.settings_popup_block),
            subtitle = stringResource(R.string.settings_popup_block_desc),
            checked = settings.popupBlockerEnabled,
            onCheckedChange = onTogglePopupBlocker,
            testTag = "settings_popup_switch",
        )
    }

    val enabledFilterCount = remember(adFilterState.filters) {
        adFilterState.filters.count { it.isEnabled }
    }
    Surface(
        shape = RoundedCornerShape(SettingsCardRadius),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onToggleFilterRulesExpanded)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("settings_adblock_filter_rules_header"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_adblock_section),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    if (adFilterState.filters.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.settings_adblock_filter_summary,
                                enabledFilterCount,
                                adFilterState.filters.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.green,
                        )
                    }
                }
                Icon(
                    imageVector = if (filterRulesSectionState.isExpanded) {
                        Icons.Rounded.ExpandLess
                    } else {
                        Icons.Rounded.ExpandMore
                    },
                    contentDescription = stringResource(R.string.settings_adblock_expand_cd),
                    tint = palette.textSecondary,
                )
            }

            AnimatedVisibility(visible = filterRulesSectionState.isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = palette.border)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        OutlinedButton(
                            onClick = onUpdateAllFilters,
                            enabled = adFilterState.isLibraryInitialized && !adFilterState.isUpdatingAny,
                            border = BorderStroke(1.dp, palette.accent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_adblock_update_all"),
                        ) {
                            if (adFilterState.isUpdatingAny) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_adblock_updating), color = palette.accent)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_adblock_update_all), color = palette.accent)
                            }
                        }
                    }

                    if (adFilterState.isLibraryInitialized &&
                        !adFilterState.hasDownloadedOnce &&
                        settings.globalAdBlockEnabled
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.cardElevated,
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_adblock_fallback_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    adFilterState.filters.forEach { filterItem ->
                        RedesignedFilterCard(
                            palette = palette,
                            item = filterItem,
                            dateFormatter = filterDateFormatter,
                            onToggle = { enabled -> onToggleFilterList(filterItem.id, enabled) },
                            onDownload = { onDownloadFilterList(filterItem.id) },
                            onRemove = { onRemoveFilterList(filterItem.id) },
                        )
                    }

                    OutlinedTextField(
                        value = customFilterUrl,
                        onValueChange = onCustomFilterUrlChange,
                        label = { Text(stringResource(R.string.settings_adblock_add_url_label)) },
                        placeholder = { Text(stringResource(R.string.settings_adblock_add_url_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = palette.cardElevated,
                            unfocusedContainerColor = palette.cardElevated,
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_adblock_url_input"),
                    )
                    OutlinedButton(
                        onClick = {
                            if (onAddFilterUrl(customFilterUrl)) {
                                onCustomFilterUrlChange("")
                            }
                        },
                        enabled = customFilterUrl.isNotBlank() && adFilterState.isLibraryInitialized,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_adblock_add_button"),
                    ) {
                        Text(stringResource(R.string.settings_adblock_add_button), color = palette.accent)
                    }
                }
            }
        }
    }

    if (customBlockRules.isNotEmpty()) {
        SettingsCardContainer(palette) {
            Text(
                text = stringResource(R.string.settings_adblock_custom_rules_title, customBlockRules.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            customBlockRules.forEach { rule ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.cardElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_block_rule_${rule.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (rule.isHostRule) {
                                    stringResource(R.string.settings_adblock_custom_rule_host, rule.pattern)
                                } else {
                                    rule.pattern
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.settings_adblock_custom_rule_site, rule.siteHost),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { onRemoveCustomBlockRule(rule.id) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("custom_block_rule_delete_${rule.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.settings_adblock_remove),
                                tint = palette.red,
                            )
                        }
                    }
                }
            }
        }
    }

    // Patch 2: Protection Mode, Granular Privacy Controls & Filter Update Frequency
    val currentMode = com.example.browser.AdBlockProtectionMode.fromId(settings.adBlockProtectionMode)
    val currentFreq = com.example.browser.FilterUpdateFrequency.fromId(settings.filterUpdateFrequency)
    SettingsCardContainer(palette) {
        Text(
            text = stringResource(R.string.adblock_mode_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                com.example.browser.AdBlockProtectionMode.BALANCED to R.string.adblock_mode_balanced,
                com.example.browser.AdBlockProtectionMode.AGGRESSIVE to R.string.adblock_mode_aggressive,
                com.example.browser.AdBlockProtectionMode.MAXIMUM to R.string.adblock_mode_maximum,
            ).forEach { (mode, labelRes) ->
                FilterChip(
                    selected = currentMode == mode,
                    onClick = { onSelectProtectionMode(mode) },
                    label = { Text(stringResource(labelRes)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_adblock_mode_${mode.id}"),
                )
            }
        }
        Text(
            text = stringResource(
                when (currentMode) {
                    com.example.browser.AdBlockProtectionMode.BALANCED -> R.string.adblock_mode_balanced_desc
                    com.example.browser.AdBlockProtectionMode.AGGRESSIVE -> R.string.adblock_mode_aggressive_desc
                    com.example.browser.AdBlockProtectionMode.MAXIMUM -> R.string.adblock_mode_maximum_desc
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
        HorizontalDivider(color = palette.border)
        Text(
            text = stringResource(R.string.adblock_filter_frequency_title),
            style = MaterialTheme.typography.labelLarge,
            color = palette.textPrimary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                com.example.browser.FilterUpdateFrequency.DAILY to R.string.adblock_filter_freq_daily,
                com.example.browser.FilterUpdateFrequency.WEEKLY to R.string.adblock_filter_freq_weekly,
                com.example.browser.FilterUpdateFrequency.MANUAL to R.string.adblock_filter_freq_manual,
            ).forEach { (freq, labelRes) ->
                FilterChip(
                    selected = currentFreq == freq,
                    onClick = { onSelectFilterUpdateFrequency(freq) },
                    label = { Text(stringResource(labelRes)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_filter_freq_${freq.id}"),
                )
            }
        }
        HorizontalDivider(color = palette.border)
        SettingsStyledSwitchRow(palette, Icons.Rounded.Tune, stringResource(R.string.adblock_cosmetic_filtering), "", settings.adBlockCosmeticFiltering, onToggleCosmeticFiltering, "settings_adblock_cosmetic")
        SettingsStyledSwitchRow(palette, Icons.Rounded.Security, stringResource(R.string.adblock_tracking_protection), "", settings.adBlockTrackingProtection, onToggleTrackingProtection, "settings_adblock_tracking")
        SettingsStyledSwitchRow(palette, Icons.Rounded.Shield, stringResource(R.string.adblock_redirect_blocking), "", settings.adBlockRedirectBlocking, onToggleRedirectBlocking, "settings_adblock_redirect")
        SettingsStyledSwitchRow(palette, Icons.Rounded.Lock, stringResource(R.string.adblock_external_app_blocking), "", settings.adBlockExternalAppBlocking, onToggleExternalAppBlocking, "settings_adblock_ext_app")
    }

    // Patch 2: Sanitized Blocking Log preview
    SettingsCardContainer(palette) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.adblock_blocking_log_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            if (blockingLogEntries.isNotEmpty()) {
                TextButton(
                    onClick = onClearBlockingLog,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text(stringResource(R.string.adblock_blocking_log_clear), color = palette.accent)
                }
            }
        }
        if (blockingLogEntries.isEmpty()) {
            Text(
                text = stringResource(R.string.adblock_blocking_log_empty),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
        } else {
            blockingLogEntries.take(10).forEach { entry ->
                Text(
                    text = "[${entry.category}] ${entry.host} • ${entry.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    // Patch 2: Integrated Media Player settings + honest WebView/DRM note
    SettingsCardContainer(palette) {
        Text(
            text = stringResource(R.string.media_player_settings_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        SettingsStyledSwitchRow(palette, Icons.Rounded.Tune, stringResource(R.string.media_player_auto_detect), "", settings.mediaAutoDetectEnabled, onToggleMediaAutoDetect, "settings_media_auto_detect")
        SettingsStyledSwitchRow(palette, Icons.Rounded.Tune, stringResource(R.string.media_player_background_play), "", settings.mediaBackgroundPlaybackEnabled, onToggleMediaBackgroundPlay, "settings_media_bg_play")
        SettingsStyledSwitchRow(palette, Icons.Rounded.Tune, stringResource(R.string.media_player_mini_controls), "", settings.mediaMiniControlsEnabled, onToggleMediaMiniControls, "settings_media_mini_controls")
        Text(
            text = stringResource(R.string.media_player_limitations_note),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
    }
}

@Composable
private fun RedesignedFilterCard(
    palette: SettingsPalette,
    item: AdFilterListUi,
    dateFormatter: SimpleDateFormat,
    onToggle: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    val statusText = when (item.downloadState) {
        DownloadState.ENQUEUED -> stringResource(R.string.settings_adblock_status_enqueued)
        DownloadState.DOWNLOADING -> stringResource(R.string.settings_adblock_status_downloading)
        DownloadState.INSTALLING -> stringResource(R.string.settings_adblock_status_installing)
        DownloadState.FAILED -> stringResource(R.string.settings_adblock_status_failed)
        DownloadState.CANCELLED -> stringResource(R.string.settings_adblock_status_cancelled)
        DownloadState.SUCCESS -> if (item.filtersCount > 0) {
            stringResource(R.string.settings_adblock_status_ready, item.filtersCount)
        } else {
            stringResource(R.string.settings_adblock_status_ready_plain)
        }
        DownloadState.NONE -> if (item.hasDownloaded) {
            if (item.filtersCount > 0) {
                stringResource(R.string.settings_adblock_status_ready, item.filtersCount)
            } else {
                stringResource(R.string.settings_adblock_status_ready_plain)
            }
        } else {
            stringResource(R.string.settings_adblock_status_none)
        }
    }
    val statusColor = when {
        item.downloadState.isRunning -> palette.accent
        item.downloadState == DownloadState.FAILED -> palette.red
        item.downloadState == DownloadState.SUCCESS || item.hasDownloaded -> palette.green
        else -> palette.textSecondary
    }
    val updatedText = if (item.updateTimeMs > 0L) {
        stringResource(R.string.settings_adblock_last_update, dateFormatter.format(Date(item.updateTimeMs)))
    } else {
        stringResource(R.string.settings_adblock_never_updated)
    }
    val showRetry = !item.downloadState.isRunning &&
        (item.downloadState == DownloadState.FAILED || item.downloadState == DownloadState.CANCELLED || !item.hasDownloaded)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("filter_card_${item.id}"),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.url, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$statusText • $updatedText", style = MaterialTheme.typography.labelSmall, color = statusColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = item.isEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.onAccent,
                        checkedTrackColor = palette.accent,
                    ),
                    modifier = Modifier.testTag("filter_switch_${item.id}"),
                )
            }
            if (item.downloadState.isRunning) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = palette.accent)
            }
            if (showRetry || !item.isDefault) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (showRetry) {
                        TextButton(onClick = onDownload, modifier = Modifier.testTag("filter_retry_${item.id}")) {
                            Text(stringResource(R.string.settings_adblock_retry), color = palette.accent)
                        }
                    }
                    if (!item.isDefault) {
                        TextButton(onClick = onRemove, modifier = Modifier.testTag("filter_remove_${item.id}")) {
                            Text(stringResource(R.string.settings_adblock_remove), color = palette.red)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsMangaSection(
    context: Context,
    palette: SettingsPalette,
    settings: BrowserSettingsState,
    directoryHealth: DirectoryHealthSnapshot?,
    onChooseMangaLibraryFolder: () -> Unit,
    onChooseConverterOutputFolder: () -> Unit,
    onChooseExcluderMangaFolder: () -> Unit,
    onOpenInitialSetup: () -> Unit,
    onOpenEnhancementCenter: () -> Unit = {},
) {
    val mangaFolderLabel = remember(settings.mangaLibraryUri) {
        SafLibrarySaver.formatTreeDisplayName(context, settings.mangaLibraryUri)
    }
    RedesignedSystemDirCard(
        palette = palette,
        title = stringResource(R.string.settings_manga_folder),
        description = stringResource(R.string.settings_manga_folder_desc),
        folderLabel = mangaFolderLabel,
        roleStatus = directoryHealth?.mangaFolder,
        onChooseClick = onChooseMangaLibraryFolder,
        buttonTestTag = "settings_choose_manga_folder_button",
    )

    val converterFolderLabel = remember(settings.converterOutputUri) {
        SafLibrarySaver.formatTreeDisplayName(context, settings.converterOutputUri)
    }
    RedesignedSystemDirCard(
        palette = palette,
        title = stringResource(R.string.settings_converter_output_folder),
        description = stringResource(R.string.settings_converter_output_desc),
        folderLabel = converterFolderLabel,
        roleStatus = directoryHealth?.cbzConverterPath,
        onChooseClick = onChooseConverterOutputFolder,
        buttonTestTag = "settings_choose_converter_output_button",
    )

    val excluderFolderLabel = remember(settings.excluderMangaUri) {
        SafLibrarySaver.formatTreeDisplayName(context, settings.excluderMangaUri)
    }
    RedesignedSystemDirCard(
        palette = palette,
        title = stringResource(R.string.settings_excluder_manga_folder),
        description = stringResource(R.string.settings_excluder_manga_desc),
        folderLabel = excluderFolderLabel,
        roleStatus = directoryHealth?.excluderManga,
        onChooseClick = onChooseExcluderMangaFolder,
        buttonTestTag = "settings_choose_excluder_manga_button",
    )

    if (directoryHealth != null && !directoryHealth.isExcluderReady) {
        Surface(
            shape = RoundedCornerShape(SettingsCardRadius),
            color = palette.red.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, palette.red.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_excluder_required_notice"),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.red, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.excluder_manga_required_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.red,
                )
            }
        }
    }

    OutlinedButton(
        onClick = onOpenInitialSetup,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(SettingsCardRadius),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("settings_open_permission_setup_button"),
    ) {
        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(stringResource(R.string.setup_title), color = palette.accent)
    }

    SettingsLinkCard(
        palette = palette,
        icon = Icons.Rounded.AutoAwesome,
        title = stringResource(R.string.enhancer_entry_settings_title),
        subtitle = stringResource(R.string.enhancer_entry_settings_desc),
        testTag = "settings_open_enhancer_button",
        onClick = onOpenEnhancementCenter,
    )
}

@Composable
private fun RedesignedSystemDirCard(
    palette: SettingsPalette,
    title: String,
    description: String,
    folderLabel: String,
    roleStatus: SystemDirectoryRoleStatus?,
    onChooseClick: () -> Unit,
    buttonTestTag: String,
) {
    val isGranted = roleStatus?.accessStatus == DirectoryAccessStatus.ACCESS_GRANTED
    val statusColor = if (isGranted) palette.green else palette.red
    val statusLabel = when (roleStatus?.accessStatus) {
        DirectoryAccessStatus.ACCESS_GRANTED -> stringResource(R.string.dir_status_access_granted)
        DirectoryAccessStatus.NEEDS_RECONNECTION -> stringResource(R.string.dir_status_needs_reconnection)
        DirectoryAccessStatus.ACCESS_MISSING,
        null -> if (folderLabel.isNotBlank()) {
            stringResource(R.string.dir_status_configured)
        } else {
            stringResource(R.string.dir_status_access_missing)
        }
    }

    SettingsCardContainer(palette, borderColor = if (isGranted) palette.border else palette.red.copy(alpha = 0.4f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = stringResource(R.string.library_dir_system_protected_badge),
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = statusColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = folderLabel.ifBlank { stringResource(R.string.settings_manga_folder_none) },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onChooseClick,
                border = BorderStroke(1.dp, palette.accent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(buttonTestTag),
            ) {
                Text(
                    text = if (roleStatus?.accessStatus == DirectoryAccessStatus.NEEDS_RECONNECTION) {
                        stringResource(R.string.setup_reconnect_folder_button)
                    } else {
                        stringResource(R.string.settings_manga_folder_choose)
                    },
                    color = palette.accent,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsDataSection(
    palette: SettingsPalette,
    cacheSizeBytes: Long?,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
    onClearCookies: () -> Unit,
    onClearAllDataConfirmed: () -> Unit,
    onOpenClearAllDialogFallback: () -> Unit,
) {
    // Backup & Restore Card
    SettingsCardContainer(palette) {
        Text(
            text = stringResource(R.string.settings_backup_section),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
        Text(
            text = stringResource(R.string.settings_backup_included_title),
            style = MaterialTheme.typography.labelMedium,
            color = palette.accent,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val included = listOf(
                R.string.settings_backup_chip_history,
                R.string.settings_backup_chip_bookmarks,
                R.string.settings_backup_chip_tabs,
                R.string.settings_backup_chip_settings,
                R.string.settings_backup_chip_dirs,
                R.string.settings_backup_chip_filters,
            )
            included.forEach { resId ->
                Surface(
                    shape = CircleShape,
                    color = palette.cardElevated,
                    border = BorderStroke(1.dp, palette.border),
                ) {
                    Text(
                        text = stringResource(resId),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.green,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.settings_backup_included_note),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onExportBackup,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("settings_export_data_button"),
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_export_data), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onImportBackup,
                border = BorderStroke(1.dp, palette.accent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("settings_import_data_button"),
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_import_data), color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    // Individual Cleanup Actions Card
    SettingsCardContainer(palette) {
        CleanupRowButton(
            palette = palette,
            icon = Icons.Rounded.History,
            label = stringResource(R.string.settings_clear_history),
            testTag = "settings_clear_history_button",
            onClick = onClearHistory,
        )
        val cacheLabel = if (cacheSizeBytes != null) {
            stringResource(R.string.settings_clear_cache_with_size, formatBytes(cacheSizeBytes))
        } else {
            stringResource(R.string.settings_clear_cache)
        }
        CleanupRowButton(
            palette = palette,
            icon = Icons.Rounded.CleaningServices,
            label = cacheLabel,
            testTag = "settings_clear_cache_button",
            onClick = onClearCache,
        )
        CleanupRowButton(
            palette = palette,
            icon = Icons.Rounded.Cookie,
            label = stringResource(R.string.settings_clear_cookies),
            testTag = "settings_clear_cookies_button",
            onClick = onClearCookies,
        )
    }

    // Danger Zone with Hold-1.5s animated confirmation
    SettingsCardContainer(palette = palette, borderColor = palette.red.copy(alpha = 0.55f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = palette.red, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.settings_danger_zone_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = palette.red,
            )
        }
        Text(
            text = stringResource(R.string.settings_danger_zone_desc),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
        HoldToClearAllButton(
            palette = palette,
            onHoldCompleted = onClearAllDataConfirmed,
            onAccessibilityClick = onOpenClearAllDialogFallback,
        )
        Text(
            text = stringResource(R.string.settings_danger_hold_hint),
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary,
        )
    }
}

@Composable
private fun CleanupRowButton(
    palette: SettingsPalette,
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.cardElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = palette.textSecondary)
        }
    }
}

@Composable
private fun HoldToClearAllButton(
    palette: SettingsPalette,
    onHoldCompleted: () -> Unit,
    onAccessibilityClick: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }
    val holdLabel = stringResource(R.string.settings_danger_hold_label)
    val percent = (progress.value * 100f).toInt().coerceIn(0, 100)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.red.copy(alpha = 0.14f))
            .semantics {
                role = Role.Button
                contentDescription = holdLabel
                onClick(label = holdLabel) {
                    onAccessibilityClick()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        val animJob = scope.launch {
                            try {
                                progress.snapTo(0f)
                                progress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(durationMillis = 1500, easing = LinearEasing),
                                )
                                onHoldCompleted()
                            } catch (_: CancellationException) {
                                // Released early — reset safely
                            }
                        }
                        val released = tryAwaitRelease()
                        isHolding = false
                        if (released && progress.value < 0.99f) {
                            animJob.cancel()
                            scope.launch { progress.animateTo(0f, tween(180)) }
                        } else if (!released) {
                            animJob.cancel()
                            scope.launch { progress.animateTo(0f, tween(180)) }
                        } else {
                            scope.launch { progress.snapTo(0f) }
                        }
                    },
                )
            }
            .testTag("settings_clear_all_button"),
    ) {
        if (progress.value > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(palette.red.copy(alpha = 0.42f)),
            )
        }
        Surface(
            color = Color.Transparent,
            border = BorderStroke(1.dp, palette.red.copy(alpha = 0.7f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    text = if (isHolding && percent > 0) {
                        stringResource(R.string.settings_danger_hold_progress, percent)
                    } else {
                        holdLabel
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.red,
                )
            }
        }
    }
}

@Composable
private fun SettingsSearchResultsContent(
    query: String,
    palette: SettingsPalette,
    settings: BrowserSettingsState,
    adFilterState: AdFilterUiState,
    customBlockRules: List<CustomBlockRuleEntity>,
    directoryHealth: DirectoryHealthSnapshot?,
    cacheSizeBytes: Long?,
    homepageText: String,
    onHomepageTextChange: (String) -> Unit,
    onSaveHomepage: (String) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectMenuStyle: (MenuStyle) -> Unit,
    onToggleMenuAnimation: (Boolean) -> Unit,
    onSelectMenuAnimationSpeed: (MenuAnimationSpeed) -> Unit,
    onToggleConfirmBeforeExitingGroup: (Boolean) -> Unit,
    onOpenCustomLayout: () -> Unit,
    onOpenCustomDesign: () -> Unit,
    onToggleGlobalAdBlock: (Boolean) -> Unit,
    onTogglePopupBlocker: (Boolean) -> Unit,
    onChooseMangaLibraryFolder: () -> Unit,
    onChooseConverterOutputFolder: () -> Unit,
    onChooseExcluderMangaFolder: () -> Unit,
    onOpenInitialSetup: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
    onClearCookies: () -> Unit,
    onRequestClearAll: () -> Unit,
    onJumpToCategory: (SettingsCategory) -> Unit,
    onOpenEnhancementCenter: () -> Unit = {},
) {
    val q = query.trim().lowercase(Locale.getDefault())
    fun matches(vararg keywords: String): Boolean = keywords.any { it.lowercase(Locale.getDefault()).contains(q) }

    var hitCount = 0

    if (matches("หน้าแรก", "homepage", "url", "start", "ทั่วไป")) {
        hitCount++
        SettingsCategoryJumpChip(palette, stringResource(R.string.settings_cat_general_title)) {
            onJumpToCategory(SettingsCategory.GENERAL)
        }
        SettingsGeneralSection(palette, settings, homepageText, onHomepageTextChange, onSaveHomepage, onSelectSearchEngine, onToggleDarkTheme)
    } else if (matches("ค้นหา", "search", "google", "bing", "duckduckgo", "โหมดมืด", "dark", "theme", "ธีม")) {
        hitCount++
        SettingsGeneralSection(palette, settings, homepageText, onHomepageTextChange, onSaveHomepage, onSelectSearchEngine, onToggleDarkTheme)
    }

    if (matches("เมนู", "menu", "card", "list", "แอนิเมชัน", "animation", "layout", "design", "ดีไซน์", "group", "กลุ่ม", "หน้าตา")) {
        hitCount++
        SettingsCategoryJumpChip(palette, stringResource(R.string.settings_cat_appearance_title)) {
            onJumpToCategory(SettingsCategory.APPEARANCE)
        }
        SettingsAppearanceSection(
            palette,
            settings,
            onSelectMenuStyle,
            onToggleMenuAnimation,
            onSelectMenuAnimationSpeed,
            onToggleConfirmBeforeExitingGroup,
            onOpenCustomLayout,
            onOpenCustomDesign,
        )
    }

    if (matches("โฆษณา", "adblock", "ads", "popup", "ป๊อปอัป", "ฟิลเตอร์", "filter", "privacy", "ส่วนตัว", "กฎ")) {
        hitCount++
        SettingsCategoryJumpChip(palette, stringResource(R.string.settings_cat_privacy_title)) {
            onJumpToCategory(SettingsCategory.PRIVACY)
        }
        SettingsCardContainer(palette) {
            SettingsStyledSwitchRow(palette, Icons.Rounded.Shield, stringResource(R.string.settings_adblock_global), stringResource(R.string.settings_adblock_global_desc), settings.globalAdBlockEnabled, onToggleGlobalAdBlock, "settings_search_adblock")
            HorizontalDivider(color = palette.border)
            SettingsStyledSwitchRow(palette, Icons.Rounded.Security, stringResource(R.string.settings_popup_block), stringResource(R.string.settings_popup_block_desc), settings.popupBlockerEnabled, onTogglePopupBlocker, "settings_search_popup")
            Text(
                text = stringResource(R.string.settings_adblock_filter_summary, adFilterState.filters.count { it.isEnabled }, adFilterState.filters.size) +
                    if (customBlockRules.isNotEmpty()) " • ${customBlockRules.size}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = palette.green,
            )
        }
    }

    if (matches("มังงะ", "manga", "cbz", "folder", "โฟลเดอร์", "mangafolder", "converter", "excluder", "saf", "สิทธิ์", "permission")) {
        hitCount++
        SettingsMangaSection(
            context = LocalContext.current,
            palette = palette,
            settings = settings,
            directoryHealth = directoryHealth,
            onChooseMangaLibraryFolder = onChooseMangaLibraryFolder,
            onChooseConverterOutputFolder = onChooseConverterOutputFolder,
            onChooseExcluderMangaFolder = onChooseExcluderMangaFolder,
            onOpenInitialSetup = onOpenInitialSetup,
            onOpenEnhancementCenter = onOpenEnhancementCenter,
        )
    }

    if (matches("ข้อมูล", "สำรอง", "backup", "restore", "export", "import", "zip", "แคช", "cache", "คุกกี้", "cookie", "ประวัติ", "history", "ล้าง", "clear", "ลบ")) {
        hitCount++
        SettingsDataSection(
            palette = palette,
            cacheSizeBytes = cacheSizeBytes,
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup,
            onClearHistory = onClearHistory,
            onClearCache = onClearCache,
            onClearCookies = onClearCookies,
            onClearAllDataConfirmed = onRequestClearAll,
            onOpenClearAllDialogFallback = onRequestClearAll,
        )
    }

    if (hitCount == 0) {
        SettingsCardContainer(palette) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.settings_search_empty, query),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun SettingsCategoryJumpChip(
    palette: SettingsPalette,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = palette.accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.accent, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun settingsCategoryTitle(category: SettingsCategory): String = when (category) {
    SettingsCategory.GENERAL -> stringResource(R.string.settings_cat_general_title)
    SettingsCategory.APPEARANCE -> stringResource(R.string.settings_cat_appearance_title)
    SettingsCategory.PRIVACY -> stringResource(R.string.settings_cat_privacy_title)
    SettingsCategory.MANGA -> stringResource(R.string.settings_cat_manga_title)
    SettingsCategory.DATA -> stringResource(R.string.settings_cat_data_title)
}

private fun computeAppCacheSizeBytes(context: Context): Long {
    fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.add(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current.isFile) {
                total += current.length()
            } else if (current.isDirectory) {
                current.listFiles()?.forEach { stack.add(it) }
            }
        }
        return total
    }
    return try {
        dirSize(context.cacheDir) + dirSize(context.externalCacheDir)
    } catch (_: Throwable) {
        0L
    }
}
