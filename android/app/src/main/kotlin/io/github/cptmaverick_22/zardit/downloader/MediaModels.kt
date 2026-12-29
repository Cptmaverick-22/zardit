package io.github.cptmaverick_22.zardit.downloader

enum class ThemeMode(val label: String) {
    AUTO("Auto"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class AccentColor(val label: String) {
    RED("Red"),
    BLUE("Blue"),
    GREEN("Green"),
    PURPLE("Purple"),
    TEAL("Teal"),
    ORANGE("Orange"),
    PINK("Pink"),
}

enum class DockStyle(val label: String) {
    SOLID("Solid"),
    FROSTED("Frosted"),
    LIQUID_GLASS("Liquid Glass"),
}

enum class AppTab(val label: String) {
    DOWNLOADER("Home"),
    HISTORY("History"),
    SETTINGS("Settings"),
}

enum class DownloadMode(val label: String) {
    VIDEO("Video (MP4)"),
    AUDIO("Audio"),
    IMAGE("Image"),
    MIXED("Video & Photos"),
}

enum class QuickDownloadMode(val label: String) {
    AUDIO("Audio"),
    VIDEO("Video"),
    IMAGE("Image"),
}

data class QuickDownloadConfig(
    val mode: QuickDownloadMode = QuickDownloadMode.VIDEO,
    val videoHeight: Int = 1080,
    val audioId: String = "orig_m4a",
    val imageFormat: ImageFormat = ImageFormat.ORIGINAL,
    val includeSubtitles: Boolean = false,
    val saveThumbnail: Boolean = true,
)

enum class ImageFormat(val id: String, val label: String, val subtitle: String, val ext: String) {
    ORIGINAL("orig", "Original", "Native resolution · No re-encoding", "jpg"),
    PNG("png", "PNG", "Lossless · High quality", "png"),
    JPG("jpg", "JPG", "Universal · Compact", "jpg"),
    WEBP("webp", "WebP", "Modern · Smallest size", "webp"),
}

data class VideoOption(
    val height: Int,
    val label: String,
    val badge: String,
    val codecHint: String,
    val approxSizeBytes: Long?,
    val formatId: String? = null,
    val needsAudioMux: Boolean = false,
    val directUrl: String? = null,
)

data class SubtitleTrack(
    val lang: String,
    val label: String,
    val isAuto: Boolean = false,
    val formatExt: String = "vtt",
    val url: String? = null,
)

data class SubtitleSelection(
    val lang: String,
    val isAuto: Boolean = false,
)

enum class SubtitleWorkflowMode(val label: String) {
    VIDEO_ONLY("Video Only"),
    VIDEO_WITH_SUBTITLES("Video + Subtitles"),
    SUBTITLES_ONLY("Subtitles Only"),
}

enum class SubtitleDelivery(val label: String) {
    SEPARATE("Separate .srt"),
    EMBED("Embed in MP4"),
    BOTH("Both"),
}

data class AudioOption(
    val id: String,
    val label: String,
    val subtitle: String,
    val bitrateKbps: Int?,
    val isOriginal: Boolean = false,
    val approxSizeBytes: Long? = null,
    val requiresFfmpeg: Boolean = false,
    val ext: String = "m4a",
)

data class PlaylistEntry(
    val index: Int,
    val id: String,
    val title: String,
    val url: String,
    val durationText: String,
    val thumbnailUrl: String?,
)

data class CarouselItem(
    val index: Int,
    val id: String,
    val title: String,
    val isImage: Boolean,
    val url: String,
    val thumbnailUrl: String?,
    val imageUrl: String? = null,
    val videoOptions: List<VideoOption> = emptyList(),
    val directVideoUrl: String? = null,
    val directAudioUrl: String? = null,
)

data class ClipRange(
    val startSeconds: Int,
    val endSeconds: Int,
) {
    val durationSeconds: Int
        get() = (endSeconds - startSeconds).coerceAtLeast(0)

    val startLabel: String
        get() = ZarditParser.formatClipTimestamp(startSeconds)

    val endLabel: String
        get() = ZarditParser.formatClipTimestamp(endSeconds)

    val durationLabel: String
        get() = ZarditParser.formatClipTimestamp(durationSeconds)

    val fileTag: String
        get() = ZarditParser.formatClipFileTag(startSeconds, endSeconds)
}

data class ClipValidationResult(
    val range: ClipRange? = null,
    val error: String? = null,
)

data class MediaPreview(
    val mediaId: String,
    val url: String,
    val title: String,
    val author: String,
    val platform: String,
    val durationText: String,
    val thumbnailUrl: String?,
    val videoOptions: List<VideoOption>,
    val audioOptions: List<AudioOption>,
    val imageUrls: List<String> = emptyList(),
    val isPlaylist: Boolean = false,
    val playlistEntries: List<PlaylistEntry> = emptyList(),
    val carouselItems: List<CarouselItem> = emptyList(),
    val directVideoUrl: String? = null,
    val directAudioUrl: String? = null,
    val usedInstagramAuth: Boolean = false,
    val sanitizedTitle: String = title,
    val subtitleTracks: List<SubtitleTrack> = emptyList(),
    val durationSeconds: Int? = null,
    val chapterCount: Int = 0,
) {
    val hasMixedMedia: Boolean
        get() = carouselItems.any { it.isImage } && carouselItems.any { !it.isImage }

    val hasMultiVideo: Boolean
        get() = carouselItems.count { !it.isImage } > 1 && carouselItems.none { it.isImage }

    val hasCarousel: Boolean
        get() = carouselItems.size > 1
}

data class SaveResult(
    val fileName: String,
    val savedLocation: String,
    val contentUri: String?,
    val fileSizeBytes: Long? = null,
    val subtitleFileName: String? = null,
    val subtitleError: String? = null,
    val subtitleFileNames: List<String> = emptyList(),
    val subtitleErrors: List<String> = emptyList(),
    val embeddedSubtitleLabels: List<String> = emptyList(),
    val embedError: String? = null,
)

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Running(
        val title: String,
        val progressPercent: Float,
        val statusLine: String,
    ) : DownloadState

    data class Paused(
        val title: String,
        val progressPercent: Float,
        val statusLine: String,
    ) : DownloadState

    data class Completed(
        val title: String,
        val savedLocation: String,
        val alreadyExisted: Boolean = false,
        val contentUri: String? = null,
        val fileName: String = "",
        val subtitleFileName: String? = null,
        val subtitleError: String? = null,
        val subtitleFileNames: List<String> = emptyList(),
        val subtitleErrors: List<String> = emptyList(),
        val embeddedSubtitleLabels: List<String> = emptyList(),
        val embedError: String? = null,
    ) : DownloadState

    data class Failed(
        val message: String,
    ) : DownloadState

    data object Cancelled : DownloadState
}
