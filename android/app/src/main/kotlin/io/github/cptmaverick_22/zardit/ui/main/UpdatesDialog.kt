package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.cptmaverick_22.zardit.BuildConfig
import io.github.cptmaverick_22.zardit.downloader.AppUpdateInfo
import io.github.cptmaverick_22.zardit.downloader.AppUpdater

/**
 * Updates sheet for the Android app.
 *
 * Rendered as an explicit [Dialog] instead of a Material [androidx.compose.material3.AlertDialog]
 * because the AlertDialog slots are meant for a short paragraph plus one action row: the body gets
 * its own text padding and the action row adds another padded, 40dp-high button underneath it. With
 * this much content (two cards, a switch and a footer action) that leaves a tall empty band below
 * the content.
 *
 * Instead the layout is owned here: a header with the close icon and a footer with the diagnostics
 * action, both always visible, and a body that is the only scrolling region. The dialog is capped
 * to the available height and to 560dp wide, so it never overflows a short screen or stretches
 * across a tablet.
 */
@Composable
fun UpdatesDialog(
    appInfo: AppUpdateInfo?,
    appUpdateStatus: String?,
    isCheckingAppUpdate: Boolean,
    isDownloadingApk: Boolean,
    apkDownloadPct: Int,
    isUpdatingYtDlp: Boolean,
    autoCheckUpdates: Boolean,
    onDismiss: () -> Unit,
    onCheckApp: () -> Unit,
    onInstallApp: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onAutoCheckUpdatesChanged: (Boolean) -> Unit,
    onCopyDiagnostics: () -> Unit,
) {
    val shortSha = remember { BuildConfig.GIT_COMMIT.take(7) }
    val appVerLine = if (shortSha.isNotEmpty()) {
        "v${BuildConfig.VERSION_NAME} ($shortSha)"
    } else {
        "v${BuildConfig.VERSION_NAME}"
    }
    Dialog(
        onDismissRequest = { if (!isDownloadingApk) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .heightIn(max = maxHeight),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Zardit Updates",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "App & extraction engine",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isDownloadingApk,
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close updates")
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Zardit App",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = appVerLine,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                Text(
                                    text = appUpdateStatus
                                        ?: "Check GitHub Releases for app updates (SHA-256 verified).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (appInfo?.available == true) {
                                    val noteLines = remember(appInfo.releaseNotes) {
                                        AppUpdater.summarizeNotes(appInfo.releaseNotes)
                                            .lineSequence()
                                            .map { it.trim() }
                                            .toList()
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                        ),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 176.dp),
                                    ) {
                                        if (noteLines.none { it.isNotEmpty() }) {
                                            Text(
                                                text = "No user-facing release notes provided for this update.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            )
                                        } else {
                                            Column(
                                                modifier = Modifier
                                                    .verticalScroll(rememberScrollState())
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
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
                                                            fontWeight = if (isHeading) {
                                                                FontWeight.SemiBold
                                                            } else {
                                                                FontWeight.Normal
                                                            },
                                                            color = if (isHeading) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (isDownloadingApk) {
                                    LinearProgressIndicator(
                                        progress = { apkDownloadPct / 100f },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                val canInstallNow = appInfo?.available == true && appInfo.asset != null
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    OutlinedButton(
                                        onClick = onCheckApp,
                                        enabled = !isCheckingAppUpdate && !isDownloadingApk,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = when {
                                                isCheckingAppUpdate -> "Checking…"
                                                canInstallNow -> "Recheck"
                                                else -> "Check App"
                                            },
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                    if (canInstallNow) {
                                        Button(
                                            onClick = onInstallApp,
                                            enabled = !isDownloadingApk,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                            modifier = Modifier.weight(1.25f),
                                        ) {
                                            Text(
                                                text = if (isDownloadingApk) {
                                                    "$apkDownloadPct%"
                                                } else {
                                                    "Install"
                                                },
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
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
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "yt-dlp Extraction Engine",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Keeps platform extractors working when sites change.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = onUpdateYtDlp,
                                    enabled = !isUpdatingYtDlp,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (isUpdatingYtDlp) {
                                            "Updating Engine…"
                                        } else {
                                            "Update yt-dlp Engine"
                                        },
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Notify daily on new app updates",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = autoCheckUpdates,
                                onCheckedChange = onAutoCheckUpdatesChanged,
                            )
                        }

                        OutlinedButton(
                            onClick = onCopyDiagnostics,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Rounded.BugReport,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Diagnostics Report")
                        }
                    }
                }
            }
        }
    }
}
