package io.github.cptmaverick_22.zardit.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZarditParserTest {

    @Test
    fun isSafePublicUrl_blocksLocalPrivateAndCredentialUrls() {
        val blocked = listOf(
            "",
            "   ",
            "ftp://www.youtube.com/watch?v=123",
            "javascript:alert(1)",
            "http://127.0.0.1/",
            "http://127.0.0.1:8080/video.mp4",
            "http://localhost/",
            "https://localhost.localdomain/test",
            "http://192.168.1.1/",
            "http://10.0.0.5/media",
            "http://172.16.0.10/media",
            "http://169.254.169.254/latest/meta-data",
            "http://100.64.0.1/status",
            "http://[::1]/",
            "http://[fe80::1]/",
            "http://[fd00::1]/",
            "http://example.com@127.0.0.1/",
            "https://user:pass@youtube.com/watch?v=1",
            "http://printer.local/media",
            "http://intranet/",
        )
        for (url in blocked) {
            assertFalse("Expected URL to be blocked: $url", ZarditParser.isSafePublicUrl(url))
        }

        val allowed = listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ",
            "https://www.instagram.com/share/BAWRAVe3vK",
            "https://www.threads.net/@user/post/C8abc123",
            "https://8.8.8.8/public.mp4",
        )
        for (url in allowed) {
            assertTrue("Expected URL to be allowed: $url", ZarditParser.isSafePublicUrl(url))
        }
    }

    @Test
    fun canonicalizeMediaUrl_repairsDoubleEscapedInstagramImageUrls() {
        val escaped =
            "https:\\\\/\\\\/scontent.cdninstagram.com\\\\/v\\\\/t51.2885-15\\\\/photo.jpg?stp=dst-jpg_e35&amp;x=1"
        assertEquals(
            "https://scontent.cdninstagram.com/v/t51.2885-15/photo.jpg?stp=dst-jpg_e35&x=1",
            ZarditParser.canonicalizeMediaUrl(escaped),
        )
        assertTrue(ZarditParser.isSafePublicUrl(escaped))
        assertFalse(
            "Escaped private hosts must still be blocked",
            ZarditParser.isSafePublicUrl("https:\\\\/\\\\/127.0.0.1\\\\/private.jpg"),
        )
    }

    @Test
    fun extractInstagramCarouselImages_returnsEverySlideInOrder() {
        fun slide(n: Int): String = """
            {"image_versions2":{"candidates":[
              {"width":640,"height":800,"url":"https:\/\/scontent.cdninstagram.com\/small$n.jpg"},
              {"width":1080,"height":1350,"url":"https:\/\/scontent.cdninstagram.com\/slide$n.jpg?stp=dst-jpg_e35&amp;x=1"}
            ]}}
        """.trimIndent()

        val html = """
            <script>{"code":"ABC123","carousel_media":[${(1..4).joinToString(",") { slide(it) }}]}</script>
            <script>{"code":"OTHER","carousel_media":[${slide(9)}]}</script>
        """.trimIndent()

        val urls = ZarditParser.extractInstagramCarouselImages(html, "ABC123")

        assertEquals(4, urls.size)
        assertEquals(
            listOf(1, 2, 3, 4).map { "https://scontent.cdninstagram.com/slide$it.jpg?stp=dst-jpg_e35&x=1" },
            urls,
        )
    }

    @Test
    fun parseDashManifest_prefersBestCodecAndComputesTotalSize() {
        val mpd = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011"><Period>
              <AdaptationSet contentType="video">
                <Representation id="v1080_vp9" mimeType="video/mp4" codecs="vp09.00.40.08"
                    width="1080" height="1920" bandwidth="2200000" FBContentLength="3000000">
                  <BaseURL>https://cdn.example.com/1080_vp9.mp4</BaseURL>
                </Representation>
                <Representation id="v1080_h264" mimeType="video/mp4" codecs="avc1.64002a"
                    width="1080" height="1920" bandwidth="2500000" FBContentLength="3200000">
                  <BaseURL>https://cdn.example.com/1080_h264.mp4</BaseURL>
                </Representation>
                <Representation id="v720" mimeType="video/mp4" codecs="avc1.4d401f"
                    width="720" height="1280" bandwidth="1200000" FBContentLength="1500000">
                  <BaseURL>https://cdn.example.com/720.mp4</BaseURL>
                </Representation>
                <Representation id="v_local" mimeType="video/mp4" codecs="avc1.4d401f"
                    width="1440" height="2560" bandwidth="5000000">
                  <BaseURL>http://127.0.0.1/ssrf.mp4</BaseURL>
                </Representation>
              </AdaptationSet>
              <AdaptationSet contentType="audio">
                <Representation id="a1" mimeType="audio/mp4" codecs="mp4a.40.5"
                    bandwidth="64000" FBContentLength="200000">
                  <BaseURL>https://cdn.example.com/audio.m4a</BaseURL>
                </Representation>
              </AdaptationSet>
            </Period></MPD>
        """.trimIndent()

        val parsed = ZarditParser.parseDashManifest(mpd)
        assertNotNull(parsed)
        assertEquals(listOf(1080, 720), parsed!!.videoOptions.map { it.height })
        assertEquals("https://cdn.example.com/1080_h264.mp4", parsed.videoOptions[0].directUrl)
        assertEquals(3_400_000L, parsed.videoOptions[0].approxSizeBytes)
        assertEquals("https://cdn.example.com/audio.m4a", parsed.audioUrl)
        assertTrue(parsed.videoOptions[0].needsAudioMux)
    }

    @Test
    fun classifyVideoTier_handlesPortraitAndUltrawide() {
        val buckets = listOf(2160, 1440, 1080, 720, 480, 360)
        assertEquals(1080, ZarditParser.classifyVideoTier(1080, 1920, "", buckets))
        assertEquals(1080, ZarditParser.classifyVideoTier(1920, 866, "", buckets))
        assertEquals(1440, ZarditParser.classifyVideoTier(2560, 1156, "", buckets))
        assertEquals(720, ZarditParser.classifyVideoTier(0, 0, "720p", buckets))
        assertNull(ZarditParser.classifyVideoTier(10, 10, "", buckets))
    }

    @Test
    fun matchesExistingDownloadName_deduplicatesShareTokensAndShortcodes() {
        val shareFile = "Video by alice [720p] [DNRGa-5S8p7c933kqqQH1UK0cmn2PQCh3NlFSk0].mp4"
        assertTrue(ZarditParser.matchesExistingDownloadName(shareFile, "DNRGa-5S8p7", "720p", "mp4"))
        assertTrue(
            ZarditParser.matchesExistingDownloadName(
                "Clip [1080p] [DNRGa-5S8p7].mp4",
                "DNRGa-5S8p7c933kqqQH1UK0cmn2PQCh3NlFSk0",
                "1080p",
                "mp4",
            ),
        )
        assertFalse(ZarditParser.matchesExistingDownloadName(shareFile, "DNRGa-5S8p7", "1080p", "mp4"))
        assertFalse(ZarditParser.matchesExistingDownloadName(shareFile, "DNRGa-5S8p7", "720p", "m4a"))
    }

    @Test
    fun cleanInstagramTitleAndSanitizeTitle_stripBoilerplateAndUnsafeChars() {
        val cleaned = ZarditParser.cleanInstagramTitle(
            "42 likes - alice on Aug 6: \"Code. Compile.\n\n#coding #viral #reels\"",
            username = "alice",
            mediaId = "ABC123",
        )
        assertEquals("Code. Compile", cleaned)
        assertEquals("Part 1 - Live", ZarditParser.sanitizeTitle("Part 1: *Live* #tag", "fallback"))
        assertEquals("fallback", ZarditParser.sanitizeTitle("///???", "fallback"))
    }

    @Test
    fun parseRangeSelection_handlesRangesClampingAndBlanks() {
        assertEquals(setOf(1, 2, 3, 4, 5), ZarditParser.parseRangeSelection("", 5))
        assertEquals(setOf(1, 2, 3, 5), ZarditParser.parseRangeSelection("1-3, 5", 8))
        assertEquals(setOf(3, 4, 5), ZarditParser.parseRangeSelection("5-3", 6))
        assertEquals(emptySet<Int>(), ZarditParser.parseRangeSelection("abc, 99", 5))
    }

    @Test
    fun extractMinimalInstagramCookies_keepsOnlyRequiredSessionFields() {
        val header = "mid=abc; sessionid=secret_sess; csrftoken=tok_1; ds_user_id=99; ig_did=dev1; noise=skip"
        val map = ZarditParser.extractMinimalInstagramCookies(header)
        assertEquals(
            mapOf(
                "mid" to "abc",
                "sessionid" to "secret_sess",
                "csrftoken" to "tok_1",
                "ds_user_id" to "99",
                "ig_did" to "dev1",
            ),
            map,
        )
        assertTrue(ZarditParser.extractMinimalInstagramCookies("csrftoken=only_csrf").isEmpty())
    }

    @Test
    fun extractThreadsPostUrl_decodesCrawlerOgUrlAndKeepsDirectPosts() {
        val shareHtml = """
            <html><head>
              <meta property="og:url" content="https://www.threads.com/&#064;trendingnewsonly/post/DgZdLj-EiF6" />
            </head></html>
        """.trimIndent()
        assertEquals(
            "https://www.threads.com/@trendingnewsonly/post/DgZdLj-EiF6",
            ZarditParser.extractThreadsPostUrl(shareHtml, "https://www.threads.com/share/RDcdjuvOs"),
        )
        assertEquals(
            "https://www.threads.net/@user/post/ABC_123",
            ZarditParser.extractThreadsPostUrl("", "https://www.threads.net/@user/post/ABC_123?xmt=1"),
        )
        assertNull(ZarditParser.extractThreadsPostUrl("<html></html>", "https://www.threads.com/share/NoCode"))
    }

    @Test
    fun extractThreadsEmbedMedia_findsVideoAndPostImageButSkipsAvatar() {
        val embed = """
            <div class="AvatarContainer"><img class="img"
              src="https://scontent.cdninstagram.com/avatar.jpg?stp=dst-jpg_s150x150"
              alt="trendingnewsonly" height="36" width="36" /></div>
            <img class="img" src="https://scontent.cdninstagram.com/post.jpg?stp=dst-jpg&amp;x=1"
              height="300" draggable="false" alt="" />
            <video controls="1"><source src="https://instagram.fccu2-4.fna.fbcdn.net/v/clip.mp4?_nc_cat=107&amp;oh=1" /></video>
            <video controls="1"><source src="https://instagram.fccu2-4.fna.fbcdn.net/v/clip.mp4?_nc_cat=107&amp;oh=1" /></video>
        """.trimIndent()

        val media = ZarditParser.extractThreadsEmbedMedia(embed)

        assertEquals(listOf("https://instagram.fccu2-4.fna.fbcdn.net/v/clip.mp4?_nc_cat=107&oh=1"), media.videoUrls)
        assertEquals(listOf("https://scontent.cdninstagram.com/post.jpg?stp=dst-jpg&x=1"), media.imageUrls)
    }

    @Test
    fun isBrandLogoOrLoginPage_rejectsPlatformIconsAndLoginShells() {
        assertTrue(
            ZarditParser.isBrandLogoOrLoginPage(
                "Instagram",
                "https://static.cdninstagram.com/rsrc.php/v4/yI/r/VsNE-OHk_8a.png",
            ),
        )
        assertTrue(ZarditParser.isBrandLogoOrLoginPage("Log in • Instagram", "https://example.com/pic.jpg"))
        assertFalse(ZarditParser.isBrandLogoOrLoginPage("Cool Sunset Reel", "https://scontent.cdninstagram.com/v/t51.2885-15/real.jpg"))
    }

    @Test
    fun extractMinimalFacebookCookies_andParseFacebookHtml_handlePhotosAndReels() {
        val fbMap = ZarditParser.extractMinimalFacebookCookies("c_user=12345; xs=secret_xs; datr=d1; noise=x")
        assertEquals(mapOf("c_user" to "12345", "xs" to "secret_xs", "datr" to "d1"), fbMap)
        assertTrue(ZarditParser.extractMinimalFacebookCookies("c_user=12345; datr=only").isEmpty())

        val fbPhotoHtml = """
            <html><head><title>Mountain Sunset</title></head><body>
            {"profile_picture":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-1\/av.jpg"}}
            {"image":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t51.82787-15\/929416835_n.webp?oh=1"}}
            </body></html>
        """.trimIndent()
        val parsedPhoto = ZarditParser.parseFacebookHtml(
            fbPhotoHtml,
            "https://www.facebook.com/photo/?fbid=2986017488440647",
        )
        assertNotNull(parsedPhoto)
        assertEquals(1, parsedPhoto!!.imageUrls.size)
        assertTrue(parsedPhoto.imageUrls[0].contains("929416835_n.webp"))

        val fbReelHtml = """
            <html><head><meta property="og:title" content="Private Reel"></head><body>
            {"browser_native_hd_url":"https:\/\/video.xx.fbcdn.net\/hd.mp4?oh=1",
             "browser_native_sd_url":"https:\/\/video.xx.fbcdn.net\/sd.mp4?oh=2"}
            </body></html>
        """.trimIndent()
        val parsedReel = ZarditParser.parseFacebookHtml(fbReelHtml, "https://www.facebook.com/reel/987654")
        assertNotNull(parsedReel)
        assertEquals(listOf(720, 480), parsedReel!!.videoOptions.map { it.height })
        assertEquals("https://video.xx.fbcdn.net/hd.mp4?oh=1", parsedReel.directVideoUrl)
    }

    @Test
    fun parseRangeSelection_supportsOpenEndedRanges() {
        assertEquals(setOf(1, 2, 3, 4), ZarditParser.parseRangeSelection("-4", 10))
        assertEquals(setOf(7, 8, 9, 10), ZarditParser.parseRangeSelection("7-", 10))
        assertEquals(setOf(1, 2, 7, 8, 9, 10), ZarditParser.parseRangeSelection("-2, 7-", 10))
    }

    @Test
    fun extractOgMeta_andIsCroppedMediaUrl_parseTagsAndFilterCrops() {
        val html = """
            <html><head>
            <meta content="Sunset &amp; Waves" property="og:title" />
            <meta property="og:image" content="https://cdn.example.com/a.jpg?x=1&amp;y=2" />
            </head></html>
        """.trimIndent()
        val meta = ZarditParser.extractOgMeta(html)
        assertEquals("Sunset & Waves", meta["og:title"])
        assertEquals("https://cdn.example.com/a.jpg?x=1&y=2", meta["og:image"])
        assertTrue(ZarditParser.isCroppedMediaUrl("https://scontent.xx.fbcdn.net/v/p100x100/av.jpg"))
        assertTrue(ZarditParser.isCroppedMediaUrl("https://scontent.xx.fbcdn.net/v/a.jpg?stp=dst-jpg_e35_s150x150"))
        assertFalse(ZarditParser.isCroppedMediaUrl("https://scontent.xx.fbcdn.net/v/t51.2885-15/full.jpg"))
    }

    @Test
    fun matchesExistingDownloadName_doesNotConfuseCarouselSlides() {
        val slide1 = "Post by mosalah [orig] [DgaKyMxDofb_1].jpg"
        assertTrue(ZarditParser.matchesExistingDownloadName(slide1, "DgaKyMxDofb_1", "orig", "jpg"))
        assertFalse(ZarditParser.matchesExistingDownloadName(slide1, "DgaKyMxDofb_2", "orig", "jpg"))
        assertFalse(ZarditParser.matchesExistingDownloadName(slide1, "DgaKyMxDofb_6", "orig", "jpg"))
        assertFalse(ZarditParser.matchesExistingDownloadName(slide1, "DgaKyMxDofb", "orig", "jpg"))
    }

    @Test
    fun extractInstagramCarouselSlides_preservesMixedImagesAndVideosInOrder() {
        val html = """
            <script>{"code":"MIXED123","carousel_media":[
              {"image_versions2":{"candidates":[{"width":1080,"height":1350,"url":"https:\/\/scontent.cdninstagram.com\/p1.jpg"}]}},
              {"image_versions2":{"candidates":[{"width":1080,"height":1350,"url":"https:\/\/scontent.cdninstagram.com\/v2_poster.jpg"}]},
               "video_versions":[{"url":"https:\/\/scontent.cdninstagram.com\/v2.mp4","width":1080,"height":1350}]},
              {"image_versions2":{"candidates":[{"width":1080,"height":1350,"url":"https:\/\/scontent.cdninstagram.com\/p3.jpg"}]}}
            ]}</script>
        """.trimIndent()
        val slides = ZarditParser.extractInstagramCarouselSlides(html, "MIXED123")
        assertEquals(3, slides.size)
        assertFalse(slides[0].isVideo)
        assertEquals("https://scontent.cdninstagram.com/p1.jpg", slides[0].imageUrl)
        assertTrue(slides[1].isVideo)
        assertEquals("https://scontent.cdninstagram.com/v2.mp4", slides[1].videoUrl)
        assertEquals("https://scontent.cdninstagram.com/v2_poster.jpg", slides[1].imageUrl)
        assertFalse(slides[2].isVideo)
        assertEquals("https://scontent.cdninstagram.com/p3.jpg", slides[2].imageUrl)
    }

    @Test
    fun extractThreadsEmbedSlides_preservesMixedVideoAndPhotoOrder() {
        val embed = """
            <div class="AvatarContainer"><img src="https://scontent.cdninstagram.com/av.jpg" width="36" height="36" /></div>
            <div class="MediaScrollImageContainer"><video><source src="https://instagram.fna.fbcdn.net/v1.mp4" /></video></div>
            <div class="MediaScrollImageContainer"><img src="https://scontent.cdninstagram.com/p2.jpg" height="300" /></div>
            <div class="MediaScrollImageContainer"><video><source src="https://instagram.fna.fbcdn.net/v3.mp4" /></video></div>
        """.trimIndent()
        val slides = ZarditParser.extractThreadsEmbedSlides(embed)
        assertEquals(3, slides.size)
        assertEquals(true to "https://instagram.fna.fbcdn.net/v1.mp4", slides[0].isVideo to slides[0].url)
        assertEquals(false to "https://scontent.cdninstagram.com/p2.jpg", slides[1].isVideo to slides[1].url)
        assertEquals(true to "https://instagram.fna.fbcdn.net/v3.mp4", slides[2].isVideo to slides[2].url)
    }

    @Test
    fun extractSubtitleTracks_excludesTranslatedFiltersUnsafeUrlsAndSorts() {
        val manual = mapOf(
            "es" to listOf(RawSubtitleFormat("vtt", "https://subs.example.com/es.vtt", "Spanish")),
            "en" to listOf(
                RawSubtitleFormat("ttml", "https://subs.example.com/en.ttml", "English"),
                RawSubtitleFormat("srt", "https://subs.example.com/en.srt", "English"),
            ),
            "zh" to listOf(
                RawSubtitleFormat("vtt", "https://manifest.googlevideo.com/api/manifest/hls_timedtext_playlist/zh", null, "m3u8_native"),
            ),
            "live_chat" to listOf(RawSubtitleFormat("json", "https://subs.example.com/chat.json", "Live chat")),
        )
        val auto = mapOf(
            "en" to listOf(RawSubtitleFormat("vtt", "https://subs.example.com/en_auto.vtt", "English (auto)")),
            "bn" to listOf(
                RawSubtitleFormat(
                    "srt",
                    "https://www.youtube.com/api/timedtext?v=abc&lang=en&kind=asr&tlang=bn&fmt=srt",
                    "Bangla",
                )
            ),
            "es" to listOf(
                RawSubtitleFormat("vtt", "https://manifest.googlevideo.com/api/manifest/hls_timedtext_playlist/es", null, "m3u8_native"),
                RawSubtitleFormat("srt", "https://www.youtube.com/api/timedtext?v=abc&lang=en&kind=asr&tlang=es&fmt=srt", "Spanish"),
            ),
            "zh" to listOf(
                RawSubtitleFormat("vtt", "https://manifest.googlevideo.com/api/manifest/hls_timedtext_playlist/zh", null, "m3u8_native"),
            ),
            "hi" to listOf(
                RawSubtitleFormat("srt", "https://www.youtube.com/api/timedtext?v=abc&lang=en&kind=asr&tlang=hi&fmt=srt", "Hindi"),
                RawSubtitleFormat("srt", "https://www.youtube.com/api/timedtext?v=abc&lang=hi&kind=asr&fmt=srt", "Hindi"),
            ),
            "fr" to listOf(RawSubtitleFormat("vtt", "http://127.0.0.1/fr.vtt", "French")),
            "ja-orig" to listOf(RawSubtitleFormat("vtt", "https://subs.example.com/ja.vtt", null)),
            "zz" to listOf(RawSubtitleFormat("json3", "https://subs.example.com/zz.json3", "Bad")),
        )

        val tracks = ZarditParser.extractSubtitleTracks(manual, auto)
        assertEquals(listOf("en", "zh", "es", "ja-orig", "en", "fr", "hi"), tracks.map { it.lang })
        assertFalse(tracks[0].isAuto)
        assertEquals("srt", tracks[0].formatExt)
        assertEquals("https://subs.example.com/en.srt", tracks[0].url)
        // HLS-only manual track clears directUrl so yt-dlp fallback handles playlist manifest
        assertNull(tracks[1].url)
        assertTrue(tracks[3].isAuto)
        assertEquals("Japanese (ja-orig)", tracks[3].label)
        assertTrue(tracks[4].isAuto)
        assertEquals("https://subs.example.com/en_auto.vtt", tracks[4].url)
        assertNull(tracks[5].url)
        // Mixed direct + tlang= auto track selects the direct non-tlang= URL
        assertEquals("https://www.youtube.com/api/timedtext?v=abc&lang=hi&kind=asr&fmt=srt", tracks[6].url)
        assertEquals("3 manual · 4 auto", ZarditParser.subtitleAvailabilitySummary(tracks))
        assertEquals("No subtitles", ZarditParser.subtitleAvailabilitySummary(emptyList()))
    }

    @Test
    fun subtitleSelectionAndFilteringHelpers_behaveConsistently() {
        val tracks = listOf(
            SubtitleTrack(lang = "en", label = "English", isAuto = false, formatExt = "srt"),
            SubtitleTrack(lang = "en", label = "English", isAuto = true, formatExt = "vtt"),
            SubtitleTrack(lang = "hi-orig", label = "Hindi (Original)", isAuto = true, formatExt = "srt"),
        )
        assertEquals(tracks[0], ZarditParser.findSubtitleTrack(tracks, "en", false))
        assertEquals(tracks[1], ZarditParser.findSubtitleTrack(tracks, "en", true))
        assertNull(ZarditParser.findSubtitleTrack(tracks, "hi-orig", false))
        assertEquals("English (en)", ZarditParser.formatSubtitleTrackTitle(tracks[0]))
        assertEquals("Hindi (Original) (hi-orig)", ZarditParser.formatSubtitleTrackTitle(tracks[2]))
        assertEquals(listOf(tracks[2]), ZarditParser.filterSubtitleTracks(tracks, "hindi"))
        assertEquals(listOf(tracks[1], tracks[2]), ZarditParser.filterSubtitleTracks(tracks, "auto"))
        assertEquals(tracks, ZarditParser.filterSubtitleTracks(tracks, "   "))
    }

    @Test
    fun matchesExistingSubtitleName_matchesVideoStemAndLang() {
        val mediaName = "My Video [1080p] [abc123].mp4"
        assertTrue(ZarditParser.matchesExistingSubtitleName("My Video [1080p] [abc123].en.srt", mediaName, "en"))
        assertTrue(ZarditParser.matchesExistingSubtitleName("My Video [1080p] [abc123].en-US.vtt", mediaName, "en-US"))
        assertFalse(ZarditParser.matchesExistingSubtitleName("My Video [1080p] [abc123].en.auto.srt", mediaName, "en"))
        assertTrue(ZarditParser.matchesExistingSubtitleName("My Video [1080p] [abc123].en.auto.srt", mediaName, "en", autoSuffix = true))
        assertFalse(ZarditParser.matchesExistingSubtitleName("My Video [1080p] [abc123].es.srt", mediaName, "en"))
        assertFalse(ZarditParser.matchesExistingSubtitleName("My Video [1080p] [abc123].en.mp4", mediaName, "en"))
    }

    @Test
    fun convertVttToSrt_iso639AndSelectionSummary_behaveConsistently() {
        val vtt = "\uFEFFWEBVTT\nKind: captions\n\n00:01.500 --> 00:03.250 align:start\nHi <c>there</c>\n"
        assertEquals("1\n00:00:01,500 --> 00:00:03,250\nHi there\n", ZarditParser.convertVttToSrt(vtt))
        assertEquals("eng", ZarditParser.iso639_2Code("en-US"))
        assertEquals("hin", ZarditParser.iso639_2Code("hi-orig"))
        assertEquals("zho", ZarditParser.iso639_2Code("zh-Hans"))
        assertEquals("und", ZarditParser.iso639_2Code(""))
        assertEquals(
            "My Video [id].en.auto.srt",
            ZarditParser.subtitleSidecarFileName("My Video [id]", "en", "srt", autoSuffix = true),
        )
        val tracks = listOf(
            SubtitleTrack(lang = "en", label = "English", isAuto = false, formatExt = "srt"),
            SubtitleTrack(lang = "en", label = "English", isAuto = true, formatExt = "vtt"),
        )
        val summary = ZarditParser.subtitleSelectionSummary(
            tracks,
            setOf(SubtitleSelection("en", false), SubtitleSelection("en", true)),
        )
        assertEquals("2 subtitles (en Manual, en Auto)", summary)
    }

    @Test
    fun friendlySubtitleError_mapsRateLimitAndAccessErrors() {
        assertTrue("429" in ZarditParser.friendlySubtitleError("HTTP 429 downloading media."))
        assertTrue("403" in ZarditParser.friendlySubtitleError("HTTP Error 403 Forbidden"))
        assertTrue("Timed out" in ZarditParser.friendlySubtitleError("Socket timed out"))
        assertEquals("Could not download subtitles.", ZarditParser.friendlySubtitleError("   "))
    }

    @Test
    fun parseClipTimestamp_andValidateClipRange_handleValidMalformedAndDurationBounds() {
        assertNull(ZarditParser.parseClipTimestamp(null))
        assertNull(ZarditParser.parseClipTimestamp(""))
        assertNull(ZarditParser.parseClipTimestamp("   "))
        assertEquals(0, ZarditParser.parseClipTimestamp("00:00"))
        assertEquals(5, ZarditParser.parseClipTimestamp("0:05"))
        assertEquals(90, ZarditParser.parseClipTimestamp("01:30"))
        assertEquals(4500, ZarditParser.parseClipTimestamp("75:00"))
        assertEquals(3723, ZarditParser.parseClipTimestamp("01:02:03"))
        assertEquals("01:30", ZarditParser.formatClipTimestamp(90))
        assertEquals("01:02:03", ZarditParser.formatClipTimestamp(3723))
        assertEquals("00m10s-01m30s", ZarditParser.formatClipFileTag(10, 90))

        val malformed = listOf("-00:10", "00:-10", "+00:10", "00:60", "01:60:00", "1:5", "1:2:3", "90", "00:10.5", "ab:cd")
        malformed.forEach { bad ->
            var threw = false
            try {
                ZarditParser.parseClipTimestamp(bad)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected failure for '$bad'", threw)
        }

        // Empty range preserves full download
        val full = ZarditParser.validateClipRange("", "", 120)
        assertNull(full.range)
        assertNull(full.error)

        // Partial range rejected
        assertNotNull(ZarditParser.validateClipRange("00:10", "", 120).error)
        assertNotNull(ZarditParser.validateClipRange("", "00:30", 120).error)

        // End <= start rejected
        assertNotNull(ZarditParser.validateClipRange("00:30", "00:30", 120).error)
        assertNotNull(ZarditParser.validateClipRange("00:40", "00:10", 120).error)

        // Duration boundaries
        val exact = ZarditParser.validateClipRange("00:00", "02:00", 120)
        assertNull(exact.error)
        assertEquals(120, exact.range?.durationSeconds)
        assertNotNull(ZarditParser.validateClipRange("02:00", "02:05", 120).error)
        assertNotNull(ZarditParser.validateClipRange("01:00", "02:01", 120).error)

        // Unknown/missing duration allows valid range safely
        listOf(null, 0, -1).forEach { unknown ->
            val ok = ZarditParser.validateClipRange("00:10", "01:30", unknown)
            assertNull(ok.error)
            assertEquals(80, ok.range?.durationSeconds)
        }
    }

    @Test
    fun matchesExistingDownloadName_isolatesClipAndFullDownloads_andTrimSrtShiftsCues() {
        val fullName = "My Video [720p] [abc123].mp4"
        val clipName = "My Video [720p 00m10s-00m30s] [abc123].mp4"
        assertTrue(ZarditParser.matchesExistingDownloadName(fullName, "abc123", "720p", "mp4"))
        assertFalse(ZarditParser.matchesExistingDownloadName(clipName, "abc123", "720p", "mp4"))
        assertFalse(ZarditParser.matchesExistingDownloadName(fullName, "abc123", "720p 00m10s-00m30s", "mp4"))
        assertTrue(ZarditParser.matchesExistingDownloadName(clipName, "abc123", "720p 00m10s-00m30s", "mp4"))

        val srt = "1\n00:00:02,000 --> 00:00:04,000\nSkip\n\n2\n00:00:08,000 --> 00:00:12,500\nKeep\n"
        assertEquals(
            "1\n00:00:00,000 --> 00:00:02,500\nKeep\n",
            ZarditParser.trimSrtToRange(srt, 10, 20),
        )
    }

    @Test
    fun selectionUrlKey_rangeSync_andSavedSelectionCodecAndRestore_behaveConsistently() {
        val plA = "https://www.youtube.com/playlist?list=PL999&si=track"
        val plB = "https://m.youtube.com/watch?v=x1&list=PL999&index=2&feature=share"
        assertEquals("https://youtube.com/playlist?list=PL999", ZarditParser.canonicalSelectionUrl(plA, isPlaylist = true))
        assertEquals(ZarditParser.selectionUrlKey(plA, isPlaylist = true), ZarditParser.selectionUrlKey(plB, isPlaylist = true))
        val key = ZarditParser.selectionUrlKey(plA, isPlaylist = true)
        assertEquals(32, key.length)
        assertFalse(key.contains("PL999"))

        assertEquals(
            ZarditParser.selectionUrlKey("http://www.threads.net/@u/post/C1/?xmt=1"),
            ZarditParser.selectionUrlKey("https://threads.com/@u/post/C1"),
        )
        assertEquals("", ZarditParser.selectionUrlKey("http://127.0.0.1/pl"))

        // Range formatting & strict parsing parity
        assertEquals("1-3, 5", ZarditParser.formatRangeSelection(setOf(1, 2, 3, 5), 6))
        assertEquals("", ZarditParser.formatRangeSelection(setOf(1, 2, 3), 3))
        assertEquals(setOf(1, 2, 3, 5), ZarditParser.parseStrictRangeSelection("1-3, 5", 6))
        assertEquals(setOf(5, 6), ZarditParser.parseStrictRangeSelection("5-99", 6))
        assertNull(ZarditParser.parseStrictRangeSelection("abc", 6))
        assertNull(ZarditParser.parseStrictRangeSelection("7-9", 6))
        assertNull(ZarditParser.parseStrictRangeSelection("5-2", 6))

        // Codec round-trip & 50-entry LRU cap
        val entries = linkedMapOf<String, SavedSelectionEntry>()
        for (i in 1..55) {
            entries["key_$i"] = SavedSelectionEntry(
                kind = "playlist",
                range = "1, 3",
                indices = listOf(1, 3),
                itemIds = listOf("id\t$i", "id,$i"),
                total = 5,
                updatedAtSec = i.toLong(),
            )
        }
        val encoded = ZarditParser.encodeSavedSelections(entries)
        val decoded = ZarditParser.decodeSavedSelections(encoded)
        assertEquals(50, decoded.size)
        assertNull(decoded["key_1"])
        assertEquals(listOf("id\t55", "id,55"), decoded["key_55"]?.itemIds)

        // Safe restoration: ID shift, zero-match abort, open-ended range, ID-less guard
        val saved = SavedSelectionEntry(
            kind = "playlist",
            range = "1, 3",
            indices = listOf(1, 3),
            itemIds = listOf("v1", "v3"),
            total = 4,
            updatedAtSec = 100L,
        )
        val shifted = ZarditParser.resolveRestoredSelection(
            saved = saved,
            total = 5,
            entryIds = listOf("v0", "v1", "v2", "v3", "v4"),
            expectedKind = "playlist",
        )
        assertEquals(RestoredSelectionResult(listOf(2, 4), "2, 4"), shifted)

        assertNull(
            ZarditParser.resolveRestoredSelection(
                saved = saved,
                total = 3,
                entryIds = listOf("x1", "x2", "x3"),
                expectedKind = "playlist",
            ),
        )

        val openSaved = saved.copy(range = "4-", indices = listOf(4, 5), itemIds = listOf("v4", "v5"), total = 5)
        assertEquals(
            RestoredSelectionResult(listOf(4, 5, 6, 7), "4-"),
            ZarditParser.resolveRestoredSelection(
                saved = openSaved,
                total = 7,
                entryIds = listOf("v1", "v2", "v3", "v4", "v5", "v6", "v7"),
                expectedKind = "playlist",
            ),
        )

        val carouselSaved = SavedSelectionEntry("carousel", "1, 3", listOf(1, 3), emptyList(), total = 4, updatedAtSec = 100L)
        assertEquals(
            RestoredSelectionResult(listOf(1, 3), "1, 3"),
            ZarditParser.resolveRestoredSelection(carouselSaved, total = 4, entryIds = emptyList(), expectedKind = "carousel"),
        )
        assertNull(ZarditParser.resolveRestoredSelection(carouselSaved, total = 5, entryIds = emptyList(), expectedKind = "carousel"))
        assertNull(ZarditParser.resolveRestoredSelection(carouselSaved, total = 4, entryIds = emptyList(), expectedKind = "playlist"))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun sharedParserFixtures_matchPythonRulesExactly() {
        val data = SharedFixtureLoader.loadSharedParserFixture()

        val sanitizeCases = data["sanitize_title"] as List<Map<String, Any?>>
        for (case in sanitizeCases) {
            val expected = (case["expected_kotlin_safe_chars"] ?: case["expected_common"]) as String
            val fallback = (case["fallback"] as? String) ?: "Zardit"
            assertEquals(expected, ZarditParser.sanitizeTitle(case["raw"] as String, fallback))
        }

        val dupCases = data["duplicate_matching"] as List<Map<String, Any?>>
        for (case in dupCases) {
            assertEquals(
                case["expected"] as Boolean,
                ZarditParser.matchesExistingDownloadName(
                    fileName = case["file_name"] as String,
                    mediaId = case["media_id"] as String,
                    qualityTag = case["quality_tag"] as String,
                    extension = case["ext"] as String,
                ),
            )
        }

        fun toSubMap(raw: Map<String, Any?>): Map<String, List<RawSubtitleFormat>> =
            raw.mapValues { (_, v) ->
                (v as List<Map<String, Any?>>).map { fmt ->
                    RawSubtitleFormat(
                        ext = fmt["ext"] as String,
                        url = fmt["url"] as? String,
                        protocol = fmt["protocol"] as? String,
                    )
                }
            }

        val subCases = data["subtitle_filtering"] as List<Map<String, Any?>>
        for (case in subCases) {
            val tracks = ZarditParser.extractSubtitleTracks(
                manualSubs = toSubMap(case["subtitles"] as Map<String, Any?>),
                autoCaptions = toSubMap(case["automatic_captions"] as Map<String, Any?>),
            )
            val got = tracks.map { mapOf("lang" to it.lang, "is_auto" to it.isAuto) }
            assertEquals(case["expected"], got)
        }

        val keyCases = data["selection_url_keys"] as List<Map<String, Any?>>
        for (case in keyCases) {
            val url = case["url"] as String
            val isPlaylist = case["is_playlist"] as Boolean
            assertEquals(case["expected_canonical"] as String, ZarditParser.canonicalSelectionUrl(url, isPlaylist))
            assertEquals(case["expected_key"] as String, ZarditParser.selectionUrlKey(url, isPlaylist))
        }

        val clipCases = data["clip_ranges"] as List<Map<String, Any?>>
        for (case in clipCases) {
            val res = ZarditParser.validateClipRange(
                case["start"] as String,
                case["end"] as String,
                (case["duration"] as? Number)?.toInt(),
            )
            if (case["ok"] as Boolean) {
                assertNull(res.error)
                if (case["is_empty"] as? Boolean == true) {
                    assertNull(res.range)
                } else {
                    assertNotNull(res.range)
                    assertEquals((case["start_seconds"] as Number).toInt(), res.range?.startSeconds)
                    assertEquals((case["end_seconds"] as Number).toInt(), res.range?.endSeconds)
                    assertEquals(case["file_tag"] as String, res.range?.fileTag)
                }
            } else {
                assertNotNull(res.error)
                assertNull(res.range)
            }
        }

        val srtCases = data["srt_trimming"] as List<Map<String, Any?>>
        for (case in srtCases) {
            assertEquals(
                case["expected"] as String,
                ZarditParser.trimSrtToRange(
                    case["srt"] as String,
                    (case["start_seconds"] as Number).toInt(),
                    (case["end_seconds"] as Number).toInt(),
                ),
            )
        }
    }

    @Test
    fun clipboardHelpers_andFormatClipTimestamp_workSafely() {
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ" to "YouTube",
            ZarditParser.detectKnownPlatformClipboardUrl("Check https://youtu.be/dQw4w9WgXcQ!"),
        )
        assertEquals(
            "https://www.instagram.com/reel/ABC123/" to "Instagram",
            ZarditParser.detectKnownPlatformClipboardUrl("https://www.instagram.com/reel/ABC123/"),
        )
        assertNull(ZarditParser.detectKnownPlatformClipboardUrl("https://example.com/page"))
        assertNull(ZarditParser.detectKnownPlatformClipboardUrl("http://127.0.0.1/watch?v=secret"))
        assertNull(ZarditParser.extractFirstHttpUrl("http://192.168.1.10/video.mp4"))

        for (sec in listOf(0, 5, 65, 3599, 3661)) {
            val formatted = ZarditParser.formatClipTimestamp(sec)
            assertEquals(sec, ZarditParser.parseClipTimestamp(formatted))
        }
    }

    @Test
    fun computeChunkRanges_coversFullFileEvenlyWithoutGaps() {
        assertEquals(emptyList<Pair<Long, Long>>(), MediaTransfer.computeChunkRanges(0L, 3))
        assertEquals(emptyList<Pair<Long, Long>>(), MediaTransfer.computeChunkRanges(-5L, 3))

        val exact = MediaTransfer.computeChunkRanges(9_000L, 3)
        assertEquals(listOf(0L to 2_999L, 3_000L to 5_999L, 6_000L to 8_999L), exact)

        val uneven = MediaTransfer.computeChunkRanges(10L, 3)
        assertEquals(listOf(0L to 2L, 3L to 5L, 6L to 9L), uneven)

        val tiny = MediaTransfer.computeChunkRanges(2L, 5)
        assertEquals(listOf(0L to 0L, 1L to 1L), tiny)

        val single = MediaTransfer.computeChunkRanges(1_024L, 1)
        assertEquals(listOf(0L to 1_023L), single)
    }

    @Test
    fun cookieDomainAndRedirectHeaderGuards_preventLookalikeAndDowngradeLeaks() {
        assertTrue(ZarditParser.isAllowedCookieDomain("https://www.instagram.com/reel/abc/", "instagram.com"))
        assertTrue(ZarditParser.isAllowedCookieDomain("https://instagram.com/p/xyz/", "instagram.com"))
        assertFalse(ZarditParser.isAllowedCookieDomain("https://evilinstagram.com/reel/abc/", "instagram.com"))
        assertFalse(ZarditParser.isAllowedCookieDomain("https://instagram.com.evil.com/reel/abc/", "instagram.com"))
        assertFalse(ZarditParser.isAllowedCookieDomain("http://www.instagram.com/reel/abc/", "instagram.com"))
        assertFalse(ZarditParser.isAllowedCookieDomain("https://evilfacebook.com/watch/", "facebook.com"))
        assertTrue(ZarditParser.isAllowedCookieDomain("https://m.facebook.com/watch/", "facebook.com"))

        assertTrue(
            ZarditParser.shouldPreserveSensitiveHeadersOnRedirect(
                "https://m.facebook.com/share/r/123",
                "https://www.facebook.com/reel/456",
            ),
        )
        assertTrue(
            ZarditParser.shouldPreserveSensitiveHeadersOnRedirect(
                "https://www.instagram.com/share/abc",
                "https://i.instagram.com/p/abc",
            ),
        )
        assertFalse(
            ZarditParser.shouldPreserveSensitiveHeadersOnRedirect(
                "https://m.facebook.com/share/r/123",
                "http://www.facebook.com/reel/456",
            ),
        )
        assertFalse(
            ZarditParser.shouldPreserveSensitiveHeadersOnRedirect(
                "https://www.facebook.com/share/r/123",
                "https://evilfacebook.com/steal",
            ),
        )
        assertFalse(
            ZarditParser.shouldPreserveSensitiveHeadersOnRedirect(
                "https://www.instagram.com/p/123",
                "https://attacker.example.com/collect",
            ),
        )
    }

    @Test
    fun isSafePublicUrl_blocksNumericIpEvasionsAndBroadcastAndBoundsIntentText() {
        val evasions = listOf(
            "http://0177.0.0.1/",
            "http://0x7f.0.0.1/",
            "http://240.0.0.1/",
            "http://255.255.255.255/",
            "http://[::ffff:127.0.0.1]/",
        )
        for (bad in evasions) {
            assertFalse("Expected IP evasion to be blocked: $bad", ZarditParser.isSafePublicUrl(bad))
        }

        val oversized = "a".repeat(5000) + " https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        assertNull(ZarditParser.extractFirstHttpUrl(oversized))
    }

    @Test
    fun restrictFilenameChars_andMediaSubfolderName_behaveSafely() {
        assertEquals(
            "Cafe_Song_1080p",
            ZarditParser.restrictFilenameChars("Café Song (1080p)🎵", fallback = "fallback"),
        )
        assertEquals(
            "fallback",
            ZarditParser.restrictFilenameChars("🎵🔥✨", fallback = "fallback"),
        )
        assertEquals(
            "Videos",
            ZarditParser.mediaSubfolderName(DownloadMode.VIDEO),
        )
        assertEquals(
            "Audio",
            ZarditParser.mediaSubfolderName(DownloadMode.AUDIO),
        )
        assertEquals(
            "Images",
            ZarditParser.mediaSubfolderName(DownloadMode.IMAGE),
        )
        assertEquals(
            "Subtitles",
            ZarditParser.mediaSubfolderName(DownloadMode.VIDEO, isSubtitleOnly = true),
        )
    }
}
