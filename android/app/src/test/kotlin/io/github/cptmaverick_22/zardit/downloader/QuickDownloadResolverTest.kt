package io.github.cptmaverick_22.zardit.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickDownloadResolverTest {

    private fun sampleVideoPreview(
        videoOptions: List<VideoOption> = listOf(
            VideoOption(1440, "1440p", "2K", "mp4", 120L, formatId = "271", needsAudioMux = true, directUrl = "https://example.com/1440.mp4"),
            VideoOption(1080, "1080p", "FHD", "mp4", 80L, formatId = "137", needsAudioMux = true, directUrl = "https://example.com/1080.mp4"),
            VideoOption(720, "720p", "HD", "mp4", 40L, formatId = "22", needsAudioMux = false, directUrl = "https://example.com/720.mp4"),
        ),
        subtitleTracks: List<SubtitleTrack> = emptyList(),
        imageUrls: List<String> = emptyList(),
        carouselItems: List<CarouselItem> = emptyList(),
        isPlaylist: Boolean = false,
        playlistEntries: List<PlaylistEntry> = emptyList(),
    ) = MediaPreview(
        mediaId = "vid1",
        url = "https://www.youtube.com/watch?v=abc12345678",
        title = "Sample Clip",
        author = "Creator",
        platform = "YouTube",
        durationText = "2:00",
        thumbnailUrl = "https://example.com/thumb.jpg",
        videoOptions = videoOptions,
        audioOptions = listOf(AudioOption("orig_m4a", "Original M4A", "Direct", null, isOriginal = true)),
        imageUrls = imageUrls,
        isPlaylist = isPlaylist,
        playlistEntries = playlistEntries,
        carouselItems = carouselItems,
        subtitleTracks = subtitleTracks,
    )

    @Test
    fun videoMode_picksExactOrLowerFallback_andRespectsSaveThumbnail() {
        val preview = sampleVideoPreview()
        val exact = QuickDownloadResolver.resolve(
            preview = preview,
            config = QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, videoHeight = 720, saveThumbnail = true),
            ffmpegAvailable = false,
        )
        assertNotNull(exact)
        assertEquals(DownloadMode.VIDEO, exact!!.mode)
        assertEquals(720, exact.videoHeight)
        assertEquals("22", exact.formatId)
        assertEquals("https://example.com/thumb.jpg", exact.thumbnailUrl)

        val fallback = QuickDownloadResolver.resolve(
            preview = preview,
            config = QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, videoHeight = 900, saveThumbnail = false),
            ffmpegAvailable = false,
        )
        assertNotNull(fallback)
        assertEquals(720, fallback!!.videoHeight)
        assertNull(fallback.thumbnailUrl)
        assertFalse(fallback.saveThumbnail)
    }

    @Test
    fun audioMode_fallsBackToOriginalM4aWhenFfmpegMissing() {
        val preview = sampleVideoPreview()
        val noFfmpeg = QuickDownloadResolver.resolve(
            preview = preview,
            config = QuickDownloadConfig(mode = QuickDownloadMode.AUDIO, audioId = "mp3_320"),
            ffmpegAvailable = false,
        )
        assertEquals("orig_m4a", noFfmpeg!!.audioId)
        assertEquals(DownloadMode.AUDIO, noFfmpeg.mode)

        val withFfmpeg = QuickDownloadResolver.resolve(
            preview = preview,
            config = QuickDownloadConfig(mode = QuickDownloadMode.AUDIO, audioId = "mp3_320"),
            ffmpegAvailable = true,
        )
        assertEquals("mp3_320", withFfmpeg!!.audioId)
    }

    @Test
    fun imageOnlyPost_autoFallsBackToImageMode() {
        val preview = sampleVideoPreview(
            videoOptions = emptyList(),
            imageUrls = listOf("https://example.com/p1.jpg", "https://example.com/p2.jpg"),
        )
        val resolved = QuickDownloadResolver.resolve(
            preview = preview,
            config = QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, imageFormat = ImageFormat.PNG),
            ffmpegAvailable = false,
        )
        assertNotNull(resolved)
        assertEquals(DownloadMode.IMAGE, resolved!!.mode)
        assertEquals(ImageFormat.PNG, resolved.imageFormat)
        assertEquals(2, resolved.batchUrls.size)
    }

    @Test
    fun playlistAndCarousel_downloadAllItemsAutomatically() {
        val playlist = sampleVideoPreview(
            isPlaylist = true,
            playlistEntries = listOf(
                PlaylistEntry(0, "p1", "One", "https://www.youtube.com/watch?v=11111111111", "1:00", "https://example.com/1.jpg"),
                PlaylistEntry(1, "p2", "Two", "https://www.youtube.com/watch?v=22222222222", "2:00", "https://example.com/2.jpg"),
                PlaylistEntry(2, "p3", "Three", "https://www.youtube.com/watch?v=33333333333", "3:00", "https://example.com/3.jpg"),
            ),
        )
        val plResolved = QuickDownloadResolver.resolve(
            playlist,
            QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, videoHeight = 1080),
            ffmpegAvailable = true,
        )
        assertEquals(3, plResolved!!.batchUrls.size)
        assertEquals(listOf("One", "Two", "Three"), plResolved.batchTitles)

        val carousel = sampleVideoPreview(
            carouselItems = listOf(
                CarouselItem(0, "c1", "Slide 1", isImage = true, url = "https://example.com/s1", thumbnailUrl = "https://example.com/t1.jpg", imageUrl = "https://example.com/s1.jpg"),
                CarouselItem(1, "c2", "Slide 2", isImage = false, url = "https://example.com/s2", thumbnailUrl = "https://example.com/t2.jpg", directVideoUrl = "https://example.com/s2.mp4"),
            ),
        )
        val carResolved = QuickDownloadResolver.resolve(
            carousel,
            QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, videoHeight = 1080),
            ffmpegAvailable = false,
        )
        assertEquals(DownloadMode.MIXED, carResolved!!.mode)
        assertEquals(2, carResolved.batchUrls.size)
        assertEquals(listOf("image", "video"), carResolved.batchKinds)
    }

    @Test
    fun subtitleToggle_prioritizesManualEnglishThenManualThenAutoEnglish() {
        val tracks = listOf(
            SubtitleTrack("es", "Spanish", isAuto = true, formatExt = "vtt"),
            SubtitleTrack("en", "English (Auto)", isAuto = true, formatExt = "vtt"),
            SubtitleTrack("fr", "French", isAuto = false, formatExt = "srt"),
            SubtitleTrack("en-US", "English (US)", isAuto = false, formatExt = "srt"),
        )
        val preview = sampleVideoPreview(subtitleTracks = tracks)

        val off = QuickDownloadResolver.resolve(
            preview,
            QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, includeSubtitles = false),
            ffmpegAvailable = false,
        )
        assertNull(off!!.selectedSubtitle)
        assertEquals(SubtitleWorkflowMode.VIDEO_ONLY, off.subtitleWorkflow)

        val on = QuickDownloadResolver.resolve(
            preview,
            QuickDownloadConfig(mode = QuickDownloadMode.VIDEO, includeSubtitles = true),
            ffmpegAvailable = false,
        )
        assertEquals("en-US", on!!.selectedSubtitle!!.lang)
        assertFalse(on.selectedSubtitle!!.isAuto)
        assertEquals(SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES, on.subtitleWorkflow)
        assertEquals(SubtitleDelivery.SEPARATE, on.subtitleDelivery)
        assertTrue(on.saveThumbnail)
    }
}
