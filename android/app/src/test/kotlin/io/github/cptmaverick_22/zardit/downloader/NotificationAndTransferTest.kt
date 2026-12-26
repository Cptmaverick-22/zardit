package io.github.cptmaverick_22.zardit.downloader

import io.github.cptmaverick_22.zardit.service.DownloadService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NotificationAndTransferTest {

    private fun resolveAppMainDir(): File {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main"),
            File("android/app/src/main"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate android app src/main directory from ${File(".").absolutePath}")
    }

    @Test
    fun notificationChannelsAreDistinctAndVersioned() {
        assertNotEquals(DownloadService.PROGRESS_CHANNEL_ID, DownloadService.ALERT_CHANNEL_ID)
        assertNotEquals("zardit_downloads", DownloadService.PROGRESS_CHANNEL_ID)
        assertNotEquals("zardit_downloads", DownloadService.ALERT_CHANNEL_ID)
        assertNotEquals("zardit_app_updates", AppUpdater.NOTIF_CHANNEL_ID)
        assertTrue(DownloadService.ALERT_CHANNEL_ID.endsWith("_v2"))
        assertTrue(DownloadService.PROGRESS_CHANNEL_ID.endsWith("_v2"))
        assertTrue(AppUpdater.NOTIF_CHANNEL_ID.endsWith("_v2"))
    }

    @Test
    fun statusBarIconIsMonochromeTransparentVectorAndNeverUsesMipmapSmallIcon() {
        val mainDir = resolveAppMainDir()
        val iconFile = File(mainDir, "res/drawable/ic_stat_zardit.xml")
        assertTrue("Missing ic_stat_zardit.xml", iconFile.isFile)
        val xml = iconFile.readText(Charsets.UTF_8)
        assertTrue(xml.contains("<vector"))
        assertTrue(xml.contains("#FFFFFFFF"))
        assertTrue(xml.contains("evenOdd"))

        val kotlinFiles = File(mainDir, "kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(kotlinFiles.isNotEmpty())
        for (kt in kotlinFiles) {
            val content = kt.readText(Charsets.UTF_8)
            assertFalse(
                "${kt.name} still passes R.mipmap.ic_launcher to setSmallIcon",
                content.contains("setSmallIcon(R.mipmap.ic_launcher)"),
            )
        }
    }

    @Test
    fun probeCacheTtlExpiresOldEntriesAndRejectsFutureClockSkew() {
        val now = 1_000_000_000L
        val fresh = MediaTransfer.ProbeMeta(size = 1024L, acceptsRanges = true, cachedAtMs = now - 60_000L)
        val expired = MediaTransfer.ProbeMeta(
            size = 1024L,
            acceptsRanges = true,
            cachedAtMs = now - MediaTransfer.PROBE_CACHE_TTL_MS - 1L,
        )
        val future = MediaTransfer.ProbeMeta(size = 1024L, acceptsRanges = true, cachedAtMs = now + 5_000L)
        assertTrue(MediaTransfer.isProbeFresh(fresh, now))
        assertFalse(MediaTransfer.isProbeFresh(expired, now))
        assertFalse(MediaTransfer.isProbeFresh(future, now))
    }

    @Test
    fun multiRangeChunkScalingHonorsSizeAndBounds() {
        assertEquals(1, MediaTransfer.resolveMultiRangeChunks(2L * 1024L * 1024L, 6))
        assertEquals(2, MediaTransfer.resolveMultiRangeChunks(8L * 1024L * 1024L, 2))
        assertEquals(3, MediaTransfer.resolveMultiRangeChunks(8L * 1024L * 1024L, 6))
        assertEquals(4, MediaTransfer.resolveMultiRangeChunks(40L * 1024L * 1024L, 4))
        assertEquals(6, MediaTransfer.resolveMultiRangeChunks(40L * 1024L * 1024L, 6))
        assertEquals(6, MediaTransfer.resolveMultiRangeChunks(40L * 1024L * 1024L, 12))
    }

    @Test
    fun jitteredBackoffStaysWithinExpectedBounds() {
        val base = 1_200L
        repeat(20) { attempt ->
            val wait = MediaTransfer.jitteredBackoffMs(base, attempt)
            assertTrue("backoff too small: $wait", wait in 1020L..1380L)
        }
        assertTrue(MediaTransfer.jitteredBackoffMs(50L, 0) >= 100L)
    }
}
