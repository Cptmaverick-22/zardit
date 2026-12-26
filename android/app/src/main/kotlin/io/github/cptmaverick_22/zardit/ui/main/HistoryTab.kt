package io.github.cptmaverick_22.zardit.ui.main

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.cptmaverick_22.zardit.data.HistoryItem
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.ui.theme.ZarditThemeTokens
import io.github.cptmaverick_22.zardit.ui.theme.tabular
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class HistoryFilter(val label: String) {
    ALL("All"),
    VIDEO("Video"),
    AUDIO("Audio"),
    IMAGE("Image"),
    SUBS("Subs"),
}

internal fun isMediaUriReadable(context: Context, uriStr: String?): Boolean {
    if (uriStr.isNullOrBlank()) return false
    val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return false
    if (uri.scheme.equals("file", ignoreCase = true)) {
        return uri.path?.let { File(it).isFile } == true
    }
    return runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)
}

internal fun openHistoryMedia(
    context: Context,
    item: HistoryItem,
) {
    val uriStr = item.contentUri
    if (!isMediaUriReadable(context, uriStr)) {
        val msg = "File was deleted or moved from your device."
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val uri = Uri.parse(uriStr)
        if (!uri.scheme.equals("content", ignoreCase = true)) {
            error("Unsupported media URI scheme.")
        }
        val mime = when {
            item.fileName.endsWith(".mp3", true) -> "audio/mpeg"
            item.fileName.endsWith(".m4a", true) -> "audio/mp4"
            item.fileName.endsWith(".png", true) -> "image/png"
            item.fileName.endsWith(".webp", true) -> "image/webp"
            item.fileName.endsWith(".jpg", true) || item.fileName.endsWith(".jpeg", true) -> "image/jpeg"
            item.fileName.endsWith(".srt", true) -> "application/x-subrip"
            else -> "video/mp4"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with"))
    }.onFailure {
        val msg = "No app could open this file, or it was moved from storage."
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}

internal fun shareHistoryMedia(context: Context, item: HistoryItem) {
    val uriStr = item.contentUri ?: return
    runCatching {
        val uri = Uri.parse(uriStr)
        if (!uri.scheme.equals("content", ignoreCase = true)) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share media"))
    }
}

internal fun openDownloadsFolder(context: Context, treeUri: Uri?, folderDocId: String = "primary:Download/Zardit"): Boolean {
    val directoryType = DocumentsContract.Document.MIME_TYPE_DIR
    val documentsUiPackages = listOf("com.google.android.documentsui", "com.android.documentsui")

    fun directoryIntents(docUri: Uri, grantReadPermission: Boolean): List<Intent> {
        fun buildIntent(pkg: String?): Intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(docUri, directoryType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, docUri)
            }
            if (grantReadPermission) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (pkg != null) {
                setPackage(pkg)
            }
        }
        return documentsUiPackages.map { buildIntent(it) } + buildIntent(null)
    }

    val candidates = buildList {
        if (treeUri != null) {
            val docUri = runCatching {
                DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri),
                )
            }.getOrNull()
            if (docUri != null) {
                addAll(directoryIntents(docUri, grantReadPermission = true))
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Zardit",
                ).mkdirs()
            }
            // Use a document URI (not an ungranted tree URI) without FLAG_GRANT_READ_URI_PERMISSION,
            // otherwise AMS rejects the grant check and falls back to generic Downloads.
            val docUri = runCatching {
                DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    folderDocId,
                )
            }.getOrNull()
            if (docUri != null) {
                addAll(directoryIntents(docUri, grantReadPermission = false))
            }
        }
        add(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
    }
    return candidates.any { intent ->
        if (context !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.isSuccess
    }
}

internal fun historyMediaKind(item: HistoryItem): HistoryFilter {
    val lower = item.platform.uppercase(Locale.US)
    val fileLower = item.fileName.lowercase(Locale.US)
    return when {
        fileLower.endsWith(".srt") || "SUBTITLES" in lower || "SUBS" in lower -> HistoryFilter.SUBS
        "AUDIO" in lower || fileLower.endsWith(".mp3") || fileLower.endsWith(".m4a") -> HistoryFilter.AUDIO
        "IMAGE" in lower || fileLower.endsWith(".jpg") || fileLower.endsWith(".jpeg") ||
            fileLower.endsWith(".png") || fileLower.endsWith(".webp") -> HistoryFilter.IMAGE
        else -> HistoryFilter.VIDEO
    }
}

private fun formatDateSectionLabel(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Earlier"
    val cal = Calendar.getInstance()
    val todayYear = cal.get(Calendar.YEAR)
    val todayDay = cal.get(Calendar.DAY_OF_YEAR)
    val yesterdayCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayYear = yesterdayCal.get(Calendar.YEAR)
    val yesterdayDay = yesterdayCal.get(Calendar.DAY_OF_YEAR)

    val itemCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val itemYear = itemCal.get(Calendar.YEAR)
    val itemDay = itemCal.get(Calendar.DAY_OF_YEAR)

    return when {
        itemYear == todayYear && itemDay == todayDay -> "Today"
        itemYear == yesterdayYear && itemDay == yesterdayDay -> "Yesterday"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(timestampMs))
    }
}

private val GrayscaleFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
internal fun HistoryThumbnailBox(
    item: HistoryItem,
    modifier: Modifier = Modifier,
    missingFile: Boolean = false,
    showTypeBadge: Boolean = false,
) {
    val c = ZarditThemeTokens.colors
    val kind = remember(item.id, item.platform, item.fileName) { historyMediaKind(item) }
    val thumbFile = remember(item.thumbnailPath) {
        item.thumbnailPath?.let { File(it) }?.takeIf { it.isFile }
    }
    val typeIcon = when (kind) {
        HistoryFilter.AUDIO -> Icons.Rounded.Audiotrack
        HistoryFilter.IMAGE -> Icons.Rounded.Image
        HistoryFilter.SUBS -> Icons.Rounded.Subtitles
        else -> Icons.Rounded.VideoLibrary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface2),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbFile != null) {
            AsyncImage(
                model = thumbFile,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                colorFilter = if (missingFile) GrayscaleFilter else null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (missingFile) Modifier.alpha(0.45f) else Modifier),
            )
            if (showTypeBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = typeIcon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        } else {
            Icon(
                imageVector = typeIcon,
                contentDescription = null,
                tint = if (missingFile) c.textTertiary else c.accent,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
internal fun HistoryTab(
    items: List<HistoryItem>,
    onOpen: (HistoryItem) -> Unit,
    onShare: (HistoryItem) -> Unit,
    onRemove: (HistoryItem) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZarditThemeTokens.colors
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(items, filter, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        items.filter { item ->
            val kindOk = filter == HistoryFilter.ALL || historyMediaKind(item) == filter
            val searchOk = q.isEmpty() ||
                q in item.title.lowercase(Locale.US) ||
                q in item.platform.lowercase(Locale.US) ||
                q in item.qualityLabel.lowercase(Locale.US) ||
                q in item.savedLocation.lowercase(Locale.US)
            kindOk && searchOk
        }
    }

    val grouped = remember(filtered) {
        filtered.groupBy { formatDateSectionLabel(it.timestampMs) }
    }
    val totalSavedBytes = remember(filtered) {
        filtered.sumOf { it.fileSizeBytes ?: 0L }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Compact summary row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sizeText = if (totalSavedBytes > 0L) ZarditEngine.formatFileSize(totalSavedBytes) else "0 MB"
                    Text(
                        text = "${filtered.size} of ${items.size} saved · $sizeText",
                        style = MaterialTheme.typography.bodySmall.tabular().copy(fontSize = 13.5.sp),
                        fontWeight = FontWeight.Medium,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (items.isNotEmpty()) {
                        Text(
                            text = "Clear all",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.error,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onClearAll)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                // Clean search field
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surface)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = c.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search downloads…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textTertiary,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { searchQuery = "" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = c.textTertiary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Borderless single-row 5-column filter bar
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        HistoryFilter.entries.forEach { candidate ->
                            val active = filter == candidate
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) c.accentSoft else Color.Transparent)
                                    .clickable { filter = candidate },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = candidate.label,
                                    style = MaterialTheme.typography.labelMedium,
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
        }

        if (items.isEmpty() || filtered.isEmpty()) {
            item {
                Surface(
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface2),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = c.textTertiary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = if (items.isEmpty()) "No downloads yet" else "No matching downloads",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.text,
                        )
                        Text(
                            text = if (items.isEmpty()) {
                                "Saved videos, audio, images, and subtitles appear here."
                            } else {
                                "Try clearing your filter or search term."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            grouped.forEach { (dateLabel, groupItems) ->
                item(key = "hdr_$dateLabel") {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                items(groupItems, key = { it.id }) { item ->
                    Box(modifier = Modifier.animateItem()) {
                        HistoryEntryCard(
                            item = item,
                            onOpen = { onOpen(item) },
                            onShare = { onShare(item) },
                            onRemove = { onRemove(item) },
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun HistoryEntryCard(
    item: HistoryItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = ZarditThemeTokens.colors
    val context = LocalContext.current
    val isReadable by produceState(initialValue = item.contentUri != null, key1 = item.contentUri) {
        value = if (item.contentUri == null) {
            false
        } else {
            withContext(Dispatchers.IO) { isMediaUriReadable(context, item.contentUri) }
        }
    }
    val missingFile = item.contentUri != null && !isReadable

    Surface(
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                HistoryThumbnailBox(
                    item = item,
                    missingFile = missingFile,
                    showTypeBadge = true,
                    modifier = Modifier
                        .width(96.dp)
                        .height(68.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val sizePart = item.fileSizeBytes?.let { " · ${ZarditEngine.formatFileSize(it)}" }.orEmpty()
                    Text(
                        text = "${item.platform.substringBefore(" · ")} · ${item.qualityLabel}$sizePart",
                        style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 12.sp),
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = c.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (missingFile) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = c.warning,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "File moved or removed",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                fontWeight = FontWeight.Medium,
                                color = c.warning,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = item.savedLocation,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            color = c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 10.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(c.border),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.contentUri != null) {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface2)
                            .clickable(onClick = onOpen)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = c.text,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Open",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.text,
                            maxLines = 1,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface2)
                            .clickable(onClick = onShare)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = c.text,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.text,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove '${item.title}' from history",
                        tint = c.textTertiary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}
