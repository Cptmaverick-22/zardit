package io.github.cptmaverick_22.zardit.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterHelperTest {

    @Test
    fun extractYouTubeVideoIdHandlesStandardShortAndNonYoutube() {
        assertEquals("4SPJGXWRNSI", ChapterHelper.extractYouTubeVideoId("https://youtu.be/4SPJGXWRNSI?si=abc"))
        assertEquals("Kcl4pazhPBA", ChapterHelper.extractYouTubeVideoId("https://www.youtube.com/watch?v=Kcl4pazhPBA&t=12"))
        assertEquals("dQw4w9WgXcQ", ChapterHelper.extractYouTubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", ChapterHelper.extractYouTubeVideoId("https://www.youtube.com/live/dQw4w9WgXcQ"))
        assertNull(ChapterHelper.extractYouTubeVideoId("https://www.instagram.com/reel/ABC123/"))
        assertNull(ChapterHelper.extractYouTubeVideoId("https://evil.example/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun parseSponsorSegmentsFiltersCategoriesAndInvalidRanges() {
        val json = """
            [
              {"category":"sponsor","segment":[30.0, 65.5]},
              {"category":"selfpromo","segment":[120.0, 140.0]},
              {"category":"interaction","segment":[200.0, 210.0]},
              {"category":"music_offtopic","segment":[10.0, 20.0]},
              {"category":"sponsor","segment":[50.0, 40.0]}
            ]
        """.trimIndent()
        val parsed = ChapterHelper.parseSponsorSegmentsJson(json)
        assertEquals(3, parsed.size)
        assertEquals(listOf("sponsor", "selfpromo", "interaction"), parsed.map { it.category })
    }

    @Test
    fun buildFinalChaptersRespectsAllCombinations() {
        val creator = listOf(
            MediaChapter(0.0, 60.0, "Intro"),
            MediaChapter(60.0, 180.0, "Main"),
        )
        val sponsors = listOf(
            SponsorSegment(90.0, 120.0, "sponsor"),
            SponsorSegment(160.0, 175.0, "interaction"),
        )

        assertTrue(ChapterHelper.buildFinalChapters(creator, sponsors, embedChapters = false, sponsorMode = "off").isEmpty())

        val creatorOnly = ChapterHelper.buildFinalChapters(creator, sponsors, embedChapters = true, sponsorMode = "off")
        assertEquals(listOf("Intro", "Main"), creatorOnly.map { it.title })

        val sponsorOnly = ChapterHelper.buildFinalChapters(creator, sponsors, embedChapters = false, sponsorMode = "mark", durationSec = 180.0)
        val sponsorTitles = sponsorOnly.map { it.title }
        assertTrue("Intro" !in sponsorTitles && "Main" !in sponsorTitles)
        assertEquals(0.0, sponsorOnly.first().startSec, 0.001)
        assertEquals(180.0, sponsorOnly.last().endSec, 0.001)
        assertEquals(
            listOf("[SponsorBlock]: Sponsor", "[SponsorBlock]: Interaction Reminder"),
            sponsorOnly.filter { it.title.startsWith("[SponsorBlock]:") }.map { it.title },
        )

        val both = ChapterHelper.buildFinalChapters(creator, sponsors, embedChapters = true, sponsorMode = "mark")
        assertEquals(
            listOf("Intro", "Main", "[SponsorBlock]: Sponsor", "[SponsorBlock]: Interaction Reminder"),
            both.map { it.title },
        )
    }

    @Test
    fun computeKeepRangesAndShiftChaptersWorkWithOverlaps() {
        val skips = listOf(
            SponsorSegment(30.0, 60.0, "sponsor"),
            SponsorSegment(55.0, 80.0, "selfpromo"),
        )
        val keeps = ChapterHelper.computeKeepRanges(120.0, skips)
        assertEquals(2, keeps.size)
        assertEquals(0.0, keeps[0].startSec, 0.001)
        assertEquals(30.0, keeps[0].endSec, 0.001)
        assertEquals(80.0, keeps[1].startSec, 0.001)
        assertEquals(120.0, keeps[1].endSec, 0.001)

        val chapters = listOf(
            MediaChapter(0.0, 40.0, "Intro"),
            MediaChapter(70.0, 120.0, "Conclusion"),
        )
        val shifted = ChapterHelper.shiftChaptersForKeepRanges(chapters, keeps)
        assertEquals(2, shifted.size)
        assertEquals("Intro", shifted[0].title)
        assertEquals(0.0, shifted[0].startSec, 0.001)
        assertEquals(30.0, shifted[0].endSec, 0.001)
        assertEquals("Conclusion", shifted[1].title)
        assertEquals(30.0, shifted[1].startSec, 0.001)
        assertEquals(70.0, shifted[1].endSec, 0.001)
    }

    @Test
    fun buildFfmetadataEscapesSpecialCharacters() {
        val meta = ChapterHelper.buildFfmetadata(
            listOf(MediaChapter(0.0, 12.5, "A=B; #1 \\ test\nline2")),
        )
        assertTrue(meta.startsWith(";FFMETADATA1\n"))
        assertTrue(meta.contains("TIMEBASE=1/1000\n"))
        assertTrue(meta.contains("START=0\n"))
        assertTrue(meta.contains("END=12500\n"))
        assertTrue(meta.contains("title=A\\=B\\; \\#1 \\\\ test line2\n"))
    }

    @Test
    fun parseSponsorSegmentsHandlesMalformedAndNegativeInputsSafely() {
        assertTrue(ChapterHelper.parseSponsorSegmentsJson("").isEmpty())
        assertTrue(ChapterHelper.parseSponsorSegmentsJson("{}").isEmpty())
        assertTrue(ChapterHelper.parseSponsorSegmentsJson("not json").isEmpty())
        assertTrue(
            ChapterHelper.parseSponsorSegmentsJson(
                """[{"category":"sponsor","segment":[-5.0, 10.0]}]""",
            ).isEmpty(),
        )
        assertTrue(ChapterHelper.fetchSponsorSegments("../bad").isEmpty())
    }
}
