package io.github.cptmaverick_22.zardit.downloader

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

data class SavedSelectionEntry(
    val kind: String,
    val range: String,
    val indices: List<Int>,
    val itemIds: List<String>,
    val total: Int,
    val updatedAtSec: Long,
)

data class RestoredSelectionResult(
    val indices: List<Int>,
    val rangeText: String,
)

data class ParsedDashManifest(
    val videoOptions: List<VideoOption>,
    val audioUrl: String?,
    val audioBytes: Long?,
)

data class ParsedFacebookMedia(
    val mediaId: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String?,
    val videoOptions: List<VideoOption>,
    val directVideoUrl: String?,
    val directAudioUrl: String?,
    val audioBytes: Long?,
    val imageUrls: List<String>,
)

data class ThreadsEmbedMedia(
    val videoUrls: List<String>,
    val imageUrls: List<String>,
)

data class ThreadsEmbedSlide(
    val isVideo: Boolean,
    val url: String,
)

data class CarouselHtmlSlide(
    val isVideo: Boolean,
    val imageUrl: String?,
    val videoDashXml: String? = null,
    val videoUrl: String? = null,
)

data class RawSubtitleFormat(
    val ext: String,
    val url: String? = null,
    val name: String? = null,
    val protocol: String? = null,
)

object ZarditParser {

    private val noteResRegex = Regex("""^(\d{3,4})p""", RegexOption.IGNORE_CASE)
    private val dashRepRegex = Regex("""<Representation\b([^>]*)>(.*?)</Representation>""", RegexOption.DOT_MATCHES_ALL)
    private val dashAttrRegex = Regex("""([A-Za-z0-9_:-]+)="([^"]*)"""")
    private val dashBaseUrlRegex = Regex("""<BaseURL[^>]*>(.*?)</BaseURL>""", RegexOption.DOT_MATCHES_ALL)
    private val blockedHostSuffixes = listOf(".localhost", ".localdomain", ".local", ".internal", ".home", ".lan")
    private val numericIpOrV6Regex = Regex("""^(?:\d{1,3}(?:\.\d{1,3}){3}|.*:.*)$""")
    private val dottedNumericEvasionRegex = Regex(
        """^(?:0x[0-9a-f]+|0[0-7]+|\d+)(?:\.(?:0x[0-9a-f]+|0[0-7]+|\d+)){1,3}$""",
        RegexOption.IGNORE_CASE,
    )
    private val allowedIgCookies = setOf(
        "sessionid",
        "csrftoken",
        "ds_user_id",
        "mid",
        "ig_did",
        "datr",
        "rur",
        "ig_nrcb",
    )
    private val allowedFbCookies = setOf("c_user", "xs", "datr", "sb")
    private val ogTagRegex = Regex(
        """<meta[^>]+(?:property|name)=["']([^"']+)["'][^>]+content=["']([^"']*)["']|<meta[^>]+content=["']([^"']*)["'][^>]+(?:property|name)=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Repair a media URL that arrived JSON- or HTML-escaped.
     *
     * Instagram embeds image URLs inside JSON strings that can be escaped twice
     * (``https:\\/\\/scontent...``). Browsers and Coil normalise those, but
     * [java.net.URI] and [java.net.URL] do not, so previews rendered while the
     * same URL was refused for download. Canonicalising once here keeps both on
     * the same valid form.
     */
    fun canonicalizeMediaUrl(raw: String): String {
        var cleaned = raw.trim()
        if (cleaned.startsWith("//")) cleaned = "https:$cleaned"
        cleaned = decodeBasicHtml(cleaned)
        while ("\\/" in cleaned) {
            cleaned = cleaned.replace("\\/", "/")
        }
        cleaned = cleaned
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\u003D", "=")
            .replace("\\", "/")
        return cleaned.replace(" ", "%20")
    }

    private val carouselMarkerRegex = Regex("\"carousel_media\"\\s*:\\s*\\[")
    private val sidecarMarkerRegex = Regex(
        "\"edge_sidecar_to_children\"\\s*:\\s*\\{\\s*\"edges\"\\s*:\\s*\\[",
    )
    private val carouselCandidateObjectRegex = Regex(
        "\\{[^{}]*?\"url\"\\s*:\\s*\"(https?:[^\"]+)\"[^{}]*?\\}",
    )
    private val carouselDimensionRegex = Regex("\"(?:width|height)\"\\s*:\\s*(\\d+)")
    private val croppedMediaRegex = Regex(
        """(?:/[sp]\d+x\d+/|/c\d+\.\d+\.\d+\.\d+|dst-jpg_e\d+_[sp]|sqp=|profile_pic)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Return every slide image of an Instagram carousel in slide order.
     *
     * The WebView HTML can place a carousel further than 20 KB from the post
     * code, which is why the older windowed scan only kept the first and last
     * images. This walks the carousel's slide array itself instead, so middle
     * slides are never skipped. Returns an empty list when the page has no
     * recognisable carousel.
     */
    fun extractInstagramCarouselImages(html: String, shortcode: String): List<String> =
        extractInstagramCarouselSlides(html, shortcode)
            .filter { !it.isVideo }
            .mapNotNull { it.imageUrl }

    fun extractInstagramCarouselSlides(html: String, shortcode: String): List<CarouselHtmlSlide> {
        if (html.isBlank()) return emptyList()
        val anchor = Regex("\"code\"\\s*:\\s*\"${Regex.escape(shortcode)}\"")
            .find(html)?.range?.first ?: -1

        fun bestNear(marker: Regex): List<CarouselHtmlSlide> {
            var best = emptyList<CarouselHtmlSlide>()
            var bestDistance = Int.MAX_VALUE
            for (match in marker.findAll(html)) {
                val open = html.indexOf('[', match.range.first)
                val close = matchingBracketEnd(html, open) ?: continue
                val slides = splitTopLevelObjects(html.substring(open + 1, close))
                val parsedSlides = slides.mapNotNull(::parseCarouselHtmlSlide)
                if (parsedSlides.isEmpty()) continue
                val distance = if (anchor >= 0) kotlin.math.abs(match.range.first - anchor) else 0
                if (best.isEmpty() || distance < bestDistance) {
                    best = parsedSlides
                    bestDistance = distance
                }
            }
            return best
        }

        val carousel = bestNear(carouselMarkerRegex)
        if (carousel.isNotEmpty()) return carousel
        return bestNear(sidecarMarkerRegex)
    }

    private fun parseCarouselHtmlSlide(slide: String): CarouselHtmlSlide? {
        val imageUrl = bestCarouselSlideImageUrl(slide)
        val dashXml = Regex(""""video_dash_manifest"\s*:\s*"((?:\\.|[^"\\])*)"""")
            .find(slide)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()?.replace("\\n", "\n")
            ?.takeIf { it.contains("<Representation") }
        val versionsUrl = Regex(""""video_versions"\s*:\s*\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL)
            .find(slide)?.groupValues?.getOrNull(1)?.let { block ->
                Regex(""""url"\s*:\s*"(https?:[^"]+)"""").findAll(block)
                    .map { it.groupValues[1].unescapeJsonUrl() }
                    .firstOrNull { it.startsWith("http") }
            }
        val directVideoUrl = versionsUrl
            ?: Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""").find(slide)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
                ?.takeIf { it.startsWith("http") }

        val isVideo = dashXml != null || !directVideoUrl.isNullOrBlank()
        if (isVideo) {
            return CarouselHtmlSlide(
                isVideo = true,
                imageUrl = imageUrl,
                videoDashXml = dashXml,
                videoUrl = directVideoUrl,
            )
        }
        return imageUrl?.let { CarouselHtmlSlide(isVideo = false, imageUrl = it) }
    }

    private fun bestCarouselSlideImageUrl(slide: String): String? {
        val candidates = Regex(
            "image_versions2\"\\s*:\\s*\\{\\s*\"candidates\"\\s*:\\s*\\[(.*?)\\]",
            RegexOption.DOT_MATCHES_ALL,
        ).find(slide)?.groupValues?.getOrNull(1)
        if (candidates != null) {
            var best: String? = null
            var bestScore = -1L
            for (match in carouselCandidateObjectRegex.findAll(candidates)) {
                val url = match.groupValues[1].unescapeJsonUrl()
                if (!url.startsWith("http")) continue
                val area = carouselDimensionRegex.findAll(match.value)
                    .map { it.groupValues[1].toLongOrNull() ?: 0L }
                    .fold(1L) { acc, value -> if (value > 0) acc * value else acc }
                val uncropped = if (croppedMediaRegex.containsMatchIn(url)) 0 else 1
                val score = uncropped * 10_000_000_000L + area
                if (score >= bestScore) {
                    bestScore = score
                    best = url
                }
            }
            if (best != null) return best
        }

        return Regex("\"display_url\"\\s*:\\s*\"(https?:[^\"]+)\"")
            .find(slide)?.groupValues?.getOrNull(1)?.unescapeJsonUrl()
    }

    private fun matchingBracketEnd(text: String, openIndex: Int): Int? {
        if (openIndex !in text.indices || text[openIndex] != '[') return null
        var depth = 0
        var inString = false
        var escaped = false
        for (index in openIndex until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
        }
        return null
    }

    private fun splitTopLevelObjects(arrayBody: String): List<String> {
        val objects = mutableListOf<String>()
        var depth = 0
        var start = -1
        var inString = false
        var escaped = false
        for (index in arrayBody.indices) {
            val char = arrayBody[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = index
                    depth++
                }
                '}' -> {
                    depth--
                    if (depth == 0 && start >= 0) {
                        objects += arrayBody.substring(start, index + 1)
                        start = -1
                    }
                }
            }
        }
        return objects
    }

    fun isCroppedMediaUrl(url: String): Boolean = croppedMediaRegex.containsMatchIn(url)

    fun extractOgMeta(rawHtml: String): Map<String, String> {
        val meta = mutableMapOf<String, String>()
        ogTagRegex.findAll(rawHtml).forEach { m ->
            val key = (m.groupValues[1].ifEmpty { m.groupValues[4] }).lowercase(Locale.US)
            val valText = decodeBasicHtml(m.groupValues[2].ifEmpty { m.groupValues[3] }).trim()
            if (key.isNotEmpty() && valText.isNotEmpty() && key !in meta) {
                meta[key] = valText
            }
        }
        return meta
    }

    fun isSafePublicUrl(url: String, resolveDns: Boolean = false): Boolean {
        val trimmed = canonicalizeMediaUrl(url)
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "http" && scheme != "https") return false
        if (!uri.rawUserInfo.isNullOrEmpty()) return false

        val rawHost = uri.host ?: return false
        val host = rawHost.trim('[', ']').lowercase(Locale.US).trimEnd('.')
        if (host.isEmpty() || host == "localhost" || blockedHostSuffixes.any { host.endsWith(it) }) {
            return false
        }

        if (numericIpOrV6Regex.matches(host)) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            if (isNonPublicAddress(addr)) return false
        } else {
            if (dottedNumericEvasionRegex.matches(host)) return false
            if ('.' !in host || host.startsWith('.') || ".." in host) return false
            if (resolveDns) {
                val addrs = runCatching { InetAddress.getAllByName(host) }.getOrNull()
                if (addrs != null && addrs.any { isNonPublicAddress(it) }) return false
            }
        }
        return true
    }

    fun isHostOrSubdomain(host: String, domain: String): Boolean {
        val cleanHost = host.trim().trimEnd('.').lowercase(Locale.US)
        val cleanDomain = domain.trim().trimStart('.').trimEnd('.').lowercase(Locale.US)
        if (cleanHost.isEmpty() || cleanDomain.isEmpty()) return false
        return cleanHost == cleanDomain || cleanHost.endsWith(".$cleanDomain")
    }

    fun isAllowedCookieDomain(url: String, domain: String): Boolean {
        val uri = runCatching { URI(canonicalizeMediaUrl(url)) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.trim('[', ']') ?: return false
        return isHostOrSubdomain(host, domain)
    }

    fun shouldPreserveSensitiveHeadersOnRedirect(initialUrl: String, hopUrl: String): Boolean {
        val initUri = runCatching { URI(canonicalizeMediaUrl(initialUrl)) }.getOrNull() ?: return false
        val hopUri = runCatching { URI(canonicalizeMediaUrl(hopUrl)) }.getOrNull() ?: return false
        if (!hopUri.scheme.equals("https", ignoreCase = true)) return false
        val initHost = initUri.host?.trim('[', ']')?.lowercase(Locale.US)?.trimEnd('.') ?: return false
        val hopHost = hopUri.host?.trim('[', ']')?.lowercase(Locale.US)?.trimEnd('.') ?: return false
        if (initHost == hopHost) return true
        val trustedFamilies = listOf("instagram.com", "facebook.com", "threads.com", "threads.net")
        return trustedFamilies.any { fam ->
            isHostOrSubdomain(initHost, fam) && isHostOrSubdomain(hopHost, fam)
        }
    }

    private fun isNonPublicAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        if (addr is Inet4Address) {
            val b = addr.address
            val first = b[0].toInt() and 0xFF
            val second = b[1].toInt() and 0xFF
            // 0.0.0.0/8 ("this network"), 100.64.0.0/10 (CGNAT), 198.18.0.0/15, 240.0.0.0/4 (reserved/broadcast)
            if (first == 0 || first >= 240) return true
            if (first == 100 && second in 64..127) return true
            if (first == 198 && (second == 18 || second == 19)) return true
        } else if (addr is Inet6Address) {
            val b0 = addr.address[0].toInt() and 0xFF
            // fc00::/7 Unique Local IPv6
            if ((b0 and 0xFE) == 0xFC) return true
        }
        return false
    }

    fun isPlaylistUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.contains("/playlist?") ||
            (lower.contains("list=") && !lower.contains("watch?v=") && !lower.contains("youtu.be/")) ||
            lower.contains("/sets/")
    }

    fun isUnsupportedRedditUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return "reddit.com" in lower || "redd.it" in lower || "v.redd.it" in lower
    }

    fun isBrandLogoOrLoginPage(title: String?, imgUrl: String?): Boolean {
        val lowImg = (imgUrl ?: "").lowercase(Locale.US)
        if (
            "rsrc.php" in lowImg ||
            "static.cdninstagram.com" in lowImg ||
            "static.xx.fbcdn.net" in lowImg ||
            "instagram_logo" in lowImg ||
            "threads-logo" in lowImg ||
            "/images/instagram" in lowImg ||
            "favicon" in lowImg
        ) {
            return true
        }
        val cleanTitle = (title ?: "").trim()
        val lowTitle = cleanTitle.lowercase(Locale.US)
        return lowTitle in setOf(
            "instagram",
            "log in • instagram",
            "login • instagram",
            "facebook",
            "log in to facebook",
            "log in or sign up to view",
            "threads",
            "x",
            "sign up",
        ) || lowTitle.startsWith("log in") || lowTitle.startsWith("login •")
    }

    fun detectPlatformName(url: String): String {
        val lower = url.lowercase(Locale.US)
        return when {
            "instagram.com" in lower || "instagr.am" in lower -> "Instagram"
            "youtube.com" in lower || "youtu.be" in lower -> "YouTube"
            "facebook.com" in lower || "fb.watch" in lower || "fb.com" in lower -> "Facebook"
            "twitter.com" in lower || "x.com" in lower -> "X"
            "threads.net" in lower || "threads.com" in lower -> "Threads"
            else -> "Web"
        }
    }

    fun normalizeThreadsUrl(url: String): String {
        var current = url
        val lower = current.lowercase(Locale.US)
        if ("threads.com" in lower || "threads.net" in lower) {
            current = current.replace("threads.com", "threads.net", ignoreCase = true)
            val qIdx = current.indexOf('?')
            if (qIdx > 0 && "/post/" in current) {
                current = current.substring(0, qIdx)
            }
        }
        return current
    }

    fun decodeBasicHtml(raw: String): String {
        if (!raw.contains("&")) return raw
        return raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#x27;", "'")
            .replace("&#x2F;", "/")
            .replace("&#064;", "@")
            .replace("&#64;", "@")
            .replace("&#x40;", "@")
            .trim()
    }

    /**
     * Finds the canonical /@user/post/CODE link for a Threads page.
     *
     * Share links (threads.com/share/XXXX) do not expose the post code in the
     * page HTML for a regular browser user agent, but the crawler page carries
     * an og:url that points at the real post. Direct post links are used as-is.
     */
    fun extractThreadsPostUrl(html: String, sourceUrl: String): String? {
        val decoded = decodeBasicHtml(html)
        val fromPage = Regex(
            """https?://(?:www\.)?threads\.(?:com|net)/@[^/"'\s<>]+/post/[A-Za-z0-9_-]+""",
            RegexOption.IGNORE_CASE,
        ).find(decoded)?.value
        val fromSource = sourceUrl
            .takeIf { "/post/" in it.lowercase(Locale.US) }
            ?.substringBefore('?')
            ?.substringBefore('#')
        return (fromPage ?: fromSource)?.trimEnd('/')
    }

    /**
     * Reads media out of the Threads `?embed?_fb_noscript=1` page.
     *
     * That page is the only Threads response that reliably contains the video
     * source and inline post images. The 36dp avatar is skipped so a profile
     * picture is never used as the post thumbnail.
     */
    fun extractThreadsEmbedSlides(rawHtml: String): List<ThreadsEmbedSlide> {
        if (rawHtml.isBlank()) return emptyList()
        val html = decodeBasicHtml(rawHtml)
        val slides = mutableListOf<ThreadsEmbedSlide>()
        val seenUrls = mutableSetOf<String>()

        val videoTagSrcRegex = Regex("""<(?:source|video)\b[^>]*\bsrc=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val srcRegex = Regex("""\bsrc=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val tokenRegex = Regex("""<video\b.*?</video>|<img\b[^>]*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        tokenRegex.findAll(html).forEach { match ->
            val token = match.groupValues[0]
            if (token.startsWith("<video", ignoreCase = true)) {
                val rawSrc = videoTagSrcRegex.find(token)?.groupValues?.getOrNull(1) ?: return@forEach
                val url = canonicalizeMediaUrl(rawSrc)
                val lower = url.lowercase(Locale.US)
                if (url.startsWith("http") && "rsrc.php" !in lower && "static.cdninstagram.com" !in lower && seenUrls.add(url)) {
                    slides.add(ThreadsEmbedSlide(isVideo = true, url = url))
                }
            } else {
                val rawSrc = srcRegex.find(token)?.groupValues?.getOrNull(1) ?: return@forEach
                val url = canonicalizeMediaUrl(rawSrc)
                val lower = url.lowercase(Locale.US)
                if (!url.startsWith("http")) return@forEach
                if ("rsrc.php" in lower || "static.cdninstagram.com" in lower || "profile_pic" in lower) return@forEach
                val width = Regex("""\bwidth=["']?(\d+)""").find(token)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val height = Regex("""\bheight=["']?(\d+)""").find(token)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                if (width in 1..100 || height in 1..100) return@forEach
                if (seenUrls.add(url)) {
                    slides.add(ThreadsEmbedSlide(isVideo = false, url = url))
                }
            }
        }
        return slides
    }

    fun extractThreadsEmbedMedia(rawHtml: String): ThreadsEmbedMedia {
        val slides = extractThreadsEmbedSlides(rawHtml)
        return ThreadsEmbedMedia(
            videoUrls = slides.filter { it.isVideo }.map { it.url },
            imageUrls = slides.filter { !it.isVideo }.map { it.url },
        )
    }

    fun String.unescapeJsonUrl(): String =
        replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("&amp;", "&")

    fun cleanInstagramTitle(rawTitle: String, username: String? = null, mediaId: String = "ig"): String {
        var text = Regex("""\s+""").replace(decodeBasicHtml(rawTitle), " ").trim()
        Regex("""^(?:\d[\d,.]*\s+likes?(?:,\s*\d[\d,.]*\s+comments?)?\s*-\s*[^:]+:\s*)(.+)$""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.let { text = it.trim() }
        Regex("""^[^:\n]{1,60}\s+on\s+Instagram:\s*(.+)$""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.let { text = it.trim() }
        text = text.trim('"', '\'', '\u201C', '\u201D', ' ', '.')

        val noTags = Regex("""(?:\s+#[A-Za-z0-9_]+){2,}\.?$""").replace(text, "").trim(' ', '.')
        if (noTags.isNotEmpty()) {
            text = noTags
        } else if (text.startsWith("#")) {
            text = ""
        }
        if (text.length > 90) {
            text = text.take(89).trimEnd(' ', ',', ';', ':', '-') + "…"
        }
        return when {
            text.isNotEmpty() -> text
            !username.isNullOrBlank() && username != "Instagram" -> "Video by $username"
            else -> "Instagram Post ($mediaId)"
        }
    }

    fun restrictFilenameChars(raw: String, fallback: String = "Zardit"): String {
        val decomposed = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKD)
        val ascii = buildString(decomposed.length) {
            for (ch in decomposed) {
                if (ch.code < 128) append(ch)
            }
        }
        val cleaned = ascii
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .replace(Regex("""_+"""), "_")
            .trim('.', '_', '-')
        return cleaned.ifBlank { fallback }
    }

    fun mediaSubfolderName(mode: DownloadMode, isSubtitleOnly: Boolean = false): String = when {
        isSubtitleOnly -> "Subtitles"
        mode == DownloadMode.AUDIO -> "Audio"
        mode == DownloadMode.IMAGE -> "Images"
        else -> "Videos"
    }

    fun sanitizeTitle(raw: String, fallback: String = "Zardit", restrictAscii: Boolean = false): String {
        val decoded = decodeBasicHtml(raw)
        val noHashtags = decoded.replace(Regex("""#\S+"""), " ")
        val safe = noHashtags
            .replace(":", " -")
            .replace(Regex("""[\\/|]"""), "-")
            .replace(Regex("""[*?"<>]"""), "")
            .replace(Regex("""[\r\n\t]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', '-')
        val normalized = if (restrictAscii) restrictFilenameChars(safe, fallback = "") else safe
        return normalized.take(65).trim(' ', '.', '_', '-').ifBlank { fallback }
    }

    fun qualityBadge(height: Int): String = when {
        height >= 2160 -> "4K UHD"
        height >= 1440 -> "2K QHD"
        height >= 1080 -> "Full HD"
        height >= 720 -> "HD"
        height >= 480 -> "SD"
        else -> ""
    }

    fun formatFileSize(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "~%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "~%.1f MB", mb)
        }
    }

    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun classifyVideoTier(width: Int, height: Int, note: String, buckets: List<Int>): Int? {
        noteResRegex.find(note.trim())?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { n ->
            buckets.firstOrNull { n in (it - 20)..(it + 20) }?.let { return it }
        }
        val shortSide = if (width > 0 && height > 0) minOf(width, height) else height
        buckets.firstOrNull { shortSide in (it - 20)..(it + 20) }?.let { return it }

        val longSide = maxOf(width, height)
        return when {
            longSide >= 3700 -> 2160
            longSide >= 2450 -> 1440
            longSide >= 1850 -> 1080
            longSide >= 1200 -> 720
            longSide >= 800 -> 480
            longSide >= 600 -> 360
            longSide >= 400 -> 240
            longSide >= 220 -> 144
            else -> null
        }
    }

    fun effectiveVideoHeight(width: Int, height: Int): Int {
        if (width > 0 && height > 0) return minOf(width, height)
        return height
    }

    fun parseRangeSelection(input: String, total: Int): Set<Int> {
        if (total <= 0) return emptySet()
        if (input.isBlank()) return (1..total).toSet()
        val result = linkedSetOf<Int>()
        input.split(",").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.contains("-")) {
                val bounds = trimmed.split("-", limit = 2)
                val left = bounds[0].trim()
                val right = bounds[1].trim()
                val start = if (left.isEmpty() && right.isNotEmpty()) 1 else left.toIntOrNull()
                val end = if (right.isEmpty() && left.isNotEmpty()) total else right.toIntOrNull()
                if (start != null && end != null) {
                    val lo = start.coerceIn(1, total)
                    val hi = end.coerceIn(1, total)
                    for (i in minOf(lo, hi)..maxOf(lo, hi)) result.add(i)
                }
            } else {
                trimmed.toIntOrNull()?.takeIf { it in 1..total }?.let { result.add(it) }
            }
        }
        return result
    }

    fun parseDashManifest(rawXml: String): ParsedDashManifest? {
        if (!rawXml.contains("<Representation")) return null
        val buckets = listOf(1440, 1080, 720, 480, 360)

        var audioUrl: String? = null
        var audioBytes: Long? = null
        var bestAudioBw = -1L

        val bestVideoByBucket = mutableMapOf<Int, Pair<Int, VideoOption>>()

        dashRepRegex.findAll(rawXml).forEach { match ->
            val attrs = mutableMapOf<String, String>()
            dashAttrRegex.findAll(match.groupValues[1]).forEach { a ->
                attrs[a.groupValues[1]] = a.groupValues[2]
            }
            val mime = attrs["mimeType"]?.lowercase(Locale.US).orEmpty()
            val codecs = attrs["codecs"].orEmpty()
            val baseUrl = dashBaseUrlRegex.find(match.groupValues[2])?.groupValues?.getOrNull(1)
                ?.trim()?.replace("&amp;", "&")
                ?.takeIf { isSafePublicUrl(it) }
                ?: return@forEach
            val bw = attrs["bandwidth"]?.toLongOrNull() ?: 0L
            val contentLen = attrs["FBContentLength"]?.toLongOrNull()?.takeIf { it > 0L }

            if (mime.startsWith("audio/")) {
                if (bw >= bestAudioBw) {
                    bestAudioBw = bw
                    audioUrl = baseUrl
                    audioBytes = contentLen
                }
            } else if (mime.startsWith("video/")) {
                val w = attrs["width"]?.toIntOrNull() ?: 0
                val h = attrs["height"]?.toIntOrNull() ?: 0
                val labelHint = attrs["FBQualityLabel"].orEmpty()
                val tier = classifyVideoTier(w, h, labelHint, buckets) ?: return@forEach
                val isH264 = codecs.startsWith("avc1", true) || codecs.startsWith("h264", true)
                val isHevc = codecs.startsWith("hev1", true) || codecs.startsWith("hvc1", true)
                val isVp9 = codecs.startsWith("vp09", true) || codecs.startsWith("vp9", true)
                val isAv1 = codecs.startsWith("av01", true) || codecs.startsWith("av1", true)
                if (!(isH264 || isHevc || isVp9 || isAv1)) return@forEach

                val score = (when {
                    isH264 -> 2_000
                    isHevc -> 1_500
                    isVp9 -> 1_000
                    isAv1 -> 500
                    else -> 0
                }) + (bw / 10_000L).toInt().coerceIn(0, 400)
                val codecHint = when {
                    isH264 -> "MP4 · H.264"
                    isHevc -> "MP4 · HEVC"
                    isVp9 -> "MP4 · VP9"
                    isAv1 -> "MP4 · AV1"
                    else -> "MP4 · Video"
                }
                val opt = VideoOption(
                    height = tier,
                    label = "${tier}p",
                    badge = qualityBadge(tier).ifEmpty { "MP4" },
                    codecHint = codecHint,
                    approxSizeBytes = contentLen,
                    needsAudioMux = true,
                    directUrl = baseUrl,
                )
                val prev = bestVideoByBucket[tier]
                if (prev == null || score > prev.first) {
                    bestVideoByBucket[tier] = score to opt
                }
            }
        }

        if (bestVideoByBucket.isEmpty()) return null
        val options = bestVideoByBucket.values
            .map {
                it.second.copy(
                    needsAudioMux = audioUrl != null,
                    approxSizeBytes = it.second.approxSizeBytes?.let { vs -> vs + (audioBytes ?: 0L) },
                )
            }
            .sortedByDescending { it.height }
        return ParsedDashManifest(options, audioUrl, audioBytes)
    }

    private val trailingIdBracketRegex = Regex("""\[([^\[\]]+)\]\.[^.]+$""")
    private val slideSuffixRegex = Regex("""^(.+?)_(\d+)$""")

    fun matchesExistingDownloadName(
        fileName: String,
        mediaId: String,
        qualityTag: String,
        extension: String,
    ): Boolean {
        if (mediaId.isBlank()) return false
        val qualityMarker = "[$qualityTag]"
        if (!fileName.contains(qualityMarker) || !fileName.endsWith(".$extension", ignoreCase = true)) {
            return false
        }
        val fileId = trailingIdBracketRegex.find(fileName)?.groupValues?.getOrNull(1)
            ?: return fileName.contains("[$mediaId]")
        if (fileId == mediaId) return true

        val fileMatch = slideSuffixRegex.matchEntire(fileId)
        val mediaMatch = slideSuffixRegex.matchEntire(mediaId)
        val fileBase = fileMatch?.groupValues?.get(1) ?: fileId
        val mediaBase = mediaMatch?.groupValues?.get(1) ?: mediaId
        val fileSlide = fileMatch?.groupValues?.get(2)
        val mediaSlide = mediaMatch?.groupValues?.get(2)

        // Never match slide _1 against _2 or against the parent post ID.
        if (fileSlide != mediaSlide) return false
        if (fileBase == mediaBase) return true
        val minLen = minOf(fileBase.length, mediaBase.length)
        val maxLen = maxOf(fileBase.length, mediaBase.length)
        return minLen >= 10 && maxLen >= 20 &&
            (fileBase.startsWith(mediaBase) || mediaBase.startsWith(fileBase))
    }

    fun extractMinimalInstagramCookies(rawCookieHeader: String?): Map<String, String> {
        if (rawCookieHeader.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        rawCookieHeader.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            val name = part.substring(0, idx).trim()
            val value = part.substring(idx + 1).trim()
            if (name in allowedIgCookies && value.isNotEmpty()) {
                result[name] = value
            }
        }
        return if ("sessionid" in result) result else emptyMap()
    }

    fun extractMinimalFacebookCookies(rawCookieHeader: String?): Map<String, String> {
        if (rawCookieHeader.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        rawCookieHeader.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            val name = part.substring(0, idx).trim()
            val value = part.substring(idx + 1).trim()
            if (name in allowedFbCookies && value.isNotEmpty()) {
                result[name] = value
            }
        }
        return if ("c_user" in result && "xs" in result) result else emptyMap()
    }

    private fun isFbNoiseImage(url: String, preCtx: String = ""): Boolean {
        val low = url.lowercase(Locale.US)
        if (!low.startsWith("https://") || "fbcdn.net" !in low) return true
        if ("/t39.30808-1/" in low || "/t1.30497-1/" in low || "/t39.1997-6/" in low ||
            "/m1/v/t6/" in low || "rsrc.php" in low || "emoji.php" in low || ".kf" in low ||
            "_fb30_" in low || "fb30_" in low
        ) {
            return true
        }
        if (croppedMediaRegex.containsMatchIn(url)) return true
        val immediate = preCtx.substringAfterLast('}').substringAfterLast(',').lowercase(Locale.US)
        return "blurred_image" in immediate || "profile_picture" in immediate ||
            "neutralsilhouette" in immediate || "silhouette" in immediate ||
            "actor_photo" in immediate || "favicon" in immediate
    }

    fun parseFacebookHtml(rawHtml: String, sourceUrl: String): ParsedFacebookMedia? {
        if (rawHtml.isBlank()) return null

        val ogMeta = extractOgMeta(rawHtml)

        val mediaId = Regex("""(?:fbid=|v=|/(?:videos|reel|posts|share/[vp])/|/)([0-9A-Za-z._-]{6,})""")
            .find(ogMeta["og:url"] ?: sourceUrl)?.groupValues?.getOrNull(1)
            ?: sourceUrl.hashCode().toString()
        val rawPageTitle = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(rawHtml)?.groupValues?.getOrNull(1)?.let { decodeBasicHtml(it).replace(Regex("""\s+"""), " ").trim() }
            .orEmpty()
        var title = ogMeta["og:description"] ?: ogMeta["og:title"] ?: ogMeta["twitter:title"] ?: rawPageTitle
        if (title.lowercase(Locale.US) in setOf("facebook", "log in or sign up to view", "log into facebook")) title = ""
        if (title.isBlank()) title = "Facebook Post ($mediaId)"
        val author = (ogMeta["og:title"] ?: "Facebook").let {
            if (it.lowercase(Locale.US) in setOf("facebook", "watch", "reels")) "Facebook" else it
        }
        val ogThumb = (ogMeta["og:image:secure_url"] ?: ogMeta["og:image"] ?: ogMeta["twitter:image"])
            ?.takeIf { !isFbNoiseImage(it) }

        // 1. Check for Video / Reel streams first unless URL is an explicit photo/post photo target
        val srcLow = "$sourceUrl ${ogMeta["og:url"].orEmpty()}".lowercase(Locale.US)
        val isExplicitVideoUrl = "/reel/" in srcLow || "/videos/" in srcLow || "/share/v/" in srcLow || "fb.watch" in srcLow
        val isExplicitPhotoUrl = "/photo" in srcLow || "fbid=" in srcLow || "/share/p/" in srcLow

        val dashRegex = Regex(""""video_dash_manifest"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val photoImgRegex = Regex(""""(?:viewer_image|photo_image)"\s*:\s*\{([^}]{1,900})\}""")
        val vidKeyRegex = Regex(""""(?:browser_native_hd_url|playable_url_quality_hd|browser_native_sd_url|playable_url)"\s*:""")
        val firstPhotoHit = photoImgRegex.find(rawHtml)
        val firstVidHit = dashRegex.find(rawHtml) ?: vidKeyRegex.find(rawHtml)
        val preferPhotosOverSidebarVideo = isExplicitPhotoUrl ||
            (!isExplicitVideoUrl && firstPhotoHit != null && (firstVidHit == null || firstPhotoHit.range.first < firstVidHit.range.first))

        val videoChoices = mutableListOf<VideoOption>()
        var firstVideoUrl: String? = null
        if (!preferPhotosOverSidebarVideo) {
            dashRegex.findAll(rawHtml).forEach { dm ->
                val xml = dm.groupValues[1].unescapeJsonUrl().replace("\\n", "\n")
                val parsed = parseDashManifest(xml)
                if (parsed != null && parsed.videoOptions.isNotEmpty()) {
                    return ParsedFacebookMedia(
                        mediaId = mediaId,
                        title = title,
                        author = author,
                        thumbnailUrl = ogThumb,
                        videoOptions = parsed.videoOptions,
                        directVideoUrl = parsed.videoOptions.first().directUrl,
                        directAudioUrl = parsed.audioUrl,
                        audioBytes = parsed.audioBytes,
                        imageUrls = listOfNotNull(ogThumb),
                    )
                }
            }

            val vidKeys = listOf(
                Triple("browser_native_hd_url", 720, "HD"),
                Triple("playable_url_quality_hd", 720, "HD"),
                Triple("browser_native_sd_url", 480, "SD"),
                Triple("playable_url", 480, "SD"),
            )
            val seenVidUrls = mutableSetOf<String>()
            val seenTiers = mutableSetOf<Int>()
            for ((key, tier, badge) in vidKeys) {
                val match = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""").find(rawHtml) ?: continue
                val u = decodeBasicHtml(match.groupValues[1].unescapeJsonUrl()).trim()
                if (u.startsWith("https://") && isSafePublicUrl(u) && seenVidUrls.add(u)) {
                    if (firstVideoUrl == null) firstVideoUrl = u
                    if (seenTiers.add(tier)) {
                        videoChoices += VideoOption(tier, "${tier}p", badge, "MP4 · Direct stream", approxSizeBytes = null, directUrl = u)
                    }
                }
            }
            if (videoChoices.isEmpty()) {
                val ogVid = (ogMeta["og:video:secure_url"] ?: ogMeta["og:video"])?.takeIf { it.startsWith("https://") && isSafePublicUrl(it) }
                if (ogVid != null) {
                    firstVideoUrl = ogVid
                    videoChoices += VideoOption(720, "Original", "MP4", "MP4 · Direct stream", approxSizeBytes = null, directUrl = ogVid)
                }
            }
            if (videoChoices.isNotEmpty() && firstVideoUrl != null) {
                return ParsedFacebookMedia(
                    mediaId = mediaId,
                    title = title,
                    author = author,
                    thumbnailUrl = ogThumb,
                    videoOptions = videoChoices.sortedByDescending { it.height },
                    directVideoUrl = firstVideoUrl,
                    directAudioUrl = null,
                    audioBytes = null,
                    imageUrls = listOfNotNull(ogThumb),
                )
            }
        }

        // 2. Photos / Albums
        val images = linkedSetOf<String>()
        val seenPaths = mutableSetOf<String>()
        val uriFieldRegex = Regex(""""uri"\s*:\s*"(https?:\\/\\/[^"]+|https?://[^"]+)"""")

        fun addPhoto(rawUri: String, preCtx: String = "") {
            val u = decodeBasicHtml(rawUri.unescapeJsonUrl()).trim()
            if (isFbNoiseImage(u, preCtx) || !isSafePublicUrl(u)) return
            val pathKey = runCatching { URI(u).path }.getOrDefault(u)
            if (seenPaths.add(pathKey)) images.add(u)
        }

        Regex(""""(?:viewer_image|photo_image)"\s*:\s*\{([^}]{1,900})\}""").findAll(rawHtml).forEach { m ->
            val u = uriFieldRegex.find(m.groupValues[1])?.groupValues?.getOrNull(1) ?: return@forEach
            val pre = rawHtml.substring((m.range.first - 140).coerceAtLeast(0), m.range.first)
            addPhoto(u, pre)
        }
        if (images.isEmpty()) {
            Regex(""""image"\s*:\s*\{([^}]{1,900})\}""").findAll(rawHtml).forEach { m ->
                val u = uriFieldRegex.find(m.groupValues[1])?.groupValues?.getOrNull(1) ?: return@forEach
                val pre = rawHtml.substring((m.range.first - 120).coerceAtLeast(0), m.range.first)
                addPhoto(u, pre)
            }
        }
        if (images.isEmpty()) {
            Regex("""<link[^>]+rel=["']preload["'][^>]+>""", RegexOption.IGNORE_CASE).findAll(rawHtml).forEach { m ->
                val tag = m.value
                if ("as=\"image\"" in tag || "as='image'" in tag) {
                    val href = Regex("""href=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
                        .find(tag)?.groupValues?.getOrNull(1)
                    if (href != null && ("/t51." in href || "/t39.99422-6/" in href || "/t39.30808-6/" in href)) {
                        addPhoto(href)
                    }
                }
            }
        }
        if (images.isEmpty() && ogThumb != null) {
            addPhoto(ogThumb)
        }

        if (images.isEmpty()) return null
        val list = images.toList()
        return ParsedFacebookMedia(
            mediaId = mediaId,
            title = title,
            author = author,
            thumbnailUrl = list.first(),
            videoOptions = emptyList(),
            directVideoUrl = null,
            directAudioUrl = null,
            audioBytes = null,
            imageUrls = list,
        )
    }

    val subtitleExtPriority = listOf("srt", "vtt", "ass", "ssa", "ttml", "sbv", "lrc", "srv3", "srv2", "srv1")
    private val subtitleExtSet = subtitleExtPriority.toSet()

    private val commonSubtitleLangs = mapOf(
        "ar" to "Arabic",
        "bn" to "Bengali",
        "cs" to "Czech",
        "da" to "Danish",
        "de" to "German",
        "el" to "Greek",
        "en" to "English",
        "es" to "Spanish",
        "fa" to "Persian",
        "fi" to "Finnish",
        "fr" to "French",
        "he" to "Hebrew",
        "hi" to "Hindi",
        "hu" to "Hungarian",
        "id" to "Indonesian",
        "it" to "Italian",
        "ja" to "Japanese",
        "ko" to "Korean",
        "mr" to "Marathi",
        "ms" to "Malay",
        "nl" to "Dutch",
        "no" to "Norwegian",
        "pl" to "Polish",
        "pt" to "Portuguese",
        "ro" to "Romanian",
        "ru" to "Russian",
        "sv" to "Swedish",
        "ta" to "Tamil",
        "te" to "Telugu",
        "th" to "Thai",
        "tr" to "Turkish",
        "uk" to "Ukrainian",
        "ur" to "Urdu",
        "vi" to "Vietnamese",
        "zh" to "Chinese",
        "zh-cn" to "Chinese (Simplified)",
        "zh-hans" to "Chinese (Simplified)",
        "zh-hant" to "Chinese (Traditional)",
        "zh-tw" to "Chinese (Traditional)",
    )

    fun subtitleLangLabel(lang: String): String {
        val code = lang.trim()
        val low = code.lowercase(Locale.US)
        commonSubtitleLangs[low]?.let { return it }
        val base = low.substringBefore('-').substringBefore('.')
        commonSubtitleLangs[base]?.let { return "$it ($code)" }
        return code
    }

    fun isTranslatedSubtitleUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val rawQuery = runCatching { URI(clean).rawQuery }.getOrNull().orEmpty()
        if (rawQuery.isEmpty()) return false
        return rawQuery.split('&').any { param ->
            val key = param.substringBefore('=')
            val value = param.substringAfter('=', "")
            key.equals("tlang", ignoreCase = true) && value.isNotBlank()
        }
    }

    fun isHlsSubtitleUrl(url: String?, protocol: String? = null): Boolean {
        if (protocol?.trim().equals("m3u8_native", ignoreCase = true)) return true
        return url?.trim()?.lowercase(Locale.US)?.contains("hls_timedtext_playlist") == true
    }

    fun extractSubtitleTracks(
        manualSubs: Map<String, List<RawSubtitleFormat>>,
        autoCaptions: Map<String, List<RawSubtitleFormat>>,
    ): List<SubtitleTrack> {
        val tracks = mutableListOf<SubtitleTrack>()
        val seenTracks = mutableSetOf<Pair<String, Boolean>>()
        val manualLangs = mutableSetOf<String>()

        fun process(source: Map<String, List<RawSubtitleFormat>>, isAuto: Boolean) {
            for ((rawLang, formats) in source) {
                val code = rawLang.trim()
                if (code.isEmpty() || code.equals("live_chat", ignoreCase = true)) continue
                val trackKey = code.lowercase(Locale.US) to isAuto
                if (trackKey in seenTracks) continue

                var fallbackExt: String? = null
                var fallbackPriority = Int.MAX_VALUE
                var fallbackUrl: String? = null
                var directExt: String? = null
                var directPriority = Int.MAX_VALUE
                var directUrl: String? = null
                var labelName: String? = null
                val nonHlsUrls = mutableListOf<String>()
                val hlsUrls = mutableListOf<String>()

                for (fmt in formats) {
                    val ext = fmt.ext.trim().lowercase(Locale.US)
                    if (labelName.isNullOrBlank() && !fmt.name.isNullOrBlank()) {
                        labelName = fmt.name.trim()
                    }
                    if (ext !in subtitleExtSet) continue
                    val priority = subtitleExtPriority.indexOf(ext)
                    val safeUrl = fmt.url?.takeIf { it.isNotBlank() }?.let { rawUrl ->
                        canonicalizeMediaUrl(rawUrl).takeIf { isSafePublicUrl(it) }
                    }
                    val isHls = isHlsSubtitleUrl(safeUrl ?: fmt.url, fmt.protocol)
                    val isTrans = isTranslatedSubtitleUrl(safeUrl ?: fmt.url)
                    if (safeUrl != null) {
                        if (isHls) {
                            hlsUrls += safeUrl
                        } else {
                            nonHlsUrls += safeUrl
                        }
                    } else if (!fmt.url.isNullOrBlank() && isTrans) {
                        nonHlsUrls += fmt.url.trim()
                    }
                    val directHttpUrl = safeUrl?.takeUnless { isHls }
                    if (!isHls && !isTrans && (priority < directPriority || (priority == directPriority && directUrl == null && directHttpUrl != null))) {
                        directPriority = priority
                        directExt = ext
                        directUrl = directHttpUrl
                    }
                    if (priority < fallbackPriority || (priority == fallbackPriority && fallbackUrl == null && directHttpUrl != null)) {
                        fallbackPriority = priority
                        fallbackExt = ext
                        fallbackUrl = directHttpUrl
                    }
                }
                val bestExt = directExt ?: fallbackExt ?: continue
                val bestUrl = if (directExt != null) directUrl else fallbackUrl

                // Exclude tracks whose non-HLS URLs are all auto-translated (tlang=).
                if (nonHlsUrls.isNotEmpty() && nonHlsUrls.all { isTranslatedSubtitleUrl(it) }) continue
                // Exclude stray HLS-only auto entries when a manual track already exists.
                if (isAuto && nonHlsUrls.isEmpty() && hlsUrls.isNotEmpty() && code.lowercase(Locale.US) in manualLangs) {
                    continue
                }

                seenTracks.add(trackKey)
                if (!isAuto) {
                    manualLangs.add(code.lowercase(Locale.US))
                }
                tracks += SubtitleTrack(
                    lang = code,
                    label = labelName ?: subtitleLangLabel(code),
                    isAuto = isAuto,
                    formatExt = bestExt,
                    url = bestUrl,
                )
            }
        }

        process(manualSubs, isAuto = false)
        process(autoCaptions, isAuto = true)

        return tracks.sortedWith(
            compareBy<SubtitleTrack>(
                { if (it.isAuto) 1 else 0 },
                {
                    val low = it.lang.lowercase(Locale.US)
                    if (low.endsWith("-orig") || low.endsWith(".orig")) 0 else 1
                },
                {
                    val low = it.lang.lowercase(Locale.US)
                    if (low == "en" || low.startsWith("en-")) 0 else 1
                },
                { it.label.lowercase(Locale.US) },
                { it.lang.lowercase(Locale.US) },
            ),
        )
    }

    fun subtitleAvailabilitySummary(tracks: List<SubtitleTrack>): String {
        if (tracks.isEmpty()) return "No subtitles"
        val manual = tracks.count { !it.isAuto }
        val auto = tracks.count { it.isAuto }
        return when {
            manual > 0 && auto > 0 -> "$manual manual · $auto auto"
            manual > 0 -> "$manual ${if (manual == 1) "language" else "languages"}"
            else -> "$auto auto-generated"
        }
    }

    fun formatSubtitleTrackTitle(track: SubtitleTrack): String =
        if (track.label.equals(track.lang, ignoreCase = true)) {
            track.lang
        } else {
            "${track.label} (${track.lang})"
        }

    fun findSubtitleTrack(
        tracks: List<SubtitleTrack>,
        selectedLang: String?,
        selectedIsAuto: Boolean,
    ): SubtitleTrack? {
        val cleanLang = selectedLang?.trim().orEmpty()
        if (cleanLang.isEmpty()) return null
        return tracks.firstOrNull {
            it.lang.equals(cleanLang, ignoreCase = true) && it.isAuto == selectedIsAuto
        }
    }

    fun filterSubtitleTracks(
        tracks: List<SubtitleTrack>,
        query: String,
    ): List<SubtitleTrack> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return tracks
        return tracks.filter { track ->
            val typeLabel = if (track.isAuto) "auto" else "manual"
            track.label.lowercase(Locale.US).contains(q) ||
                track.lang.lowercase(Locale.US).contains(q) ||
                typeLabel.contains(q)
        }
    }

    private val iso639_1To2 = mapOf(
        "ar" to "ara",
        "bn" to "ben",
        "cs" to "ces",
        "da" to "dan",
        "de" to "deu",
        "el" to "ell",
        "en" to "eng",
        "es" to "spa",
        "fa" to "fas",
        "fi" to "fin",
        "fr" to "fra",
        "he" to "heb",
        "hi" to "hin",
        "hu" to "hun",
        "id" to "ind",
        "it" to "ita",
        "ja" to "jpn",
        "ko" to "kor",
        "mr" to "mar",
        "ms" to "msa",
        "nl" to "nld",
        "no" to "nor",
        "pl" to "pol",
        "pt" to "por",
        "ro" to "ron",
        "ru" to "rus",
        "sv" to "swe",
        "ta" to "tam",
        "te" to "tel",
        "th" to "tha",
        "tr" to "tur",
        "uk" to "ukr",
        "ur" to "urd",
        "vi" to "vie",
        "zh" to "zho",
    )

    private val vttTimingRegex = Regex(
        """^\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})(?:\s+.*)?$""",
    )
    private val vttInlineTagRegex = Regex(
        """</?(?:c(?:\.[^>]*)?|v(?:\s+[^>]*)?|lang(?:\s+[^>]*)?|\d{1,2}:\d{2}(?::\d{2})?\.\d{3})>""",
        RegexOption.IGNORE_CASE,
    )

    fun iso639_2Code(lang: String?): String {
        val clean = lang?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty()) return "und"
        val base = clean.split('-', '.', '_').firstOrNull().orEmpty()
        iso639_1To2[base]?.let { return it }
        if (base.length == 3 && base.all { it in 'a'..'z' }) return base
        return "und"
    }

    private fun normalizeSrtTs(ts: String): String {
        val parts = ts.trim().replace('.', ',').split(':')
        return when (parts.size) {
            2 -> "00:${parts[0].padStart(2, '0')}:${parts[1]}"
            3 -> "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}:${parts[2]}"
            else -> ts.trim().replace('.', ',')
        }
    }

    fun convertVttToSrt(vttText: String): String {
        if (vttText.isBlank()) return ""
        val cleaned = vttText.removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (cleaned.isEmpty()) return ""
        val blocks = cleaned.split(Regex("""\n{2,}"""))
        val cues = mutableListOf<String>()
        blocks.forEachIndexed { idx, block ->
            val lines = block.split('\n').filter { it.isNotBlank() }
            if (lines.isEmpty()) return@forEachIndexed
            val upper = lines[0].trim().uppercase(Locale.US)
            if (idx == 0 && upper.startsWith("WEBVTT")) return@forEachIndexed
            if (upper.startsWith("NOTE") || upper.startsWith("STYLE") || upper.startsWith("REGION")) {
                return@forEachIndexed
            }
            var timingIdx = -1
            for (pos in 0 until minOf(2, lines.size)) {
                if (vttTimingRegex.matches(lines[pos])) {
                    timingIdx = pos
                    break
                }
            }
            if (timingIdx < 0) return@forEachIndexed
            val match = vttTimingRegex.matchEntire(lines[timingIdx]) ?: return@forEachIndexed
            val start = normalizeSrtTs(match.groupValues[1])
            val end = normalizeSrtTs(match.groupValues[2])
            val bodyLines = lines.drop(timingIdx + 1)
                .map { vttInlineTagRegex.replace(it, "").trim() }
                .filter { it.isNotEmpty() }
            if (bodyLines.isEmpty()) return@forEachIndexed
            cues += "${cues.size + 1}\n$start --> $end\n${bodyLines.joinToString("\n")}"
        }
        return if (cues.isEmpty()) "" else cues.joinToString("\n\n") + "\n"
    }

    fun formatSubtitleTrackDisplay(track: SubtitleTrack): String =
        "${formatSubtitleTrackTitle(track)} · ${if (track.isAuto) "Auto" else "Manual"}"

    fun subtitleSelectionSummary(
        tracks: List<SubtitleTrack>,
        selected: Collection<SubtitleSelection>,
        emptyText: String = "None (video only)",
    ): String {
        if (tracks.isEmpty()) return "No subtitles available"
        val chosen = selected.mapNotNull { sel ->
            findSubtitleTrack(tracks, sel.lang, sel.isAuto)
        }.distinctBy { it.lang.lowercase(Locale.US) to it.isAuto }
        if (chosen.isEmpty()) return emptyText
        if (chosen.size == 1) return formatSubtitleTrackDisplay(chosen.first())
        val preview = chosen.take(2).joinToString(", ") {
            "${it.lang} ${if (it.isAuto) "Auto" else "Manual"}"
        }
        val extra = if (chosen.size > 2) ", +${chosen.size - 2}" else ""
        return "${chosen.size} subtitles ($preview$extra)"
    }

    fun subtitleSidecarFileName(
        mediaStem: String,
        subtitleLang: String,
        ext: String = "srt",
        autoSuffix: Boolean = false,
    ): String {
        val cleanExt = ext.trim().lowercase(Locale.US).ifBlank { "srt" }
        val cleanLang = subtitleLang.trim()
        val suffix = if (autoSuffix) "$cleanLang.auto" else cleanLang
        return "$mediaStem.$suffix.$cleanExt"
    }

    fun matchesExistingSubtitleName(
        fileName: String,
        mediaFileName: String,
        subtitleLang: String,
        autoSuffix: Boolean = false,
    ): Boolean {
        val cleanLang = subtitleLang.trim()
        if (cleanLang.isEmpty() || mediaFileName.isBlank()) return false
        val dot = mediaFileName.lastIndexOf('.')
        val stem = if (dot > 0) mediaFileName.substring(0, dot) else mediaFileName
        val low = fileName.lowercase(Locale.US)
        val ext = low.substringAfterLast('.', "")
        if (ext !in subtitleExtSet) return false
        val mid = if (autoSuffix) "${cleanLang.lowercase(Locale.US)}.auto" else cleanLang.lowercase(Locale.US)
        val expected = "${stem.lowercase(Locale.US)}.$mid.$ext"
        return low == expected
    }

    fun friendlySubtitleError(raw: String): String {
        val msg = raw.trim()
        val low = msg.lowercase(Locale.US)
        return when {
            "429" in low || "too many requests" in low || "rate" in low ->
                "Too many requests (HTTP 429). Wait a few minutes and try again."
            "403" in low ->
                "Subtitle access refused (HTTP 403). Try refreshing the link."
            "timed out" in low || "timeout" in low ->
                "Timed out downloading subtitles. Check your connection and try again."
            msg.isNotBlank() -> msg.take(160)
            else -> "Could not download subtitles."
        }
    }

    private val clipMmSsRegex = Regex("""^(\d{1,3}):(\d{2})$""")
    private val clipHhMmSsRegex = Regex("""^(\d{1,3}):(\d{2}):(\d{2})$""")
    private val srtCueTsRegex = Regex(
        """^\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})(.*)$""",
    )

    fun formatClipTimestamp(seconds: Int): String {
        val total = seconds.coerceAtLeast(0)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    fun formatClipFileTag(startSeconds: Int, endSeconds: Int): String {
        fun slug(sec: Int): String {
            val total = sec.coerceAtLeast(0)
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) {
                String.format(Locale.US, "%02dh%02dm%02ds", h, m, s)
            } else {
                String.format(Locale.US, "%02dm%02ds", m, s)
            }
        }
        return "${slug(startSeconds)}-${slug(endSeconds)}"
    }

    fun parseClipTimestamp(value: String?): Int? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null

        clipHhMmSsRegex.matchEntire(text)?.let { m ->
            val hours = m.groupValues[1].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid timestamp. Use MM:SS or HH:MM:SS.")
            val minutes = m.groupValues[2].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid timestamp. Use MM:SS or HH:MM:SS.")
            val secs = m.groupValues[3].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid timestamp. Use MM:SS or HH:MM:SS.")
            if (minutes >= 60 || secs >= 60) {
                throw IllegalArgumentException("Invalid timestamp. Minutes and seconds must be below 60.")
            }
            return hours * 3600 + minutes * 60 + secs
        }

        clipMmSsRegex.matchEntire(text)?.let { m ->
            val minutes = m.groupValues[1].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid timestamp. Use MM:SS or HH:MM:SS.")
            val secs = m.groupValues[2].toIntOrNull()
                ?: throw IllegalArgumentException("Invalid timestamp. Use MM:SS or HH:MM:SS.")
            if (secs >= 60) {
                throw IllegalArgumentException("Invalid timestamp. Seconds must be below 60.")
            }
            return minutes * 60 + secs
        }

        throw IllegalArgumentException("Invalid timestamp. Use MM:SS or HH:MM:SS.")
    }

    fun validateClipRange(
        startText: String?,
        endText: String?,
        durationSeconds: Int? = null,
    ): ClipValidationResult {
        val sRaw = startText?.trim().orEmpty()
        val eRaw = endText?.trim().orEmpty()

        if (sRaw.isEmpty() && eRaw.isEmpty()) {
            return ClipValidationResult(range = null, error = null)
        }
        if (sRaw.isNotEmpty() && eRaw.isEmpty()) {
            return ClipValidationResult(error = "Enter an end time (or clear start time for the full video).")
        }
        if (eRaw.isNotEmpty() && sRaw.isEmpty()) {
            return ClipValidationResult(error = "Enter a start time (or clear end time for the full video).")
        }

        val startSec = try {
            parseClipTimestamp(sRaw)
        } catch (err: IllegalArgumentException) {
            return ClipValidationResult(error = "Start time: ${err.message}")
        }
        val endSec = try {
            parseClipTimestamp(eRaw)
        } catch (err: IllegalArgumentException) {
            return ClipValidationResult(error = "End time: ${err.message}")
        }

        if (startSec == null || endSec == null || startSec < 0 || endSec < 0) {
            return ClipValidationResult(error = "Timestamps cannot be negative.")
        }
        if (endSec <= startSec) {
            return ClipValidationResult(error = "End time must be greater than start time.")
        }

        val dur = durationSeconds?.takeIf { it > 0 }
        if (dur != null) {
            val durLabel = formatClipTimestamp(dur)
            if (startSec >= dur) {
                return ClipValidationResult(
                    error = "Start time (${formatClipTimestamp(startSec)}) must be less than duration ($durLabel).",
                )
            }
            if (endSec > dur) {
                return ClipValidationResult(
                    error = "End time (${formatClipTimestamp(endSec)}) exceeds duration ($durLabel).",
                )
            }
        }

        return ClipValidationResult(range = ClipRange(startSeconds = startSec, endSeconds = endSec))
    }

    fun trimSrtToRange(srtText: String, startSeconds: Int, endSeconds: Int): String {
        if (srtText.isBlank() || endSeconds <= startSeconds) return ""
        val startMs = startSeconds.coerceAtLeast(0).toLong() * 1000L
        val endMs = endSeconds.toLong() * 1000L
        val cleaned = srtText.trimStart('\uFEFF').replace("\r\n", "\n").replace("\r", "\n")
        val blocks = cleaned.trim().split(Regex("""\n{2,}"""))
        val kept = mutableListOf<String>()

        fun formatSrtMs(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val h = safe / 3_600_000L
            val m = (safe % 3_600_000L) / 60_000L
            val s = (safe % 60_000L) / 1_000L
            val remMs = safe % 1_000L
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, remMs)
        }

        for (block in blocks) {
            val lines = block.split("\n").filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            var timingIdx = -1
            var match: MatchResult? = null
            for (idx in 0 until minOf(2, lines.size)) {
                val m = srtCueTsRegex.matchEntire(lines[idx])
                if (m != null) {
                    timingIdx = idx
                    match = m
                    break
                }
            }
            if (timingIdx < 0 || match == null) continue

            val cueStart = match.groupValues[1].toLong() * 3_600_000L +
                match.groupValues[2].toLong() * 60_000L +
                match.groupValues[3].toLong() * 1_000L +
                match.groupValues[4].toLong()
            val cueEnd = match.groupValues[5].toLong() * 3_600_000L +
                match.groupValues[6].toLong() * 60_000L +
                match.groupValues[7].toLong() * 1_000L +
                match.groupValues[8].toLong()
            val suffix = match.groupValues[9]
            if (cueEnd <= startMs || cueStart >= endMs) continue

            val adjStart = (cueStart - startMs).coerceAtLeast(0L)
            val adjEnd = minOf(endMs - startMs, cueEnd - startMs)
            if (adjEnd <= adjStart) continue

            val body = lines.drop(timingIdx + 1).joinToString("\n").trim()
            if (body.isEmpty()) continue
            kept += "${kept.size + 1}\n${formatSrtMs(adjStart)} --> ${formatSrtMs(adjEnd)}$suffix\n$body"
        }

        return if (kept.isEmpty()) "" else kept.joinToString("\n\n") + "\n"
    }

    private val selectionTrackingParams = setOf(
        "si", "pp", "feature", "igsh", "ig_rid", "xmt", "slof", "fbclid",
    )

    private val knownSelectionHosts = listOf(
        "youtube.com", "youtu.be",
        "instagram.com", "instagr.am",
        "facebook.com", "fb.watch", "fb.com",
        "twitter.com", "x.com",
        "threads.net", "threads.com",
    )

    private fun hostMatchesDomain(hostname: String, domain: String): Boolean =
        hostname == domain || hostname.endsWith(".$domain")

    private fun normalizeSelectionHost(hostname: String?): String {
        var host = (hostname ?: "").trim().lowercase(Locale.US).trimEnd('.')
        for (prefix in listOf("www.", "m.", "mobile.")) {
            if (host.startsWith(prefix)) {
                val remainder = host.removePrefix(prefix)
                if (knownSelectionHosts.any { hostMatchesDomain(remainder, it) }) {
                    host = remainder
                    break
                }
            }
        }
        return when (host) {
            "threads.net" -> "threads.com"
            "twitter.com" -> "x.com"
            else -> host
        }
    }

    private fun parseQueryPairs(rawQuery: String?): List<Pair<String, String>> {
        if (rawQuery.isNullOrEmpty()) return emptyList()
        return rawQuery.split("&").mapNotNull { token ->
            if (token.isEmpty()) return@mapNotNull null
            val idx = token.indexOf('=')
            val rawKey = if (idx >= 0) token.substring(0, idx) else token
            val rawVal = if (idx >= 0) token.substring(idx + 1) else ""
            val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrElse { rawKey }
            val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrElse { rawVal }
            key to value
        }
    }

    fun canonicalSelectionUrl(url: String, isPlaylist: Boolean = false): String {
        val raw = url.trim()
        if (raw.isEmpty() || !isSafePublicUrl(raw)) return ""
        val uri = runCatching { URI(raw) }.getOrNull() ?: return ""
        val host = normalizeSelectionHost(uri.host)
        if (host.isEmpty()) return ""

        val queryPairs = parseQueryPairs(uri.rawQuery)
        if (isPlaylist && (hostMatchesDomain(host, "youtube.com") || hostMatchesDomain(host, "youtu.be"))) {
            val lid = queryPairs.firstOrNull { it.first == "list" }?.second?.trim().orEmpty()
            if (lid.isNotEmpty() && !(lid.startsWith("RD") && !lid.startsWith("RDCLAK"))) {
                return "https://youtube.com/playlist?list=${URLEncoder.encode(lid, "UTF-8")}"
            }
        }

        var scheme = (uri.scheme ?: "").lowercase(Locale.US)
        if (scheme == "http" && knownSelectionHosts.any { hostMatchesDomain(host, it) }) {
            scheme = "https"
        }

        val netloc = if (uri.port > 0) "$host:${uri.port}" else host
        val rawPath = uri.rawPath ?: ""
        val path = if (rawPath.isEmpty() || rawPath == "/") "" else rawPath.trimEnd('/')

        val keptParams = queryPairs
            .filter { (k, _) ->
                val kl = k.lowercase(Locale.US)
                kl !in selectionTrackingParams && !kl.startsWith("utm_")
            }
            .sortedWith(compareBy<Pair<String, String>> { it.first }.thenBy { it.second })

        val query = if (keptParams.isEmpty()) {
            ""
        } else {
            keptParams.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
        }

        return buildString {
            append(scheme).append("://").append(netloc).append(path)
            if (query.isNotEmpty()) append("?").append(query)
        }
    }

    fun selectionUrlKey(url: String, isPlaylist: Boolean = false): String {
        val canonical = canonicalSelectionUrl(url, isPlaylist = isPlaylist)
        if (canonical.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun formatRangeSelection(indices: Set<Int>, total: Int): String {
        if (total <= 0) return ""
        val sorted = indices.filter { it in 1..total }.distinct().sorted()
        if (sorted.isEmpty() || sorted.size == total) return ""
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var end = sorted[0]
        for (n in sorted.drop(1)) {
            if (n == end + 1) {
                end = n
            } else {
                parts += if (start == end) start.toString() else "$start-$end"
                start = n
                end = n
            }
        }
        parts += if (start == end) start.toString() else "$start-$end"
        return parts.joinToString(", ")
    }

    fun parseStrictRangeSelection(input: String, total: Int): Set<Int>? {
        if (total <= 0) return null
        val text = input.trim()
        if (text.isEmpty()) return (1..total).toSet()
        val result = linkedSetOf<Int>()
        for (rawPart in text.split(",")) {
            val part = rawPart.trim()
            if (part.isEmpty()) continue
            val bounds = if ("-" in part) part.split("-", limit = 2) else null
            val start: Int
            val end: Int
            if (bounds != null) {
                val left = bounds[0].trim()
                val right = bounds[1].trim()
                start = if (left.isEmpty()) 1 else (left.toIntOrNull() ?: return null)
                end = if (right.isEmpty()) total else (right.toIntOrNull() ?: return null)
            } else {
                val single = part.toIntOrNull() ?: return null
                start = single
                end = single
            }
            if (start < 1 || start > total || start > end) return null
            for (i in start..minOf(end, total)) result.add(i)
        }
        return result.ifEmpty { null }
    }

    private fun hasOpenEndedRange(rangeText: String): Boolean =
        rangeText.split(",").any { raw ->
            val p = raw.trim()
            p.isNotEmpty() && "-" in p && (p.startsWith("-") || p.endsWith("-"))
        }

    fun resolveRestoredSelection(
        saved: SavedSelectionEntry?,
        total: Int,
        entryIds: List<String>,
        expectedKind: String = "",
    ): RestoredSelectionResult? {
        if (saved == null || total <= 1) return null
        val savedKind = saved.kind.trim()
        if (expectedKind.isNotEmpty() && savedKind.isNotEmpty() && savedKind != expectedKind) {
            return null
        }

        val savedRange = saved.range.trim()
        if (savedRange.isNotEmpty() && hasOpenEndedRange(savedRange)) {
            val parsed = parseStrictRangeSelection(savedRange, total) ?: return null
            if (parsed.isEmpty() || parsed.size >= total) return null
            return RestoredSelectionResult(indices = parsed.sorted(), rangeText = savedRange)
        }

        val cleanEntryIds = entryIds.map { it.trim() }
        val hasDistinctIds = cleanEntryIds.size == total &&
            cleanEntryIds.all { it.isNotEmpty() } &&
            cleanEntryIds.toSet().size == total

        val cleanSavedIds = saved.itemIds.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanSavedIds.isNotEmpty() && hasDistinctIds) {
            val idToIndex = cleanEntryIds.mapIndexed { idx, eid -> eid to (idx + 1) }.toMap()
            val matched = cleanSavedIds.mapNotNull { idToIndex[it] }.distinct().sorted()
            if (matched.isEmpty() || matched.size >= total) return null
            val parsedSaved = if (savedRange.isNotEmpty()) parseStrictRangeSelection(savedRange, total) else null
            val displayRange = if (savedRange.isNotEmpty() && parsedSaved == matched.toSet()) {
                savedRange
            } else {
                formatRangeSelection(matched.toSet(), total)
            }
            return RestoredSelectionResult(indices = matched, rangeText = displayRange)
        }

        if (saved.total != total) return null

        if (savedRange.isNotEmpty()) {
            val parsed = parseStrictRangeSelection(savedRange, total) ?: return null
            if (parsed.isEmpty() || parsed.size >= total) return null
            return RestoredSelectionResult(indices = parsed.sorted(), rangeText = savedRange)
        }

        val validIndices = saved.indices.filter { it in 1..total }.distinct().sorted()
        if (validIndices.isEmpty() || validIndices.size >= total) return null
        return RestoredSelectionResult(
            indices = validIndices,
            rangeText = formatRangeSelection(validIndices.toSet(), total),
        )
    }

    const val MAX_SAVED_SELECTIONS = 50

    fun encodeSavedSelections(entries: Map<String, SavedSelectionEntry>): String {
        if (entries.isEmpty()) return ""
        val pruned = entries.entries
            .filter { (k, _) -> k.isNotBlank() }
            .sortedBy { it.value.updatedAtSec }
            .takeLast(MAX_SAVED_SELECTIONS)
        return pruned.joinToString("\n") { (key, entry) ->
            val encRange = URLEncoder.encode(entry.range, "UTF-8")
            val idxCsv = entry.indices.joinToString(",")
            val idsCsv = entry.itemIds.joinToString(",") { URLEncoder.encode(it, "UTF-8") }
            listOf(
                key.trim(),
                entry.kind.trim(),
                entry.total.toString(),
                entry.updatedAtSec.toString(),
                encRange,
                idxCsv,
                idsCsv,
            ).joinToString("\t")
        }
    }

    fun decodeSavedSelections(raw: String?): MutableMap<String, SavedSelectionEntry> {
        val result = linkedMapOf<String, SavedSelectionEntry>()
        if (raw.isNullOrBlank()) return result
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val cols = line.split("\t")
            if (cols.size < 7) return@forEach
            val key = cols[0].trim()
            val kind = cols[1].trim()
            val total = cols[2].toIntOrNull() ?: return@forEach
            val updatedAt = cols[3].toLongOrNull() ?: return@forEach
            if (key.isEmpty() || total <= 1) return@forEach
            val range = runCatching { URLDecoder.decode(cols[4], "UTF-8") }.getOrElse { "" }
            val indices = cols[5].split(",").mapNotNull { it.trim().toIntOrNull() }
            val itemIds = if (cols[6].isEmpty()) {
                emptyList()
            } else {
                cols[6].split(",").mapNotNull { tok ->
                    if (tok.isEmpty()) null
                    else runCatching { URLDecoder.decode(tok, "UTF-8") }.getOrNull()?.takeIf { it.isNotEmpty() }
                }
            }
            result[key] = SavedSelectionEntry(
                kind = kind,
                range = range,
                indices = indices,
                itemIds = itemIds,
                total = total,
                updatedAtSec = updatedAt,
            )
        }
        return result
    }

    private val firstHttpUrlRegex = Regex("https?://\\S+")

    fun extractFirstHttpUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val bounded = text.take(4096)
        return firstHttpUrlRegex.findAll(bounded)
            .map { it.value.trimEnd('.', ',', '!', ')', ';', ']', '>', '"', '\'') }
            .firstOrNull { isSafePublicUrl(it) }
    }

    fun detectKnownPlatformClipboardUrl(text: String?): Pair<String, String>? {
        val url = extractFirstHttpUrl(text) ?: return null
        val platform = detectPlatformName(url)
        if (platform == "Web") return null
        return url to platform
    }
}
