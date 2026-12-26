package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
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
    val activePillBorder: Brush?,
    val activeLabelColor: Color,
    val activeIconColor: Color,
    val inactiveContentColor: Color,
    val hazeStyle: HazeStyle?,
    val shadowElevation: Dp,
)

@Composable
private fun dockVisuals(style: DockStyle): DockVisuals {
    val c = ZarditThemeTokens.colors
    val isDark = c.isDark
    val isLight = !isDark
    val frostedRimBrush = Brush.verticalGradient(
        0.0f to if (isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.22f),
        0.5f to if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.06f),
        1.0f to if (isLight) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.12f),
    )
    return when (style) {
        DockStyle.SOLID -> DockVisuals(
            solidContainerColor = if (isDark) Color(0xFF171A22) else Color.White,
            solidBorderColor = c.borderStrong,
            rimBrush = frostedRimBrush,
            innerSheen = null,
            activePillColor = c.activePill,
            activePillBorder = null,
            activeLabelColor = c.text,
            activeIconColor = c.accent,
            inactiveContentColor = c.textTertiary,
            hazeStyle = null,
            shadowElevation = if (isDark) 14.dp else 10.dp,
        )

        DockStyle.FROSTED -> DockVisuals(
            solidContainerColor = Color.Transparent,
            solidBorderColor = Color.Transparent,
            rimBrush = frostedRimBrush,
            innerSheen = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (isLight) 0.26f else 0.08f),
                    Color.White.copy(alpha = if (isLight) 0.06f else 0.02f),
                    Color.Transparent,
                ),
            ),
            activePillColor = if (isLight) {
                Color.Black.copy(alpha = 0.08f)
            } else {
                Color.White.copy(alpha = 0.13f)
            },
            activePillBorder = null,
            activeLabelColor = if (isLight) Color(0xFF0F172A) else Color.White,
            activeIconColor = c.accent,
            inactiveContentColor = if (isLight) Color(0xFF475569) else Color.White.copy(alpha = 0.66f),
            hazeStyle = HazeStyle(
                backgroundColor = c.bg,
                tints = if (isLight) {
                    listOf(HazeTint(Color(0xFFF3F5F9).copy(alpha = 0.48f)))
                } else {
                    listOf(
                        HazeTint(Color(0xFF12141A).copy(alpha = 0.40f)),
                        HazeTint(Color.White.copy(alpha = 0.04f)),
                    )
                },
                blurRadius = 34.dp,
                noiseFactor = 0.06f,
                fallbackTint = HazeTint(
                    if (isLight) {
                        Color(0xFFEDEFF5).copy(alpha = 0.90f)
                    } else {
                        Color(0xFF171A21).copy(alpha = 0.88f)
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
                    0.0f to Color.White.copy(alpha = 0.95f),
                    0.38f to Color.White.copy(alpha = 0.28f),
                    0.68f to Color.Black.copy(alpha = 0.06f),
                    1.0f to Color.White.copy(alpha = 0.65f),
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.66f),
                    0.36f to Color.White.copy(alpha = 0.10f),
                    0.66f to Color.White.copy(alpha = 0.07f),
                    1.0f to Color.White.copy(alpha = 0.34f),
                )
            },
            innerSheen = if (isLight) {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.40f),
                    0.28f to Color.White.copy(alpha = 0.10f),
                    0.74f to Color.Transparent,
                    1.0f to Color.White.copy(alpha = 0.18f),
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.18f),
                    0.26f to Color.White.copy(alpha = 0.03f),
                    0.72f to Color.Transparent,
                    1.0f to Color.White.copy(alpha = 0.05f),
                )
            },
            activePillColor = if (isLight) {
                Color.Black.copy(alpha = 0.07f)
            } else {
                Color.White.copy(alpha = 0.15f)
            },
            activePillBorder = if (isLight) {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.80f), Color.Black.copy(alpha = 0.08f)),
                )
            } else {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.08f)),
                )
            },
            activeLabelColor = if (isLight) Color(0xFF0F172A) else Color.White,
            activeIconColor = c.accent,
            inactiveContentColor = if (isLight) Color(0xFF475569) else Color.White.copy(alpha = 0.68f),
            hazeStyle = HazeStyle(
                backgroundColor = c.bg,
                tints = if (isLight) {
                    listOf(HazeTint(Color.White.copy(alpha = 0.24f)))
                } else {
                    listOf(
                        HazeTint(Color(0xFF0A0C10).copy(alpha = 0.16f)),
                        HazeTint(Color.White.copy(alpha = 0.03f)),
                    )
                },
                blurRadius = 22.dp,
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
        // Clip before hazeEffect and avoid shadow bleed so dynamic backdrop blur stays crisp.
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
internal fun FloatingBottomDock(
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
    val visuals = dockVisuals(dockStyle)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Upper floating transfer pill:
        // - Unscrolled: full width with inline Pause/Resume + Cancel above the 3-tab dock.
        // - Scrolled up: seamlessly splits into [Home] [Transfer Pill] [Close X].
        AnimatedVisibility(
            visible = isActiveTransfer,
            enter = slideInVertically(
                animationSpec = ZarditMotion.DockSpringOffset,
                initialOffsetY = { it / 2 },
            ) + expandVertically(
                animationSpec = ZarditMotion.DockSpringSize,
            ) + fadeIn(tween(ZarditMotion.DOCK_MORPH_MS, easing = ZarditMotionEasing)),
            exit = slideOutVertically(
                animationSpec = ZarditMotion.DockSpringOffset,
                targetOffsetY = { it / 2 },
            ) + shrinkVertically(
                animationSpec = ZarditMotion.DockSpringSize,
            ) + fadeOut(tween(180, easing = ZarditMotionEasing)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = ZarditMotion.DockSpringSize),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = dockMinimized,
                    enter = slideInHorizontally(
                        animationSpec = ZarditMotion.DockSpringOffset,
                        initialOffsetX = { -it },
                    ) + expandHorizontally(
                        animationSpec = ZarditMotion.DockSpringSize,
                        expandFrom = Alignment.Start,
                    ) + fadeIn(tween(220, easing = ZarditMotionEasing)),
                    exit = slideOutHorizontally(
                        animationSpec = ZarditMotion.DockSpringOffset,
                        targetOffsetX = { -it },
                    ) + shrinkHorizontally(
                        animationSpec = ZarditMotion.DockSpringSize,
                        shrinkTowards = Alignment.Start,
                    ) + fadeOut(tween(160, easing = ZarditMotionEasing)),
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
                    enter = slideInHorizontally(
                        animationSpec = ZarditMotion.DockSpringOffset,
                        initialOffsetX = { it },
                    ) + expandHorizontally(
                        animationSpec = ZarditMotion.DockSpringSize,
                        expandFrom = Alignment.End,
                    ) + fadeIn(tween(220, easing = ZarditMotionEasing)),
                    exit = slideOutHorizontally(
                        animationSpec = ZarditMotion.DockSpringOffset,
                        targetOffsetX = { it },
                    ) + shrinkHorizontally(
                        animationSpec = ZarditMotion.DockSpringSize,
                        shrinkTowards = Alignment.End,
                    ) + fadeOut(tween(160, easing = ZarditMotionEasing)),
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

        // Primary 3-tab bottom pill dock (slides smoothly down when scrolling up, returns on scroll down).
        AnimatedVisibility(
            visible = !dockMinimized,
            enter = slideInVertically(
                animationSpec = ZarditMotion.DockSpringOffset,
                initialOffsetY = { it },
            ) + expandVertically(
                animationSpec = ZarditMotion.DockSpringSize,
            ) + fadeIn(tween(220, easing = ZarditMotionEasing)),
            exit = slideOutVertically(
                animationSpec = ZarditMotion.DockSpringOffset,
                targetOffsetY = { it },
            ) + shrinkVertically(
                animationSpec = ZarditMotion.DockSpringSize,
            ) + fadeOut(tween(170, easing = ZarditMotionEasing)),
        ) {
            DockSurface(
                style = dockStyle,
                shape = RoundedCornerShape(32.dp),
                hazeState = hazeState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp),
                ) {
                    val tabs = AppTab.entries
                    val slotWidth = maxWidth / tabs.size
                    val activeIndex = tabs.indexOf(activeTab).coerceAtLeast(0)
                    val indicatorOffset by animateDpAsState(
                        targetValue = slotWidth * activeIndex,
                        animationSpec = ZarditMotion.DockIndicatorSpring,
                        label = "dockIndicatorOffset",
                    )
                    val pillShape = RoundedCornerShape(27.dp)

                    Box(
                        modifier = Modifier
                            .offset(x = indicatorOffset)
                            .width(slotWidth)
                            .fillMaxHeight()
                            .clip(pillShape)
                            .background(visuals.activePillColor)
                            .then(
                                if (visuals.activePillBorder != null) {
                                    Modifier.border(0.75.dp, visuals.activePillBorder, pillShape)
                                } else {
                                    Modifier
                                },
                            ),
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
                                targetValue = if (selected) visuals.activeIconColor else visuals.inactiveContentColor,
                                animationSpec = tween(200, easing = ZarditMotionEasing),
                                label = "dockIconTint",
                            )
                            val labelColor by animateColorAsState(
                                targetValue = if (selected) visuals.activeLabelColor else visuals.inactiveContentColor,
                                animationSpec = tween(200, easing = ZarditMotionEasing),
                                label = "dockLabelTint",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(pillShape)
                                    .clickable { onTabSelected(tab) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                            ) {
                                if (tab == AppTab.HISTORY && unseenHistoryCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge(
                                                containerColor = ZarditThemeTokens.colors.accent,
                                                contentColor = ZarditThemeTokens.colors.onAccent,
                                            ) {
                                                Text(
                                                    text = if (unseenHistoryCount > 99) "99+" else "$unseenHistoryCount",
                                                    style = MaterialTheme.typography.labelSmall.tabular().copy(
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                    ),
                                                )
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = tab.label,
                                            tint = iconColor,
                                            modifier = Modifier.size(21.dp),
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = tab.label,
                                        tint = iconColor,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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

@Composable
private fun DockCircleButton(
    icon: ImageVector,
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
            .size(60.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp)
                .clip(CircleShape)
                .background(if (selected) visuals.activePillColor else Color.Transparent)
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
                tint = if (selected) visuals.activeIconColor else visuals.inactiveContentColor,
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
    val c = ZarditThemeTokens.colors
    val visuals = dockVisuals(dockStyle)
    val isPausedState = downloadState is DownloadState.Paused
    val title = when (downloadState) {
        is DownloadState.Running -> downloadState.title
        is DownloadState.Paused -> downloadState.title
        else -> ""
    }.ifBlank { "Zardit Download" }
    val progress = when (downloadState) {
        is DownloadState.Running -> downloadState.progressPercent
        is DownloadState.Paused -> downloadState.progressPercent
        else -> 0f
    }.coerceIn(0f, 100f)
    val smoothProgress by animateFloatAsState(
        targetValue = (progress / 100f).coerceIn(0.03f, 1f),
        animationSpec = tween(240, easing = ZarditMotionEasing),
        label = "dockProgress",
    )
    val subtitle = when (downloadState) {
        is DownloadState.Running -> downloadState.statusLine
        is DownloadState.Paused -> "Paused · ${progress.toInt()}%"
        else -> ""
    }

    DockSurface(
        style = dockStyle,
        shape = RoundedCornerShape(30.dp),
        hazeState = hazeState,
        modifier = modifier
            .height(60.dp)
            .clip(RoundedCornerShape(30.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 9.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TransferThumb(
                thumbnailUrl = activeThumbnailUrl,
                title = title,
                fallbackBg = visuals.activePillColor,
                iconTint = visuals.activeIconColor,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(11.dp)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = visuals.activeLabelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${progress.toInt()}%",
                        style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                        maxLines = 1,
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 11.5.sp),
                    color = visuals.inactiveContentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(if (c.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)),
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

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(visuals.activePillColor)
                        .clickable { if (isPausedState) onResumeDownload() else onPauseDownload() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPausedState) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (isPausedState) "Resume download" else "Pause download",
                        tint = visuals.activeLabelColor,
                        modifier = Modifier.size(21.dp),
                    )
                }
                AnimatedVisibility(
                    visible = showInlineCancel,
                    enter = expandHorizontally(animationSpec = ZarditMotion.DockSpringSize) + fadeIn(tween(180)),
                    exit = shrinkHorizontally(animationSpec = ZarditMotion.DockSpringSize) + fadeOut(tween(140)),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onCancelDownload),
                            contentAlignment = Alignment.Center,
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
}

@Composable
private fun TransferThumb(
    thumbnailUrl: String?,
    title: String,
    fallbackBg: Color,
    iconTint: Color,
    modifier: Modifier = Modifier,
) {
    if (!thumbnailUrl.isNullOrBlank()) {
        AsyncImage(
            model = thumbnailUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(fallbackBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
