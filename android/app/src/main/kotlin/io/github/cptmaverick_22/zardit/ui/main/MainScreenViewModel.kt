package io.github.cptmaverick_22.zardit.ui.main

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.cptmaverick_22.zardit.QuickDownloadActivity
import io.github.cptmaverick_22.zardit.ZarditApp
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.FacebookAuth
import io.github.cptmaverick_22.zardit.data.HistoryItem
import io.github.cptmaverick_22.zardit.data.HistoryStore
import io.github.cptmaverick_22.zardit.data.InstagramAuth
import io.github.cptmaverick_22.zardit.data.ZarditPrefs
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import io.github.cptmaverick_22.zardit.downloader.AppTab
import io.github.cptmaverick_22.zardit.downloader.AppUpdateInfo
import io.github.cptmaverick_22.zardit.downloader.AppUpdater
import io.github.cptmaverick_22.zardit.downloader.AudioOption
import io.github.cptmaverick_22.zardit.downloader.ClipRange
import io.github.cptmaverick_22.zardit.downloader.DownloadMode
import io.github.cptmaverick_22.zardit.downloader.DockStyle
import io.github.cptmaverick_22.zardit.downloader.DownloadState
import io.github.cptmaverick_22.zardit.downloader.FfmpegAddonAvailability
import io.github.cptmaverick_22.zardit.downloader.FfmpegAddonManager
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.MediaPreview
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadMode
import io.github.cptmaverick_22.zardit.downloader.SavedSelectionEntry
import io.github.cptmaverick_22.zardit.downloader.SubtitleDelivery
import io.github.cptmaverick_22.zardit.downloader.SubtitleSelection
import io.github.cptmaverick_22.zardit.downloader.SubtitleWorkflowMode
import io.github.cptmaverick_22.zardit.downloader.AccentColor
import io.github.cptmaverick_22.zardit.downloader.ThemeMode
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.downloader.ZarditFlavor
import io.github.cptmaverick_22.zardit.service.DownloadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val activeTab: AppTab = AppTab.DOWNLOADER,
    val tabBackStack: List<AppTab> = listOf(AppTab.DOWNLOADER),
    val url: String = "",
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val accentColor: AccentColor = AccentColor.RED,
    val dockStyle: DockStyle = DockStyle.FROSTED,
    val defaultVideoQuality: Int = 1080,
    val defaultAudioId: String = "orig_m4a",
    val wifiOnlyDownloads: Boolean = false,
    val fragmentConcurrency: Int = ZarditPrefs.DEFAULT_FRAGMENT_CONCURRENCY,
    val multiRangeDownloadEnabled: Boolean = true,
    val quickDownloadEnabled: Boolean = true,
    val quickDownloadAskBefore: Boolean = false,
    val quickDownloadMode: QuickDownloadMode = QuickDownloadMode.VIDEO,
    val quickDownloadVideoHeight: Int = 1080,
    val quickDownloadAudioId: String = "orig_m4a",
    val quickDownloadImageFormat: ImageFormat = ImageFormat.ORIGINAL,
    val quickDownloadSubtitles: Boolean = false,
    val quickDownloadSaveThumbnail: Boolean = true,
    val incognitoMode: Boolean = false,
    val cropAudioArtwork: Boolean = false,
    val rateLimitMbps: Int = 0,
    val forceIpv4: Boolean = false,
    val restrictFilenames: Boolean = false,
    val sponsorBlockMode: String = "off",
    val embedChapters: Boolean = false,
    val organizeSubfolders: Boolean = false,
    val folderDisplayName: String = "Downloads/Zardit",
    val hasCustomFolder: Boolean = false,
    val isFetching: Boolean = false,
    val fetchStatusText: String? = null,
    val fetchError: String? = null,
    val preview: MediaPreview? = null,
    val downloadMode: DownloadMode = DownloadMode.VIDEO,
    val selectedVideoHeight: Int? = null,
    val selectedAudioId: String = "orig_m4a",
    val selectedImageFormat: ImageFormat = ImageFormat.ORIGINAL,
    val subtitleWorkflowMode: SubtitleWorkflowMode = SubtitleWorkflowMode.VIDEO_ONLY,
    val selectedSubtitles: Set<SubtitleSelection> = emptySet(),
    val subtitleDelivery: SubtitleDelivery = SubtitleDelivery.SEPARATE,
    val clipStartText: String = "",
    val clipEndText: String = "",
    val clipValidationError: String? = null,
    val validClipRange: ClipRange? = null,
    val selectedImageIndices: Set<Int> = emptySet(),
    val selectedPlaylistIndices: Set<Int> = emptySet(),
    val playlistRangeText: String = "",
    val playlistRangeError: String? = null,
    val restoredSelectionNote: String? = null,
    val existingDownloadPath: String? = null,
    val isUpdatingYtDlp: Boolean = false,
    val updateBanner: String? = null,
    val appUpdateInfo: AppUpdateInfo? = null,
    val showAppUpdateBanner: Boolean = false,
    val isCheckingAppUpdate: Boolean = false,
    val appUpdateStatus: String? = null,
    val isDownloadingApk: Boolean = false,
    val apkDownloadPct: Int = 0,
    val autoCheckUpdates: Boolean = true,
    val checkUpdatesEveryLaunch: Boolean = false,
    val pendingInstallApkPath: String? = null,
    val needInstallPermissionPrompt: Boolean = false,
    val ffmpegInstalled: Boolean = false,
    val ffmpegSupportsEmbed: Boolean = false,
    val ffmpegSizeBytes: Long? = null,
    val isInstallingFfmpeg: Boolean = false,
    val ffmpegDownloadPct: Int = 0,
    val ffmpegStatus: String? = null,
    val isInstagramConnected: Boolean = false,
    val isFacebookConnected: Boolean = false,
    val history: List<HistoryItem> = emptyList(),
    val unseenHistoryCount: Int = 0,
    val clipboardSuggestionUrl: String? = null,
    val clipboardSuggestionPlatform: String? = null,
) {
    val canNavigateBack: Boolean get() = tabBackStack.size > 1
}

class MainScreenViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZarditApp
    private val prefs = ZarditPrefs(application)
    private val historyStore = HistoryStore(application)

    val engineInitResult: StateFlow<Result<Unit>?> = app.initResult
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val downloadState: StateFlow<DownloadState> = DownloadService.state

    private var fetchJob: Job? = null
    private var duplicateCheckJob: Job? = null
    private var shareWaitJob: Job? = null
    private var dismissedClipboardUrl: String? = null

    private val _uiState = MutableStateFlow(
        MainUiState(
            themeMode = prefs.getThemeMode(),
            accentColor = prefs.getAccentColor(),
            dockStyle = prefs.getDockStyle(),
            defaultVideoQuality = prefs.getDefaultVideoQuality(),
            defaultAudioId = prefs.getDefaultAudioId(),
            wifiOnlyDownloads = prefs.isWifiOnlyDownloadsEnabled(),
            fragmentConcurrency = prefs.getFragmentConcurrency(),
            multiRangeDownloadEnabled = prefs.isMultiRangeDownloadEnabled(),
            quickDownloadEnabled = prefs.isQuickDownloadEnabled(),
            quickDownloadAskBefore = prefs.isQuickDownloadAskBefore(),
            quickDownloadMode = prefs.getQuickDownloadMode(),
            quickDownloadVideoHeight = prefs.getQuickDownloadVideoHeight(),
            quickDownloadAudioId = prefs.getQuickDownloadAudioId(),
            quickDownloadImageFormat = prefs.getQuickDownloadImageFormat(),
            quickDownloadSubtitles = prefs.isQuickDownloadSubtitlesEnabled(),
            quickDownloadSaveThumbnail = prefs.isQuickDownloadSaveThumbnailEnabled(),
            incognitoMode = prefs.isIncognitoMode(),
            cropAudioArtwork = prefs.isCropAudioArtworkEnabled(),
            rateLimitMbps = prefs.getRateLimitMbps(),
            forceIpv4 = prefs.isForceIpv4Enabled(),
            restrictFilenames = prefs.isRestrictFilenamesEnabled(),
            sponsorBlockMode = prefs.getSponsorBlockMode(),
            embedChapters = prefs.isEmbedChaptersEnabled(),
            organizeSubfolders = prefs.isOrganizeSubfoldersEnabled(),
            folderDisplayName = prefs.getFolderDisplayName(),
            hasCustomFolder = prefs.getTreeUri() != null,
            autoCheckUpdates = prefs.isAppUpdateAutoCheckEnabled(),
            checkUpdatesEveryLaunch = prefs.isCheckUpdatesEveryLaunchEnabled(),
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val installed = FfmpegAddonManager.isInstalled(application)
            val supportsEmbed = if (installed) FfmpegAddonManager.supportsSubtitleEmbedding(application) else false
            val size = FfmpegAddonManager.installedSizeBytes(application)
            val igConnected = InstagramAuth.hasSession(application)
            val fbConnected = FacebookAuth.hasSession(application)
            val loadedHistory = historyStore.loadAll()
            _uiState.update {
                it.copy(
                    ffmpegInstalled = installed,
                    ffmpegSupportsEmbed = supportsEmbed,
                    ffmpegSizeBytes = size,
                    isInstagramConnected = igConnected,
                    isFacebookConnected = fbConnected,
                    history = loadedHistory,
                )
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            DownloadService.state.collect { state ->
                if (state is DownloadState.Completed) {
                    val prevIds = _uiState.value.history.mapTo(HashSet()) { it.id }
                    val loaded = historyStore.loadAll()
                    val added = loaded.count { it.id !in prevIds }
                    _uiState.update { cur ->
                        cur.copy(
                            history = loaded,
                            unseenHistoryCount = computeNextUnseenCount(
                                activeTab = cur.activeTab,
                                currentUnseen = cur.unseenHistoryCount,
                                addedCount = added,
                                alreadyExisted = state.alreadyExisted,
                            ),
                        )
                    }
                }
            }
        }
        checkAppUpdateInBackground()
    }

    fun onTabSelected(tab: AppTab) {
        val nextStack = pushTabBackStack(_uiState.value.tabBackStack, tab)
        if (nextStack == _uiState.value.tabBackStack) return
        selectTabWithStack(nextStack)
    }

    fun onNavigateBack(): Boolean {
        val curStack = _uiState.value.tabBackStack
        if (curStack.size <= 1) return false
        val nextStack = popTabBackStack(curStack)
        selectTabWithStack(nextStack)
        return true
    }

    private fun selectTabWithStack(nextStack: List<AppTab>) {
        val nextTab = nextStack.lastOrNull() ?: AppTab.DOWNLOADER
        if (nextTab == AppTab.HISTORY) {
            _uiState.update { it.copy(activeTab = nextTab, tabBackStack = nextStack, unseenHistoryCount = 0) }
            viewModelScope.launch(Dispatchers.IO) {
                val loaded = historyStore.loadAll()
                _uiState.update { it.copy(history = loaded, unseenHistoryCount = 0) }
            }
        } else {
            _uiState.update { it.copy(activeTab = nextTab, tabBackStack = nextStack) }
        }
    }

    fun onUrlChanged(value: String) {
        if (value.isBlank()) {
            persistCurrentSelection()
            DownloadService.resetState()
            _uiState.update {
                it.copy(
                    url = value,
                    fetchError = null,
                    preview = null,
                    existingDownloadPath = null,
                    clipStartText = "",
                    clipEndText = "",
                    clipValidationError = null,
                    validClipRange = null,
                    selectedPlaylistIndices = emptySet(),
                    selectedImageIndices = emptySet(),
                    playlistRangeText = "",
                    playlistRangeError = null,
                    restoredSelectionNote = null,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    url = value,
                    fetchError = null,
                    clipboardSuggestionUrl = if (it.clipboardSuggestionUrl == value.trim()) null else it.clipboardSuggestionUrl,
                    clipboardSuggestionPlatform = if (it.clipboardSuggestionUrl == value.trim()) null else it.clipboardSuggestionPlatform,
                )
            }
        }
    }

    fun onThemeModeSelected(mode: ThemeMode) {
        prefs.setThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun onAccentColorSelected(accent: AccentColor) {
        prefs.setAccentColor(accent)
        _uiState.update { it.copy(accentColor = accent) }
    }

    fun onDockStyleSelected(style: DockStyle) {
        prefs.setDockStyle(style)
        _uiState.update { it.copy(dockStyle = style) }
    }

    fun setDefaultVideoQuality(height: Int) {
        prefs.setDefaultVideoQuality(height)
        _uiState.update { it.copy(defaultVideoQuality = height) }
    }

    fun setDefaultAudioId(audioId: String) {
        prefs.setDefaultAudioId(audioId)
        _uiState.update { it.copy(defaultAudioId = audioId) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        prefs.setWifiOnlyDownloadsEnabled(enabled)
        _uiState.update { it.copy(wifiOnlyDownloads = enabled) }
    }

    fun setFragmentConcurrency(count: Int) {
        val normalized = count.coerceIn(ZarditPrefs.MIN_FRAGMENT_CONCURRENCY, ZarditPrefs.MAX_FRAGMENT_CONCURRENCY)
        prefs.setFragmentConcurrency(normalized)
        _uiState.update { it.copy(fragmentConcurrency = normalized) }
    }

    fun setMultiRangeDownloadEnabled(enabled: Boolean) {
        prefs.setMultiRangeDownloadEnabled(enabled)
        _uiState.update { it.copy(multiRangeDownloadEnabled = enabled) }
    }

    fun setQuickDownloadEnabled(enabled: Boolean) {
        prefs.setQuickDownloadEnabled(enabled)
        runCatching {
            val component = ComponentName(app, QuickDownloadActivity::class.java)
            app.packageManager.setComponentEnabledSetting(
                component,
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        _uiState.update { it.copy(quickDownloadEnabled = enabled) }
    }

    fun setQuickDownloadAskBefore(enabled: Boolean) {
        prefs.setQuickDownloadAskBefore(enabled)
        _uiState.update { it.copy(quickDownloadAskBefore = enabled) }
    }

    fun setQuickDownloadMode(mode: QuickDownloadMode) {
        prefs.setQuickDownloadMode(mode)
        _uiState.update { it.copy(quickDownloadMode = mode) }
    }

    fun setQuickDownloadVideoHeight(height: Int) {
        prefs.setQuickDownloadVideoHeight(height)
        _uiState.update { it.copy(quickDownloadVideoHeight = height) }
    }

    fun setQuickDownloadAudioId(audioId: String) {
        prefs.setQuickDownloadAudioId(audioId)
        _uiState.update { it.copy(quickDownloadAudioId = audioId) }
    }

    fun setQuickDownloadImageFormat(format: ImageFormat) {
        prefs.setQuickDownloadImageFormat(format)
        _uiState.update { it.copy(quickDownloadImageFormat = format) }
    }

    fun setQuickDownloadSubtitles(enabled: Boolean) {
        prefs.setQuickDownloadSubtitlesEnabled(enabled)
        _uiState.update { it.copy(quickDownloadSubtitles = enabled) }
    }

    fun setQuickDownloadSaveThumbnail(enabled: Boolean) {
        prefs.setQuickDownloadSaveThumbnailEnabled(enabled)
        _uiState.update { it.copy(quickDownloadSaveThumbnail = enabled) }
    }

    fun setIncognitoMode(enabled: Boolean) {
        prefs.setIncognitoMode(enabled)
        _uiState.update { it.copy(incognitoMode = enabled) }
    }

    fun setCropAudioArtwork(enabled: Boolean) {
        prefs.setCropAudioArtworkEnabled(enabled)
        _uiState.update { it.copy(cropAudioArtwork = enabled) }
    }

    fun setRateLimitMbps(mbps: Int) {
        prefs.setRateLimitMbps(mbps)
        _uiState.update { it.copy(rateLimitMbps = prefs.getRateLimitMbps()) }
    }

    fun setForceIpv4(enabled: Boolean) {
        prefs.setForceIpv4Enabled(enabled)
        _uiState.update { it.copy(forceIpv4 = enabled) }
    }

    fun setRestrictFilenames(enabled: Boolean) {
        prefs.setRestrictFilenamesEnabled(enabled)
        _uiState.update { it.copy(restrictFilenames = enabled) }
    }

    fun setSponsorBlockMode(mode: String) {
        prefs.setSponsorBlockMode(mode)
        _uiState.update { it.copy(sponsorBlockMode = prefs.getSponsorBlockMode()) }
    }

    fun setEmbedChapters(enabled: Boolean) {
        prefs.setEmbedChaptersEnabled(enabled)
        _uiState.update { it.copy(embedChapters = enabled) }
    }

    fun setOrganizeSubfolders(enabled: Boolean) {
        prefs.setOrganizeSubfoldersEnabled(enabled)
        _uiState.update { it.copy(organizeSubfolders = enabled) }
    }

    fun onFolderPicked(uri: Uri?) {
        if (uri == null) return
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { app.contentResolver.takePersistableUriPermission(uri, flags) }
        prefs.setTreeUri(uri)
        DownloadService.resetState()
        _uiState.update {
            it.copy(
                folderDisplayName = prefs.getFolderDisplayName(),
                hasCustomFolder = true,
            )
        }
        checkDuplicateSelection()
    }

    fun resetFolder() {
        prefs.setTreeUri(null)
        DownloadService.resetState()
        _uiState.update {
            it.copy(
                folderDisplayName = "Downloads/Zardit",
                hasCustomFolder = false,
            )
        }
        checkDuplicateSelection()
    }

    fun onDownloadModeSelected(mode: DownloadMode) {
        DownloadService.resetState()
        _uiState.update { it.copy(downloadMode = mode) }
        checkDuplicateSelection()
    }

    fun onVideoHeightSelected(height: Int) {
        DownloadService.resetState()
        _uiState.update { it.copy(selectedVideoHeight = height) }
        checkDuplicateSelection()
    }

    fun onAudioOptionSelected(option: AudioOption) {
        DownloadService.resetState()
        _uiState.update { it.copy(selectedAudioId = option.id) }
        checkDuplicateSelection()
    }

    fun onImageFormatSelected(format: ImageFormat) {
        DownloadService.resetState()
        _uiState.update { it.copy(selectedImageFormat = format) }
        checkDuplicateSelection()
    }

    fun onSubtitleWorkflowModeSelected(mode: SubtitleWorkflowMode) {
        DownloadService.resetState()
        _uiState.update { state ->
            val hasSubs = state.preview?.subtitleTracks?.isNotEmpty() == true
            val effective = if (mode != SubtitleWorkflowMode.VIDEO_ONLY && !hasSubs) {
                SubtitleWorkflowMode.VIDEO_ONLY
            } else {
                mode
            }
            val cleared = if (effective == SubtitleWorkflowMode.VIDEO_ONLY) emptySet() else state.selectedSubtitles
            state.copy(
                subtitleWorkflowMode = effective,
                selectedSubtitles = cleared,
            )
        }
        checkDuplicateSelection()
    }

    fun onToggleSubtitleTrack(lang: String, isAuto: Boolean) {
        val cleanLang = lang.trim()
        if (cleanLang.isEmpty()) return
        DownloadService.resetState()
        _uiState.update { state ->
            val key = SubtitleSelection(cleanLang, isAuto)
            val updated = state.selectedSubtitles.toMutableSet()
            val existing = updated.firstOrNull { it.lang.equals(cleanLang, ignoreCase = true) && it.isAuto == isAuto }
            if (existing != null) {
                updated.remove(existing)
            } else {
                updated.add(key)
            }
            val nextWorkflow = when {
                updated.isNotEmpty() && state.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_ONLY ->
                    SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES
                updated.isEmpty() && state.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES ->
                    SubtitleWorkflowMode.VIDEO_ONLY
                else -> state.subtitleWorkflowMode
            }
            state.copy(
                selectedSubtitles = updated,
                subtitleWorkflowMode = nextWorkflow,
            )
        }
        checkDuplicateSelection()
    }

    fun onSelectAllSubtitles() {
        val tracks = _uiState.value.preview?.subtitleTracks.orEmpty()
        if (tracks.isEmpty()) return
        DownloadService.resetState()
        _uiState.update { state ->
            val nextWorkflow = if (state.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_ONLY) {
                SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES
            } else {
                state.subtitleWorkflowMode
            }
            state.copy(
                selectedSubtitles = tracks.map { SubtitleSelection(it.lang, it.isAuto) }.toSet(),
                subtitleWorkflowMode = nextWorkflow,
            )
        }
        checkDuplicateSelection()
    }

    fun onClearSubtitles() {
        DownloadService.resetState()
        _uiState.update { state ->
            val nextWorkflow = if (state.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES) {
                SubtitleWorkflowMode.VIDEO_ONLY
            } else {
                state.subtitleWorkflowMode
            }
            state.copy(
                selectedSubtitles = emptySet(),
                subtitleWorkflowMode = nextWorkflow,
            )
        }
        checkDuplicateSelection()
    }

    fun onSubtitleDeliverySelected(delivery: SubtitleDelivery) {
        DownloadService.resetState()
        _uiState.update { it.copy(subtitleDelivery = delivery) }
        checkDuplicateSelection()
    }

    fun onClipStartChanged(value: String) {
        updateClipRange(startText = value, endText = _uiState.value.clipEndText)
    }

    fun onClipEndChanged(value: String) {
        updateClipRange(startText = _uiState.value.clipStartText, endText = value)
    }

    fun onClearClipRange() {
        updateClipRange(startText = "", endText = "")
    }

    fun onClipSliderChanged(startSeconds: Int, endSeconds: Int) {
        val safeStart = startSeconds.coerceAtLeast(0)
        val safeEnd = endSeconds.coerceAtLeast(safeStart + 1)
        updateClipRange(
            startText = ZarditParser.formatClipTimestamp(safeStart),
            endText = ZarditParser.formatClipTimestamp(safeEnd),
        )
    }

    fun onClipboardTextObserved(rawText: String?) {
        val candidate = ZarditParser.detectKnownPlatformClipboardUrl(rawText) ?: return
        val (url, platform) = candidate
        val currentUrl = _uiState.value.url.trim()
        if (url == currentUrl || url == dismissedClipboardUrl) return
        _uiState.update {
            it.copy(
                clipboardSuggestionUrl = url,
                clipboardSuggestionPlatform = platform,
            )
        }
    }

    fun acceptClipboardSuggestion() {
        val suggested = _uiState.value.clipboardSuggestionUrl ?: return
        _uiState.update {
            it.copy(
                url = suggested,
                clipboardSuggestionUrl = null,
                clipboardSuggestionPlatform = null,
                fetchError = null,
            )
        }
        fetch(suggested)
    }

    fun dismissClipboardSuggestion() {
        dismissedClipboardUrl = _uiState.value.clipboardSuggestionUrl
        _uiState.update {
            it.copy(
                clipboardSuggestionUrl = null,
                clipboardSuggestionPlatform = null,
            )
        }
    }

    private fun updateClipRange(startText: String, endText: String) {
        DownloadService.resetState()
        _uiState.update { state ->
            val preview = state.preview
            val durSec = preview?.durationSeconds
                ?: preview?.durationText?.let { parseDurationSeconds(it).takeIf { s -> s > 0 } }
            val result = ZarditParser.validateClipRange(startText, endText, durSec)
            state.copy(
                clipStartText = startText,
                clipEndText = endText,
                clipValidationError = result.error,
                validClipRange = result.range,
            )
        }
        checkDuplicateSelection()
    }

    fun toggleImageIndex(index: Int) {
        DownloadService.resetState()
        _uiState.update { state ->
            val updated = state.selectedImageIndices.toMutableSet()
            if (!updated.add(index)) updated.remove(index)
            state.copy(selectedImageIndices = updated, restoredSelectionNote = null)
        }
        persistCurrentSelection()
        checkDuplicateSelection()
    }

    fun selectAllImages() {
        val preview = _uiState.value.preview ?: return
        val total = maxOf(preview.carouselItems.size, preview.imageUrls.size)
        if (total == 0) return
        _uiState.update { it.copy(selectedImageIndices = (0 until total).toSet(), restoredSelectionNote = null) }
        persistCurrentSelection()
        checkDuplicateSelection()
    }

    fun selectNoneImages() {
        _uiState.update { it.copy(selectedImageIndices = emptySet(), restoredSelectionNote = null) }
        checkDuplicateSelection()
    }

    fun selectOnlyCarouselPhotos() {
        val items = _uiState.value.preview?.carouselItems ?: return
        val photoIndices = items.filter { it.isImage }.map { it.index }.toSet()
        _uiState.update { it.copy(selectedImageIndices = photoIndices, restoredSelectionNote = null) }
        persistCurrentSelection()
        checkDuplicateSelection()
    }

    fun selectOnlyCarouselVideos() {
        val items = _uiState.value.preview?.carouselItems ?: return
        val videoIndices = items.filter { !it.isImage }.map { it.index }.toSet()
        _uiState.update { it.copy(selectedImageIndices = videoIndices, restoredSelectionNote = null) }
        persistCurrentSelection()
        checkDuplicateSelection()
    }

    fun togglePlaylistIndex(index: Int) {
        val total = _uiState.value.preview?.playlistEntries?.size ?: return
        DownloadService.resetState()
        _uiState.update { state ->
            val updated = state.selectedPlaylistIndices.toMutableSet()
            if (!updated.add(index)) updated.remove(index)
            state.copy(
                selectedPlaylistIndices = updated,
                playlistRangeText = ZarditParser.formatRangeSelection(updated, total),
                playlistRangeError = null,
                restoredSelectionNote = null,
            )
        }
        persistCurrentSelection()
    }

    fun selectAllPlaylist() {
        val total = _uiState.value.preview?.playlistEntries?.size ?: return
        _uiState.update {
            it.copy(
                selectedPlaylistIndices = (1..total).toSet(),
                playlistRangeText = "",
                playlistRangeError = null,
                restoredSelectionNote = null,
            )
        }
        persistCurrentSelection()
    }

    fun selectNonePlaylist() {
        _uiState.update {
            it.copy(
                selectedPlaylistIndices = emptySet(),
                playlistRangeText = "",
                playlistRangeError = null,
                restoredSelectionNote = null,
            )
        }
    }

    fun onPlaylistRangeChanged(rangeText: String) {
        val total = _uiState.value.preview?.playlistEntries?.size ?: return
        val parsed = ZarditParser.parseStrictRangeSelection(rangeText, total)
        if (parsed != null) {
            _uiState.update {
                it.copy(
                    playlistRangeText = rangeText,
                    selectedPlaylistIndices = parsed,
                    playlistRangeError = null,
                    restoredSelectionNote = null,
                )
            }
            if (rangeText.isBlank()) {
                persistCurrentSelection()
            }
        } else {
            _uiState.update {
                it.copy(
                    playlistRangeText = rangeText,
                    playlistRangeError = "Use numbers 1-$total, e.g. 1-3, 5",
                    restoredSelectionNote = null,
                )
            }
        }
    }

    private fun persistCurrentSelection() {
        val state = _uiState.value
        val preview = state.preview ?: return
        if (preview.isPlaylist && preview.playlistEntries.size > 1) {
            val total = preview.playlistEntries.size
            val key = ZarditParser.selectionUrlKey(preview.url, isPlaylist = true)
            if (key.isEmpty()) return
            if (state.playlistRangeError != null) return
            val rangeText = state.playlistRangeText.trim()
            if (rangeText.isNotEmpty() && ZarditParser.parseStrictRangeSelection(rangeText, total) == null) return
            val selected = state.selectedPlaylistIndices.filter { it in 1..total }.distinct().sorted()
            if (selected.isEmpty()) return
            if (selected.size == total && rangeText.isEmpty()) {
                prefs.clearPlaylistSelection(key)
                return
            }
            val ids = selected.mapNotNull { idx ->
                preview.playlistEntries.getOrNull(idx - 1)?.id?.trim()?.takeIf { it.isNotEmpty() }
            }
            val distinctIds = if (ids.size == selected.size) ids else emptyList()
            prefs.savePlaylistSelection(
                key,
                SavedSelectionEntry(
                    kind = "playlist",
                    range = rangeText,
                    indices = selected,
                    itemIds = distinctIds,
                    total = total,
                    updatedAtSec = System.currentTimeMillis() / 1000L,
                ),
            )
            return
        }

        val carouselTotal = if (preview.carouselItems.isNotEmpty()) preview.carouselItems.size else preview.imageUrls.size
        if (!preview.isPlaylist && carouselTotal > 1) {
            val key = ZarditParser.selectionUrlKey(preview.url, isPlaylist = false)
            if (key.isEmpty()) return
            val oneBased = state.selectedImageIndices
                .map { it + 1 }
                .filter { it in 1..carouselTotal }
                .distinct()
                .sorted()
            if (oneBased.isEmpty()) return
            if (oneBased.size == carouselTotal) {
                prefs.clearPlaylistSelection(key)
                return
            }
            val ids = if (preview.carouselItems.isNotEmpty()) {
                oneBased.mapNotNull { idx ->
                    preview.carouselItems.getOrNull(idx - 1)?.id?.trim()?.takeIf { it.isNotEmpty() }
                }.let { list -> if (list.size == oneBased.size) list else emptyList() }
            } else {
                emptyList()
            }
            prefs.savePlaylistSelection(
                key,
                SavedSelectionEntry(
                    kind = "carousel",
                    range = ZarditParser.formatRangeSelection(oneBased.toSet(), carouselTotal),
                    indices = oneBased,
                    itemIds = ids,
                    total = carouselTotal,
                    updatedAtSec = System.currentTimeMillis() / 1000L,
                ),
            )
        }
    }

    fun dismissUpdateBanner() {
        _uiState.update { it.copy(updateBanner = null) }
    }

    fun handleSharedUrl(sharedText: String) {
        val extracted = ZarditParser.extractFirstHttpUrl(sharedText) ?: return
        _uiState.update {
            it.copy(
                activeTab = AppTab.DOWNLOADER,
                tabBackStack = listOf(AppTab.DOWNLOADER),
                url = extracted,
                clipboardSuggestionUrl = null,
                clipboardSuggestionPlatform = null,
                fetchError = null,
            )
        }
        if (app.initResult.value == null) {
            shareWaitJob?.cancel()
            _uiState.update {
                it.copy(
                    isFetching = true,
                    fetchStatusText = ZarditFlavor.randomFetchLine(),
                    fetchError = null,
                )
            }
            shareWaitJob = viewModelScope.launch {
                app.initResult.filterNotNull().first()
                fetch(extracted)
            }
        } else {
            fetch(extracted)
        }
    }

    fun fetch(explicitUrl: String? = null) {
        val target = (explicitUrl ?: _uiState.value.url).trim()
        if (target.isEmpty()) {
            _uiState.update { it.copy(fetchError = "Paste a media link first.") }
            return
        }
        if (app.initResult.value == null) {
            _uiState.update { it.copy(fetchError = "Engine is still starting up, try again in a moment.") }
            return
        }
        app.initResult.value?.onFailure { err ->
            val detail = err.message ?: err::class.java.simpleName
            _uiState.update { it.copy(fetchError = "Engine init failed: $detail") }
            return
        }

        persistCurrentSelection()
        DownloadService.resetState()
        _uiState.update {
            it.copy(
                isFetching = true,
                fetchStatusText = ZarditFlavor.randomFetchLine(),
                fetchError = null,
                existingDownloadPath = null,
            )
        }

        fetchJob?.cancel()
        fetchJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching { ZarditEngine.fetchPreview(app, target) }
                .onSuccess { rawPreview ->
                    val durSec = parseDurationSeconds(rawPreview.durationText)
                    val preview = rawPreview.copy(
                        audioOptions = ZarditEngine.audioOptionsWithAddon(app, rawPreview.audioOptions, durSec),
                    )
                    val preferredCap = _uiState.value.defaultVideoQuality
                    val defaultHeight = preview.videoOptions
                        .firstOrNull { it.height <= preferredCap }?.height
                        ?: preview.videoOptions.firstOrNull()?.height
                    val preferredAudioId = _uiState.value.defaultAudioId
                    val defaultAudioId = preview.audioOptions
                        .firstOrNull { it.id == preferredAudioId }?.id
                        ?: preview.audioOptions.firstOrNull()?.id
                        ?: "orig_m4a"
                    val defaultMode = when {
                        preview.hasMixedMedia -> DownloadMode.MIXED
                        preview.imageUrls.isNotEmpty() && preview.videoOptions.isEmpty() -> DownloadMode.IMAGE
                        else -> DownloadMode.VIDEO
                    }
                    val allPlaylistIndices = if (preview.isPlaylist) {
                        (1..preview.playlistEntries.size).toSet()
                    } else {
                        emptySet()
                    }
                    val initialItemSelection = if (preview.carouselItems.isNotEmpty()) {
                        preview.carouselItems.indices.toSet()
                    } else {
                        preview.imageUrls.indices.toSet()
                    }

                    var resolvedPlaylistIndices = allPlaylistIndices
                    var resolvedPlaylistRange = ""
                    var resolvedItemSelection = initialItemSelection
                    var restoredNote: String? = null

                    if (preview.isPlaylist && preview.playlistEntries.size > 1) {
                        val key = ZarditParser.selectionUrlKey(preview.url, isPlaylist = true)
                        val saved = if (key.isNotEmpty()) prefs.getPlaylistSelection(key) else null
                        val restored = ZarditParser.resolveRestoredSelection(
                            saved = saved,
                            total = preview.playlistEntries.size,
                            entryIds = preview.playlistEntries.map { it.id },
                            expectedKind = "playlist",
                        )
                        if (restored != null) {
                            resolvedPlaylistIndices = restored.indices.toSet()
                            resolvedPlaylistRange = restored.rangeText
                            restoredNote = "Restored previous selection (${restored.indices.size}/${preview.playlistEntries.size})"
                        }
                    } else {
                        val carouselTotal = if (preview.carouselItems.isNotEmpty()) {
                            preview.carouselItems.size
                        } else {
                            preview.imageUrls.size
                        }
                        if (carouselTotal > 1) {
                            val key = ZarditParser.selectionUrlKey(preview.url, isPlaylist = false)
                            val saved = if (key.isNotEmpty()) prefs.getPlaylistSelection(key) else null
                            val entryIds = if (preview.carouselItems.isNotEmpty()) {
                                preview.carouselItems.map { it.id }
                            } else {
                                emptyList()
                            }
                            val restored = ZarditParser.resolveRestoredSelection(
                                saved = saved,
                                total = carouselTotal,
                                entryIds = entryIds,
                                expectedKind = "carousel",
                            )
                            if (restored != null) {
                                resolvedItemSelection = restored.indices.map { it - 1 }.toSet()
                                restoredNote = "Restored previous selection (${restored.indices.size}/$carouselTotal)"
                            }
                        }
                    }

                    _uiState.update {
                        it.copy(
                            isFetching = false,
                            fetchStatusText = null,
                            clipboardSuggestionUrl = null,
                            clipboardSuggestionPlatform = null,
                            preview = preview,
                            downloadMode = defaultMode,
                            selectedVideoHeight = defaultHeight,
                            selectedAudioId = defaultAudioId,
                            subtitleWorkflowMode = SubtitleWorkflowMode.VIDEO_ONLY,
                            selectedSubtitles = emptySet(),
                            subtitleDelivery = SubtitleDelivery.SEPARATE,
                            clipStartText = "",
                            clipEndText = "",
                            clipValidationError = null,
                            validClipRange = null,
                            selectedImageIndices = resolvedItemSelection,
                            selectedPlaylistIndices = resolvedPlaylistIndices,
                            playlistRangeText = resolvedPlaylistRange,
                            playlistRangeError = null,
                            restoredSelectionNote = restoredNote,
                            fetchError = null,
                        )
                    }
                    checkDuplicateSelection()
                }
                .onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isFetching = false,
                            fetchStatusText = null,
                            fetchError = err.message ?: "Could not fetch media info.",
                        )
                    }
                }
        }
    }

    fun cancelFetch() {
        fetchJob?.cancel()
        fetchJob = null
        ZarditEngine.cancel(ZarditEngine.FETCH_PROCESS_ID)
        _uiState.update {
            it.copy(
                isFetching = false,
                fetchStatusText = null,
            )
        }
    }

    private fun checkDuplicateSelection() {
        val current = _uiState.value
        val preview = current.preview ?: return
        if (preview.isPlaylist) {
            duplicateCheckJob?.cancel()
            _uiState.update { it.copy(existingDownloadPath = null) }
            return
        }
        val audioOpt = preview.audioOptions.find { it.id == current.selectedAudioId }
        val treeUri = prefs.getTreeUri()

        if (preview.carouselItems.isNotEmpty()) {
            persistCurrentSelection()
            val selectedItems = preview.carouselItems.filter { it.index in current.selectedImageIndices }
            if (selectedItems.isEmpty()) {
                duplicateCheckJob?.cancel()
                _uiState.update { it.copy(existingDownloadPath = null) }
                return
            }
            val relevantItems = when (current.downloadMode) {
                DownloadMode.AUDIO -> selectedItems.filter { !it.isImage }
                DownloadMode.IMAGE -> if (preview.hasMixedMedia) selectedItems.filter { it.isImage } else selectedItems
                else -> selectedItems
            }
            if (relevantItems.isEmpty()) {
                duplicateCheckJob?.cancel()
                _uiState.update { it.copy(existingDownloadPath = null) }
                return
            }
            duplicateCheckJob?.cancel()
            duplicateCheckJob = viewModelScope.launch(Dispatchers.IO) {
                val paths = relevantItems.map { item ->
                    val itemMode = when {
                        item.isImage || current.downloadMode == DownloadMode.IMAGE -> DownloadMode.IMAGE
                        current.downloadMode == DownloadMode.AUDIO -> DownloadMode.AUDIO
                        else -> DownloadMode.VIDEO
                    }
                    val qTag = ZarditEngine.qualityTag(itemMode, current.selectedVideoHeight, audioOpt, current.selectedImageFormat)
                    val ext = ZarditEngine.targetExtension(itemMode, audioOpt, current.selectedImageFormat)
                    ZarditEngine.findExistingDownload(
                        context = app,
                        mediaId = item.id,
                        qualityTag = qTag,
                        extension = ext,
                        treeUri = treeUri,
                    )
                }
                val allExist = paths.all { it != null }
                _uiState.update { it.copy(existingDownloadPath = if (allExist) paths.first() else null) }
            }
            return
        }

        val activeClip = if (
            current.downloadMode in setOf(DownloadMode.VIDEO, DownloadMode.AUDIO) &&
            !(current.downloadMode == DownloadMode.VIDEO && current.subtitleWorkflowMode == SubtitleWorkflowMode.SUBTITLES_ONLY)
        ) {
            if (current.clipValidationError != null) {
                duplicateCheckJob?.cancel()
                _uiState.update { it.copy(existingDownloadPath = null) }
                return
            }
            current.validClipRange
        } else {
            null
        }
        val qTag = ZarditEngine.qualityTag(
            current.downloadMode,
            current.selectedVideoHeight,
            audioOpt,
            current.selectedImageFormat,
            clipRange = activeClip,
        )
        val ext = ZarditEngine.targetExtension(
            current.downloadMode,
            audioOpt,
            current.selectedImageFormat,
        )
        if (current.downloadMode == DownloadMode.IMAGE && preview.imageUrls.size > 1) {
            val selectedIdxs = current.selectedImageIndices.sorted()
            if (selectedIdxs.isEmpty()) {
                duplicateCheckJob?.cancel()
                _uiState.update { it.copy(existingDownloadPath = null) }
                return
            }
            duplicateCheckJob?.cancel()
            duplicateCheckJob = viewModelScope.launch(Dispatchers.IO) {
                val paths = selectedIdxs.map { idx ->
                    ZarditEngine.findExistingDownload(
                        context = app,
                        mediaId = "${preview.mediaId}_${idx + 1}",
                        qualityTag = qTag,
                        extension = ext,
                        treeUri = treeUri,
                    )
                }
                val allExist = paths.all { it != null }
                _uiState.update { it.copy(existingDownloadPath = if (allExist) paths.first() else null) }
            }
            return
        }

        duplicateCheckJob?.cancel()
        duplicateCheckJob = viewModelScope.launch(Dispatchers.IO) {
            if (current.downloadMode == DownloadMode.VIDEO &&
                current.subtitleWorkflowMode == SubtitleWorkflowMode.SUBTITLES_ONLY
            ) {
                val chosen = current.selectedSubtitles
                if (chosen.isEmpty()) {
                    _uiState.update { it.copy(existingDownloadPath = null) }
                    return@launch
                }
                val anchorName = ZarditEngine.subtitleAnchorFileName(
                    preview.sanitizedTitle,
                    preview.mediaId,
                    restrictAscii = prefs.isRestrictFilenamesEnabled(),
                )
                val manualLangs = chosen.filter { !it.isAuto }.map { it.lang.lowercase() }.toSet()
                val subPaths = chosen.map { sel ->
                    val autoSuffix = sel.isAuto && sel.lang.lowercase() in manualLangs
                    ZarditEngine.findExistingSubtitle(
                        context = app,
                        mediaFileName = anchorName,
                        subtitleLang = sel.lang,
                        treeUri = treeUri,
                        autoSuffix = autoSuffix,
                    )
                }
                val allExist = subPaths.all { it != null }
                _uiState.update { it.copy(existingDownloadPath = if (allExist) subPaths.first() else null) }
                return@launch
            }

            val existing = ZarditEngine.findExistingDownload(
                context = app,
                mediaId = preview.mediaId,
                qualityTag = qTag,
                extension = ext,
                treeUri = treeUri,
            )
            val chosenSubs = if (current.downloadMode == DownloadMode.VIDEO &&
                current.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES
            ) {
                current.selectedSubtitles
            } else {
                emptySet()
            }
            val effectiveExisting = when {
                existing == null -> null
                chosenSubs.isEmpty() -> existing
                current.subtitleDelivery != SubtitleDelivery.SEPARATE -> null
                else -> {
                    val mediaFileName = existing.substringAfterLast('/')
                    val manualLangs = chosenSubs.filter { !it.isAuto }.map { it.lang.lowercase() }.toSet()
                    val allSubsExist = chosenSubs.all { sel ->
                        val autoSuffix = sel.isAuto && sel.lang.lowercase() in manualLangs
                        ZarditEngine.findExistingSubtitle(
                            context = app,
                            mediaFileName = mediaFileName,
                            subtitleLang = sel.lang,
                            treeUri = treeUri,
                            autoSuffix = autoSuffix,
                        ) != null
                    }
                    if (allSubsExist) existing else null
                }
            }
            _uiState.update { it.copy(existingDownloadPath = effectiveExisting) }
        }
    }

    fun startDownload() {
        val current = _uiState.value
        val preview = current.preview ?: return
        if (current.existingDownloadPath != null) return
        if (current.wifiOnlyDownloads && !ZarditEngine.isWifiConnected(app)) {
            _uiState.update {
                it.copy(updateBanner = "Wi-Fi Only mode is enabled in Settings. Connect to Wi-Fi or turn it off to download.")
            }
            return
        }

        val basePlatform = preview.platform.substringBefore(" · ")
        val mediaKind = when (current.downloadMode) {
            DownloadMode.AUDIO -> "AUDIO"
            DownloadMode.IMAGE -> "IMAGE"
            DownloadMode.MIXED -> "MIXED"
            DownloadMode.VIDEO -> "VIDEO"
        }
        val useIgOrFbCookies = preview.usedInstagramAuth ||
            (ZarditParser.detectPlatformName(preview.url) == "Facebook" && current.isFacebookConnected)

        if (preview.carouselItems.isNotEmpty()) {
            persistCurrentSelection()
            val selectedItems = preview.carouselItems.filter { it.index in current.selectedImageIndices }
                .let { list ->
                    when (current.downloadMode) {
                        DownloadMode.AUDIO -> list.filter { !it.isImage }
                        DownloadMode.IMAGE -> if (preview.hasMixedMedia) list.filter { it.isImage } else list
                        else -> list
                    }
                }
            if (selectedItems.isEmpty()) return

            val batchDirectVideos = mutableListOf<String>()
            val batchDirectAudios = mutableListOf<String>()
            val batchFormatIds = mutableListOf<String>()
            val batchNeedsMux = mutableListOf<Boolean>()
            val batchUrls = mutableListOf<String>()
            val batchTitles = mutableListOf<String>()
            val batchIds = mutableListOf<String>()
            val batchThumbs = mutableListOf<String>()
            val batchKinds = mutableListOf<String>()

            selectedItems.forEach { item ->
                val isImg = item.isImage || current.downloadMode == DownloadMode.IMAGE
                val matchedVidOpt = if (!isImg) {
                    item.videoOptions.firstOrNull { it.height == current.selectedVideoHeight }
                        ?: item.videoOptions.firstOrNull { it.height <= (current.selectedVideoHeight ?: Int.MAX_VALUE) }
                        ?: item.videoOptions.firstOrNull()
                } else {
                    null
                }
                batchUrls += if (isImg) (item.imageUrl ?: item.thumbnailUrl ?: item.url) else item.url
                batchTitles += "${preview.title} (${item.index + 1})"
                batchIds += item.id
                batchThumbs += (item.thumbnailUrl ?: item.imageUrl).orEmpty()
                batchKinds += if (isImg) "image" else "video"
                batchDirectVideos += (matchedVidOpt?.directUrl ?: item.directVideoUrl).orEmpty()
                batchDirectAudios += item.directAudioUrl.orEmpty()
                batchFormatIds += matchedVidOpt?.formatId.orEmpty()
                batchNeedsMux += matchedVidOpt?.needsAudioMux ?: false
            }

            DownloadService.start(
                context = app,
                url = preview.url,
                mediaId = preview.mediaId,
                title = preview.title,
                platform = "$basePlatform · $mediaKind",
                mode = current.downloadMode,
                videoHeight = current.selectedVideoHeight,
                audioId = current.selectedAudioId,
                imageFormat = current.selectedImageFormat,
                batchUrls = batchUrls,
                batchTitles = batchTitles,
                batchIds = batchIds,
                batchThumbs = batchThumbs,
                batchKinds = batchKinds,
                batchDirectVideos = batchDirectVideos,
                batchDirectAudios = batchDirectAudios,
                batchFormatIds = batchFormatIds,
                batchNeedsMux = batchNeedsMux,
                thumbnailUrl = preview.thumbnailUrl,
                useInstagramCookies = useIgOrFbCookies,
                customTitle = preview.sanitizedTitle,
            )
            return
        }

        if (preview.isPlaylist) {
            if (current.playlistRangeError != null) return
            persistCurrentSelection()
            val selected = preview.playlistEntries.filter { it.index in current.selectedPlaylistIndices }
            if (selected.isEmpty()) return
            if (current.downloadMode == DownloadMode.IMAGE) {
                val withThumb = selected.filter { !it.thumbnailUrl.isNullOrBlank() }
                if (withThumb.isEmpty()) return
                DownloadService.start(
                    context = app,
                    url = preview.url,
                    mediaId = preview.mediaId,
                    title = preview.title,
                    platform = "$basePlatform · IMAGE",
                    mode = DownloadMode.IMAGE,
                    videoHeight = null,
                    audioId = null,
                    imageFormat = current.selectedImageFormat,
                    batchUrls = withThumb.map { it.thumbnailUrl!! },
                    batchTitles = withThumb.map { it.title },
                    batchIds = withThumb.map { it.id },
                    batchThumbs = withThumb.map { it.thumbnailUrl.orEmpty() },
                    thumbnailUrl = preview.thumbnailUrl,
                )
            } else {
                DownloadService.start(
                    context = app,
                    url = preview.url,
                    mediaId = preview.mediaId,
                    title = preview.title,
                    platform = "$basePlatform · $mediaKind",
                    mode = current.downloadMode,
                    videoHeight = current.selectedVideoHeight,
                    audioId = current.selectedAudioId,
                    batchUrls = selected.map { it.url },
                    batchTitles = selected.map { it.title },
                    batchIds = selected.map { it.id },
                    batchThumbs = selected.map { it.thumbnailUrl.orEmpty() },
                    thumbnailUrl = preview.thumbnailUrl,
                )
            }
            return
        }

        if (current.downloadMode == DownloadMode.IMAGE && preview.imageUrls.size > 1) {
            persistCurrentSelection()
            val selectedIdxs = current.selectedImageIndices.sorted().filter { it in preview.imageUrls.indices }
            if (selectedIdxs.isEmpty()) return
            DownloadService.start(
                context = app,
                url = preview.url,
                mediaId = preview.mediaId,
                title = preview.title,
                platform = "$basePlatform · IMAGE",
                mode = DownloadMode.IMAGE,
                videoHeight = null,
                audioId = null,
                imageFormat = current.selectedImageFormat,
                batchUrls = selectedIdxs.map { preview.imageUrls[it] },
                batchTitles = selectedIdxs.map { "${preview.title} (${it + 1})" },
                batchIds = selectedIdxs.map { "${preview.mediaId}_${it + 1}" },
                batchThumbs = selectedIdxs.map { preview.imageUrls[it] },
                batchKinds = List(selectedIdxs.size) { "image" },
                thumbnailUrl = preview.thumbnailUrl,
                useInstagramCookies = useIgOrFbCookies,
                customTitle = preview.sanitizedTitle,
            )
            return
        }

        val chosenImages = if (current.downloadMode == DownloadMode.IMAGE && preview.imageUrls.isNotEmpty()) {
            preview.imageUrls.filterIndexed { idx, _ -> idx in current.selectedImageIndices }
                .ifEmpty { return }
        } else {
            preview.imageUrls
        }

        val selectedVidOpt = preview.videoOptions.firstOrNull { it.height == current.selectedVideoHeight }
        val isSingleVideo = current.downloadMode == DownloadMode.VIDEO && !preview.isPlaylist && preview.carouselItems.isEmpty()
        val isSingleClipSupported = !preview.isPlaylist &&
            preview.carouselItems.isEmpty() &&
            (current.downloadMode == DownloadMode.AUDIO ||
                (current.downloadMode == DownloadMode.VIDEO && current.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY))
        var activeClip: ClipRange? = null
        if (isSingleClipSupported) {
            val durSec = preview.durationSeconds ?: parseDurationSeconds(preview.durationText).takeIf { it > 0 }
            val clipValidation = ZarditParser.validateClipRange(
                current.clipStartText,
                current.clipEndText,
                durSec,
            )
            if (clipValidation.error != null) {
                _uiState.update {
                    it.copy(
                        clipValidationError = clipValidation.error,
                        validClipRange = null,
                    )
                }
                return
            }
            activeClip = clipValidation.range
        }
        val effectiveWorkflow = if (isSingleVideo) current.subtitleWorkflowMode else SubtitleWorkflowMode.VIDEO_ONLY
        val selectedSubRequests = if (isSingleVideo && effectiveWorkflow != SubtitleWorkflowMode.VIDEO_ONLY) {
            preview.subtitleTracks.filter { track ->
                current.selectedSubtitles.any {
                    it.lang.equals(track.lang, ignoreCase = true) && it.isAuto == track.isAuto
                }
            }.map { track ->
                ZarditEngine.SubtitleTrackRequest(
                    lang = track.lang,
                    isAuto = track.isAuto,
                    url = track.url,
                    ext = track.formatExt,
                    displayTitle = ZarditParser.formatSubtitleTrackDisplay(track),
                )
            }
        } else {
            emptyList()
        }
        if (effectiveWorkflow != SubtitleWorkflowMode.VIDEO_ONLY && selectedSubRequests.isEmpty()) {
            _uiState.update { it.copy(updateBanner = "Select at least one subtitle track.") }
            return
        }
        if (effectiveWorkflow == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES &&
            current.subtitleDelivery != SubtitleDelivery.SEPARATE &&
            !current.ffmpegSupportsEmbed
        ) {
            _uiState.update {
                it.copy(
                    updateBanner = if (current.ffmpegInstalled) {
                        "Update the FFmpeg Addon in Settings to embed subtitles in MP4."
                    } else {
                        "Install the optional FFmpeg Addon in Settings to embed subtitles in MP4."
                    },
                )
            }
            return
        }
        DownloadService.start(
            context = app,
            url = preview.url,
            mediaId = preview.mediaId,
            title = preview.title,
            platform = "$basePlatform · $mediaKind",
            mode = current.downloadMode,
            videoHeight = current.selectedVideoHeight,
            audioId = current.selectedAudioId,
            imageFormat = current.selectedImageFormat,
            imageUrls = chosenImages,
            thumbnailUrl = preview.thumbnailUrl ?: chosenImages.firstOrNull(),
            directVideoUrl = selectedVidOpt?.directUrl ?: preview.directVideoUrl,
            directAudioUrl = preview.directAudioUrl,
            useInstagramCookies = useIgOrFbCookies,
            customTitle = preview.sanitizedTitle,
            formatId = selectedVidOpt?.formatId,
            needsAudioMux = selectedVidOpt?.needsAudioMux ?: false,
            subtitleWorkflow = effectiveWorkflow,
            subtitleDelivery = current.subtitleDelivery,
            subtitleTracks = selectedSubRequests,
            clipStartSec = activeClip?.startSeconds,
            clipEndSec = activeClip?.endSeconds,
        )
    }

    fun onInstagramConnected() {
        _uiState.update {
            it.copy(
                isInstagramConnected = InstagramAuth.hasSession(app),
                updateBanner = "Instagram connected locally (AES-GCM encrypted).",
            )
        }
    }

    fun disconnectInstagram() {
        InstagramAuth.clearSession(app)
        _uiState.update {
            it.copy(
                isInstagramConnected = false,
                updateBanner = "Instagram session disconnected and wiped.",
            )
        }
    }

    fun onFacebookConnected() {
        _uiState.update {
            it.copy(
                isFacebookConnected = FacebookAuth.hasSession(app),
                updateBanner = "Facebook connected locally (AES-GCM encrypted).",
            )
        }
    }

    fun disconnectFacebook() {
        FacebookAuth.clearSession(app)
        _uiState.update {
            it.copy(
                isFacebookConnected = false,
                updateBanner = "Facebook session disconnected and wiped.",
            )
        }
    }

    fun cancelDownload() {
        DownloadService.cancel(app)
    }

    fun pauseDownload() {
        DownloadService.pause(app)
    }

    fun resumeDownload() {
        DownloadService.resume(app)
    }

    fun updateYtDlp() {
        if (_uiState.value.isUpdatingYtDlp) return
        _uiState.update { it.copy(isUpdatingYtDlp = true, updateBanner = "Updating yt-dlp engine…") }
        viewModelScope.launch(Dispatchers.IO) {
            val msg = runCatching { ZarditEngine.updateYtDlp(app) }
                .getOrElse { err -> "Update failed: ${err.message}" }
            _uiState.update { it.copy(isUpdatingYtDlp = false, updateBanner = msg) }
        }
    }

    private fun checkAppUpdateInBackground() {
        viewModelScope.launch(Dispatchers.IO) {
            val info = AppUpdater.backgroundCheckIfDue(app) ?: return@launch
            AppUpdater.notifyUpdateIfPermitted(app, info)
            _uiState.update {
                it.copy(
                    appUpdateInfo = info,
                    showAppUpdateBanner = true,
                    appUpdateStatus = if (info.sameTagHotfix) {
                        "Updated build for ${info.tagName} is available."
                    } else {
                        "${info.tagName} is available."
                    },
                )
            }
        }
    }

    fun checkAppUpdateNow() {
        if (_uiState.value.isCheckingAppUpdate || _uiState.value.isDownloadingApk) return
        _uiState.update { it.copy(isCheckingAppUpdate = true, appUpdateStatus = "Checking GitHub Releases…") }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { AppUpdater.checkForUpdate(app) }
                .onSuccess { info ->
                    val status = when {
                        info.available && info.sameTagHotfix ->
                            "Refreshed build available for ${info.tagName} (SHA-256 verified)."
                        info.available ->
                            "Zardit ${info.tagName} is ready to install."
                        else ->
                            "Zardit v${info.currentVersion} is up to date."
                    }
                    _uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            appUpdateInfo = info,
                            showAppUpdateBanner = info.available,
                            appUpdateStatus = status,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCheckingAppUpdate = false,
                            appUpdateStatus = err.message ?: "Could not check for app updates.",
                        )
                    }
                }
        }
    }

    fun downloadAndInstallAppUpdate() {
        val info = _uiState.value.appUpdateInfo ?: return
        val asset = info.asset ?: run {
            _uiState.update { it.copy(appUpdateStatus = "No verified APK found in ${info.tagName}.") }
            return
        }
        if (_uiState.value.isDownloadingApk) return
        _uiState.update {
            it.copy(
                isDownloadingApk = true,
                apkDownloadPct = 0,
                appUpdateStatus = "Downloading & verifying ${asset.name}…",
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                AppUpdater.downloadAndVerifyApk(app, asset) { pct ->
                    _uiState.update { it.copy(apkDownloadPct = pct) }
                }
            }.onSuccess { apkFile ->
                _uiState.update {
                    it.copy(
                        isDownloadingApk = false,
                        apkDownloadPct = 100,
                        pendingInstallApkPath = apkFile.absolutePath,
                        showAppUpdateBanner = false,
                    )
                }
                if (AppUpdater.canInstallPackages(app)) {
                    runCatching { AppUpdater.launchApkInstall(app, apkFile) }
                        .onSuccess {
                            _uiState.update {
                                it.copy(
                                    needInstallPermissionPrompt = false,
                                    appUpdateStatus = "SHA-256 verified. Follow system prompt to finish updating.",
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(appUpdateStatus = "Could not open installer: ${err.message}")
                            }
                        }
                } else {
                    _uiState.update {
                        it.copy(
                            needInstallPermissionPrompt = true,
                            appUpdateStatus = "Verified! Allow 'Install unknown apps' to install ${info.tagName}.",
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloadingApk = false,
                        appUpdateStatus = err.message ?: "APK update failed.",
                    )
                }
            }
        }
    }

    fun retryPendingApkInstall() {
        val path = _uiState.value.pendingInstallApkPath ?: return
        val file = java.io.File(path)
        if (!file.isFile) {
            _uiState.update { it.copy(needInstallPermissionPrompt = false, pendingInstallApkPath = null) }
            return
        }
        if (AppUpdater.canInstallPackages(app)) {
            _uiState.update { it.copy(needInstallPermissionPrompt = false) }
            runCatching { AppUpdater.launchApkInstall(app, file) }
                .onFailure { err ->
                    _uiState.update { it.copy(appUpdateStatus = "Could not open installer: ${err.message}") }
                }
        }
    }

    fun dismissInstallPermissionPrompt() {
        _uiState.update { it.copy(needInstallPermissionPrompt = false) }
    }

    fun dismissAppUpdateBanner() {
        _uiState.value.appUpdateInfo?.let { AppUpdater.dismissUpdate(app, it) }
        _uiState.update { it.copy(showAppUpdateBanner = false) }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.setAppUpdateAutoCheckEnabled(enabled)
        _uiState.update { it.copy(autoCheckUpdates = enabled) }
    }

    fun setCheckUpdatesEveryLaunch(enabled: Boolean) {
        prefs.setCheckUpdatesEveryLaunchEnabled(enabled)
        _uiState.update { it.copy(checkUpdatesEveryLaunch = enabled) }
    }

    fun installFfmpegAddon() {
        if (_uiState.value.isInstallingFfmpeg) return
        _uiState.update {
            it.copy(
                isInstallingFfmpeg = true,
                ffmpegDownloadPct = 0,
                ffmpegStatus = "Checking release assets for FFmpeg addon…",
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                when (val avail = FfmpegAddonManager.checkAvailability()) {
                    is FfmpegAddonAvailability.NotPublished -> avail.message
                    is FfmpegAddonAvailability.Available -> {
                        _uiState.update {
                            it.copy(ffmpegStatus = "Downloading & verifying ${avail.asset.name}…")
                        }
                        val apkFile = FfmpegAddonManager.downloadAndVerifyApk(app, avail.asset) { pct ->
                            _uiState.update { it.copy(ffmpegDownloadPct = pct) }
                        }
                        _uiState.update {
                            it.copy(pendingInstallApkPath = apkFile.absolutePath)
                        }
                        if (AppUpdater.canInstallPackages(app)) {
                            runCatching { AppUpdater.launchApkInstall(app, apkFile) }
                                .fold(
                                    onSuccess = {
                                        _uiState.update { it.copy(needInstallPermissionPrompt = false) }
                                        "SHA-256 verified. Follow Android prompt to finish installing Zardit FFmpeg Addon."
                                    },
                                    onFailure = { err ->
                                        "Could not launch addon installer: ${err.message}"
                                    },
                                )
                        } else {
                            _uiState.update { it.copy(needInstallPermissionPrompt = true) }
                            "Verified! Allow 'Install unknown apps' to install Zardit FFmpeg Addon."
                        }
                    }
                }
            }.onSuccess { msg ->
                refreshFfmpegAddonState(statusOverride = msg)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isInstallingFfmpeg = false,
                        ffmpegStatus = err.message ?: "Could not install FFmpeg addon.",
                    )
                }
            }
        }
    }

    fun removeFfmpegAddon() {
        val launched = FfmpegAddonManager.launchUninstall(app)
        _uiState.update {
            it.copy(
                ffmpegStatus = if (launched) {
                    "Confirm uninstall in Android prompt to remove Zardit FFmpeg Addon cleanly."
                } else {
                    "FFmpeg addon is not installed."
                },
            )
        }
        if (!launched) {
            refreshFfmpegAddonState()
        }
    }

    fun refreshFfmpegAddonState(statusOverride: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val installed = FfmpegAddonManager.isInstalled(app)
            val supportsEmbed = if (installed) FfmpegAddonManager.supportsSubtitleEmbedding(app) else false
            val size = FfmpegAddonManager.installedSizeBytes(app)
            _uiState.update { state ->
                val updatedPreview = state.preview?.let { p ->
                    val base = p.audioOptions.filterNot { it.requiresFfmpeg }
                    val durSec = parseDurationSeconds(p.durationText)
                    val refreshed = if (installed) ZarditEngine.audioOptionsWithAddon(app, base, durSec) else base
                    p.copy(audioOptions = refreshed)
                }
                val nextStatus = when {
                    statusOverride != null -> statusOverride
                    !state.isInstallingFfmpeg && state.ffmpegInstalled != installed -> if (installed) {
                        "FFmpeg addon active: MP3 encoding, cover art, MP4 subtitle embedding & fallback muxing unlocked."
                    } else {
                        "FFmpeg addon removed. Base MP4/M4A & separate .srt subtitles unaffected."
                    }
                    else -> state.ffmpegStatus
                }
                state.copy(
                    isInstallingFfmpeg = false,
                    ffmpegInstalled = installed,
                    ffmpegSupportsEmbed = supportsEmbed,
                    ffmpegSizeBytes = size,
                    ffmpegStatus = nextStatus,
                    selectedAudioId = if (!installed && state.selectedAudioId.startsWith("mp3_")) "orig_m4a" else state.selectedAudioId,
                    subtitleDelivery = if (!supportsEmbed) SubtitleDelivery.SEPARATE else state.subtitleDelivery,
                    preview = updatedPreview,
                )
            }
        }
    }

    fun openDownloadsFolder() {
        val opened = openDownloadsFolder(app, prefs.getTreeUri())
        if (!opened) {
            showInfoBanner("Could not open the downloads folder on this device. Open your file manager and browse to ${_uiState.value.folderDisplayName}.")
        }
    }

    fun buildDiagnosticReport(): String = DiagnosticLog.buildReport(app)

    fun showDiagnosticsCopiedBanner() {
        _uiState.update { it.copy(updateBanner = "Diagnostics copied to clipboard.") }
    }

    fun showInfoBanner(message: String) {
        _uiState.update { it.copy(updateBanner = message) }
    }

    fun removeHistoryItem(item: HistoryItem, deleteFile: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (deleteFile) {
                ZarditEngine.deleteSavedFile(app, item.contentUri)
            }
            historyStore.remove(item.id)
            refreshHistory()
        }
    }

    fun clearHistory(deleteFiles: Boolean = false) {
        val items = if (deleteFiles) _uiState.value.history else emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            if (deleteFiles) {
                items.forEach { item ->
                    ZarditEngine.deleteSavedFile(app, item.contentUri)
                }
            }
            historyStore.clear()
            refreshHistory()
        }
    }

    private fun refreshHistory() {
        val loaded = historyStore.loadAll()
        _uiState.update {
            it.copy(
                history = loaded,
                unseenHistoryCount = if (it.activeTab == AppTab.HISTORY) {
                    0
                } else {
                    it.unseenHistoryCount.coerceAtMost(loaded.size)
                },
            )
        }
    }

    override fun onCleared() {
        persistCurrentSelection()
        super.onCleared()
    }

    private fun parseDurationSeconds(text: String): Int {
        val parts = text.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    companion object {
        fun pushTabBackStack(stack: List<AppTab>, target: AppTab): List<AppTab> {
            val normalized = stack.ifEmpty { listOf(AppTab.DOWNLOADER) }
            if (target == AppTab.DOWNLOADER) {
                return listOf(AppTab.DOWNLOADER)
            }
            val existingIndex = normalized.indexOf(target)
            if (existingIndex >= 0) {
                return normalized.subList(0, existingIndex + 1).toList()
            }
            return normalized + target
        }

        fun popTabBackStack(stack: List<AppTab>): List<AppTab> {
            if (stack.size <= 1) return listOf(AppTab.DOWNLOADER)
            return stack.dropLast(1)
        }

        fun computeNextUnseenCount(
            activeTab: AppTab,
            currentUnseen: Int,
            addedCount: Int,
            alreadyExisted: Boolean,
        ): Int = when {
            activeTab == AppTab.HISTORY -> 0
            !alreadyExisted && addedCount > 0 -> currentUnseen + addedCount
            else -> currentUnseen
        }
    }
}
