package io.github.cptmaverick_22.zardit.downloader

import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToLong

data class MediaChapter(
    val startSec: Double,
    val endSec: Double,
    val title: String,
)

data class SponsorSegment(
    val startSec: Double,
    val endSec: Double,
    val category: String,
)

data class TimeRange(
    val startSec: Double,
    val endSec: Double,
)

object ChapterHelper {
    const val SPONSOR_PREFIX = "[SponsorBlock]:"
    val SPONSOR_CATEGORIES = listOf("sponsor", "selfpromo", "interaction")
    private val ALLOWED_CATEGORY_SET = SPONSOR_CATEGORIES.toSet()
    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,20}$")
    private val YOUTUBE_PATH_ID_REGEX = Regex("^/(?:shorts|embed|live)/([A-Za-z0-9_-]{6,20})")
    private const val SPONSORBLOCK_ENDPOINT = "https://sponsor.ajay.app/api/skipSegments"
    private const val MAX_JSON_BYTES = 256 * 1024
    private const val MIN_SEGMENT_SEC = 0.25

    fun categoryLabel(category: String): String = when (category.trim().lowercase(Locale.US)) {
        "sponsor" -> "Sponsor"
        "selfpromo" -> "Self Promotion"
        "interaction" -> "Interaction Reminder"
        else -> category.trim().replaceFirstChar { it.uppercase() }
    }

    fun extractYouTubeVideoId(url: String): String? {
        val parsed = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return null
        val host = parsed.host?.lowercase(Locale.US) ?: return null
        val isYt = host == "youtu.be" ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
        if (!isYt) return null

        val path = parsed.path.orEmpty()
        if (host == "youtu.be") {
            val id = path.trim('/').substringBefore('/')
            return id.takeIf { VIDEO_ID_REGEX.matches(it) }
        }
        val query = parsed.rawQuery.orEmpty()
        if (query.isNotEmpty()) {
            query.split('&').forEach { pair ->
                val kv = pair.split('=', limit = 2)
                if (kv.size == 2 && kv[0] == "v") {
                    val v = kv[1].trim()
                    if (VIDEO_ID_REGEX.matches(v)) return v
                }
            }
        }
        val m = YOUTUBE_PATH_ID_REGEX.find(path) ?: return null
        return m.groupValues[1].takeIf { VIDEO_ID_REGEX.matches(it) }
    }

    fun parseChaptersJson(arr: JSONArray?): List<MediaChapter> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = mutableListOf<MediaChapter>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val start = obj.optDouble("start_time", Double.NaN)
            val end = obj.optDouble("end_time", Double.NaN)
            if (start.isNaN() || end.isNaN() || start < 0.0 || end <= start) continue
            val title = obj.optString("title").trim().ifBlank { "Chapter ${i + 1}" }
            out += MediaChapter(start, end, title)
        }
        return out.sortedBy { it.startSec }
    }

    private val OBJECT_BLOCK_REGEX = Regex("\\{[^{}]*\\}")
    private val CATEGORY_FIELD_REGEX = Regex(""""category"\s*:\s*"([^"]+)"""")
    private val SEGMENT_FIELD_REGEX = Regex(""""segment"\s*:\s*\[\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*\]""")

    fun parseSponsorSegmentsJson(jsonText: String): List<SponsorSegment> {
        val raw = jsonText.trim()
        if (!raw.startsWith("[") || !raw.endsWith("]")) return emptyList()
        val out = mutableListOf<SponsorSegment>()
        for (block in OBJECT_BLOCK_REGEX.findAll(raw)) {
            val text = block.value
            val cat = CATEGORY_FIELD_REGEX.find(text)?.groupValues?.get(1)?.trim()?.lowercase(Locale.US) ?: continue
            if (cat !in ALLOWED_CATEGORY_SET) continue
            val segMatch = SEGMENT_FIELD_REGEX.find(text) ?: continue
            val start = segMatch.groupValues[1].toDoubleOrNull() ?: continue
            val end = segMatch.groupValues[2].toDoubleOrNull() ?: continue
            if (start < 0.0 || end <= start) continue
            out += SponsorSegment(start, end, cat)
        }
        return out.sortedBy { it.startSec }
    }

    fun fetchSponsorSegments(videoId: String, timeoutMs: Int = 6000): List<SponsorSegment> {
        val cleanId = videoId.trim()
        if (!VIDEO_ID_REGEX.matches(cleanId)) return emptyList()
        return runCatching {
            val catsJson = SPONSOR_CATEGORIES.joinToString(",", "[", "]") { "\"$it\"" }
            val query = "videoID=${URLEncoder.encode(cleanId, "UTF-8")}&categories=${URLEncoder.encode(catsJson, "UTF-8")}"
            val conn = (URL("$SPONSORBLOCK_ENDPOINT?$query").openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Zardit-Android")
            }
            try {
                if (conn.responseCode != 200) return emptyList()
                val bytes = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_JSON_BYTES) return emptyList()
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                parseSponsorSegmentsJson(bytes.toString(Charsets.UTF_8))
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
    }

    fun mergeSkipRanges(segments: List<SponsorSegment>): List<TimeRange> {
        if (segments.isEmpty()) return emptyList()
        val sorted = segments
            .filter { it.endSec > it.startSec && it.startSec >= 0.0 }
            .sortedBy { it.startSec }
        if (sorted.isEmpty()) return emptyList()
        val merged = mutableListOf(TimeRange(sorted[0].startSec, sorted[0].endSec))
        for (i in 1 until sorted.size) {
            val last = merged.last()
            val cur = sorted[i]
            if (cur.startSec <= last.endSec + 0.05) {
                merged[merged.lastIndex] = TimeRange(last.startSec, maxOf(last.endSec, cur.endSec))
            } else {
                merged += TimeRange(cur.startSec, cur.endSec)
            }
        }
        return merged
    }

    fun computeKeepRanges(durationSec: Double, removeSegments: List<SponsorSegment>): List<TimeRange> {
        if (durationSec <= 0.0 || removeSegments.isEmpty()) return emptyList()
        val skips = mergeSkipRanges(removeSegments)
        val keeps = mutableListOf<TimeRange>()
        var cursor = 0.0
        for (skip in skips) {
            val s = skip.startSec.coerceIn(0.0, durationSec)
            val e = skip.endSec.coerceIn(0.0, durationSec)
            if (s - cursor >= MIN_SEGMENT_SEC) {
                keeps += TimeRange(cursor, s)
            }
            cursor = maxOf(cursor, e)
        }
        if (durationSec - cursor >= MIN_SEGMENT_SEC) {
            keeps += TimeRange(cursor, durationSec)
        }
        return keeps
    }

    fun shiftChaptersForKeepRanges(
        chapters: List<MediaChapter>,
        keepRanges: List<TimeRange>,
    ): List<MediaChapter> {
        if (chapters.isEmpty() || keepRanges.isEmpty()) return emptyList()
        val shifted = mutableListOf<MediaChapter>()
        var timelineOffset = 0.0
        for (keep in keepRanges) {
            for (ch in chapters) {
                val overlapStart = maxOf(ch.startSec, keep.startSec)
                val overlapEnd = minOf(ch.endSec, keep.endSec)
                if (overlapEnd - overlapStart >= MIN_SEGMENT_SEC) {
                    shifted += MediaChapter(
                        startSec = timelineOffset + (overlapStart - keep.startSec),
                        endSec = timelineOffset + (overlapEnd - keep.startSec),
                        title = ch.title,
                    )
                }
            }
            timelineOffset += (keep.endSec - keep.startSec)
        }
        return shifted.sortedBy { it.startSec }
    }

    fun buildFinalChapters(
        creatorChapters: List<MediaChapter>,
        sponsorSegments: List<SponsorSegment>,
        embedChapters: Boolean,
        sponsorMode: String,
        durationSec: Double = 0.0,
    ): List<MediaChapter> {
        val norm = sponsorMode.trim().lowercase(Locale.US)
        val sponsorMarkers = if (norm == "mark") {
            sponsorSegments
                .filter { it.endSec > it.startSec && it.startSec >= 0.0 }
                .sortedBy { it.startSec }
                .map { seg ->
                    MediaChapter(
                        startSec = seg.startSec,
                        endSec = seg.endSec,
                        title = "$SPONSOR_PREFIX ${categoryLabel(seg.category)}",
                    )
                }
        } else {
            emptyList()
        }
        if (!embedChapters && norm == "mark" && sponsorMarkers.isNotEmpty()) {
            // Pad gaps so MP4 muxers preserve exact timestamps instead of shifting chapter 0 to 0:00.
            val filled = mutableListOf<MediaChapter>()
            var cursor = 0.0
            for (m in sponsorMarkers) {
                val s = maxOf(cursor, m.startSec)
                val e = m.endSec
                if (e <= s) continue
                if (s - cursor >= 0.05) {
                    filled += MediaChapter(cursor, s, "—")
                }
                filled += MediaChapter(s, e, m.title)
                cursor = e
            }
            if (durationSec - cursor >= 0.05) {
                filled += MediaChapter(cursor, durationSec, "—")
            }
            return filled
        }
        val result = buildList {
            if (embedChapters) addAll(creatorChapters)
            if (norm == "mark") addAll(sponsorMarkers)
        }
        return result.sortedBy { it.startSec }
    }

    fun escapeFfmetadata(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\', '=', ';', '#' -> {
                    append('\\')
                    append(ch)
                }
                '\r' -> {}
                '\n' -> append(' ')
                else -> append(ch)
            }
        }
    }

    fun buildFfmetadata(chapters: List<MediaChapter>): String {
        val sb = StringBuilder(";FFMETADATA1\n")
        for (ch in chapters.sortedBy { it.startSec }) {
            val startMs = (ch.startSec.coerceAtLeast(0.0) * 1000.0).roundToLong()
            val endMs = (ch.endSec.coerceAtLeast(ch.startSec) * 1000.0).roundToLong()
            if (endMs <= startMs) continue
            sb.append("\n[CHAPTER]\n")
            sb.append("TIMEBASE=1/1000\n")
            sb.append("START=").append(startMs).append('\n')
            sb.append("END=").append(endMs).append('\n')
            sb.append("title=").append(escapeFfmetadata(ch.title.trim().ifBlank { "Chapter" })).append('\n')
        }
        return sb.toString()
    }

    fun encodeKeepRanges(ranges: List<TimeRange>): ArrayList<String> =
        ArrayList(ranges.map { String.format(Locale.US, "%.3f,%.3f", it.startSec, it.endSec) })
}
