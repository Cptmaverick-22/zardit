package io.github.cptmaverick_22.zardit.downloader

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

object NativeMuxer {

    private val platformSupportedVideoMimes = setOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_MPEG4,
    )

    fun muxMp4(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        clipStartSec: Int? = null,
        clipEndSec: Int? = null,
    ) {
        if (clipStartSec != null && clipEndSec != null) {
            require(clipStartSec >= 0 && clipEndSec > clipStartSec) {
                "Invalid clip range."
            }
        }
        val media3Result = runCatching {
            muxWithMedia3(videoFile, audioFile, outputFile, clipStartSec, clipEndSec)
        }
        if (media3Result.isSuccess && outputFile.isFile && outputFile.length() > 1024L) {
            return
        }
        outputFile.delete()

        val fallbackResult = runCatching {
            muxWithPlatform(videoFile, audioFile, outputFile, clipStartSec, clipEndSec)
        }
        if (fallbackResult.isSuccess && outputFile.isFile && outputFile.length() > 1024L) {
            return
        }
        outputFile.delete()

        val err = media3Result.exceptionOrNull() ?: fallbackResult.exceptionOrNull()
        throw IllegalStateException(err?.message ?: "Failed to mux video and audio.", err)
    }

    fun trimMp4(
        inputFile: File,
        outputFile: File,
        clipStartSec: Int,
        clipEndSec: Int,
    ) {
        require(clipStartSec >= 0 && clipEndSec > clipStartSec) { "Invalid clip range." }
        val media3Result = runCatching {
            trimMp4WithMedia3(inputFile, outputFile, clipStartSec, clipEndSec)
        }
        if (media3Result.isSuccess && outputFile.isFile && outputFile.length() > 1024L) {
            return
        }
        outputFile.delete()

        val fallbackResult = runCatching {
            trimMp4WithPlatform(inputFile, outputFile, clipStartSec, clipEndSec)
        }
        if (fallbackResult.isSuccess && outputFile.isFile && outputFile.length() > 1024L) {
            return
        }
        outputFile.delete()

        val err = media3Result.exceptionOrNull() ?: fallbackResult.exceptionOrNull()
        throw IllegalStateException(err?.message ?: "Failed to trim MP4 clip.", err)
    }

    fun trimAudioM4a(
        inputFile: File,
        outputFile: File,
        clipStartSec: Int,
        clipEndSec: Int,
    ) {
        require(clipStartSec >= 0 && clipEndSec > clipStartSec) { "Invalid clip range." }
        val media3Result = runCatching {
            trimAudioWithMedia3(inputFile, outputFile, clipStartSec, clipEndSec)
        }
        if (media3Result.isSuccess && outputFile.isFile && outputFile.length() > 256L) {
            return
        }
        outputFile.delete()

        val fallbackResult = runCatching {
            trimAudioWithPlatform(inputFile, outputFile, clipStartSec, clipEndSec)
        }
        if (fallbackResult.isSuccess && outputFile.isFile && outputFile.length() > 256L) {
            return
        }
        outputFile.delete()

        val err = media3Result.exceptionOrNull() ?: fallbackResult.exceptionOrNull()
        throw IllegalStateException(err?.message ?: "Failed to trim M4A audio clip.", err)
    }

    @OptIn(UnstableApi::class)
    private fun muxWithMedia3(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        clipStartSec: Int? = null,
        clipEndSec: Int? = null,
    ) {
        val clipStartUs = clipStartSec?.let { it.toLong() * 1_000_000L }
        val clipEndUs = clipEndSec?.let { it.toLong() * 1_000_000L }
        val actualStartUs = if (clipStartUs != null && clipEndUs != null) {
            resolveVideoKeyframeStartUs(videoFile, clipStartUs)
        } else {
            null
        }

        var muxer: Mp4Muxer? = null
        var fos: FileOutputStream? = null
        try {
            fos = FileOutputStream(outputFile)
            muxer = Mp4Muxer.Builder(fos)
                .setSampleCopyingEnabled(true)
                .build()

            val videoSamples = streamMedia3Track(
                file = videoFile,
                targetTrackType = C.TRACK_TYPE_VIDEO,
                muxer = muxer,
                startUs = actualStartUs,
                endUs = clipEndUs,
                requireSyncStart = actualStartUs != null,
            )
            require(videoSamples > 0) { "No video samples extracted for selected clip range." }

            if (audioFile.isFile && audioFile.length() > 0L) {
                val audioSamples = streamMedia3Track(
                    file = audioFile,
                    targetTrackType = C.TRACK_TYPE_AUDIO,
                    muxer = muxer,
                    startUs = actualStartUs,
                    endUs = clipEndUs,
                    requireSyncStart = false,
                )
                require(audioSamples > 0) { "No audio samples extracted for selected clip range." }
            }

            muxer.close()
            muxer = null
            fos.close()
            fos = null

            require(outputFile.isFile && outputFile.length() > 1024L) {
                "Media3 muxed output file is empty."
            }
        } catch (t: Throwable) {
            runCatching { muxer?.close() }
            runCatching { fos?.close() }
            outputFile.delete()
            throw t
        }
    }

    @OptIn(UnstableApi::class)
    private fun trimMp4WithMedia3(
        inputFile: File,
        outputFile: File,
        clipStartSec: Int,
        clipEndSec: Int,
    ) {
        val clipStartUs = clipStartSec.toLong() * 1_000_000L
        val clipEndUs = clipEndSec.toLong() * 1_000_000L
        val actualStartUs = resolveVideoKeyframeStartUs(inputFile, clipStartUs)

        var muxer: Mp4Muxer? = null
        var fos: FileOutputStream? = null
        try {
            fos = FileOutputStream(outputFile)
            muxer = Mp4Muxer.Builder(fos)
                .setSampleCopyingEnabled(true)
                .build()

            val videoSamples = streamMedia3Track(
                file = inputFile,
                targetTrackType = C.TRACK_TYPE_VIDEO,
                muxer = muxer,
                startUs = actualStartUs,
                endUs = clipEndUs,
                requireSyncStart = true,
            )
            require(videoSamples > 0) { "No video samples extracted for selected clip range." }

            if (hasMedia3Track(inputFile, C.TRACK_TYPE_AUDIO)) {
                val audioSamples = streamMedia3Track(
                    file = inputFile,
                    targetTrackType = C.TRACK_TYPE_AUDIO,
                    muxer = muxer,
                    startUs = actualStartUs,
                    endUs = clipEndUs,
                    requireSyncStart = false,
                )
                require(audioSamples > 0) { "No audio samples extracted for selected clip range." }
            }

            muxer.close()
            muxer = null
            fos.close()
            fos = null

            require(outputFile.isFile && outputFile.length() > 1024L) {
                "Media3 trimmed output file is empty."
            }
        } catch (t: Throwable) {
            runCatching { muxer?.close() }
            runCatching { fos?.close() }
            outputFile.delete()
            throw t
        }
    }

    @OptIn(UnstableApi::class)
    private fun trimAudioWithMedia3(
        inputFile: File,
        outputFile: File,
        clipStartSec: Int,
        clipEndSec: Int,
    ) {
        val clipStartUs = clipStartSec.toLong() * 1_000_000L
        val clipEndUs = clipEndSec.toLong() * 1_000_000L

        var muxer: Mp4Muxer? = null
        var fos: FileOutputStream? = null
        try {
            fos = FileOutputStream(outputFile)
            muxer = Mp4Muxer.Builder(fos)
                .setSampleCopyingEnabled(true)
                .build()

            val audioSamples = streamMedia3Track(
                file = inputFile,
                targetTrackType = C.TRACK_TYPE_AUDIO,
                muxer = muxer,
                startUs = clipStartUs,
                endUs = clipEndUs,
                requireSyncStart = false,
            )
            require(audioSamples > 0) { "Start time exceeds audio duration." }

            muxer.close()
            muxer = null
            fos.close()
            fos = null

            require(outputFile.isFile && outputFile.length() > 256L) {
                "Media3 trimmed audio file is empty."
            }
        } catch (t: Throwable) {
            runCatching { muxer?.close() }
            runCatching { fos?.close() }
            outputFile.delete()
            throw t
        }
    }

    @OptIn(UnstableApi::class)
    private fun createMedia3Extractor(file: File, raf: RandomAccessFile, readPosRef: LongArray): Extractor {
        val fileLen = raf.length()
        val reader = DataReader { buf, offset, length ->
            raf.seek(readPosRef[0])
            val n = raf.read(buf, offset, length)
            if (n == -1) C.RESULT_END_OF_INPUT else {
                readPosRef[0] += n
                n
            }
        }
        val candidates = listOf(
            Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED),
            FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED),
        )
        for (ex in candidates) {
            readPosRef[0] = 0L
            val probeInput = DefaultExtractorInput(reader, 0L, fileLen)
            if (runCatching { ex.sniff(probeInput) }.getOrDefault(false)) {
                return ex
            } else {
                runCatching { ex.release() }
            }
        }
        error("Unsupported container for Media3 muxing: ${file.name}")
    }

    @OptIn(UnstableApi::class)
    private fun hasMedia3Track(file: File, targetTrackType: Int): Boolean {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            val readPosRef = longArrayOf(0L)
            val reader = DataReader { buf, offset, length ->
                raf.seek(readPosRef[0])
                val n = raf.read(buf, offset, length)
                if (n == -1) C.RESULT_END_OF_INPUT else {
                    readPosRef[0] += n
                    n
                }
            }
            val extractor = createMedia3Extractor(file, raf, readPosRef)
            var found = false
            var ended = false
            try {
                extractor.init(object : ExtractorOutput {
                    override fun track(id: Int, type: Int): TrackOutput {
                        if (type == targetTrackType) found = true
                        return DiscardingTrackOutput()
                    }

                    override fun endTracks() {
                        ended = true
                    }

                    override fun seekMap(seekMap: SeekMap) {}
                })
                readPosRef[0] = 0L
                var input: ExtractorInput = DefaultExtractorInput(reader, 0L, fileLen)
                val posHolder = PositionHolder()
                var steps = 0
                while (!ended && steps < 64) {
                    val result = extractor.read(input, posHolder)
                    if (result == Extractor.RESULT_END_OF_INPUT) break
                    if (result == Extractor.RESULT_SEEK) {
                        readPosRef[0] = posHolder.position
                        input = DefaultExtractorInput(reader, readPosRef[0], fileLen)
                    }
                    steps++
                }
            } finally {
                runCatching { extractor.release() }
            }
            return found
        }
    }

    @OptIn(UnstableApi::class)
    private fun resolveVideoKeyframeStartUs(videoFile: File, targetStartUs: Long): Long {
        if (targetStartUs <= 0L) return 0L
        RandomAccessFile(videoFile, "r").use { raf ->
            val fileLen = raf.length()
            val readPosRef = longArrayOf(0L)
            val reader = DataReader { buf, offset, length ->
                raf.seek(readPosRef[0])
                val n = raf.read(buf, offset, length)
                if (n == -1) C.RESULT_END_OF_INPUT else {
                    readPosRef[0] += n
                    n
                }
            }
            val extractor = createMedia3Extractor(videoFile, raf, readPosRef)
            var hasVideo = false
            var seekMap: SeekMap? = null
            var bestKeyframeUs = -1L
            var maxSeenUs = -1L
            var done = false
            val discardChunk = ByteArray(64 * 1024)

            try {
                extractor.init(object : ExtractorOutput {
                    override fun track(id: Int, type: Int): TrackOutput {
                        if (type != C.TRACK_TYPE_VIDEO || hasVideo) return DiscardingTrackOutput()
                        hasVideo = true
                        return object : TrackOutput {
                            override fun format(format: Format) {}

                            override fun sampleData(
                                input: DataReader,
                                length: Int,
                                allowEndOfInput: Boolean,
                                sampleDataPart: Int,
                            ): Int {
                                var total = 0
                                while (total < length) {
                                    val n = input.read(discardChunk, 0, minOf(discardChunk.size, length - total))
                                    if (n == C.RESULT_END_OF_INPUT) {
                                        if (allowEndOfInput && total == 0) return C.RESULT_END_OF_INPUT
                                        throw EOFException("Unexpected end of media stream")
                                    }
                                    total += n
                                }
                                return total
                            }

                            override fun sampleData(
                                data: ParsableByteArray,
                                length: Int,
                                sampleDataPart: Int,
                            ) {
                                data.skipBytes(length)
                            }

                            override fun sampleMetadata(
                                timeUs: Long,
                                flags: Int,
                                size: Int,
                                offset: Int,
                                cryptoData: TrackOutput.CryptoData?,
                            ) {
                                if (timeUs > maxSeenUs) maxSeenUs = timeUs
                                if ((flags and C.BUFFER_FLAG_KEY_FRAME) != 0 && timeUs <= targetStartUs) {
                                    if (timeUs > bestKeyframeUs) bestKeyframeUs = timeUs
                                }
                                if (timeUs > targetStartUs) {
                                    done = true
                                }
                            }
                        }
                    }

                    override fun endTracks() {}
                    override fun seekMap(sm: SeekMap) {
                        seekMap = sm
                        if (sm.isSeekable) {
                            val sp = sm.getSeekPoints(targetStartUs)
                            if (sp.first.timeUs <= targetStartUs) {
                                bestKeyframeUs = sp.first.timeUs
                            }
                        }
                    }
                })

                readPosRef[0] = 0L
                var input: ExtractorInput = DefaultExtractorInput(reader, 0L, fileLen)
                val posHolder = PositionHolder()
                var seekApplied = false
                while (!done) {
                    if (!seekApplied) {
                        val sm = seekMap
                        if (sm != null) {
                            seekApplied = true
                            if (sm.isSeekable) {
                                val sp = sm.getSeekPoints(targetStartUs)
                                if (sp.first.timeUs <= targetStartUs) {
                                    extractor.seek(sp.first.position, sp.first.timeUs)
                                    readPosRef[0] = sp.first.position
                                    input = DefaultExtractorInput(reader, readPosRef[0], fileLen)
                                    continue
                                }
                            }
                        }
                    }
                    val result = extractor.read(input, posHolder)
                    if (result == Extractor.RESULT_END_OF_INPUT) break
                    if (result == Extractor.RESULT_SEEK) {
                        readPosRef[0] = posHolder.position
                        input = DefaultExtractorInput(reader, readPosRef[0], fileLen)
                    }
                }
            } finally {
                runCatching { extractor.release() }
            }

            require(maxSeenUs >= targetStartUs) {
                "Start time exceeds actual video duration."
            }
            return if (bestKeyframeUs >= 0L) bestKeyframeUs else 0L
        }
    }

    @OptIn(UnstableApi::class)
    private fun streamMedia3Track(
        file: File,
        targetTrackType: Int,
        muxer: Mp4Muxer,
        startUs: Long? = null,
        endUs: Long? = null,
        requireSyncStart: Boolean = false,
    ): Int {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            val readPosRef = longArrayOf(0L)
            val reader = DataReader { buf, offset, length ->
                raf.seek(readPosRef[0])
                val n = raf.read(buf, offset, length)
                if (n == -1) C.RESULT_END_OF_INPUT else {
                    readPosRef[0] += n
                    n
                }
            }
            val extractor = createMedia3Extractor(file, raf, readPosRef)

            var muxTrackId = -1
            var sampleCount = 0
            var maxSeenUs = -1L
            var syncStarted = !requireSyncStart || startUs == null || startUs <= 0L
            var stopReading = false
            var seekMap: SeekMap? = null
            val sampleBuf = ByteArrayOutputStream(64 * 1024)

            try {
                extractor.init(object : ExtractorOutput {
                    override fun track(id: Int, type: Int): TrackOutput {
                        if (type != targetTrackType || muxTrackId >= 0) {
                            return DiscardingTrackOutput()
                        }
                        return object : TrackOutput {
                            override fun format(format: Format) {
                                muxTrackId = muxer.addTrack(format)
                            }

                            override fun sampleData(
                                input: DataReader,
                                length: Int,
                                allowEndOfInput: Boolean,
                                sampleDataPart: Int,
                            ): Int {
                                val chunk = ByteArray(minOf(length, 64 * 1024))
                                var total = 0
                                while (total < length) {
                                    val n = input.read(chunk, 0, minOf(chunk.size, length - total))
                                    if (n == C.RESULT_END_OF_INPUT) {
                                        if (allowEndOfInput && total == 0) return C.RESULT_END_OF_INPUT
                                        throw EOFException("Unexpected end of media stream")
                                    }
                                    if (sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN) {
                                        sampleBuf.write(chunk, 0, n)
                                    }
                                    total += n
                                }
                                return total
                            }

                            private var scratch = ByteArray(16 * 1024)

                            override fun sampleData(
                                data: ParsableByteArray,
                                length: Int,
                                sampleDataPart: Int,
                            ) {
                                if (scratch.size < length) scratch = ByteArray(length)
                                data.readBytes(scratch, 0, length)
                                if (sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN) {
                                    sampleBuf.write(scratch, 0, length)
                                }
                            }

                            override fun sampleMetadata(
                                timeUs: Long,
                                flags: Int,
                                size: Int,
                                offset: Int,
                                cryptoData: TrackOutput.CryptoData?,
                            ) {
                                if (timeUs > maxSeenUs) maxSeenUs = timeUs
                                val all = sampleBuf.toByteArray()
                                sampleBuf.reset()
                                if (offset > 0 && all.size >= offset) {
                                    sampleBuf.write(all, all.size - offset, offset)
                                }
                                val payloadEnd = all.size - offset
                                val payloadStart = payloadEnd - size
                                if (muxTrackId < 0 || size <= 0 || payloadStart < 0) return

                                val baseUs = startUs ?: 0L
                                if (!syncStarted) {
                                    if ((flags and C.BUFFER_FLAG_KEY_FRAME) != 0 && timeUs >= baseUs) {
                                        syncStarted = true
                                    } else {
                                        return
                                    }
                                }
                                if (startUs != null && timeUs < baseUs) {
                                    return
                                }
                                if (endUs != null && timeUs > endUs) {
                                    if (timeUs > endUs + 2_000_000L) {
                                        stopReading = true
                                    }
                                    return
                                }

                                val outTimeUs = if (startUs != null) (timeUs - baseUs).coerceAtLeast(0L) else timeUs
                                val slice = ByteBuffer.wrap(all, payloadStart, size).slice()
                                muxer.writeSampleData(
                                    muxTrackId,
                                    slice,
                                    BufferInfo(outTimeUs, size, flags),
                                )
                                sampleCount++
                            }
                        }
                    }

                    override fun endTracks() {}
                    override fun seekMap(sm: SeekMap) {
                        seekMap = sm
                    }
                })

                readPosRef[0] = 0L
                var input: ExtractorInput = DefaultExtractorInput(reader, 0L, fileLen)
                val posHolder = PositionHolder()
                var seekApplied = startUs == null || startUs <= 0L
                while (!stopReading) {
                    if (!seekApplied) {
                        val sm = seekMap
                        val targetUs = startUs
                        if (sm != null && targetUs != null) {
                            seekApplied = true
                            if (sm.isSeekable) {
                                val sp = sm.getSeekPoints(targetUs)
                                if (sp.first.timeUs <= targetUs) {
                                    extractor.seek(sp.first.position, sp.first.timeUs)
                                    readPosRef[0] = sp.first.position
                                    input = DefaultExtractorInput(reader, readPosRef[0], fileLen)
                                    continue
                                }
                            }
                        }
                    }
                    val result = extractor.read(input, posHolder)
                    if (result == Extractor.RESULT_END_OF_INPUT) break
                    if (result == Extractor.RESULT_SEEK) {
                        readPosRef[0] = posHolder.position
                        input = DefaultExtractorInput(reader, readPosRef[0], fileLen)
                    }
                }
            } finally {
                runCatching { extractor.release() }
            }
            if (startUs != null && startUs > 0L) {
                require(maxSeenUs >= startUs) { "Start time exceeds media duration." }
            }
            return sampleCount
        }
    }

    private fun muxWithPlatform(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        clipStartSec: Int? = null,
        clipEndSec: Int? = null,
    ) {
        val clipStartUs = clipStartSec?.let { it.toLong() * 1_000_000L }
        val clipEndUs = clipEndSec?.let { it.toLong() * 1_000_000L }

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            if (audioFile.isFile && audioFile.length() > 0L) {
                audioExtractor.setDataSource(audioFile.absolutePath)
            }

            val videoTrackIndex = findTrack(videoExtractor, "video/")
            val audioTrackIndex = if (audioFile.isFile && audioFile.length() > 0L) {
                findTrack(audioExtractor, "audio/")
            } else {
                -1
            }
            require(videoTrackIndex >= 0) { "No video track found to mux." }

            videoExtractor.selectTrack(videoTrackIndex)
            val videoFormat = videoExtractor.getTrackFormat(videoTrackIndex)
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            require(videoMime in platformSupportedVideoMimes) {
                "Unsupported video codec for platform muxing: $videoMime"
            }

            var actualStartUs = 0L
            if (clipStartUs != null && clipEndUs != null) {
                if (clipStartUs > 0L) {
                    videoExtractor.seekTo(clipStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }
                actualStartUs = videoExtractor.sampleTime.coerceAtLeast(0L)
                require(actualStartUs <= clipEndUs) { "Start time exceeds video duration." }
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideoTrack = muxer.addTrack(videoFormat)

            var outAudioTrack = -1
            if (audioTrackIndex >= 0) {
                audioExtractor.selectTrack(audioTrackIndex)
                val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)
                val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                require(audioMime.startsWith("audio/mp4a") || audioMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                    "Unsupported audio codec for platform muxing: $audioMime"
                }
                if (clipStartUs != null && actualStartUs > 0L) {
                    audioExtractor.seekTo(actualStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }
                outAudioTrack = muxer.addTrack(audioFormat)
            }

            muxer.start()

            val bufferSize = maxBufferSize(videoFormat).coerceAtLeast(512 * 1024)
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()

            val (videoFrames, maxVideoTimeUs) = copySamples(
                extractor = videoExtractor,
                muxer = muxer,
                outTrack = outVideoTrack,
                buffer = buffer,
                info = info,
                startUs = if (clipStartUs != null) actualStartUs else null,
                endUs = clipEndUs,
            )
            if (clipStartUs != null && clipStartUs > 0L) {
                require(maxVideoTimeUs >= clipStartUs) { "Start time exceeds actual video duration." }
            }
            require(videoFrames > 0) { "No video samples written during mux." }

            if (outAudioTrack >= 0) {
                copySamples(
                    extractor = audioExtractor,
                    muxer = muxer,
                    outTrack = outAudioTrack,
                    buffer = buffer,
                    info = info,
                    startUs = if (clipStartUs != null) actualStartUs else null,
                    endUs = clipEndUs,
                )
            }

            muxer.stop()
            muxer.release()
            muxer = null

            require(outputFile.isFile && outputFile.length() > 1024L) {
                "Muxed output file is empty."
            }
        } catch (t: Throwable) {
            runCatching { muxer?.release() }
            muxer = null
            outputFile.delete()
            throw t
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun trimMp4WithPlatform(
        inputFile: File,
        outputFile: File,
        clipStartSec: Int,
        clipEndSec: Int,
    ) {
        muxWithPlatform(
            videoFile = inputFile,
            audioFile = inputFile,
            outputFile = outputFile,
            clipStartSec = clipStartSec,
            clipEndSec = clipEndSec,
        )
    }

    private fun trimAudioWithPlatform(
        inputFile: File,
        outputFile: File,
        clipStartSec: Int,
        clipEndSec: Int,
    ) {
        val clipStartUs = clipStartSec.toLong() * 1_000_000L
        val clipEndUs = clipEndSec.toLong() * 1_000_000L
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            audioExtractor.setDataSource(inputFile.absolutePath)
            val audioTrackIndex = findTrack(audioExtractor, "audio/")
            require(audioTrackIndex >= 0) { "No audio track found to trim." }

            audioExtractor.selectTrack(audioTrackIndex)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            require(audioMime.startsWith("audio/mp4a") || audioMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                "Unsupported audio codec for platform trimming: $audioMime"
            }

            if (clipStartUs > 0L) {
                audioExtractor.seekTo(clipStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferSize = maxBufferSize(audioFormat).coerceAtLeast(128 * 1024)
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            val (frames, maxTimeUs) = copySamples(
                extractor = audioExtractor,
                muxer = muxer,
                outTrack = outAudioTrack,
                buffer = buffer,
                info = info,
                startUs = clipStartUs,
                endUs = clipEndUs,
            )
            if (clipStartUs > 0L) {
                require(maxTimeUs >= clipStartUs) { "Start time exceeds audio duration." }
            }
            require(frames > 0) { "No audio samples written during trim." }

            muxer.stop()
            muxer.release()
            muxer = null
            require(outputFile.isFile && outputFile.length() > 256L) {
                "Trimmed audio output file is empty."
            }
        } catch (t: Throwable) {
            runCatching { muxer?.release() }
            muxer = null
            outputFile.delete()
            throw t
        } finally {
            runCatching { muxer?.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return i
        }
        return -1
    }

    private fun maxBufferSize(format: MediaFormat): Int =
        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
        } else {
            512 * 1024
        }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outTrack: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        startUs: Long? = null,
        endUs: Long? = null,
    ): Pair<Int, Long> {
        var count = 0
        var maxSeenUs = -1L
        val baseUs = startUs ?: 0L
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val sampleTimeUs = extractor.sampleTime
            if (sampleTimeUs > maxSeenUs) maxSeenUs = sampleTimeUs
            if (endUs != null && sampleTimeUs > endUs) {
                if (sampleTimeUs > endUs + 2_000_000L) break
                extractor.advance()
                continue
            }
            if (startUs == null || sampleTimeUs >= baseUs) {
                info.offset = 0
                info.size = size
                info.presentationTimeUs = if (startUs != null) (sampleTimeUs - baseUs).coerceAtLeast(0L) else sampleTimeUs.coerceAtLeast(0L)
                info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                    MediaCodec.BUFFER_FLAG_SYNC_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(outTrack, buffer, info)
                count++
            }
            extractor.advance()
        }
        return count to maxSeenUs
    }
}
