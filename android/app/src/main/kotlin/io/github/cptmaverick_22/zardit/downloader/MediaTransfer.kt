package io.github.cptmaverick_22.zardit.downloader

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebSettings
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.HistoryStore
import io.github.cptmaverick_22.zardit.data.ZarditPrefs
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal object MediaTransfer {
    private const val IO_BUFFER_BYTES = 256 * 1024
    private const val PROBE_TIMEOUT_MS = 1_800
    private const val MAX_PROBE_CACHE_SIZE = 512
    internal const val PROBE_CACHE_TTL_MS = 10L * 60L * 1000L
    private const val MULTI_RANGE_MIN_BYTES = 4L * 1024L * 1024L
    private const val MULTI_RANGE_LARGE_BYTES = 24L * 1024L * 1024L
    private const val MULTI_RANGE_CHUNKS = 3
    private const val MULTI_RANGE_LARGE_CHUNKS = 4
    private const val MAX_MULTI_RANGE_CHUNKS = 6
    private val cancelledDirectIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    internal data class ProbeMeta(
        val size: Long,
        val acceptsRanges: Boolean,
        val cachedAtMs: Long,
    )

    internal fun isProbeFresh(meta: ProbeMeta, nowMs: Long = System.currentTimeMillis()): Boolean {
        val age = nowMs - meta.cachedAtMs
        return age in 0L..PROBE_CACHE_TTL_MS
    }

    internal fun resolveMultiRangeChunks(totalBytes: Long, maxChunks: Int): Int {
        val clampedMax = maxChunks.coerceIn(2, MAX_MULTI_RANGE_CHUNKS)
        return when {
            totalBytes >= MULTI_RANGE_LARGE_BYTES -> maxOf(MULTI_RANGE_LARGE_CHUNKS, clampedMax).coerceAtMost(MAX_MULTI_RANGE_CHUNKS)
            totalBytes >= MULTI_RANGE_MIN_BYTES -> MULTI_RANGE_CHUNKS.coerceAtMost(clampedMax)
            else -> 1
        }
    }

    internal fun jitteredBackoffMs(baseMs: Long, attempt: Int): Long {
        // Deterministic-safe +/-15% jitter avoids synchronized retry bursts on 429/503 CDNs.
        val spread = (baseMs * 0.15).toLong().coerceAtLeast(1L)
        val delta = ((System.nanoTime() xor (attempt.toLong() * 31L)) and 0x7FFF_FFFFL) % (spread * 2L + 1L)
        return (baseMs - spread + delta).coerceAtLeast(100L)
    }

    private val probeCache: MutableMap<String, ProbeMeta> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, ProbeMeta>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, ProbeMeta>?): Boolean =
                size > MAX_PROBE_CACHE_SIZE
        },
    )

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
        val canonicalInitialUrl = currentUrl
        repeat(6) {
            if (!ZarditParser.isSafePublicUrl(currentUrl, resolveDns = true)) {
                throw SecurityException("Unsafe URL refused.")
            }
            val allowSensitiveOnHop = ZarditParser.shouldPreserveSensitiveHeadersOnRedirect(
                canonicalInitialUrl,
                currentUrl,
            )
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                var hasCookieHeader = false
                headers.forEach { (k, v) ->
                    val isSensitive = k.equals("Cookie", ignoreCase = true) ||
                        k.equals("Authorization", ignoreCase = true)
                    if (isSensitive) {
                        if (allowSensitiveOnHop) {
                            setRequestProperty(k, v)
                            if (k.equals("Cookie", ignoreCase = true)) hasCookieHeader = true
                        }
                    } else {
                        setRequestProperty(k, v)
                    }
                }
                if (cookieJar != null && cookieJar.isNotEmpty() && !hasCookieHeader && allowSensitiveOnHop) {
                    setRequestProperty(
                        "Cookie",
                        cookieJar.entries.joinToString("; ") { "${it.key}=${it.value}" },
                    )
                }
            }
            val code = conn.responseCode
            if (cookieJar != null && allowSensitiveOnHop) {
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

    internal fun computeChunkRanges(totalBytes: Long, chunks: Int): List<Pair<Long, Long>> {
        if (totalBytes <= 0L) return emptyList()
        val count = chunks.coerceAtLeast(1).toLong().coerceAtMost(totalBytes)
        val chunkSize = totalBytes / count
        val ranges = ArrayList<Pair<Long, Long>>(count.toInt())
        var start = 0L
        for (i in 0 until count.toInt()) {
            val end = if (i == count.toInt() - 1) totalBytes - 1L else (start + chunkSize - 1L)
            ranges += start to end
            start = end + 1L
        }
        return ranges
    }

    private fun isManifestStreamUrl(url: String): Boolean {
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.US) }
            .getOrElse { url.substringBefore('?').lowercase(Locale.US) }
        return path.endsWith(".m3u8") || path.endsWith(".mpd")
    }

    private fun rememberProbeMeta(url: String, size: Long, acceptsRanges: Boolean) {
        if (size <= 0L) return
        probeCache[url] = ProbeMeta(
            size = size,
            acceptsRanges = acceptsRanges,
            cachedAtMs = System.currentTimeMillis(),
        )
    }

    private fun getFreshProbeMeta(url: String): ProbeMeta? {
        val entry = probeCache[url] ?: return null
        if (isProbeFresh(entry)) return entry
        probeCache.remove(url)
        return null
    }

    fun probeUrlSize(url: String): Long? {
        if (url.isBlank() || isManifestStreamUrl(url)) return null
        getFreshProbeMeta(url)?.let { return it.size }

        runCatching {
            val (conn, _) = openSafePublicConnection(
                url,
                method = "HEAD",
                connectTimeoutMs = PROBE_TIMEOUT_MS,
                readTimeoutMs = PROBE_TIMEOUT_MS,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0",
                    "Accept-Encoding" to "identity",
                ),
            )
            try {
                if (conn.responseCode in 200..299) {
                    val len = conn.contentLengthLong
                    val acceptsRanges = conn.getHeaderField("Accept-Ranges")
                        ?.trim()
                        .equals("bytes", ignoreCase = true)
                    if (len > 0L) {
                        rememberProbeMeta(url, len, acceptsRanges)
                        return len
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        return runCatching {
            val (conn, _) = openSafePublicConnection(
                url,
                method = "GET",
                connectTimeoutMs = PROBE_TIMEOUT_MS,
                readTimeoutMs = PROBE_TIMEOUT_MS,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0",
                    "Accept-Encoding" to "identity",
                    "Range" to "bytes=0-0",
                ),
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) return@runCatching null
                val contentRange = conn.getHeaderField("Content-Range") ?: return@runCatching null
                val total = contentRange.substringAfterLast("/").trim().toLongOrNull()
                if (total != null && total > 0L) {
                    rememberProbeMeta(url, total, acceptsRanges = code == 206)
                    total
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun probeUrlSizesBatch(urls: Collection<String>, maxWorkers: Int = 4): Map<String, Long?> {
        val unique = urls.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Long?>(unique.size)
        val pending = ArrayList<String>()
        for (u in unique) {
            val cached = getFreshProbeMeta(u)
            if (cached != null) {
                out[u] = cached.size
            } else if (!isManifestStreamUrl(u)) {
                pending += u
            } else {
                out[u] = null
            }
        }
        if (pending.size <= 1) {
            for (u in pending) {
                out[u] = probeUrlSize(u)
            }
            return out
        }
        val pool = Executors.newFixedThreadPool(minOf(maxWorkers.coerceAtLeast(1), pending.size))
        try {
            val futures = pending.map { u -> u to pool.submit<Long?> { probeUrlSize(u) } }
            for ((u, fut) in futures) {
                out[u] = runCatching { fut.get() }.getOrNull()
            }
        } finally {
            pool.shutdown()
        }
        return out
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

    private fun cropBitmapToSquare(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        if (side <= 0 || src.width == src.height) return src
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        return Bitmap.createBitmap(src, left, top, side, side)
    }

    private fun throttleTransferIfNeeded(bytesSoFar: Long, startedAtMs: Long, rateLimitMbps: Int) {
        if (rateLimitMbps <= 0) return
        val bytesPerMs = (rateLimitMbps.toLong() * 1024L * 1024L) / 1000L
        if (bytesPerMs <= 0L) return
        val targetElapsedMs = bytesSoFar / bytesPerMs
        val actualElapsedMs = System.currentTimeMillis() - startedAtMs
        val waitMs = (targetElapsedMs - actualElapsedMs).coerceAtMost(1_000L)
        if (waitMs > 0L) {
            runCatching { Thread.sleep(waitMs) }
        }
    }

    fun prepareCoverArtFile(workDir: File, coverUrl: String?, cropSquare: Boolean = false): File? {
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
                        if (!cropSquare && Mp4CoverArt.detectImageTypeCode(bytes) != null) {
                            target.writeBytes(bytes)
                            return@runCatching target
                        }
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            val outBmp = if (cropSquare) cropBitmapToSquare(bmp) else bmp
                            try {
                                FileOutputStream(target).use { out ->
                                    outBmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                                }
                                if (target.isFile && target.length() >= 128L) {
                                    return@runCatching target
                                }
                            } finally {
                                if (outBmp !== bmp) outBmp.recycle()
                                bmp.recycle()
                            }
                        } else if (Mp4CoverArt.detectImageTypeCode(bytes) != null) {
                            target.writeBytes(bytes)
                            return@runCatching target
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            null
        }.getOrNull()
    }

    private fun sleepWithCancel(processId: String?, delayMs: Long) {
        var remaining = delayMs
        while (remaining > 0L) {
            if (isCancelled(processId)) {
                throw CancellationException("Download cancelled or paused.")
            }
            val chunk = minOf(remaining, 200L)
            Thread.sleep(chunk)
            remaining -= chunk
        }
    }

    private fun tryMultiRangeDirectHttp(
        fileUrl: String,
        destFile: File,
        baseHeaders: Map<String, String>,
        progressStart: Float,
        progressSpan: Float,
        processId: String?,
        maxChunks: Int,
        onProgress: (Float, String) -> Unit,
    ): Boolean {
        val lower = fileUrl.lowercase(Locale.US)
        if ("instagram" in lower || "cdninstagram" in lower || "facebook" in lower || "fbcdn" in lower || isManifestStreamUrl(fileUrl)) {
            return false
        }

        val cachedMeta = getFreshProbeMeta(fileUrl)
        val headInfo = if (cachedMeta != null && cachedMeta.acceptsRanges && cachedMeta.size >= MULTI_RANGE_MIN_BYTES) {
            cachedMeta.size
        } else if (cachedMeta != null && !cachedMeta.acceptsRanges) {
            return false
        } else {
            runCatching {
                val (conn, _) = openSafePublicConnection(
                    fileUrl,
                    method = "HEAD",
                    connectTimeoutMs = PROBE_TIMEOUT_MS,
                    readTimeoutMs = PROBE_TIMEOUT_MS,
                    headers = baseHeaders,
                )
                try {
                    if (conn.responseCode in 200..299) {
                        val acceptRanges = conn.getHeaderField("Accept-Ranges")
                            ?.trim()
                            .equals("bytes", ignoreCase = true)
                        val len = conn.contentLengthLong
                        if (len > 0L) {
                            rememberProbeMeta(fileUrl, len, acceptRanges)
                        }
                        if (acceptRanges && len >= MULTI_RANGE_MIN_BYTES) len else null
                    } else {
                        null
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: return false
        }

        val chunkCount = resolveMultiRangeChunks(headInfo, maxChunks)
        val ranges = computeChunkRanges(headInfo, chunkCount)
        if (ranges.size < 2) return false

        val partFile = File(destFile.parentFile, ".${destFile.name}.mrpart")
        partFile.delete()
        val copied = AtomicLong(0L)
        val aborted = AtomicBoolean(false)
        val failureRef = AtomicReference<Throwable?>(null)
        val progressLock = Any()
        var lastReportedMs = 0L

        val pool = Executors.newFixedThreadPool(ranges.size)
        try {
            RandomAccessFile(partFile, "rw").use { raf ->
                raf.setLength(headInfo)
            }
            val futures = ranges.map { (rangeStart, rangeEnd) ->
                pool.submit {
                    var offset = rangeStart
                    var lastErr: Throwable? = null
                    val maxAttempts = 2
                    for (attempt in 1..maxAttempts) {
                        if (aborted.get() || isCancelled(processId)) {
                            throw CancellationException("Download cancelled or paused.")
                        }
                        val chunkHeaders = HashMap(baseHeaders).apply {
                            put("Range", "bytes=$offset-$rangeEnd")
                        }
                        try {
                            val (conn, _) = openSafePublicConnection(
                                fileUrl,
                                connectTimeoutMs = 10_000,
                                readTimeoutMs = 20_000,
                                headers = chunkHeaders,
                            )
                            try {
                                if (conn.responseCode != 206) {
                                    throw IOException("Range unsupported for chunk (HTTP ${conn.responseCode}).")
                                }
                                conn.inputStream.use { input ->
                                    RandomAccessFile(partFile, "rw").use { raf ->
                                        raf.seek(offset)
                                        val buf = ByteArray(IO_BUFFER_BYTES)
                                        while (offset <= rangeEnd) {
                                            if (aborted.get() || isCancelled(processId)) {
                                                throw CancellationException("Download cancelled or paused.")
                                            }
                                            val maxRead = minOf(buf.size.toLong(), (rangeEnd - offset) + 1L).toInt()
                                            val read = input.read(buf, 0, maxRead)
                                            if (read <= 0) break
                                            raf.write(buf, 0, read)
                                            offset += read
                                            val totalDone = copied.addAndGet(read.toLong())
                                            val now = System.currentTimeMillis()
                                            synchronized(progressLock) {
                                                if (now - lastReportedMs >= 100L || totalDone >= headInfo) {
                                                    lastReportedMs = now
                                                    val pct = (progressStart + (totalDone.toFloat() / headInfo) * progressSpan)
                                                        .coerceIn(0f, 99f)
                                                    onProgress(pct, ZarditFlavor.formatProgressLine("", pct))
                                                }
                                            }
                                        }
                                    }
                                }
                            } finally {
                                conn.disconnect()
                            }
                            if (offset > rangeEnd) {
                                lastErr = null
                                break
                            }
                            throw IOException("Short read on chunk $rangeStart-$rangeEnd")
                        } catch (t: Throwable) {
                            if (t is CancellationException) throw t
                            lastErr = t
                            if (attempt < maxAttempts) {
                                sleepWithCancel(processId, 400L)
                            }
                        }
                    }
                    if (lastErr != null) throw lastErr
                }
            }
            for (f in futures) {
                try {
                    f.get()
                } catch (t: Throwable) {
                    val cause = t.cause ?: t
                    aborted.set(true)
                    failureRef.compareAndSet(null, cause)
                }
            }
            val err = failureRef.get()
            if (err is CancellationException) throw err
            if (err != null) {
                partFile.delete()
                return false
            }
            if (!partFile.isFile || partFile.length() != headInfo) {
                partFile.delete()
                return false
            }
            destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            return true
        } finally {
            pool.shutdownNow()
            if (partFile.exists() && partFile != destFile) {
                runCatching { partFile.delete() }
            }
        }
    }

    fun downloadDirectHttp(
        fileUrl: String,
        destFile: File,
        progressStart: Float = 5f,
        progressSpan: Float = 90f,
        processId: String? = null,
        allowResume: Boolean = false,
        multiRange: Boolean = false,
        maxChunks: Int = MULTI_RANGE_LARGE_CHUNKS,
        onProgress: (Float, String) -> Unit,
    ) {
        val lower = fileUrl.lowercase(Locale.US)
        val baseHeaders = buildMap {
            put("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
            put("Accept-Encoding", "identity")
            if ("instagram" in lower || "cdninstagram" in lower) {
                put("Referer", "https://www.instagram.com/")
            } else if ("facebook" in lower || "fbcdn" in lower) {
                put("Referer", "https://www.facebook.com/")
            }
        }

        val initialExisting = if (allowResume && destFile.isFile) destFile.length() else 0L
        if (multiRange && initialExisting == 0L) {
            if (tryMultiRangeDirectHttp(fileUrl, destFile, baseHeaders, progressStart, progressSpan, processId, maxChunks, onProgress)) {
                return
            }
        }

        val retryBackoffMs = longArrayOf(400L, 1_200L, 2_800L)
        var lastError: Throwable? = null
        for (attempt in 0..retryBackoffMs.size) {
            if (isCancelled(processId)) {
                throw CancellationException("Download cancelled or paused.")
            }
            val existingBytes = if ((allowResume || attempt > 0) && destFile.isFile) destFile.length() else 0L
            val headers = if (existingBytes > 0L) {
                HashMap(baseHeaders).apply { put("Range", "bytes=$existingBytes-") }
            } else {
                baseHeaders
            }
            try {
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
                        val ioErr = IOException("HTTP $code downloading media.")
                        if (code in setOf(408, 429, 500, 502, 503, 504) && attempt < retryBackoffMs.size) {
                            lastError = ioErr
                            sleepWithCancel(processId, jitteredBackoffMs(retryBackoffMs[attempt], attempt))
                            continue
                        }
                        throw ioErr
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
                            val buf = ByteArray(IO_BUFFER_BYTES)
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
                    return
                } finally {
                    conn.disconnect()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                lastError = ioe
                if (attempt < retryBackoffMs.size) {
                    DiagnosticLog.log("HttpRetry", "Attempt ${attempt + 1} failed (${ioe.message}); retrying…")
                    sleepWithCancel(processId, jitteredBackoffMs(retryBackoffMs[attempt], attempt))
                    continue
                }
                throw ioe
            }
        }
        throw (lastError ?: IOException("Failed downloading media."))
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
        val prefs = ZarditPrefs(context)
        val rateLimitMbps = prefs.getRateLimitMbps()
        val restrictAscii = prefs.isRestrictFilenamesEnabled()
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
            val startedAtMs = System.currentTimeMillis()
            conn.inputStream.use { input ->
                val buf = ByteArray(IO_BUFFER_BYTES)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxImageBytes) error("Image file exceeds 50 MB limit.")
                    out.write(buf, 0, n)
                    throttleTransferIfNeeded(total.toLong(), startedAtMs, rateLimitMbps)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
        onProgress(70f, "70% · Evolving image format…")

        val safeTitle = ZarditParser.sanitizeTitle(title, fallback = "image", restrictAscii = restrictAscii)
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
        organizeSubfolders: Boolean = ZarditPrefs(context).isOrganizeSubfoldersEnabled(),
        isSubtitleOnly: Boolean = false,
    ): SaveResult {
        val subfolder = if (organizeSubfolders) {
            ZarditParser.mediaSubfolderName(mode, isSubtitleOnly = isSubtitleOnly)
        } else {
            null
        }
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
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: error("Selected folder is no longer accessible.")
            val dir = if (subfolder != null) {
                rootDir.findFile(subfolder)?.takeIf { it.isDirectory }
                    ?: rootDir.createDirectory(subfolder)
                    ?: rootDir
            } else {
                rootDir
            }
            val created = dir.createFile(mimeType, sourceFile.name)
                ?: error("Could not create file in ${dir.name ?: "selected folder"}.")
            context.contentResolver.openOutputStream(created.uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out, IO_BUFFER_BYTES) }
            } ?: error("Could not write to selected folder.")
            val folderName = dir.name?.ifBlank { null } ?: "Custom folder"
            return SaveResult(
                fileName = sourceFile.name,
                savedLocation = "$folderName/${sourceFile.name}",
                contentUri = created.uri.toString(),
                fileSizeBytes = sourceFile.length().takeIf { it > 0L },
            )
        }

        val relFolder = if (subfolder != null) "Zardit/$subfolder" else "Zardit"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$relFolder",
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create file in Downloads/$relFolder.")
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out, IO_BUFFER_BYTES) }
            } ?: error("Could not write to Downloads/$relFolder.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return SaveResult(
                fileName = sourceFile.name,
                savedLocation = "Downloads/$relFolder/${sourceFile.name}",
                contentUri = uri.toString(),
                fileSizeBytes = sourceFile.length().takeIf { it > 0L },
            )
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                relFolder,
            ).apply { mkdirs() }
            val dest = File(dir, sourceFile.name)
            sourceFile.copyTo(dest, overwrite = true)
            runCatching {
                MediaScannerConnection.scanFile(
                    context.applicationContext,
                    arrayOf(dest.absolutePath),
                    arrayOf(mimeType),
                    null,
                )
            }
            val contentUri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest).toString()
            }.getOrDefault(Uri.fromFile(dest).toString())
            return SaveResult(
                fileName = sourceFile.name,
                savedLocation = "Downloads/$relFolder/${sourceFile.name}",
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
