package io.github.cptmaverick_22.zardit.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import io.github.cptmaverick_22.zardit.data.HistoryItem
import io.github.cptmaverick_22.zardit.downloader.AppTab
import io.github.cptmaverick_22.zardit.downloader.ClipRange
import io.github.cptmaverick_22.zardit.downloader.DockStyle
import io.github.cptmaverick_22.zardit.downloader.DownloadMode
import io.github.cptmaverick_22.zardit.downloader.DownloadState
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.SubtitleDelivery
import io.github.cptmaverick_22.zardit.downloader.SubtitleSelection
import io.github.cptmaverick_22.zardit.downloader.SubtitleWorkflowMode
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.downloader.ZarditParser

private data class PlatformShortcut(
    val name: String,
    val launchUrl: String,
)

private val QUICK_PLATFORMS = listOf(
    PlatformShortcut("YouTube", "https://www.youtube.com/"),
    PlatformShortcut("Instagram", "https://www.instagram.com/"),
    PlatformShortcut("Facebook", "https://www.facebook.com/"),
    PlatformShortcut("X", "https://x.com/"),
    PlatformShortcut("Threads", "https://www.threads.net/"),
)

@Composable
fun MainScreen(
    viewModel: MainScreenViewModel,
) {
    val ui by viewModel.uiState.collectAsState()
    val downloadState by viewModel.downloadState.collectAsState()
    val initResult by viewModel.engineInitResult.collectAsState()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var showIgLogin by remember { mutableStateOf(false) }
    var showIgDisconnect by remember { mutableStateOf(false) }
    var showFbLogin by remember { mutableStateOf(false) }
    var showFbDisconnect by remember { mutableStateOf(false) }
    var showAccountsSheet by remember { mutableStateOf(false) }
    var showUpdatesSheet by remember { mutableStateOf(false) }
    var pendingDeleteItem by remember { mutableStateOf<HistoryItem?>(null) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    val installPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.retryPendingApkInstall()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.startDownload()
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        viewModel.onFolderPicked(uri)
    }

    fun triggerDownload() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startDownload()
    }

    var dockMinimized by remember { mutableStateOf(false) }
    val hazeState = rememberHazeState()
    val hasActiveTransfer = downloadState is DownloadState.Running || downloadState is DownloadState.Paused
    LaunchedEffect(ui.activeTab, hasActiveTransfer) {
        dockMinimized = false
    }

    // Pop through the visited tab backstack (e.g., Settings -> History -> Home) before exiting.
    BackHandler(enabled = ui.canNavigateBack) {
        viewModel.onNavigateBack()
    }
    val nestedScrollConnection = remember {
        var accumulatedY = 0f
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                // Only react to scroll actually consumed by a scrollable list/column
                // so short non-scrollable screens (e.g. empty Home) keep the dock pinned.
                if (consumed.y != 0f) {
                    if ((accumulatedY > 0f && consumed.y < 0f) ||
                        (accumulatedY < 0f && consumed.y > 0f)
                    ) {
                        accumulatedY = 0f
                    }
                    accumulatedY += consumed.y
                    if (accumulatedY < -18f) {
                        dockMinimized = true
                        accumulatedY = 0f
                    } else if (accumulatedY > 18f) {
                        dockMinimized = false
                        accumulatedY = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Capture full-bleed theme background + scrolling tab content in HazeSource
        // so backdrop blur never samples transparent gaps or outer margin mismatches.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(MaterialTheme.colorScheme.background),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            // Compact Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Zardit",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        if (initResult == null) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    }
                    Text(
                        text = when (ui.activeTab) {
                            AppTab.DOWNLOADER -> "Save videos, audio & photos"
                            AppTab.HISTORY -> "Saved videos, audio & images"
                            AppTab.SETTINGS -> "Preferences, addons & updates"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val anyAccountConnected = ui.isInstagramConnected || ui.isFacebookConnected
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (anyAccountConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    ),
                    color = if (anyAccountConnected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable { showAccountsSheet = true },
                ) {
                    Text(
                        text = if (anyAccountConnected) "IG/FB ✓" else "IG/FB",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (anyAccountConnected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                val hasAppUpdate = ui.appUpdateInfo?.available == true
                OutlinedButton(
                    onClick = { showUpdatesSheet = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    if (ui.isUpdatingYtDlp || ui.isCheckingAppUpdate || ui.isDownloadingApk) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Updates",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (hasAppUpdate) {
                        Spacer(Modifier.width(5.dp))
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }

            if (ui.showAppUpdateBanner && ui.appUpdateInfo?.available == true) {
                val info = ui.appUpdateInfo!!
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (info.sameTagHotfix) {
                                "Updated build ready for Zardit ${info.tagName}"
                            } else {
                                "Zardit ${info.tagName} is available"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showUpdatesSheet = true }) {
                            Text("Update")
                        }
                        TextButton(onClick = { viewModel.dismissAppUpdateBanner() }) {
                            Text("Later")
                        }
                    }
                }
            }

            ui.updateBanner?.let { banner ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (!ui.isUpdatingYtDlp) {
                            TextButton(onClick = { viewModel.dismissUpdateBanner() }) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(nestedScrollConnection),
            ) {
                AnimatedContent(
                    targetState = ui.activeTab,
                    transitionSpec = {
                        val forward = targetState.ordinal >= initialState.ordinal
                        val enterOffset = { fullWidth: Int -> if (forward) fullWidth / 10 else -fullWidth / 10 }
                        val exitOffset = { fullWidth: Int -> if (forward) -fullWidth / 12 else fullWidth / 12 }
                        (slideInHorizontally(
                            animationSpec = tween(240, easing = FastOutSlowInEasing),
                            initialOffsetX = enterOffset,
                        ) + fadeIn(animationSpec = tween(220)))
                            .togetherWith(
                                slideOutHorizontally(
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    targetOffsetX = exitOffset,
                                ) + fadeOut(animationSpec = tween(160)),
                            )
                    },
                    label = "tabTransition",
                ) { currentTab ->
                    when (currentTab) {
                        AppTab.DOWNLOADER -> HomeTab(
                        ui = ui,
                        downloadState = downloadState,
                        onUrlChanged = viewModel::onUrlChanged,
                        onPasteAndFetch = {
                            @Suppress("DEPRECATION")
                            val pasted = clipboard.getText()?.text?.trim().orEmpty()
                            if (pasted.isNotEmpty()) {
                                viewModel.onUrlChanged(pasted)
                                viewModel.fetch(pasted)
                            }
                        },
                        onFetch = { viewModel.fetch() },
                        onCopyDiagnostics = {
                            @Suppress("DEPRECATION")
                            clipboard.setText(AnnotatedString(viewModel.buildDiagnosticReport()))
                            viewModel.showDiagnosticsCopiedBanner()
                        },
                        onToggleImage = viewModel::toggleImageIndex,
                        onSelectAllImages = viewModel::selectAllImages,
                        onSelectNoneImages = viewModel::selectNoneImages,
                        onSelectOnlyCarouselPhotos = viewModel::selectOnlyCarouselPhotos,
                        onSelectOnlyCarouselVideos = viewModel::selectOnlyCarouselVideos,
                        onTogglePlaylist = viewModel::togglePlaylistIndex,
                        onSelectAllPlaylist = viewModel::selectAllPlaylist,
                        onSelectNonePlaylist = viewModel::selectNonePlaylist,
                        onPlaylistRangeChanged = viewModel::onPlaylistRangeChanged,
                        onDownloadModeSelected = viewModel::onDownloadModeSelected,
                        onVideoHeightSelected = viewModel::onVideoHeightSelected,
                        onAudioOptionSelected = viewModel::onAudioOptionSelected,
                        onImageFormatSelected = viewModel::onImageFormatSelected,
                        onSubtitleWorkflowModeSelected = viewModel::onSubtitleWorkflowModeSelected,
                        onToggleSubtitleTrack = viewModel::onToggleSubtitleTrack,
                        onSelectAllSubtitles = viewModel::onSelectAllSubtitles,
                        onClearSubtitles = viewModel::onClearSubtitles,
                        onSubtitleDeliverySelected = viewModel::onSubtitleDeliverySelected,
                        onClipStartChanged = viewModel::onClipStartChanged,
                        onClipEndChanged = viewModel::onClipEndChanged,
                        onClearClipRange = viewModel::onClearClipRange,
                        onClipSliderChanged = viewModel::onClipSliderChanged,
                        onAcceptClipboardSuggestion = viewModel::acceptClipboardSuggestion,
                        onDismissClipboardSuggestion = viewModel::dismissClipboardSuggestion,
                        onPauseDownload = viewModel::pauseDownload,
                        onResumeDownload = viewModel::resumeDownload,
                        onCancelDownload = viewModel::cancelDownload,
                        onPickFolder = { folderPickerLauncher.launch(null) },
                        onResetFolder = { viewModel.resetFolder() },
                        onTriggerDownload = { triggerDownload() },
                        onOpenUrl = { launchUrl ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(launchUrl)))
                            }
                        },
                        onOpenHistoryItem = { item ->
                            openHistoryMedia(context, item) { msg -> viewModel.showInfoBanner(msg) }
                        },
                        onViewAllHistory = { viewModel.onTabSelected(AppTab.HISTORY) },
                        onOpenCompleted = { uriStr, fileName ->
                            openHistoryMedia(
                                context,
                                HistoryItem(
                                    id = "",
                                    mediaId = "",
                                    title = "",
                                    platform = "",
                                    qualityLabel = "",
                                    fileName = fileName,
                                    savedLocation = "",
                                    contentUri = uriStr,
                                    timestampMs = 0L,
                                ),
                            ) { msg -> viewModel.showInfoBanner(msg) }
                        },
                        onShareCompleted = { uriStr ->
                            shareHistoryMedia(
                                context,
                                HistoryItem(
                                    id = "",
                                    mediaId = "",
                                    title = "",
                                    platform = "",
                                    qualityLabel = "",
                                    fileName = "",
                                    savedLocation = "",
                                    contentUri = uriStr,
                                    timestampMs = 0L,
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                        AppTab.HISTORY -> HistoryTab(
                        items = ui.history,
                        onOpen = { item ->
                            openHistoryMedia(context, item) { msg -> viewModel.showInfoBanner(msg) }
                        },
                        onShare = { item -> shareHistoryMedia(context, item) },
                        onRemove = { item -> pendingDeleteItem = item },
                        onClearAll = { showClearAllConfirm = true },
                        modifier = Modifier.fillMaxSize(),
                    )

                        AppTab.SETTINGS -> SettingsTab(
                        ui = ui,
                        onPickFolder = { folderPickerLauncher.launch(null) },
                        onOpenFolder = { viewModel.openDownloadsFolder() },
                        onResetFolder = { viewModel.resetFolder() },
                        onDefaultQualitySelected = viewModel::setDefaultVideoQuality,
                        onDefaultAudioSelected = viewModel::setDefaultAudioId,
                        onWifiOnlyChanged = viewModel::setWifiOnlyDownloads,
                        onFragmentConcurrencySelected = viewModel::setFragmentConcurrency,
                        onMultiRangeChanged = viewModel::setMultiRangeDownloadEnabled,
                        onThemeModeSelected = viewModel::onThemeModeSelected,
                        onDynamicColorChanged = viewModel::setDynamicColorEnabled,
                        onDockStyleSelected = viewModel::onDockStyleSelected,
                        onManageAccounts = { showAccountsSheet = true },
                        onInstallFfmpeg = viewModel::installFfmpegAddon,
                        onRemoveFfmpeg = viewModel::removeFfmpegAddon,
                        onOpenUpdates = { showUpdatesSheet = true },
                        onAutoCheckUpdatesChanged = viewModel::setAutoCheckUpdates,
                        onUpdateYtDlp = viewModel::updateYtDlp,
                        onCopyDiagnostics = {
                            @Suppress("DEPRECATION")
                            clipboard.setText(AnnotatedString(viewModel.buildDiagnosticReport()))
                            viewModel.showDiagnosticsCopiedBanner()
                        },
                        onClearHistory = { showClearAllConfirm = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                }
            }
        }
        }

        FloatingBottomDock(
            activeTab = ui.activeTab,
            unseenHistoryCount = ui.unseenHistoryCount,
            downloadState = downloadState,
            activeThumbnailUrl = ui.preview?.thumbnailUrl,
            dockMinimized = dockMinimized,
            dockStyle = ui.dockStyle,
            hazeState = hazeState,
            onTabSelected = viewModel::onTabSelected,
            onPauseDownload = viewModel::pauseDownload,
            onResumeDownload = viewModel::resumeDownload,
            onCancelDownload = viewModel::cancelDownload,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }

    if (showAccountsSheet) {
        AlertDialog(
            onDismissRequest = { showAccountsSheet = false },
            title = { Text("Account Connections") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Public videos, reels, and photos always work without signing in. Connect an account locally (AES-GCM encrypted on device) only if you need private posts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Instagram", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (ui.isInstagramConnected) {
                                        "Connected · Private & public posts"
                                    } else {
                                        "Optional · Sign in for private posts"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ui.isInstagramConnected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            if (ui.isInstagramConnected) {
                                OutlinedButton(
                                    onClick = { showAccountsSheet = false; showIgDisconnect = true },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text("Disconnect", maxLines = 1, softWrap = false)
                                }
                            } else {
                                Button(
                                    onClick = { showAccountsSheet = false; showIgLogin = true },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("Connect", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Facebook", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (ui.isFacebookConnected) {
                                        "Connected · Private & public posts"
                                    } else {
                                        "Optional · Sign in for private posts"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ui.isFacebookConnected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            if (ui.isFacebookConnected) {
                                OutlinedButton(
                                    onClick = { showAccountsSheet = false; showFbDisconnect = true },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text("Disconnect", maxLines = 1, softWrap = false)
                                }
                            } else {
                                Button(
                                    onClick = { showAccountsSheet = false; showFbLogin = true },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("Connect", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccountsSheet = false }) { Text("Close") }
            },
        )
    }

    if (showIgLogin) {
        InstagramLoginDialog(
            onConnected = {
                showIgLogin = false
                viewModel.onInstagramConnected()
            },
            onDismiss = { showIgLogin = false },
        )
    }

    if (showFbLogin) {
        FacebookLoginDialog(
            onConnected = {
                showFbLogin = false
                viewModel.onFacebookConnected()
            },
            onDismiss = { showFbLogin = false },
        )
    }

    if (showIgDisconnect) {
        AlertDialog(
            onDismissRequest = { showIgDisconnect = false },
            title = { Text("Disconnect Instagram?") },
            text = {
                Text("This will permanently wipe your locally encrypted Instagram session and cookies from this device.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showIgDisconnect = false
                        viewModel.disconnectInstagram()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Text("Disconnect")
                }
            },
            dismissButton = {
                TextButton(onClick = { showIgDisconnect = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showFbDisconnect) {
        AlertDialog(
            onDismissRequest = { showFbDisconnect = false },
            title = { Text("Disconnect Facebook?") },
            text = {
                Text("This will permanently wipe your locally encrypted Facebook session and cookies from this device.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFbDisconnect = false
                        viewModel.disconnectFacebook()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) {
                    Text("Disconnect")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFbDisconnect = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            title = { Text("Remove download?") },
            text = {
                Text("Remove \"${item.title}\" from History only, or also delete the saved file from your phone?")
            },
            confirmButton = {
                if (item.contentUri != null) {
                    Button(
                        onClick = {
                            viewModel.removeHistoryItem(item, deleteFile = true)
                            pendingDeleteItem = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text("Delete file too")
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { pendingDeleteItem = null }) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            viewModel.removeHistoryItem(item, deleteFile = false)
                            pendingDeleteItem = null
                        },
                    ) {
                        Text("History only")
                    }
                }
            },
        )
    }

    if (showClearAllConfirm) {
        val hasSavedFiles = ui.history.any { it.contentUri != null }
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("Clear all history?") },
            text = {
                Text(
                    if (hasSavedFiles) {
                        "Clear all ${ui.history.size} item(s) from History only, or also delete the saved files from your device?"
                    } else {
                        "Remove all ${ui.history.size} item(s) from History?"
                    },
                )
            },
            confirmButton = {
                if (hasSavedFiles) {
                    Button(
                        onClick = {
                            showClearAllConfirm = false
                            viewModel.clearHistory(deleteFiles = true)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text("Delete files too")
                    }
                } else {
                    Button(
                        onClick = {
                            showClearAllConfirm = false
                            viewModel.clearHistory(deleteFiles = false)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Text("Clear history")
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { showClearAllConfirm = false }) {
                        Text("Cancel")
                    }
                    if (hasSavedFiles) {
                        TextButton(
                            onClick = {
                                showClearAllConfirm = false
                                viewModel.clearHistory(deleteFiles = false)
                            },
                        ) {
                            Text("History only")
                        }
                    }
                }
            },
        )
    }

    if (showUpdatesSheet) {
        UpdatesDialog(
            appInfo = ui.appUpdateInfo,
            appUpdateStatus = ui.appUpdateStatus,
            isCheckingAppUpdate = ui.isCheckingAppUpdate,
            isDownloadingApk = ui.isDownloadingApk,
            apkDownloadPct = ui.apkDownloadPct,
            isUpdatingYtDlp = ui.isUpdatingYtDlp,
            autoCheckUpdates = ui.autoCheckUpdates,
            onDismiss = { showUpdatesSheet = false },
            onCheckApp = { viewModel.checkAppUpdateNow() },
            onInstallApp = { viewModel.downloadAndInstallAppUpdate() },
            onUpdateYtDlp = {
                showUpdatesSheet = false
                viewModel.updateYtDlp()
            },
            onAutoCheckUpdatesChanged = { viewModel.setAutoCheckUpdates(it) },
            onCopyDiagnostics = {
                @Suppress("DEPRECATION")
                clipboard.setText(AnnotatedString(viewModel.buildDiagnosticReport()))
                showUpdatesSheet = false
                viewModel.showDiagnosticsCopiedBanner()
            },
        )
    }

    if (ui.needInstallPermissionPrompt && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissInstallPermissionPrompt() },
            title = { Text("Allow App Installs") },
            text = {
                Text(
                    "The update APK passed SHA-256 verification. Allow Zardit to install packages in Android settings so the update can launch automatically when you return.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissInstallPermissionPrompt()
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}"),
                        )
                        installPermLauncher.launch(intent)
                    },
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissInstallPermissionPrompt() }) {
                    Text("Later")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTab(
    ui: MainUiState,
    downloadState: DownloadState,
    onUrlChanged: (String) -> Unit,
    onPasteAndFetch: () -> Unit,
    onFetch: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onToggleImage: (Int) -> Unit,
    onSelectAllImages: () -> Unit,
    onSelectNoneImages: () -> Unit,
    onSelectOnlyCarouselPhotos: () -> Unit,
    onSelectOnlyCarouselVideos: () -> Unit,
    onTogglePlaylist: (Int) -> Unit,
    onSelectAllPlaylist: () -> Unit,
    onSelectNonePlaylist: () -> Unit,
    onPlaylistRangeChanged: (String) -> Unit,
    onDownloadModeSelected: (DownloadMode) -> Unit,
    onVideoHeightSelected: (Int) -> Unit,
    onAudioOptionSelected: (io.github.cptmaverick_22.zardit.downloader.AudioOption) -> Unit,
    onImageFormatSelected: (ImageFormat) -> Unit,
    onSubtitleWorkflowModeSelected: (SubtitleWorkflowMode) -> Unit,
    onToggleSubtitleTrack: (String, Boolean) -> Unit,
    onSelectAllSubtitles: () -> Unit,
    onClearSubtitles: () -> Unit,
    onSubtitleDeliverySelected: (SubtitleDelivery) -> Unit,
    onClipStartChanged: (String) -> Unit,
    onClipEndChanged: (String) -> Unit,
    onClearClipRange: () -> Unit,
    onClipSliderChanged: (Int, Int) -> Unit,
    onAcceptClipboardSuggestion: () -> Unit,
    onDismissClipboardSuggestion: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onTriggerDownload: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenHistoryItem: (HistoryItem) -> Unit,
    onViewAllHistory: () -> Unit,
    onOpenCompleted: (String, String) -> Unit,
    onShareCompleted: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val detectedPlatform = remember(ui.url) {
        if (ui.url.isBlank()) null else ZarditParser.detectPlatformName(ui.url)
    }
    var lightboxInitialIndex by remember(ui.preview?.mediaId) { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Prominent URL Search / Paste Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Paste media link",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (detectedPlatform != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = detectedPlatform,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = ui.url,
                    onValueChange = onUrlChanged,
                    placeholder = { Text("Paste YouTube, Instagram, Facebook, X, Threads…") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (ui.url.isNotEmpty()) {
                            IconButton(onClick = { onUrlChanged("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onPasteAndFetch,
                        enabled = !ui.isFetching,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Paste & Fetch", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onFetch,
                        enabled = !ui.isFetching,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (ui.isFetching) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Fetch", maxLines = 1)
                        }
                    }
                }

                ui.fetchStatusText?.let { status ->
                    Text(
                        text = status,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (!ui.isFetching && ui.clipboardSuggestionUrl != null && ui.clipboardSuggestionPlatform != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "${ui.clipboardSuggestionPlatform} link in clipboard",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = onAcceptClipboardSuggestion,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Fetch", style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(
                                onClick = onDismissClipboardSuggestion,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Dismiss clipboard link",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                ui.fetchError?.let { error ->
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(
                        onClick = onCopyDiagnostics,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("Copy Diagnostics", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (ui.isFetching && ui.preview == null) {
            SkeletonPreviewCard()
        }

        // Idle Quick-Launch Platforms + Recent Downloads Strip (shown when no preview is active)
        if (ui.preview == null && !ui.isFetching) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Quick browse platforms",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Open an app to copy a link, then tap Paste & Fetch above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        QUICK_PLATFORMS.forEach { platform ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onOpenUrl(platform.launchUrl) },
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    PlatformLogo(
                                        platform = platform.name,
                                        modifier = Modifier.size(30.dp),
                                    )
                                    Text(
                                        text = platform.name,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            letterSpacing = (-0.2).sp,
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (ui.history.isNotEmpty()) {
                val recent = remember(ui.history) { ui.history.take(3) }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Recent downloads",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(
                                onClick = onViewAllHistory,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("View all (${ui.history.size})")
                            }
                        }
                        recent.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenHistoryItem(item) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HistoryThumbnailBox(
                                        item = item,
                                        modifier = Modifier
                                            .width(72.dp)
                                            .height(48.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${item.platform} · ${item.qualityLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (item.contentUri != null) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Open",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Rich Preview Hero Card
        ui.preview?.let { preview ->
            val isImageOnly = preview.videoOptions.isEmpty() && preview.imageUrls.isNotEmpty()
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(enabled = preview.thumbnailUrl != null || preview.carouselItems.isNotEmpty() || preview.imageUrls.isNotEmpty()) {
                                lightboxInitialIndex = 0
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (preview.thumbnailUrl != null) {
                            AsyncImage(
                                model = preview.thumbnailUrl,
                                contentDescription = preview.title,
                                contentScale = if (isImageOnly) ContentScale.Fit else ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text("MEDIA", style = MaterialTheme.typography.labelMedium)
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp),
                        ) {
                            Text(
                                text = preview.platform,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        if (preview.durationText.isNotBlank() && preview.durationText != "Unknown") {
                            Surface(
                                color = Color.Black.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp),
                            ) {
                                Text(
                                    text = preview.durationText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = preview.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (preview.author.isNotBlank()) {
                            Text(
                                text = preview.author,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Carousel item selector (photos, videos, or mixed photos + videos)
            val carouselCount = if (preview.carouselItems.isNotEmpty()) preview.carouselItems.size else preview.imageUrls.size
            if (carouselCount > 1) {
                val selectorLabel = when {
                    preview.hasMixedMedia -> "Items: ${ui.selectedImageIndices.size}/$carouselCount"
                    preview.hasMultiVideo -> "Videos: ${ui.selectedImageIndices.size}/$carouselCount"
                    else -> "Photos: ${ui.selectedImageIndices.size}/$carouselCount"
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = selectorLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                TextButton(onClick = onSelectAllImages, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("All") }
                                if (preview.hasMixedMedia) {
                                    TextButton(onClick = onSelectOnlyCarouselPhotos, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Photos") }
                                    TextButton(onClick = onSelectOnlyCarouselVideos, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Videos") }
                                }
                                TextButton(onClick = onSelectNoneImages, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("None") }
                            }
                        }
                        ui.restoredSelectionNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (preview.carouselItems.isNotEmpty()) {
                                preview.carouselItems.forEachIndexed { listPos, item ->
                                    val selected = item.index in ui.selectedImageIndices
                                    val thumbModel = item.thumbnailUrl ?: item.imageUrl
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        ),
                                        modifier = Modifier
                                            .width(110.dp)
                                            .clickable { onToggleImage(item.index) },
                                    ) {
                                        Box {
                                            if (!thumbModel.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = thumbModel,
                                                    contentDescription = item.title,
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(110.dp)
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(110.dp)
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = if (item.isImage) Icons.Rounded.Image else Icons.Rounded.VideoLibrary,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(32.dp),
                                                    )
                                                }
                                            }
                                            if (preview.hasMixedMedia || preview.hasMultiVideo) {
                                                Surface(
                                                    color = if (item.isImage) {
                                                        Color.Black.copy(alpha = 0.72f)
                                                    } else {
                                                        MaterialTheme.colorScheme.primary
                                                    },
                                                    shape = RoundedCornerShape(6.dp),
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(6.dp),
                                                ) {
                                                    Text(
                                                        text = if (item.isImage) "Photo" else "Video",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (item.isImage) Color.White else MaterialTheme.colorScheme.onPrimary,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            if (!thumbModel.isNullOrBlank()) {
                                                Surface(
                                                    color = Color.Black.copy(alpha = 0.62f),
                                                    shape = CircleShape,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .padding(6.dp)
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .clickable { lightboxInitialIndex = listPos },
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            Icons.Rounded.ZoomIn,
                                                            contentDescription = "Inspect item",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(15.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            Checkbox(
                                                checked = selected,
                                                onCheckedChange = { onToggleImage(item.index) },
                                                modifier = Modifier.align(Alignment.TopEnd),
                                            )
                                        }
                                    }
                                }
                            } else {
                                preview.imageUrls.forEachIndexed { idx, imgUrl ->
                                    val selected = idx in ui.selectedImageIndices
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        ),
                                        modifier = Modifier
                                            .width(110.dp)
                                            .clickable { onToggleImage(idx) },
                                    ) {
                                        Box {
                                            AsyncImage(
                                                model = imgUrl,
                                                contentDescription = "Photo ${idx + 1}",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(110.dp)
                                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                            )
                                            Surface(
                                                color = Color.Black.copy(alpha = 0.62f),
                                                shape = CircleShape,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(6.dp)
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .clickable { lightboxInitialIndex = idx },
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        Icons.Rounded.ZoomIn,
                                                        contentDescription = "Inspect photo",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                }
                                            }
                                            Checkbox(
                                                checked = selected,
                                                onCheckedChange = { onToggleImage(idx) },
                                                modifier = Modifier.align(Alignment.TopEnd),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Playlist item selector
            if (preview.isPlaylist && preview.playlistEntries.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Selected: ${ui.selectedPlaylistIndices.size}/${preview.playlistEntries.size}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = onSelectAllPlaylist) { Text("All") }
                                TextButton(onClick = onSelectNonePlaylist) { Text("None") }
                            }
                        }

                        ui.restoredSelectionNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        OutlinedTextField(
                            value = ui.playlistRangeText,
                            onValueChange = onPlaylistRangeChanged,
                            label = { Text("Range (e.g. 1-3, 5)") },
                            isError = ui.playlistRangeError != null,
                            supportingText = ui.playlistRangeError?.let { err -> { Text(err) } },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            preview.playlistEntries.forEach { entry ->
                                val checked = entry.index in ui.selectedPlaylistIndices
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onTogglePlaylist(entry.index) }
                                        .padding(vertical = 4.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { onTogglePlaylist(entry.index) },
                                    )
                                    Text(
                                        text = "${entry.index}. ${entry.title}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (entry.durationText.isNotEmpty()) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = entry.durationText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Format selection card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .padding(14.dp)
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (preview.hasMixedMedia) {
                            FilterChip(
                                selected = ui.downloadMode == DownloadMode.MIXED,
                                onClick = { onDownloadModeSelected(DownloadMode.MIXED) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(DownloadMode.MIXED.label) },
                            )
                        } else if (preview.videoOptions.isNotEmpty()) {
                            FilterChip(
                                selected = ui.downloadMode == DownloadMode.VIDEO,
                                onClick = { onDownloadModeSelected(DownloadMode.VIDEO) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(DownloadMode.VIDEO.label) },
                            )
                        }
                        if (preview.audioOptions.isNotEmpty()) {
                            FilterChip(
                                selected = ui.downloadMode == DownloadMode.AUDIO,
                                onClick = { onDownloadModeSelected(DownloadMode.AUDIO) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(DownloadMode.AUDIO.label) },
                            )
                        }
                        if ((!preview.hasMixedMedia && preview.imageUrls.isNotEmpty()) ||
                            (preview.isPlaylist && preview.playlistEntries.any { !it.thumbnailUrl.isNullOrBlank() })
                        ) {
                            FilterChip(
                                selected = ui.downloadMode == DownloadMode.IMAGE,
                                onClick = { onDownloadModeSelected(DownloadMode.IMAGE) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text(DownloadMode.IMAGE.label) },
                            )
                        }
                    }

                    when (ui.downloadMode) {
                        DownloadMode.MIXED -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.VideoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Video quality",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            preview.videoOptions.forEach { opt ->
                                FormatOptionRow(
                                    selected = ui.selectedVideoHeight == opt.height,
                                    title = opt.label,
                                    badge = opt.badge,
                                    subtitle = opt.codecHint,
                                    trailing = ZarditEngine.formatFileSize(opt.approxSizeBytes),
                                    onClick = { onVideoHeightSelected(opt.height) },
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 4.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Image format",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            ImageFormat.entries.forEach { fmt ->
                                FormatOptionRow(
                                    selected = ui.selectedImageFormat == fmt,
                                    title = fmt.label,
                                    badge = "",
                                    subtitle = fmt.subtitle,
                                    trailing = "",
                                    onClick = { onImageFormatSelected(fmt) },
                                )
                            }
                        }

                        DownloadMode.VIDEO -> {
                            val isSingleVideo = !preview.isPlaylist && preview.carouselItems.isEmpty()
                            if (isSingleVideo && preview.subtitleTracks.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SubtitleWorkflowMode.entries.forEach { wfMode ->
                                            FilterChip(
                                                selected = ui.subtitleWorkflowMode == wfMode,
                                                onClick = { onSubtitleWorkflowModeSelected(wfMode) },
                                                label = { Text(wfMode.label, maxLines = 1, softWrap = false) },
                                            )
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible = ui.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_ONLY,
                                        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                                        exit = fadeOut(tween(140)) + shrinkVertically(tween(180)),
                                    ) {
                                        Text(
                                            text = "${ZarditParser.subtitleAvailabilitySummary(preview.subtitleTracks)} available · Switch mode above to include subtitles",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = !isSingleVideo || ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY,
                                enter = fadeIn(tween(200)) + expandVertically(
                                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                                ),
                                exit = fadeOut(tween(160)) + shrinkVertically(
                                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                                ),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    preview.videoOptions.forEach { opt ->
                                        FormatOptionRow(
                                            selected = ui.selectedVideoHeight == opt.height,
                                            title = opt.label,
                                            badge = opt.badge,
                                            subtitle = opt.codecHint,
                                            trailing = ZarditEngine.formatFileSize(opt.approxSizeBytes),
                                            onClick = { onVideoHeightSelected(opt.height) },
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = isSingleVideo && ui.subtitleWorkflowMode != SubtitleWorkflowMode.VIDEO_ONLY,
                                enter = fadeIn(tween(220)) + expandVertically(
                                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                                ),
                                exit = fadeOut(tween(160)) + shrinkVertically(
                                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                                ),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(vertical = 2.dp),
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                        )
                                    }
                                    SubtitlePickerSection(
                                        tracks = preview.subtitleTracks,
                                        workflowMode = ui.subtitleWorkflowMode,
                                        selectedSubtitles = ui.selectedSubtitles,
                                        delivery = ui.subtitleDelivery,
                                        ffmpegInstalled = ui.ffmpegInstalled,
                                        ffmpegSupportsEmbed = ui.ffmpegSupportsEmbed,
                                        onToggleTrack = onToggleSubtitleTrack,
                                        onSelectAll = onSelectAllSubtitles,
                                        onClear = onClearSubtitles,
                                        onDeliverySelected = onSubtitleDeliverySelected,
                                    )
                                }
                            }
                        }

                        DownloadMode.AUDIO -> {
                            preview.audioOptions.forEach { opt ->
                                FormatOptionRow(
                                    selected = ui.selectedAudioId == opt.id,
                                    title = opt.label,
                                    badge = if (opt.requiresFfmpeg) "MP3" else "",
                                    subtitle = opt.subtitle,
                                    trailing = ZarditEngine.formatFileSize(opt.approxSizeBytes),
                                    onClick = { onAudioOptionSelected(opt) },
                                )
                            }
                        }

                        DownloadMode.IMAGE -> {
                            ImageFormat.entries.forEach { fmt ->
                                FormatOptionRow(
                                    selected = ui.selectedImageFormat == fmt,
                                    title = fmt.label,
                                    badge = "",
                                    subtitle = fmt.subtitle,
                                    trailing = "",
                                    onClick = { onImageFormatSelected(fmt) },
                                )
                            }
                        }
                    }

                    val showClipRange = !preview.isPlaylist &&
                        preview.carouselItems.isEmpty() &&
                        (ui.downloadMode == DownloadMode.AUDIO ||
                            (ui.downloadMode == DownloadMode.VIDEO && ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY))
                    AnimatedVisibility(
                        visible = showClipRange,
                        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(180)),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 2.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                            )
                            val clipDurationSec = remember(preview.durationSeconds, preview.durationText) {
                                preview.durationSeconds ?: run {
                                    val parts = preview.durationText.trim().split(":").mapNotNull { it.toIntOrNull() }
                                    when (parts.size) {
                                        2 -> parts[0] * 60 + parts[1]
                                        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                                        else -> 0
                                    }
                                }.takeIf { it > 0 }
                            }
                            ClipRangeSection(
                                startText = ui.clipStartText,
                                endText = ui.clipEndText,
                                durationSeconds = clipDurationSec,
                                validRange = ui.validClipRange,
                                errorText = ui.clipValidationError,
                                onStartChanged = onClipStartChanged,
                                onEndChanged = onClipEndChanged,
                                onSliderChanged = onClipSliderChanged,
                                onClear = onClearClipRange,
                            )
                        }
                    }
                }
            }
        }

        // Save folder + Download / Progress Card (shown when a preview or active/completed download exists)
        val isRunning = downloadState is DownloadState.Running
        val isPaused = downloadState is DownloadState.Paused
        val isJustCompleted = downloadState is DownloadState.Completed
        if (ui.preview != null || downloadState !is DownloadState.Idle) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Save to: ${ui.folderDisplayName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (ui.hasCustomFolder) {
                            TextButton(
                                onClick = onResetFolder,
                                enabled = !isRunning && !isPaused,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Default", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        OutlinedButton(
                            onClick = onPickFolder,
                            enabled = !isRunning && !isPaused,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("Change…", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }

                    if (!isJustCompleted && !isRunning && !isPaused) {
                        ui.existingDownloadPath?.let { existing ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Already saved: $existing",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    when (val state = downloadState) {
                        is DownloadState.Running -> {
                            ActiveTransferHomeDetails(
                                title = state.title,
                                progressPercent = state.progressPercent,
                                statusLine = state.statusLine,
                                isPaused = false,
                                onPauseOrResume = onPauseDownload,
                                onCancel = onCancelDownload,
                            )
                        }

                        is DownloadState.Paused -> {
                            ActiveTransferHomeDetails(
                                title = state.title,
                                progressPercent = state.progressPercent,
                                statusLine = state.statusLine,
                                isPaused = true,
                                onPauseOrResume = onResumeDownload,
                                onCancel = onCancelDownload,
                            )
                        }

                        is DownloadState.Completed -> {
                            val prefix = if (state.alreadyExisted) "Already downloaded: " else "Saved to "
                            Text(
                                text = "$prefix${state.savedLocation}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            val subNames = state.subtitleFileNames.ifEmpty {
                                listOfNotNull(state.subtitleFileName?.takeIf { it.isNotBlank() })
                            }
                            if (subNames.isNotEmpty()) {
                                Text(
                                    text = "Subtitles: ${subNames.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (state.embeddedSubtitleLabels.isNotEmpty()) {
                                Text(
                                    text = "Embedded in MP4: ${state.embeddedSubtitleLabels.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val subErrors = state.subtitleErrors.ifEmpty {
                                listOfNotNull(state.subtitleError?.takeIf { it.isNotBlank() })
                            }
                            subErrors.forEach { subErr ->
                                Text(
                                    text = "Subtitles failed: $subErr",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            state.contentUri?.let { uriStr ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onOpenCompleted(uriStr, state.fileName) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open")
                                    }
                                    OutlinedButton(
                                        onClick = { onShareCompleted(uriStr) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share")
                                    }
                                }
                            }
                        }

                        is DownloadState.Failed -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            OutlinedButton(
                                onClick = onCopyDiagnostics,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("Copy Diagnostics", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        DownloadState.Cancelled -> {
                            Text(
                                text = "Download cancelled.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        DownloadState.Idle -> Unit
                    }

                    if (!isRunning && !isPaused && ui.preview != null && !isJustCompleted) {
                        val alreadyDownloaded = ui.existingDownloadPath != null
                        val playlistEmpty = ui.preview.isPlaylist && ui.selectedPlaylistIndices.isEmpty()
                        val carouselEmpty = (ui.preview.carouselItems.size > 1 ||
                            (ui.downloadMode == DownloadMode.IMAGE && ui.preview.imageUrls.size > 1)) &&
                            ui.selectedImageIndices.isEmpty()
                        val audioNoVideos = ui.preview.carouselItems.isNotEmpty() &&
                            ui.downloadMode == DownloadMode.AUDIO &&
                            ui.preview.carouselItems.none { it.index in ui.selectedImageIndices && !it.isImage }
                        val subsMissingSelection = ui.downloadMode == DownloadMode.VIDEO &&
                            !ui.preview.isPlaylist &&
                            ui.preview.carouselItems.isEmpty() &&
                            ui.subtitleWorkflowMode != SubtitleWorkflowMode.VIDEO_ONLY &&
                            ui.selectedSubtitles.isEmpty()
                        val clipInvalid = !ui.preview.isPlaylist &&
                            ui.preview.carouselItems.isEmpty() &&
                            (ui.downloadMode == DownloadMode.AUDIO ||
                                (ui.downloadMode == DownloadMode.VIDEO && ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY)) &&
                            ui.clipValidationError != null
                        Button(
                            onClick = onTriggerDownload,
                            enabled = !alreadyDownloaded && !playlistEmpty && !carouselEmpty && !audioNoVideos && !subsMissingSelection && !clipInvalid,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = if (alreadyDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            val buttonText = when {
                                alreadyDownloaded -> "Already Downloaded"
                                ui.preview.isPlaylist -> "Download (${ui.selectedPlaylistIndices.size} selected)"
                                ui.preview.carouselItems.size > 1 ->
                                    "Download (${ui.selectedImageIndices.size} selected)"
                                ui.downloadMode == DownloadMode.IMAGE && ui.preview.imageUrls.size > 1 ->
                                    "Download (${ui.selectedImageIndices.size} selected)"
                                else -> "Download"
                            }
                            Text(buttonText)
                        }
                    }
                }
            }
        }

        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(if (isRunning || isPaused) 142.dp else 82.dp),
        )
    }

    val currentPreview = ui.preview
    val startIdx = lightboxInitialIndex
    if (currentPreview != null && startIdx != null) {
        MediaLightboxDialog(
            preview = currentPreview,
            initialIndex = startIdx,
            selectedImageIndices = ui.selectedImageIndices,
            onToggleImage = onToggleImage,
            onDismiss = { lightboxInitialIndex = null },
        )
    }
}

private data class DockVisuals(
    val solidContainerColor: Color,
    val solidBorderColor: Color,
    val rimBrush: Brush,
    val innerSheen: Brush?,
    val activePillColor: Color,
    val activePillBorder: Brush?,
    val activeContentColor: Color,
    val inactiveContentColor: Color,
    val hazeStyle: HazeStyle?,
    val shadowElevation: Dp,
)

@Composable
private fun dockVisuals(style: DockStyle): DockVisuals {
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.background.luminance() > 0.5f
    val frostedRimBrush = Brush.verticalGradient(
        0.0f to if (isLight) Color.White.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.18f),
        0.5f to if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.06f),
        1.0f to if (isLight) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.10f),
    )
    return when (style) {
        DockStyle.SOLID -> DockVisuals(
            solidContainerColor = scheme.surface,
            solidBorderColor = scheme.outline.copy(alpha = 0.95f),
            rimBrush = frostedRimBrush,
            innerSheen = null,
            activePillColor = scheme.onSurface.copy(alpha = 0.14f),
            activePillBorder = null,
            activeContentColor = scheme.onSurface,
            inactiveContentColor = scheme.onSurfaceVariant,
            hazeStyle = null,
            shadowElevation = 14.dp,
        )
        DockStyle.FROSTED -> DockVisuals(
            solidContainerColor = Color.Transparent,
            solidBorderColor = Color.Transparent,
            rimBrush = frostedRimBrush,
            innerSheen = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (isLight) 0.24f else 0.07f),
                    Color.White.copy(alpha = if (isLight) 0.06f else 0.015f),
                    Color.Transparent,
                ),
            ),
            activePillColor = if (isLight) {
                Color.Black.copy(alpha = 0.08f)
            } else {
                Color.White.copy(alpha = 0.13f)
            },
            activePillBorder = null,
            activeContentColor = if (isLight) Color(0xFF111827) else Color.White,
            inactiveContentColor = if (isLight) Color(0xFF4B5563) else Color.White.copy(alpha = 0.64f),
            hazeStyle = HazeStyle(
                backgroundColor = scheme.background,
                tints = if (isLight) {
                    listOf(HazeTint(Color(0xFFF3F5F9).copy(alpha = 0.56f)))
                } else {
                    listOf(
                        HazeTint(Color(0xFF12141A).copy(alpha = 0.46f)),
                        HazeTint(Color.White.copy(alpha = 0.04f)),
                    )
                },
                blurRadius = 30.dp,
                noiseFactor = 0.055f,
                fallbackTint = HazeTint(
                    if (isLight) {
                        Color(0xFFEDEFF5).copy(alpha = 0.92f)
                    } else {
                        Color(0xFF171A21).copy(alpha = 0.90f)
                    },
                ),
            ),
            shadowElevation = 0.dp,
        )
        DockStyle.LIQUID_GLASS -> DockVisuals(
            solidContainerColor = Color.Transparent,
            solidBorderColor = Color.Transparent,
            rimBrush = if (isLight) {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.94f),
                    0.40f to Color.White.copy(alpha = 0.28f),
                    0.70f to Color.Black.copy(alpha = 0.06f),
                    1.0f to Color.White.copy(alpha = 0.60f),
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.62f),
                    0.38f to Color.White.copy(alpha = 0.08f),
                    0.65f to Color.White.copy(alpha = 0.07f),
                    1.0f to Color.White.copy(alpha = 0.30f),
                )
            },
            innerSheen = if (isLight) {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.38f),
                    0.30f to Color.White.copy(alpha = 0.10f),
                    0.75f to Color.Transparent,
                    1.0f to Color.White.copy(alpha = 0.16f),
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.16f),
                    0.28f to Color.White.copy(alpha = 0.03f),
                    0.72f to Color.Transparent,
                    1.0f to Color.White.copy(alpha = 0.05f),
                )
            },
            activePillColor = if (isLight) {
                Color.Black.copy(alpha = 0.08f)
            } else {
                Color.White.copy(alpha = 0.16f)
            },
            activePillBorder = if (isLight) {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.08f)),
                )
            } else {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.36f), Color.White.copy(alpha = 0.08f)),
                )
            },
            activeContentColor = if (isLight) Color(0xFF0F172A) else Color.White,
            inactiveContentColor = if (isLight) Color(0xFF475569) else Color.White.copy(alpha = 0.68f),
            hazeStyle = HazeStyle(
                backgroundColor = scheme.background,
                tints = if (isLight) {
                    listOf(HazeTint(Color.White.copy(alpha = 0.34f)))
                } else {
                    listOf(
                        HazeTint(Color(0xFF0A0C10).copy(alpha = 0.20f)),
                        HazeTint(Color.White.copy(alpha = 0.03f)),
                    )
                },
                blurRadius = 16.dp,
                noiseFactor = 0f,
                fallbackTint = HazeTint(
                    if (isLight) {
                        Color.White.copy(alpha = 0.88f)
                    } else {
                        Color(0xFF11141B).copy(alpha = 0.84f)
                    },
                ),
            ),
            shadowElevation = 0.dp,
        )
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun DockSurface(
    style: DockStyle,
    shape: Shape,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val visuals = dockVisuals(style)
    val hazeStyle = visuals.hazeStyle
    if (hazeStyle == null) {
        Surface(
            shape = shape,
            color = visuals.solidContainerColor,
            border = BorderStroke(1.dp, visuals.solidBorderColor),
            shadowElevation = visuals.shadowElevation,
            modifier = modifier,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                content()
            }
        }
    } else {
        // Clip before hazeEffect and use Unbounded blurredEdgeTreatment so backdrop sampling
        // reads smoothly around the capsule contour without edge-clamp artifacts.
        Box(
            modifier = modifier
                .clip(shape)
                .hazeEffect(state = hazeState, style = hazeStyle) {
                    inputScale = HazeInputScale.Auto
                    blurredEdgeTreatment = BlurredEdgeTreatment.Unbounded
                }
                .then(
                    if (visuals.innerSheen != null) {
                        Modifier.background(visuals.innerSheen, shape)
                    } else {
                        Modifier
                    },
                )
                .border(1.dp, visuals.rimBrush, shape),
        ) {
            content()
        }
    }
}

@Composable
private fun FloatingBottomDock(
    activeTab: AppTab,
    unseenHistoryCount: Int,
    downloadState: DownloadState,
    activeThumbnailUrl: String?,
    dockMinimized: Boolean,
    dockStyle: DockStyle,
    hazeState: HazeState,
    onTabSelected: (AppTab) -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActiveTransfer = downloadState is DownloadState.Running || downloadState is DownloadState.Paused

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Upper floating transfer pill:
        // - Unscrolled (two-tier): full width with inline Pause/Resume + Cancel above the 3-tab dock.
        // - Scrolled: flanked on the left by Home and on the right by Cancel (replacing Settings).
        AnimatedVisibility(
            visible = isActiveTransfer,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + expandVertically() + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 2 }) + shrinkVertically() + fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = dockMinimized,
                    enter = slideInHorizontally(initialOffsetX = { -it }) +
                        expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { -it }) +
                        shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DockCircleButton(
                            icon = Icons.Rounded.Home,
                            contentDescription = "Home",
                            selected = activeTab == AppTab.DOWNLOADER,
                            dockStyle = dockStyle,
                            hazeState = hazeState,
                            onClick = { onTabSelected(AppTab.DOWNLOADER) },
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                }

                ActiveTransferPill(
                    downloadState = downloadState,
                    activeThumbnailUrl = activeThumbnailUrl,
                    showInlineCancel = !dockMinimized,
                    dockStyle = dockStyle,
                    hazeState = hazeState,
                    onClick = { onTabSelected(AppTab.DOWNLOADER) },
                    onPauseDownload = onPauseDownload,
                    onResumeDownload = onResumeDownload,
                    onCancelDownload = onCancelDownload,
                    modifier = Modifier.weight(1f),
                )

                AnimatedVisibility(
                    visible = dockMinimized,
                    enter = slideInHorizontally(initialOffsetX = { it }) +
                        expandHorizontally(expandFrom = Alignment.End) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) +
                        shrinkHorizontally(shrinkTowards = Alignment.End) + fadeOut(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(10.dp))
                        DockCircleButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "Cancel download",
                            selected = false,
                            dockStyle = dockStyle,
                            hazeState = hazeState,
                            onClick = onCancelDownload,
                        )
                    }
                }
            }
        }

        // Primary 3-tab bottom pill dock (slides smoothly away when scrolling long content).
        AnimatedVisibility(
            visible = !dockMinimized,
            enter = slideInVertically(
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                initialOffsetY = { it },
            ) + expandVertically(
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            ) + fadeIn(tween(200)),
            exit = slideOutVertically(
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                targetOffsetY = { it },
            ) + shrinkVertically(
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            ) + fadeOut(tween(160)),
        ) {
            val visuals = dockVisuals(dockStyle)
            DockSurface(
                style = dockStyle,
                hazeState = hazeState,
                shape = RoundedCornerShape(32.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val icon = when (tab) {
                            AppTab.DOWNLOADER -> Icons.Rounded.Home
                            AppTab.HISTORY -> Icons.Rounded.History
                            AppTab.SETTINGS -> Icons.Rounded.Settings
                        }
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) {
                                visuals.activeContentColor
                            } else {
                                visuals.inactiveContentColor
                            },
                            animationSpec = tween(200, easing = FastOutSlowInEasing),
                            label = "dockTabColor",
                        )
                        val pillBackground by animateColorAsState(
                            targetValue = if (selected) {
                                visuals.activePillColor
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                            label = "dockTabBg",
                        )
                        val pillShape = RoundedCornerShape(27.dp)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(pillShape)
                                .background(pillBackground)
                                .then(
                                    if (selected && visuals.activePillBorder != null) {
                                        Modifier.border(0.75.dp, visuals.activePillBorder, pillShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { onTabSelected(tab) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                if (tab == AppTab.HISTORY && unseenHistoryCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(
                                                    text = if (unseenHistoryCount > 99) "99+" else "$unseenHistoryCount",
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = tab.label,
                                            tint = contentColor,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = tab.label,
                                        tint = contentColor,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = contentColor,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    dockStyle: DockStyle,
    hazeState: HazeState,
    onClick: () -> Unit,
) {
    val visuals = dockVisuals(dockStyle)
    DockSurface(
        style = dockStyle,
        hazeState = hazeState,
        shape = CircleShape,
        modifier = Modifier
            .size(58.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp)
                .clip(CircleShape)
                .background(
                    if (selected) {
                        visuals.activePillColor
                    } else {
                        Color.Transparent
                    },
                )
                .then(
                    if (selected && visuals.activePillBorder != null) {
                        Modifier.border(0.75.dp, visuals.activePillBorder, CircleShape)
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) {
                    visuals.activeContentColor
                } else {
                    visuals.inactiveContentColor
                },
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun ActiveTransferPill(
    downloadState: DownloadState,
    activeThumbnailUrl: String?,
    showInlineCancel: Boolean,
    dockStyle: DockStyle,
    hazeState: HazeState,
    onClick: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = when (downloadState) {
        is DownloadState.Running -> downloadState.title
        is DownloadState.Paused -> downloadState.title
        else -> "Downloading"
    }
    val progress = when (downloadState) {
        is DownloadState.Running -> downloadState.progressPercent
        is DownloadState.Paused -> downloadState.progressPercent
        else -> 0f
    }
    val subtitle = when (downloadState) {
        is DownloadState.Running -> downloadState.statusLine
        is DownloadState.Paused -> "Paused · ${downloadState.progressPercent.toInt()}%"
        else -> ""
    }
    val isPausedState = downloadState is DownloadState.Paused
    val visuals = dockVisuals(dockStyle)

    DockSurface(
        style = dockStyle,
        hazeState = hazeState,
        shape = RoundedCornerShape(30.dp),
        modifier = modifier
            .height(58.dp)
            .clip(RoundedCornerShape(30.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!activeThumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = activeThumbnailUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(visuals.activePillColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = visuals.activeContentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title.ifBlank { "Zardit Download" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = visuals.activeContentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = visuals.inactiveContentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (progress > 0f) {
                    val smoothProgress by animateFloatAsState(
                        targetValue = (progress / 100f).coerceIn(0f, 1f),
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        label = "dockProgress",
                    )
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(1.5.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp)),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { if (isPausedState) onResumeDownload() else onPauseDownload() },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (isPausedState) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPausedState) "Resume download" else "Pause download",
                        tint = visuals.activeContentColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
                AnimatedVisibility(
                    visible = showInlineCancel,
                    enter = expandHorizontally() + fadeIn(),
                    exit = shrinkHorizontally() + fadeOut(),
                ) {
                    IconButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel download",
                            tint = visuals.inactiveContentColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatOptionRow(
    selected: Boolean,
    title: String,
    badge: String,
    subtitle: String,
    trailing: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (badge.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (trailing.isNotEmpty()) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SubtitlePickerSection(
    tracks: List<io.github.cptmaverick_22.zardit.downloader.SubtitleTrack>,
    workflowMode: SubtitleWorkflowMode,
    selectedSubtitles: Set<SubtitleSelection>,
    delivery: SubtitleDelivery,
    ffmpegInstalled: Boolean,
    ffmpegSupportsEmbed: Boolean,
    onToggleTrack: (String, Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onDeliverySelected: (SubtitleDelivery) -> Unit,
) {
    var showPickerSheet by remember { mutableStateOf(false) }
    val availabilityText = remember(tracks) {
        ZarditParser.subtitleAvailabilitySummary(tracks)
    }
    val emptyText = if (workflowMode == SubtitleWorkflowMode.VIDEO_ONLY) {
        "None (video only)"
    } else {
        "Tap to choose subtitles…"
    }
    val selectedTitle = remember(tracks, selectedSubtitles, workflowMode) {
        ZarditParser.subtitleSelectionSummary(tracks, selectedSubtitles, emptyText = emptyText)
    }
    val hasSelection = selectedSubtitles.isNotEmpty() && tracks.isNotEmpty()

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            Icons.Rounded.Subtitles,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "Subtitles",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(6.dp),
        ) {
            Text(
                text = availabilityText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }

    val triggerBorderColor by animateColorAsState(
        targetValue = if (hasSelection) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        animationSpec = tween(180),
        label = "subTriggerBorder",
    )
    val triggerContainerColor by animateColorAsState(
        targetValue = if (hasSelection) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        animationSpec = tween(180),
        label = "subTriggerBg",
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(width = if (hasSelection) 1.5.dp else 1.dp, color = triggerBorderColor),
        color = triggerContainerColor,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (tracks.isNotEmpty()) {
                    Modifier.clickable { showPickerSheet = true }
                } else {
                    Modifier
                },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = selectedTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (hasSelection) FontWeight.SemiBold else FontWeight.Normal,
                color = if (tracks.isNotEmpty() && hasSelection) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasSelection) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = "${selectedSubtitles.size} selected",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            if (tracks.isNotEmpty()) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Choose subtitles",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    AnimatedVisibility(
        visible = workflowMode == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES && tracks.isNotEmpty(),
        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
        exit = fadeOut(tween(140)) + shrinkVertically(tween(180)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SubtitleDelivery.entries.forEach { delOption ->
                    val needsAddon = delOption != SubtitleDelivery.SEPARATE && !ffmpegSupportsEmbed
                    FilterChip(
                        selected = delivery == delOption,
                        enabled = !needsAddon,
                        onClick = { onDeliverySelected(delOption) },
                        label = { Text(delOption.label, maxLines = 1, softWrap = false) },
                    )
                }
            }
            if (!ffmpegSupportsEmbed) {
                Text(
                    text = if (ffmpegInstalled) {
                        "Update FFmpeg Addon in Settings to enable MP4 subtitle embedding. Separate .srt works without it."
                    } else {
                        "Separate .srt works without FFmpeg. Install optional FFmpeg Addon in Settings to embed tracks in MP4."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showPickerSheet && tracks.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var searchQuery by remember { mutableStateOf("") }
        var typeFilter by remember { mutableStateOf<Boolean?>(null) }
        val hasManual = remember(tracks) { tracks.any { !it.isAuto } }
        val hasAuto = remember(tracks) { tracks.any { it.isAuto } }
        val baseFiltered = remember(tracks, searchQuery) {
            ZarditParser.filterSubtitleTracks(tracks, searchQuery)
        }
        val filtered = remember(baseFiltered, typeFilter) {
            when (typeFilter) {
                null -> baseFiltered
                false -> baseFiltered.filter { !it.isAuto }
                true -> baseFiltered.filter { it.isAuto }
            }
        }

        ModalBottomSheet(
            onDismissRequest = { showPickerSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            dragHandle = {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Select subtitles",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "$availabilityText · ${selectedSubtitles.size} selected",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onSelectAll),
                    ) {
                        Text(
                            text = "All",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = if (selectedSubtitles.isNotEmpty()) 0.7f else 0.35f),
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = selectedSubtitles.isNotEmpty(), onClick = onClear),
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedSubtitles.isNotEmpty()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                if (hasManual && hasAuto) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = typeFilter == null,
                            onClick = { typeFilter = null },
                            label = { Text("All (${tracks.size})", maxLines = 1) },
                        )
                        FilterChip(
                            selected = typeFilter == false,
                            onClick = { typeFilter = if (typeFilter == false) null else false },
                            label = { Text("Manual", maxLines = 1) },
                        )
                        FilterChip(
                            selected = typeFilter == true,
                            onClick = { typeFilter = if (typeFilter == true) null else true },
                            label = { Text("Auto", maxLines = 1) },
                        )
                    }
                }

                if (tracks.size > 6) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search language or code…") },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear search",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            text = "No matching subtitles",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                        )
                    }
                    filtered.forEach { track ->
                        val isSelected = selectedSubtitles.any {
                            it.lang.equals(track.lang, ignoreCase = true) && it.isAuto == track.isAuto
                        }
                        SubtitleOptionRow(
                            selected = isSelected,
                            label = track.label,
                            langCode = track.lang,
                            isAuto = track.isAuto,
                            formatExt = track.formatExt,
                            onClick = { onToggleTrack(track.lang, track.isAuto) },
                        )
                    }
                }

                Button(
                    onClick = { showPickerSheet = false },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (selectedSubtitles.isEmpty()) {
                            "Done"
                        } else {
                            "Done · ${selectedSubtitles.size} selected"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubtitleOptionRow(
    selected: Boolean,
    label: String,
    langCode: String,
    isAuto: Boolean,
    formatExt: String,
    onClick: () -> Unit,
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        },
        animationSpec = tween(160),
        label = "subRowBorder",
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.background.copy(alpha = 0.45f)
        },
        animationSpec = tween(160),
        label = "subRowBg",
    )
    val badgeText = if (isAuto) "Auto" else "Manual"

    Surface(
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(width = if (selected) 1.5.dp else 1.dp, color = borderColor),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(6.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$langCode · .$formatExt",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                color = if (!isAuto) {
                    MaterialTheme.colorScheme.primaryContainer
                } else if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (!isAuto || selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun SkeletonPreviewCard() {
    val transition = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.42f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    val blockColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(blockColor),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .height(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(blockColor),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(13.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(blockColor),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(blockColor),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveTransferHomeDetails(
    title: String,
    progressPercent: Float,
    statusLine: String,
    isPaused: Boolean,
    onPauseOrResume: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isPaused) "Paused" else "Downloading",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            if (progressPercent > 0f) {
                Text(
                    text = "${progressPercent.toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (progressPercent > 0f) {
            LinearProgressIndicator(
                progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
        }
        if (statusLine.isNotBlank()) {
            Text(
                text = statusLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onPauseOrResume,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(if (isPaused) "Resume" else "Pause", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onCancel,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Cancel", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private data class LightboxSlide(
    val imageUrl: String?,
    val title: String,
    val badge: String,
    val selectionIndex: Int?,
)

@Composable
private fun MediaLightboxDialog(
    preview: io.github.cptmaverick_22.zardit.downloader.MediaPreview,
    initialIndex: Int,
    selectedImageIndices: Set<Int>,
    onToggleImage: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val slides = remember(preview) {
        when {
            preview.carouselItems.isNotEmpty() -> preview.carouselItems.map { item ->
                LightboxSlide(
                    imageUrl = item.thumbnailUrl ?: item.imageUrl ?: preview.thumbnailUrl,
                    title = item.title,
                    badge = if (item.isImage) "PHOTO" else "VIDEO",
                    selectionIndex = item.index,
                )
            }
            preview.imageUrls.isNotEmpty() -> preview.imageUrls.mapIndexed { idx, img ->
                LightboxSlide(
                    imageUrl = img,
                    title = preview.title,
                    badge = "PHOTO",
                    selectionIndex = if (preview.imageUrls.size > 1) idx else null,
                )
            }
            else -> listOf(
                LightboxSlide(
                    imageUrl = preview.thumbnailUrl,
                    title = preview.title,
                    badge = preview.platform,
                    selectionIndex = null,
                ),
            )
        }
    }
    if (slides.isEmpty()) return
    val clampedStart = initialIndex.coerceIn(0, slides.lastIndex)
    val pagerState = rememberPagerState(initialPage = clampedStart, pageCount = { slides.size })

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val slide = slides[page]
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.25f
                                    }
                                },
                            )
                        }
                        .pointerInput(page) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = nextScale
                                offset = if (nextScale > 1.01f) {
                                    Offset(offset.x + pan.x, offset.y + pan.y)
                                } else {
                                    Offset.Zero
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!slide.imageUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = slide.imageUrl,
                            contentDescription = slide.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 64.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            }

            // Top overlay bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val activeSlide = slides[pagerState.currentPage]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = activeSlide.badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (slides.size > 1) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${slides.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close preview", tint = Color.White)
                }
            }

            // Bottom overlay bar (title + selection switch for multi-item posts)
            val activeSlide = slides[pagerState.currentPage]
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSlide.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Double-tap or pinch to zoom",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.7f),
                        )
                    }
                    activeSlide.selectionIndex?.let { selIdx ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Include",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                            Switch(
                                checked = selIdx in selectedImageIndices,
                                onCheckedChange = { onToggleImage(selIdx) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipRangeSection(
    startText: String,
    endText: String,
    durationSeconds: Int?,
    validRange: ClipRange?,
    errorText: String?,
    onStartChanged: (String) -> Unit,
    onEndChanged: (String) -> Unit,
    onSliderChanged: (Int, Int) -> Unit,
    onClear: () -> Unit,
) {
    val hasInput = startText.isNotBlank() || endText.isNotBlank()
    val dur = durationSeconds?.takeIf { it > 1 }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Clip range (optional)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            val summaryText = when {
                errorText != null -> "Invalid range"
                validRange != null -> "Clip: ${validRange.durationLabel}"
                else -> "Full length"
            }
            Surface(
                color = when {
                    errorText != null -> MaterialTheme.colorScheme.errorContainer
                    validRange != null -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        errorText != null -> MaterialTheme.colorScheme.onErrorContainer
                        validRange != null -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            if (hasInput) {
                TextButton(
                    onClick = onClear,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("Clear", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        if (dur != null) {
            val activeStart = (validRange?.startSeconds ?: 0).coerceIn(0, dur - 1)
            val activeEnd = (validRange?.endSeconds ?: dur).coerceIn(activeStart + 1, dur)
            RangeSlider(
                value = activeStart.toFloat()..activeEnd.toFloat(),
                onValueChange = { range ->
                    val s = range.start.toInt().coerceIn(0, dur - 1)
                    val e = range.endInclusive.toInt().coerceIn(s + 1, dur)
                    onSliderChanged(s, e)
                },
                valueRange = 0f..dur.toFloat(),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (dur >= 10) {
                    SuggestionChip(
                        onClick = { onSliderChanged(0, minOf(30, dur)) },
                        label = { Text(if (dur < 30) "First ${dur}s" else "First 30s") },
                    )
                }
                if (dur >= 65) {
                    SuggestionChip(
                        onClick = { onSliderChanged(0, 60) },
                        label = { Text("First 1m") },
                    )
                }
                if (dur > 35) {
                    SuggestionChip(
                        onClick = { onSliderChanged((dur - 30).coerceAtLeast(0), dur) },
                        label = { Text("Last 30s") },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = startText,
                onValueChange = onStartChanged,
                label = { Text("Start") },
                placeholder = { Text("00:00") },
                singleLine = true,
                isError = errorText != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = endText,
                onValueChange = onEndChanged,
                label = { Text("End") },
                placeholder = { Text("01:30") },
                singleLine = true,
                isError = errorText != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            )
        }

        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(
                text = if (validRange != null) {
                    "Range ${validRange.startLabel} → ${validRange.endLabel} · Aligns to nearest keyframe without re-encoding"
                } else {
                    "MM:SS or HH:MM:SS · Leave blank for full download"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
