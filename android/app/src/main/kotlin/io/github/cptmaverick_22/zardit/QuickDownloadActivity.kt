package io.github.cptmaverick_22.zardit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.cptmaverick_22.zardit.data.ZarditPrefs
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadConfig
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadMode
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import io.github.cptmaverick_22.zardit.service.DownloadService
import io.github.cptmaverick_22.zardit.ui.theme.ZarditMotion
import io.github.cptmaverick_22.zardit.ui.theme.ZarditTheme
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens
import io.github.cptmaverick_22.zardit.ui.theme.monoTabular
import io.github.cptmaverick_22.zardit.ui.theme.resolveDarkTheme

private val QUICK_QUALITY_CHOICES = listOf(2160, 1440, 1080, 720, 480, 360)
private val QUICK_AUDIO_CHOICES = listOf(
    "orig_m4a" to "Original M4A",
    "mp3_320" to "320 kbps MP3",
    "mp3_256" to "256 kbps MP3",
    "mp3_192" to "192 kbps MP3",
    "mp3_128" to "128 kbps MP3",
)

/**
 * Lightweight transparent share-sheet trampoline labeled "Quick download".
 *
 * - Default mode (`askBefore == false`): starts [DownloadService.startQuickDownload] immediately,
 *   posts a short Toast, and calls [finish] with zero UI flash.
 * - Optional overlay mode (`askBefore == true`): displays a Zardit-styled translucent
 *   "Configure before download" bottom sheet directly over the source app (Seal-style) without
 *   launching the main Zardit UI.
 */
class QuickDownloadActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedUrl = extractValidatedSharedUrl(intent)
        if (sharedUrl == null) {
            Toast.makeText(this, "No supported public link found.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val prefs = ZarditPrefs(this)
        if (!prefs.isQuickDownloadEnabled()) {
            Toast.makeText(this, "Quick download is turned off in Settings.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Toast.makeText(
                    this,
                    "Open Zardit once to grant storage permission first.",
                    Toast.LENGTH_LONG,
                ).show()
                finish()
                return
            }
        }

        if (prefs.isWifiOnlyDownloadsEnabled() && !ZarditEngine.isWifiConnected(this)) {
            Toast.makeText(
                this,
                "Wi-Fi only mode is enabled. Connect to Wi-Fi to download.",
                Toast.LENGTH_SHORT,
            ).show()
            finish()
            return
        }

        if (!prefs.isQuickDownloadAskBefore()) {
            dispatchQuickDownload(sharedUrl, overrideConfig = null)
            finish()
            return
        }

        val initialConfig = prefs.getQuickDownloadConfig()
        val themeMode = prefs.getThemeMode()
        val accentColor = prefs.getAccentColor()
        val platformName = ZarditParser.detectPlatformName(sharedUrl)

        enableEdgeToEdge()
        setContent {
            val darkTheme = resolveDarkTheme(themeMode)
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        AndroidColor.TRANSPARENT,
                        AndroidColor.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            AndroidColor.TRANSPARENT,
                            AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b),
                        )
                    },
                )
                onDispose {}
            }
            ZarditTheme(themeMode = themeMode, accentColor = accentColor) {
                QuickDownloadOverlaySheet(
                    platformName = platformName,
                    initialConfig = initialConfig,
                    onCancel = { finish() },
                    onDownload = { chosen ->
                        dispatchQuickDownload(sharedUrl, overrideConfig = chosen)
                        finish()
                    },
                )
            }
        }
    }

    private fun extractValidatedSharedUrl(incoming: Intent?): String? {
        if (incoming?.action != Intent.ACTION_SEND) return null
        val mime = incoming.type?.substringBefore(';')?.trim()?.lowercase()
        if (mime != "text/plain") return null
        val raw = incoming.getStringExtra(Intent.EXTRA_TEXT)?.take(4096) ?: return null
        val extracted = ZarditParser.extractFirstHttpUrl(raw) ?: return null
        return extracted.takeIf { ZarditParser.isSafePublicUrl(it) }
    }

    private fun dispatchQuickDownload(url: String, overrideConfig: QuickDownloadConfig?) {
        val wasBusy = DownloadService.isBusy()
        DownloadService.startQuickDownload(
            context = applicationContext,
            url = url,
            configOverride = overrideConfig,
        )
        val toastMsg = if (wasBusy) {
            "Added to Quick download queue"
        } else {
            "Quick download started"
        }
        Toast.makeText(applicationContext, toastMsg, Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickDownloadOverlaySheet(
    platformName: String,
    initialConfig: QuickDownloadConfig,
    onCancel: () -> Unit,
    onDownload: (QuickDownloadConfig) -> Unit,
) {
    val c = ZarditThemeTokens.colors
    var visible by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(initialConfig.mode) }
    var videoHeight by remember { mutableIntStateOf(initialConfig.videoHeight) }
    var audioId by remember { mutableStateOf(initialConfig.audioId) }
    var imageFormat by remember { mutableStateOf(initialConfig.imageFormat) }
    var includeSubtitles by remember { mutableStateOf(initialConfig.includeSubtitles) }
    var saveThumbnail by remember { mutableStateOf(initialConfig.saveThumbnail) }

    var qualityMenuOpen by remember { mutableStateOf(false) }
    var audioMenuOpen by remember { mutableStateOf(false) }
    var imageMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { visible = true }

    val audioLabel = QUICK_AUDIO_CHOICES.find { it.first == audioId }?.second ?: "Original M4A"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onCancel,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)) + slideInVertically(
                animationSpec = tween(
                    durationMillis = ZarditMotion.SHEET_SLIDE_MS,
                    easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f),
                ),
                initialOffsetY = { it / 2 },
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(c.surface)
                    .border(
                        width = 1.dp,
                        color = c.border,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    )
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {},
                    )
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Handle + Header
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(c.border),
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = "Configure before download",
                        style = MaterialTheme.typography.titleLarge,
                        color = c.text,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Adjust this download",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary,
                        )
                        if (platformName.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(c.surface2)
                                    .border(1.dp, c.border, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = platformName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Download type segmented bar (Audio | Video | Image)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Download type",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accent,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.surface2)
                            .border(1.dp, c.border, RoundedCornerShape(999.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        QuickDownloadMode.entries.forEach { entry ->
                            val selected = mode == entry
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) c.accentSoft else Color.Transparent)
                                    .border(
                                        width = if (selected) 1.dp else 0.dp,
                                        color = if (selected) c.accentBorder else Color.Transparent,
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .clickable { mode = entry },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = c.accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) c.accent else c.textSecondary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Format preference chips
                val fontScale = LocalDensity.current.fontScale
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Format preference",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accent,
                    )
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val singleLine = maxWidth >= 300.dp && fontScale <= 1.25f
                        val videoChip: @Composable (Modifier, Boolean) -> Unit = { chipMod, compact ->
                            OverlayDropdownChip(
                                icon = Icons.Rounded.HighQuality,
                                label = "${videoHeight}p",
                                highlighted = mode == QuickDownloadMode.VIDEO,
                                useMono = true,
                                expanded = qualityMenuOpen,
                                onExpand = { qualityMenuOpen = true },
                                onDismiss = { qualityMenuOpen = false },
                                menuContent = {
                                    QUICK_QUALITY_CHOICES.forEach { q ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${q}p",
                                                    style = MaterialTheme.typography.bodyMedium.monoTabular(),
                                                    color = if (q == videoHeight) c.accent else c.text,
                                                    fontWeight = if (q == videoHeight) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            },
                                            onClick = {
                                                videoHeight = q
                                                mode = QuickDownloadMode.VIDEO
                                                qualityMenuOpen = false
                                            },
                                        )
                                    }
                                },
                                fillWidth = compact,
                                horizontalPadding = if (compact) 8.dp else 12.dp,
                                modifier = chipMod,
                            )
                        }
                        val audioChip: @Composable (Modifier, Boolean) -> Unit = { chipMod, compact ->
                            OverlayDropdownChip(
                                icon = Icons.Rounded.AudioFile,
                                label = audioLabel,
                                highlighted = mode == QuickDownloadMode.AUDIO,
                                useMono = false,
                                expanded = audioMenuOpen,
                                onExpand = { audioMenuOpen = true },
                                onDismiss = { audioMenuOpen = false },
                                menuContent = {
                                    QUICK_AUDIO_CHOICES.forEach { (id, label) ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (id == audioId) c.accent else c.text,
                                                    fontWeight = if (id == audioId) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            },
                                            onClick = {
                                                audioId = id
                                                mode = QuickDownloadMode.AUDIO
                                                audioMenuOpen = false
                                            },
                                        )
                                    }
                                },
                                fillWidth = compact,
                                horizontalPadding = if (compact) 8.dp else 12.dp,
                                modifier = chipMod,
                            )
                        }
                        val imageChip: @Composable (Modifier, Boolean) -> Unit = { chipMod, compact ->
                            OverlayDropdownChip(
                                icon = Icons.Rounded.Image,
                                label = imageFormat.label,
                                highlighted = mode == QuickDownloadMode.IMAGE,
                                useMono = false,
                                expanded = imageMenuOpen,
                                onExpand = { imageMenuOpen = true },
                                onDismiss = { imageMenuOpen = false },
                                menuContent = {
                                    ImageFormat.entries.forEach { fmt ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = fmt.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (fmt == imageFormat) c.accent else c.text,
                                                    fontWeight = if (fmt == imageFormat) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            },
                                            onClick = {
                                                imageFormat = fmt
                                                mode = QuickDownloadMode.IMAGE
                                                imageMenuOpen = false
                                            },
                                        )
                                    }
                                },
                                fillWidth = compact,
                                horizontalPadding = if (compact) 8.dp else 12.dp,
                                modifier = chipMod,
                            )
                        }

                        if (singleLine) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                videoChip(Modifier.weight(0.91f), true)
                                audioChip(Modifier.weight(1.37f), true)
                                imageChip(Modifier.weight(0.97f), true)
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                videoChip(Modifier, false)
                                audioChip(Modifier, false)
                                imageChip(Modifier, false)
                            }
                        }
                    }
                }

                // Additional settings toggle chips
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Additional settings",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.accent,
                    )
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val singleLine = maxWidth >= 300.dp && fontScale <= 1.25f
                        if (singleLine) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OverlayToggleChip(
                                    icon = Icons.Rounded.ClosedCaption,
                                    label = "Download subtitles",
                                    checked = includeSubtitles,
                                    fillWidth = true,
                                    modifier = Modifier.weight(1f),
                                    onToggle = { includeSubtitles = !includeSubtitles },
                                )
                                OverlayToggleChip(
                                    icon = Icons.Rounded.Image,
                                    label = "Save thumbnail",
                                    checked = saveThumbnail,
                                    fillWidth = true,
                                    modifier = Modifier.weight(1f),
                                    onToggle = { saveThumbnail = !saveThumbnail },
                                )
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OverlayToggleChip(
                                    icon = Icons.Rounded.ClosedCaption,
                                    label = "Download subtitles",
                                    checked = includeSubtitles,
                                    onToggle = { includeSubtitles = !includeSubtitles },
                                )
                                OverlayToggleChip(
                                    icon = Icons.Rounded.Image,
                                    label = "Save thumbnail",
                                    checked = saveThumbnail,
                                    onToggle = { saveThumbnail = !saveThumbnail },
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))

                // Bottom Cancel / Download action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.surface2)
                            .border(1.dp, c.border, RoundedCornerShape(999.dp))
                            .clickable(onClick = onCancel),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cancel,
                            contentDescription = null,
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.text,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.accent)
                            .clickable {
                                onDownload(
                                    QuickDownloadConfig(
                                        mode = mode,
                                        videoHeight = videoHeight,
                                        audioId = audioId,
                                        imageFormat = imageFormat,
                                        includeSubtitles = includeSubtitles,
                                        saveThumbnail = saveThumbnail,
                                    ),
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Download",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayDropdownChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    useMono: Boolean,
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    menuContent: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    fillWidth: Boolean = false,
    horizontalPadding: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    val c = ZarditThemeTokens.colors
    Box(modifier = modifier) {
        OverlayPreferenceChip(
            icon = icon,
            label = label,
            highlighted = highlighted,
            trailingArrow = true,
            useMono = useMono,
            fillWidth = fillWidth,
            horizontalPadding = horizontalPadding,
            onClick = onExpand,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            containerColor = c.surface,
            content = menuContent,
        )
    }
}


@Composable
private fun OverlayPreferenceChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    trailingArrow: Boolean = false,
    useMono: Boolean = false,
    fillWidth: Boolean = false,
    horizontalPadding: Dp = 12.dp,
    onClick: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    val gap = if (fillWidth) 4.dp else 6.dp
    val iconSize = if (fillWidth) 15.dp else 16.dp
    val arrowSize = if (fillWidth) 14.dp else 16.dp
    Row(
        modifier = Modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) c.accentSoft else c.surface2)
            .border(
                width = 1.dp,
                color = if (highlighted) c.accentBorder else c.border,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlighted) c.accent else c.textSecondary,
            modifier = Modifier.size(iconSize),
        )
        Text(
            text = label,
            style = if (useMono) MaterialTheme.typography.labelMedium.monoTabular() else MaterialTheme.typography.labelMedium,
            color = if (highlighted) c.accent else c.text,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = if (fillWidth) Modifier.weight(1f, fill = false) else Modifier,
        )
        if (trailingArrow) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = if (highlighted) c.accent else c.textSecondary,
                modifier = Modifier.size(arrowSize),
            )
        }
    }
}

@Composable
private fun OverlayToggleChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    checked: Boolean,
    fillWidth: Boolean = false,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    Row(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) c.accentSoft else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (checked) c.accentBorder else c.border,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = if (checked) Icons.Rounded.Check else icon,
            contentDescription = null,
            tint = if (checked) c.accent else c.textSecondary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (checked) c.accent else c.text,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = if (fillWidth) Modifier.weight(1f, fill = false) else Modifier,
        )
    }
}
