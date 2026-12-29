package io.github.cptmaverick_22.zardit.ffmpeg

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import java.io.File
import java.util.UUID

/**
 * Companion ContentProvider exposing safe, structured FFmpeg operations to Zardit.
 *
 * Uses a minimal custom arm64-v8a FFmpeg binary (`libffmpeg.so`) placed directly in
 * nativeLibraryDir (W^X / SELinux compliant on Android 7–17 without runtime extraction
 * or extra libraries).
 */
class FfmpegAddonProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context?.applicationContext ?: return failure("Missing addon context")
        val caller = callingPackage
        if (caller != MAIN_APP_PACKAGE_ID || !hasTrustedMainAppSignature(ctx)) {
            return failure("Unauthorized caller: ${caller ?: "unknown"}")
        }

        val bin = ffmpegBinary(ctx)
        if (!bin.isFile || !bin.canExecute()) {
            return failure("FFmpeg binary is missing or not executable")
        }

        return when (method) {
            METHOD_PING -> Bundle().apply {
                putBoolean(KEY_OK, true)
                putString(KEY_VERSION, BuildConfig.VERSION_NAME)
                val caps = buildList {
                    add("mp3")
                    add("mux")
                    if (supportsMovTextEncoder(bin)) add("embed_subtitles")
                    if (supportsDemuxer(bin, "ffmetadata")) add("embed_chapters")
                    if (supportsDemuxer(bin, "concat")) add("remove_segments")
                }.joinToString(",")
                putString(KEY_CAPABILITIES, caps)
            }
            METHOD_CONVERT_MP3 -> handleConvertMp3(ctx, bin, extras)
            METHOD_MUX_MP4 -> handleMuxMp4(ctx, bin, extras)
            METHOD_EMBED_SUBTITLES -> handleEmbedSubtitles(ctx, bin, extras)
            METHOD_EMBED_CHAPTERS -> handleEmbedChapters(ctx, bin, extras)
            METHOD_REMOVE_SEGMENTS -> handleRemoveSegments(ctx, bin, extras)
            else -> failure("Unsupported method: $method")
        }
    }

    private fun handleConvertMp3(ctx: Context, bin: File, extras: Bundle?): Bundle {
        if (extras == null) return failure("Missing conversion arguments")
        val inputUri = readUri(extras, KEY_INPUT_URI) ?: return failure("Missing input_uri")
        val outputUri = readUri(extras, KEY_OUTPUT_URI) ?: return failure("Missing output_uri")
        val coverUri = readUri(extras, KEY_COVER_URI)
        val rawBitrate = extras.getInt(KEY_BITRATE_KBPS, 192)
        val bitrate = if (rawBitrate in ALLOWED_BITRATES) rawBitrate else 192
        val title = sanitizeMetadata(extras.getString(KEY_TITLE))
        val artist = sanitizeMetadata(extras.getString(KEY_ARTIST))
        val clipStartSec = extras.getInt(KEY_CLIP_START_SEC, -1)
        val clipEndSec = extras.getInt(KEY_CLIP_END_SEC, -1)
        val hasClip = clipStartSec >= 0 && clipEndSec > clipStartSec
        val clipArgs = if (hasClip) {
            listOf("-ss", clipStartSec.toString(), "-t", (clipEndSec - clipStartSec).toString())
        } else {
            emptyList()
        }

        val workDir = File(ctx.cacheDir, "ffmpeg_work/${UUID.randomUUID()}").apply { mkdirs() }
        return try {
            val inputFile = File(workDir, "input.media")
            val outputFile = File(workDir, "output.mp3")
            copyFromUri(ctx, inputUri, inputFile)
            val coverFile = if (coverUri != null) {
                File(workDir, "cover.jpg").also { dst ->
                    runCatching { copyFromUri(ctx, coverUri, dst) }
                }.takeIf { it.isFile && it.length() > 64L }
            } else {
                null
            }

            var ok = false
            var lastLog = ""
            if (coverFile != null) {
                val cmdWithCover = buildList {
                    add(bin.absolutePath)
                    add("-y")
                    addAll(clipArgs)
                    addAll(listOf("-i", inputFile.absolutePath, "-i", coverFile.absolutePath))
                    addAll(listOf("-map", "0:a:0", "-map", "1:v:0"))
                    addAll(listOf("-c:a", "libmp3lame", "-b:a", "${bitrate}k"))
                    addAll(listOf("-c:v", "mjpeg", "-id3v2_version", "3"))
                    addAll(listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)"))
                    if (!title.isNullOrBlank()) addAll(listOf("-metadata", "title=$title"))
                    if (!artist.isNullOrBlank()) addAll(listOf("-metadata", "artist=$artist"))
                    add(outputFile.absolutePath)
                }
                val (exit, log) = execFfmpeg(cmdWithCover)
                lastLog = log
                ok = exit == 0 && outputFile.isFile && outputFile.length() >= 1024L
                if (!ok) outputFile.delete()
            }

            if (!ok) {
                val cmdAudioOnly = buildList {
                    add(bin.absolutePath)
                    add("-y")
                    addAll(clipArgs)
                    addAll(listOf("-i", inputFile.absolutePath, "-vn"))
                    addAll(listOf("-c:a", "libmp3lame", "-b:a", "${bitrate}k", "-id3v2_version", "3"))
                    if (!title.isNullOrBlank()) addAll(listOf("-metadata", "title=$title"))
                    if (!artist.isNullOrBlank()) addAll(listOf("-metadata", "artist=$artist"))
                    add(outputFile.absolutePath)
                }
                val (exit, log) = execFfmpeg(cmdAudioOnly)
                lastLog = log
                ok = exit == 0 && outputFile.isFile && outputFile.length() >= 1024L
            }

            if (!ok) {
                return failure("FFmpeg MP3 conversion failed: ${lastLog.takeLast(300)}")
            }

            copyToUri(ctx, outputFile, outputUri)
            Bundle().apply { putBoolean(KEY_OK, true) }
        } catch (t: Throwable) {
            failure(t.message ?: t::class.java.simpleName)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun handleMuxMp4(ctx: Context, bin: File, extras: Bundle?): Bundle {
        if (extras == null) return failure("Missing mux arguments")
        val videoUri = readUri(extras, KEY_VIDEO_URI) ?: return failure("Missing video_uri")
        val audioUri = readUri(extras, KEY_AUDIO_URI)
        val outputUri = readUri(extras, KEY_OUTPUT_URI) ?: return failure("Missing output_uri")

        val workDir = File(ctx.cacheDir, "ffmpeg_work/${UUID.randomUUID()}").apply { mkdirs() }
        return try {
            val videoFile = File(workDir, "video.media")
            val audioFile = if (audioUri != null) File(workDir, "audio.media") else null
            val outputFile = File(workDir, "muxed.mp4")

            copyFromUri(ctx, videoUri, videoFile)
            if (audioFile != null && audioUri != null) {
                copyFromUri(ctx, audioUri, audioFile)
            }

            val copyCmd = buildList {
                add(bin.absolutePath)
                addAll(listOf("-y", "-i", videoFile.absolutePath))
                if (audioFile != null) addAll(listOf("-i", audioFile.absolutePath))
                addAll(listOf("-c", "copy", "-movflags", "+faststart", outputFile.absolutePath))
            }
            var (exit, lastLog) = execFfmpeg(copyCmd)
            var ok = exit == 0 && outputFile.isFile && outputFile.length() >= 4096L

            // Fallback when container rejects Opus/Vorbis/etc. on stream copy: copy video, encode audio to AAC.
            if (!ok) {
                outputFile.delete()
                val compatCmd = buildList {
                    add(bin.absolutePath)
                    addAll(listOf("-y", "-i", videoFile.absolutePath))
                    if (audioFile != null) addAll(listOf("-i", audioFile.absolutePath))
                    addAll(listOf("-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", outputFile.absolutePath))
                }
                val retry = execFfmpeg(compatCmd)
                exit = retry.first
                lastLog = retry.second
                ok = exit == 0 && outputFile.isFile && outputFile.length() >= 4096L
            }

            if (!ok) {
                return failure("FFmpeg mux failed (exit=$exit): ${lastLog.takeLast(300)}")
            }

            copyToUri(ctx, outputFile, outputUri)
            Bundle().apply { putBoolean(KEY_OK, true) }
        } catch (t: Throwable) {
            failure(t.message ?: t::class.java.simpleName)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun handleEmbedSubtitles(ctx: Context, bin: File, extras: Bundle?): Bundle {
        if (extras == null) return failure("Missing subtitle embed arguments")
        val videoUri = readUri(extras, KEY_VIDEO_URI) ?: return failure("Missing video_uri")
        val outputUri = readUri(extras, KEY_OUTPUT_URI) ?: return failure("Missing output_uri")
        val subUris = readUriList(extras, KEY_SUBTITLE_URIS)
        if (subUris.isEmpty()) return failure("Missing subtitle_uris")
        val subExts = extras.getStringArrayList(KEY_SUBTITLE_EXTS).orEmpty()
        val subLangs = extras.getStringArrayList(KEY_SUBTITLE_LANGS).orEmpty()
        val subTitles = extras.getStringArrayList(KEY_SUBTITLE_TITLES).orEmpty()

        val workDir = File(ctx.cacheDir, "ffmpeg_work/${UUID.randomUUID()}").apply { mkdirs() }
        return try {
            val videoFile = File(workDir, "video.mp4")
            copyFromUri(ctx, videoUri, videoFile)
            val subFiles = mutableListOf<File>()
            subUris.forEachIndexed { idx, uri ->
                val rawExt = subExts.getOrNull(idx)?.trim()?.lowercase()?.ifBlank { "srt" } ?: "srt"
                val safeExt = rawExt.replace(Regex("[^a-z0-9]"), "").ifBlank { "srt" }
                val subFile = File(workDir, "sub_$idx.$safeExt")
                copyFromUri(ctx, uri, subFile)
                subFiles += subFile
            }
            val outputFile = File(workDir, "embedded.mp4")

            val cmd = buildList {
                add(bin.absolutePath)
                addAll(listOf("-y", "-i", videoFile.absolutePath))
                subFiles.forEach { addAll(listOf("-i", it.absolutePath)) }
                addAll(listOf("-map", "0:v", "-map", "0:a?"))
                subFiles.indices.forEach { idx ->
                    addAll(listOf("-map", "${idx + 1}:s:0"))
                }
                addAll(listOf("-c:v", "copy", "-c:a", "copy", "-c:s", "mov_text", "-movflags", "+faststart"))
                subFiles.indices.forEach { idx ->
                    val isoLang = sanitizeMetadata(subLangs.getOrNull(idx)) ?: "und"
                    val title = sanitizeMetadata(subTitles.getOrNull(idx))
                    addAll(listOf("-metadata:s:s:$idx", "language=$isoLang"))
                    if (!title.isNullOrBlank()) {
                        addAll(listOf("-metadata:s:s:$idx", "title=$title"))
                    }
                }
                add(outputFile.absolutePath)
            }

            val (exit, lastLog) = execFfmpeg(cmd)
            val ok = exit == 0 && outputFile.isFile && outputFile.length() >= 4096L
            if (!ok) {
                return failure("FFmpeg subtitle embed failed (exit=$exit): ${summarizeFfmpegError(lastLog)}")
            }
            copyToUri(ctx, outputFile, outputUri)
            Bundle().apply { putBoolean(KEY_OK, true) }
        } catch (t: Throwable) {
            failure(t.message ?: t::class.java.simpleName)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun handleEmbedChapters(ctx: Context, bin: File, extras: Bundle?): Bundle {
        if (extras == null) return failure("Missing chapter embed arguments")
        val mediaUri = readUri(extras, KEY_VIDEO_URI) ?: return failure("Missing video_uri")
        val metaUri = readUri(extras, KEY_METADATA_URI) ?: return failure("Missing metadata_uri")
        val outputUri = readUri(extras, KEY_OUTPUT_URI) ?: return failure("Missing output_uri")
        val rawExt = extras.getString(KEY_MEDIA_EXT)?.trim()?.lowercase()?.ifBlank { "mp4" } ?: "mp4"
        val safeExt = rawExt.replace(Regex("[^a-z0-9]"), "").ifBlank { "mp4" }
        val isMp4Like = safeExt in setOf("mp4", "m4a", "m4v", "mov")

        val workDir = File(ctx.cacheDir, "ffmpeg_work/${UUID.randomUUID()}").apply { mkdirs() }
        return try {
            val inFile = File(workDir, "input.$safeExt")
            val metaFile = File(workDir, "chapters.ffmeta")
            val outFile = File(workDir, "chaptered.$safeExt")
            copyFromUri(ctx, mediaUri, inFile)
            copyFromUri(ctx, metaUri, metaFile)

            val cmd = buildList {
                add(bin.absolutePath)
                addAll(listOf("-y", "-i", inFile.absolutePath, "-f", "ffmetadata", "-i", metaFile.absolutePath))
                addAll(listOf("-map", "0", "-map_metadata", "0", "-map_chapters", "1", "-c", "copy"))
                if (isMp4Like) addAll(listOf("-movflags", "+faststart"))
                add(outFile.absolutePath)
            }
            val (exit, lastLog) = execFfmpeg(cmd)
            val ok = exit == 0 && outFile.isFile && outFile.length() >= 1024L
            if (!ok) {
                return failure("FFmpeg chapter embed failed (exit=$exit): ${summarizeFfmpegError(lastLog)}")
            }
            copyToUri(ctx, outFile, outputUri)
            Bundle().apply { putBoolean(KEY_OK, true) }
        } catch (t: Throwable) {
            failure(t.message ?: t::class.java.simpleName)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun handleRemoveSegments(ctx: Context, bin: File, extras: Bundle?): Bundle {
        if (extras == null) return failure("Missing segment removal arguments")
        val mediaUri = readUri(extras, KEY_VIDEO_URI) ?: return failure("Missing video_uri")
        val outputUri = readUri(extras, KEY_OUTPUT_URI) ?: return failure("Missing output_uri")
        val metaUri = readUri(extras, KEY_METADATA_URI)
        val rawRanges = extras.getStringArrayList(KEY_KEEP_RANGES).orEmpty()
        val rawExt = extras.getString(KEY_MEDIA_EXT)?.trim()?.lowercase()?.ifBlank { "mp4" } ?: "mp4"
        val safeExt = rawExt.replace(Regex("[^a-z0-9]"), "").ifBlank { "mp4" }
        val isMp4Like = safeExt in setOf("mp4", "m4a", "m4v", "mov")

        val ranges = rawRanges.mapNotNull { entry ->
            val parts = entry.split(',')
            if (parts.size != 2) return@mapNotNull null
            val s = parts[0].toDoubleOrNull() ?: return@mapNotNull null
            val e = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            if (s < 0.0 || e <= s) return@mapNotNull null
            s to e
        }
        if (ranges.isEmpty()) return failure("No valid keep ranges supplied")

        val workDir = File(ctx.cacheDir, "ffmpeg_work/${UUID.randomUUID()}").apply { mkdirs() }
        return try {
            val inFile = File(workDir, "input.$safeExt")
            copyFromUri(ctx, mediaUri, inFile)

            val segFiles = mutableListOf<File>()
            ranges.forEachIndexed { idx, (startSec, endSec) ->
                val segFile = File(workDir, "seg_$idx.$safeExt")
                val cutCmd = listOf(
                    bin.absolutePath, "-y",
                    "-ss", "%.3f".format(java.util.Locale.US, startSec),
                    "-to", "%.3f".format(java.util.Locale.US, endSec),
                    "-i", inFile.absolutePath,
                    "-map", "0", "-c", "copy", "-avoid_negative_ts", "make_zero",
                    segFile.absolutePath,
                )
                val (exit, log) = execFfmpeg(cutCmd)
                if (exit != 0 || !segFile.isFile || segFile.length() < 512L) {
                    return failure("FFmpeg segment cut failed (exit=$exit): ${summarizeFfmpegError(log)}")
                }
                segFiles += segFile
            }

            val concatList = File(workDir, "concat.txt")
            concatList.writeText(
                segFiles.joinToString("\n") { seg ->
                    "file '${seg.absolutePath.replace("'", "'\\''")}'"
                },
                Charsets.UTF_8,
            )

            val outFile = File(workDir, "trimmed.$safeExt")
            val metaFile = if (metaUri != null) {
                File(workDir, "chapters.ffmeta").also { dst ->
                    runCatching { copyFromUri(ctx, metaUri, dst) }
                }.takeIf { it.isFile && it.length() > 0L }
            } else {
                null
            }

            val concatCmd = buildList {
                add(bin.absolutePath)
                addAll(listOf("-y", "-f", "concat", "-safe", "0", "-i", concatList.absolutePath))
                if (metaFile != null) {
                    addAll(listOf("-f", "ffmetadata", "-i", metaFile.absolutePath))
                    addAll(listOf("-map", "0", "-map_metadata", "0", "-map_chapters", "1"))
                } else {
                    addAll(listOf("-map", "0"))
                }
                addAll(listOf("-c", "copy"))
                if (isMp4Like) addAll(listOf("-movflags", "+faststart"))
                add(outFile.absolutePath)
            }
            val (exit, log) = execFfmpeg(concatCmd)
            val ok = exit == 0 && outFile.isFile && outFile.length() >= 1024L
            if (!ok) {
                return failure("FFmpeg segment concat failed (exit=$exit): ${summarizeFfmpegError(log)}")
            }
            copyToUri(ctx, outFile, outputUri)
            Bundle().apply { putBoolean(KEY_OK, true) }
        } catch (t: Throwable) {
            failure(t.message ?: t::class.java.simpleName)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun ffmpegBinary(ctx: Context): File =
        File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    private fun supportsDemuxer(bin: File, name: String): Boolean {
        cachedDemuxers[name]?.let { return it }
        val supported = runCatching {
            val (exit, out) = execFfmpeg(listOf(bin.absolutePath, "-hide_banner", "-demuxers"))
            val rx = Regex("""(?m)^\s*D\S*\s+${Regex.escape(name)}\b""")
            exit == 0 && rx.containsMatchIn(out)
        }.getOrDefault(false)
        cachedDemuxers[name] = supported
        return supported
    }

    private fun supportsMovTextEncoder(bin: File): Boolean {
        cachedSupportsMovText?.let { return it }
        val supported = runCatching {
            val (exit, out) = execFfmpeg(listOf(bin.absolutePath, "-hide_banner", "-encoders"))
            exit == 0 && MOV_TEXT_ENCODER_REGEX.containsMatchIn(out)
        }.getOrDefault(false)
        cachedSupportsMovText = supported
        return supported
    }

    private fun summarizeFfmpegError(rawOutput: String): String {
        val cleaned = rawOutput.lineSequence()
            .map { line ->
                line.replace(FFMPEG_PTR_TAG_REGEX, "")
                    .replace(FFMPEG_WORK_PATH_REGEX, "")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .toList()
        val keyLines = cleaned.filter { line ->
            val lower = line.lowercase()
            "unknown encoder" in lower ||
                "encoder not found" in lower ||
                "error" in lower ||
                "invalid" in lower ||
                "unsupported" in lower ||
                "failed" in lower
        }
        val chosen = (if (keyLines.isNotEmpty()) keyLines else cleaned).takeLast(3)
        return chosen.joinToString(" · ").take(240).ifBlank { "Unknown FFmpeg error" }
    }

    private fun execFfmpeg(args: List<String>): Pair<Int, String> {
        val proc = ProcessBuilder(args).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().use { it.readText() }
        val exit = proc.waitFor()
        return exit to output
    }

    @Suppress("DEPRECATION")
    private fun hasTrustedMainAppSignature(ctx: Context): Boolean = runCatching {
        ctx.packageManager.checkSignatures(ctx.packageName, MAIN_APP_PACKAGE_ID) == PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)

    private fun isAllowedSharedUri(uri: Uri): Boolean =
        uri.scheme.equals("content", ignoreCase = true) &&
            uri.authority == "$MAIN_APP_PACKAGE_ID.fileprovider"

    private fun copyFromUri(ctx: Context, uri: Uri, dst: File) {
        if (!isAllowedSharedUri(uri)) {
            throw SecurityException("Refused untrusted input URI.")
        }
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            dst.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not open input URI")
    }

    private fun copyToUri(ctx: Context, src: File, uri: Uri) {
        if (!isAllowedSharedUri(uri)) {
            throw SecurityException("Refused untrusted output URI.")
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            src.inputStream().use { input -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not open output URI")
    }

    @Suppress("DEPRECATION")
    private fun readUri(bundle: Bundle, key: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelable(key, Uri::class.java)
        } else {
            bundle.getParcelable(key)
        }

    @Suppress("DEPRECATION")
    private fun readUriList(bundle: Bundle, key: String): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            bundle.getParcelableArrayList(key, Uri::class.java).orEmpty()
        } else {
            bundle.getParcelableArrayList<Uri>(key).orEmpty()
        }

    private fun sanitizeMetadata(raw: String?): String? =
        raw?.replace(Regex("[\\u0000-\\u001F]"), " ")?.trim()?.take(180)?.ifBlank { null }

    private fun failure(message: String): Bundle = Bundle().apply {
        putBoolean(KEY_OK, false)
        putString(KEY_ERROR, message)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val MAIN_APP_PACKAGE_ID = "io.github.cptmaverick_22.zardit"
        const val METHOD_PING = "ping"
        const val METHOD_CONVERT_MP3 = "convert_mp3"
        const val METHOD_MUX_MP4 = "mux_mp4"
        const val METHOD_EMBED_SUBTITLES = "embed_subtitles"
        const val METHOD_EMBED_CHAPTERS = "embed_chapters"
        const val METHOD_REMOVE_SEGMENTS = "remove_segments"

        const val KEY_OK = "ok"
        const val KEY_ERROR = "error"
        const val KEY_VERSION = "version"
        const val KEY_CAPABILITIES = "capabilities"
        const val KEY_INPUT_URI = "input_uri"
        const val KEY_COVER_URI = "cover_uri"
        const val KEY_OUTPUT_URI = "output_uri"
        const val KEY_VIDEO_URI = "video_uri"
        const val KEY_AUDIO_URI = "audio_uri"
        const val KEY_METADATA_URI = "metadata_uri"
        const val KEY_MEDIA_EXT = "media_ext"
        const val KEY_KEEP_RANGES = "keep_ranges"
        const val KEY_BITRATE_KBPS = "bitrate_kbps"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_SUBTITLE_URIS = "subtitle_uris"
        const val KEY_SUBTITLE_EXTS = "subtitle_exts"
        const val KEY_SUBTITLE_LANGS = "subtitle_langs"
        const val KEY_SUBTITLE_TITLES = "subtitle_titles"
        const val KEY_CLIP_START_SEC = "clip_start_sec"
        const val KEY_CLIP_END_SEC = "clip_end_sec"

        private val ALLOWED_BITRATES = setOf(128, 192, 256, 320)
        private val MOV_TEXT_ENCODER_REGEX = Regex("""(?m)^\s*S\S*\s+mov_text\b""")
        private val FFMPEG_PTR_TAG_REGEX = Regex("""\[[^\]]*@\s*0x[0-9a-fA-F]+\]\s*""")
        private val FFMPEG_WORK_PATH_REGEX = Regex("""/data/(?:user/\d+|data)/[^/\s]+/cache/ffmpeg_work/[^/\s]+/""")

        @Volatile
        private var cachedSupportsMovText: Boolean? = null

        private val cachedDemuxers = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    }
}
