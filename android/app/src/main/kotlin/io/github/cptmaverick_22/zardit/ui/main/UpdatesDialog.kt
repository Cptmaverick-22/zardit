package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.cptmaverick_22.zardit.BuildConfig
import io.github.cptmaverick_22.zardit.downloader.AppUpdateInfo
import io.github.cptmaverick_22.zardit.downloader.AppUpdater
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens
import io.github.cptmaverick_22.zardit.ui.theme.monoTabular

@Composable
fun UpdatesDialog(
    appInfo: AppUpdateInfo?,
    appUpdateStatus: String?,
    isCheckingAppUpdate: Boolean,
    isDownloadingApk: Boolean,
    apkDownloadPct: Int,
    isUpdatingYtDlp: Boolean,
    autoCheckUpdates: Boolean,
    checkUpdatesEveryLaunch: Boolean = false,
    onDismiss: () -> Unit,
    onCheckApp: () -> Unit,
    onInstallApp: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onAutoCheckUpdatesChanged: (Boolean) -> Unit,
    onCheckUpdatesEveryLaunchChanged: (Boolean) -> Unit = {},
    onCopyDiagnostics: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    val shortSha = remember { BuildConfig.GIT_COMMIT.take(7) }
    val appVerLine = if (shortSha.isNotEmpty()) {
        "v${BuildConfig.VERSION_NAME} ($shortSha)"
    } else {
        "v${BuildConfig.VERSION_NAME}"
    }
    val isUpToDate = appInfo != null && !appInfo.available && !isCheckingAppUpdate

    Dialog(
        onDismissRequest = { if (!isDownloadingApk) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(c.scrim)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = c.surface,
                border = BorderStroke(1.dp, c.borderStrong),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 380.dp)
                    .heightIn(max = maxHeight),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Zardit Updates",
                                style = MaterialTheme.typography.titleLarge,
                                color = c.text,
                            )
                            Text(
                                text = "App & extraction engine",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isDownloadingApk,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close updates", tint = c.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // App Update block
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Zardit App", style = MaterialTheme.typography.titleSmall, color = c.text)
                                Text(
                                    text = appVerLine,
                                    style = MaterialTheme.typography.labelSmall.monoTabular().copy(fontSize = 12.5.sp),
                                    color = c.textSecondary,
                                    maxLines = 1,
                                )
                            }
                            Text(
                                text = appUpdateStatus ?: "Verified GitHub Releases with SHA-256 checksums.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                            )
                            if (appInfo?.available == true) {
                                val noteLines = remember(appInfo.releaseNotes) {
                                    AppUpdater.summarizeNotes(appInfo.releaseNotes)
                                        .lineSequence()
                                        .map { it.trim() }
                                        .toList()
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, c.border),
                                    color = c.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 176.dp),
                                ) {
                                    if (noteLines.none { it.isNotEmpty() }) {
                                        Text(
                                            text = "No user-facing release notes provided for this update.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.textSecondary,
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    } else {
                                        Column(
                                            modifier = Modifier
                                                .verticalScroll(rememberScrollState())
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            noteLines.forEachIndexed { idx, line ->
                                                if (line.isEmpty()) {
                                                    if (idx > 0 && idx < noteLines.lastIndex) {
                                                        Spacer(Modifier.size(2.dp))
                                                    }
                                                } else {
                                                    val isHeading = !line.startsWith("• ") &&
                                                        line.length <= 60 &&
                                                        !line.endsWith(".") &&
                                                        !line.endsWith("!") &&
                                                        !line.contains(": ")
                                                    Text(
                                                        text = line,
                                                        style = if (isHeading) {
                                                            MaterialTheme.typography.labelMedium
                                                        } else {
                                                            MaterialTheme.typography.bodySmall
                                                        },
                                                        fontWeight = if (isHeading) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (isHeading) c.accent else c.textSecondary,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (isDownloadingApk) {
                                LinearProgressIndicator(
                                    progress = { (apkDownloadPct / 100f).coerceIn(0f, 1f) },
                                    color = c.accent,
                                    trackColor = c.surface3,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape),
                                )
                            }
                            val canInstallNow = appInfo?.available == true && appInfo.asset != null
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isUpToDate) c.success.copy(alpha = 0.14f) else c.surface,
                                    border = BorderStroke(1.dp, c.border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isCheckingAppUpdate && !isDownloadingApk, onClick = onCheckApp),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        when {
                                            isCheckingAppUpdate -> CircularProgressIndicator(
                                                color = c.accent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            isUpToDate -> Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = c.success,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                        if (isCheckingAppUpdate || isUpToDate) Spacer(Modifier.width(7.dp))
                                        Text(
                                            text = when {
                                                isCheckingAppUpdate -> "Checking…"
                                                isUpToDate -> "Up to date"
                                                canInstallNow -> "Recheck"
                                                else -> "Check for updates"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isUpToDate) c.success else c.text,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                if (canInstallNow) {
                                    Button(
                                        onClick = onInstallApp,
                                        enabled = !isDownloadingApk,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = c.accent,
                                            contentColor = c.onAccent,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp),
                                    ) {
                                        Text(
                                            text = if (isDownloadingApk) "$apkDownloadPct%" else "Install",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        // yt-dlp Engine block
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("yt-dlp Extraction Engine", style = MaterialTheme.typography.titleSmall, color = c.text)
                            Text(
                                text = "Keeps platform extractors working when sites change.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = c.surface,
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isUpdatingYtDlp, onClick = onUpdateYtDlp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (isUpdatingYtDlp) {
                                        CircularProgressIndicator(
                                            color = c.accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = c.text, modifier = Modifier.size(15.dp))
                                    }
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = if (isUpdatingYtDlp) "Updating engine…" else "Update engine",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = c.text,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Notify daily on new updates",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = c.text,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(10.dp))
                            ZarditToggleSwitch(
                                checked = autoCheckUpdates,
                                onCheckedChange = onAutoCheckUpdatesChanged,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Check updates on every launch",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (autoCheckUpdates) c.text else c.textSecondary,
                                )
                                Text(
                                    text = if (autoCheckUpdates) {
                                        "Bypass the 24-hour cache when opening Zardit"
                                    } else {
                                        "Enable daily update checks above first"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            ZarditToggleSwitch(
                                checked = checkUpdatesEveryLaunch,
                                onCheckedChange = { if (autoCheckUpdates) onCheckUpdatesEveryLaunchChanged(it) },
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surface2)
                                .clickable(onClick = onCopyDiagnostics),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.BugReport, contentDescription = null, tint = c.text, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "Copy diagnostics report",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.text,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
