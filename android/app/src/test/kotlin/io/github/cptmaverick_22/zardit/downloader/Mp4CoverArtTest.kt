package io.github.cptmaverick_22.zardit.downloader

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class Mp4CoverArtTest {

    @Test
    fun embedCover_mdatBeforeMoov_preservesOffsetsAndWritesJpegCovr() {
        val dir = createTempDirCompat("mp4_covr_back")
        try {
            val mp4 = File(dir, "video.mp4")
            val mdatPayload = "MEDIA_BYTES_0123456789".toByteArray(StandardCharsets.US_ASCII)
            val mdatStartOffset = 20L // after ftyp (20 bytes)
            val chunkOffset = mdatStartOffset + 8L // start of mdat payload
            val bytes = buildMinimalMp4(
                moovFirst = false,
                chunkOffset = chunkOffset,
                mdatPayload = mdatPayload,
            )
            mp4.writeBytes(bytes)

            val jpegCover = File(dir, "thumb.jpg")
            val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(96) { 0x5A }
            jpegCover.writeBytes(jpegBytes)

            assertTrue(Mp4CoverArt.embedCover(mp4, jpegCover))
            val result = mp4.readBytes()
            val covrData = extractCovrData(result)
            assertArrayEquals(jpegBytes, covrData)
            assertEquals(chunkOffset, extractFirstStcoOffset(result))
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".covr.tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun embedCover_moovBeforeMdat_shiftsStcoAndCo64OffsetsByDelta() {
        val dir = createTempDirCompat("mp4_covr_faststart")
        try {
            val mp4 = File(dir, "faststart.mp4")
            val mdatPayload = "FASTSTART_PAYLOAD_BYTES".toByteArray(StandardCharsets.US_ASCII)
            val moovNoCovr = buildMoovBox(chunkOffset32 = 0L, chunkOffset64 = 0L, includeCo64 = true)
            val origChunkOffset = 20L + moovNoCovr.size.toLong() + 8L
            val initialBytes = buildMinimalMp4(
                moovFirst = true,
                chunkOffset = origChunkOffset,
                mdatPayload = mdatPayload,
                includeCo64 = true,
            )
            mp4.writeBytes(initialBytes)

            val pngCover = File(dir, "thumb.png")
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            ) + ByteArray(100) { 0x3C }
            pngCover.writeBytes(pngBytes)

            assertTrue(Mp4CoverArt.embedCover(mp4, pngCover))
            val updated = mp4.readBytes()
            val delta = updated.size.toLong() - initialBytes.size.toLong()
            assertTrue(delta > 0L)

            val shiftedOffset = extractFirstStcoOffset(updated)
            assertEquals(origChunkOffset + delta, shiftedOffset)
            assertEquals(origChunkOffset + delta, extractFirstCo64Offset(updated))

            // Verify mdat payload is located cleanly at shiftedOffset inside the rewritten file.
            val readPayload = updated.copyOfRange(shiftedOffset.toInt(), shiftedOffset.toInt() + mdatPayload.size)
            assertArrayEquals(mdatPayload, readPayload)
            assertArrayEquals(pngBytes, extractCovrData(updated))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun embedCover_invalidImageOrFragmentedMp4_leavesOriginalFileUntouched() {
        val dir = createTempDirCompat("mp4_covr_guards")
        try {
            val mp4 = File(dir, "sample.mp4")
            val orig = buildMinimalMp4(moovFirst = false, chunkOffset = 28L, mdatPayload = ByteArray(16))
            mp4.writeBytes(orig)

            val badCover = File(dir, "bad.jpg")
            badCover.writeBytes("NOT_AN_IMAGE_AT_ALL_0123456789".repeat(4).toByteArray())
            assertFalse(Mp4CoverArt.embedCover(mp4, badCover))
            assertArrayEquals(orig, mp4.readBytes())

            // Fragmented MP4 with mvex/moof is cleanly skipped without mutating the file.
            val fragMp4 = File(dir, "frag.mp4")
            val ftyp = box("ftyp", ByteArray(12))
            val mvex = box("mvex", ByteArray(8))
            val moov = box("moov", mvex)
            val moof = box("moof", ByteArray(8))
            val fragBytes = ftyp + moov + moof
            fragMp4.writeBytes(fragBytes)

            val validJpg = File(dir, "ok.jpg")
            validJpg.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(80))
            assertFalse(Mp4CoverArt.embedCover(fragMp4, validJpg))
            assertArrayEquals(fragBytes, fragMp4.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun embedCover_quickTimeMetaWithoutFullBoxHeader_writesValidCovr() {
        val dir = createTempDirCompat("mp4_covr_qt_meta")
        try {
            val mp4 = File(dir, "qt_meta.mp4")
            val mdatPayload = "QT_META_PAYLOAD".toByteArray(StandardCharsets.US_ASCII)
            val qtMeta = box("meta", box("hdlr", ByteArray(16)))
            val udta = box("udta", qtMeta)
            val stcoBuf = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0)
                putInt(1)
                putInt(28)
            }.array()
            val trak = box("trak", box("mdia", box("minf", box("stbl", box("stco", stcoBuf)))))
            val moov = box("moov", trak + udta)
            mp4.writeBytes(box("ftyp", ByteArray(12)) + box("mdat", mdatPayload) + moov)

            val jpegCover = File(dir, "thumb.jpg")
            val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(84) { 0x42 }
            jpegCover.writeBytes(jpegBytes)

            assertTrue(Mp4CoverArt.embedCover(mp4, jpegCover))
            assertArrayEquals(jpegBytes, extractCovrData(mp4.readBytes()))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun createTempDirCompat(prefix: String): File =
        java.nio.file.Files.createTempDirectory(prefix).toFile()

    private fun buildMinimalMp4(
        moovFirst: Boolean,
        chunkOffset: Long,
        mdatPayload: ByteArray,
        includeCo64: Boolean = false,
    ): ByteArray {
        val ftyp = box("ftyp", ByteArray(12))
        val mdat = box("mdat", mdatPayload)
        val moov = buildMoovBox(chunkOffset, chunkOffset, includeCo64 = includeCo64)
        return if (moovFirst) {
            ftyp + moov + mdat
        } else {
            ftyp + mdat + moov
        }
    }

    private fun buildMoovBox(chunkOffset32: Long, chunkOffset64: Long, includeCo64: Boolean = false): ByteArray {
        val stcoBuf = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(1) // count
            putInt(chunkOffset32.toInt())
        }.array()
        val stblChildren = ByteArrayOutputStream().apply {
            write(box("stco", stcoBuf))
            if (includeCo64) {
                val co64Buf = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
                    putInt(0)
                    putInt(1)
                    putLong(chunkOffset64)
                }.array()
                write(box("co64", co64Buf))
            }
        }.toByteArray()
        val trak = box("trak", box("mdia", box("minf", box("stbl", stblChildren))))
        return box("moov", trak)
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        val out = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        out.putInt(size)
        out.put(type.toByteArray(StandardCharsets.ISO_8859_1))
        out.put(payload)
        return out.array()
    }

    private fun findNestedBox(data: ByteArray, start: Int, end: Int, path: List<String>): ByteArray? {
        if (path.isEmpty()) return null
        val target = path.first()
        var pos = start
        while (pos + 8 <= end) {
            val size = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            if (type == target) {
                return if (path.size == 1) {
                    data.copyOfRange(pos, pos + size)
                } else {
                    val childStart = if (type == "meta") pos + 12 else pos + 8
                    findNestedBox(data, childStart, pos + size, path.drop(1))
                }
            }
            pos += size
        }
        return null
    }

    private fun extractCovrData(mp4Bytes: ByteArray): ByteArray? {
        val dataBox = findNestedBox(
            mp4Bytes,
            0,
            mp4Bytes.size,
            listOf("moov", "udta", "meta", "ilst", "covr", "data"),
        ) ?: return null
        return dataBox.copyOfRange(16, dataBox.size)
    }

    private fun extractFirstStcoOffset(mp4Bytes: ByteArray): Long {
        val stco = findNestedBox(
            mp4Bytes,
            0,
            mp4Bytes.size,
            listOf("moov", "trak", "mdia", "minf", "stbl", "stco"),
        )!!
        return ByteBuffer.wrap(stco, 16, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
    }

    private fun extractFirstCo64Offset(mp4Bytes: ByteArray): Long {
        val co64 = findNestedBox(
            mp4Bytes,
            0,
            mp4Bytes.size,
            listOf("moov", "trak", "mdia", "minf", "stbl", "co64"),
        )!!
        return ByteBuffer.wrap(co64, 16, 8).order(ByteOrder.BIG_ENDIAN).long
    }
}
