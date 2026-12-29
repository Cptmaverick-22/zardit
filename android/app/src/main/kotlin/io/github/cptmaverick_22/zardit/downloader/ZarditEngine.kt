package io.github.cptmaverick_22.zardit.downloader

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.FacebookAuth
import io.github.cptmaverick_22.zardit.data.InstagramAuth
import io.github.cptmaverick_22.zardit.data.ZarditPrefs
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

object ZarditEngine {
    const val FETCH_PROCESS_ID = "zardit_fetch"
    private const val INFO_JSON_CACHE_TTL_MS = 15 * 60_000L
    private const val INFO_JSON_CACHE_MAX_FILES = 16
    private const val INFO_JSON_MEM_MAX = 8

    private data class CachedInfoEntry(
        val json: JSONObject,
        val cachedAtMs: Long,
    )

    private val infoMemoryCache: MutableMap<String, CachedInfoEntry> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedInfoEntry>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, CachedInfoEntry>?): Boolean =
                size > INFO_JSON_MEM_MAX
        },
    )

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
            PlatformExtractors.throttleMetaFetch(1_100L)
            fetchCarouselOrSingleFromJson(context, cleanUrl, useIgCookies = false)?.let { return it }
        }

        val info = try {
            if (earlyPlatform == "Threads") {
                val now = System.currentTimeMillis()
                if (now < PlatformExtractors.threadsRateLimitedUntilMs) {
                    throw IllegalStateException(
                        "Threads temporarily rate-limited requests (HTTP 429). Wait a few minutes before retrying.",
                    )
                }
                PlatformExtractors.throttleMetaFetch(1_000L)
                PlatformExtractors.fetchThreadsCarouselIfAny(context, cleanUrl)?.let { return it }
            } else if (earlyPlatform == "Instagram" || earlyPlatform == "Facebook") {
                PlatformExtractors.throttleMetaFetch(1_100L)
            }
            fetchYtDlpJson(cleanUrl, context)
        } catch (t: Throwable) {
            val msg = t.message.orEmpty()
            DiagnosticLog.log("getInfoError", msg)
            val platform = detectPlatformName(cleanUrl)
            val isIg = platform == "Instagram"
            val isFb = platform == "Facebook"
            val isThreads = platform == "Threads"
            val isRateLimited = PlatformExtractors.isIgRateLimitMessage(msg)
            val isNoVideo = msg.contains("No video formats found", ignoreCase = true) ||
                msg.contains("no video in this post", ignoreCase = true) ||
                msg.contains("No video found", ignoreCase = true) ||
                msg.contains("HTTP Error 404", ignoreCase = true) ||
                msg.contains("HTTP Error 400", ignoreCase = true)

            if (isThreads) {
                if (isRateLimited) {
                    PlatformExtractors.threadsRateLimitedUntilMs = System.currentTimeMillis() + 10 * 60_000L
                }
                PlatformExtractors.fetchWebMetaFallback(cleanUrl, context)?.let { return it }
                if (System.currentTimeMillis() < PlatformExtractors.threadsRateLimitedUntilMs || isRateLimited) {
                    throw IllegalStateException(
                        "Threads temporarily rate-limited requests (HTTP 429). Wait a few minutes before trying again.",
                    )
                }
            }

            if (isFb) {
                val now = System.currentTimeMillis()
                if (isRateLimited) {
                    PlatformExtractors.fbRateLimitedUntilMs = now + 20 * 60_000L
                }
                val hasFb = FacebookAuth.hasSession(context) && now >= PlatformExtractors.fbRateLimitedUntilMs
                if (hasFb && !isNoVideo) {
                    PlatformExtractors.fetchWithFacebookCookies(context, cleanUrl)?.let { return it }
                }
                if (System.currentTimeMillis() < PlatformExtractors.fbRateLimitedUntilMs) {
                    throw IllegalStateException(
                        "Facebook temporarily limited requests to protect your session. Wait 15–20 minutes before retrying.",
                    )
                }
                PlatformExtractors.fetchFacebookHtmlFallback(context, cleanUrl, useFbCookies = hasFb)?.let { return it }
            }

            if (isIg) {
                val now = System.currentTimeMillis()
                if (isRateLimited) {
                    PlatformExtractors.igRateLimitedUntilMs = now + 30 * 60_000L
                }
                if (!isRateLimited) {
                    PlatformExtractors.fetchInstagramEmbedFallback(cleanUrl, context)?.let { return it }
                }

                val hasIg = InstagramAuth.hasSession(context)
                if (hasIg) {
                    if (System.currentTimeMillis() < PlatformExtractors.igRateLimitedUntilMs) {
                        throw IllegalStateException(
                            "Instagram temporarily limited requests to protect your account. Wait 15–30 minutes before fetching with your IG session, or use public links.",
                        )
                    }
                    if (!isNoVideo) {
                        PlatformExtractors.fetchWithInstagramCookies(context, cleanUrl)?.let { return it }
                    }
                    if (System.currentTimeMillis() < PlatformExtractors.igRateLimitedUntilMs) {
                        throw IllegalStateException(
                            "Instagram asked to slow down ('Try Again Later'). Paused IG account fetches to protect your account — wait a while before retrying.",
                        )
                    }
                    PlatformExtractors.fetchInstagramViaWebView(context, cleanUrl)?.let { return it }
                } else if (isNoVideo) {
                    fetchImageFallback(context, cleanUrl, useIgCookies = false)?.let { return it }
                }
            } else if (!isFb && !isThreads && isNoVideo) {
                fetchImageFallback(context, cleanUrl, useIgCookies = false)?.let { return it }
            }

            if (msg.contains("generic", ignoreCase = true) || msg.contains("Unsupported URL", ignoreCase = true)) {
                PlatformExtractors.fetchWebMetaFallback(cleanUrl, context)?.let { return it }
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

        val pendingAudioProbeUrl = if (bestAudioSize <= 0L) {
            formatList
                .filter { f ->
                    jsonSafeString(f, "vcodec") == "none" &&
                        jsonSafeString(f, "acodec").let { it.isNotEmpty() && it != "none" } &&
                        jsonSafeString(f, "url").isNotEmpty()
                }
                .maxByOrNull { f -> if (jsonSafeString(f, "ext").equals("m4a", ignoreCase = true)) 1 else 0 }
                ?.let { jsonSafeString(it, "url").takeIf { u -> u.startsWith("http") } }
        } else {
            null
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

        // Batch-probe sizes in a single parallel pass (audio + winning tier formats missing metadata sizes)
        val tierOptions = bestByTier.values
            .map { it.second }
            .sortedByDescending { it.height }
        val tierUrlsToProbe = buildList {
            if (!pendingAudioProbeUrl.isNullOrBlank()) add(pendingAudioProbeUrl)
            tierOptions
                .filter { it.approxSizeBytes == null && it.formatId != null }
                .mapNotNull { formatUrlsById[it.formatId]?.takeIf { u -> u.startsWith("http") } }
                .forEach { add(it) }
        }
        val tierProbedSizes = if (tierUrlsToProbe.isNotEmpty()) {
            MediaTransfer.probeUrlSizesBatch(tierUrlsToProbe)
        } else {
            emptyMap()
        }
        if (bestAudioSize <= 0L && !pendingAudioProbeUrl.isNullOrBlank()) {
            bestAudioSize = tierProbedSizes[pendingAudioProbeUrl] ?: 0L
        }
        var videoOptions = tierOptions.map { opt ->
            if (opt.approxSizeBytes != null || opt.formatId == null) {
                opt
            } else {
                val u = formatUrlsById[opt.formatId]?.takeIf { it.startsWith("http") }
                val probed = u?.let { tierProbedSizes[it] }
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
            val pendingFallbackUrls = mutableMapOf<Int, String>()
            val rawFallbacks = buildList<VideoOption> {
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
                    val metaSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                    if (metaSize == null && probeTarget != null) {
                        pendingFallbackUrls[tier] = probeTarget
                    }
                    val label = if (tier > 0) "${tier}p" else "Original"
                    val badge = if (tier > 0) qualityBadge(tier).ifEmpty { "MP4" } else "MP4"
                    add(
                        VideoOption(
                            height = tier,
                            label = label,
                            badge = badge,
                            codecHint = "MP4 · H.264 + AAC",
                            approxSizeBytes = metaSize,
                            formatId = fid.takeIf { it.isNotBlank() },
                            needsAudioMux = false,
                        ),
                    )
                }
            }.sortedByDescending { it.height }
            val fallbackBatch = if (pendingFallbackUrls.isNotEmpty()) {
                MediaTransfer.probeUrlSizesBatch(pendingFallbackUrls.values)
            } else {
                emptyMap()
            }
            val parsedFallbacks = rawFallbacks.map { opt ->
                if (opt.approxSizeBytes != null) {
                    opt
                } else {
                    opt.copy(approxSizeBytes = pendingFallbackUrls[opt.height]?.let { fallbackBatch[it] })
                }
            }

            if (parsedFallbacks.isNotEmpty()) {
                videoOptions = parsedFallbacks
            } else {
                val probeTarget = infoUrl.takeIf { it.startsWith("http") }
                val fallbackSize = probeTarget?.let { MediaTransfer.probeUrlSize(it) }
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
        val chapterCount = if (isPureImage) 0 else ChapterHelper.parseChaptersJson(info.optJSONArray("chapters")).size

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
            chapterCount = chapterCount,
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
                var hop = if (current.startsWith("http://", ignoreCase = true)) {
                    "https://" + current.substring(7)
                } else {
                    current
                }
                repeat(5) {
                    if (!ZarditParser.isSafePublicUrl(hop, resolveDns = true)) return@repeat
                    val hopUrl = URL(hop)
                    val conn = (hopUrl.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        connectTimeout = 5000
                        readTimeout = 5000
                        setRequestProperty("User-Agent", "curl/8.5.0")
                        setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        if (igCookie != null && ZarditParser.isAllowedCookieDomain(hop, "instagram.com")) {
                            setRequestProperty("Cookie", igCookie)
                        } else if (fbCookie != null && ZarditParser.isAllowedCookieDomain(hop, "facebook.com")) {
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

    internal fun bestUncroppedImageFromJson(entry: JSONObject): String? {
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

    private fun infoCacheDir(context: Context): File =
        File(context.cacheDir, "zardit_info_cache").apply { mkdirs() }

    private fun infoCacheFile(context: Context, url: String): File {
        val canonical = ZarditParser.selectionUrlKey(url).ifBlank { url.trim() }
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(32)
        return File(infoCacheDir(context), "info_$hash.json")
    }

    private fun loadCachedYtDlpJson(context: Context?, url: String): File? {
        if (context == null) return null
        val file = runCatching { infoCacheFile(context, url) }.getOrNull() ?: return null
        if (!file.isFile || file.length() <= 2L) return null
        val ageMs = System.currentTimeMillis() - file.lastModified()
        if (ageMs < 0L || ageMs > INFO_JSON_CACHE_TTL_MS) {
            runCatching { file.delete() }
            return null
        }
        return file
    }

    private fun rememberYtDlpJson(context: Context?, url: String, rawJson: String) {
        if (context == null || rawJson.isBlank()) return
        runCatching {
            val dir = infoCacheDir(context)
            val target = infoCacheFile(context, url)
            val tmp = File(dir, "${target.name}.tmp")
            tmp.writeText(rawJson, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
            if (files.size > INFO_JSON_CACHE_MAX_FILES) {
                files.sortedBy { it.lastModified() }
                    .take(files.size - INFO_JSON_CACHE_MAX_FILES)
                    .forEach { it.delete() }
            }
        }
    }

    private fun infoCacheKey(url: String): String =
        ZarditParser.selectionUrlKey(url).ifBlank { url.trim() }

    private fun fetchYtDlpJson(url: String, context: Context? = null): JSONObject {
        val memKey = infoCacheKey(url)
        infoMemoryCache[memKey]?.let { entry ->
            val ageMs = System.currentTimeMillis() - entry.cachedAtMs
            if (ageMs in 0L..INFO_JSON_CACHE_TTL_MS) {
                DiagnosticLog.log("InfoCache", "Reused in-memory metadata JSON for $url")
                return entry.json
            }
            infoMemoryCache.remove(memKey)
        }
        loadCachedYtDlpJson(context, url)?.let { cachedFile ->
            val cachedObj = runCatching { JSONObject(cachedFile.readText(Charsets.UTF_8)) }.getOrNull()
            if (cachedObj != null) {
                infoMemoryCache[memKey] = CachedInfoEntry(cachedObj, cachedFile.lastModified())
                DiagnosticLog.log("InfoCache", "Reused cached metadata JSON for $url")
                return cachedObj
            }
            runCatching { cachedFile.delete() }
        }
        MediaTransfer.clearCancelled(FETCH_PROCESS_ID)
        val req = YoutubeDLRequest(url).apply {
            addOption("--dump-json")
            addOption("--no-warnings")
            addOption("--skip-download")
            addOption("--no-check-formats")
            if (!isPlaylistUrl(url)) {
                addOption("--no-playlist")
            }
        }
        val out = YoutubeDL.getInstance().execute(req, FETCH_PROCESS_ID, null).out
        val line = out.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("{") }
            ?: throw IllegalStateException("No media metadata returned.")
        val parsed = JSONObject(line)
        infoMemoryCache[memKey] = CachedInfoEntry(parsed, System.currentTimeMillis())
        rememberYtDlpJson(context, url, line)
        return parsed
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

        fun metaOrEstimatedSize(f: JSONObject): Long? {
            val exact = f.optLong("filesize", 0L).takeIf { it > 0L }
                ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
            if (exact != null) return exact
            if (durationSec > 0) {
                val tbr = f.optDouble("tbr", 0.0).takeIf { it > 0.0 }
                    ?: (f.optDouble("vbr", 0.0) + f.optDouble("abr", 0.0)).takeIf { it > 0.0 }
                if (tbr != null) {
                    return (tbr * 125.0 * durationSec).toLong().takeIf { it > 0L }
                }
            }
            return null
        }

        if (formatsArr != null && formatsArr.length() > 0) {
            for (i in 0 until formatsArr.length()) {
                val f = formatsArr.optJSONObject(i) ?: continue
                val vcodec = jsonSafeString(f, "vcodec")
                val acodec = jsonSafeString(f, "acodec")
                if (vcodec == "none" && acodec.isNotEmpty() && acodec != "none") {
                    val fUrl = jsonSafeString(f, "url").takeIf { it.startsWith("http") }
                    val s = metaOrEstimatedSize(f) ?: 0L
                    if (fUrl != null && (bestAudioUrl == null || s > bestAudioSize ||
                            (s == bestAudioSize && jsonSafeString(f, "ext").equals("m4a", ignoreCase = true)))
                    ) {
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
                        fallbackProgOpt = VideoOption(
                            height = 0,
                            label = "Original",
                            badge = "MP4",
                            codecHint = "MP4 · H.264 + AAC",
                            approxSizeBytes = metaOrEstimatedSize(f),
                            formatId = fId,
                            needsAudioMux = false,
                            directUrl = fmtUrl,
                        )
                    }
                    continue
                }
                if (ext != "mp4" && needsAudio) continue

                val rawSize = metaOrEstimatedSize(f)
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
                    approxSizeBytes = null,
                    formatId = null,
                    needsAudioMux = false,
                    directUrl = directUrl,
                )
            }
        }

        if (!hasAnyVideoStream) return null

        if (probeSizes) {
            val urlsToProbe = buildList {
                if (bestAudioSize <= 0L && bestAudioUrl != null) add(bestAudioUrl)
                bestByBucket.values.forEach { (_, opt) ->
                    if (opt.approxSizeBytes == null && opt.directUrl != null) add(opt.directUrl)
                }
                fallbackProgOpt?.let { fb ->
                    if (fb.approxSizeBytes == null && fb.directUrl != null) add(fb.directUrl)
                }
            }
            if (urlsToProbe.isNotEmpty()) {
                val probed = MediaTransfer.probeUrlSizesBatch(urlsToProbe)
                if (bestAudioSize <= 0L && bestAudioUrl != null) {
                    bestAudioSize = probed[bestAudioUrl] ?: 0L
                }
                for (tier in bestByBucket.keys.toList()) {
                    val (score, opt) = bestByBucket[tier] ?: continue
                    if (opt.approxSizeBytes == null && opt.directUrl != null) {
                        val base = probed[opt.directUrl]
                        val combined = base?.let { it + (if (opt.needsAudioMux) bestAudioSize else 0L) }
                        bestByBucket[tier] = score to opt.copy(approxSizeBytes = combined)
                    }
                }
                fallbackProgOpt = fallbackProgOpt?.let { fb ->
                    if (fb.approxSizeBytes == null && fb.directUrl != null) {
                        fb.copy(approxSizeBytes = probed[fb.directUrl])
                    } else {
                        fb
                    }
                }
            }
        }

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

    internal fun buildCarouselMediaPreview(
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

    internal fun parseCarouselEntriesJson(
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
        val ua = MediaTransfer.genuineBrowserUserAgent(context)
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

        return PlatformExtractors.fetchWebMetaFallback(url, context)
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
        MediaTransfer.clearCancelled(FETCH_PROCESS_ID)
        val request = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
            addOption("--no-warnings")
        }
        val response = YoutubeDL.getInstance().execute(request, FETCH_PROCESS_ID, null)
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
    ): String? = MediaTransfer.findExistingDownload(context, mediaId, qualityTag, extension, treeUri)

    fun findExistingSubtitle(
        context: Context,
        mediaFileName: String,
        subtitleLang: String,
        treeUri: Uri?,
        autoSuffix: Boolean = false,
    ): String? = MediaTransfer.findExistingSubtitle(context, mediaFileName, subtitleLang, treeUri, autoSuffix)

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

    fun subtitleAnchorFileName(customTitle: String?, mediaId: String, restrictAscii: Boolean = false): String {
        val safeTitle = customTitle?.takeIf { it.isNotBlank() }?.let {
            ZarditParser.sanitizeTitle(it, restrictAscii = restrictAscii)
        } ?: "Subtitles"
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

            fun applyChaptersAndSponsorBlock(targetFile: File): File {
                val prefs = ZarditPrefs(context)
                val embedChapters = prefs.isEmbedChaptersEnabled()
                val sbMode = prefs.getSponsorBlockMode()
                if (!embedChapters && sbMode == "off") return targetFile
                if (!FfmpegAddonManager.isInstalled(context)) {
                    DiagnosticLog.log("Chapters", "Skipped chapters/SponsorBlock: FFmpeg Addon not installed")
                    onProgress(95f, "95% · Chapters/SponsorBlock skipped (install FFmpeg Addon)")
                    return targetFile
                }

                val canClipConflict = clipRange != null
                val effectiveSbMode = if (canClipConflict) "off" else sbMode
                val ytId = ChapterHelper.extractYouTubeVideoId(url)
                val sponsorSegments = if (ytId != null && effectiveSbMode in setOf("mark", "remove")) {
                    onProgress(94f, "94% · Checking SponsorBlock segments…")
                    ChapterHelper.fetchSponsorSegments(ytId)
                } else {
                    emptyList()
                }

                val cachedInfoJson = infoMemoryCache[infoCacheKey(url)]?.json
                    ?: loadCachedYtDlpJson(context, url)?.let { file ->
                        runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull()
                    }
                val creatorChapters = if (embedChapters && !canClipConflict) {
                    ChapterHelper.parseChaptersJson(cachedInfoJson?.optJSONArray("chapters"))
                } else {
                    emptyList()
                }
                val durationSec = cachedInfoJson?.optDouble("duration", 0.0)?.takeIf { it > 0.0 }
                    ?: runCatching {
                        val retriever = android.media.MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(targetFile.absolutePath)
                            val ms = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                            ms / 1000.0
                        } finally {
                            retriever.release()
                        }
                    }.getOrDefault(0.0)

                if (effectiveSbMode == "remove" && sponsorSegments.isNotEmpty() && durationSec > 0.0) {
                    if (!FfmpegAddonManager.supportsSegmentRemoval(context)) {
                        DiagnosticLog.log("SponsorBlock", "Skipped segment removal: installed FFmpeg Addon lacks concat demuxer")
                        onProgress(95f, "95% · SponsorBlock removal skipped (update FFmpeg Addon)")
                        return targetFile
                    }
                    val keepRanges = ChapterHelper.computeKeepRanges(durationSec, sponsorSegments)
                    val coversAll = keepRanges.size == 1 &&
                        keepRanges[0].startSec <= 0.25 &&
                        kotlin.math.abs(durationSec - keepRanges[0].endSec) <= 0.25
                    if (keepRanges.isNotEmpty() && !coversAll) {
                        onProgress(96f, "96% · Removing SponsorBlock segments…")
                        val shiftedChapters = if (embedChapters && creatorChapters.isNotEmpty() && FfmpegAddonManager.supportsChapterEmbedding(context)) {
                            ChapterHelper.shiftChaptersForKeepRanges(creatorChapters, keepRanges)
                        } else {
                            emptyList()
                        }
                        val shiftedMeta = shiftedChapters.takeIf { it.isNotEmpty() }?.let(ChapterHelper::buildFfmetadata)
                        val ext = targetFile.extension.lowercase(Locale.US).ifBlank { "mp4" }
                        val trimmedOut = File(workDir, "${targetFile.nameWithoutExtension}.sb_trimmed.$ext")
                        val res = FfmpegAddonManager.removeSegmentsFromMedia(
                            context = context,
                            mediaFile = targetFile,
                            keepRanges = keepRanges,
                            outputFile = trimmedOut,
                            shiftedFfmetadata = shiftedMeta,
                        )
                        if (res.ok && trimmedOut.isFile && trimmedOut.length() > 1024L) {
                            val dest = File(workDir, targetFile.name)
                            if (trimmedOut.renameTo(dest) || runCatching { trimmedOut.copyTo(dest, overwrite = true); trimmedOut.delete(); true }.getOrDefault(false)) {
                                return dest
                            }
                            return trimmedOut
                        }
                        DiagnosticLog.log("SponsorBlock", "Segment removal failed, keeping original file: ${res.error}")
                        trimmedOut.delete()
                    }
                    return targetFile
                }

                val finalChapters = ChapterHelper.buildFinalChapters(
                    creatorChapters = creatorChapters,
                    sponsorSegments = sponsorSegments,
                    embedChapters = embedChapters && !canClipConflict,
                    sponsorMode = effectiveSbMode,
                    durationSec = durationSec,
                )
                if (finalChapters.isEmpty()) return targetFile
                if (!FfmpegAddonManager.supportsChapterEmbedding(context)) {
                    DiagnosticLog.log("Chapters", "Skipped chapter embedding: installed FFmpeg Addon lacks ffmetadata demuxer")
                    onProgress(95f, "95% · Chapters skipped (update FFmpeg Addon)")
                    return targetFile
                }
                onProgress(96f, "96% · Embedding chapters…")
                val meta = ChapterHelper.buildFfmetadata(finalChapters)
                val ext = targetFile.extension.lowercase(Locale.US).ifBlank { "mp4" }
                val chapteredOut = File(workDir, "${targetFile.nameWithoutExtension}.chapters.$ext")
                val res = FfmpegAddonManager.embedChaptersInMedia(
                    context = context,
                    mediaFile = targetFile,
                    ffmetadata = meta,
                    outputFile = chapteredOut,
                )
                if (res.ok && chapteredOut.isFile && chapteredOut.length() > 1024L) {
                    val dest = File(workDir, targetFile.name)
                    if (chapteredOut.renameTo(dest) || runCatching { chapteredOut.copyTo(dest, overwrite = true); chapteredOut.delete(); true }.getOrDefault(false)) {
                        return dest
                    }
                    return chapteredOut
                }
                DiagnosticLog.log("Chapters", "Chapter embed failed, keeping original file: ${res.error}")
                chapteredOut.delete()
                return targetFile
            }

            fun saveMediaWithCoverArt(targetFile: File): SaveResult {
                val processedFile = applyChaptersAndSponsorBlock(targetFile)
                val ext = processedFile.extension.lowercase(Locale.US)
                if (ext in setOf("mp4", "m4a", "m4v", "mov") && !coverUrl.isNullOrBlank()) {
                    runCatching {
                        val cropSquare = mode == DownloadMode.AUDIO && ZarditPrefs(context).isCropAudioArtworkEnabled()
                        val coverFile = MediaTransfer.prepareCoverArtFile(workDir, coverUrl, cropSquare = cropSquare)
                        if (coverFile == null) {
                            DiagnosticLog.log("CoverArt", "Cover download/decode skipped for ${processedFile.name}")
                        } else if (!Mp4CoverArt.embedCover(processedFile, coverFile)) {
                            DiagnosticLog.log("CoverArt", "MP4 covr embed skipped for ${processedFile.name}")
                        }
                    }.onFailure { err ->
                        DiagnosticLog.log("CoverArt", "Cover embed error: ${err.message ?: err::class.java.simpleName}")
                    }
                }
                return MediaTransfer.saveOutputFile(context, processedFile, mode, treeUri)
            }

            if (mode == DownloadMode.VIDEO && resolvedSubtitles.isNotEmpty()) {
                val wantSeparate = subtitleDelivery == SubtitleDelivery.SEPARATE || subtitleDelivery == SubtitleDelivery.BOTH
                val wantEmbed = subtitleDelivery == SubtitleDelivery.EMBED || subtitleDelivery == SubtitleDelivery.BOTH

                if (!wantEmbed) {
                    val savedVideo = saveMediaWithCoverArt(localMediaFile)
                    val subMulti = SubtitleDownloader.downloadSubtitleTracks(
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
                val subMulti = SubtitleDownloader.downloadSubtitleTracks(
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

                val savedVideo = saveMediaWithCoverArt(finalMediaFile)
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

            return saveMediaWithCoverArt(localMediaFile)
        } finally {
            MediaTransfer.clearCancelled(processId)
            MediaTransfer.clearCancelled("${processId}_sub")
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
    ): SubtitleOutcome = SubtitleDownloader.downloadSubtitleOnly(
        context = context,
        url = url,
        mediaFileName = mediaFileName,
        subtitleLang = subtitleLang,
        subtitleAuto = subtitleAuto,
        subtitleUrl = subtitleUrl,
        subtitleExt = subtitleExt,
        useInstagramCookies = useInstagramCookies,
        treeUri = treeUri,
        processId = processId,
        autoSuffix = autoSuffix,
        onProgress = onProgress,
    )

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
    ): MultiSubtitleOutcome = SubtitleDownloader.downloadSubtitlesOnly(
        context = context,
        url = url,
        mediaFileName = mediaFileName,
        tracks = tracks,
        useInstagramCookies = useInstagramCookies,
        treeUri = treeUri,
        processId = processId,
        checkExisting = checkExisting,
        onProgress = onProgress,
    )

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
                val coverFile = MediaTransfer.prepareCoverArtFile(
                    workDir,
                    coverUrl,
                    cropSquare = ZarditPrefs(context).isCropAudioArtworkEnabled(),
                )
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

        val safePrefix = customTitle?.takeIf { it.isNotBlank() }?.let {
            ZarditParser.sanitizeTitle(it, restrictAscii = ZarditPrefs(context).isRestrictFilenamesEnabled())
        }
        val mediaId = customMediaId?.takeIf { it.isNotBlank() }
            ?: Regex("""(?:v=|youtu\.be/|shorts/|/reel/|/reels/|/p/|/tv/|/post/)([A-Za-z0-9_-]{6,})""")
                .find(url)?.groupValues?.getOrNull(1) ?: url.hashCode().toString()
        val idTemplate = customMediaId?.takeIf { it.isNotBlank() } ?: "%(id)s"

        val multiRangeEnabled = ZarditPrefs(context).isMultiRangeDownloadEnabled()

        if (mode == DownloadMode.AUDIO && !directAudioUrl.isNullOrBlank()) {
            onProgress(15f, "15% · Awakening Charizard…")
            val wantMp3 = audioOption?.requiresFfmpeg == true && FfmpegAddonManager.isInstalled(context)
            val srcFile = File(workDir, "${safePrefix ?: "Audio"} [$qTag] [$mediaId].m4a")
            MediaTransfer.downloadDirectHttp(
                directAudioUrl,
                srcFile,
                10f,
                if (wantMp3) 70f else 85f,
                processId = processId,
                allowResume = isResume,
                multiRange = multiRangeEnabled,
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
                val progressLock = Any()
                var vidPct = 0f
                var audPct = 0f
                fun emitCombinedProgress() {
                    val totalPct = (5f + (vidPct * 0.72f + audPct * 0.16f)).coerceIn(5f, 94f)
                    onProgress(totalPct, ZarditFlavor.formatProgressLine("", totalPct))
                }
                val pool = Executors.newFixedThreadPool(2)
                val firstErr = AtomicReference<Throwable?>(null)
                val siblingAborted = AtomicBoolean(false)
                try {
                    val maxChunks = ZarditPrefs(context).getFragmentConcurrency()
                    val vFut = pool.submit {
                        try {
                            MediaTransfer.downloadDirectHttp(
                                directVideoUrl,
                                vidTemp,
                                0f,
                                100f,
                                processId = processId,
                                allowResume = isResume,
                                multiRange = multiRangeEnabled,
                                maxChunks = maxChunks,
                            ) { pct, _ ->
                                if (siblingAborted.get()) throw CancellationException("Download cancelled.")
                                synchronized(progressLock) {
                                    vidPct = pct
                                    emitCombinedProgress()
                                }
                            }
                        } catch (t: Throwable) {
                            siblingAborted.set(true)
                            firstErr.compareAndSet(null, t)
                            throw t
                        }
                    }
                    val aFut = pool.submit {
                        try {
                            MediaTransfer.downloadDirectHttp(
                                directAudioUrl,
                                audTemp,
                                0f,
                                100f,
                                processId = processId,
                                allowResume = isResume,
                                multiRange = multiRangeEnabled,
                                maxChunks = maxChunks,
                            ) { pct, _ ->
                                if (siblingAborted.get()) throw CancellationException("Download cancelled.")
                                synchronized(progressLock) {
                                    audPct = pct
                                    emitCombinedProgress()
                                }
                            }
                        } catch (t: Throwable) {
                            siblingAborted.set(true)
                            firstErr.compareAndSet(null, t)
                            throw t
                        }
                    }
                    runCatching { vFut.get() }.onFailure { firstErr.compareAndSet(null, it.cause ?: it) }
                    runCatching { aFut.get() }.onFailure { firstErr.compareAndSet(null, it.cause ?: it) }
                } finally {
                    pool.shutdownNow()
                }
                firstErr.get()?.let { throw it }
                onProgress(95f, ZarditFlavor.formatProgressLine("ffmpeg", 95f))
                muxOrFallback(vidTemp, audTemp, outFile)
                return outFile
            } else {
                MediaTransfer.downloadDirectHttp(
                    directVideoUrl,
                    outFile,
                    5f,
                    92f,
                    processId = processId,
                    allowResume = isResume,
                    multiRange = multiRangeEnabled,
                    maxChunks = ZarditPrefs(context).getFragmentConcurrency(),
                    onProgress = onProgress,
                )
                return trimVideoIfClipped(outFile)
            }
        }

        val titleTemplate = if (!safePrefix.isNullOrBlank()) safePrefix else "%(title).65B"
        val progressCallback: (Float, Long, String) -> Unit = { progress, _, line ->
            val pct = if (progress >= 0f) progress.coerceIn(0f, 100f) else 0f
            val friendly = ZarditFlavor.formatProgressLine(line, pct)
            onProgress(pct, friendly)
        }

        fun runBuiltRequest(buildReq: () -> YoutubeDLRequest) {
            val cachedJson = loadCachedYtDlpJson(context, url)
            if (cachedJson != null) {
                val cachedOutcome = runCatching {
                    val req = buildReq().apply {
                        addOption("--load-info-json", cachedJson.absolutePath)
                    }
                    SubtitleDownloader.executeYtDlpRequest(
                        context = context,
                        url = url,
                        req = req,
                        processId = processId,
                        useInstagramCookies = useInstagramCookies,
                        fastTransfer = true,
                        progressCallback = progressCallback,
                    )
                }
                if (cachedOutcome.isSuccess) return
                val err = cachedOutcome.exceptionOrNull()
                if (err is CancellationException || MediaTransfer.isCancelled(processId)) {
                    throw (err ?: CancellationException("Download cancelled."))
                }
                DiagnosticLog.log("InfoCache", "Cached info download retry without cache: ${err?.message}")
                infoMemoryCache.remove(infoCacheKey(url))
                runCatching { cachedJson.delete() }
            }
            SubtitleDownloader.executeYtDlpRequest(
                context = context,
                url = url,
                req = buildReq(),
                processId = processId,
                useInstagramCookies = useInstagramCookies,
                fastTransfer = true,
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
            runBuiltRequest {
                YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    addOption("-f", formatSpec)
                    addOption("-o", "${workDir.absolutePath}/$titleTemplate [$qTag] [$idTemplate].%(ext)s")
                }
            }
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
            runBuiltRequest {
                YoutubeDLRequest(url).apply {
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    addOption("-f", formatId)
                    addOption("-o", "${workDir.absolutePath}/$titleTemplate [$qTag] [$idTemplate].%(ext)s")
                }
            }
            val out = workDir.listFiles()
                ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
            if (out != null) return trimVideoIfClipped(out)
        }

        if (needsAudioMux || (formatId.isNullOrBlank() && h > 720)) {
            val vidTemp = File(workDir, "video_only.mp4")
            val audTemp = File(workDir, "audio_only.m4a")
            var boundaryError: IllegalArgumentException? = null
            val vidProcId = "${processId}_v"
            val audProcId = "${processId}_a"
            val progressLock = Any()
            var vidPct = 0f
            var audPct = 0f
            val siblingAborted = AtomicBoolean(false)
            val firstStreamErr = AtomicReference<Throwable?>(null)
            fun emitMuxProgress() {
                val totalPct = (vidPct * 0.78f + audPct * 0.16f).coerceIn(0f, 94f)
                onProgress(totalPct, ZarditFlavor.formatProgressLine("", totalPct))
            }
            fun runStreamWithCache(childProcId: String, buildReq: () -> YoutubeDLRequest, onPct: (Float) -> Unit) {
                if (siblingAborted.get() || MediaTransfer.isCancelled(processId)) {
                    throw CancellationException("Download cancelled.")
                }
                MediaTransfer.clearCancelled(childProcId)
                val cb: (Float, Long, String) -> Unit = { progress, _, _ ->
                    if (siblingAborted.get() || MediaTransfer.isCancelled(processId)) {
                        throw CancellationException("Download cancelled.")
                    }
                    if (progress >= 0f) {
                        onPct(progress.coerceIn(0f, 100f))
                    }
                }
                val cachedJson = loadCachedYtDlpJson(context, url)
                if (cachedJson != null) {
                    val cachedOutcome = runCatching {
                        val req = buildReq().apply {
                            addOption("--load-info-json", cachedJson.absolutePath)
                        }
                        SubtitleDownloader.executeYtDlpRequest(
                            context = context,
                            url = url,
                            req = req,
                            processId = childProcId,
                            useInstagramCookies = useInstagramCookies,
                            fastTransfer = true,
                            progressCallback = cb,
                        )
                    }
                    if (cachedOutcome.isSuccess) return
                    val err = cachedOutcome.exceptionOrNull()
                    if (err is CancellationException || siblingAborted.get() || MediaTransfer.isCancelled(processId)) {
                        throw (err ?: CancellationException("Download cancelled."))
                    }
                    DiagnosticLog.log("InfoCache", "Cached stream download retry without cache: ${err?.message}")
                }
                SubtitleDownloader.executeYtDlpRequest(
                    context = context,
                    url = url,
                    req = buildReq(),
                    processId = childProcId,
                    useInstagramCookies = useInstagramCookies,
                    fastTransfer = true,
                    progressCallback = cb,
                )
            }
            val muxedResult = runCatching {
                val pool = Executors.newFixedThreadPool(2)
                try {
                    val vFut = pool.submit {
                        try {
                            runStreamWithCache(
                                childProcId = vidProcId,
                                buildReq = {
                                    YoutubeDLRequest(url).apply {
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
                                },
                                onPct = { pct ->
                                    synchronized(progressLock) {
                                        vidPct = pct
                                        emitMuxProgress()
                                    }
                                },
                            )
                        } catch (t: Throwable) {
                            siblingAborted.set(true)
                            firstStreamErr.compareAndSet(null, t)
                            cancel(audProcId)
                            throw t
                        }
                    }
                    val aFut = pool.submit {
                        try {
                            runStreamWithCache(
                                childProcId = audProcId,
                                buildReq = {
                                    YoutubeDLRequest(url).apply {
                                        addOption("--no-playlist")
                                        addOption("--no-mtime")
                                        addOption("-f", "bestaudio[ext=m4a]/bestaudio")
                                        addOption("-o", audTemp.absolutePath)
                                    }
                                },
                                onPct = { pct ->
                                    synchronized(progressLock) {
                                        audPct = pct
                                        emitMuxProgress()
                                    }
                                },
                            )
                        } catch (t: Throwable) {
                            siblingAborted.set(true)
                            firstStreamErr.compareAndSet(null, t)
                            cancel(vidProcId)
                            throw t
                        }
                    }
                    runCatching { vFut.get() }.onFailure { firstStreamErr.compareAndSet(null, it.cause ?: it) }
                    runCatching { aFut.get() }.onFailure { firstStreamErr.compareAndSet(null, it.cause ?: it) }
                } finally {
                    pool.shutdownNow()
                    MediaTransfer.clearCancelled(vidProcId)
                    MediaTransfer.clearCancelled(audProcId)
                }

                firstStreamErr.get()?.let { throw it }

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
                } else if (err is CancellationException || MediaTransfer.isCancelled(processId)) {
                    throw err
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
        runBuiltRequest {
            YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("-f", "best[ext=mp4]/best")
                if (h > 0) {
                    addOption("-S", "res:$h,proto,vcodec:h264")
                }
                addOption("-o", "${workDir.absolutePath}/$titleTemplate [$qTag] [$idTemplate].%(ext)s")
            }
        }

        val outputFile = workDir.listFiles()
            ?.filter { it.isFile && it.length() > 1024L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: error("Download finished, but the output file was empty or missing.")

        return trimVideoIfClipped(outputFile)
    }

    fun deleteSavedFile(context: Context, contentUriStr: String?): Boolean =
        MediaTransfer.deleteSavedFile(context, contentUriStr)

    fun downloadImage(
        context: Context,
        imageUrl: String,
        title: String,
        mediaId: String,
        format: ImageFormat,
        treeUri: Uri?,
        onProgress: (Float, String) -> Unit,
    ): SaveResult = MediaTransfer.downloadImage(context, imageUrl, title, mediaId, format, treeUri, onProgress)

    fun cancel(processId: String) {
        MediaTransfer.markCancelled(processId)
        MediaTransfer.markCancelled("${processId}_v")
        MediaTransfer.markCancelled("${processId}_a")
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
        runCatching { YoutubeDL.getInstance().destroyProcessById("${processId}_v") }
        runCatching { YoutubeDL.getInstance().destroyProcessById("${processId}_a") }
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

    fun cacheHistoryThumbnail(
        context: Context,
        historyId: String,
        thumbnailUrl: String?,
    ): String? = MediaTransfer.cacheHistoryThumbnail(context, historyId, thumbnailUrl)

    private fun qualityBadge(height: Int): String = ZarditParser.qualityBadge(height)

    fun formatFileSize(bytes: Long?): String = ZarditParser.formatFileSize(bytes)

    private fun formatDuration(seconds: Int): String = ZarditParser.formatDuration(seconds)
}
