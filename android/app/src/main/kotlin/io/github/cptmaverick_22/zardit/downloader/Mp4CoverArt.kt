package io.github.cptmaverick_22.zardit.downloader

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ISO-BMFF cover artwork (`moov.udta.meta.ilst.covr`) embedder for MP4/M4A files.
 *
 * Streams `mdat` chunks without loading large media payloads into memory and updates `stco`/`co64`
 * chunk offset tables whenever inserting artwork shifts a `moov` atom that precedes `mdat`.
 */
internal object Mp4CoverArt {

    private const val TYPE_JPEG = 13
    private const val TYPE_PNG = 14
    private const val MAX_MOOV_BYTES = 64 * 1024 * 1024L
    private const val MAX_COVER_BYTES = 16 * 1024 * 1024
    private const val STREAM_BUFFER_BYTES = 64 * 1024

    private data class BoxRef(
        val offset: Long,
        val size: Long,
        val headerSize: Int,
        val type: String,
    )

    private val CONTAINER_BOXES = setOf("trak", "mdia", "minf", "stbl", "edts")

    fun detectImageTypeCode(bytes: ByteArray): Int? {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return TYPE_JPEG
        }
        if (bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return TYPE_PNG
        }
        return null
    }

    fun embedCover(mp4File: File, coverFile: File): Boolean {
        if (!mp4File.isFile || mp4File.length() < 32L) return false
        if (!coverFile.isFile || coverFile.length() !in 64L..MAX_COVER_BYTES.toLong()) return false
        val ext = mp4File.extension.lowercase()
        if (ext !in setOf("mp4", "m4a", "m4v", "mov")) return false

        val coverBytes = runCatching { coverFile.readBytes() }.getOrNull() ?: return false
        val imageTypeCode = detectImageTypeCode(coverBytes) ?: return false

        return embedCoverBytes(mp4File, coverBytes, imageTypeCode)
    }

    internal fun embedCoverBytes(mp4File: File, coverBytes: ByteArray, imageTypeCode: Int): Boolean {
        if (coverBytes.isEmpty() || coverBytes.size > MAX_COVER_BYTES) return false

        val fileLength = mp4File.length()
        val topBoxes = RandomAccessFile(mp4File, "r").use { raf ->
            readTopLevelBoxes(raf, fileLength)
        } ?: return false

        if (topBoxes.any { it.type == "moof" }) {
            // Fragmented MP4 uses relative moof offsets; avoid rewriting moov size inline.
            return false
        }
        val moovRef = topBoxes.firstOrNull { it.type == "moov" } ?: return false
        if (moovRef.size > MAX_MOOV_BYTES || moovRef.headerSize != 8) return false

        val oldMoovBytes = RandomAccessFile(mp4File, "r").use { raf ->
            raf.seek(moovRef.offset)
            ByteArray(moovRef.size.toInt()).also { raf.readFully(it) }
        }

        val moovChildren = parseChildBoxes(oldMoovBytes, 8, oldMoovBytes.size) ?: return false
        if (moovChildren.any { it.first == "mvex" }) {
            return false
        }

        val existingUdta = moovChildren.firstOrNull { it.first == "udta" }?.second
        val updatedUdta = buildUpdatedUdta(existingUdta, coverBytes, imageTypeCode) ?: return false

        val newMoovPayload = ByteArrayOutputStream()
        for ((childType, rawChild) in moovChildren) {
            if (childType != "udta") {
                newMoovPayload.write(rawChild)
            }
        }
        newMoovPayload.write(updatedUdta)
        val newMoov = wrapBox("moov", newMoovPayload.toByteArray())

        val delta = newMoov.size.toLong() - moovRef.size
        val oldMoovEnd = moovRef.offset + moovRef.size
        if (delta != 0L) {
            if (!shiftChunkOffsetsInBox(newMoov, 8, newMoov.size, oldMoovEnd, delta)) {
                return false
            }
        }

        val parent = mp4File.parentFile ?: File(".")
        val tempFile = File(parent, ".${mp4File.name}.covr.tmp")
        tempFile.delete()
        return try {
            RandomAccessFile(mp4File, "r").use { src ->
                FileOutputStream(tempFile).use { dst ->
                    copyRange(src, dst, 0L, moovRef.offset)
                    dst.write(newMoov)
                    copyRange(src, dst, oldMoovEnd, fileLength - oldMoovEnd)
                    dst.fd.sync()
                }
            }
            if (!tempFile.isFile || tempFile.length() < fileLength) {
                tempFile.delete()
                return false
            }
            if (!mp4File.delete() || !tempFile.renameTo(mp4File)) {
                tempFile.copyTo(mp4File, overwrite = true)
                tempFile.delete()
            }
            true
        } catch (_: Throwable) {
            tempFile.delete()
            false
        }
    }

    private fun readTopLevelBoxes(raf: RandomAccessFile, fileLength: Long): List<BoxRef>? {
        val boxes = mutableListOf<BoxRef>()
        val header = ByteArray(16)
        var pos = 0L
        while (pos + 8L <= fileLength) {
            raf.seek(pos)
            raf.readFully(header, 0, 8)
            val size32 = readUInt32(header, 0)
            val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
            val boxSize: Long
            val hdrSize: Int
            when (size32) {
                0L -> {
                    boxSize = fileLength - pos
                    hdrSize = 8
                }
                1L -> {
                    if (pos + 16L > fileLength) return null
                    raf.readFully(header, 8, 8)
                    boxSize = ByteBuffer.wrap(header, 8, 8).order(ByteOrder.BIG_ENDIAN).long
                    hdrSize = 16
                }
                else -> {
                    boxSize = size32
                    hdrSize = 8
                }
            }
            if (boxSize < hdrSize || pos + boxSize > fileLength) return null
            boxes += BoxRef(pos, boxSize, hdrSize, type)
            pos += boxSize
        }
        return if (pos == fileLength) boxes else null
    }

    private fun parseChildBoxes(data: ByteArray, start: Int, end: Int): List<Pair<String, ByteArray>>? {
        val list = mutableListOf<Pair<String, ByteArray>>()
        var pos = start
        while (pos + 8 <= end) {
            val sizeLong = readUInt32(data, pos)
            if (sizeLong < 8L || pos + sizeLong > end.toLong()) return null
            val size = sizeLong.toInt()
            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            list += type to data.copyOfRange(pos, pos + size)
            pos += size
        }
        return if (pos == end) list else null
    }

    private fun buildUpdatedUdta(
        existingUdta: ByteArray?,
        coverBytes: ByteArray,
        imageTypeCode: Int,
    ): ByteArray? {
        val udtaChildren = if (existingUdta != null && existingUdta.size >= 8) {
            parseChildBoxes(existingUdta, 8, existingUdta.size) ?: return null
        } else {
            emptyList()
        }
        val existingMeta = udtaChildren.firstOrNull { it.first == "meta" }?.second
        val updatedMeta = buildUpdatedMeta(existingMeta, coverBytes, imageTypeCode) ?: return null

        val out = ByteArrayOutputStream()
        for ((type, raw) in udtaChildren) {
            if (type != "meta") out.write(raw)
        }
        out.write(updatedMeta)
        return wrapBox("udta", out.toByteArray())
    }

    private fun buildUpdatedMeta(
        existingMeta: ByteArray?,
        coverBytes: ByteArray,
        imageTypeCode: Int,
    ): ByteArray? {
        val metaChildren = if (existingMeta != null) {
            when {
                existingMeta.size >= 12 ->
                    parseChildBoxes(existingMeta, 12, existingMeta.size)
                        ?: parseChildBoxes(existingMeta, 8, existingMeta.size)
                        ?: emptyList()
                existingMeta.size >= 8 ->
                    parseChildBoxes(existingMeta, 8, existingMeta.size) ?: emptyList()
                else -> emptyList()
            }
        } else {
            emptyList()
        }
        val existingIlst = metaChildren.firstOrNull { it.first == "ilst" }?.second
        val updatedIlst = buildUpdatedIlst(existingIlst, coverBytes, imageTypeCode) ?: return null

        val out = ByteArrayOutputStream()
        // FullBox version + flags = 0
        out.write(ByteArray(4))
        val hasHdlr = metaChildren.any { it.first == "hdlr" }
        if (!hasHdlr) {
            out.write(buildMdirHdlrBox())
        }
        for ((type, raw) in metaChildren) {
            if (type != "ilst") out.write(raw)
        }
        out.write(updatedIlst)
        return wrapBox("meta", out.toByteArray())
    }

    private fun buildUpdatedIlst(
        existingIlst: ByteArray?,
        coverBytes: ByteArray,
        imageTypeCode: Int,
    ): ByteArray? {
        val ilstChildren = if (existingIlst != null && existingIlst.size >= 8) {
            parseChildBoxes(existingIlst, 8, existingIlst.size) ?: return null
        } else {
            emptyList()
        }
        val out = ByteArrayOutputStream()
        for ((type, raw) in ilstChildren) {
            if (type != "covr") out.write(raw)
        }
        val dataPayload = ByteArrayOutputStream(coverBytes.size + 8)
        dataPayload.write(
            byteArrayOf(
                0,
                ((imageTypeCode ushr 16) and 0xFF).toByte(),
                ((imageTypeCode ushr 8) and 0xFF).toByte(),
                (imageTypeCode and 0xFF).toByte(),
            ),
        )
        dataPayload.write(ByteArray(4))
        dataPayload.write(coverBytes)
        val dataBox = wrapBox("data", dataPayload.toByteArray())
        val covrBox = wrapBox("covr", dataBox)
        out.write(covrBox)
        return wrapBox("ilst", out.toByteArray())
    }

    private fun buildMdirHdlrBox(): ByteArray {
        val payload = ByteArrayOutputStream(25)
        payload.write(ByteArray(8)) // version/flags + pre_defined
        payload.write("mdir".toByteArray(StandardCharsets.ISO_8859_1))
        payload.write("appl".toByteArray(StandardCharsets.ISO_8859_1))
        payload.write(ByteArray(9)) // reserved + null name
        return wrapBox("hdlr", payload.toByteArray())
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray {
        val totalSize = 8 + payload.size
        val out = ByteArray(totalSize)
        writeUInt32(out, 0, totalSize.toLong())
        val typeBytes = type.toByteArray(StandardCharsets.ISO_8859_1)
        System.arraycopy(typeBytes, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun shiftChunkOffsetsInBox(
        buf: ByteArray,
        start: Int,
        end: Int,
        minOffsetToShift: Long,
        delta: Long,
    ): Boolean {
        var pos = start
        while (pos + 8 <= end) {
            val sizeLong = readUInt32(buf, pos)
            if (sizeLong < 8L || pos + sizeLong > end.toLong()) return false
            val size = sizeLong.toInt()
            val type = String(buf, pos + 4, 4, StandardCharsets.ISO_8859_1)
            when (type) {
                in CONTAINER_BOXES -> {
                    if (!shiftChunkOffsetsInBox(buf, pos + 8, pos + size, minOffsetToShift, delta)) {
                        return false
                    }
                }
                "stco" -> {
                    if (size < 16) return false
                    val count = readUInt32(buf, pos + 12)
                    if (16L + count * 4L > size.toLong()) return false
                    for (i in 0 until count.toInt()) {
                        val offPos = pos + 16 + i * 4
                        val orig = readUInt32(buf, offPos)
                        if (orig >= minOffsetToShift) {
                            val updated = orig + delta
                            if (updated < 0L || updated > 0xFFFFFFFFL) return false
                            writeUInt32(buf, offPos, updated)
                        }
                    }
                }
                "co64" -> {
                    if (size < 16) return false
                    val count = readUInt32(buf, pos + 12)
                    if (16L + count * 8L > size.toLong()) return false
                    val bb = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN)
                    for (i in 0 until count.toInt()) {
                        val offPos = pos + 16 + i * 8
                        val orig = bb.getLong(offPos)
                        if (orig >= minOffsetToShift) {
                            val updated = orig + delta
                            if (updated < 0L) return false
                            bb.putLong(offPos, updated)
                        }
                    }
                }
            }
            pos += size
        }
        return true
    }

    private fun copyRange(src: RandomAccessFile, dst: FileOutputStream, start: Long, length: Long) {
        if (length <= 0L) return
        src.seek(start)
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var remaining = length
        while (remaining > 0L) {
            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
            val n = src.read(buffer, 0, toRead)
            if (n <= 0) break
            dst.write(buffer, 0, n)
            remaining -= n
        }
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFFL) shl 24) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 8) or
            (buf[offset + 3].toLong() and 0xFFL)

    private fun writeUInt32(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}
