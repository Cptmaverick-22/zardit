package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.cptmaverick_22.zardit.BuildConfig
import io.github.cptmaverick_22.zardit.downloader.AccentColor
import io.github.cptmaverick_22.zardit.downloader.DockStyle
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadMode
import io.github.cptmaverick_22.zardit.downloader.ThemeMode
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotionEasing
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens
import io.github.cptmaverick_22.zardit.ui.theme.accentPaletteFor
import io.github.cptmaverick_22.zardit.ui.theme.monoTabular
import io.github.cptmaverick_22.zardit.ui.theme.tabular

private val DEFAULT_QUALITY_CHOICES = listOf(2160, 1440, 1080, 720, 480, 360)
private val DEFAULT_AUDIO_CHOICES = listOf(
    "orig_m4a" to "Original M4A",
    "mp3_320" to "320 kbps MP3",
    "mp3_256" to "256 kbps MP3",
    "mp3_192" to "192 kbps MP3",
    "mp3_128" to "128 kbps MP3",
)
private val FRAGMENT_CONCURRENCY_CHOICES = listOf(
    2 to "2x Standard",
    4 to "4x Balanced",
    6 to "6x Turbo",
)

@Composable
internal fun SettingsTab(
    ui: MainUiState,
    onPickFolder: () -> Unit,
    onOpenFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onDefaultQualitySelected: (Int) -> Unit,
    onDefaultAudioSelected: (String) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onFragmentConcurrencySelected: (Int) -> Unit,
    onMultiRangeChanged: (Boolean) -> Unit,
    onQuickDownloadEnabledChanged: (Boolean) -> Unit,
    onQuickDownloadAskBeforeChanged: (Boolean) -> Unit,
    onQuickDownloadModeSelected: (QuickDownloadMode) -> Unit,
    onQuickDownloadVideoHeightSelected: (Int) -> Unit,
    onQuickDownloadAudioIdSelected: (String) -> Unit,
    onQuickDownloadImageFormatSelected: (ImageFormat) -> Unit,
    onQuickDownloadSubtitlesChanged: (Boolean) -> Unit,
    onQuickDownloadSaveThumbnailChanged: (Boolean) -> Unit,
    onIncognitoModeChanged: (Boolean) -> Unit,
    onCropAudioArtworkChanged: (Boolean) -> Unit,
    onRateLimitMbpsSelected: (Int) -> Unit,
    onForceIpv4Changed: (Boolean) -> Unit,
    onRestrictFilenamesChanged: (Boolean) -> Unit,
    onSponsorBlockModeSelected: (String) -> Unit,
    onEmbedChaptersChanged: (Boolean) -> Unit,
    onOrganizeSubfoldersChanged: (Boolean) -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onAccentColorSelected: (AccentColor) -> Unit,
    onDockStyleSelected: (DockStyle) -> Unit,
    onManageAccounts: () -> Unit,
    onInstallFfmpeg: () -> Unit,
    onRemoveFfmpeg: () -> Unit,
    onOpenUpdates: () -> Unit,
    onAutoCheckUpdatesChanged: (Boolean) -> Unit,
    onUpdateYtDlp: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZarditThemeTokens.colors
    var audioMenuExpanded by remember { mutableStateOf(false) }
    var quickAudioMenuExpanded by remember { mutableStateOf(false) }
    var rateLimitMenuExpanded by remember { mutableStateOf(false) }
    val rateLimitLabel = if (ui.rateLimitMbps <= 0) "Unlimited" else "${ui.rateLimitMbps} MB/s"
    val selectedAudioLabel = DEFAULT_AUDIO_CHOICES.find { it.first == ui.defaultAudioId }?.second ?: "Original M4A"
    val selectedQuickAudioLabel = DEFAULT_AUDIO_CHOICES.find { it.first == ui.quickDownloadAudioId }?.second ?: "Original M4A"
    val shortSha = remember { BuildConfig.GIT_COMMIT.take(7) }
    val appVersionLine = if (shortSha.isNotEmpty()) "App v${BuildConfig.VERSION_NAME} ($shortSha)" else "App v${BuildConfig.VERSION_NAME}"

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // GROUP 1: DOWNLOADS
        SettingsSectionGroup(title = "Downloads") {
            // Save Location
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Save location",
                            style = MaterialTheme.typography.titleSmall,
                            color = c.text,
                        )
                        Text(
                            text = ui.folderDisplayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface2)
                            .clickable(onClick = onPickFolder)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.text,
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface2)
                            .clickable(onClick = onOpenFolder),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = c.text, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Open folder", style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1)
                    }
                    if (ui.hasCustomFolder) {
                        Box(
                            modifier = Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surface2)
                                .clickable(onClick = onResetFolder)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Reset", style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1)
                        }
                    }
                }
            }

            SettingsDivider()

            // Default Video Quality — symmetric 3x2 grid (zero clipping on 360dp!)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Default video quality", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "${ui.defaultVideoQuality}p",
                        style = MaterialTheme.typography.labelMedium.monoTabular(),
                        color = c.accent,
                    )
                }
                DEFAULT_QUALITY_CHOICES.chunked(3).forEach { rowChoices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowChoices.forEach { height ->
                            val active = ui.defaultVideoQuality == height
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) c.accentSoft else c.surface2)
                                    .border(
                                        width = 1.dp,
                                        color = if (active) c.accentBorder else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .clickable { onDefaultQualitySelected(height) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${height}p",
                                    style = MaterialTheme.typography.labelMedium.monoTabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) c.accent else c.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            SettingsDivider()

            // Default Audio Format — single-row dropdown selector (zero clipping!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Default audio format",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Box {
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .widthIn(min = 128.dp, max = 176.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.surface2)
                            .border(1.dp, c.border, RoundedCornerShape(12.dp))
                            .clickable { audioMenuExpanded = true }
                            .padding(start = 12.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = selectedAudioLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Choose default audio format",
                            tint = c.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = audioMenuExpanded,
                        onDismissRequest = { audioMenuExpanded = false },
                        containerColor = c.surface,
                    ) {
                        DEFAULT_AUDIO_CHOICES.forEach { (id, label) ->
                            val selected = ui.defaultAudioId == id
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) c.accent else c.text,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                },
                                trailingIcon = if (selected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    audioMenuExpanded = false
                                    onDefaultAudioSelected(id)
                                },
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Wi-Fi Only
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Wifi, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wi-Fi only", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Hold new transfers on cellular data",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.wifiOnlyDownloads, onCheckedChange = onWifiOnlyChanged)
            }

            SettingsDivider()

            // Parallel fragment streams
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Parallel fragment streams", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Concurrent HLS/DASH connections",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FRAGMENT_CONCURRENCY_CHOICES.forEach { (count, label) ->
                        val active = ui.fragmentConcurrency == count
                        val segBg by animateColorAsState(
                            targetValue = if (active) c.accentSoft else Color.Transparent,
                            animationSpec = tween(180, easing = ZarditMotionEasing),
                            label = "fragBg",
                        )
                        val segText by animateColorAsState(
                            targetValue = if (active) c.accent else c.textSecondary,
                            animationSpec = tween(180, easing = ZarditMotionEasing),
                            label = "fragText",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(segBg)
                                .clickable { onFragmentConcurrencySelected(count) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = segText,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Multi-part boost
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Speed, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Multi-part boost", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Parallel range chunks for large streams",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.multiRangeDownloadEnabled, onCheckedChange = onMultiRangeChanged)
            }
        }

        // GROUP 2: QUICK DOWNLOAD (Share Sheet Target)
        SettingsSectionGroup(title = "Quick download") {
            // Show in Share Sheet
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Show in Share sheet", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Adds Quick download alongside Zardit",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(
                    checked = ui.quickDownloadEnabled,
                    onCheckedChange = onQuickDownloadEnabledChanged,
                )
            }

            SettingsDivider()

            // Ask / Configure before download overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Configure before download", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = if (ui.quickDownloadAskBefore) {
                            "Shows a compact sheet over the source app"
                        } else {
                            "Off · starts downloading immediately"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(
                    checked = ui.quickDownloadAskBefore,
                    onCheckedChange = onQuickDownloadAskBeforeChanged,
                )
            }

            SettingsDivider()

            // Download type segmented bar (Audio | Video | Image)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Download type", style = MaterialTheme.typography.titleSmall, color = c.text)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    QuickDownloadMode.entries.forEach { qMode ->
                        val active = ui.quickDownloadMode == qMode
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) c.surface else Color.Transparent)
                                .border(
                                    width = if (active) 1.dp else 0.dp,
                                    color = if (active) c.accentBorder else Color.Transparent,
                                    shape = RoundedCornerShape(9.dp),
                                )
                                .clickable { onQuickDownloadModeSelected(qMode) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (active) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = c.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = qMode.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) c.accent else c.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Format preference (Video quality 3x2 + Audio dropdown + Image format row)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Format preference", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "${ui.quickDownloadVideoHeight}p",
                        style = MaterialTheme.typography.labelMedium.monoTabular(),
                        color = c.accent,
                    )
                }
                DEFAULT_QUALITY_CHOICES.chunked(3).forEach { rowChoices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowChoices.forEach { height ->
                            val active = ui.quickDownloadVideoHeight == height
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) c.accentSoft else c.surface2)
                                    .border(
                                        width = 1.dp,
                                        color = if (active) c.accentBorder else Color.Transparent,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onQuickDownloadVideoHeightSelected(height) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${height}p",
                                    style = MaterialTheme.typography.labelMedium.monoTabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) c.accent else c.textSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // Quick audio format dropdown
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Audio format",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .widthIn(min = 128.dp, max = 176.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.surface2)
                                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                .clickable { quickAudioMenuExpanded = true }
                                .padding(start = 10.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = selectedQuickAudioLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Choose quick download audio format",
                                tint = c.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = quickAudioMenuExpanded,
                            onDismissRequest = { quickAudioMenuExpanded = false },
                            containerColor = c.surface,
                        ) {
                            DEFAULT_AUDIO_CHOICES.forEach { (id, label) ->
                                val selected = ui.quickDownloadAudioId == id
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (selected) c.accent else c.text,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        )
                                    },
                                    trailingIcon = if (selected) {
                                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        quickAudioMenuExpanded = false
                                        onQuickDownloadAudioIdSelected(id)
                                    },
                                )
                            }
                        }
                    }
                }

                // Quick image format row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ImageFormat.entries.forEach { fmt ->
                        val active = ui.quickDownloadImageFormat == fmt
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) c.accentSoft else c.surface2)
                                .border(
                                    width = 1.dp,
                                    color = if (active) c.accentBorder else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable { onQuickDownloadImageFormatSelected(fmt) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = fmt.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) c.accent else c.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Additional settings: Download subtitles toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.ClosedCaption, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Download subtitles", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Auto-save best .srt sidecar when available",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(
                    checked = ui.quickDownloadSubtitles,
                    onCheckedChange = onQuickDownloadSubtitlesChanged,
                )
            }

            SettingsDivider()

            // Additional settings: Save thumbnail toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Save thumbnail", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Embed cover art in saved MP4 & M4A files",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(
                    checked = ui.quickDownloadSaveThumbnail,
                    onCheckedChange = onQuickDownloadSaveThumbnailChanged,
                )
            }
        }

        // GROUP 2B: PREFERENCES & PRIVACY
        SettingsSectionGroup(title = "Preferences & privacy") {
            // Incognito mode
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Incognito mode", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Skip saving history & playlist selections",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.incognitoMode, onCheckedChange = onIncognitoModeChanged)
            }

            SettingsDivider()

            // Crop audio artwork (1:1)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Crop audio artwork (1:1)", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Center-crop audio cover art to a square",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.cropAudioArtwork, onCheckedChange = onCropAudioArtworkChanged)
            }

            SettingsDivider()

            // Organize subfolders
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Organize subfolders", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Videos/, Audio/, Images/, Subtitles/",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.organizeSubfolders, onCheckedChange = onOrganizeSubfoldersChanged)
            }

            SettingsDivider()

            // ASCII-safe filenames
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("ASCII-safe filenames", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Avoid spaces, emojis & non-ASCII chars",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.restrictFilenames, onCheckedChange = onRestrictFilenamesChanged)
            }

            SettingsDivider()

            // Force IPv4
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Wifi, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Force IPv4", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = "Applies to yt-dlp transfers & extraction",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.forceIpv4, onCheckedChange = onForceIpv4Changed)
            }

            SettingsDivider()

            // Rate limit dropdown
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Speed limit", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = rateLimitLabel,
                        style = MaterialTheme.typography.labelMedium.monoTabular(),
                        color = c.accent,
                    )
                }
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface2)
                            .border(1.dp, c.border, RoundedCornerShape(10.dp))
                            .clickable { rateLimitMenuExpanded = true }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = rateLimitLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.text,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = rateLimitMenuExpanded,
                        onDismissRequest = { rateLimitMenuExpanded = false },
                        containerColor = c.surface,
                    ) {
                        listOf(0, 1, 2, 5, 10, 20).forEach { mbps ->
                            val label = if (mbps <= 0) "Unlimited" else "$mbps MB/s"
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        color = if (mbps == ui.rateLimitMbps) c.accent else c.text,
                                        fontWeight = if (mbps == ui.rateLimitMbps) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    onRateLimitMbpsSelected(mbps)
                                    rateLimitMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Embed chapters (offline, any site with chapters)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Bookmarks, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Embed chapters", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = if (ui.ffmpegInstalled) {
                            "Offline: embeds creator chapters when available"
                        } else {
                            "Offline: embeds creator chapters (needs FFmpeg Addon)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.embedChapters, onCheckedChange = onEmbedChaptersChanged)
            }

            SettingsDivider()

            // SponsorBlock (opt-in, YouTube)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("SponsorBlock (YouTube)", style = MaterialTheme.typography.titleSmall, color = c.text)
                Text(
                    text = if (ui.ffmpegInstalled) {
                        "Opt-in: queries sponsor.ajay.app (sponsor, self-promo, interaction; cuts are keyframe-aligned)"
                    } else {
                        "Opt-in: queries sponsor.ajay.app (needs FFmpeg Addon)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface2)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    listOf(
                        Triple("off", "Off", 0.75f),
                        Triple("mark", "Mark sponsors", 1.35f),
                        Triple("remove", "Remove", 0.95f),
                    ).forEach { (id, label, w) ->
                        val active = ui.sponsorBlockMode == id
                        Box(
                            modifier = Modifier
                                .weight(w)
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) c.accentSoft else Color.Transparent)
                                .border(
                                    width = if (active) 1.dp else 0.dp,
                                    color = if (active) c.accentBorder else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                )
                                .clickable { onSponsorBlockModeSelected(id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) c.accent else c.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // GROUP 3: APPEARANCE
        SettingsSectionGroup(title = "Appearance") {
            // Theme mode
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Theme", style = MaterialTheme.typography.titleSmall, color = c.text)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val active = ui.themeMode == mode
                        val icon = when (mode) {
                            ThemeMode.AUTO -> Icons.Rounded.BrightnessAuto
                            ThemeMode.LIGHT -> Icons.Rounded.LightMode
                            ThemeMode.DARK -> Icons.Rounded.DarkMode
                        }
                        val themeBg by animateColorAsState(
                            targetValue = if (active) c.accentSoft else Color.Transparent,
                            animationSpec = tween(180, easing = ZarditMotionEasing),
                            label = "themeSegBg",
                        )
                        val themeTint by animateColorAsState(
                            targetValue = if (active) c.accent else c.textSecondary,
                            animationSpec = tween(180, easing = ZarditMotionEasing),
                            label = "themeSegTint",
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(themeBg)
                                .clickable { onThemeModeSelected(mode) },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = themeTint,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = themeTint,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Dock style
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Dock style", style = MaterialTheme.typography.titleSmall, color = c.text)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DockStyle.entries.forEach { style ->
                        val active = ui.dockStyle == style
                        val dockSegBg by animateColorAsState(
                            targetValue = if (active) c.accentSoft else Color.Transparent,
                            animationSpec = tween(180, easing = ZarditMotionEasing),
                            label = "dockSegBg",
                        )
                        val dockSegText by animateColorAsState(
                            targetValue = if (active) c.accent else c.textSecondary,
                            animationSpec = tween(180, easing = ZarditMotionEasing),
                            label = "dockSegText",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(dockSegBg)
                                .clickable { onDockStyleSelected(style) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                                color = dockSegText,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Text(
                    text = when (ui.dockStyle) {
                        DockStyle.SOLID -> "Opaque elevated surface with crisp hairline border."
                        DockStyle.FROSTED -> "Subtle translucent glass with balanced blur."
                        DockStyle.LIQUID_GLASS -> "Crystal-clear translucent glass with specular rim."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
            }

            SettingsDivider()

            // Accent color — 7 equal-column row (Pink never clips on 360dp!)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Accent color", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = ui.accentColor.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.Medium,
                        color = c.accent,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    AccentColor.entries.forEach { accent ->
                        val selected = ui.accentColor == accent
                        val palette = accentPaletteFor(accent)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.RadioButton) { onAccentColorSelected(accent) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .scale(if (selected) 1.06f else 1f)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.dp, palette.swatch, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(if (selected) 3.dp else 0.dp)
                                    .clip(CircleShape)
                                    .background(palette.swatch),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "${accent.label} selected",
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                            Text(
                                text = accent.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                fontWeight = FontWeight.Medium,
                                color = if (selected) c.text else c.textTertiary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        // GROUP 3: ADD-ONS
        SettingsSectionGroup(title = "Add-ons") {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("FFmpeg Addon", style = MaterialTheme.typography.titleSmall, color = c.text)
                        val sizeStr = ui.ffmpegSizeBytes?.let { ZarditEngine.formatFileSize(it) } ?: "~5.0 MB"
                        Text(
                            text = if (ui.ffmpegInstalled) "Installed · $sizeStr" else "Optional · $sizeStr",
                            style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 12.5.sp),
                            color = if (ui.ffmpegInstalled) c.success else c.textSecondary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (ui.ffmpegInstalled) c.surface2 else c.accent)
                            .clickable(enabled = !ui.isInstallingFfmpeg) {
                                if (ui.ffmpegInstalled) onRemoveFfmpeg() else onInstallFfmpeg()
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = when {
                                ui.isInstallingFfmpeg -> "${ui.ffmpegDownloadPct}%"
                                ui.ffmpegInstalled -> "Remove"
                                else -> "Install"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (ui.ffmpegInstalled) c.text else c.onAccent,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "Unlocks 128–320 kbps MP3 conversion and MP4 soft-subtitle embedding. Base M4A and .srt downloads work without it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
                if (ui.isInstallingFfmpeg) {
                    LinearProgressIndicator(
                        progress = { (ui.ffmpegDownloadPct / 100f).coerceIn(0f, 1f) },
                        color = c.accent,
                        trackColor = c.surface3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
                ui.ffmpegStatus?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.accent,
                    )
                }
            }
        }

        // GROUP 4: ACCOUNTS & UPDATES
        SettingsSectionGroup(title = "Accounts & updates") {
            val anyConnected = ui.isInstagramConnected || ui.isFacebookConnected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onManageAccounts)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = if (anyConnected) c.success else c.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Instagram & Facebook access",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.text,
                    )
                    Text(
                        text = if (anyConnected) {
                            buildList {
                                if (ui.isInstagramConnected) add("Instagram")
                                if (ui.isFacebookConnected) add("Facebook")
                            }.joinToString(" & ") + " · AES-256-GCM"
                        } else {
                            "Not connected · Public links ready"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (anyConnected) c.success else c.textSecondary,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily update checks", style = MaterialTheme.typography.titleSmall, color = c.text)
                    Text(
                        text = if (ui.appUpdateInfo?.available == true) {
                            "Update available: ${ui.appUpdateInfo.tagName}"
                        } else {
                            appVersionLine
                        },
                        style = MaterialTheme.typography.bodySmall.monoTabular(),
                        color = if (ui.appUpdateInfo?.available == true) c.accent else c.textSecondary,
                    )
                }
                ZarditToggleSwitch(checked = ui.autoCheckUpdates, onCheckedChange = onAutoCheckUpdatesChanged)
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .clickable(onClick = onOpenUpdates),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = c.text, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("Updates", style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .clickable(onClick = onCopyDiagnostics),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.BugReport, contentDescription = null, tint = c.text, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("Diagnostics", style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1)
                }
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .clickable(enabled = !ui.isUpdatingYtDlp, onClick = onUpdateYtDlp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (ui.isUpdatingYtDlp) "Updating…" else "Update engine",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary,
                        maxLines = 1,
                    )
                }
                if (ui.history.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.error.copy(alpha = 0.10f))
                            .clickable(onClick = onClearHistory),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = c.error, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Clear (${ui.history.size})",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = c.error,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Spacer(
            modifier = Modifier
                .navigationBarsPadding()
                .height(108.dp),
        )
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = c.textSecondary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(ZarditThemeTokens.colors.border),
    )
}
