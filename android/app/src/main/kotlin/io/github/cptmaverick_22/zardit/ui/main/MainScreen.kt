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
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.cptmaverick_22.zardit.data.HistoryItem
import io.github.cptmaverick_22.zardit.downloader.AppTab
import io.github.cptmaverick_22.zardit.downloader.DownloadState
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotion
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotionEasing
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens

@Composable
fun MainScreen(
    viewModel: MainScreenViewModel,
) {
    val c = ZarditThemeTokens.colors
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

    val pageTitle = when (ui.activeTab) {
        AppTab.DOWNLOADER -> "Zardit"
        AppTab.HISTORY -> "History"
        AppTab.SETTINGS -> "Settings"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-bleed HazeSource wrapping background + scrolling content
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(c.bg),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp),
            ) {
                // Single-row 52dp Top App Bar (no subtitle tagline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = pageTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            color = c.text,
                            maxLines = 1,
                        )
                        if (initResult == null && ui.activeTab == AppTab.DOWNLOADER) {
                            CircularProgressIndicator(
                                color = c.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (ui.incognitoMode) {
                            Surface(
                                shape = CircleShape,
                                color = c.surface,
                                border = BorderStroke(1.dp, c.border),
                            ) {
                                Text(
                                    text = "Incognito",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val anyAccountConnected = ui.isInstagramConnected || ui.isFacebookConnected
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(c.surface)
                                .clickable { showAccountsSheet = true }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "Instagram and Facebook access",
                                tint = if (anyAccountConnected) c.success else c.text,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "IG/FB",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (anyAccountConnected) c.success else c.text,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        val hasAppUpdate = ui.appUpdateInfo?.available == true
                        Surface(
                            shape = CircleShape,
                            color = c.surface,
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .clickable { showUpdatesSheet = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (ui.isUpdatingYtDlp || ui.isCheckingAppUpdate || ui.isDownloadingApk) {
                                    CircularProgressIndicator(
                                        color = c.accent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(13.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Open Zardit Updates",
                                        tint = c.text,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = "Updates",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.text,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (hasAppUpdate) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(c.accent),
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = ui.showAppUpdateBanner && ui.appUpdateInfo?.available == true,
                    enter = expandVertically(animationSpec = ZarditMotion.DockSpringSize) +
                        fadeIn(tween(ZarditMotion.CARD_REVEAL_MS, easing = ZarditMotionEasing)),
                    exit = shrinkVertically(animationSpec = ZarditMotion.DockSpringSize) +
                        fadeOut(tween(160, easing = ZarditMotionEasing)),
                ) {
                    ui.appUpdateInfo?.let { info ->
                        Surface(
                            color = c.accentSoft,
                            border = BorderStroke(1.dp, c.accentBorder),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = c.accent,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = if (info.sameTagHotfix) {
                                        "Updated build ready for Zardit ${info.tagName}"
                                    } else {
                                        "Zardit ${info.tagName} is available"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.text,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showUpdatesSheet = true }) {
                                    Text("Update", color = c.accent, style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(onClick = { viewModel.dismissAppUpdateBanner() }) {
                                    Text("Later", color = c.textSecondary, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = ui.updateBanner != null,
                    enter = expandVertically(animationSpec = ZarditMotion.DockSpringSize) +
                        fadeIn(tween(ZarditMotion.CARD_REVEAL_MS, easing = ZarditMotionEasing)),
                    exit = shrinkVertically(animationSpec = ZarditMotion.DockSpringSize) +
                        fadeOut(tween(160, easing = ZarditMotionEasing)),
                ) {
                    ui.updateBanner?.let { banner ->
                        Surface(
                            color = c.surface2,
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = banner,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.text,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!ui.isUpdatingYtDlp) {
                                    TextButton(onClick = { viewModel.dismissUpdateBanner() }) {
                                        Text("OK", color = c.accent, style = MaterialTheme.typography.labelMedium)
                                    }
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
                            (fadeIn(tween(ZarditMotion.TAB_FADE_MS, easing = ZarditMotionEasing)) +
                                scaleIn(
                                    initialScale = 0.985f,
                                    animationSpec = tween(ZarditMotion.TAB_FADE_MS, easing = ZarditMotionEasing),
                                ))
                                .togetherWith(
                                    fadeOut(tween(ZarditMotion.TAB_FADE_OUT_MS, easing = ZarditMotionEasing)) +
                                        scaleOut(
                                            targetScale = 0.985f,
                                            animationSpec = tween(ZarditMotion.TAB_FADE_OUT_MS, easing = ZarditMotionEasing),
                                        ),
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
                                onCancelFetch = viewModel::cancelFetch,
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
                                onApplyCarouselRange = { desiredIndices ->
                                    val currentIndices = ui.selectedImageIndices
                                    if (desiredIndices.isEmpty()) {
                                        viewModel.selectNoneImages()
                                    } else {
                                        val allIndices = ui.preview?.let { p ->
                                            if (p.carouselItems.isNotEmpty()) {
                                                p.carouselItems.map { it.index }.toSet()
                                            } else {
                                                p.imageUrls.indices.toSet()
                                            }
                                        } ?: desiredIndices
                                        if (desiredIndices == allIndices) {
                                            viewModel.selectAllImages()
                                        } else {
                                            (currentIndices - desiredIndices).forEach { viewModel.toggleImageIndex(it) }
                                            (desiredIndices - currentIndices).forEach { viewModel.toggleImageIndex(it) }
                                        }
                                    }
                                },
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
                                onOpenSettings = { viewModel.onTabSelected(AppTab.SETTINGS) },
                                onPickFolder = { folderPickerLauncher.launch(null) },
                                onResetFolder = { viewModel.resetFolder() },
                                onTriggerDownload = { triggerDownload() },
                                onOpenUrl = { launchUrl ->
                                    if (ZarditParser.isSafePublicUrl(launchUrl)) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(launchUrl)))
                                        }
                                    }
                                },
                                onOpenHistoryItem = { item -> openHistoryMedia(context, item) },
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
                                    )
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
                                onOpen = { item -> openHistoryMedia(context, item) },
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
                                onQuickDownloadEnabledChanged = viewModel::setQuickDownloadEnabled,
                                onQuickDownloadAskBeforeChanged = viewModel::setQuickDownloadAskBefore,
                                onQuickDownloadModeSelected = viewModel::setQuickDownloadMode,
                                onQuickDownloadVideoHeightSelected = viewModel::setQuickDownloadVideoHeight,
                                onQuickDownloadAudioIdSelected = viewModel::setQuickDownloadAudioId,
                                onQuickDownloadImageFormatSelected = viewModel::setQuickDownloadImageFormat,
                                onQuickDownloadSubtitlesChanged = viewModel::setQuickDownloadSubtitles,
                                onQuickDownloadSaveThumbnailChanged = viewModel::setQuickDownloadSaveThumbnail,
                                onIncognitoModeChanged = viewModel::setIncognitoMode,
                                onCropAudioArtworkChanged = viewModel::setCropAudioArtwork,
                                onRateLimitMbpsSelected = viewModel::setRateLimitMbps,
                                onForceIpv4Changed = viewModel::setForceIpv4,
                                onRestrictFilenamesChanged = viewModel::setRestrictFilenames,
                                onSponsorBlockModeSelected = viewModel::setSponsorBlockMode,
                                onEmbedChaptersChanged = viewModel::setEmbedChapters,
                                onOrganizeSubfoldersChanged = viewModel::setOrganizeSubfolders,
                                onThemeModeSelected = viewModel::onThemeModeSelected,
                                onAccentColorSelected = viewModel::onAccentColorSelected,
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
            onTabSelected = { target ->
                dockMinimized = false
                viewModel.onTabSelected(target)
            },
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
        AccountsBottomSheet(
            isInstagramConnected = ui.isInstagramConnected,
            isFacebookConnected = ui.isFacebookConnected,
            onConnectInstagram = { showAccountsSheet = false; showIgLogin = true },
            onDisconnectInstagram = { showAccountsSheet = false; showIgDisconnect = true },
            onConnectFacebook = { showAccountsSheet = false; showFbLogin = true },
            onDisconnectFacebook = { showAccountsSheet = false; showFbDisconnect = true },
            onDismiss = { showAccountsSheet = false },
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
            containerColor = c.surface,
            title = { Text("Disconnect Instagram?", color = c.text) },
            text = {
                Text(
                    "This will permanently wipe your locally encrypted Instagram session and cookies from this device.",
                    color = c.textSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showIgDisconnect = false
                        viewModel.disconnectInstagram()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = Color.White),
                ) { Text("Disconnect") }
            },
            dismissButton = {
                TextButton(onClick = { showIgDisconnect = false }) { Text("Cancel", color = c.textSecondary) }
            },
        )
    }

    if (showFbDisconnect) {
        AlertDialog(
            onDismissRequest = { showFbDisconnect = false },
            containerColor = c.surface,
            title = { Text("Disconnect Facebook?", color = c.text) },
            text = {
                Text(
                    "This will permanently wipe your locally encrypted Facebook session and cookies from this device.",
                    color = c.textSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFbDisconnect = false
                        viewModel.disconnectFacebook()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = Color.White),
                ) { Text("Disconnect") }
            },
            dismissButton = {
                TextButton(onClick = { showFbDisconnect = false }) { Text("Cancel", color = c.textSecondary) }
            },
        )
    }

    pendingDeleteItem?.let { item ->
        ClearHistoryBottomSheet(
            title = "Remove download?",
            message = "Remove \"${item.title}\" from History only, or also delete the saved file from your phone?",
            hasSavedFiles = item.contentUri != null,
            onHistoryOnly = {
                viewModel.removeHistoryItem(item, deleteFile = false)
                pendingDeleteItem = null
            },
            onDeleteFilesToo = {
                viewModel.removeHistoryItem(item, deleteFile = true)
                pendingDeleteItem = null
            },
            onDismiss = { pendingDeleteItem = null },
        )
    }

    if (showClearAllConfirm) {
        val hasSavedFiles = ui.history.any { it.contentUri != null }
        ClearHistoryBottomSheet(
            title = "Clear download history?",
            message = if (hasSavedFiles) {
                "Choose whether to remove only the ${ui.history.size} list entries or delete saved media files from storage as well."
            } else {
                "Remove all ${ui.history.size} item(s) from History?"
            },
            hasSavedFiles = hasSavedFiles,
            onHistoryOnly = {
                showClearAllConfirm = false
                viewModel.clearHistory(deleteFiles = false)
            },
            onDeleteFilesToo = {
                showClearAllConfirm = false
                viewModel.clearHistory(deleteFiles = true)
            },
            onDismiss = { showClearAllConfirm = false },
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
            checkUpdatesEveryLaunch = ui.checkUpdatesEveryLaunch,
            onDismiss = { showUpdatesSheet = false },
            onCheckApp = { viewModel.checkAppUpdateNow() },
            onInstallApp = { viewModel.downloadAndInstallAppUpdate() },
            onUpdateYtDlp = {
                showUpdatesSheet = false
                viewModel.updateYtDlp()
            },
            onAutoCheckUpdatesChanged = { viewModel.setAutoCheckUpdates(it) },
            onCheckUpdatesEveryLaunchChanged = { viewModel.setCheckUpdatesEveryLaunch(it) },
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
            containerColor = c.surface,
            title = { Text("Allow App Installs", color = c.text) },
            text = {
                Text(
                    "The update APK passed SHA-256 verification. Allow Zardit to install packages in Android settings so the update can launch automatically when you return.",
                    color = c.textSecondary,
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
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                ) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissInstallPermissionPrompt() }) {
                    Text("Later", color = c.textSecondary)
                }
            },
        )
    }
}
