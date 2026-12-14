package io.github.cptmaverick_22.zardit.downloader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.FacebookAuth
import io.github.cptmaverick_22.zardit.data.InstagramAuth
import io.github.cptmaverick_22.zardit.downloader.ZarditParser.unescapeJsonUrl
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject

internal object PlatformExtractors {
    private val rateLimitLock = Any()

    @Volatile
    var igRateLimitedUntilMs: Long = 0L

    @Volatile
    var fbRateLimitedUntilMs: Long = 0L

    @Volatile
    var threadsRateLimitedUntilMs: Long = 0L

    @Volatile
    private var lastMetaFetchMs: Long = 0L

    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif")
    private val videoContainers = setOf("mp4", "mov", "webm", "3gp", "m4v", "mkv")

    fun throttleMetaFetch(minGapMs: Long = 1_100L) {
        synchronized(rateLimitLock) {
            val now = System.currentTimeMillis()
            val elapsed = now - lastMetaFetchMs
            if (elapsed in 0 until minGapMs) {
                runCatching { Thread.sleep(minGapMs - elapsed) }
            }
            lastMetaFetchMs = System.currentTimeMillis()
        }
    }

    fun isIgRateLimitMessage(msg: String): Boolean {
        val low = msg.lowercase(Locale.US)
        return "try again later" in low ||
            "please wait a few minutes" in low ||
            "challenge_required" in low ||
            "feedback_required" in low ||
            "429" in low ||
            "rate limit" in low
    }

    fun fetchHtmlPage(targetUrl: String, userAgent: String): String? = runCatching {
        val (conn, _) = MediaTransfer.openSafePublicConnection(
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

    fun fetchThreadsCarouselIfAny(context: Context, url: String): MediaPreview? {
        val candidate = fetchWebMetaFallback(url, context) ?: return null
        return candidate.takeIf { it.carouselItems.size > 1 }
    }

    fun extractInstagramFromHtml(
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
                    val parsedDash = slide.videoDashXml?.let { ZarditParser.parseDashManifest(it) }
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
            ZarditEngine.buildCarouselMediaPreview(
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
                val parsedDash = ZarditParser.parseDashManifest(xml)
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
            val size = MediaTransfer.probeUrlSize(videoUrl)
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
                audioOptions = ZarditEngine.defaultAudioOptions.map {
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

    fun fetchInstagramViaWebView(context: Context, url: String): MediaPreview? {
        val safeUrl = if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring(7)
        } else {
            url
        }
        if (!ZarditParser.isSafePublicUrl(safeUrl) || !ZarditParser.isAllowedCookieDomain(safeUrl, "instagram.com")) {
            return null
        }
        val shortcode = Regex("""instagram\.com/(?:reel|reels|p|tv|share)/([A-Za-z0-9_-]+)""")
            .find(safeUrl)?.groupValues?.getOrNull(1) ?: return null
        val cookieMap = InstagramAuth.getCookieMap(context)
        if ("sessionid" !in cookieMap) return null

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
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    userAgentString = MediaTransfer.genuineBrowserUserAgent(context)
                }

                var captured = false
                wv.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: android.webkit.WebResourceRequest?,
                    ): Boolean {
                        val reqUrl = request?.url?.toString() ?: return true
                        return !ZarditParser.isSafePublicUrl(reqUrl) ||
                            !ZarditParser.isAllowedCookieDomain(reqUrl, "instagram.com")
                    }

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
                wv.loadUrl(safeUrl)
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
                val size = MediaTransfer.probeUrlSize(vidUrl)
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
                    audioOptions = ZarditEngine.defaultAudioOptions.map {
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
        return null
    }

    fun fetchInstagramEmbedFallback(url: String, context: Context? = null): MediaPreview? {
        val shortcode = Regex("""instagram\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)""")
            .find(url)?.groupValues?.getOrNull(1) ?: return null
        val ua = MediaTransfer.genuineBrowserUserAgent(context)
        val targets = listOf(
            "https://www.instagram.com/p/$shortcode/embed/captioned/",
            "https://www.instagram.com/reel/$shortcode/embed/",
        )

        for (embedUrl in targets) {
            val found = runCatching {
                val (conn, _) = MediaTransfer.openSafePublicConnection(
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
                    val size = MediaTransfer.probeUrlSize(videoUrl)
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
                        audioOptions = ZarditEngine.defaultAudioOptions.map {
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

    fun fetchWithInstagramCookies(context: Context, url: String): MediaPreview? = runCatching {
        throttleMetaFetch(1_100L)
        val ua = MediaTransfer.genuineBrowserUserAgent(context)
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
        ZarditEngine.parseCarouselEntriesJson(context, json, url, usedInstagramAuth = true)?.let {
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
        val thumb = ZarditEngine.bestUncroppedImageFromJson(json)

        var probedSize: Long? = null
        var bestAudioSize = 0L
        if (formatsArr != null && formatsArr.length() > 0) {
            for (i in 0 until formatsArr.length()) {
                val f = formatsArr.optJSONObject(i) ?: continue
                if (f.optString("vcodec") == "none" && f.optString("acodec") != "none") {
                    val s = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                        ?: f.optString("url").takeIf { it.startsWith("http") }?.let { MediaTransfer.probeUrlSize(it) }
                        ?: 0L
                    if (s > bestAudioSize) bestAudioSize = s
                }
            }
            val lastFmt = formatsArr.optJSONObject(formatsArr.length() - 1)
            val fmtUrl = lastFmt?.optString("url")?.takeIf { it.startsWith("http") }
            val rawSize = lastFmt?.optLong("filesize", 0L)?.takeIf { it > 0L }
                ?: lastFmt?.optLong("filesize_approx", 0L)?.takeIf { it > 0L }
            probedSize = rawSize ?: fmtUrl?.let { MediaTransfer.probeUrlSize(it) }
        } else {
            val directUrl = json.optString("url").takeIf { it.startsWith("http") }
            probedSize = directUrl?.let { MediaTransfer.probeUrlSize(it) }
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
            durationText = ZarditParser.formatDuration(durationSec),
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

                        val eh = ZarditParser.effectiveVideoHeight(f.optInt("width", 0), f.optInt("height", 0))
                        val bucket = buckets.firstOrNull { eh in (it - 20)..(it + 20) } ?: continue
                        val fmtUrl = f.optString("url").takeIf { it.startsWith("http") }
                        val rawSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                            ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                            ?: fmtUrl?.let { MediaTransfer.probeUrlSize(it) }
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
                            ZarditParser.qualityBadge(bucket),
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
                                    ?: f.optString("url").takeIf { it.startsWith("http") }?.let { MediaTransfer.probeUrlSize(it) }
                                    ?: fallbackSize
                                break
                            }
                        }
                    }
                    add(VideoOption(0, "Original", "MP4", "MP4 · H.264 + AAC", fallbackSize, formatId = fallbackId, needsAudioMux = false))
                }
            },
            audioOptions = ZarditEngine.defaultAudioOptions.map { opt ->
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

    fun fetchWebMetaFallback(url: String, context: Context? = null): MediaPreview? {
        val isThreads = ZarditParser.detectPlatformName(url) == "Threads"
        if (isThreads && System.currentTimeMillis() < threadsRateLimitedUntilMs) {
            return null
        }
        val candidateTargets = buildList {
            if (isThreads) {
                val normalized = url.replace("threads.net", "threads.com", ignoreCase = true)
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
                val (conn, finalUrl) = MediaTransfer.openSafePublicConnection(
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
                        val cooldown = MediaTransfer.parseRetryAfterMs(conn)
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
                val platform = ZarditParser.detectPlatformName(url).uppercase(Locale.US)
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
                                ZarditParser.parseDashManifest(dm.groupValues[1].unescapeJsonUrl().replace("\\n", "\n"))
                                    ?.takeIf { it.videoOptions.isNotEmpty() }
                            }
                        }
                    } else {
                        null
                    }
                    val items = threadsSlides.mapIndexed { slideIdx, slide ->
                        val slideId = "${mediaId}_${slideIdx + 1}"
                        if (slide.isVideo) {
                            val opts = singleVideoDash?.videoOptions ?: listOf(
                                VideoOption(720, "720p", "HD", "MP4 · Direct stream", null, directUrl = slide.url),
                            )
                            CarouselItem(
                                index = slideIdx,
                                id = slideId,
                                title = "Video ${slideIdx + 1}",
                                isImage = false,
                                url = threadsPostUrl ?: url,
                                thumbnailUrl = imgUrl?.takeIf { it !in imageSlideUrls },
                                videoOptions = opts,
                                directVideoUrl = opts.firstOrNull()?.directUrl ?: slide.url,
                                directAudioUrl = singleVideoDash?.audioUrl,
                            )
                        } else {
                            CarouselItem(
                                index = slideIdx,
                                id = slideId,
                                title = "Photo ${slideIdx + 1}",
                                isImage = true,
                                url = slide.url,
                                thumbnailUrl = slide.url,
                                imageUrl = slide.url,
                            )
                        }
                    }
                    ZarditEngine.buildCarouselMediaPreview(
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

                for (win in windows) {
                    dashManifestRegex.findAll(win).forEach { dm ->
                        val xml = dm.groupValues[1].unescapeJsonUrl().replace("\\n", "\n")
                        val parsedDash = ZarditParser.parseDashManifest(xml)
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
                        } else {
                            null
                        }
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
                    val size = MediaTransfer.probeUrlSize(videoUrl)
                    val origW = Regex(""""original_width"\s*:\s*(\d+)""").find(scopedHtml)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val origH = Regex(""""original_height"\s*:\s*(\d+)""").find(scopedHtml)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val resTier = if (origW > 0 && origH > 0) minOf(origW, origH) else 0
                    val resLabel = if (resTier > 0) "${resTier}p" else "Original"
                    val resBadge = if (resTier > 0) ZarditParser.qualityBadge(resTier).ifEmpty { "MP4" } else "MP4"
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

    fun fetchWithFacebookCookies(context: Context, url: String): MediaPreview? = runCatching {
        throttleMetaFetch(1_100L)
        val ua = MediaTransfer.genuineBrowserUserAgent(context)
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
        val thumb = ZarditEngine.bestUncroppedImageFromJson(json)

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
                            ?: f.optString("url").takeIf { it.startsWith("http") }?.let { MediaTransfer.probeUrlSize(it) }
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
                    val tier = ZarditParser.classifyVideoTier(f.optInt("width", 0), f.optInt("height", 0), note, buckets)
                        ?: when {
                            fidLow in setOf("hd", "dash_hd") || "hd" in note.lowercase(Locale.US) -> 720
                            fidLow in setOf("sd", "dash_sd") || "sd" in note.lowercase(Locale.US) -> 480
                            else -> 0
                        }
                    val needsMux = f.optString("acodec") == "none"
                    val fmtUrl = f.optString("url").takeIf { it.startsWith("http") }
                    val rawSize = f.optLong("filesize", 0L).takeIf { it > 0L }
                        ?: f.optLong("filesize_approx", 0L).takeIf { it > 0L }
                        ?: fmtUrl?.let { MediaTransfer.probeUrlSize(it) }
                    val totalSize = rawSize?.let { it + (if (needsMux) bestAudioSize else 0L) }
                    val label = if (tier > 0) "${tier}p" else "Original"
                    val badge = if (tier > 0) ZarditParser.qualityBadge(tier).ifEmpty { "MP4" } else "MP4"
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
            durationText = ZarditParser.formatDuration(durationSec),
            thumbnailUrl = thumb,
            videoOptions = videoOpts,
            audioOptions = ZarditEngine.defaultAudioOptions.map { opt ->
                val est = if (durationSec > 0) (durationSec.toLong() * (opt.bitrateKbps ?: 128).toLong() * 1000L) / 8L else null
                opt.copy(approxSizeBytes = est)
            },
            imageUrls = listOfNotNull(thumb),
            usedInstagramAuth = true,
            sanitizedTitle = ZarditParser.sanitizeTitle(rawTitle, "Facebook_$id"),
        )
    }.getOrNull()

    fun fetchFacebookHtmlFallback(context: Context, url: String, useFbCookies: Boolean): MediaPreview? {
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
                val (conn, finalUrl) = MediaTransfer.openSafePublicConnection(
                    url,
                    connectTimeoutMs = 9000,
                    readTimeoutMs = 9000,
                    headers = headers,
                    cookieJar = localCookies,
                )
                val body = try {
                    if (conn.responseCode == 429) {
                        fbRateLimitedUntilMs = System.currentTimeMillis() + MediaTransfer.parseRetryAfterMs(conn, 20 * 60_000L)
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
                val size = parsed.videoOptions.firstOrNull()?.approxSizeBytes ?: MediaTransfer.probeUrlSize(parsed.directVideoUrl)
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
                        ZarditEngine.defaultAudioOptions.map { it.copy(approxSizeBytes = size?.let { s -> (s / 5L).coerceAtLeast(80_000L) }) }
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
}
