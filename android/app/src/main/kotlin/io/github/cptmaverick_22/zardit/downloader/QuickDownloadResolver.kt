package io.github.cptmaverick_22.zardit.downloader

/**
 * Pure Kotlin resolver converting a fetched [MediaPreview] plus saved [QuickDownloadConfig]
 * into concrete parameters for [io.github.cptmaverick_22.zardit.service.DownloadService].
 *
 * Kept free of Android framework types so all resolution rules are directly unit-testable.
 */
data class ResolvedQuickDownload(
    val url: String,
    val mediaId: String,
    val title: String,
    val platform: String,
    val mode: DownloadMode,
    val videoHeight: Int?,
    val audioId: String?,
    val imageFormat: ImageFormat,
    val imageUrls: List<String> = emptyList(),
    val batchUrls: List<String> = emptyList(),
    val batchTitles: List<String> = emptyList(),
    val batchIds: List<String> = emptyList(),
    val batchThumbs: List<String> = emptyList(),
    val batchKinds: List<String> = emptyList(),
    val batchDirectVideos: List<String> = emptyList(),
    val batchDirectAudios: List<String> = emptyList(),
    val batchFormatIds: List<String> = emptyList(),
    val batchNeedsMux: List<Boolean> = emptyList(),
    val thumbnailUrl: String? = null,
    val directVideoUrl: String? = null,
    val directAudioUrl: String? = null,
    val useInstagramCookies: Boolean = false,
    val customTitle: String? = null,
    val formatId: String? = null,
    val needsAudioMux: Boolean = false,
    val subtitleWorkflow: SubtitleWorkflowMode = SubtitleWorkflowMode.VIDEO_ONLY,
    val subtitleDelivery: SubtitleDelivery = SubtitleDelivery.SEPARATE,
    val selectedSubtitle: SubtitleTrack? = null,
    val saveThumbnail: Boolean = true,
)

object QuickDownloadResolver {

    private val ffmpegAudioIds = setOf("mp3_320", "mp3_256", "mp3_192", "mp3_128")

    fun resolveAudioId(requestedId: String, ffmpegAvailable: Boolean): String {
        val clean = requestedId.trim().ifEmpty { "orig_m4a" }
        if (!ffmpegAvailable && clean in ffmpegAudioIds) return "orig_m4a"
        return clean
    }

    fun pickVideoOption(options: List<VideoOption>, targetHeight: Int): VideoOption? {
        if (options.isEmpty()) return null
        return options.firstOrNull { it.height == targetHeight }
            ?: options.filter { it.height <= targetHeight }.maxByOrNull { it.height }
            ?: options.maxByOrNull { it.height }
    }

    fun pickBestSubtitle(tracks: List<SubtitleTrack>): SubtitleTrack? {
        if (tracks.isEmpty()) return null
        val manual = tracks.filter { !it.isAuto }
        val auto = tracks.filter { it.isAuto }
        return manual.firstOrNull { it.lang.equals("en", ignoreCase = true) || it.lang.startsWith("en-", ignoreCase = true) }
            ?: manual.firstOrNull()
            ?: auto.firstOrNull { it.lang.equals("en", ignoreCase = true) || it.lang.startsWith("en-", ignoreCase = true) }
            ?: auto.firstOrNull()
    }

    fun resolve(
        preview: MediaPreview,
        config: QuickDownloadConfig,
        ffmpegAvailable: Boolean,
        facebookConnected: Boolean = false,
    ): ResolvedQuickDownload? {
        val basePlatform = preview.platform.substringBefore(" · ")
        val useIgOrFbCookies = preview.usedInstagramAuth ||
            (ZarditParser.detectPlatformName(preview.url) == "Facebook" && facebookConnected)
        val effectiveAudioId = resolveAudioId(config.audioId, ffmpegAvailable)
        val thumbOrNull = if (config.saveThumbnail) preview.thumbnailUrl else null

        // Determine effective DownloadMode, auto-falling back to IMAGE for image-only media.
        val hasVideoStreams = preview.videoOptions.isNotEmpty() ||
            preview.isPlaylist ||
            preview.carouselItems.any { !it.isImage }
        val effectiveMode = when (config.mode) {
            QuickDownloadMode.AUDIO -> if (hasVideoStreams) DownloadMode.AUDIO else DownloadMode.IMAGE
            QuickDownloadMode.IMAGE -> {
                if (preview.imageUrls.isNotEmpty() || preview.carouselItems.any { it.isImage } || preview.isPlaylist) {
                    DownloadMode.IMAGE
                } else {
                    DownloadMode.VIDEO
                }
            }
            QuickDownloadMode.VIDEO -> {
                when {
                    preview.hasMixedMedia -> DownloadMode.MIXED
                    hasVideoStreams -> DownloadMode.VIDEO
                    preview.imageUrls.isNotEmpty() || preview.carouselItems.any { it.isImage } -> DownloadMode.IMAGE
                    else -> DownloadMode.VIDEO
                }
            }
        }
        val mediaKind = effectiveMode.name

        // 1. Carousel / Mixed post: download ALL slides matching effective mode.
        if (preview.carouselItems.isNotEmpty()) {
            val selectedItems = when (effectiveMode) {
                DownloadMode.AUDIO -> preview.carouselItems.filter { !it.isImage }
                DownloadMode.IMAGE -> if (preview.hasMixedMedia) {
                    preview.carouselItems.filter { it.isImage }
                } else {
                    preview.carouselItems
                }
                else -> preview.carouselItems
            }
            if (selectedItems.isEmpty()) return null

            val batchDirectVideos = mutableListOf<String>()
            val batchDirectAudios = mutableListOf<String>()
            val batchFormatIds = mutableListOf<String>()
            val batchNeedsMux = mutableListOf<Boolean>()
            val batchUrls = mutableListOf<String>()
            val batchTitles = mutableListOf<String>()
            val batchIds = mutableListOf<String>()
            val batchThumbs = mutableListOf<String>()
            val batchKinds = mutableListOf<String>()

            selectedItems.forEach { item ->
                val isImg = item.isImage || effectiveMode == DownloadMode.IMAGE
                val matchedVidOpt = if (!isImg) pickVideoOption(item.videoOptions, config.videoHeight) else null
                batchUrls += if (isImg) (item.imageUrl ?: item.thumbnailUrl ?: item.url) else item.url
                batchTitles += "${preview.title} (${item.index + 1})"
                batchIds += item.id
                batchThumbs += if (config.saveThumbnail) (item.thumbnailUrl ?: item.imageUrl).orEmpty() else ""
                batchKinds += if (isImg) "image" else "video"
                batchDirectVideos += (matchedVidOpt?.directUrl ?: item.directVideoUrl).orEmpty()
                batchDirectAudios += item.directAudioUrl.orEmpty()
                batchFormatIds += matchedVidOpt?.formatId.orEmpty()
                batchNeedsMux += matchedVidOpt?.needsAudioMux ?: false
            }

            return ResolvedQuickDownload(
                url = preview.url,
                mediaId = preview.mediaId,
                title = preview.title,
                platform = "$basePlatform · $mediaKind",
                mode = effectiveMode,
                videoHeight = config.videoHeight,
                audioId = effectiveAudioId,
                imageFormat = config.imageFormat,
                batchUrls = batchUrls,
                batchTitles = batchTitles,
                batchIds = batchIds,
                batchThumbs = batchThumbs,
                batchKinds = batchKinds,
                batchDirectVideos = batchDirectVideos,
                batchDirectAudios = batchDirectAudios,
                batchFormatIds = batchFormatIds,
                batchNeedsMux = batchNeedsMux,
                thumbnailUrl = thumbOrNull,
                useInstagramCookies = useIgOrFbCookies,
                customTitle = preview.sanitizedTitle,
                saveThumbnail = config.saveThumbnail,
            )
        }

        // 2. Playlist: download ALL entries automatically.
        if (preview.isPlaylist) {
            val entries = preview.playlistEntries
            if (entries.isEmpty()) return null
            if (effectiveMode == DownloadMode.IMAGE) {
                val withThumb = entries.filter { !it.thumbnailUrl.isNullOrBlank() }
                if (withThumb.isEmpty()) return null
                return ResolvedQuickDownload(
                    url = preview.url,
                    mediaId = preview.mediaId,
                    title = preview.title,
                    platform = "$basePlatform · IMAGE",
                    mode = DownloadMode.IMAGE,
                    videoHeight = null,
                    audioId = null,
                    imageFormat = config.imageFormat,
                    batchUrls = withThumb.map { it.thumbnailUrl!! },
                    batchTitles = withThumb.map { it.title },
                    batchIds = withThumb.map { it.id },
                    batchThumbs = withThumb.map { if (config.saveThumbnail) it.thumbnailUrl.orEmpty() else "" },
                    batchKinds = List(withThumb.size) { "image" },
                    thumbnailUrl = thumbOrNull,
                    useInstagramCookies = useIgOrFbCookies,
                    saveThumbnail = config.saveThumbnail,
                )
            }
            return ResolvedQuickDownload(
                url = preview.url,
                mediaId = preview.mediaId,
                title = preview.title,
                platform = "$basePlatform · $mediaKind",
                mode = effectiveMode,
                videoHeight = config.videoHeight,
                audioId = effectiveAudioId,
                imageFormat = config.imageFormat,
                batchUrls = entries.map { it.url },
                batchTitles = entries.map { it.title },
                batchIds = entries.map { it.id },
                batchThumbs = entries.map { if (config.saveThumbnail) it.thumbnailUrl.orEmpty() else "" },
                thumbnailUrl = thumbOrNull,
                useInstagramCookies = useIgOrFbCookies,
                saveThumbnail = config.saveThumbnail,
            )
        }

        // 3. Multi-image gallery post: download ALL images.
        if (effectiveMode == DownloadMode.IMAGE && preview.imageUrls.size > 1) {
            return ResolvedQuickDownload(
                url = preview.url,
                mediaId = preview.mediaId,
                title = preview.title,
                platform = "$basePlatform · IMAGE",
                mode = DownloadMode.IMAGE,
                videoHeight = null,
                audioId = null,
                imageFormat = config.imageFormat,
                batchUrls = preview.imageUrls,
                batchTitles = preview.imageUrls.indices.map { "${preview.title} (${it + 1})" },
                batchIds = preview.imageUrls.indices.map { "${preview.mediaId}_${it + 1}" },
                batchThumbs = if (config.saveThumbnail) preview.imageUrls else List(preview.imageUrls.size) { "" },
                batchKinds = List(preview.imageUrls.size) { "image" },
                thumbnailUrl = thumbOrNull,
                useInstagramCookies = useIgOrFbCookies,
                customTitle = preview.sanitizedTitle,
                saveThumbnail = config.saveThumbnail,
            )
        }

        // 4. Single media (Video / Audio / Image)
        val vidOpt = if (effectiveMode == DownloadMode.VIDEO) {
            pickVideoOption(preview.videoOptions, config.videoHeight)
        } else {
            null
        }
        val pickedSub = if (config.includeSubtitles && effectiveMode == DownloadMode.VIDEO) {
            pickBestSubtitle(preview.subtitleTracks)
        } else {
            null
        }
        val subWorkflow = if (pickedSub != null) {
            SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES
        } else {
            SubtitleWorkflowMode.VIDEO_ONLY
        }

        return ResolvedQuickDownload(
            url = preview.url,
            mediaId = preview.mediaId,
            title = preview.title,
            platform = "$basePlatform · $mediaKind",
            mode = effectiveMode,
            videoHeight = vidOpt?.height ?: config.videoHeight,
            audioId = effectiveAudioId,
            imageFormat = config.imageFormat,
            imageUrls = if (effectiveMode == DownloadMode.IMAGE) preview.imageUrls else emptyList(),
            thumbnailUrl = thumbOrNull,
            directVideoUrl = vidOpt?.directUrl ?: preview.directVideoUrl,
            directAudioUrl = preview.directAudioUrl,
            useInstagramCookies = useIgOrFbCookies,
            customTitle = preview.sanitizedTitle,
            formatId = vidOpt?.formatId,
            needsAudioMux = vidOpt?.needsAudioMux ?: false,
            subtitleWorkflow = subWorkflow,
            subtitleDelivery = SubtitleDelivery.SEPARATE,
            selectedSubtitle = pickedSub,
            saveThumbnail = config.saveThumbnail,
        )
    }
}
