package io.github.cptmaverick_22.zardit.downloader

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebSettings
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.HistoryStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap

internal object MediaTransfer {
    private val cancelledDirectIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun markCancelled(processId: String) {
        cancelledDirectIds.add(processId)
    }

    fun isCancelled(processId: String?): Boolean =
        processId != null && processId in cancelledDirectIds

    fun clearCancelled(processId: String) {
        cancelledDirectIds.remove(processId)
    }

    fun openSafePublicConnection(
        startUrl: String,
        method: String = "GET",
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 10_000,
        headers: Map<String, String> = emptyMap(),
        cookieJar: MutableMap<String, String>? = null,
    ): Pair<HttpURLConnection, String> {
        var currentUrl = ZarditParser.canonicalizeMediaUrl(startUrl)
        repeat(6) {
            if (!ZarditParser.isSafePublicUrl(currentUrl, resolveDns = true)) {
                throw SecurityException("Unsafe URL refused.")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (cookieJar != null && cookieJar.isNotEmpty() && "Cookie" !in headers) {
                    setRequestProperty(
                        "Cookie",
                        cookieJar.entries.joinToString("; ") { "${it.key}=${it.value}" },
                    )
                }
            }
            val code = conn.responseCode
            if (cookieJar != null) {
                conn.headerFields["Set-Cookie"]?.forEach { rawCookie ->
                    val nv = rawCookie.substringBefore(';').trim()
                    val eq = nv.indexOf('=')
                    if (eq > 0) {
                        cookieJar[nv.substring(0, eq).trim()] = nv.substring(eq + 1).trim()
                    }
                }
            }
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (loc.isBlank()) throw IOException("Redirect without Location header.")
                currentUrl = if (loc.startsWith("http", ignoreCase = true)) {
                    loc
                } else {
                    URL(URL(currentUrl), loc).toString()
                }
                return@repeat
            }
            return conn to currentUrl
        }
        throw IOException("Too many redirects.")
    }

    fun parseRetryAfterMs(conn: HttpURLConnection, fallbackMs: Long = 10 * 60_000L): Long {
        val sec = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
        return if (sec != null && sec > 0L) (sec * 1000L).coerceAtMost(30 * 60_000L) else fallbackMs
    }

    fun genuineBrowserUserAgent(context: Context?): String {
        val fallback = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36"
        if (context == null) return fallback
        return runCatching {
            WebSettings.getDefaultUserAgent(context.applicationContext)
                .replace("; wv", "")
                .ifBlank { fallback }
        }.getOrDefault(fallback)
    }

    fun probeUrlSize(url: String): Long? {
        runCatching {
            val (conn, _) = openSafePublicConnection(
                url,
                method = "HEAD",
                connectTimeoutMs = 3000,
                readTimeoutMs = 3000,
                headers = mapOf("User-Agent" to "Mozilla/5.0"),
            )
            try {
                if (conn.responseCode in 200..299) {
                    val len = conn.contentLengthLong
                    if (len > 0L) return len
                }
            } finally {
                conn.disconnect()
            }
        }
        return runCatching {
            val (conn, _) = openSafePublicConnection(
                url,
                method = "GET",
                connectTimeoutMs = 3000,
                readTimeoutMs = 3000,
                headers = mapOf("User-Agent" to "Mozilla/5.0", "Range" to "bytes=0-0"),
            )
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val contentRange = conn.getHeaderField("Content-Range") ?: return@runCatching null
                val total = contentRange.substringAfterLast("/").trim().toLongOrNull()
                if (total != null && total > 0L) total else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun findExistingDownload(
        context: Context,
        mediaId: String,
        qualityTag: String,
        extension: String,
        treeUri: Uri?,
    ): String? {
        if (mediaId.isBlank()) return null
        val qualityMarker = "[$qualityTag]"

        if (treeUri != null) {
            val dir = DocumentFile.fromTreeUri(context, treeUri)
            val match = dir?.listFiles()?.firstOrNull { file ->
                val name = file.name ?: return@firstOrNull false
                file.isFile && ZarditParser.matchesExistingDownloadName(name, mediaId, qualityTag, extension)
            }
            if (match != null) {
                return "${dir.name ?: "Custom folder"}/${match.name}"
            }
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
            val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%Zardit%", "%$qualityMarker%[%.$extension")
            runCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0) ?: continue
                        if (ZarditParser.matchesExistingDownloadName(name, mediaId, qualityTag, extension)) {
                            return "Downloads/Zardit/$name"
                        }
                    }
                }
            }
            return null
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Zardit",
            )
            val match = dir.listFiles()?.firstOrNull { file ->
                file.isFile && ZarditParser.matchesExistingDownloadName(file.name, mediaId, qualityTag, extension)
            }
            return match?.let { "Downloads/Zardit/${it.name}" }
        }
    }

    fun findExistingSubtitle(
        context: Context,
        mediaFileName: String,
        subtitleLang: String,
        treeUri: Uri?,
        autoSuffix: Boolean = false,
    ): String? {
        if (mediaFileName.isBlank() || subtitleLang.isBlank()) return null
        if (treeUri != null) {
            val dir = DocumentFile.fromTreeUri(context, treeUri)
            val match = dir?.listFiles()?.firstOrNull { file ->
                val name = file.name ?: return@firstOrNull false
                file.isFile && file.length() > 0L &&
                    ZarditParser.matchesExistingSubtitleName(name, mediaFileName, subtitleLang, autoSuffix)
            }
            return match?.let { "${dir.name ?: "Custom folder"}/${it.name}" }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val stem = File(mediaFileName).nameWithoutExtension
            val suffix = if (autoSuffix) "${subtitleLang.trim()}.auto" else subtitleLang.trim()
            val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.SIZE)
            val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%Zardit%", "$stem.$suffix.%")
            runCatching {
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0) ?: continue
                        val size = cursor.getLong(1)
                        if (size > 0L && ZarditParser.matchesExistingSubtitleName(name, mediaFileName, subtitleLang, autoSuffix)) {
                            return "Downloads/Zardit/$name"
                        }
                    }
                }
            }
            return null
        }
        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Zardit",
        )
        val match = dir.listFiles()?.firstOrNull { file ->
            file.isFile && file.length() > 0L &&
                ZarditParser.matchesExistingSubtitleName(file.name, mediaFileName, subtitleLang, autoSuffix)
        }
        return match?.let { "Downloads/Zardit/${it.name}" }
    }

    fun prepareCoverArtFile(workDir: File, coverUrl: String?): File? {
        if (coverUrl.isNullOrBlank()) return null
        val target = File(workDir, "cover_art.jpg")
        return runCatching {
            val (conn, _) = openSafePublicConnection(
                coverUrl,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 10_000,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36",
                ),
            )
            try {
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { input ->
                        val buf = ByteArray(16 * 1024)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > 8 * 1024 * 1024) return@runCatching null
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    if (bytes.size >= 128) {
                        target.writeBytes(bytes)
                        return@runCatching target
                    }
                }
            } finally {
                conn.disconnect()
            }
            null
        }.getOrNull()
    }

    fun downloadDirectHttp(
        fileUrl: String,
        destFile: File,
        progressStart: Float = 5f,
        progressSpan: Float = 90f,
        processId: String? = null,
        allowResume: Boolean = false,
        onProgress: (Float, String) -> Unit,
    ) {
        val existingBytes = if (allowResume && destFile.isFile) destFile.length() else 0L
        val lower = fileUrl.lowercase(Locale.US)
        val headers = buildMap {
            put("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
            if ("instagram" in lower || "cdninstagram" in lower) {
                put("Referer", "https://www.instagram.com/")
            } else if ("facebook" in lower || "fbcdn" in lower) {
                put("Referer", "https://www.facebook.com/")
            }
            if (existingBytes > 0L) {
                put("Range", "bytes=$existingBytes-")
            }
        }
        val (conn, _) = openSafePublicConnection(
            fileUrl,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 20_000,
            headers = headers,
        )
        try {
            val code = conn.responseCode
            if (code == 416 && existingBytes > 0L) {
                return
            }
            if (code !in 200..299) {
                throw IOException("HTTP $code downloading media.")
            }
            val appendMode = existingBytes > 0L && code == 206
            val contentLen = conn.contentLengthLong
            val total = if (contentLen > 0L) {
                if (appendMode) existingBytes + contentLen else contentLen
            } else {
                -1L
            }
            conn.inputStream.use { input ->
                FileOutputStream(destFile, appendMode).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var copied = if (appendMode) existingBytes else 0L
                    while (true) {
                        if (isCancelled(processId)) {
                            throw CancellationException("Download cancelled or paused.")
                        }
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        copied += read
                        if (total > 0L) {
                            val pct = (progressStart + (copied.toFloat() / total) * progressSpan).coerceIn(0f, 99f)
                            onProgress(pct, ZarditFlavor.formatProgressLine("", pct))
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    fun deleteSavedFile(context: Context, contentUriStr: String?): Boolean {
        if (contentUriStr.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(contentUriStr)
            when (uri.scheme) {
                "file" -> File(uri.path ?: return false).delete()
                "content" -> {
                    val deletedRows = runCatching {
                        context.contentResolver.delete(uri, null, null)
                    }.getOrDefault(0)
                    if (deletedRows > 0) {
                        true
                    } else {
                        DocumentFile.fromSingleUri(context, uri)?.delete() == true
                    }
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    fun downloadImage(
        context: Context,
        imageUrl: String,
        title: String,
        mediaId: String,
        format: ImageFormat,
        treeUri: Uri?,
        onProgress: (Float, String) -> Unit,
    ): SaveResult {
        val safeImageUrl = ZarditParser.canonicalizeMediaUrl(imageUrl)
        if (!ZarditParser.isSafePublicUrl(safeImageUrl)) {
            val parsed = runCatching { URI(safeImageUrl) }.getOrNull()
            DiagnosticLog.log(
                "ImgRefused",
                "len=${safeImageUrl.length} scheme=${parsed?.scheme} host=${parsed?.host} " +
                    "backslash=${'\\' in safeImageUrl} space=${' ' in safeImageUrl}",
            )
            error("Unsafe image URL refused.")
        }
        onProgress(15f, "15% · Using Flash on the image…")
        val (conn, _) = openSafePublicConnection(
            safeImageUrl,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            headers = buildMap {
                put("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
                val lower = safeImageUrl.lowercase(Locale.US)
                if ("instagram" in lower || "cdninstagram" in lower) {
                    put("Referer", "https://www.instagram.com/")
                } else if ("facebook" in lower || "fbcdn" in lower) {
                    put("Referer", "https://www.facebook.com/")
                }
            },
        )
        val rawBytes = try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code downloading image.")
            }
            val maxImageBytes = 50 * 1024 * 1024
            val declaredLen = conn.contentLengthLong
            if (declaredLen > maxImageBytes) {
                error("Image file exceeds 50 MB limit.")
            }
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxImageBytes) error("Image file exceeds 50 MB limit.")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
        onProgress(70f, "70% · Evolving image format…")

        val safeTitle = ZarditParser.sanitizeTitle(title, fallback = "image")
        val fileName = "$safeTitle [${format.id}] [$mediaId].${format.ext}"
        val tempFile = File(context.cacheDir, fileName)

        try {
            if (format == ImageFormat.ORIGINAL) {
                tempFile.writeBytes(rawBytes)
            } else {
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                    ?: error("Could not decode image.")
                val compressFormat = when (format) {
                    ImageFormat.PNG -> Bitmap.CompressFormat.PNG
                    ImageFormat.JPG -> Bitmap.CompressFormat.JPEG
                    ImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    ImageFormat.ORIGINAL -> Bitmap.CompressFormat.JPEG
                }
                tempFile.outputStream().use { out ->
                    bmp.compress(compressFormat, 92, out)
                }
                bmp.recycle()
            }
            onProgress(95f, "95% · Catching into Downloads…")
            return saveOutputFile(context, tempFile, DownloadMode.IMAGE, treeUri)
        } finally {
            tempFile.delete()
        }
    }

    fun saveOutputFile(
        context: Context,
        sourceFile: File,
        mode: DownloadMode,
        treeUri: Uri?,
    ): SaveResult {
        val mimeType = when (sourceFile.extension.lowercase(Locale.US)) {
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "jpg", "jpeg" -> "image/jpeg"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            "ass", "ssa", "ttml", "lrc", "sbv", "srv1", "srv2", "srv3" -> "application/octet-stream"
            else -> when (mode) {
                DownloadMode.AUDIO -> "audio/*"
                DownloadMode.IMAGE -> "image/*"
                DownloadMode.VIDEO, DownloadMode.MIXED -> "video/*"
            }
        }

        if (treeUri != null) {
            val dir = DocumentFile.fromTreeUri(context, treeUri)
                ?: error("Selected folder is no longer accessible.")
            val created = dir.createFile(mimeType, sourceFile.name)
                ?: error("Could not create file in ${dir.name ?: "selected folder"}.")
            context.contentResolver.openOutputStream(created.uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Could not write to selected folder.")
            val folderName = dir.name?.ifBlank { null } ?: "Custom folder"
            return SaveResult(
                fileName = sourceFile.name,
                savedLocation = "$folderName/${sourceFile.name}",
                contentUri = created.uri.toString(),
                fileSizeBytes = sourceFile.length().takeIf { it > 0L },
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/Zardit",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create file in Downloads/Zardit.")
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Could not write to Downloads/Zardit.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return SaveResult(
                fileName = sourceFile.name,
                savedLocation = "Downloads/Zardit/${sourceFile.name}",
                contentUri = uri.toString(),
                fileSizeBytes = sourceFile.length().takeIf { it > 0L },
            )
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Zardit",
            ).apply { mkdirs() }
            val dest = File(dir, sourceFile.name)
            sourceFile.copyTo(dest, overwrite = true)
            val contentUri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest).toString()
            }.getOrDefault(Uri.fromFile(dest).toString())
            return SaveResult(
                fileName = sourceFile.name,
                savedLocation = "Downloads/Zardit/${sourceFile.name}",
                contentUri = contentUri,
                fileSizeBytes = sourceFile.length().takeIf { it > 0L },
            )
        }
    }

    fun cacheHistoryThumbnail(
        context: Context,
        historyId: String,
        thumbnailUrl: String?,
    ): String? {
        if (thumbnailUrl.isNullOrBlank()) return null
        val safeName = historyId.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80)
        val outFile = File(HistoryStore.thumbnailsDir(context), "$safeName.jpg")
        return runCatching {
            val lower = thumbnailUrl.lowercase(Locale.US)
            val headers = buildMap {
                put("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
                if ("instagram" in lower || "cdninstagram" in lower) {
                    put("Referer", "https://www.instagram.com/")
                } else if ("facebook" in lower || "fbcdn" in lower) {
                    put("Referer", "https://www.facebook.com/")
                }
            }
            val (conn, _) = openSafePublicConnection(
                thumbnailUrl,
                connectTimeoutMs = 5000,
                readTimeoutMs = 8000,
                headers = headers,
            )
            val raw = try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val buf = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                conn.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > 3 * 1024 * 1024) break
                        out.write(buf, 0, n)
                    }
                }
                out.toByteArray()
            } finally {
                conn.disconnect()
            }
            if (raw.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            val sample = generateSequence(1) { it * 2 }
                .takeWhile { (maxDim / it) > 480 }
                .lastOrNull() ?: 1
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return null
            try {
                val scale = minOf(320f / bmp.width.coerceAtLeast(1), 320f / bmp.height.coerceAtLeast(1), 1f)
                val targetBmp = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        bmp,
                        (bmp.width * scale).toInt().coerceAtLeast(1),
                        (bmp.height * scale).toInt().coerceAtLeast(1),
                        true,
                    )
                } else {
                    bmp
                }
                try {
                    outFile.outputStream().use { stream ->
                        targetBmp.compress(Bitmap.CompressFormat.JPEG, 82, stream)
                    }
                } finally {
                    if (targetBmp !== bmp) targetBmp.recycle()
                }
            } finally {
                bmp.recycle()
            }
            outFile.absolutePath.takeIf { outFile.isFile && outFile.length() > 0L }
        }.getOrNull()
    }
}
