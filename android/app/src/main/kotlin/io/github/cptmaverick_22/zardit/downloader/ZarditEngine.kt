package io.github.cptmaverick_22.zardit.downloader

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.FacebookAuth
import io.github.cptmaverick_22.zardit.data.HistoryStore
import io.github.cptmaverick_22.zardit.data.InstagramAuth
import io.github.cptmaverick_22.zardit.downloader.ZarditParser.unescapeJsonUrl
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

object ZarditEngine {

    val defaultAudioOptions = listOf(
        AudioOption("orig_m4a", "Best Audio", "M4A / AAC · Native quality", null, isOriginal = true),
        AudioOption("compact_m4a", "Compact Audio", "M4A · Smaller file", 128, isOriginal = false),
    )

    val ffmpegAudioOptions = listOf(
        AudioOption(
            id = "mp3_320",
            label = "320 kbps MP3",
            subtitle = "MP3 · Maximum quality + cover art (FFmpeg)",
            bitrateKbps = 320,
            isOriginal = false,
            requiresFfmpeg = true,
            ext = "mp3",
        ),
        AudioOption(
            id = "mp3_256",
            label = "256 kbps MP3",
            subtitle = "MP3 · High quality + cover art (FFmpeg)",
            bitrateKbps = 256,
            isOriginal = false,
            requiresFfmpeg = true,
            ext = "mp3",
        ),
        AudioOption(
            id = "mp3_192",
            label = "192 kbps MP3",
            subtitle = "MP3 · Balanced quality + cover art (FFmpeg)",
            bitrateKbps = 192,
            isOriginal = false,
            requiresFfmpeg = true,
            ext = "mp3",
        ),
        AudioOption(
            id = "mp3_128",
            label = "128 kbps MP3",
            subtitle = "MP3 · Compact size + cover art (FFmpeg)",
            bitrateKbps = 128,
            isOriginal = false,
            requiresFfmpeg = true,
            ext = "mp3",
        ),
    )

    val allAudioOptions: List<AudioOption> = defaultAudioOptions + ffmpegAudioOptions

    fun findAudioOption(audioId: String?): AudioOption? =
        allAudioOptions.find { it.id == audioId }

    fun audioOptionsWithAddon(context: Context, base: List<AudioOption>, durationSec: Int = 0): List<AudioOption> {
        if (base.isEmpty() || !FfmpegAddonManager.isInstalled(context)) return base
        val existingIds = base.map { it.id }.toSet()
        val extras = ffmpegAudioOptions
            .filter { it.id !in existingIds }
            .map { opt ->
                val est = if (opt.bitrateKbps != null && durationSec > 0) {
                    (durationSec.toLong() * opt.bitrateKbps.toLong() * 1000L) / 8L
                } else {
                    null
                }
                opt.copy(approxSizeBytes = est)
            }
        return base + extras
    }

    private val rateLimitLock = Any()
    @Volatile
    private var igRateLimitedUntilMs: Long = 0L
    @Volatile
    private var fbRateLimitedUntilMs: Long = 0L
    @Volatile
    private var threadsRateLimitedUntilMs: Long = 0L
    @Volatile
    private var lastMetaFetchMs: Long = 0L
    private val cancelledDirectIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun throttleMetaFetch(minGapMs: Long = 1_100L) {
        synchronized(rateLimitLock) {
            val now = System.currentTimeMillis()
            val elapsed = now - lastMetaFetchMs
            if (elapsed in 0 until minGapMs) {
                runCatching { Thread.sleep(minGapMs - elapsed) }
            }
            lastMetaFetchMs = System.currentTimeMillis()
        }
    }

    private fun openSafePublicConnection(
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

    private fun parseRetryAfterMs(conn: HttpURLConnection, fallbackMs: Long = 10 * 60_000L): Long {
        val sec = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
        return if (sec != null && sec > 0L) (sec * 1000L).coerceAtMost(30 * 60_000L) else fallbackMs
    }

    private fun genuineBrowserUserAgent(context: Context?): String {
        val fallback = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36"
        if (context == null) return fallback
        return runCatching {
            WebSettings.getDefaultUserAgent(context.applicationContext)
                .replace("; wv", "")
                .ifBlank { fallback }
        }.getOrDefault(fallback)
    }

    private fun isIgRateLimitMessage(msg: String): Boolean {
        val low = msg.lowercase(Locale.US)
        return "try again later" in low ||
            "please wait a few minutes" in low ||
            "challenge_required" in low ||
            "feedback_required" in low ||
            "429" in low ||
            "rate limit" in low
    }

    fun isWifiConnected(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "avif", "gif")
    private val videoContainers = setOf("mp4", "webm", "mov", "mkv", "m3u8")

    fun isPlaylistUrl(url: String): Boolean = ZarditParser.isPlaylistUrl(url)

    fun fetchPreview(context: Context, url: String): MediaPreview {
        val rawUrl = url.trim()
        require(ZarditParser.isSafePublicUrl(rawUrl)) {
            "Enter a valid public http/https link (local or private network addresses are not allowed)."
        }
        if (ZarditParser.isUnsupportedRedditUrl(rawUrl)) {
            error("Reddit downloads were removed because Reddit now blocks automated access without login. Save Reddit videos directly in the official Reddit app.")
        }
        val cleanUrl = normalizeAndResolveUrl(rawUrl, context)
        DiagnosticLog.log("Fetch", "URL resolved: $cleanUrl")

        if (isPlaylistUrl(cleanUrl)) {
            fetchPlaylistPreview(cleanUrl)?.let { return it }
        }

        val earlyPlatform = detectPlatformName(cleanUrl)
        if (earlyPlatform == "Instagram" && "/p/" in cleanUrl.lowercase(Locale.US)) {
            throttleMetaFetch(1_100L)
            fetchCarouselOrSingleFromJson(context, cleanUrl, useIgCookies = false)?.let { return it }
        }

        val info = try {
            if (earlyPlatform == "Threads") {
                val now = System.currentTimeMillis()
                if (now < threadsRateLimitedUntilMs) {
                    throw IllegalStateException(
                        "Threads temporarily rate-limited requests (HTTP 429). Wait a few minutes before retrying.",
                    )
                }
                throttleMetaFetch(1_000L)
                fetchThreadsCarouselIfAny(context, cleanUrl)?.let { return it }
            } else if (earlyPlatform == "Instagram" || earlyPlatform == "Facebook") {
                throttleMetaFetch(1_100L)
            }
            fetchYtDlpJson(cleanUrl)
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            DiagnosticLog.log("getInfoError", msg)
            val platform = detectPlatformName(cleanUrl)
            val isIg = platform == "Instagram"
            val isFb = platform == "Facebook"
            val isThreads = platform == "Threads"
            val isRateLimited = isIgRateLimitMessage(msg)
            val isNoVideo = msg.contains("No video formats found", ignoreCase = true) ||
                msg.contains("no video in this post", ignoreCase = true) ||
                msg.contains("No video found", ignoreCase = true) ||
                msg.contains("HTTP Error 404", ignoreCase = true) ||
                msg.contains("HTTP Error 400", ignoreCase = true)

            if (isThreads) {
                if (isRateLimited) {
                    threadsRateLimitedUntilMs = System.currentTimeMillis() + 10 * 60_000L
                }
                // Try direct web-meta fallback once cleanly (skips immediately if 429 cooldown is active).
                fetchWebMetaFallback(cleanUrl, context)?.let { return it }
                if (System.currentTimeMillis() < threadsRateLimitedUntilMs || isRateLimited) {
                    throw IllegalStateException(
                        "Threads temporarily rate-limited requests (HTTP 429). Wait a few minutes before trying again.",
                    )
                }
            }

            if (isFb) {
                val now = System.currentTimeMillis()
                if (isRateLimited) {
                    fbRateLimitedUntilMs = now + 20 * 60_000L
                }
                val hasFb = FacebookAuth.hasSession(context) && now >= fbRateLimitedUntilMs
                if (hasFb && !isNoVideo) {
                    fetchWithFacebookCookies(context, cleanUrl)?.let { return it }
                }
                if (System.currentTimeMillis() < fbRateLimitedUntilMs) {
                    throw IllegalStateException(
                        "Facebook temporarily limited requests to protect your session. Wait 15–20 minutes before retrying.",
                    )
                }
                fetchFacebookHtmlFallback(context, cleanUrl, useFbCookies = hasFb)?.let { return it }
            }

            if (isIg) {
                val now = System.currentTimeMillis()
                if (isRateLimited) {
                    igRateLimitedUntilMs = now + 30 * 60_000L
                }
                // Always try unauthenticated public embed BEFORE touching user's Instagram account
                if (!isRateLimited) {
                    fetchInstagramEmbedFallback(cleanUrl, context)?.let { return it }
                }

                val hasIg = InstagramAuth.hasSession(context)
                if (hasIg) {
                    if (System.currentTimeMillis() < igRateLimitedUntilMs) {
                        throw IllegalStateException(
                            "Instagram temporarily limited requests to protect your account. Wait 15–30 minutes before fetching with your IG session, or use public links.",
                        )
                    }
                    if (!isNoVideo) {
                        fetchWithInstagramCookies(context, cleanUrl)?.let { return it }
                    }
                    if (System.currentTimeMillis() < igRateLimitedUntilMs) {
                        throw IllegalStateException(
                            "Instagram asked to slow down ('Try Again Later'). Paused IG account fetches to protect your account — wait a while before retrying.",
                        )
                    }
                    fetchInstagramViaWebView(context, cleanUrl)?.let { return it }
                } else if (isNoVideo) {
                    fetchImageFallback(context, cleanUrl, useIgCookies = false)?.let { return it }
                }
            } else if (!isFb && !isThreads && isNoVideo) {
                fetchImageFallback(context, cleanUrl, useIgCookies = false)?.let { return it }
            }

            if (msg.contains("generic", ignoreCase = true) || msg.contains("Unsupported URL", ignoreCase = true)) {
                fetchWebMetaFallback(cleanUrl, context)?.let { return it }
            }

            throw IllegalStateException(friendlyError(msg, isInstagram = isIg, isFacebook = isFb))
        }

        val formatsArr = info.optJSONArray("formats")
        val formatList = buildList {
            if (formatsArr != null) {
                for (i in 0 until formatsArr.length()) {
                    formatsArr.optJSONObject(i)?.let { add(it) }
                }
            }
        }
        val durationSec = info.optInt("duration", 0).coerceAtLeast(0)

        var bestAudioSize = formatList
            .filter { f -> jsonSafeString(f, "vcodec") == "none" && jsonSafeString(f, "acodec").let { it.isNotEmpty() && it != "none" } }
            .maxOfOrNull { f ->
                val raw = f.optLong("filesize", 0L).coerceAtLeast(f.optLong("filesize_approx", 0L))
                val tbr = f.optDouble("tbr", 0.0).toInt()
                if (raw > 0L) raw else if (durationSec > 0 && tbr > 0) (durationSec * tbr * 1000.0 / 8.0).toLong() else 0L
            } ?: 0L

        if (bestAudioSize <= 0L) {
            val audioUrl = formatList
                .filter { f ->
                    jsonSafeString(f, "vcodec") == "none" &&
                        jsonSafeString(f, "acodec").let { it.isNotEmpty() && it != "none" } &&
                        jsonSafeString(f, "url").isNotEmpty()
                }
                .maxByOrNull { f -> if (jsonSafeString(f, "ext").equals("m4a", ignoreCase = true)) 1 else 0 }
                ?.let { jsonSafeString(it, "url") }
            if (!audioUrl.isNullOrBlank()) {
                bestAudioSize = probeUrlSize(audioUrl) ?: 0L
            }
        }

        val heightBuckets = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)
        val bestByTier = mutableMapOf<Int, Pair<Int, VideoOption>>()
        val formatUrlsById = mutableMapOf<String, String>()
        for (f in formatList) {
            val ext = jsonSafeString(f, "ext").lowercase(Locale.US)
            val vcodec = jsonSafeString(f, "vcodec")
            val acodec = jsonSafeString(f, "acodec")
            val note = jsonSafeString(f, "format_note")
            val fWidth = f.optInt("width", 0)
            val fHeight = f.optInt("height", 0)
            val fTbr = f.optDouble("tbr", 0.0).toInt()
            val fId = jsonSafeString(f, "format_id")
            val fUrl = jsonSafeString(f, "url")
            if (fId.isNotEmpty() && fUrl.isNotEmpty()) {
                formatUrlsById[fId] = fUrl
            }
            if (ext in imageExts || ext == "mhtml" || vcodec == "none" || vcodec == "images") continue
            if ("storyboard" in note.lowercase(Locale.US)) continue
            if (vcodec.isBlank() && fHeight <= 0 && fWidth <= 0) continue

            val tier = classifyVideoTier(fWidth, fHeight, note, heightBuckets) ?: continue
            val isMp4 = ext == "mp4"
            val isH264 = vcodec.startsWith("avc1", ignoreCase = true) || vcodec.startsWith("h264", ignoreCase = true)
            val isHevc = vcodec.startsWith("hev1", ignoreCase = true) || vcodec.startsWith("hvc1", ignoreCase = true)
            val isVp9 = vcodec.startsWith("vp09", ignoreCase = true) || vcodec.startsWith("vp9", ignoreCase = true)
            val isAv1 = vcodec.startsWith("av01", ignoreCase = true) || vcodec.startsWith("av1", ignoreCase = true)
            val isMuxableCodec = isH264 || isHevc || isVp9 || isAv1
            val isMuxed = acodec != "none" && acodec.isNotBlank()
            val needsMux = !isMuxed

            // Media3 Mp4Muxer remuxes MP4 H.264, HEVC, VP9, and AV1 video-only DASH streams without FFmpeg
            if (needsMux && !(isMp4 && isMuxableCodec)) continue

            // Score: MP4 container first, H.264 > HEVC > VP9 > AV1 within the same tier, pre-muxed tie-breaker
            val score = (if (isMp4) 10_000 else 0) +
                (when {
                    isH264 -> 2_000
                    isHevc -> 1_500
                    isVp9 -> 1_000
                    isAv1 -> 500
                    else -> 0
                }) +
                (if (isMuxed) 400 else 0) +
                fTbr.coerceIn(0, 350)

            var videoBytes = f.optLong("filesize", 0L).coerceAtLeast(f.optLong("filesize_approx", 0L))
            if (videoBytes <= 0L && durationSec > 0 && fTbr > 0) {
                videoBytes = (durationSec * fTbr * 1000.0 / 8.0).toLong()
            }

            val existing = bestByTier[tier]
            if (existing == null || score > existing.first) {
                val approx = if (videoBytes > 0L) videoBytes + (if (needsMux) bestAudioSize else 0L) else null
                val codecHint = when {
                    isH264 -> "MP4 · H.264"
                    isHevc -> "MP4 · HEVC"
                    isVp9 -> "MP4 · VP9"
                    isAv1 -> "MP4 · AV1"
                    else -> "${ext.uppercase(Locale.US).ifBlank { "MP4" }} · Video"
                }
                val opt = VideoOption(
                    height = tier,
                    label = "${tier}p",
                    badge = qualityBadge(tier),
                    codecHint = codecHint,
                    approxSizeBytes = approx,
                    formatId = fId.takeIf { it.isNotBlank() },
                    needsAudioMux = needsMux,
                )
                bestByTier[tier] = score to opt
            }
        }

        // Probe size only for the winning format per tier when size wasn't in metadata
        var videoOptions = bestByTier.values
            .map { it.second }
            .sortedByDescending { it.height }
            .map { opt ->
                if (opt.approxSizeBytes != null || opt.formatId == null) {
                    opt
                } else {
                    val probed = formatUrlsById[opt.formatId]?.takeIf { it.startsWith("http") }?.let { probeUrlSize(it) }
                    val approx = probed?.let { it + (if (opt.needsAudioMux) bestAudioSize else 0L) }
                    opt.copy(approxSizeBytes = approx)
                }
            }

        val hasAnyVideoFormat = formatList.any { f ->
            val fExt = jsonSafeString(f, "ext").lowercase(Locale.US)
            val vc = jsonSafeString(f, "vcodec")
            val nl = jsonSafeString(f, "format_note").lowercase(Locale.US)
            val fh = f.optInt("height", 0)
            val fw = f.optInt("width", 0)
            fExt !in imageExts && fExt != "mhtml" && vc != "none" && vc != "images" &&
                "storyboard" !in nl && (vc.isNotBlank() || fh > 0 || fw > 0 || fExt in videoContainers)
        }
        val infoExt = jsonSafeString(info, "ext").lowercase(Locale.US)
        val infoUrl = jsonSafeString(info, "url")
        val infoThumb = jsonSafeString(info, "thumbnail")
        val isPureImage = (infoExt in imageExts) ||
            (videoOptions.isEmpty() && !hasAnyVideoFormat)

        val imageUrls = buildList {
            if (isPureImage && infoUrl.startsWith("http")) {
                add(infoUrl)
            } else {
                val thumb = infoThumb.takeIf { it.startsWith("http") }
                if (thumb != null) add(thumb)
            }
        }

        if (videoOptions.isEmpty() && !isPureImage) {
            // Pre-muxed MP4 fallback (e.g. Facebook sd/hd or Instagram formats with width=None, height=None)
            val candidates = formatList.filter { f ->
                jsonSafeString(f, "ext").lowercase(Locale.US) in videoContainers &&
                    jsonSafeString(f, "vcodec") != "none" &&
                    jsonSafeString(f, "url").isNotBlank()
            }
            val seenTiers = mutableSetOf<Int>()
            val parsedFallbacks = buildList<VideoOption> {
                for (f in candidates.reversed()) {
                    val fid = jsonSafeString(f, "format_id")
                    val fidLow = fid.lowercase(Locale.US)
                    val noteLow = jsonSafeString(f, "format_note").lowercase(Locale.US)
                    val tier = when {
                        fidLow in setOf("hd", "dash_hd") || "hd" in noteLow -> 720
                        fidLow in setOf("sd", "dash_sd") || "sd" in noteLow -> 480
                        else -> 0
                    }
                    if (!seenTiers.add(tier)) continue
                    val probeTarget = jsonSafeString(f, "url").takeIf { it.startsWith("http") }
                    val size = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                        ?: probeTarget?.let { probeUrlSize(it) }
                    val label = if (tier > 0) "${tier}p" else "Original"
                    val badge = if (tier > 0) qualityBadge(tier).ifEmpty { "MP4" } else "MP4"
                    add(
                        VideoOption(
                            height = tier,
                            label = label,
                            badge = badge,
                            codecHint = "MP4 · H.264 + AAC",
                            approxSizeBytes = size,
                            formatId = fid.takeIf { it.isNotBlank() },
                            needsAudioMux = false,
                        ),
                    )
                }
            }.sortedByDescending { it.height }

            if (parsedFallbacks.isNotEmpty()) {
                videoOptions = parsedFallbacks
            } else {
                val probeTarget = infoUrl.takeIf { it.startsWith("http") }
                val fallbackSize = probeTarget?.let { probeUrlSize(it) }
                videoOptions = listOf(
                    VideoOption(
                        height = 0,
                        label = "Original",
                        badge = "MP4",
                        codecHint = "MP4 · H.264 + AAC",
                        approxSizeBytes = fallbackSize,
                        formatId = null,
                        needsAudioMux = false,
                    ),
                )
            }
        }

        val fallbackVideoSize = videoOptions.firstOrNull { it.approxSizeBytes != null }?.approxSizeBytes
        val baseAudioOptions = defaultAudioOptions.map { opt ->
            val estimated = when {
                opt.isOriginal -> bestAudioSize.takeIf { it > 0L }
                    ?: if (durationSec > 0) (durationSec.toLong() * 128_000L) / 8L
                    else fallbackVideoSize?.let { (it / 5L).coerceAtLeast(100_000L) }
                opt.bitrateKbps != null && durationSec > 0 ->
                    (durationSec.toLong() * opt.bitrateKbps.toLong() * 1000L) / 8L
                opt.bitrateKbps != null && bestAudioSize > 0L ->
                    (bestAudioSize * 8L) / 10L
                opt.bitrateKbps != null && fallbackVideoSize != null ->
                    (fallbackVideoSize / 6L).coerceAtLeast(80_000L)
                else -> null
            }
            opt.copy(approxSizeBytes = estimated)
        }
        val audioOptions = audioOptionsWithAddon(context, baseAudioOptions, durationSec)

        val platform = jsonSafeString(info, "extractor_key")
            .ifBlank { jsonSafeString(info, "extractor") }
            .ifBlank { "Web" }
            .replace("Tab", "")
            .uppercase(Locale.US)
        val kindLabel = if (isPureImage && imageUrls.isNotEmpty()) "IMAGE" else "VIDEO"

        val infoId = jsonSafeString(info, "id")
        val infoUploader = jsonSafeString(info, "uploader")
        val rawTitle = ZarditParser.decodeBasicHtml(jsonSafeString(info, "title").ifBlank { "Untitled media" })
        val displayTitle = if (platform.equals("Instagram", ignoreCase = true)) {
            ZarditParser.cleanInstagramTitle(rawTitle, infoUploader.ifBlank { null }, infoId.ifBlank { "ig" })
        } else {
            rawTitle
        }
        val cleanTitle = ZarditParser.sanitizeTitle(displayTitle, fallback = platform)
        val subtitleTracks = if (isPureImage) emptyList() else extractSubtitleTracksFromJson(info)

        return MediaPreview(
            mediaId = infoId.ifBlank { cleanUrl.hashCode().toString() },
            url = cleanUrl,
            title = displayTitle,
            author = ZarditParser.decodeBasicHtml(infoUploader.ifBlank { "Unknown creator" }),
            platform = "$platform · $kindLabel",
            durationText = formatDuration(durationSec),
            thumbnailUrl = infoThumb.takeIf { it.startsWith("https://") || it.startsWith("http://") },
            videoOptions = videoOptions,
            audioOptions = audioOptions,
            imageUrls = imageUrls,
            sanitizedTitle = cleanTitle,
            subtitleTracks = subtitleTracks,
            durationSeconds = durationSec.takeIf { it > 0 },
        )
    }

    private fun classifyVideoTier(width: Int, height: Int, note: String, buckets: List<Int>): Int? =
        ZarditParser.classifyVideoTier(width, height, note, buckets)

    private fun effectiveVideoHeight(width: Int, height: Int): Int =
        ZarditParser.effectiveVideoHeight(width, height)

    private fun normalizeAndResolveUrl(url: String, context: Context? = null): String {
        var current = url
        val lower = current.lowercase(Locale.US)
        val isThreadsShare = ("threads.com" in lower || "threads.net" in lower) && "/share/" in lower
        val isIgShare = ("instagram.com" in lower || "instagr.am" in lower) && "/share/" in lower
        val isFbShare = ("facebook.com" in lower || "fb.watch" in lower || "fb.com" in lower) && "/share/" in lower
        if (isThreadsShare || isIgShare || isFbShare) {
            runCatching {
                val igCookie = if (isIgShare && context != null && InstagramAuth.hasSession(context)) {
                    InstagramAuth.getCookieHeader(context)
                } else {
                    null
                }
                val fbCookie = if (isFbShare && context != null && FacebookAuth.hasSession(context)) {
                    FacebookAuth.getCookieHeader(context)
                } else {
                    null
                }
                var hop = current
                repeat(5) {
                    if (!ZarditParser.isSafePublicUrl(hop)) return@repeat
                    val hopUrl = URL(hop)
                    val conn = (hopUrl.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        connectTimeout = 5000
                        readTimeout = 5000
                        setRequestProperty("User-Agent", "curl/8.5.0")
                        setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        val hLow = hopUrl.host.lowercase(Locale.US)
                        if (igCookie != null && hLow.endsWith("instagram.com")) {
                            setRequestProperty("Cookie", igCookie)
                        } else if (fbCookie != null && hLow.endsWith("facebook.com")) {
                            setRequestProperty("Cookie", fbCookie)
                        }
                    }
                    val code = conn.responseCode
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (code in 300..399 && !loc.isNullOrBlank()) {
                        val nextUrl = if (loc.startsWith("http")) loc else URL(hopUrl, loc).toString()
                        if ("/accounts/login" in nextUrl && "next=" in nextUrl) {
                            val nextParam = Regex("""[?&]next=([^&]+)""").find(nextUrl)?.groupValues?.getOrNull(1)
                            val decoded = nextParam?.let { URLDecoder.decode(it, "UTF-8") }
                            if (!decoded.isNullOrBlank()) {
                                val resolved = if (decoded.startsWith("http")) decoded else "https://www.instagram.com$decoded"
                                if (ZarditParser.isSafePublicUrl(resolved) && ("/p/" in resolved || "/reel/" in resolved || "/tv/" in resolved)) {
                                    hop = resolved
                                    return@repeat
                                }
                            }
                            return@repeat
                        }
                        if (!ZarditParser.isSafePublicUrl(nextUrl)) return@repeat
                        hop = nextUrl
                    } else {
                        return@repeat
                    }
                }
                if (ZarditParser.isSafePublicUrl(hop)) current = hop
            }
        }
        return ZarditParser.normalizeThreadsUrl(current)
    }

    private fun bestUncroppedImageFromJson(entry: JSONObject): String? {
        val candidates = mutableListOf<Triple<String, Int, Int>>()
        fun collect(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val u = obj.optString("url").takeIf { it.startsWith("http") } ?: continue
                val ext = obj.optString("ext").lowercase(Locale.US)
                val vcodec = obj.optString("vcodec")
                if (arr === entry.optJSONArray("formats") && ext !in imageExts && vcodec != "images") continue
                val w = obj.optInt("width", 0)
                val h = obj.optInt("height", 0)
                val uncroppedScore = if (ZarditParser.isCroppedMediaUrl(u)) 0 else 1
                candidates.add(Triple(u, uncroppedScore, w * h))
            }
        }
        collect(entry.optJSONArray("formats"))
        collect(entry.optJSONArray("thumbnails"))
        val best = candidates.maxWithOrNull(compareBy({ it.second }, { it.third }))
        if (best != null) return best.first

        val direct = entry.optString("url").takeIf { it.startsWith("http") }
        val thumb = entry.optString("thumbnail").takeIf { it.startsWith("http") }
        return listOfNotNull(direct, thumb)
            .sortedByDescending { if (ZarditParser.isCroppedMediaUrl(it)) 0 else 1 }
            .firstOrNull()
    }

    private fun jsonSafeString(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key, "").trim()

    private fun fetchYtDlpJson(url: String): JSONObject {
        val req = YoutubeDLRequest(url).apply {
            addOption("--dump-json")
        }
        val out = YoutubeDL.getInstance().execute(req, null, null).out
        val line = out.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("{") }
            ?: throw IllegalStateException("No media metadata returned.")
        return JSONObject(line)
    }

    private fun extractSubtitleTracksFromJson(json: JSONObject): List<SubtitleTrack> {
        fun parseSubMap(key: String): Map<String, List<RawSubtitleFormat>> {
            val obj = json.optJSONObject(key) ?: return emptyMap()
            val out = linkedMapOf<String, List<RawSubtitleFormat>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val lang = keys.next()
                val arr = obj.optJSONArray(lang) ?: continue
                val fmts = mutableListOf<RawSubtitleFormat>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val ext = jsonSafeString(item, "ext")
                    if (ext.isEmpty()) continue
                    fmts += RawSubtitleFormat(
                        ext = ext,
                        url = jsonSafeString(item, "url").takeIf { it.isNotEmpty() },
                        name = jsonSafeString(item, "name").takeIf { it.isNotEmpty() },
                        protocol = jsonSafeString(item, "protocol").takeIf { it.isNotEmpty() },
                    )
                }
                if (fmts.isNotEmpty()) out[lang] = fmts
            }
            return out
        }

        return ZarditParser.extractSubtitleTracks(
            manualSubs = parseSubMap("subtitles"),
            autoCaptions = parseSubMap("automatic_captions"),
        )
    }

    private data class JsonExtractedVideo(
        val options: List<VideoOption>,
        val directVideoUrl: String?,
        val directAudioUrl: String?,
        val bestAudioSize: Long,
        val probedSize: Long?,
    )

    private fun extractVideoOptionsFromJson(
        obj: JSONObject,
        durationSec: Int,
        probeSizes: Boolean,
    ): JsonExtractedVideo? {
        val formatsArr = obj.optJSONArray("formats")
        val buckets = listOf(2160, 1440, 1080, 720, 480, 360)
        var bestAudioSize = 0L
        var bestAudioUrl: String? = null
        val bestByBucket = mutableMapOf<Int, Pair<Int, VideoOption>>()
        var hasAnyVideoStream = false
        var fallbackProgOpt: VideoOption? = null

        if (formatsArr != null && formatsArr.length() > 0) {
            for (i in 0 until formatsArr.length()) {
                val f = formatsArr.optJSONObject(i) ?: continue
                val vcodec = jsonSafeString(f, "vcodec")
                val acodec = jsonSafeString(f, "acodec")
                if (vcodec == "none" && acodec.isNotEmpty() && acodec != "none") {
                    val fUrl = jsonSafeString(f, "url").takeIf { it.startsWith("http") }
                    val s = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                        ?: (if (probeSizes) fUrl?.let { probeUrlSize(it) } else null)
                        ?: 0L
                    if (s >= bestAudioSize && fUrl != null) {
                        bestAudioSize = s
                        bestAudioUrl = fUrl
                    }
                }
            }

            for (i in 0 until formatsArr.length()) {
                val f = formatsArr.optJSONObject(i) ?: continue
                val ext = jsonSafeString(f, "ext").lowercase(Locale.US)
                val vcodec = jsonSafeString(f, "vcodec")
                val acodec = jsonSafeString(f, "acodec")
                val note = jsonSafeString(f, "format_note")
                if (ext in imageExts || ext == "mhtml" || vcodec == "none" || vcodec == "images") continue
                if ("storyboard" in note.lowercase(Locale.US)) continue
                val fmtUrl = jsonSafeString(f, "url").takeIf { it.startsWith("http") }
                val w = f.optInt("width", 0)
                val h = f.optInt("height", 0)
                if (vcodec.isEmpty() && h <= 0 && w <= 0 && ext !in videoContainers) continue
                hasAnyVideoStream = true

                val isH264 = vcodec.startsWith("avc1", ignoreCase = true) || vcodec.startsWith("h264", ignoreCase = true)
                val isHevc = vcodec.startsWith("hev1", ignoreCase = true) || vcodec.startsWith("hvc1", ignoreCase = true)
                val isVp9 = vcodec.startsWith("vp09", ignoreCase = true) || vcodec.startsWith("vp9", ignoreCase = true)
                val isAv1 = vcodec.startsWith("av01", ignoreCase = true) || vcodec.startsWith("av1", ignoreCase = true)
                val isDashVideoOnly = acodec == "none" && vcodec.isNotEmpty()
                val needsAudio = isDashVideoOnly && bestAudioUrl != null
                if (isDashVideoOnly && !(isH264 || isHevc || isVp9 || isAv1)) continue

                val fId = jsonSafeString(f, "format_id").takeIf { it.isNotEmpty() }
                val tier = classifyVideoTier(w, h, note, buckets)
                if (tier == null) {
                    if (ext in videoContainers && fmtUrl != null && fallbackProgOpt == null) {
                        val rawSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                            ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                            ?: if (probeSizes) probeUrlSize(fmtUrl) else null
                        fallbackProgOpt = VideoOption(
                            height = 0,
                            label = "Original",
                            badge = "MP4",
                            codecHint = "MP4 · H.264 + AAC",
                            approxSizeBytes = rawSize,
                            formatId = fId,
                            needsAudioMux = false,
                            directUrl = fmtUrl,
                        )
                    }
                    continue
                }
                if (ext != "mp4" && needsAudio) continue

                val rawSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                    ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                    ?: if (probeSizes) fmtUrl?.let { probeUrlSize(it) } else null
                val totalSize = rawSize?.let { it + (if (needsAudio) bestAudioSize else 0L) }
                val codecHint = when {
                    isH264 -> "MP4 · H.264"
                    isHevc -> "MP4 · HEVC"
                    isVp9 -> "MP4 · VP9"
                    isAv1 -> "MP4 · AV1"
                    else -> "MP4 · Video"
                }
                val score = (if (ext == "mp4") 10_000 else 0) +
                    (when {
                        isH264 -> 2_000
                        isHevc -> 1_500
                        isVp9 -> 1_000
                        isAv1 -> 500
                        else -> 0
                    }) +
                    (if (!isDashVideoOnly) 400 else 0) +
                    f.optDouble("tbr", 0.0).toInt().coerceIn(0, 400)
                val candidate = VideoOption(
                    height = tier,
                    label = "${tier}p",
                    badge = qualityBadge(tier),
                    codecHint = codecHint,
                    approxSizeBytes = totalSize,
                    formatId = fId,
                    needsAudioMux = needsAudio,
                    directUrl = fmtUrl,
                )
                val prev = bestByBucket[tier]
                if (prev == null || score > prev.first ||
                    (score == prev.first && (candidate.approxSizeBytes ?: 0L) > (prev.second.approxSizeBytes ?: 0L))
                ) {
                    bestByBucket[tier] = score to candidate
                }
            }
        } else {
            val directExt = jsonSafeString(obj, "ext").lowercase(Locale.US)
            val directUrl = jsonSafeString(obj, "url").takeIf { it.startsWith("http") }
            if (directExt in videoContainers && directUrl != null) {
                hasAnyVideoStream = true
                fallbackProgOpt = VideoOption(
                    height = 0,
                    label = "Original",
                    badge = "MP4",
                    codecHint = "MP4 · Direct stream",
                    approxSizeBytes = if (probeSizes) probeUrlSize(directUrl) else null,
                    formatId = null,
                    needsAudioMux = false,
                    directUrl = directUrl,
                )
            }
        }

        if (!hasAnyVideoStream) return null
        val options = bestByBucket.values
            .map { it.second }
            .sortedByDescending { it.height }
            .ifEmpty { listOfNotNull(fallbackProgOpt) }
            .ifEmpty {
                val directFallback = jsonSafeString(obj, "url").takeIf { it.startsWith("http") }
                listOf(
                    VideoOption(
                        height = 0,
                        label = "Original",
                        badge = "MP4",
                        codecHint = "MP4 · Direct stream",
                        approxSizeBytes = null,
                        directUrl = directFallback,
                    ),
                )
            }
        val probedSize = options.firstOrNull { it.approxSizeBytes != null }?.approxSizeBytes
        return JsonExtractedVideo(
            options = options,
            directVideoUrl = options.firstOrNull()?.directUrl,
            directAudioUrl = bestAudioUrl,
            bestAudioSize = bestAudioSize,
            probedSize = probedSize,
        )
    }

    private fun buildCarouselMediaPreview(
        context: Context?,
        mediaId: String,
        url: String,
        title: String,
        author: String,
        basePlatform: String,
        items: List<CarouselItem>,
        usedInstagramAuth: Boolean,
    ): MediaPreview? {
        if (items.isEmpty()) return null
        val imageItems = items.filter { it.isImage }
        val videoItems = items.filter { !it.isImage }
        val hasImages = imageItems.isNotEmpty()
        val hasVideos = videoItems.isNotEmpty()

        val mergedVideoOptions = if (hasVideos) {
            val byTier = linkedMapOf<Int, VideoOption>()
            videoItems.forEach { item ->
                item.videoOptions.forEach { opt ->
                    byTier.putIfAbsent(
                        opt.height,
                        opt.copy(
                            approxSizeBytes = if (videoItems.size == 1) opt.approxSizeBytes else null,
                            directUrl = if (videoItems.size == 1) opt.directUrl else null,
                            formatId = if (videoItems.size == 1) opt.formatId else null,
                        ),
                    )
                }
            }
            byTier.values.sortedByDescending { it.height }
                .ifEmpty { listOf(VideoOption(0, "Original", "MP4", "MP4 · Direct stream", null)) }
        } else {
            emptyList()
        }

        val audioOptions = if (hasVideos) {
            if (context != null) audioOptionsWithAddon(context, defaultAudioOptions, 0) else defaultAudioOptions
        } else {
            emptyList()
        }

        val kindLabel = when {
            hasImages && hasVideos -> "MIXED"
            hasVideos -> "VIDEO"
            else -> "IMAGE"
        }
        val countSummary = when {
            hasImages && hasVideos ->
                "${imageItems.size} photo${if (imageItems.size == 1) "" else "s"}, ${videoItems.size} video${if (videoItems.size == 1) "" else "s"}"
            hasVideos ->
                "${videoItems.size} video${if (videoItems.size == 1) "" else "s"}"
            else ->
                "${imageItems.size} image${if (imageItems.size == 1) "" else "s"}"
        }
        val imageUrls = imageItems.mapNotNull { it.imageUrl }
        val heroThumb = items.firstNotNullOfOrNull { it.thumbnailUrl ?: it.imageUrl }
        val cleanTitle = ZarditParser.sanitizeTitle(title, "${basePlatform}_$mediaId")

        return MediaPreview(
            mediaId = mediaId,
            url = url,
            title = title,
            author = if (author.isNotBlank()) author else "$basePlatform · $countSummary",
            platform = "$basePlatform · $kindLabel",
            durationText = countSummary,
            thumbnailUrl = heroThumb,
            videoOptions = mergedVideoOptions,
            audioOptions = audioOptions,
            imageUrls = imageUrls,
            carouselItems = items,
            directVideoUrl = if (videoItems.size == 1 && !hasImages) videoItems.first().directVideoUrl else null,
            directAudioUrl = if (videoItems.size == 1 && !hasImages) videoItems.first().directAudioUrl else null,
            usedInstagramAuth = usedInstagramAuth,
            sanitizedTitle = cleanTitle,
        )
    }

    private fun parseCarouselEntriesJson(
        context: Context,
        json: JSONObject,
        sourceUrl: String,
        usedInstagramAuth: Boolean,
    ): MediaPreview? {
        val entriesArr = json.optJSONArray("entries") ?: return null
        if (entriesArr.length() == 0) return null

        val platform = jsonSafeString(json, "extractor_key")
            .ifBlank { detectPlatformName(sourceUrl) }
            .replace("Tab", "")
            .uppercase(Locale.US)
        val id = jsonSafeString(json, "id").ifBlank { sourceUrl.hashCode().toString() }
        val uploader = ZarditParser.decodeBasicHtml(
            jsonSafeString(json, "uploader").ifBlank { platform.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) } },
        )
        val rawTitle = ZarditParser.decodeBasicHtml(
            jsonSafeString(json, "title").ifBlank { "Post ($id)" },
        )
        val title = if (platform == "INSTAGRAM") {
            ZarditParser.cleanInstagramTitle(rawTitle, uploader, id)
        } else {
            rawTitle
        }

        val items = mutableListOf<CarouselItem>()
        for (i in 0 until entriesArr.length()) {
            val entry = entriesArr.optJSONObject(i) ?: continue
            val slideId = "${id}_${i + 1}"
            val slideUrl = jsonSafeString(entry, "webpage_url")
                .ifBlank { jsonSafeString(entry, "url") }
                .ifBlank { sourceUrl }
            val thumb = bestUncroppedImageFromJson(entry)
            val vidInfo = extractVideoOptionsFromJson(entry, entry.optInt("duration", 0), probeSizes = false)
            if (vidInfo != null) {
                items += CarouselItem(
                    index = items.size,
                    id = slideId,
                    title = "Video ${items.size + 1}",
                    isImage = false,
                    url = slideUrl,
                    thumbnailUrl = thumb,
                    videoOptions = vidInfo.options,
                    directVideoUrl = vidInfo.directVideoUrl,
                    directAudioUrl = vidInfo.directAudioUrl,
                )
            } else if (thumb != null) {
                items += CarouselItem(
                    index = items.size,
                    id = slideId,
                    title = "Photo ${items.size + 1}",
                    isImage = true,
                    url = thumb,
                    thumbnailUrl = thumb,
                    imageUrl = thumb,
                )
            }
        }
        return buildCarouselMediaPreview(
            context = context,
            mediaId = id,
            url = sourceUrl,
            title = title,
            author = uploader,
            basePlatform = platform,
            items = items,
            usedInstagramAuth = usedInstagramAuth,
        )
    }

    private fun fetchCarouselOrSingleFromJson(
        context: Context,
        url: String,
        useIgCookies: Boolean,
    ): MediaPreview? = runCatching {
        val ua = genuineBrowserUserAgent(context)
        val jsonStr = if (useIgCookies && InstagramAuth.hasSession(context)) {
            InstagramAuth.withTempCookieFile(context) { cookieFile ->
                val req = YoutubeDLRequest(url).apply {
                    addOption("--dump-single-json")
                    addOption("--ignore-no-formats-error")
                    addOption("--ignore-errors")
                    addOption("--sleep-requests", "1")
                    addOption("--user-agent", ua)
                    addOption("--cookies", cookieFile.absolutePath)
                }
                YoutubeDL.getInstance().execute(req, null, null).out
            }
        } else {
            val req = YoutubeDLRequest(url).apply {
                addOption("--dump-single-json")
                addOption("--ignore-no-formats-error")
                addOption("--ignore-errors")
            }
            YoutubeDL.getInstance().execute(req, null, null).out
        }
        if (jsonStr.isBlank()) return@runCatching null
        val json = JSONObject(jsonStr)
        parseCarouselEntriesJson(context, json, url, usedInstagramAuth = useIgCookies)?.let {
            return@runCatching it
        }
        // Single item returned in single-json
        val vidInfo = extractVideoOptionsFromJson(json, json.optInt("duration", 0), probeSizes = false)
        val platform = jsonSafeString(json, "extractor_key")
            .ifBlank { detectPlatformName(url) }
            .replace("Tab", "")
            .uppercase(Locale.US)
        val id = jsonSafeString(json, "id").ifBlank { url.hashCode().toString() }
        val uploader = ZarditParser.decodeBasicHtml(jsonSafeString(json, "uploader").ifBlank { platform })
        val rawTitle = ZarditParser.decodeBasicHtml(jsonSafeString(json, "title").ifBlank { "Post ($id)" })
        val cleanTitle = if (platform == "INSTAGRAM") {
            ZarditParser.cleanInstagramTitle(rawTitle, uploader, id)
        } else {
            rawTitle
        }
        val thumb = bestUncroppedImageFromJson(json)
        if (vidInfo != null) {
            val durSec = json.optInt("duration", 0)
            val baseAudio = defaultAudioOptions.map { opt ->
                val est = if (durSec > 0) (durSec.toLong() * (opt.bitrateKbps ?: 128).toLong() * 1000L) / 8L else null
                opt.copy(approxSizeBytes = est)
            }
            return@runCatching MediaPreview(
                mediaId = id,
                url = url,
                title = cleanTitle,
                author = uploader,
                platform = "$platform · VIDEO",
                durationText = formatDuration(durSec),
                thumbnailUrl = thumb,
                videoOptions = vidInfo.options,
                audioOptions = audioOptionsWithAddon(context, baseAudio, durSec),
                imageUrls = listOfNotNull(thumb),
                directVideoUrl = vidInfo.directVideoUrl,
                directAudioUrl = vidInfo.directAudioUrl,
                usedInstagramAuth = useIgCookies,
                sanitizedTitle = ZarditParser.sanitizeTitle(cleanTitle, "${platform}_$id"),
                subtitleTracks = extractSubtitleTracksFromJson(json),
            )
        }
        if (thumb != null) {
            return@runCatching MediaPreview(
                mediaId = id,
                url = url,
                title = cleanTitle,
                author = uploader,
                platform = "$platform · IMAGE",
                durationText = "1 image",
                thumbnailUrl = thumb,
                videoOptions = emptyList(),
                audioOptions = emptyList(),
                imageUrls = listOf(thumb),
                usedInstagramAuth = useIgCookies,
                sanitizedTitle = ZarditParser.sanitizeTitle(cleanTitle, "${platform}_$id"),
            )
        }
        null
    }.getOrNull()

    private fun fetchThreadsCarouselIfAny(context: Context, url: String): MediaPreview? {
        val candidate = fetchWebMetaFallback(url, context) ?: return null
        return candidate.takeIf { it.carouselItems.size > 1 }
    }

    private fun extractInstagramFromHtml(
        html: String,
        shortcode: String,
        url: String,
        usedAuth: Boolean,
    ): MediaPreview? {
        if ("checkpoint_required" in html || "challenge_required" in html || "Please wait a few minutes" in html) {
            igRateLimitedUntilMs = System.currentTimeMillis() + 30 * 60_000L
            return null
        }

        val windows = buildList {
            Regex(""""code"\s*:\s*"${Regex.escape(shortcode)}"""").findAll(html).forEach { m ->
                val start = (m.range.first - 20_000).coerceAtLeast(0)
                val end = (m.range.last + 20_000).coerceAtMost(html.length)
                add(html.substring(start, end))
            }
            add(html)
        }

        val meta = ZarditParser.extractOgMeta(html)
        val rawTitle = ZarditParser.decodeBasicHtml(meta["og:description"] ?: meta["og:title"] ?: "Instagram Post ($shortcode)")
        val title = ZarditParser.cleanInstagramTitle(rawTitle, mediaId = shortcode)
        val dashRegex = Regex(""""video_dash_manifest"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val urlRegex = Regex(""""url"\s*:\s*"(https?:[^"]+)"""")

        val htmlCarouselSlides = ZarditParser.extractInstagramCarouselSlides(html, shortcode)
        if (htmlCarouselSlides.size > 1 ||
            (htmlCarouselSlides.any { it.isVideo } && htmlCarouselSlides.any { !it.isVideo })
        ) {
            val items = htmlCarouselSlides.mapIndexedNotNull { idx, slide ->
                val slideId = "${shortcode}_${idx + 1}"
                if (slide.isVideo) {
                    val parsedDash = slide.videoDashXml?.let { parseDashManifest(it) }
                    val vOpts = parsedDash?.videoOptions?.takeIf { it.isNotEmpty() }
                        ?: slide.videoUrl?.let { vUrl ->
                            listOf(VideoOption(1080, "Original", "HD", "MP4 · Direct stream", null, directUrl = vUrl))
                        }.orEmpty()
                    if (vOpts.isEmpty()) return@mapIndexedNotNull null
                    CarouselItem(
                        index = idx,
                        id = slideId,
                        title = "Video ${idx + 1}",
                        isImage = false,
                        url = url,
                        thumbnailUrl = slide.imageUrl,
                        videoOptions = vOpts,
                        directVideoUrl = vOpts.first().directUrl ?: slide.videoUrl,
                        directAudioUrl = parsedDash?.audioUrl,
                    )
                } else {
                    val img = slide.imageUrl ?: return@mapIndexedNotNull null
                    CarouselItem(
                        index = idx,
                        id = slideId,
                        title = "Photo ${idx + 1}",
                        isImage = true,
                        url = img,
                        thumbnailUrl = img,
                        imageUrl = img,
                    )
                }
            }
            buildCarouselMediaPreview(
                context = null,
                mediaId = shortcode,
                url = url,
                title = title,
                author = "Instagram",
                basePlatform = "INSTAGRAM",
                items = items,
                usedInstagramAuth = usedAuth,
            )?.let { return it }
        }

        for (win in windows) {
            dashRegex.findAll(win).forEach { dm ->
                val xml = dm.groupValues[1].unescapeJsonUrl().replace("\\n", "\n")
                val parsedDash = parseDashManifest(xml)
                if (parsedDash != null && parsedDash.videoOptions.isNotEmpty()) {
                    return MediaPreview(
                        mediaId = shortcode,
                        url = url,
                        title = title,
                        author = "Instagram",
                        platform = "INSTAGRAM · VIDEO",
                        durationText = "",
                        thumbnailUrl = meta["og:image"],
                        videoOptions = parsedDash.videoOptions,
                        audioOptions = if (parsedDash.audioUrl != null) {
                            listOf(AudioOption("orig_m4a", "Best Audio", "M4A / AAC · Native quality", null, isOriginal = true, approxSizeBytes = parsedDash.audioBytes))
                        } else {
                            emptyList()
                        },
                        directVideoUrl = parsedDash.videoOptions.first().directUrl,
                        directAudioUrl = parsedDash.audioUrl,
                        imageUrls = listOfNotNull(meta["og:image"]?.takeIf { it.startsWith("http") }),
                        usedInstagramAuth = usedAuth,
                        sanitizedTitle = ZarditParser.sanitizeTitle(title, "Instagram_$shortcode"),
                    )
                }
            }
        }

        val scoped = windows.first()
        val videoVersionsBlockRegex = Regex(""""video_versions"\s*:\s*\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL)
        val versionsVid = videoVersionsBlockRegex.findAll(scoped)
            .flatMap { m -> urlRegex.findAll(m.groupValues[1]).map { it.groupValues[1].unescapeJsonUrl() } }
            .firstOrNull { it.startsWith("http") }
        val videoUrl = versionsVid
            ?: Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""").find(scoped)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
            ?: meta["og:video:secure_url"]?.takeIf { it.startsWith("http") }
            ?: meta["og:video"]?.takeIf { it.startsWith("http") }
        if (!videoUrl.isNullOrBlank()) {
            val size = probeUrlSize(videoUrl)
            val thumb = meta["og:image"]?.takeIf { it.startsWith("http") }
            return MediaPreview(
                mediaId = shortcode,
                url = url,
                title = title,
                author = "Instagram",
                platform = "INSTAGRAM · VIDEO",
                durationText = "",
                thumbnailUrl = thumb,
                videoOptions = listOf(VideoOption(1080, "Original", "HD", "MP4 · Direct stream", size)),
                audioOptions = defaultAudioOptions.map {
                    it.copy(approxSizeBytes = size?.let { s -> (s / 5L).coerceAtLeast(80_000L) })
                },
                imageUrls = listOfNotNull(thumb),
                directVideoUrl = videoUrl,
                usedInstagramAuth = usedAuth,
                sanitizedTitle = ZarditParser.sanitizeTitle(title, "Instagram_$shortcode"),
            )
        }

        val images = linkedSetOf<String>()
        val carouselImages = ZarditParser.extractInstagramCarouselImages(html, shortcode)
        if (carouselImages.isNotEmpty()) {
            DiagnosticLog.log("IGCarousel", "slides=${carouselImages.size}")
            images.addAll(carouselImages)
        }
        if (images.isEmpty()) {
            // Every window is anchored to this shortcode, so a carousel whose slides
            // each repeat the code is fully covered here. The full-page window at the
            // end is excluded on purpose: it also holds suggested posts.
            val imageWindows = windows.dropLast(1).ifEmpty { listOf(scoped) }.distinct()
            for (win in imageWindows) {
                Regex(""""image_versions2"\s*:\s*\{\s*"candidates"\s*:\s*\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL)
                    .findAll(win)
                    .forEach { block ->
                        val candidate = urlRegex.findAll(block.groupValues[1])
                            .map { it.groupValues[1].unescapeJsonUrl() }
                            .filter { it.startsWith("http") }
                            .maxByOrNull { if (ZarditParser.isCroppedMediaUrl(it)) 0 else 1 }
                        candidate?.let { images.add(it) }
                    }
            }
        }
        if (images.isEmpty()) {
            val imageWindows = windows.dropLast(1).ifEmpty { listOf(scoped) }.distinct()
            for (win in imageWindows) {
                Regex(""""display_url"\s*:\s*"(https?:[^"]+)"""").findAll(win).forEach { m ->
                    val u = m.groupValues[1].unescapeJsonUrl()
                    if (u.startsWith("http") && !ZarditParser.isCroppedMediaUrl(u)) images.add(u)
                }
            }
        }
        if (images.isEmpty()) {
            meta["og:image"]
                ?.takeIf {
                    it.startsWith("http") &&
                        !ZarditParser.isCroppedMediaUrl(it) &&
                        !ZarditParser.isBrandLogoOrLoginPage(title, it)
                }
                ?.let { images.add(it) }
        }
        if (images.isNotEmpty()) {
            val list = images.toList()
            DiagnosticLog.log("IGImages", "final=${list.size} carousel=${carouselImages.size}")
            return MediaPreview(
                mediaId = shortcode,
                url = url,
                title = title,
                author = "Instagram · ${list.size} image${if (list.size == 1) "" else "s"}",
                platform = "INSTAGRAM · IMAGE",
                durationText = "${list.size} image${if (list.size == 1) "" else "s"}",
                thumbnailUrl = list.first(),
                videoOptions = emptyList(),
                audioOptions = emptyList(),
                imageUrls = list,
                usedInstagramAuth = usedAuth,
                sanitizedTitle = ZarditParser.sanitizeTitle(title, "Instagram_$shortcode"),
            )
        }
        return null
    }

    private fun fetchInstagramViaWebView(context: Context, url: String): MediaPreview? {
        val shortcode = Regex("""instagram\.com/(?:reel|reels|p|tv|share)/([A-Za-z0-9_-]+)""")
            .find(url)?.groupValues?.getOrNull(1) ?: return null
        val cookieMap = InstagramAuth.getCookieMap(context)
        if ("sessionid" !in cookieMap) return null
        val cookieHeader = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }

        var payloadJson: String? = null
        val latch = CountDownLatch(1)
        val mainHandler = Handler(Looper.getMainLooper())
        var webViewRef: WebView? = null

        mainHandler.post {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cookieMap.forEach { (k, v) ->
                    cm.setCookie("https://www.instagram.com", "$k=$v; Path=/; Secure")
                    cm.setCookie("https://i.instagram.com", "$k=$v; Path=/; Secure")
                }
                cm.flush()

                val wv = WebView(context.applicationContext)
                webViewRef = wv
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    userAgentString = genuineBrowserUserAgent(context)
                }

                var captured = false
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        if (captured || finishedUrl.isNullOrBlank() || finishedUrl == "about:blank") return
                        val low = finishedUrl.lowercase(Locale.US)
                        if ("/accounts/login" in low || "/challenge" in low) return
                        captured = true
                        mainHandler.postDelayed(
                            {
                                val script = """
                                    (function() {
                                      var html = document.documentElement ? document.documentElement.outerHTML : '';
                                      var title = (document.querySelector('meta[property="og:title"]') || {}).content || document.title || '';
                                      var videos = [];
                                      document.querySelectorAll('video, video source').forEach(function(el) {
                                        var s = el.currentSrc || el.src || '';
                                        if (s.indexOf('http') === 0 && videos.indexOf(s) < 0) videos.push(s);
                                      });
                                      var images = [];
                                      document.querySelectorAll('main img, article img').forEach(function(img) {
                                        var s = img.currentSrc || img.src || '';
                                        if (s.indexOf('http') === 0 && (img.naturalWidth || 0) >= 300 && images.indexOf(s) < 0) {
                                          images.push(s);
                                        }
                                      });
                                      return { html: html, title: title, videos: videos, images: images };
                                    })();
                                """.trimIndent()
                                view?.evaluateJavascript(script) { result ->
                                    payloadJson = result
                                    latch.countDown()
                                } ?: latch.countDown()
                            },
                            1500L,
                        )
                    }
                }
                wv.loadUrl(url)
            }.onFailure {
                latch.countDown()
            }
        }

        latch.await(16, TimeUnit.SECONDS)
        mainHandler.post {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
        }

        val raw = payloadJson?.takeIf { it.trimStart().startsWith("{") } ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val html = obj.optString("html")
        DiagnosticLog.log("IGWebView", "htmlLen=${html.length}")
        if (html.isNotBlank()) {
            extractInstagramFromHtml(html, shortcode, url, usedAuth = true)?.let {
                return it
            }
        }

        val domImages = obj.optJSONArray("images")
        val domThumbs = if (domImages != null) {
            (0 until domImages.length())
                .mapNotNull {
                    domImages.optString(it).takeIf { u ->
                        u.startsWith("http") &&
                            !ZarditParser.isCroppedMediaUrl(u) &&
                            !ZarditParser.isBrandLogoOrLoginPage(obj.optString("title"), u)
                    }
                }
                .distinct()
        } else {
            emptyList()
        }

        val domVideos = obj.optJSONArray("videos")
        if (domVideos != null && domVideos.length() > 0) {
            val vidUrl = (0 until domVideos.length())
                .mapNotNull { domVideos.optString(it).takeIf { u -> u.startsWith("http") } }
                .firstOrNull()
            if (vidUrl != null) {
                val size = probeUrlSize(vidUrl)
                val title = ZarditParser.cleanInstagramTitle(
                    obj.optString("title").ifBlank { "Instagram Reel ($shortcode)" },
                    mediaId = shortcode,
                )
                val thumb = domThumbs.firstOrNull()
                return MediaPreview(
                    mediaId = shortcode,
                    url = url,
                    title = title,
                    author = "Instagram",
                    platform = "INSTAGRAM · VIDEO",
                    durationText = "",
                    thumbnailUrl = thumb,
                    videoOptions = listOf(VideoOption(1080, "Original", "HD", "MP4 · Direct stream", size)),
                    audioOptions = defaultAudioOptions.map {
                        it.copy(approxSizeBytes = size?.let { s -> (s / 5L).coerceAtLeast(80_000L) })
                    },
                    imageUrls = listOfNotNull(thumb),
                    directVideoUrl = vidUrl,
                    usedInstagramAuth = true,
                    sanitizedTitle = ZarditParser.sanitizeTitle(title, "Instagram_$shortcode"),
                )
            }
        }

        if (domThumbs.isNotEmpty()) {
            val imgs = domThumbs
            if (imgs.isNotEmpty()) {
                val title = ZarditParser.cleanInstagramTitle(
                    obj.optString("title").ifBlank { "Instagram Post ($shortcode)" },
                    mediaId = shortcode,
                )
                return MediaPreview(
                    mediaId = shortcode,
                    url = url,
                    title = title,
                    author = "Instagram · ${imgs.size} image${if (imgs.size == 1) "" else "s"}",
                    platform = "INSTAGRAM · IMAGE",
                    durationText = "${imgs.size} image${if (imgs.size == 1) "" else "s"}",
                    thumbnailUrl = imgs.first(),
                    videoOptions = emptyList(),
                    audioOptions = emptyList(),
                    imageUrls = imgs,
                    usedInstagramAuth = true,
                    sanitizedTitle = ZarditParser.sanitizeTitle(title, "Instagram_$shortcode"),
                )
            }
        }
        return null
    }

    private fun fetchInstagramEmbedFallback(url: String, context: Context? = null): MediaPreview? {
        val shortcode = Regex("""instagram\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)""")
            .find(url)?.groupValues?.getOrNull(1) ?: return null
        val ua = genuineBrowserUserAgent(context)
        val targets = listOf(
            "https://www.instagram.com/p/$shortcode/embed/captioned/",
            "https://www.instagram.com/reel/$shortcode/embed/",
        )

        for (embedUrl in targets) {
            val found = runCatching {
                val (conn, _) = openSafePublicConnection(
                    embedUrl,
                    connectTimeoutMs = 8000,
                    readTimeoutMs = 8000,
                    headers = mapOf(
                        "User-Agent" to ua,
                        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                        "Accept-Language" to "en-US,en;q=0.9",
                    ),
                )
                val html = try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    conn.inputStream.bufferedReader().use { it.readText().take(1024 * 1024) }
                } finally {
                    conn.disconnect()
                }

                val videoUrl = Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""")
                    .find(html)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
                    ?: Regex("""<video[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(html)?.groupValues?.getOrNull(1)?.replace("&amp;", "&")

                val displayUrls = linkedSetOf<String>()
                Regex(""""display_url"\s*:\s*"(https?:[^"]+)"""")
                    .findAll(html)
                    .forEach { m ->
                        val u = m.groupValues[1].unescapeJsonUrl()
                        if (!ZarditParser.isCroppedMediaUrl(u) && !ZarditParser.isBrandLogoOrLoginPage(null, u)) {
                            displayUrls.add(u)
                        }
                    }
                if (displayUrls.isEmpty()) {
                    Regex("""class=["'][^"']*EmbeddedMediaImage[^"']*["'][^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
                        .findAll(html)
                        .forEach { m ->
                            val u = m.groupValues[1].replace("&amp;", "&")
                            if (!ZarditParser.isBrandLogoOrLoginPage(null, u)) displayUrls.add(u)
                        }
                }

                if (!videoUrl.isNullOrBlank()) {
                    val size = probeUrlSize(videoUrl)
                    val thumb = displayUrls.firstOrNull()
                    return@runCatching MediaPreview(
                        mediaId = shortcode,
                        url = url,
                        title = "Instagram Reel ($shortcode)",
                        author = "Instagram",
                        platform = "INSTAGRAM · VIDEO",
                        durationText = "",
                        thumbnailUrl = thumb,
                        videoOptions = listOf(
                            VideoOption(1080, "Original", "HD", "MP4 · Direct stream", size),
                        ),
                        audioOptions = defaultAudioOptions.map {
                            it.copy(approxSizeBytes = size?.let { s -> (s / 5L).coerceAtLeast(80_000L) })
                        },
                        imageUrls = listOfNotNull(thumb),
                        directVideoUrl = videoUrl,
                        sanitizedTitle = "Instagram_$shortcode",
                    )
                }

                if (displayUrls.isNotEmpty()) {
                    val list = displayUrls.toList()
                    return@runCatching MediaPreview(
                        mediaId = shortcode,
                        url = url,
                        title = "Instagram Post ($shortcode)",
                        author = "Instagram · ${list.size} image${if (list.size == 1) "" else "s"}",
                        platform = "INSTAGRAM · IMAGE",
                        durationText = "${list.size} image${if (list.size == 1) "" else "s"}",
                        thumbnailUrl = list.first(),
                        videoOptions = emptyList(),
                        audioOptions = emptyList(),
                        imageUrls = list,
                        sanitizedTitle = "Instagram_$shortcode",
                    )
                }
                null
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun fetchWithInstagramCookies(context: Context, url: String): MediaPreview? = runCatching {
        throttleMetaFetch(1_100L)
        val ua = genuineBrowserUserAgent(context)
        val jsonStr = InstagramAuth.withTempCookieFile(context) { cookieFile ->
            val req = YoutubeDLRequest(url).apply {
                addOption("--dump-single-json")
                addOption("--ignore-no-formats-error")
                addOption("--ignore-errors")
                addOption("--sleep-requests", "1")
                addOption("--user-agent", ua)
                addOption("--cookies", cookieFile.absolutePath)
            }
            YoutubeDL.getInstance().execute(req, null, null).out
        }
        if (jsonStr.isBlank()) return@runCatching null
        val json = JSONObject(jsonStr)
        parseCarouselEntriesJson(context, json, url, usedInstagramAuth = true)?.let {
            return@runCatching it
        }
        val formatsArr = json.optJSONArray("formats")
        val durationSec = json.optInt("duration", 0)
        val id = json.optString("id").ifBlank { url.hashCode().toString() }
        val uploader = ZarditParser.decodeBasicHtml(json.optString("uploader").ifBlank { "Instagram" })
        val rawTitle = ZarditParser.cleanInstagramTitle(
            ZarditParser.decodeBasicHtml(json.optString("title").ifBlank { "Instagram Post" }),
            uploader,
            id,
        )
        val thumb = bestUncroppedImageFromJson(json)

        var probedSize: Long? = null
        var bestAudioSize = 0L
        if (formatsArr != null && formatsArr.length() > 0) {
            for (i in 0 until formatsArr.length()) {
                val f = formatsArr.optJSONObject(i) ?: continue
                if (f.optString("vcodec") == "none" && f.optString("acodec") != "none") {
                    val s = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                        ?: f.optString("url").takeIf { it.startsWith("http") }?.let { probeUrlSize(it) }
                        ?: 0L
                    if (s > bestAudioSize) bestAudioSize = s
                }
            }
            val lastFmt = formatsArr.optJSONObject(formatsArr.length() - 1)
            val fmtUrl = lastFmt?.optString("url")?.takeIf { it.startsWith("http") }
            val rawSize = lastFmt?.optLong("filesize", 0L)?.takeIf { it > 0L }
                ?: lastFmt?.optLong("filesize_approx", 0L)?.takeIf { it > 0L }
            probedSize = rawSize ?: fmtUrl?.let { probeUrlSize(it) }
        } else {
            val directUrl = json.optString("url").takeIf { it.startsWith("http") }
            probedSize = directUrl?.let { probeUrlSize(it) }
        }

        val hasVideo = formatsArr != null && formatsArr.length() > 0
        if (!hasVideo && thumb != null) {
            return@runCatching MediaPreview(
                mediaId = id,
                url = url,
                title = rawTitle,
                author = uploader,
                platform = "INSTAGRAM · IMAGE",
                durationText = "1 image",
                thumbnailUrl = thumb,
                videoOptions = emptyList(),
                audioOptions = emptyList(),
                imageUrls = listOf(thumb),
                usedInstagramAuth = true,
                sanitizedTitle = ZarditParser.sanitizeTitle(rawTitle, "Instagram_$id"),
            )
        }

        MediaPreview(
            mediaId = id,
            url = url,
            title = rawTitle,
            author = uploader,
            platform = "INSTAGRAM · VIDEO",
            durationText = formatDuration(durationSec),
            thumbnailUrl = thumb,
            videoOptions = buildList {
                val buckets = listOf(1440, 1080, 720, 480, 360)
                if (formatsArr != null && formatsArr.length() > 0) {
                    val bestByBucket = mutableMapOf<Int, Pair<Int, VideoOption>>()
                    for (i in 0 until formatsArr.length()) {
                        val f = formatsArr.optJSONObject(i) ?: continue
                        val vcodec = f.optString("vcodec")
                        val ext = f.optString("ext").lowercase(Locale.US)
                        if (vcodec == "none" || ext != "mp4") continue
                        val needsAudio = f.optString("acodec") == "none"
                        val isH264 = vcodec.startsWith("avc1", ignoreCase = true) || vcodec.startsWith("h264", ignoreCase = true)
                        val isHevc = vcodec.startsWith("hev1", ignoreCase = true) || vcodec.startsWith("hvc1", ignoreCase = true)
                        val isVp9 = vcodec.startsWith("vp09", ignoreCase = true) || vcodec.startsWith("vp9", ignoreCase = true)
                        val isAv1 = vcodec.startsWith("av01", ignoreCase = true) || vcodec.startsWith("av1", ignoreCase = true)
                        if (needsAudio && !(isH264 || isHevc || isVp9 || isAv1)) continue

                        val eh = effectiveVideoHeight(f.optInt("width", 0), f.optInt("height", 0))
                        val bucket = buckets.firstOrNull { eh in (it - 20)..(it + 20) } ?: continue
                        val fmtUrl = f.optString("url").takeIf { it.startsWith("http") }
                        val rawSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                            ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                            ?: fmtUrl?.let { probeUrlSize(it) }
                        val totalSize = rawSize?.let { it + (if (needsAudio) bestAudioSize else 0L) } ?: probedSize
                        val fId = f.optString("format_id").takeIf { it.isNotBlank() }
                        val codecHint = when {
                            isH264 -> "MP4 · H.264"
                            isHevc -> "MP4 · HEVC"
                            isVp9 -> "MP4 · VP9"
                            isAv1 -> "MP4 · AV1"
                            else -> "MP4 · Video"
                        }
                        val score = (when {
                            isH264 -> 2_000
                            isHevc -> 1_500
                            isVp9 -> 1_000
                            isAv1 -> 500
                            else -> 0
                        }) + f.optDouble("tbr", 0.0).toInt().coerceIn(0, 400)
                        val candidate = VideoOption(
                            bucket,
                            "${bucket}p",
                            qualityBadge(bucket),
                            codecHint,
                            totalSize,
                            formatId = fId,
                            needsAudioMux = needsAudio,
                        )
                        val prev = bestByBucket[bucket]
                        if (prev == null || score > prev.first || (score == prev.first && (candidate.approxSizeBytes ?: 0L) > (prev.second.approxSizeBytes ?: 0L))) {
                            bestByBucket[bucket] = score to candidate
                        }
                    }
                    addAll(bestByBucket.values.map { it.second }.sortedByDescending { it.height })
                }
                if (isEmpty()) {
                    var fallbackId: String? = null
                    var fallbackSize = probedSize
                    if (formatsArr != null) {
                        for (i in 0 until formatsArr.length()) {
                            val f = formatsArr.optJSONObject(i) ?: continue
                            if (f.optString("ext").equals("mp4", true) &&
                                f.optString("acodec") != "none" &&
                                !f.optString("url").isNullOrBlank()
                            ) {
                                fallbackId = f.optString("format_id").takeIf { it.isNotBlank() }
                                fallbackSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                                    ?: f.optString("url").takeIf { it.startsWith("http") }?.let { probeUrlSize(it) }
                                    ?: fallbackSize
                                break
                            }
                        }
                    }
                    add(VideoOption(0, "Original", "MP4", "MP4 · H.264 + AAC", fallbackSize, formatId = fallbackId, needsAudioMux = false))
                }
            },
            audioOptions = defaultAudioOptions.map { opt ->
                val est = if (durationSec > 0) {
                    (durationSec.toLong() * (opt.bitrateKbps ?: 128).toLong() * 1000L) / 8L
                } else {
                    probedSize?.let { (it / 5L).coerceAtLeast(80_000L) }
                }
                opt.copy(approxSizeBytes = est)
            },
            imageUrls = listOfNotNull(thumb),
            usedInstagramAuth = true,
            sanitizedTitle = ZarditParser.sanitizeTitle(rawTitle, "Instagram_$id"),
        )
    }.getOrNull()

    private fun fetchImageFallback(context: Context, url: String, useIgCookies: Boolean): MediaPreview? {
        runCatching {
            val execOut = if (useIgCookies && InstagramAuth.hasSession(context)) {
                InstagramAuth.withTempCookieFile(context) { cookieFile ->
                    val req = YoutubeDLRequest(url).apply {
                        addOption("--dump-single-json")
                        addOption("--ignore-no-formats-error")
                        addOption("--ignore-errors")
                        addOption("--cookies", cookieFile.absolutePath)
                    }
                    YoutubeDL.getInstance().execute(req, null, null).out
                }
            } else {
                val req = YoutubeDLRequest(url).apply {
                    addOption("--dump-single-json")
                    addOption("--ignore-no-formats-error")
                    addOption("--ignore-errors")
                }
                YoutubeDL.getInstance().execute(req, null, null).out
            }

            if (execOut.isNotBlank()) {
                val json = JSONObject(execOut)
                parseCarouselEntriesJson(context, json, url, usedInstagramAuth = useIgCookies)?.let {
                    return it
                }
                val urls = linkedSetOf<String>()
                bestUncroppedImageFromJson(json)?.let { urls.add(it) }
                DiagnosticLog.log("ImageFallback", "useCookies=$useIgCookies found=${urls.size}")
                if (urls.isNotEmpty()) {
                    val platform = json.optString("extractor_key", detectPlatformName(url))
                        .replace("Tab", "").uppercase(Locale.US)
                    val id = json.optString("id").ifBlank { url.hashCode().toString() }
                    val uploader = ZarditParser.decodeBasicHtml(json.optString("uploader").ifBlank { "${urls.size} image${if (urls.size == 1) "" else "s"}" })
                    val rawTitle = ZarditParser.decodeBasicHtml(json.optString("title").ifBlank { "Image post (${urls.size})" })
                    val cleanTitle = if (platform == "INSTAGRAM") {
                        ZarditParser.cleanInstagramTitle(rawTitle, uploader, id)
                    } else {
                        rawTitle
                    }
                    return MediaPreview(
                        mediaId = id,
                        url = url,
                        title = cleanTitle,
                        author = uploader,
                        platform = "$platform · IMAGE",
                        durationText = "${urls.size} image${if (urls.size == 1) "" else "s"}",
                        thumbnailUrl = urls.first(),
                        videoOptions = emptyList(),
                        audioOptions = emptyList(),
                        imageUrls = urls.toList(),
                        usedInstagramAuth = useIgCookies,
                        sanitizedTitle = ZarditParser.sanitizeTitle(cleanTitle, "${platform}_$id"),
                    )
                }
            }
        }

        return fetchWebMetaFallback(url, context)
    }

    private fun parseDashManifest(rawXml: String): ParsedDashManifest? =
        ZarditParser.parseDashManifest(rawXml)

    private fun fetchHtmlPage(targetUrl: String, userAgent: String): String? = runCatching {
        val (conn, _) = openSafePublicConnection(
            targetUrl,
            connectTimeoutMs = 8000,
            readTimeoutMs = 8000,
            headers = mapOf(
                "User-Agent" to userAgent,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "en-US,en;q=0.9",
            ),
        )
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader().use { it.readText().take(3 * 1024 * 1024) }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun fetchWebMetaFallback(url: String, context: Context? = null): MediaPreview? {
        val isThreads = detectPlatformName(url) == "Threads"
        if (isThreads && System.currentTimeMillis() < threadsRateLimitedUntilMs) {
            return null
        }
        val candidateTargets = buildList {
            if (isThreads) {
                val normalized = url.replace("threads.net", "threads.com", ignoreCase = true)
                // The crawler user agent gets the SEO page with og:image and the
                // canonical post URL. The Android/browser UA gets a JS-only shell
                // with no thumbnail, which is why Threads previews looked blank.
                add(normalized to "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)")
                add(normalized to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
                if ("/post/" in normalized) {
                    val base = normalized.substringBefore("?").trimEnd('/')
                    add("$base/embed?_fb_noscript=1" to "curl/8.5.0")
                }
            } else {
                add(url to "curl/8.5.0")
                add(url to "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)")
                add(url to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36")
            }
        }

        var firstImageFallback: MediaPreview? = null
        val videoVersionsBlockRegex = Regex(""""video_versions"\s*:\s*\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL)
        val dashManifestRegex = Regex(""""video_dash_manifest"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val urlInsideJsonRegex = Regex(""""url"\s*:\s*"(https?:[^"]+)"""")
        val mp4Regex = Regex("""(https?:[^"'\s<>]+\.mp4[^"'\s<>]*)""", RegexOption.IGNORE_CASE)

        for ((idx, pair) in candidateTargets.withIndex()) {
            val (targetUrl, ua) = pair
            if (idx > 0) {
                runCatching { Thread.sleep(500L) }
            }
            var hitRateLimit = false
            val preview = runCatching {
                val (conn, finalUrl) = openSafePublicConnection(
                    targetUrl,
                    connectTimeoutMs = 8000,
                    readTimeoutMs = 8000,
                    headers = mapOf(
                        "User-Agent" to ua,
                        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                        "Accept-Language" to "en-US,en;q=0.9",
                    ),
                )
                val code: Int
                val html: String
                try {
                    code = conn.responseCode
                    if (code == 429) {
                        val cooldown = parseRetryAfterMs(conn)
                        if (isThreads) {
                            threadsRateLimitedUntilMs = System.currentTimeMillis() + cooldown
                        }
                        hitRateLimit = true
                        DiagnosticLog.log("WebMeta429", "HTTP 429 cooldown=${cooldown / 1000}s")
                        return@runCatching null
                    }
                    if (code !in 200..299) return@runCatching null
                    html = conn.inputStream.bufferedReader().use { it.readText().take(3 * 1024 * 1024) }
                } finally {
                    conn.disconnect()
                }
                DiagnosticLog.log("WebMeta", "ua=${ua.take(16)} target=${finalUrl.takeLast(24)} HTTP $code len=${html.length}")

                val meta = ZarditParser.extractOgMeta(html)
                val platform = detectPlatformName(url).uppercase(Locale.US)
                val title = ZarditParser.decodeBasicHtml(meta["og:description"] ?: meta["og:title"] ?: meta["twitter:title"] ?: "$platform post")
                val ogImage = meta["og:image:secure_url"] ?: meta["og:image"] ?: meta["twitter:image"]

                var threadsEmbedHtml: String? = null
                var threadsPostUrl: String? = null
                if (isThreads) {
                    threadsPostUrl = ZarditParser.extractThreadsPostUrl(html, finalUrl)
                    if (threadsPostUrl != null) {
                        val embedTarget = threadsPostUrl.substringBefore("?").trimEnd('/') + "/embed?_fb_noscript=1"
                        if (embedTarget != targetUrl) {
                            threadsEmbedHtml = fetchHtmlPage(embedTarget, "curl/8.5.0")
                        }
                    }
                }
                val threadsEmbed = threadsEmbedHtml?.let { ZarditParser.extractThreadsEmbedMedia(it) }
                val contentImage = threadsEmbed?.imageUrls?.firstOrNull()
                var imgUrl = if (isThreads && contentImage != null) contentImage else ogImage
                if (isThreads && imgUrl != null && ZarditParser.isBrandLogoOrLoginPage(title, imgUrl)) {
                    imgUrl = contentImage?.takeIf { it != imgUrl }
                }

                val postShortcode = threadsPostUrl
                    ?.let { Regex("""/post/([A-Za-z0-9_-]+)""").find(it)?.groupValues?.getOrNull(1) }
                    ?: Regex("""/post/([A-Za-z0-9_-]+)""").find(finalUrl)?.groupValues?.getOrNull(1)
                val windows = buildList {
                    if (postShortcode != null) {
                        Regex(""""code"\s*:\s*"${Regex.escape(postShortcode)}"""").findAll(html).forEach { m ->
                            val start = (m.range.first - 15_000).coerceAtLeast(0)
                            val end = (m.range.last + 15_000).coerceAtMost(html.length)
                            add(html.substring(start, end))
                        }
                    }
                    add(html)
                    threadsEmbedHtml?.let { add(it) }
                }
                val author = if (isThreads) {
                    ZarditParser.decodeBasicHtml(meta["og:title"] ?: platform).substringBefore(" (@").ifBlank { platform }
                } else {
                    ZarditParser.decodeBasicHtml(meta["og:title"] ?: platform)
                }

                // Multi-slide Threads carousels (photo+video or multi-video) come from embed HTML in slide order
                val threadsSlides = if (isThreads) {
                    threadsEmbedHtml?.let { ZarditParser.extractThreadsEmbedSlides(it) }.orEmpty()
                } else {
                    emptyList()
                }
                if (isThreads && threadsSlides.size > 1) {
                    val mediaId = postShortcode ?: url.hashCode().toString()
                    val imageSlideUrls = threadsSlides.filter { !it.isVideo }.map { it.url }.toSet()
                    val singleVideoDash = if (threadsSlides.count { it.isVideo } == 1) {
                        windows.firstNotNullOfOrNull { win ->
                            dashManifestRegex.findAll(win).firstNotNullOfOrNull { dm ->
                                parseDashManifest(dm.groupValues[1].unescapeJsonUrl().replace("\\n", "\n"))
                                    ?.takeIf { it.videoOptions.isNotEmpty() }
                            }
                        }
                    } else {
                        null
                    }
                    val items = threadsSlides.mapIndexed { idx, slide ->
                        val slideId = "${mediaId}_${idx + 1}"
                        if (slide.isVideo) {
                            val opts = singleVideoDash?.videoOptions ?: listOf(
                                VideoOption(720, "720p", "HD", "MP4 · Direct stream", null, directUrl = slide.url),
                            )
                            CarouselItem(
                                index = idx,
                                id = slideId,
                                title = "Video ${idx + 1}",
                                isImage = false,
                                url = threadsPostUrl ?: url,
                                thumbnailUrl = imgUrl?.takeIf { it !in imageSlideUrls },
                                videoOptions = opts,
                                directVideoUrl = opts.firstOrNull()?.directUrl ?: slide.url,
                                directAudioUrl = singleVideoDash?.audioUrl,
                            )
                        } else {
                            CarouselItem(
                                index = idx,
                                id = slideId,
                                title = "Photo ${idx + 1}",
                                isImage = true,
                                url = slide.url,
                                thumbnailUrl = slide.url,
                                imageUrl = slide.url,
                            )
                        }
                    }
                    buildCarouselMediaPreview(
                        context = context,
                        mediaId = mediaId,
                        url = url,
                        title = title,
                        author = author,
                        basePlatform = platform,
                        items = items,
                        usedInstagramAuth = false,
                    )?.let { return@runCatching it }
                }

                // Prefer full multi-quality DASH manifest when Threads provides it
                for (win in windows) {
                    dashManifestRegex.findAll(win).forEach { dm ->
                        val xml = dm.groupValues[1].unescapeJsonUrl().replace("\\n", "\n")
                        val parsedDash = parseDashManifest(xml)
                        if (parsedDash != null && parsedDash.videoOptions.isNotEmpty()) {
                            return@runCatching MediaPreview(
                                mediaId = postShortcode ?: url.hashCode().toString(),
                                url = url,
                                title = title,
                                author = author,
                                platform = "$platform · VIDEO",
                                durationText = "",
                                thumbnailUrl = imgUrl,
                                videoOptions = parsedDash.videoOptions,
                                audioOptions = if (parsedDash.audioUrl != null) {
                                    listOf(AudioOption("orig_m4a", "Best Audio", "M4A / AAC · Native quality", null, isOriginal = true, approxSizeBytes = parsedDash.audioBytes))
                                } else {
                                    emptyList()
                                },
                                directVideoUrl = parsedDash.videoOptions.first().directUrl,
                                directAudioUrl = parsedDash.audioUrl,
                                imageUrls = listOfNotNull(imgUrl),
                                sanitizedTitle = ZarditParser.sanitizeTitle(title, platform),
                            )
                        }
                    }
                }

                val scopedHtml = windows.first()
                val videoVersionsUrl = videoVersionsBlockRegex.findAll(scopedHtml)
                    .mapNotNull { blockMatch ->
                        val block = blockMatch.groupValues[1]
                        if (block.contains("url")) {
                            urlInsideJsonRegex.find(block)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
                        } else null
                    }
                    .firstOrNull()

                val videoUrl = threadsEmbed?.videoUrls?.firstOrNull()
                    ?: (meta["og:video:secure_url"] ?: meta["og:video"] ?: meta["twitter:player:stream"])
                        ?.takeIf { it.startsWith("http") }
                    ?: videoVersionsUrl
                    ?: Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""")
                        .find(scopedHtml)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
                    ?: Regex("""<(?:video|source)[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(html)?.groupValues?.getOrNull(1)?.replace("&amp;", "&")
                    ?: mp4Regex.findAll(scopedHtml)
                        .map { it.groupValues[1].unescapeJsonUrl() }
                        .firstOrNull { candidate ->
                            !candidate.contains("rsrc.php", ignoreCase = true) &&
                                candidate.startsWith("http")
                        }

                if (!videoUrl.isNullOrBlank()) {
                    val size = probeUrlSize(videoUrl)
                    val origW = Regex(""""original_width"\s*:\s*(\d+)""").find(scopedHtml)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val origH = Regex(""""original_height"\s*:\s*(\d+)""").find(scopedHtml)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val resTier = if (origW > 0 && origH > 0) minOf(origW, origH) else 0
                    val resLabel = if (resTier > 0) "${resTier}p" else "Original"
                    val resBadge = if (resTier > 0) qualityBadge(resTier).ifEmpty { "MP4" } else "MP4"
                    return@runCatching MediaPreview(
                        mediaId = postShortcode ?: url.hashCode().toString(),
                        url = url,
                        title = title,
                        author = author,
                        platform = "$platform · VIDEO",
                        durationText = "",
                        thumbnailUrl = imgUrl,
                        videoOptions = listOf(
                            VideoOption(resTier, resLabel, resBadge, "MP4 · Direct stream", size),
                        ),
                        audioOptions = emptyList(),
                        imageUrls = listOfNotNull(imgUrl),
                        directVideoUrl = videoUrl,
                        sanitizedTitle = ZarditParser.sanitizeTitle(title, platform),
                    )
                }

                val fallbackImages = if (isThreads) {
                    threadsEmbed?.imageUrls.orEmpty().ifEmpty { listOfNotNull(imgUrl) }
                } else {
                    listOfNotNull(imgUrl)
                }
                val firstImage = fallbackImages.firstOrNull()
                if (!firstImage.isNullOrBlank() && firstImage.startsWith("http") &&
                    !ZarditParser.isBrandLogoOrLoginPage(title, firstImage) &&
                    firstImageFallback == null
                ) {
                    firstImageFallback = MediaPreview(
                        mediaId = postShortcode ?: url.hashCode().toString(),
                        url = url,
                        title = title,
                        author = author,
                        platform = "$platform · IMAGE",
                        durationText = if (fallbackImages.size > 1) "${fallbackImages.size} images" else "1 image",
                        thumbnailUrl = firstImage,
                        videoOptions = emptyList(),
                        audioOptions = emptyList(),
                        imageUrls = fallbackImages,
                        sanitizedTitle = ZarditParser.sanitizeTitle(title, platform),
                    )
                }
                null
            }.onFailure { err ->
                DiagnosticLog.log("WebMetaErr", err.message ?: err::class.java.simpleName)
            }.getOrNull()

            if (hitRateLimit) break
            if (preview != null) return preview
        }
        return firstImageFallback
    }

    private fun fetchWithFacebookCookies(context: Context, url: String): MediaPreview? = runCatching {
        throttleMetaFetch(1_100L)
        val ua = genuineBrowserUserAgent(context)
        val jsonStr = FacebookAuth.withTempCookieFile(context) { cookieFile ->
            val req = YoutubeDLRequest(url).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--ignore-no-formats-error")
                addOption("--sleep-requests", "1")
                addOption("--user-agent", ua)
                addOption("--cookies", cookieFile.absolutePath)
            }
            YoutubeDL.getInstance().execute(req, null, null).out
        }
        if (jsonStr.isBlank()) return@runCatching null
        val json = JSONObject(jsonStr)
        val formatsArr = json.optJSONArray("formats")
        val durationSec = json.optInt("duration", 0)
        val rawTitle = ZarditParser.decodeBasicHtml(json.optString("title").ifBlank { "Facebook Video" })
        val id = json.optString("id").ifBlank { url.hashCode().toString() }
        val uploader = ZarditParser.decodeBasicHtml(json.optString("uploader").ifBlank { "Facebook" })
        val thumb = bestUncroppedImageFromJson(json)

        var bestAudioSize = 0L
        val videoOpts = buildList {
            val buckets = listOf(1440, 1080, 720, 480, 360)
            val bestByBucket = mutableMapOf<Int, VideoOption>()
            if (formatsArr != null) {
                for (i in 0 until formatsArr.length()) {
                    val f = formatsArr.optJSONObject(i) ?: continue
                    if (f.optString("vcodec") == "none" && f.optString("acodec") != "none") {
                        val s = f.optLong("filesize", 0L).takeIf { it > 0L }
                            ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                            ?: f.optString("url").takeIf { it.startsWith("http") }?.let { probeUrlSize(it) }
                            ?: 0L
                        if (s > bestAudioSize) bestAudioSize = s
                    }
                }
                for (i in 0 until formatsArr.length()) {
                    val f = formatsArr.optJSONObject(i) ?: continue
                    val ext = f.optString("ext").lowercase(Locale.US)
                    val vc = f.optString("vcodec")
                    if (ext in imageExts || ext == "mhtml" || vc == "none" || vc == "images") continue
                    if (ext !in videoContainers && vc.isBlank()) continue
                    val note = f.optString("format_note")
                    val fid = f.optString("format_id")
                    val fidLow = fid.lowercase(Locale.US)
                    val tier = classifyVideoTier(f.optInt("width", 0), f.optInt("height", 0), note, buckets)
                        ?: when {
                            fidLow in setOf("hd", "dash_hd") || "hd" in note.lowercase(Locale.US) -> 720
                            fidLow in setOf("sd", "dash_sd") || "sd" in note.lowercase(Locale.US) -> 480
                            else -> 0
                        }
                    val needsMux = f.optString("acodec") == "none"
                    val fmtUrl = f.optString("url").takeIf { it.startsWith("http") }
                    val rawSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                        ?: fmtUrl?.let { probeUrlSize(it) }
                    val totalSize = rawSize?.let { it + (if (needsMux) bestAudioSize else 0L) }
                    val label = if (tier > 0) "${tier}p" else "Original"
                    val badge = if (tier > 0) qualityBadge(tier).ifEmpty { "MP4" } else "MP4"
                    bestByBucket.putIfAbsent(
                        tier,
                        VideoOption(tier, label, badge, "MP4 · Facebook", totalSize, formatId = fid.ifBlank { null }, needsAudioMux = needsMux),
                    )
                }
            }
            addAll(bestByBucket.values.sortedByDescending { it.height })
        }
        if (videoOpts.isEmpty()) return@runCatching null

        MediaPreview(
            mediaId = id,
            url = url,
            title = rawTitle,
            author = uploader,
            platform = "FACEBOOK · VIDEO",
            durationText = formatDuration(durationSec),
            thumbnailUrl = thumb,
            videoOptions = videoOpts,
            audioOptions = defaultAudioOptions.map { opt ->
                val est = if (durationSec > 0) (durationSec.toLong() * (opt.bitrateKbps ?: 128).toLong() * 1000L) / 8L else null
                opt.copy(approxSizeBytes = est)
            },
            imageUrls = listOfNotNull(thumb),
            usedInstagramAuth = true,
            sanitizedTitle = ZarditParser.sanitizeTitle(rawTitle, "Facebook_$id"),
        )
    }.getOrNull()

    private fun fetchFacebookHtmlFallback(context: Context, url: String, useFbCookies: Boolean): MediaPreview? {
        val cookieHeader = if (useFbCookies) FacebookAuth.getCookieHeader(context) else null
        val profiles = buildList {
            if (cookieHeader != null) {
                add("Mozilla/5.0 (X11; Linux x86_64; rv:132.0) Gecko/20100101 Firefox/132.0" to cookieHeader)
                add("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/125.0 Mobile Safari/537.36" to cookieHeader)
            }
            add("Mozilla/5.0 (X11; Linux x86_64; rv:132.0) Gecko/20100101 Firefox/132.0" to null)
            add("curl/8.5.0" to null)
            add("facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)" to null)
        }

        for ((idx, pair) in profiles.withIndex()) {
            val (ua, ck) = pair
            if (idx > 0) runCatching { Thread.sleep(450L) }
            var hitRateLimit = false
            val localCookies = mutableMapOf<String, String>()
            val parsed = runCatching {
                val headers = buildMap {
                    put("User-Agent", ua)
                    put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    put("Accept-Language", "en-US,en;q=0.9")
                    if (ua.contains("Firefox") || ua.contains("Chrome")) {
                        put("Sec-Fetch-Mode", "navigate")
                    }
                    if (ck != null) {
                        put("Cookie", ck)
                    }
                }
                val (conn, finalUrl) = openSafePublicConnection(
                    url,
                    connectTimeoutMs = 9000,
                    readTimeoutMs = 9000,
                    headers = headers,
                    cookieJar = localCookies,
                )
                val body = try {
                    if (conn.responseCode == 429) {
                        fbRateLimitedUntilMs = System.currentTimeMillis() + parseRetryAfterMs(conn, 20 * 60_000L)
                        hitRateLimit = true
                        return@runCatching null
                    }
                    if (conn.responseCode !in 200..299) return@runCatching null
                    conn.inputStream.bufferedReader().use { it.readText().take(4 * 1024 * 1024) }
                } finally {
                    conn.disconnect()
                }
                DiagnosticLog.log("FBHtml", "ua=${ua.take(12)} auth=${ck != null} len=${body.length}")
                ZarditParser.parseFacebookHtml(body, finalUrl)
            }.onFailure { err ->
                DiagnosticLog.log("FBHtmlErr", err.message ?: err::class.java.simpleName)
            }.getOrNull()
            if (hitRateLimit) return null
            if (parsed == null) continue

            if (parsed.videoOptions.isNotEmpty() && parsed.directVideoUrl != null) {
                val size = parsed.videoOptions.firstOrNull()?.approxSizeBytes ?: probeUrlSize(parsed.directVideoUrl)
                val opts = parsed.videoOptions.mapIndexed { i, opt ->
                    if (i == 0 && opt.approxSizeBytes == null) opt.copy(approxSizeBytes = size) else opt
                }
                return MediaPreview(
                    mediaId = parsed.mediaId,
                    url = url,
                    title = parsed.title,
                    author = parsed.author,
                    platform = "FACEBOOK · VIDEO",
                    durationText = "",
                    thumbnailUrl = parsed.thumbnailUrl,
                    videoOptions = opts,
                    audioOptions = if (parsed.directAudioUrl != null) {
                        listOf(AudioOption("orig_m4a", "Best Audio", "M4A / AAC · Native quality", null, isOriginal = true, approxSizeBytes = parsed.audioBytes))
                    } else {
                        defaultAudioOptions.map { it.copy(approxSizeBytes = size?.let { s -> (s / 5L).coerceAtLeast(80_000L) }) }
                    },
                    directVideoUrl = parsed.directVideoUrl,
                    directAudioUrl = parsed.directAudioUrl,
                    imageUrls = parsed.imageUrls,
                    usedInstagramAuth = useFbCookies,
                    sanitizedTitle = ZarditParser.sanitizeTitle(parsed.title, "Facebook_${parsed.mediaId}"),
                )
            }

            if (parsed.imageUrls.isNotEmpty()) {
                return MediaPreview(
                    mediaId = parsed.mediaId,
                    url = url,
                    title = parsed.title,
                    author = "${parsed.author} · ${parsed.imageUrls.size} image${if (parsed.imageUrls.size == 1) "" else "s"}",
                    platform = "FACEBOOK · IMAGE",
                    durationText = "${parsed.imageUrls.size} image${if (parsed.imageUrls.size == 1) "" else "s"}",
                    thumbnailUrl = parsed.imageUrls.first(),
                    videoOptions = emptyList(),
                    audioOptions = emptyList(),
                    imageUrls = parsed.imageUrls,
                    usedInstagramAuth = useFbCookies,
                    sanitizedTitle = ZarditParser.sanitizeTitle(parsed.title, "Facebook_${parsed.mediaId}"),
                )
            }
        }
        return null
    }

    private fun detectPlatformName(url: String): String =
        ZarditParser.detectPlatformName(url)

    private fun friendlyError(raw: String, isInstagram: Boolean = false, isFacebook: Boolean = false): String {
        val lower = raw.lowercase(Locale.US)
        return when {
            "empty media response" in lower || "login" in lower || "cookies" in lower || "certain audiences" in lower ||
                (isFacebook && ("no video found" in lower || "http error 404" in lower || "http error 400" in lower)) ->
                when {
                    isInstagram -> "This Instagram post requires sign-in or is restricted. Tap \"IG/FB\" at the top to connect your account locally, or retry later."
                    isFacebook -> "This Facebook post may be private or restricted. Tap \"IG/FB\" at the top to connect Facebook locally, or retry later."
                    else -> "This post requires login or is temporarily rate-limited by the platform. Try updating the Engine or retry later."
                }
            "no video formats found" in lower || "no video in this post" in lower ->
                "No downloadable video or image was found at this link."
            else -> {
                raw.lineSequence()
                    .firstOrNull { line ->
                        val trimmed = line.trim()
                        trimmed.isNotBlank() &&
                            !trimmed.startsWith("WARNING:", ignoreCase = true) &&
                            !trimmed.contains("github.com/yt-dlp") &&
                            !trimmed.contains("yt-dlp -U")
                    }
                    ?.removePrefix("ERROR:")
                    ?.trim()
                    ?: "Could not fetch media info."
            }
        }
    }

    private fun fetchPlaylistPreview(url: String): MediaPreview? = runCatching {
        val request = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
        }
        val response = YoutubeDL.getInstance().execute(request, null, null)
        val json = JSONObject(response.out)
        val entriesArr = json.optJSONArray("entries") ?: return@runCatching null
        if (entriesArr.length() == 0) return@runCatching null

        val entries = buildList {
            for (i in 0 until entriesArr.length()) {
                val obj = entriesArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { "${i + 1}" }
                val entryUrl = obj.optString("url").ifBlank { obj.optString("webpage_url") }
                    .let { raw ->
                        if (raw.startsWith("http")) raw else "https://www.youtube.com/watch?v=$id"
                    }
                val thumb = bestUncroppedImageFromJson(obj)
                add(
                    PlaylistEntry(
                        index = i + 1,
                        id = id,
                        title = ZarditParser.decodeBasicHtml(obj.optString("title").ifBlank { "Item ${i + 1}" }),
                        url = entryUrl,
                        durationText = formatDuration(obj.optInt("duration", 0)),
                        thumbnailUrl = thumb,
                    ),
                )
            }
        }
        if (entries.isEmpty()) return@runCatching null

        val platform = json.optString("extractor_key", "PLAYLIST")
            .replace("Tab", "")
            .uppercase(Locale.US)
        val plTitle = ZarditParser.decodeBasicHtml(json.optString("title").ifBlank { "Playlist (${entries.size} items)" })
        MediaPreview(
            mediaId = json.optString("id").ifBlank { url.hashCode().toString() },
            url = url,
            title = plTitle,
            author = ZarditParser.decodeBasicHtml(json.optString("uploader").ifBlank { "${entries.size} items" }),
            platform = "$platform · PLAYLIST",
            durationText = "${entries.size} items",
            thumbnailUrl = entries.firstOrNull()?.thumbnailUrl,
            videoOptions = listOf(
                VideoOption(1080, "1080p", "Full HD", "MP4 · Native mux", null),
                VideoOption(720, "720p", "HD", "MP4 · H.264", null),
                VideoOption(480, "480p", "SD", "MP4 · H.264", null),
                VideoOption(360, "360p", "Low", "MP4 · H.264", null),
            ),
            audioOptions = defaultAudioOptions,
            isPlaylist = true,
            playlistEntries = entries,
            sanitizedTitle = ZarditParser.sanitizeTitle(plTitle, platform),
        )
    }.getOrNull()

    fun parseRangeSelection(input: String, total: Int): Set<Int> =
        ZarditParser.parseRangeSelection(input, total)

    private fun probeUrlSize(url: String): Long? {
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

    fun qualityTag(
        mode: DownloadMode,
        videoHeight: Int?,
        audioOption: AudioOption?,
        imageFormat: ImageFormat = ImageFormat.ORIGINAL,
        clipRange: ClipRange? = null,
    ): String {
        val base = when (mode) {
            DownloadMode.VIDEO, DownloadMode.MIXED -> if (videoHeight != null && videoHeight > 0) "${videoHeight}p" else "original"
            DownloadMode.AUDIO -> when {
                audioOption?.requiresFfmpeg == true && audioOption.bitrateKbps != null -> "${audioOption.bitrateKbps}kbps"
                audioOption?.isOriginal == true -> "original"
                else -> "compact"
            }
            DownloadMode.IMAGE -> imageFormat.id
        }
        return if (clipRange != null && (mode == DownloadMode.VIDEO || mode == DownloadMode.AUDIO)) {
            "$base ${clipRange.fileTag}"
        } else {
            base
        }
    }

    fun targetExtension(
        mode: DownloadMode,
        audioOption: AudioOption?,
        imageFormat: ImageFormat = ImageFormat.ORIGINAL,
    ): String = when (mode) {
        DownloadMode.VIDEO, DownloadMode.MIXED -> "mp4"
        DownloadMode.AUDIO -> audioOption?.ext ?: "m4a"
        DownloadMode.IMAGE -> imageFormat.ext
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

    private fun prepareCoverArtFile(workDir: File, coverUrl: String?): File? {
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

    private fun downloadDirectHttp(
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
                        if (processId != null && processId in cancelledDirectIds) {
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

    data class SubtitleTrackRequest(
        val lang: String,
        val isAuto: Boolean = false,
        val url: String? = null,
        val ext: String = "vtt",
        val displayTitle: String = lang,
    )

    data class SubtitleOutcome(
        val saved: SaveResult? = null,
        val localFile: File? = null,
        val error: String? = null,
    )

    data class MultiSubtitleOutcome(
        val savedFiles: List<SaveResult> = emptyList(),
        val localTracks: List<Pair<SubtitleTrackRequest, File>> = emptyList(),
        val errors: List<String> = emptyList(),
        val existingFiles: List<String> = emptyList(),
    )

    fun subtitleAnchorFileName(customTitle: String?, mediaId: String): String {
        val safeTitle = customTitle?.takeIf { it.isNotBlank() }?.let { ZarditParser.sanitizeTitle(it) } ?: "Subtitles"
        val cleanId = mediaId.ifBlank { "sub" }
        return "$safeTitle [$cleanId].srt"
    }

    fun download(
        context: Context,
        url: String,
        mode: DownloadMode,
        videoHeight: Int?,
        audioOption: AudioOption?,
        treeUri: Uri?,
        processId: String,
        directVideoUrl: String? = null,
        directAudioUrl: String? = null,
        useInstagramCookies: Boolean = false,
        customTitle: String? = null,
        formatId: String? = null,
        needsAudioMux: Boolean = false,
        resumeDir: File? = null,
        shouldKeepWorkDirOnExit: () -> Boolean = { false },
        coverUrl: String? = null,
        artistName: String? = null,
        customMediaId: String? = null,
        subtitleLang: String? = null,
        subtitleAuto: Boolean = false,
        subtitleUrl: String? = null,
        subtitleExt: String? = null,
        subtitles: List<SubtitleTrackRequest> = emptyList(),
        subtitleDelivery: SubtitleDelivery = SubtitleDelivery.SEPARATE,
        clipStartSec: Int? = null,
        clipEndSec: Int? = null,
        onProgress: (Float, String) -> Unit,
    ): SaveResult {
        val clipRange = if (clipStartSec != null && clipEndSec != null) {
            require(clipStartSec >= 0 && clipEndSec > clipStartSec) {
                "End time must be greater than start time."
            }
            ClipRange(clipStartSec, clipEndSec)
        } else {
            null
        }
        val qTag = qualityTag(mode, videoHeight, audioOption, clipRange = clipRange)
        val workDir = (resumeDir ?: File(context.cacheDir, "zardit_dl_$processId")).apply {
            if (resumeDir == null) {
                deleteRecursively()
            }
            mkdirs()
        }

        val resolvedSubtitles = if (subtitles.isNotEmpty()) {
            subtitles
        } else if (!subtitleLang.isNullOrBlank()) {
            listOf(
                SubtitleTrackRequest(
                    lang = subtitleLang.trim(),
                    isAuto = subtitleAuto,
                    url = subtitleUrl,
                    ext = subtitleExt ?: "vtt",
                    displayTitle = subtitleLang.trim(),
                ),
            )
        } else {
            emptyList()
        }

        try {
            val localMediaFile = downloadMediaCore(
                context = context,
                url = url,
                mode = mode,
                videoHeight = videoHeight,
                audioOption = audioOption,
                processId = processId,
                workDir = workDir,
                qTag = qTag,
                directVideoUrl = directVideoUrl,
                directAudioUrl = directAudioUrl,
                useInstagramCookies = useInstagramCookies,
                customTitle = customTitle,
                formatId = formatId,
                needsAudioMux = needsAudioMux,
                isResume = resumeDir != null,
                coverUrl = coverUrl,
                artistName = artistName,
                customMediaId = customMediaId,
                clipRange = clipRange,
                onProgress = onProgress,
            )

            if (mode == DownloadMode.VIDEO && resolvedSubtitles.isNotEmpty()) {
                val wantSeparate = subtitleDelivery == SubtitleDelivery.SEPARATE || subtitleDelivery == SubtitleDelivery.BOTH
                val wantEmbed = subtitleDelivery == SubtitleDelivery.EMBED || subtitleDelivery == SubtitleDelivery.BOTH

                if (!wantEmbed) {
                    val savedVideo = saveOutputFile(context, localMediaFile, mode, treeUri)
                    val subMulti = downloadSubtitleTracks(
                        context = context,
                        url = url,
                        workDir = workDir,
                        processId = "${processId}_sub",
                        mediaFileName = savedVideo.fileName,
                        tracks = resolvedSubtitles,
                        useInstagramCookies = useInstagramCookies,
                        treeUri = treeUri,
                        saveToOutput = true,
                        clipRange = clipRange,
                        onProgress = onProgress,
                    )
                    val subNames = subMulti.savedFiles.map { it.fileName }
                    val combinedErr = subMulti.errors.joinToString("; ").ifBlank { null }
                    return savedVideo.copy(
                        subtitleFileName = subNames.firstOrNull(),
                        subtitleError = combinedErr,
                        subtitleFileNames = subNames,
                        subtitleErrors = subMulti.errors,
                    )
                }

                val subDir = File(workDir, "subs_stage").apply { mkdirs() }
                val subMulti = downloadSubtitleTracks(
                    context = context,
                    url = url,
                    workDir = subDir,
                    processId = "${processId}_sub",
                    mediaFileName = localMediaFile.name,
                    tracks = resolvedSubtitles,
                    useInstagramCookies = useInstagramCookies,
                    treeUri = treeUri,
                    saveToOutput = wantSeparate,
                    clipRange = clipRange,
                    onProgress = onProgress,
                )

                var finalMediaFile = localMediaFile
                var embeddedLabels = emptyList<String>()
                var embedErr: String? = null
                if (subMulti.localTracks.isNotEmpty()) {
                    onProgress(98f, "98% · Embedding subtitles into MP4…")
                    val embeddedOut = File(workDir, "${localMediaFile.nameWithoutExtension}.embedded.mp4")
                    val ffmpegInputs = subMulti.localTracks.map { (req, file) ->
                        FfmpegSubtitleInput(
                            file = file,
                            isoLang = ZarditParser.iso639_2Code(req.lang),
                            title = req.displayTitle,
                        )
                    }
                    val embedRes = FfmpegAddonManager.embedSubtitlesInMp4(
                        context = context,
                        videoFile = localMediaFile,
                        subtitles = ffmpegInputs,
                        outputMp4 = embeddedOut,
                    )
                    if (embedRes.ok && embeddedOut.isFile && embeddedOut.length() > 1024L) {
                        val targetOut = File(workDir, localMediaFile.name)
                        if (embeddedOut.renameTo(targetOut) || runCatching { embeddedOut.copyTo(targetOut, overwrite = true); true }.getOrDefault(false)) {
                            finalMediaFile = targetOut
                        } else {
                            finalMediaFile = embeddedOut
                        }
                        embeddedLabels = subMulti.localTracks.map { it.first.displayTitle }
                    } else {
                        embedErr = embedRes.error ?: "Failed to embed subtitles into MP4."
                    }
                }

                val savedVideo = saveOutputFile(context, finalMediaFile, mode, treeUri)
                val subNames = subMulti.savedFiles.map { it.fileName }
                val allErrors = buildList {
                    addAll(subMulti.errors)
                    if (!embedErr.isNullOrBlank()) add(embedErr)
                }
                return savedVideo.copy(
                    subtitleFileName = subNames.firstOrNull(),
                    subtitleError = allErrors.joinToString("; ").ifBlank { null },
                    subtitleFileNames = subNames,
                    subtitleErrors = allErrors,
                    embeddedSubtitleLabels = embeddedLabels,
                    embedError = embedErr,
                )
            }

            return saveOutputFile(context, localMediaFile, mode, treeUri)
        } finally {
            cancelledDirectIds.remove(processId)
            cancelledDirectIds.remove("${processId}_sub")
            if (!shouldKeepWorkDirOnExit()) {
                workDir.deleteRecursively()
            }
        }
    }

    fun downloadSubtitleOnly(
        context: Context,
        url: String,
        mediaFileName: String,
        subtitleLang: String,
        subtitleAuto: Boolean,
        subtitleUrl: String?,
        subtitleExt: String?,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        processId: String,
        autoSuffix: Boolean = false,
        onProgress: (Float, String) -> Unit,
    ): SubtitleOutcome {
        val workDir = File(context.cacheDir, "zardit_sub_$processId").apply {
            deleteRecursively()
            mkdirs()
        }
        return try {
            saveSubtitleSidecar(
                context = context,
                url = url,
                workDir = workDir,
                processId = processId,
                mediaFileName = mediaFileName,
                subtitleLang = subtitleLang.trim(),
                subtitleAuto = subtitleAuto,
                subtitleUrl = subtitleUrl,
                subtitleExt = subtitleExt,
                useInstagramCookies = useInstagramCookies,
                treeUri = treeUri,
                autoSuffix = autoSuffix,
                saveToOutput = true,
                onProgress = onProgress,
            )
        } finally {
            cancelledDirectIds.remove(processId)
            workDir.deleteRecursively()
        }
    }

    fun downloadSubtitlesOnly(
        context: Context,
        url: String,
        mediaFileName: String,
        tracks: List<SubtitleTrackRequest>,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        processId: String,
        checkExisting: Boolean = true,
        onProgress: (Float, String) -> Unit,
    ): MultiSubtitleOutcome {
        val workDir = File(context.cacheDir, "zardit_subs_$processId").apply {
            deleteRecursively()
            mkdirs()
        }
        return try {
            downloadSubtitleTracks(
                context = context,
                url = url,
                workDir = workDir,
                processId = processId,
                mediaFileName = mediaFileName,
                tracks = tracks,
                useInstagramCookies = useInstagramCookies,
                treeUri = treeUri,
                saveToOutput = true,
                checkExisting = checkExisting,
                onProgress = onProgress,
            )
        } finally {
            cancelledDirectIds.remove(processId)
            workDir.deleteRecursively()
        }
    }

    private fun downloadSubtitleTracks(
        context: Context,
        url: String,
        workDir: File,
        processId: String,
        mediaFileName: String,
        tracks: List<SubtitleTrackRequest>,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        saveToOutput: Boolean,
        checkExisting: Boolean = false,
        clipRange: ClipRange? = null,
        onProgress: (Float, String) -> Unit,
    ): MultiSubtitleOutcome {
        val manualLangs = tracks.filter { !it.isAuto }.map { it.lang.trim().lowercase(Locale.US) }.toSet()
        val savedFiles = mutableListOf<SaveResult>()
        val localTracks = mutableListOf<Pair<SubtitleTrackRequest, File>>()
        val errors = mutableListOf<String>()
        val existingFiles = mutableListOf<String>()

        tracks.forEachIndexed { idx, req ->
            if (processId in cancelledDirectIds) {
                throw CancellationException("Download cancelled or paused.")
            }
            val cleanLang = req.lang.trim()
            if (cleanLang.isEmpty()) return@forEachIndexed
            val autoSuffix = req.isAuto && cleanLang.lowercase(Locale.US) in manualLangs

            if (checkExisting && saveToOutput) {
                val existing = findExistingSubtitle(
                    context = context,
                    mediaFileName = mediaFileName,
                    subtitleLang = cleanLang,
                    treeUri = treeUri,
                    autoSuffix = autoSuffix,
                )
                if (existing != null) {
                    existingFiles += existing
                    return@forEachIndexed
                }
            }

            val trackDir = File(workDir, "t_$idx").apply { mkdirs() }
            val outcome = saveSubtitleSidecar(
                context = context,
                url = url,
                workDir = trackDir,
                processId = processId,
                mediaFileName = mediaFileName,
                subtitleLang = cleanLang,
                subtitleAuto = req.isAuto,
                subtitleUrl = req.url,
                subtitleExt = req.ext,
                useInstagramCookies = useInstagramCookies,
                treeUri = treeUri,
                autoSuffix = autoSuffix,
                saveToOutput = saveToOutput,
                clipRange = clipRange,
                onProgress = onProgress,
            )
            if (outcome.saved != null) {
                savedFiles += outcome.saved
            }
            if (outcome.localFile != null) {
                localTracks += req to outcome.localFile
            }
            if (outcome.error != null) {
                errors += "${req.displayTitle}: ${outcome.error}"
            }
        }

        return MultiSubtitleOutcome(
            savedFiles = savedFiles,
            localTracks = localTracks,
            errors = errors,
            existingFiles = existingFiles,
        )
    }

    private fun executeYtDlpRequest(
        context: Context,
        url: String,
        req: YoutubeDLRequest,
        processId: String,
        useInstagramCookies: Boolean,
        progressCallback: (Float, Long, String) -> Unit,
    ) {
        req.addOption("-c")
        val platform = detectPlatformName(url)
        if (platform == "Facebook" && FacebookAuth.hasSession(context)) {
            req.addOption("--user-agent", genuineBrowserUserAgent(context))
            req.addOption("--sleep-requests", "1")
            FacebookAuth.withTempCookieFile(context) { cookieFile ->
                req.addOption("--cookies", cookieFile.absolutePath)
                YoutubeDL.getInstance().execute(req, processId, progressCallback)
            }
        } else if (useInstagramCookies && InstagramAuth.hasSession(context)) {
            req.addOption("--user-agent", genuineBrowserUserAgent(context))
            req.addOption("--sleep-requests", "1")
            InstagramAuth.withTempCookieFile(context) { cookieFile ->
                req.addOption("--cookies", cookieFile.absolutePath)
                YoutubeDL.getInstance().execute(req, processId, progressCallback)
            }
        } else {
            YoutubeDL.getInstance().execute(req, processId, progressCallback)
        }
    }

    private fun sleepWithCancel(processId: String, delayMs: Long) {
        var remaining = delayMs
        while (remaining > 0L) {
            if (processId in cancelledDirectIds) {
                throw CancellationException("Download cancelled or paused.")
            }
            val chunk = minOf(remaining, 250L)
            Thread.sleep(chunk)
            remaining -= chunk
        }
    }

    private fun normalizeSubtitleToSrt(file: File, clipRange: ClipRange? = null): File? {
        if (!file.isFile || file.length() == 0L) return file
        var current = file
        if (current.extension.equals("vtt", ignoreCase = true)) {
            val srtText = runCatching {
                ZarditParser.convertVttToSrt(current.readText(Charsets.UTF_8))
            }.getOrDefault("")
            if (srtText.isNotBlank()) {
                val srtFile = File(current.parentFile, "${current.nameWithoutExtension}.srt")
                val wrote = runCatching {
                    srtFile.writeText(srtText, Charsets.UTF_8)
                    if (srtFile != current) current.delete()
                    srtFile
                }.getOrNull()
                if (wrote != null) current = wrote
            }
        }
        if (clipRange != null && current.extension.equals("srt", ignoreCase = true)) {
            val raw = runCatching { current.readText(Charsets.UTF_8) }.getOrDefault("")
            val trimmed = ZarditParser.trimSrtToRange(raw, clipRange.startSeconds, clipRange.endSeconds)
            if (trimmed.isBlank()) {
                current.delete()
                return null
            }
            runCatching { current.writeText(trimmed, Charsets.UTF_8) }
        }
        return current
    }

    private fun saveSubtitleSidecar(
        context: Context,
        url: String,
        workDir: File,
        processId: String,
        mediaFileName: String,
        subtitleLang: String,
        subtitleAuto: Boolean,
        subtitleUrl: String?,
        subtitleExt: String?,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        autoSuffix: Boolean = false,
        saveToOutput: Boolean = true,
        clipRange: ClipRange? = null,
        onProgress: (Float, String) -> Unit,
    ): SubtitleOutcome {
        if (subtitleLang.isBlank() || mediaFileName.isBlank()) return SubtitleOutcome()
        onProgress(97f, "97% · Downloading subtitles ($subtitleLang)…")
        val mediaStem = File(mediaFileName).nameWithoutExtension
        val ext = subtitleExt?.trim()?.lowercase(Locale.US)
            ?.takeIf { it in ZarditParser.subtitleExtPriority } ?: "vtt"

        var lastError: Throwable? = null
        if (!subtitleUrl.isNullOrBlank() && ZarditParser.isSafePublicUrl(subtitleUrl)) {
            val targetName = ZarditParser.subtitleSidecarFileName(mediaStem, subtitleLang, ext, autoSuffix)
            val directSubFile = File(workDir, targetName)
            val retryDelaysMs = longArrayOf(5_000L, 15_000L)
            for (attempt in 0..retryDelaysMs.size) {
                directSubFile.delete()
                val attemptErr = runCatching {
                    downloadDirectHttp(
                        fileUrl = subtitleUrl,
                        destFile = directSubFile,
                        progressStart = 97f,
                        progressSpan = 2f,
                        processId = processId,
                        allowResume = false,
                        onProgress = { _, _ -> },
                    )
                }.exceptionOrNull()
                if (attemptErr == null && directSubFile.isFile && directSubFile.length() > 0L) {
                    val prepared = normalizeSubtitleToSrt(directSubFile, clipRange)
                        ?: return SubtitleOutcome(error = "No $subtitleLang subtitle cues in selected time range.")
                    val saved = if (saveToOutput) {
                        saveOutputFile(context, prepared, DownloadMode.VIDEO, treeUri)
                    } else {
                        null
                    }
                    return SubtitleOutcome(saved = saved, localFile = prepared)
                }
                directSubFile.delete()
                if (attemptErr is CancellationException) throw attemptErr
                lastError = attemptErr
                val msg = attemptErr?.message.orEmpty()
                val is429 = "429" in msg
                if (!is429 || attempt == retryDelaysMs.size) {
                    break
                }
                val delayMs = retryDelaysMs[attempt]
                onProgress(97f, "97% · Subtitles rate-limited (HTTP 429), retrying in ${delayMs / 1000}s…")
                sleepWithCancel(processId, delayMs)
            }
            if ("429" in (lastError?.message.orEmpty())) {
                val friendly = ZarditParser.friendlySubtitleError(lastError?.message.orEmpty())
                DiagnosticLog.log("SubErr", friendly)
                return SubtitleOutcome(error = friendly)
            }
        }

        val subDir = File(workDir, "sub_tmp").apply { mkdirs() }
        val ytOutcome = runCatching {
            val req = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--skip-download")
                if (subtitleAuto) {
                    addOption("--write-auto-subs")
                } else {
                    addOption("--write-subs")
                }
                addOption("--sub-langs", "^${Regex.escape(subtitleLang)}$")
                addOption("--sub-format", "srt/vtt/best")
                addOption("-o", "${subDir.absolutePath}/$mediaStem.%(ext)s")
            }
            executeYtDlpRequest(
                context = context,
                url = url,
                req = req,
                processId = processId,
                useInstagramCookies = useInstagramCookies,
                progressCallback = { _, _, _ -> },
            )
            val written = subDir.listFiles()?.firstOrNull { file ->
                file.isFile && file.length() > 0L &&
                    ZarditParser.matchesExistingSubtitleName(file.name, mediaFileName, subtitleLang)
            } ?: subDir.listFiles()?.firstOrNull { file ->
                file.isFile && file.length() > 0L &&
                    file.extension.lowercase(Locale.US) in ZarditParser.subtitleExtPriority
            } ?: return@runCatching SubtitleOutcome(error = "No $subtitleLang subtitles were returned for this video.")

            val desiredName = ZarditParser.subtitleSidecarFileName(
                mediaStem = mediaStem,
                subtitleLang = subtitleLang,
                ext = written.extension.lowercase(Locale.US),
                autoSuffix = autoSuffix,
            )
            val normalizedNameFile = if (written.name == desiredName) {
                written
            } else {
                val target = File(subDir, desiredName)
                if (written.renameTo(target)) target else written
            }
            val prepared = normalizeSubtitleToSrt(normalizedNameFile, clipRange)
                ?: return@runCatching SubtitleOutcome(error = "No $subtitleLang subtitle cues in selected time range.")
            val saved = if (saveToOutput) {
                saveOutputFile(context, prepared, DownloadMode.VIDEO, treeUri)
            } else {
                null
            }
            SubtitleOutcome(saved = saved, localFile = prepared)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            val friendly = ZarditParser.friendlySubtitleError(
                err.message ?: lastError?.message.orEmpty(),
            )
            DiagnosticLog.log("SubErr", friendly)
            SubtitleOutcome(error = friendly)
        }
        return ytOutcome
    }

    private fun downloadMediaCore(
        context: Context,
        url: String,
        mode: DownloadMode,
        videoHeight: Int?,
        audioOption: AudioOption?,
        processId: String,
        workDir: File,
        qTag: String,
        directVideoUrl: String?,
        directAudioUrl: String?,
        useInstagramCookies: Boolean,
        customTitle: String?,
        formatId: String?,
        needsAudioMux: Boolean,
        isResume: Boolean,
        coverUrl: String?,
        artistName: String?,
        customMediaId: String?,
        clipRange: ClipRange? = null,
        onProgress: (Float, String) -> Unit,
    ): File {
        fun muxOrFallback(vidFile: File, audFile: File, outFile: File) {
            try {
                NativeMuxer.muxMp4(
                    vidFile,
                    audFile,
                    outFile,
                    clipStartSec = clipRange?.startSeconds,
                    clipEndSec = clipRange?.endSeconds,
                )
            } catch (muxErr: Throwable) {
                if (muxErr is IllegalArgumentException) throw muxErr
                if (FfmpegAddonManager.isInstalled(context)) {
                    if (clipRange == null) {
                        if (FfmpegAddonManager.muxToMp4(context, vidFile, audFile, outFile)) {
                            return
                        }
                    } else {
                        val muxTemp = File(workDir, "addon_mux_tmp.mp4")
                        if (FfmpegAddonManager.muxToMp4(context, vidFile, audFile, muxTemp)) {
                            try {
                                NativeMuxer.trimMp4(
                                    muxTemp,
                                    outFile,
                                    clipRange.startSeconds,
                                    clipRange.endSeconds,
                                )
                                return
                            } finally {
                                muxTemp.delete()
                            }
                        }
                    }
                }
                throw muxErr
            }
        }

        fun trimVideoIfClipped(rawFile: File): File {
            if (clipRange == null) return rawFile
            onProgress(96f, "96% · Trimming clip (${clipRange.startLabel} → ${clipRange.endLabel})…")
            val src = File(workDir, "raw_${rawFile.name}")
            src.delete()
            if (!rawFile.renameTo(src)) {
                rawFile.copyTo(src, overwrite = true)
                rawFile.delete()
            }
            val clipped = File(workDir, rawFile.name)
            try {
                NativeMuxer.trimMp4(src, clipped, clipRange.startSeconds, clipRange.endSeconds)
            } finally {
                src.delete()
            }
            return clipped
        }

        fun finalizeAudioFile(rawFile: File, wantMp3: Boolean): File {
            if (wantMp3) {
                val mp3Out = File(workDir, "${rawFile.nameWithoutExtension}.mp3")
                val coverFile = prepareCoverArtFile(workDir, coverUrl)
                var mp3Input = rawFile
                var trimmedTemp: File? = null
                if (clipRange != null) {
                    onProgress(84f, "84% · Trimming audio clip (${clipRange.startLabel} → ${clipRange.endLabel})…")
                    val ext = rawFile.extension.lowercase(Locale.US)
                    if (ext == "m4a" || ext == "mp4") {
                        val m4aClip = File(workDir, "trimmed_${rawFile.nameWithoutExtension}.m4a")
                        val nativeTrimOk = runCatching {
                            NativeMuxer.trimAudioM4a(rawFile, m4aClip, clipRange.startSeconds, clipRange.endSeconds)
                            true
                        }.getOrElse { err ->
                            if (err is IllegalArgumentException) throw err
                            false
                        }
                        if (nativeTrimOk) {
                            mp3Input = m4aClip
                            trimmedTemp = m4aClip
                        }
                    }
                }
                onProgress(88f, "88% · Converting to MP3 (FFmpeg)…")
                val converted = FfmpegAddonManager.convertAudioToMp3(
                    context = context,
                    inputFile = mp3Input,
                    outputMp3 = mp3Out,
                    bitrateKbps = audioOption?.bitrateKbps ?: 192,
                    coverFile = coverFile,
                    title = customTitle ?: rawFile.nameWithoutExtension,
                    artist = artistName,
                    clipStartSec = if (trimmedTemp == null) clipRange?.startSeconds else null,
                    clipEndSec = if (trimmedTemp == null) clipRange?.endSeconds else null,
                )
                if (converted) {
                    trimmedTemp?.delete()
                    return mp3Out
                }
                if (clipRange != null) {
                    if (trimmedTemp != null && trimmedTemp.isFile && trimmedTemp.length() > 256L) {
                        val fallbackM4a = File(workDir, "${rawFile.nameWithoutExtension}.m4a")
                        if (!trimmedTemp.renameTo(fallbackM4a)) {
                            trimmedTemp.copyTo(fallbackM4a, overwrite = true)
                            trimmedTemp.delete()
                        }
                        return fallbackM4a
                    }
                    error("Failed to trim and convert MP3 clip.")
                }
            }
            if (clipRange == null) return rawFile
            onProgress(96f, "96% · Trimming audio clip (${clipRange.startLabel} → ${clipRange.endLabel})…")
            val src = File(workDir, "raw_${rawFile.name}")
            src.delete()
            if (!rawFile.renameTo(src)) {
                rawFile.copyTo(src, overwrite = true)
                rawFile.delete()
            }
            val clipped = File(workDir, rawFile.name)
            try {
                NativeMuxer.trimAudioM4a(src, clipped, clipRange.startSeconds, clipRange.endSeconds)
            } finally {
                src.delete()
            }
            return clipped
        }

        val safePrefix = customTitle?.takeIf { it.isNotBlank() }?.let { ZarditParser.sanitizeTitle(it) }
        val mediaId = customMediaId?.takeIf { it.isNotBlank() }
            ?: Regex("""(?:v=|youtu\.be/|shorts/|/reel/|/reels/|/p/|/tv/|/post/)([A-Za-z0-9_-]{6,})""")
                .find(url)?.groupValues?.getOrNull(1) ?: url.hashCode().toString()
        val idTemplate = customMediaId?.takeIf { it.isNotBlank() } ?: "%(id)s"

        if (mode == DownloadMode.AUDIO && !directAudioUrl.isNullOrBlank()) {
            onProgress(15f, "15% · Awakening Charizard…")
            val wantMp3 = audioOption?.requiresFfmpeg == true && FfmpegAddonManager.isInstalled(context)
            val srcFile = File(workDir, "${safePrefix ?: "Audio"} [$qTag] [$mediaId].m4a")
            downloadDirectHttp(
                directAudioUrl,
                srcFile,
                10f,
                if (wantMp3) 70f else 85f,
                processId = processId,
                allowResume = isResume,
                onProgress = onProgress,
            )
            return finalizeAudioFile(srcFile, wantMp3)
        }

        if (!directVideoUrl.isNullOrBlank() && mode == DownloadMode.VIDEO && (!needsAudioMux || !directAudioUrl.isNullOrBlank())) {
            onProgress(15f, "15% · Awakening Charizard…")
            val outFile = File(workDir, "${safePrefix ?: "Video"} [$qTag] [$mediaId].mp4")
            if (needsAudioMux && !directAudioUrl.isNullOrBlank()) {
                val vidTemp = File(workDir, "direct_video.mp4")
                val audTemp = File(workDir, "direct_audio.m4a")
                downloadDirectHttp(directVideoUrl, vidTemp, 5f, 70f, processId = processId, allowResume = isResume, onProgress = onProgress)
                downloadDirectHttp(directAudioUrl, audTemp, 75f, 18f, processId = processId, allowResume = isResume, onProgress = onProgress)
                onProgress(95f, ZarditFlavor.formatProgressLine("ffmpeg", 95f))
                muxOrFallback(vidTemp, audTemp, outFile)
                return outFile
            } else {
                downloadDirectHttp(directVideoUrl, outFile, 5f, 92f, processId = processId, allowResume = isResume, onProgress = onProgress)
                return trimVideoIfClipped(outFile)
            }
        }

        val titleTemplate = if (!safePrefix.isNullOrBlank()) safePrefix else "%(title).65B"
        val progressCallback: (Float, Long, String) -> Unit = { progress, _, line ->
            val pct = if (progress >= 0f) progress.coerceIn(0f, 100f) else 0f
            val friendly = ZarditFlavor.formatProgressLine(line, pct)
            onProgress(pct, friendly)
        }

        fun runRequest(req: YoutubeDLRequest) {
            executeYtDlpRequest(
                context = context,
                url = url,
                req = req,
                processId = processId,
                useInstagramCookies = useInstagramCookies,
                progressCallback = progressCallback,
            )
        }

        if (mode == DownloadMode.AUDIO) {
            val wantMp3 = audioOption?.requiresFfmpeg == true && FfmpegAddonManager.isInstalled(context)
            val formatSpec = if (audioOption?.isOriginal == true || wantMp3) {
                "bestaudio[ext=m4a]/bestaudio"
            } else {
                "bestaudio[abr<=140][ext=m4a]/bestaudio[ext=m4a]/bestaudio"
            }
            val req = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("-f", formatSpec)
                addOption("-o", "${workDir.absolutePath}/$titleTemplate [$qTag] [$idTemplate].%(ext)s")
            }
            runRequest(req)
            val outputFile = workDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: error("Download finished, but no output file was found.")
            return finalizeAudioFile(outputFile, wantMp3)
        }

        // Video mode (no FFmpeg):
        val h = videoHeight ?: 1080

        // 1. Exact formatId selected (already muxed -> download directly; video-only -> download + MediaMuxer)
        if (!formatId.isNullOrBlank() && !needsAudioMux) {
            val exactReq = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("-f", formatId)
                addOption("-o", "${workDir.absolutePath}/$titleTemplate [$qTag] [$idTemplate].%(ext)s")
            }
            runRequest(exactReq)
            val out = workDir.listFiles()
                ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
            if (out != null) return trimVideoIfClipped(out)
        }

        if (needsAudioMux || (formatId.isNullOrBlank() && h > 720)) {
            val vidTemp = File(workDir, "video_only.mp4")
            val audTemp = File(workDir, "audio_only.m4a")
            var boundaryError: IllegalArgumentException? = null
            val muxedResult = runCatching {
                val vidReq = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    if (!formatId.isNullOrBlank()) {
                        addOption("-f", formatId)
                    } else {
                        addOption("-f", "bestvideo[ext=mp4]/bestvideo")
                        addOption("-S", "res:$h,proto,vcodec:h264")
                    }
                    addOption("-o", vidTemp.absolutePath)
                }
                runRequest(vidReq)

                val audReq = YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    addOption("-f", "bestaudio[ext=m4a]/bestaudio")
                    addOption("-o", audTemp.absolutePath)
                }
                runRequest(audReq)

                if (vidTemp.isFile && vidTemp.length() > 1024L && audTemp.isFile && audTemp.length() > 1024L) {
                    onProgress(95f, ZarditFlavor.formatProgressLine("ffmpeg", 95f))
                    val finalName = "${safePrefix ?: "Video"} [$qTag] [$mediaId].mp4"
                    val muxedOut = File(workDir, finalName)
                    muxOrFallback(vidTemp, audTemp, muxedOut)
                    muxedOut
                } else {
                    null
                }
            }.onFailure { err ->
                if (err is IllegalArgumentException) {
                    boundaryError = err
                } else {
                    DiagnosticLog.log("MuxErr", err.message ?: err::class.java.simpleName)
                }
            }.getOrNull()
            boundaryError?.let { throw it }
            if (muxedResult != null) return muxedResult
            vidTemp.delete()
            audTemp.delete()
        }

        // Single pre-muxed stream fallback using res:<height> sort (works for Shorts, ultrawide, and normal 16:9)
        val singleReq = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("-f", "best[ext=mp4]/best")
            if (h > 0) {
                addOption("-S", "res:$h,proto,vcodec:h264")
            }
            addOption("-o", "${workDir.absolutePath}/$titleTemplate [$qTag] [$idTemplate].%(ext)s")
        }
        runRequest(singleReq)

        val outputFile = workDir.listFiles()
            ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: error("Download finished, but the output file was empty or missing.")

        return trimVideoIfClipped(outputFile)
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
            // Keep the reason diagnosable without logging the full signed query.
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

    fun cancel(processId: String) {
        cancelledDirectIds.add(processId)
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    fun updateYtDlp(context: Context): String {
        val status = YoutubeDL.getInstance().updateYoutubeDL(
            context,
            YoutubeDL.UpdateChannel.STABLE,
        )
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".zip") || f.name.endsWith(".tmp")) {
                runCatching { f.delete() }
            }
        }
        val ver = runCatching { YoutubeDL.getInstance().version(context) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val verSuffix = if (ver != null) " (v$ver)" else ""
        return when (status) {
            YoutubeDL.UpdateStatus.DONE -> "Engine leveled up!$verSuffix"
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Engine is already at max level!$verSuffix"
            else -> "Engine update completed.$verSuffix"
        }
    }

    private fun saveOutputFile(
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

    private fun qualityBadge(height: Int): String = ZarditParser.qualityBadge(height)

    fun formatFileSize(bytes: Long?): String = ZarditParser.formatFileSize(bytes)

    private fun formatDuration(seconds: Int): String = ZarditParser.formatDuration(seconds)
}
