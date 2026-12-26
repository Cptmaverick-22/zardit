package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import io.github.cptmaverick_22.zardit.downloader.AppTab
import io.github.cptmaverick_22.zardit.downloader.DockStyle
import io.github.cptmaverick_22.zardit.downloader.DownloadState
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotion
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotionEasing
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens
import io.github.cptmaverick_22.zardit.ui.theme.monoTabular
import io.github.cptmaverick_22.zardit.ui.theme.tabular

private data class DockVisuals(
    val solidContainerColor: Color,
    val solidBorderColor: Color,
    val rimBrush: Brush,
    val innerSheen: Brush?,
    val activePillColor: Color,
    val activeContentColor: Color,
    val inactiveContentColor: Color,
    val hazeStyle: HazeStyle?,
    val shadowElevation: Dp,
)

@Composable
private fun dockVisuals(style: DockStyle): DockVisuals {
    val c = ZarditThemeTokens.colors
    val isDark = c.isDark
    return when (style) {
        DockStyle.SOLID -> DockVisuals(
            solidContainerColor = if (isDark) Color(0xFF171A22) else Color.White,
            solidBorderColor = c.borderStrong,
            rimBrush = Brush.verticalGradient(listOf(c.borderStrong, c.borderStrong)),
            innerSheen = null,
            activePillColor = c.activePill,
            activeContentColor = c.text,
            inactiveContentColor = c.textTertiary,
            hazeStyle = null,
            shadowElevation = if (isDark) 12.dp else 8.dp,
        )
        DockStyle.FROSTED -> DockVisuals(
            solidContainerColor = Color.Transparent,
            solidBorderColor = Color.Transparent,
            rimBrush = Brush.verticalGradient(listOf(c.borderStrong, c.borderStrong)),
            innerSheen = null,
            activePillColor = c.activePill,
            activeContentColor = c.text,
            inactiveContentColor = c.textTertiary,
            hazeStyle = HazeStyle(
                backgroundColor = c.bg,
                tints = if (isDark) {
                    listOf(HazeTint(Color(0xFF14171F).copy(alpha = 0.84f)))
                } else {
                    listOf(HazeTint(Color.White.copy(alpha = 0.88f)))
                },
                blurRadius = 18.dp,
                noiseFactor = 0.03f,
                fallbackTint = HazeTint(
                    if (isDark) Color(0xFF14171F).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.94f),
                ),
            ),
            shadowElevation = if (isDark) 14.dp else 10.dp,
        )
        DockStyle.LIQUID_GLASS -> DockVisuals(
            solidContainerColor = Color.Transparent,
            solidBorderColor = Color.Transparent,
            rimBrush = Brush.verticalGradient(
                0.0f to if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF0F172A).copy(alpha = 0.10f),
                1.0f to if (isDark) Color.White.copy(alpha = 0.08f) else Color(0xFF0F172A).copy(alpha = 0.12f),
            ),
            innerSheen = Brush.verticalGradient(
                if (isDark) {
                    listOf(
                        Color(0xFF1E222E).copy(alpha = 0.72f),
                        Color(0xFF10121A).copy(alpha = 0.80f),
                    )
                } else {
                    listOf(
                        Color.White.copy(alpha = 0.78f),
                        Color(0xFFF4F6FA).copy(alpha = 0.86f),
                    )
                },
            ),
            activePillColor = c.activePill,
            activeContentColor = c.text,
            inactiveContentColor = c.textTertiary,
            hazeStyle = HazeStyle(
                backgroundColor = c.bg,
                tints = if (isDark) {
                    listOf(HazeTint(Color(0xFF10121A).copy(alpha = 0.35f)))
                } else {
                    listOf(HazeTint(Color.White.copy(alpha = 0.35f)))
                },
                blurRadius = 26.dp,
                noiseFactor = 0f,
                fallbackTint = HazeTint(
                    if (isDark) Color(0xFF161923).copy(alpha = 0.90f) else Color.White.copy(alpha = 0.92f),
                ),
            ),
            shadowElevation = if (isDark) 16.dp else 10.dp,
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
            Box(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    } else {
        Box(
            modifier = modifier
                .shadow(
                    elevation = visuals.shadowElevation,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.35f),
                    spotColor = Color.Black.copy(alpha = 0.45f),
                )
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
internal fun FloatingBottomDock(
    activeTab: AppTab,
    downloadState: DownloadState,
    activeThumbnailUrl: String?,
    dockCollapsed: Boolean,
    dockStyle: DockStyle,
    hazeState: HazeState,
    onTabSelected: (AppTab) -> Unit,
    onToggleCollapse: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZarditThemeTokens.colors
    val isActiveTransfer = downloadState is DownloadState.Running || downloadState is DownloadState.Paused
    val isPaused = downloadState is DownloadState.Paused
    val transferTitle = when (downloadState) {
        is DownloadState.Running -> downloadState.title
        is DownloadState.Paused -> downloadState.title
        else -> ""
    }.ifBlank { "Zardit Download" }
    val transferPct = when (downloadState) {
        is DownloadState.Running -> downloadState.progressPercent
        is DownloadState.Paused -> downloadState.progressPercent
        else -> 0f
    }.coerceIn(0f, 100f)
    val smoothProgress by animateFloatAsState(
        targetValue = (transferPct / 100f).coerceIn(0.04f, 1f),
        animationSpec = tween(220, easing = ZarditMotionEasing),
        label = "dockProgress",
    )
    val transferSubtitle = when (downloadState) {
        is DownloadState.Running -> downloadState.statusLine
        is DownloadState.Paused -> "Paused · ${transferPct.toInt()}%"
        else -> ""
    }

    val shape = if (isActiveTransfer && !dockCollapsed) {
        RoundedCornerShape(28.dp)
    } else {
        CircleShape
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        DockSurface(
            style = dockStyle,
            shape = shape,
            hazeState = hazeState,
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = tween(
                        durationMillis = ZarditMotion.DOCK_MORPH_MS,
                        easing = ZarditMotionEasing,
                    ),
                ),
        ) {
            if (isActiveTransfer && dockCollapsed) {
                // Single unified collapsed pill during active transfer (never stacks two bars).
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(c.activePill)
                            .clickable(onClick = onToggleCollapse),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = "Expand navigation tabs",
                            tint = c.text,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onToggleCollapse),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TransferThumb(
                            thumbnailUrl = activeThumbnailUrl,
                            title = transferTitle,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = transferTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${transferPct.toInt()}%",
                                    style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 11.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.accent,
                                    maxLines = 1,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(c.surface3),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(smoothProgress)
                                        .clip(CircleShape)
                                        .background(c.accent),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c.activePill)
                            .clickable { if (isPaused) onResumeDownload() else onPauseDownload() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (isPaused) "Resume download" else "Pause download",
                            tint = c.text,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onCancelDownload),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cancel download",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                // Single unified dock container — embeds active transfer strip at the top when downloading.
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (isActiveTransfer) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TransferThumb(
                                    thumbnailUrl = activeThumbnailUrl,
                                    title = transferTitle,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(9.dp)),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = transferTitle,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${transferPct.toInt()}%",
                                            style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 11.sp),
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.accent,
                                            maxLines = 1,
                                        )
                                    }
                                    Text(
                                        text = transferSubtitle,
                                        style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 11.sp),
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(c.activePill)
                                            .clickable { if (isPaused) onResumeDownload() else onPauseDownload() },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                            contentDescription = if (isPaused) "Resume download" else "Pause download",
                                            tint = c.text,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable(onClick = onCancelDownload),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Cancel download",
                                            tint = c.textSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable(onClick = onToggleCollapse),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Collapse transfer pill",
                                            tint = c.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            // Razor-thin 2dp progress edge
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(c.border),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(smoothProgress)
                                        .background(c.accent),
                                )
                            }
                        }
                    }

                    // Primary 3-tab navigation bar (56dp) with smooth sliding pill indicator
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(4.dp),
                    ) {
                        val tabs = AppTab.entries
                        val slotWidth = maxWidth / tabs.size
                        val activeIndex = tabs.indexOf(activeTab).coerceAtLeast(0)
                        val indicatorOffset by animateDpAsState(
                            targetValue = slotWidth * activeIndex,
                            animationSpec = tween(250, easing = ZarditMotionEasing),
                            label = "dockIndicatorOffset",
                        )
                        Box(
                            modifier = Modifier
                                .offset(x = indicatorOffset)
                                .width(slotWidth)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(c.activePill),
                        )
                        Row(modifier = Modifier.fillMaxSize()) {
                            tabs.forEach { tab ->
                                val selected = activeTab == tab
                                val icon = when (tab) {
                                    AppTab.DOWNLOADER -> Icons.Rounded.Home
                                    AppTab.HISTORY -> Icons.Rounded.History
                                    AppTab.SETTINGS -> Icons.Rounded.Settings
                                }
                                val iconColor by animateColorAsState(
                                    targetValue = if (selected) c.accent else c.textTertiary,
                                    animationSpec = tween(160, easing = ZarditMotionEasing),
                                    label = "dockIconTint",
                                )
                                val labelColor by animateColorAsState(
                                    targetValue = if (selected) c.text else c.textTertiary,
                                    animationSpec = tween(160, easing = ZarditMotionEasing),
                                    label = "dockLabelTint",
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .clickable { onTabSelected(tab) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = tab.label,
                                        tint = iconColor,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = labelColor,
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

@Composable
private fun TransferThumb(
    thumbnailUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val c = ZarditThemeTokens.colors
    if (!thumbnailUrl.isNullOrBlank()) {
        AsyncImage(
            model = thumbnailUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(c.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
