package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.cptmaverick_22.zardit.data.HistoryItem
import io.github.cptmaverick_22.zardit.downloader.AudioOption
import io.github.cptmaverick_22.zardit.downloader.ClipRange
import io.github.cptmaverick_22.zardit.downloader.DownloadMode
import io.github.cptmaverick_22.zardit.downloader.DownloadState
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.MediaPreview
import io.github.cptmaverick_22.zardit.downloader.SubtitleDelivery
import io.github.cptmaverick_22.zardit.downloader.SubtitleSelection
import io.github.cptmaverick_22.zardit.downloader.SubtitleTrack
import io.github.cptmaverick_22.zardit.downloader.SubtitleWorkflowMode
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotion
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotionEasing
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens
import io.github.cptmaverick_22.zardit.ui.theme.monoTabular
import io.github.cptmaverick_22.zardit.ui.theme.tabular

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
internal fun HomeTab(
    ui: MainUiState,
    downloadState: DownloadState,
    onUrlChanged: (String) -> Unit,
    onPasteAndFetch: () -> Unit,
    onFetch: () -> Unit,
    onCancelFetch: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onToggleImage: (Int) -> Unit,
    onSelectAllImages: () -> Unit,
    onSelectNoneImages: () -> Unit,
    onSelectOnlyCarouselPhotos: () -> Unit,
    onSelectOnlyCarouselVideos: () -> Unit,
    onApplyCarouselRange: (Set<Int>) -> Unit,
    onTogglePlaylist: (Int) -> Unit,
    onSelectAllPlaylist: () -> Unit,
    onSelectNonePlaylist: () -> Unit,
    onPlaylistRangeChanged: (String) -> Unit,
    onDownloadModeSelected: (DownloadMode) -> Unit,
    onVideoHeightSelected: (Int) -> Unit,
    onAudioOptionSelected: (AudioOption) -> Unit,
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
    onOpenSettings: () -> Unit,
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
    val c = ZarditThemeTokens.colors
    val detectedPlatform = remember(ui.url) {
        if (ui.url.isBlank()) null else ZarditParser.detectPlatformName(ui.url)
    }
    var lightboxInitialIndex by remember(ui.preview?.mediaId) { mutableStateOf<Int?>(null) }
    val urlFocusRequester = remember { FocusRequester() }

    val isRunning = downloadState is DownloadState.Running
    val isPaused = downloadState is DownloadState.Paused
    val isJustCompleted = downloadState is DownloadState.Completed

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Passive Clipboard Quick-Detect Banner
        AnimatedVisibility(
            visible = !ui.isFetching && ui.preview == null &&
                ui.clipboardSuggestionUrl != null && ui.clipboardSuggestionPlatform != null,
            enter = fadeIn(tween(ZarditMotion.CARD_REVEAL_MS, easing = ZarditMotionEasing)) + expandVertically(),
            exit = fadeOut(tween(160)) + shrinkVertically(),
        ) {
            val plat = ui.clipboardSuggestionPlatform.orEmpty()
            val clipUrl = ui.clipboardSuggestionUrl.orEmpty()
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = c.surface,
                border = BorderStroke(1.dp, c.accentBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PlatformLogo(platform = plat, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$plat link copied",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.text,
                            maxLines = 1,
                        )
                        Text(
                            text = clipUrl.removePrefix("https://").removePrefix("http://"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accent)
                            .clickable(onClick = onAcceptClipboardSuggestion)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "Fetch",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.onAccent,
                            maxLines = 1,
                        )
                    }
                    IconButton(
                        onClick = onDismissClipboardSuggestion,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss clipboard link",
                            tint = c.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Clean Unified URL Composer Card
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Media link",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        color = c.text,
                    )
                    if (detectedPlatform != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PlatformLogo(platform = detectedPlatform, modifier = Modifier.size(14.dp))
                            Text(
                                text = detectedPlatform,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                fontWeight = FontWeight.Medium,
                                color = c.textSecondary,
                            )
                        }
                    } else {
                        Text(
                            text = "YT · IG · FB · X · Threads",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                            color = c.textTertiary,
                        )
                    }
                }

                // Single-line rounded input box
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surface2)
                        .border(
                            width = 1.dp,
                            color = if (ui.fetchError != null) c.error else c.border,
                            shape = RoundedCornerShape(16.dp),
                        )
                        .padding(start = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = c.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (ui.url.isEmpty()) {
                            Text(
                                text = "Paste video, reel, or post URL…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = ui.url,
                            onValueChange = onUrlChanged,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = { if (ui.url.isNotBlank() && !ui.isFetching) onFetch() },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(urlFocusRequester),
                        )
                    }
                    if (ui.url.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { onUrlChanged("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear link",
                                tint = c.textTertiary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                ui.fetchError?.let { error ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = c.error,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(15.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.error,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.surface2)
                                    .clickable(onClick = onCopyDiagnostics)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "Copy diagnostics",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.text,
                                )
                            }
                        }
                    }
                }

                // Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (ui.isFetching) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                color = c.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = ui.fetchStatusText?.ifBlank { null } ?: "Fetching info…",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .clickable(onClick = onCancelFetch)
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.accent)
                                .clickable(onClick = onPasteAndFetch),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                tint = c.onAccent,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Paste & Fetch",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.onAccent,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .clickable(onClick = onFetch)
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Fetch",
                                style = MaterialTheme.typography.labelLarge,
                                color = c.text,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Spacer(Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = c.text,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        // LOADING SKELETON (Exact-geometry shimmer sweep)
        if (ui.isFetching && ui.preview == null) {
            SkeletonPreviewCard()
        }

        // IDLE STATE — Quick Browse + Explore Workflows + Recent Downloads
        if (ui.preview == null && !ui.isFetching) {
            // 5-col Quick Browse grid
            Surface(
                color = c.surface,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = "Quick browse",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            color = c.text,
                        )
                        Text(
                            text = "Open app to copy link",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                            color = c.textTertiary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QUICK_PLATFORMS.forEach { platform ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(68.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(c.surface2)
                                    .clickable { onOpenUrl(platform.launchUrl) }
                                    .padding(horizontal = 2.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                            ) {
                                PlatformLogo(platform = platform.name, modifier = Modifier.size(24.dp))
                                Text(
                                    text = platform.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Compact Explore Workflows (non-mock informational capability card — approved Q5)
            Surface(
                color = c.surface,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Explore workflows",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        color = c.text,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .clickable { urlFocusRequester.requestFocus() }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Video + Subtitles",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
                                color = c.text,
                                maxLines = 1,
                            )
                            Text(
                                text = "MP4, clip trim & .srt",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .clickable { urlFocusRequester.requestFocus() }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Mixed Carousel",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
                                color = c.text,
                                maxLines = 1,
                            )
                            Text(
                                text = "Photos, videos & ranges",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Recent Downloads Strip (top 2 inside one hairline-divided card)
            if (ui.history.isNotEmpty()) {
                val recent = remember(ui.history) { ui.history.take(2) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Recent downloads",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                            color = c.text,
                        )
                        Text(
                            text = "See all",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onViewAllHistory)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Surface(
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            recent.forEachIndexed { idx, item ->
                                if (idx > 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(c.border),
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenHistoryItem(item) }
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HistoryThumbnailBox(
                                        item = item,
                                        modifier = Modifier
                                            .width(64.dp)
                                            .height(48.dp),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val sizeSuffix = item.fileSizeBytes?.let { " · ${ZarditEngine.formatFileSize(it)}" }.orEmpty()
                                        Text(
                                            text = "${item.platform.substringBefore(" · ")} · ${item.qualityLabel}$sizeSuffix",
                                            style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 12.5.sp),
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = c.textTertiary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // FETCHED MEDIA PREVIEW & OPTIONS
        ui.preview?.let { preview ->
            val isImageOnly = preview.videoOptions.isEmpty() && preview.imageUrls.isNotEmpty()
            val carouselCount = if (preview.carouselItems.isNotEmpty()) preview.carouselItems.size else preview.imageUrls.size
            val platformTitle = remember(preview.platform) {
                preview.platform.split("·").joinToString(" · ") { seg ->
                    seg.trim().lowercase().replaceFirstChar { it.uppercase() }
                }
            }
            val cleanPlatLogo = remember(preview.url, preview.platform) {
                ZarditParser.detectPlatformName(preview.url).ifBlank { preview.platform.substringBefore(" · ") }
            }

            // 16:9 Preview Hero Card
            Surface(
                color = c.surface,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(c.surface2)
                            .clickable(
                                enabled = preview.thumbnailUrl != null ||
                                    preview.carouselItems.isNotEmpty() ||
                                    preview.imageUrls.isNotEmpty(),
                            ) { lightboxInitialIndex = 0 },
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
                            Icon(
                                imageVector = if (isImageOnly) Icons.Rounded.Image else Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                tint = c.textTertiary,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        // Bottom gradient scrim for readable metadata
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.55f to Color.Black.copy(alpha = 0.08f),
                                        1.0f to Color.Black.copy(alpha = 0.72f),
                                    ),
                                ),
                        )
                        // Expand lightbox icon
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInFull,
                                contentDescription = "Open media preview",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        // Bottom-left platform label
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 12.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PlatformLogo(platform = cleanPlatLogo, modifier = Modifier.size(15.dp))
                            Text(
                                text = platformTitle,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.95f),
                            )
                        }
                        // Bottom-right duration / slides pill
                        val badgeText = when {
                            carouselCount > 1 -> "$carouselCount slides"
                            preview.durationText.isNotBlank() && preview.durationText != "Unknown" -> preview.durationText
                            else -> ""
                        }
                        if (badgeText.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 12.dp, bottom = 10.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = preview.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = c.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val metaLine = buildString {
                            if (preview.author.isNotBlank()) append(preview.author)
                            if (preview.chapterCount > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${preview.chapterCount} ${if (preview.chapterCount == 1) "chapter" else "chapters"}")
                            }
                        }
                        if (metaLine.isNotEmpty()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Playlist selector card
            if (preview.isPlaylist && preview.playlistEntries.isNotEmpty()) {
                PlaylistSelectorCard(
                    preview = preview,
                    ui = ui,
                    onTogglePlaylist = onTogglePlaylist,
                    onSelectAllPlaylist = onSelectAllPlaylist,
                    onSelectNonePlaylist = onSelectNonePlaylist,
                    onPlaylistRangeChanged = onPlaylistRangeChanged,
                )
            }

            // Format options card
            val modeTabs = remember(preview) {
                buildList {
                    if (preview.hasMixedMedia) {
                        add(DownloadMode.MIXED to "Video & Photos")
                    } else if (preview.videoOptions.isNotEmpty()) {
                        add(DownloadMode.VIDEO to "Video")
                    }
                    if (preview.audioOptions.isNotEmpty()) {
                        add(DownloadMode.AUDIO to "Audio")
                    }
                    if ((!preview.hasMixedMedia && preview.imageUrls.isNotEmpty()) ||
                        (preview.isPlaylist && preview.playlistEntries.any { !it.thumbnailUrl.isNullOrBlank() })
                    ) {
                        add(DownloadMode.IMAGE to "Image")
                    }
                }
            }

            val isSingleVideo = !preview.isPlaylist && preview.carouselItems.isEmpty()

            Surface(
                color = c.surface,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Single-row segmented control (Video / Audio / Image or Video & Photos / Audio)
                    if (modeTabs.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            modeTabs.forEach { (mode, label) ->
                                val active = ui.downloadMode == mode
                                val icon = when (mode) {
                                    DownloadMode.MIXED -> Icons.Rounded.Layers
                                    DownloadMode.VIDEO -> Icons.Rounded.VideoLibrary
                                    DownloadMode.AUDIO -> Icons.Rounded.Audiotrack
                                    DownloadMode.IMAGE -> Icons.Rounded.Image
                                }
                                val tabBg by animateColorAsState(
                                    targetValue = if (active) c.surface else Color.Transparent,
                                    animationSpec = tween(180, easing = ZarditMotionEasing),
                                    label = "modeTabBg",
                                )
                                val tabBorderColor by animateColorAsState(
                                    targetValue = if (active) c.border else Color.Transparent,
                                    animationSpec = tween(180, easing = ZarditMotionEasing),
                                    label = "modeTabBorder",
                                )
                                val tabIconTint by animateColorAsState(
                                    targetValue = if (active) c.accent else c.textSecondary,
                                    animationSpec = tween(180, easing = ZarditMotionEasing),
                                    label = "modeTabIcon",
                                )
                                val tabTextTint by animateColorAsState(
                                    targetValue = if (active) c.text else c.textSecondary,
                                    animationSpec = tween(180, easing = ZarditMotionEasing),
                                    label = "modeTabText",
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = tabBg,
                                    border = if (active) BorderStroke(1.dp, tabBorderColor) else null,
                                    shadowElevation = 0.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onDownloadModeSelected(mode) },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 6.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = tabIconTint,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = tabTextTint,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Carousel selector inside format card for mixed/multi-item posts
                    if (carouselCount > 1 && ui.downloadMode != DownloadMode.AUDIO) {
                        CarouselSelectorSection(
                            preview = preview,
                            selectedIndices = ui.selectedImageIndices,
                            restoredNote = ui.restoredSelectionNote,
                            onToggleItem = onToggleImage,
                            onSelectAll = onSelectAllImages,
                            onSelectNone = onSelectNoneImages,
                            onSelectPhotos = onSelectOnlyCarouselPhotos,
                            onSelectVideos = onSelectOnlyCarouselVideos,
                            onApplyRange = onApplyCarouselRange,
                            onOpenLightbox = { lightboxInitialIndex = it },
                        )
                    }

                    AnimatedContent(
                        targetState = ui.downloadMode,
                        transitionSpec = {
                            (fadeIn(tween(200, easing = ZarditMotionEasing)) +
                                scaleIn(
                                    initialScale = 0.985f,
                                    animationSpec = tween(200, easing = ZarditMotionEasing),
                                ))
                                .togetherWith(
                                    fadeOut(tween(140, easing = ZarditMotionEasing)) +
                                        scaleOut(
                                            targetScale = 0.985f,
                                            animationSpec = tween(140, easing = ZarditMotionEasing),
                                        ),
                                )
                        },
                        label = "downloadModePanel",
                    ) { activeMode ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            when (activeMode) {
                                DownloadMode.MIXED -> {
                                    MixedFormatDropdowns(
                                        preview = preview,
                                        selectedVideoHeight = ui.selectedVideoHeight,
                                        selectedImageFormat = ui.selectedImageFormat,
                                        onVideoHeightSelected = onVideoHeightSelected,
                                        onImageFormatSelected = onImageFormatSelected,
                                    )
                                }

                                DownloadMode.VIDEO -> {
                                    // Single-row 3-column Subtitle Mode bar (fixes wrapped chip!)
                                    if (isSingleVideo && preview.subtitleTracks.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(c.surface2)
                                                    .padding(4.dp),
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                val modeLabels = listOf(
                                                    SubtitleWorkflowMode.VIDEO_ONLY to "Video only",
                                                    SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES to "Video + subs",
                                                    SubtitleWorkflowMode.SUBTITLES_ONLY to "Subs only",
                                                )
                                                modeLabels.forEach { (wfMode, shortLabel) ->
                                                    val active = ui.subtitleWorkflowMode == wfMode
                                                    val subBg by animateColorAsState(
                                                        targetValue = if (active) c.accentSoft else Color.Transparent,
                                                        animationSpec = tween(180, easing = ZarditMotionEasing),
                                                        label = "subWfBg",
                                                    )
                                                    val subText by animateColorAsState(
                                                        targetValue = if (active) c.accent else c.textSecondary,
                                                        animationSpec = tween(180, easing = ZarditMotionEasing),
                                                        label = "subWfText",
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(34.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(subBg)
                                                            .clickable { onSubtitleWorkflowModeSelected(wfMode) },
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            text = shortLabel,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = subText,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    }
                                                }
                                            }

                                            if (ui.subtitleWorkflowMode == SubtitleWorkflowMode.VIDEO_ONLY) {
                                                Text(
                                                    text = "${preview.subtitleTracks.size} tracks available (manual & auto)",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                                    color = c.textTertiary,
                                                    modifier = Modifier.padding(horizontal = 4.dp),
                                                )
                                            } else {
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

                                    // Hairline-divided Video Quality List (zero nested bordered radio cards!)
                                    if (!isSingleVideo || ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(c.surface2),
                                        ) {
                                            preview.videoOptions.forEachIndexed { idx, opt ->
                                                if (idx > 0) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(1.dp)
                                                            .background(c.border),
                                                    )
                                                }
                                                HairlineFormatRow(
                                                    selected = ui.selectedVideoHeight == opt.height,
                                                    title = opt.label,
                                                    tag = opt.badge,
                                                    subtitle = opt.codecHint,
                                                    trailingSize = ZarditEngine.formatFileSize(opt.approxSizeBytes),
                                                    isMonoTitle = true,
                                                    onClick = { onVideoHeightSelected(opt.height) },
                                                )
                                            }
                                        }
                                    }
                                }

                                DownloadMode.AUDIO -> {
                                    if (!ui.ffmpegInstalled) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(c.accentSoft)
                                                .border(1.dp, c.accentBorder, RoundedCornerShape(16.dp))
                                                .clickable(onClick = onOpenSettings)
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Install FFmpeg Addon for MP3",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = c.text,
                                                )
                                                Text(
                                                    text = "Original M4A works without the ~5.0 MB addon.",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = c.textSecondary,
                                                )
                                            }
                                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                                        }
                                    }

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(c.surface2),
                                    ) {
                                        preview.audioOptions.forEachIndexed { idx, opt ->
                                            if (idx > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(1.dp)
                                                        .background(c.border),
                                                )
                                            }
                                            val locked = opt.requiresFfmpeg && !ui.ffmpegInstalled
                                            HairlineFormatRow(
                                                selected = ui.selectedAudioId == opt.id,
                                                title = opt.label,
                                                tag = "",
                                                subtitle = if (locked) "Requires FFmpeg Addon" else opt.subtitle,
                                                trailingSize = ZarditEngine.formatFileSize(opt.approxSizeBytes),
                                                dimmed = locked,
                                                onClick = { onAudioOptionSelected(opt) },
                                            )
                                        }
                                    }
                                }

                                DownloadMode.IMAGE -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = "Save image in original resolution or convert format.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.textSecondary,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            ImageFormat.entries.forEach { fmt ->
                                                val active = ui.selectedImageFormat == fmt
                                                val fmtBg by animateColorAsState(
                                                    targetValue = if (active) c.accent else c.surface2,
                                                    animationSpec = tween(180, easing = ZarditMotionEasing),
                                                    label = "imgFmtBg",
                                                )
                                                val fmtText by animateColorAsState(
                                                    targetValue = if (active) c.onAccent else c.text,
                                                    animationSpec = tween(180, easing = ZarditMotionEasing),
                                                    label = "imgFmtText",
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(40.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(fmtBg)
                                                        .clickable { onImageFormatSelected(fmt) },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = fmt.label,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = fmtText,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Dedicated Clip Range Card
            val showClipRange = isSingleVideo &&
                (ui.downloadMode == DownloadMode.AUDIO ||
                    (ui.downloadMode == DownloadMode.VIDEO && ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY))
            if (showClipRange) {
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
                ClipRangeCard(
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

        // Save Destination + Primary Download Action / Emerald Completed Card
        if (ui.preview != null || downloadState !is DownloadState.Idle) {
            Surface(
                color = c.surface,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Save to ${ui.folderDisplayName}",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            fontWeight = FontWeight.Medium,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (ui.hasCustomFolder) {
                            Text(
                                text = "Default",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                color = c.textSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isRunning && !isPaused, onClick = onResetFolder)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!isRunning && !isPaused) c.accent else c.textTertiary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !isRunning && !isPaused, onClick = onPickFolder)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    if (!isJustCompleted && !isRunning && !isPaused) {
                        ui.existingDownloadPath?.let { existing ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = c.success,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Already saved: $existing",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.success,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    when (val state = downloadState) {
                        is DownloadState.Running, is DownloadState.Paused -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(c.accent.copy(alpha = 0.45f)),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (isPaused) "Paused…" else "Downloading…",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = c.onAccent,
                                )
                            }
                        }

                        is DownloadState.Completed -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(c.success.copy(alpha = 0.10f))
                                        .border(1.dp, c.success.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = c.success,
                                        modifier = Modifier
                                            .padding(top = 1.dp)
                                            .size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = if (state.alreadyExisted) "Already downloaded" else "Saved",
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.success,
                                        )
                                        Text(
                                            text = state.fileName.ifBlank { state.savedLocation },
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                            color = c.success.copy(alpha = 0.88f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                val subNames = state.subtitleFileNames.ifEmpty {
                                    listOfNotNull(state.subtitleFileName?.takeIf { it.isNotBlank() })
                                }
                                if (subNames.isNotEmpty()) {
                                    Text(
                                        text = "Subtitles: ${subNames.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textSecondary,
                                    )
                                }
                                if (state.embeddedSubtitleLabels.isNotEmpty()) {
                                    Text(
                                        text = "Embedded in MP4: ${state.embeddedSubtitleLabels.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textSecondary,
                                    )
                                }
                                val subErrors = state.subtitleErrors.ifEmpty {
                                    listOfNotNull(state.subtitleError?.takeIf { it.isNotBlank() })
                                }
                                subErrors.forEach { subErr ->
                                    Text(
                                        text = "Subtitles failed: $subErr",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.error,
                                    )
                                }
                                state.contentUri?.let { uriStr ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(c.accent)
                                                .clickable { onOpenCompleted(uriStr, state.fileName) },
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(7.dp))
                                            Text("Open", style = MaterialTheme.typography.labelLarge, color = c.onAccent)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(c.surface2)
                                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                                .clickable { onShareCompleted(uriStr) },
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Share, contentDescription = null, tint = c.text, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(7.dp))
                                            Text("Share", style = MaterialTheme.typography.labelLarge, color = c.text)
                                        }
                                    }
                                }
                            }
                        }

                        is DownloadState.Failed -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.error,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.surface2)
                                        .clickable(onClick = onCopyDiagnostics)
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text("Copy diagnostics", style = MaterialTheme.typography.labelMedium, color = c.text)
                                }
                            }
                        }

                        DownloadState.Cancelled -> {
                            Text(
                                text = "Download cancelled.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                            )
                        }

                        DownloadState.Idle -> Unit
                    }

                    if (!isRunning && !isPaused && ui.preview != null && !isJustCompleted) {
                        val preview = ui.preview
                        val alreadyDownloaded = ui.existingDownloadPath != null
                        val playlistEmpty = preview.isPlaylist && ui.selectedPlaylistIndices.isEmpty()
                        val carouselEmpty = (preview.carouselItems.size > 1 ||
                            (ui.downloadMode == DownloadMode.IMAGE && preview.imageUrls.size > 1)) &&
                            ui.selectedImageIndices.isEmpty()
                        val audioNoVideos = preview.carouselItems.isNotEmpty() &&
                            ui.downloadMode == DownloadMode.AUDIO &&
                            preview.carouselItems.none { it.index in ui.selectedImageIndices && !it.isImage }
                        val subsMissingSelection = ui.downloadMode == DownloadMode.VIDEO &&
                            !preview.isPlaylist &&
                            preview.carouselItems.isEmpty() &&
                            ui.subtitleWorkflowMode != SubtitleWorkflowMode.VIDEO_ONLY &&
                            ui.selectedSubtitles.isEmpty()
                        val clipInvalid = !preview.isPlaylist &&
                            preview.carouselItems.isEmpty() &&
                            (ui.downloadMode == DownloadMode.AUDIO ||
                                (ui.downloadMode == DownloadMode.VIDEO && ui.subtitleWorkflowMode != SubtitleWorkflowMode.SUBTITLES_ONLY)) &&
                            ui.clipValidationError != null
                        val selectedAudioOpt = preview.audioOptions.find { it.id == ui.selectedAudioId }
                        val audioNeedsFfmpeg = ui.downloadMode == DownloadMode.AUDIO &&
                            selectedAudioOpt?.requiresFfmpeg == true && !ui.ffmpegInstalled
                        val enabled = !alreadyDownloaded && !playlistEmpty && !carouselEmpty &&
                            !audioNoVideos && !subsMissingSelection && !clipInvalid && !audioNeedsFfmpeg

                        val ctaLabel = remember(preview, ui, alreadyDownloaded) {
                            when {
                                alreadyDownloaded -> "Already Downloaded"
                                preview.isPlaylist -> {
                                    val n = ui.selectedPlaylistIndices.size
                                    if (n == 0) "Select items" else "Download $n item${if (n == 1) "" else "s"}"
                                }
                                preview.carouselItems.size > 1 ||
                                    (ui.downloadMode == DownloadMode.IMAGE && preview.imageUrls.size > 1) -> {
                                    val n = ui.selectedImageIndices.size
                                    if (n == 0) "Select items" else "Download $n item${if (n == 1) "" else "s"}"
                                }
                                ui.downloadMode == DownloadMode.IMAGE -> "Save thumbnail · ${ui.selectedImageFormat.label}"
                                ui.downloadMode == DownloadMode.AUDIO -> {
                                    val lbl = selectedAudioOpt?.label ?: "M4A"
                                    val clip = ui.validClipRange
                                    if (clip != null) "Save clip · ${clip.durationLabel}" else "Download · $lbl"
                                }
                                ui.subtitleWorkflowMode == SubtitleWorkflowMode.SUBTITLES_ONLY -> {
                                    val n = ui.selectedSubtitles.size
                                    if (n == 0) "Choose subtitles" else "Download $n .srt"
                                }
                                else -> {
                                    val res = preview.videoOptions.find { it.height == ui.selectedVideoHeight }?.label ?: "MP4"
                                    val clip = ui.validClipRange
                                    if (clip != null) "Save clip · ${clip.durationLabel} ($res)" else "Download · $res MP4"
                                }
                            }
                        }

                        Button(
                            onClick = onTriggerDownload,
                            enabled = enabled,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.accent,
                                contentColor = c.onAccent,
                                disabledContainerColor = c.accent.copy(alpha = 0.40f),
                                disabledContentColor = c.onAccent.copy(alpha = 0.72f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = if (alreadyDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = ctaLabel,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(if (isRunning || isPaused) 164.dp else 108.dp),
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

@Composable
private fun HairlineFormatRow(
    selected: Boolean,
    title: String,
    tag: String,
    subtitle: String,
    trailingSize: String,
    isMonoTitle: Boolean = false,
    dimmed: Boolean = false,
    onClick: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    val rowBg by animateColorAsState(
        targetValue = if (selected) c.accentSoft else Color.Transparent,
        animationSpec = tween(180, easing = ZarditMotionEasing),
        label = "formatRowBg",
    )
    val radioColor by animateColorAsState(
        targetValue = if (selected) c.accent else c.textTertiary,
        animationSpec = tween(180, easing = ZarditMotionEasing),
        label = "formatRadioColor",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .background(rowBg)
            .clickable(onClick = onClick)
            .alpha(if (dimmed) 0.58f else 1f)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Minimal 18dp circular ring radio
        Box(
            modifier = Modifier
                .size(18.dp)
                .border(
                    width = 2.dp,
                    color = radioColor,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(c.accent),
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = if (isMonoTitle) {
                        MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold).tabular()
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (tag.isNotEmpty()) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) c.accent else c.textSecondary,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (trailingSize.isNotEmpty()) {
            Text(
                text = trailingSize,
                style = MaterialTheme.typography.labelMedium.monoTabular(),
                color = if (selected) c.text else c.textSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CarouselSelectorSection(
    preview: MediaPreview,
    selectedIndices: Set<Int>,
    restoredNote: String?,
    onToggleItem: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onSelectPhotos: () -> Unit,
    onSelectVideos: () -> Unit,
    onApplyRange: (Set<Int>) -> Unit,
    onOpenLightbox: (Int) -> Unit,
) {
    val c = ZarditThemeTokens.colors
    val itemsCount = if (preview.carouselItems.isNotEmpty()) preview.carouselItems.size else preview.imageUrls.size
    val syncedText = remember(selectedIndices, itemsCount) {
        val oneBased = if (preview.carouselItems.isNotEmpty()) {
            preview.carouselItems
                .filter { it.index in selectedIndices }
                .map { it.index + 1 }
        } else {
            selectedIndices.map { it + 1 }
        }.sorted()
        formatOneBasedRange(oneBased)
    }
    var rangeDraft by remember(preview.mediaId) { mutableStateOf<String?>(null) }
    var rangeError by remember(preview.mediaId) { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!restoredNote.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = c.accent, modifier = Modifier.size(14.dp))
                Text(
                    text = restoredNote,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                    color = c.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Quick filters (single row)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("All" to onSelectAll).let { base ->
                val buttons = if (preview.hasMixedMedia) {
                    base + listOf("Photos" to onSelectPhotos, "Videos" to onSelectVideos, "None" to onSelectNone)
                } else {
                    base + listOf("None" to onSelectNone)
                }
                buttons.forEach { (label, action) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface2)
                            .clickable(onClick = { rangeDraft = null; rangeError = null; action() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1)
                    }
                }
            }
        }

        // UI-local synced range input backed by existing toggle/select callbacks (approved Q6)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Range selection",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                    color = c.textSecondary,
                )
                Text(
                    text = "${selectedIndices.size} of $itemsCount selected",
                    style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 12.5.sp),
                    color = c.textSecondary,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surface2)
                    .border(1.dp, if (rangeError != null) c.error else c.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                val displayVal = rangeDraft ?: syncedText
                if (displayVal.isEmpty()) {
                    Text(
                        text = "e.g. 1-3, 5",
                        style = MaterialTheme.typography.bodySmall.monoTabular(),
                        color = c.textTertiary,
                    )
                }
                BasicTextField(
                    value = displayVal,
                    onValueChange = { raw ->
                        rangeDraft = raw
                        val trimmed = raw.trim()
                        if (trimmed.isEmpty()) {
                            rangeError = null
                            onApplyRange(emptySet())
                        } else {
                            val parsed = ZarditParser.parseStrictRangeSelection(trimmed, itemsCount)
                            if (parsed == null) {
                                rangeError = "Use values between 1 and $itemsCount (e.g. 1-3, 5)"
                            } else {
                                rangeError = null
                                val mapped = if (preview.carouselItems.isNotEmpty()) {
                                    parsed.mapNotNull { oneBased ->
                                        preview.carouselItems.getOrNull(oneBased - 1)?.index
                                    }.toSet()
                                } else {
                                    parsed.map { it - 1 }.toSet()
                                }
                                onApplyRange(mapped)
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.monoTabular().copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            rangeError?.let { err ->
                Text(err, style = MaterialTheme.typography.labelSmall, color = c.error)
            }
        }

        // Hairline-divided slide rows
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(c.surface2),
        ) {
            if (preview.carouselItems.isNotEmpty()) {
                preview.carouselItems.forEachIndexed { pos, item ->
                    if (pos > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                    val selected = item.index in selectedIndices
                    CarouselSlideRow(
                        index = pos + 1,
                        title = item.title,
                        typeLabel = if (item.isImage) "Photo" else "Video",
                        thumbUrl = item.thumbnailUrl ?: item.imageUrl,
                        selected = selected,
                        onToggle = { rangeDraft = null; onToggleItem(item.index) },
                        onPreview = { onOpenLightbox(pos) },
                    )
                }
            } else {
                preview.imageUrls.forEachIndexed { idx, imgUrl ->
                    if (idx > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                    CarouselSlideRow(
                        index = idx + 1,
                        title = "Photo ${idx + 1}",
                        typeLabel = "Photo",
                        thumbUrl = imgUrl,
                        selected = idx in selectedIndices,
                        onToggle = { rangeDraft = null; onToggleItem(idx) },
                        onPreview = { onOpenLightbox(idx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CarouselSlideRow(
    index: Int,
    title: String,
    typeLabel: String,
    thumbUrl: String?,
    selected: Boolean,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) c.accentSoft else Color.Transparent)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) c.accent else Color.Transparent)
                .border(
                    width = 2.dp,
                    color = if (selected) c.accent else c.textTertiary,
                    shape = RoundedCornerShape(6.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
            }
        }
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(c.surface3)
                .clickable(onClick = onPreview),
            contentAlignment = Alignment.Center,
        ) {
            if (!thumbUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = if (typeLabel == "Photo") Icons.Rounded.Image else Icons.Rounded.VideoLibrary,
                    contentDescription = null,
                    tint = c.textTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "$index. $title",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = c.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MixedFormatDropdowns(
    preview: MediaPreview,
    selectedVideoHeight: Int?,
    selectedImageFormat: ImageFormat,
    onVideoHeightSelected: (Int) -> Unit,
    onImageFormatSelected: (ImageFormat) -> Unit,
) {
    val c = ZarditThemeTokens.colors
    var videoExpanded by remember { mutableStateOf(false) }
    var imageExpanded by remember { mutableStateOf(false) }
    val selectedVideoLabel = preview.videoOptions.find { it.height == selectedVideoHeight }?.let { "${it.label} MP4" } ?: "Original MP4"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Video quality", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = c.textSecondary)
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .clickable { videoExpanded = true }
                        .padding(start = 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(selectedVideoLabel, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(
                    expanded = videoExpanded,
                    onDismissRequest = { videoExpanded = false },
                    containerColor = c.surface,
                ) {
                    preview.videoOptions.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text("${opt.label} MP4", color = if (opt.height == selectedVideoHeight) c.accent else c.text) },
                            onClick = { videoExpanded = false; onVideoHeightSelected(opt.height) },
                        )
                    }
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Image format", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = c.textSecondary)
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .clickable { imageExpanded = true }
                        .padding(start = 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(selectedImageFormat.label, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(
                    expanded = imageExpanded,
                    onDismissRequest = { imageExpanded = false },
                    containerColor = c.surface,
                ) {
                    ImageFormat.entries.forEach { fmt ->
                        DropdownMenuItem(
                            text = { Text(fmt.label, color = if (fmt == selectedImageFormat) c.accent else c.text) },
                            onClick = { imageExpanded = false; onImageFormatSelected(fmt) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistSelectorCard(
    preview: MediaPreview,
    ui: MainUiState,
    onTogglePlaylist: (Int) -> Unit,
    onSelectAllPlaylist: () -> Unit,
    onSelectNonePlaylist: () -> Unit,
    onPlaylistRangeChanged: (String) -> Unit,
) {
    val c = ZarditThemeTokens.colors
    Surface(
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Playlist · ${ui.selectedPlaylistIndices.size}/${preview.playlistEntries.size}",
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    color = c.text,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.accentSoft)
                            .clickable(onClick = onSelectAllPlaylist)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) { Text("All", style = MaterialTheme.typography.labelMedium, color = c.accent) }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface2)
                            .clickable(onClick = onSelectNonePlaylist)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) { Text("None", style = MaterialTheme.typography.labelMedium, color = c.textSecondary) }
                }
            }
            ui.restoredSelectionNote?.let { note ->
                Text(note, style = MaterialTheme.typography.labelSmall, color = c.accent)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surface2)
                    .border(1.dp, if (ui.playlistRangeError != null) c.error else c.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (ui.playlistRangeText.isEmpty()) {
                    Text("Range (e.g. 1-3, 5)", style = MaterialTheme.typography.bodySmall.monoTabular(), color = c.textTertiary)
                }
                BasicTextField(
                    value = ui.playlistRangeText,
                    onValueChange = onPlaylistRangeChanged,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.monoTabular().copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ui.playlistRangeError?.let { err ->
                Text(err, style = MaterialTheme.typography.labelSmall, color = c.error)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.surface2)
                    .verticalScroll(rememberScrollState()),
            ) {
                preview.playlistEntries.forEachIndexed { idx, entry ->
                    if (idx > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                    val checked = entry.index in ui.selectedPlaylistIndices
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (checked) c.accentSoft else Color.Transparent)
                            .clickable { onTogglePlaylist(entry.index) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (checked) c.accent else Color.Transparent)
                                .border(1.8.dp, if (checked) c.accent else c.textTertiary, RoundedCornerShape(5.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (checked) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                        Text(
                            text = "${entry.index}. ${entry.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (entry.durationText.isNotEmpty()) {
                            Text(
                                text = entry.durationText,
                                style = MaterialTheme.typography.labelSmall.monoTabular(),
                                color = c.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubtitlePickerSection(
    tracks: List<SubtitleTrack>,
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
    val c = ZarditThemeTokens.colors
    var showPickerSheet by remember { mutableStateOf(false) }
    val manualCount = remember(tracks) { tracks.count { !it.isAuto } }
    val autoCount = remember(tracks) { tracks.count { it.isAuto } }
    val availabilityText = remember(tracks) { ZarditParser.subtitleAvailabilitySummary(tracks) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.surface2)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = tracks.isNotEmpty()) { showPickerSheet = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Subtitles,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (selectedSubtitles.isEmpty()) {
                        "Choose subtitle tracks…"
                    } else {
                        "${selectedSubtitles.size} track${if (selectedSubtitles.size == 1) "" else "s"} selected"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$manualCount manual · $autoCount auto",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = c.textSecondary,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
        }

        if (workflowMode == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val options = listOf(
                        SubtitleDelivery.SEPARATE to ".srt file",
                        SubtitleDelivery.EMBED to "Embed",
                        SubtitleDelivery.BOTH to "Both",
                    )
                    options.forEach { (delOpt, label) ->
                        val active = delivery == delOpt
                        val needsAddon = delOpt != SubtitleDelivery.SEPARATE && !ffmpegSupportsEmbed
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) c.accent else Color.Transparent)
                                .alpha(if (needsAddon) 0.45f else 1f)
                                .clickable(enabled = !needsAddon) { onDeliverySelected(delOpt) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) c.onAccent else c.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                if (!ffmpegSupportsEmbed) {
                    Text(
                        text = if (ffmpegInstalled) {
                            "Update FFmpeg Addon in Settings to embed tracks in MP4."
                        } else {
                            "Separate .srt works without FFmpeg. Install addon to embed."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = c.textTertiary,
                    )
                }
            }
        }
    }

    if (showPickerSheet && tracks.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var searchQuery by remember { mutableStateOf("") }
        var typeFilter by remember { mutableStateOf<Boolean?>(null) }
        val baseFiltered = remember(tracks, searchQuery) { ZarditParser.filterSubtitleTracks(tracks, searchQuery) }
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
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
            containerColor = c.surface,
            contentColor = c.text,
            scrimColor = c.scrim,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 8.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(c.borderStrong),
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Select subtitles", style = MaterialTheme.typography.titleLarge, color = c.text)
                        Text(
                            text = "$availabilityText · ${selectedSubtitles.size} selected",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = c.textSecondary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSoft)
                            .clickable(onClick = onSelectAll)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) { Text("All", style = MaterialTheme.typography.labelMedium, color = c.accent) }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface2)
                            .clickable(enabled = selectedSubtitles.isNotEmpty(), onClick = onClear)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            "Clear",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selectedSubtitles.isNotEmpty()) c.textSecondary else c.textTertiary,
                        )
                    }
                }

                if (manualCount > 0 && autoCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface2)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        listOf(null to "All (${tracks.size})", false to "Manual", true to "Auto").forEach { (valOpt, lbl) ->
                            val active = typeFilter == valOpt
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (active) c.surface else Color.Transparent)
                                    .clickable { typeFilter = valOpt },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(lbl, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp), color = if (active) c.text else c.textSecondary)
                            }
                        }
                    }
                }

                if (tracks.size > 6) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface2)
                            .border(1.dp, c.border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(16.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text("Filter language…", style = MaterialTheme.typography.bodySmall, color = c.textTertiary)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = c.text),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear",
                                tint = c.textTertiary,
                                modifier = Modifier.size(16.dp).clickable { searchQuery = "" },
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 340.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surface2)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            text = "No subtitle tracks match \"$searchQuery\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary,
                            modifier = Modifier.padding(20.dp),
                        )
                    } else {
                        filtered.forEachIndexed { idx, track ->
                            if (idx > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                            val isSelected = selectedSubtitles.any {
                                it.lang.equals(track.lang, ignoreCase = true) && it.isAuto == track.isAuto
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelected) c.accentSoft else Color.Transparent)
                                    .clickable { onToggleTrack(track.lang, track.isAuto) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSelected) c.accent else Color.Transparent)
                                        .border(2.dp, if (isSelected) c.accent else c.textTertiary, RoundedCornerShape(6.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(track.label, style = MaterialTheme.typography.titleSmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${track.lang}.${track.formatExt}", style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 12.sp), color = c.textSecondary)
                                }
                                Text(
                                    text = if (track.isAuto) "Auto" else "Manual",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (track.isAuto) c.textTertiary else c.accent,
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = { showPickerSheet = false },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(
                        text = if (selectedSubtitles.isEmpty()) "Done" else "Done · ${selectedSubtitles.size} selected",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipRangeCard(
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
    val c = ZarditThemeTokens.colors
    val hasInput = startText.isNotBlank() || endText.isNotBlank()
    val dur = durationSeconds?.takeIf { it > 1 }

    Surface(
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                    Text("Clip range", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text("Optional", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp), color = c.textTertiary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when {
                            errorText != null -> "Invalid"
                            validRange != null -> "Clip · ${validRange.durationLabel}"
                            else -> "Full length"
                        },
                        style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            errorText != null -> c.error
                            validRange != null -> c.accent
                            else -> c.textSecondary
                        },
                    )
                    if (hasInput) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c.surface2)
                                .clickable(onClick = onClear),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reset clip range", tint = c.textSecondary, modifier = Modifier.size(15.dp))
                        }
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
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = c.accent,
                        inactiveTrackColor = c.surface3,
                    ),
                    startThumb = {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .shadow(4.dp, CircleShape)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(3.dp, c.accent, CircleShape),
                        )
                    },
                    endThumb = {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .shadow(4.dp, CircleShape)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(3.dp, c.accent, CircleShape),
                        )
                    },
                    track = { sliderState ->
                        SliderDefaults.Track(
                            rangeSliderState = sliderState,
                            drawStopIndicator = null,
                            thumbTrackGapSize = 0.dp,
                            colors = SliderDefaults.colors(
                                activeTrackColor = c.accent,
                                inactiveTrackColor = c.surface3,
                            ),
                            modifier = Modifier.height(6.dp),
                        )
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val presets = listOf(
                        Triple("First 30s", 0, minOf(30, dur)),
                        Triple("First 1m", 0, minOf(60, dur)),
                        Triple("Last 30s", (dur - 30).coerceAtLeast(0), dur),
                    )
                    presets.forEach { (label, s, e) ->
                        val enabledPreset = e > s
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.surface2)
                                .alpha(if (enabledPreset) 1f else 0.4f)
                                .clickable(enabled = enabledPreset) { onSliderChanged(s, e) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ClipTimeInput(
                    label = "Start",
                    value = startText,
                    placeholder = "00:00",
                    isError = errorText != null,
                    onValueChange = onStartChanged,
                    modifier = Modifier.weight(1f),
                )
                ClipTimeInput(
                    label = "End",
                    value = endText,
                    placeholder = dur?.let { ZarditParser.formatClipTimestamp(it) } ?: "01:30",
                    isError = errorText != null,
                    onValueChange = onEndChanged,
                    modifier = Modifier.weight(1f),
                )
            }

            if (errorText != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.error, modifier = Modifier.size(14.dp))
                    Text(errorText, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp), color = c.error)
                }
            } else {
                Text(
                    text = "MM:SS or HH:MM:SS · Keyframe-aligned without re-encoding",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = c.textTertiary,
                )
            }
        }
    }
}

@Composable
private fun ClipTimeInput(
    label: String,
    value: String,
    placeholder: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZarditThemeTokens.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = c.textSecondary)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surface2)
                .border(1.dp, if (isError) c.error else c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium.monoTabular(), color = c.textTertiary)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.monoTabular().copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SkeletonPreviewCard() {
    val c = ZarditThemeTokens.colors
    val transition = rememberInfiniteTransition(label = "skeletonShimmer")
    val shift by transition.animateFloat(
        initialValue = -600f,
        targetValue = 1400f,
        animationSpec = infiniteRepeatable(
            animation = tween(ZarditMotion.SHIMMER_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(c.shimmerA, c.shimmerB, c.shimmerA),
        start = Offset(shift, 0f),
        end = Offset(shift + 500f, 0f),
    )

    Surface(
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(shimmerBrush),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth(0.82f).height(16.dp).clip(RoundedCornerShape(6.dp)).background(shimmerBrush))
                Box(Modifier.fillMaxWidth(0.44f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(shimmerBrush))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) {
                    Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(12.dp)).background(shimmerBrush))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(shimmerBrush))
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(shimmerBrush))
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
    preview: MediaPreview,
    initialIndex: Int,
    selectedImageIndices: Set<Int>,
    onToggleImage: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    val slides = remember(preview) {
        when {
            preview.carouselItems.isNotEmpty() -> preview.carouselItems.map { item ->
                LightboxSlide(
                    imageUrl = item.thumbnailUrl ?: item.imageUrl ?: preview.thumbnailUrl,
                    title = item.title,
                    badge = if (item.isImage) "Photo" else "Video",
                    selectionIndex = item.index,
                )
            }
            preview.imageUrls.isNotEmpty() -> preview.imageUrls.mapIndexed { idx, img ->
                LightboxSlide(
                    imageUrl = img,
                    title = preview.title,
                    badge = "Photo",
                    selectionIndex = if (preview.imageUrls.size > 1) idx else null,
                )
            }
            else -> listOf(
                LightboxSlide(
                    imageUrl = preview.thumbnailUrl,
                    title = preview.title,
                    badge = preview.platform.substringBefore(" · "),
                    selectionIndex = null,
                ),
            )
        }
    }
    if (slides.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, slides.lastIndex), pageCount = { slides.size })
    var pageZoomed by remember(pagerState.currentPage) { mutableFloatStateOf(1f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.96f))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            val activeSlide = slides[pagerState.currentPage]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${slides.size}",
                        style = MaterialTheme.typography.labelMedium.monoTabular(),
                        color = Color.White.copy(alpha = 0.72f),
                    )
                    Text(
                        text = activeSlide.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable { pageZoomed = if (pageZoomed > 1.05f) 1f else 2f },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (pageZoomed > 1.05f) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
                        contentDescription = if (pageZoomed > 1.05f) "Zoom out" else "Zoom in",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close lightbox", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                val slide = slides[page]
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }
                val effectiveScale = if (page == pagerState.currentPage && pageZoomed > 1.05f && scale <= 1.05f) pageZoomed else scale
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f || pageZoomed > 1.05f) {
                                        scale = 1f
                                        pageZoomed = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.25f
                                        pageZoomed = 2.25f
                                    }
                                },
                            )
                        }
                        .pointerInput(page) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = nextScale
                                pageZoomed = nextScale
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
                                .padding(horizontal = 12.dp)
                                .graphicsLayer {
                                    scaleX = effectiveScale
                                    scaleY = effectiveScale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                        )
                    } else {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(64.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = activeSlide.badge,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                activeSlide.selectionIndex?.let { selIdx ->
                    val isSelected = selIdx in selectedImageIndices
                    Row(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) c.accent else Color.White.copy(alpha = 0.14f))
                            .clickable { onToggleImage(selIdx) }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSelected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                        Text(
                            text = if (isSelected) "Selected" else "Select slide",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

private fun formatOneBasedRange(indices: List<Int>): String {
    if (indices.isEmpty()) return ""
    val sorted = indices.distinct().sorted()
    val ranges = mutableListOf<String>()
    var start = sorted[0]
    var prev = sorted[0]
    for (i in 1 until sorted.size) {
        val curr = sorted[i]
        if (curr == prev + 1) {
            prev = curr
        } else {
            ranges += if (start == prev) "$start" else "$start-$prev"
            start = curr
            prev = curr
        }
    }
    ranges += if (start == prev) "$start" else "$start-$prev"
    return ranges.joinToString(", ")
}
