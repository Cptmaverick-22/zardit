package io.github.cptmaverick_22.zardit.downloader

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.FileProvider
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import org.json.JSONObject

data class FfmpegAddonAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val tagName: String,
)

sealed interface FfmpegAddonAvailability {
    data class Available(val asset: FfmpegAddonAsset) : FfmpegAddonAvailability
    data class NotPublished(val message: String) : FfmpegAddonAvailability
}

data class FfmpegEmbedResult(
    val ok: Boolean,
    val error: String? = null,
)

data class FfmpegSubtitleInput(
    val file: File,
    val isoLang: String,
    val title: String,
)

/**
 * Manages the optional Zardit FFmpeg companion plugin APK (`io.github.cptmaverick_22.zardit.ffmpeg`).
 *
 * Distributing FFmpeg as an on-demand companion APK keeps the base Zardit APK slim (~41 MB),
 * remains W^X / SELinux compliant on Android 10–17 (binaries live inside the addon's
 * read-only nativeLibraryDir), and lets users install or completely uninstall it cleanly.
 */
object FfmpegAddonManager {

    const val ADDON_PACKAGE_ID = "io.github.cptmaverick_22.zardit.ffmpeg"
    const val ADDON_AUTHORITY = "io.github.cptmaverick_22.zardit.ffmpeg.provider"

    private const val METHOD_PING = "ping"
    private const val METHOD_CONVERT_MP3 = "convert_mp3"
    private const val METHOD_MUX_MP4 = "mux_mp4"
    private const val METHOD_EMBED_SUBTITLES = "embed_subtitles"
    private const val METHOD_EMBED_CHAPTERS = "embed_chapters"
    private const val METHOD_REMOVE_SEGMENTS = "remove_segments"

    private const val KEY_OK = "ok"
    private const val KEY_ERROR = "error"
    private const val KEY_CAPABILITIES = "capabilities"
    private const val KEY_INPUT_URI = "input_uri"
    private const val KEY_COVER_URI = "cover_uri"
    private const val KEY_OUTPUT_URI = "output_uri"
    private const val KEY_VIDEO_URI = "video_uri"
    private const val KEY_AUDIO_URI = "audio_uri"
    private const val KEY_METADATA_URI = "metadata_uri"
    private const val KEY_MEDIA_EXT = "media_ext"
    private const val KEY_KEEP_RANGES = "keep_ranges"
    private const val KEY_BITRATE_KBPS = "bitrate_kbps"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_SUBTITLE_URIS = "subtitle_uris"
    private const val KEY_SUBTITLE_EXTS = "subtitle_exts"
    private const val KEY_SUBTITLE_LANGS = "subtitle_langs"
    private const val KEY_SUBTITLE_TITLES = "subtitle_titles"
    private const val KEY_CLIP_START_SEC = "clip_start_sec"
    private const val KEY_CLIP_END_SEC = "clip_end_sec"

    private const val RELEASES_LATEST_URL = "https://api.github.com/repos/Cptmaverick-22/zardit/releases/latest"
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_SUMS_BYTES = 128 * 1024
    private const val MIN_APK_BYTES = 512 * 1024L
    private const val MAX_APK_BYTES = 150 * 1024 * 1024L

    fun isInstalled(context: Context): Boolean {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(ADDON_PACKAGE_ID, 0) }.getOrNull() ?: return false
        return info.enabled
    }

    fun supportsSubtitleEmbedding(context: Context): Boolean =
        hasCapability(context, "embed_subtitles")

    fun supportsChapterEmbedding(context: Context): Boolean =
        hasCapability(context, "embed_chapters")

    fun supportsSegmentRemoval(context: Context): Boolean =
        hasCapability(context, "remove_segments")

    private fun hasCapability(context: Context, capability: String): Boolean {
        if (!isInstalled(context) || !hasTrustedAddonSignature(context)) return false
        return runCatching {
            val res = context.contentResolver.call(
                Uri.parse("content://$ADDON_AUTHORITY"),
                METHOD_PING,
                null,
                null,
            ) ?: return@runCatching false
            if (!res.getBoolean(KEY_OK, false)) return@runCatching false
            val caps = res.getString(KEY_CAPABILITIES).orEmpty()
            capability in caps.split(',')
        }.getOrDefault(false)
    }

    private fun hasTrustedAddonSignature(context: Context): Boolean = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.checkSignatures(context.packageName, ADDON_PACKAGE_ID) == PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)

    fun installedSizeBytes(context: Context): Long? {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(ADDON_PACKAGE_ID, 0) }.getOrNull() ?: return null
        val apkBytes = info.sourceDir?.let(::File)?.takeIf { it.isFile }?.length() ?: 0L
        val libBytes = info.nativeLibraryDir?.let(::File)
            ?.takeIf { it.isDirectory }
            ?.walkTopDown()
            ?.filter { it.isFile }
            ?.sumOf { it.length() }
            ?: 0L
        val total = apkBytes + libBytes
        return total.takeIf { it > 0L }
    }

    fun launchUninstall(context: Context): Boolean {
        if (!isInstalled(context)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$ADDON_PACKAGE_ID")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun checkAvailability(timeoutMs: Int = 12_000): FfmpegAddonAvailability {
        val release = JSONObject(
            AppUpdater.readBoundedText(RELEASES_LATEST_URL, "application/vnd.github+json", MAX_JSON_BYTES, timeoutMs),
        )
        val tagName = release.optString("tag_name").trim().ifBlank { "latest" }
        val assetsArr = release.optJSONArray("assets")
            ?: return FfmpegAddonAvailability.NotPublished("FFmpeg addon APK is not published for $tagName yet.")

        var sumsUrl = ""
        val candidates = mutableListOf<JSONObject>()
        for (i in 0 until assetsArr.length()) {
            val obj = assetsArr.optJSONObject(i) ?: continue
            val name = obj.optString("name")
            if (name == "SHA256SUMS.txt") {
                sumsUrl = obj.optString("browser_download_url")
            } else if (isMatchingFfmpegAssetName(name)) {
                candidates += obj
            }
        }

        val chosen = selectBestAddonAsset(candidates)
            ?: return FfmpegAddonAvailability.NotPublished(
                "Optional FFmpeg addon APK is not published in release $tagName yet. Base MP4/M4A/image features already work without it.",
            )

        if (sumsUrl.isBlank()) {
            return FfmpegAddonAvailability.NotPublished("Release $tagName is missing SHA256SUMS.txt for verification.")
        }

        val sumsText = AppUpdater.readBoundedText(sumsUrl, "text/plain", MAX_SUMS_BYTES, timeoutMs)
        val checksums = AppUpdater.parseSha256Sums(sumsText)
        val name = chosen.optString("name")
        val downloadUrl = chosen.optString("browser_download_url")
        val sha = checksums[name]
            ?: return FfmpegAddonAvailability.NotPublished("Missing SHA-256 digest for $name in SHA256SUMS.txt.")

        if (!AppUpdater.isTrustedAppUrl(downloadUrl)) {
            return FfmpegAddonAvailability.NotPublished("Untrusted FFmpeg addon URL.")
        }

        return FfmpegAddonAvailability.Available(
            FfmpegAddonAsset(
                name = name,
                downloadUrl = downloadUrl,
                sizeBytes = chosen.optLong("size", 0L),
                sha256 = sha,
                tagName = tagName,
            ),
        )
    }

    fun downloadAndVerifyApk(
        context: Context,
        asset: FfmpegAddonAsset,
        onProgress: (Int) -> Unit = {},
    ): File {
        require(AppUpdater.isTrustedAppUrl(asset.downloadUrl)) { "Untrusted download URL." }
        val dir = File(context.cacheDir, "ffmpeg_addon_updates").apply { mkdirs() }
        val target = File(dir, asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val part = File(dir, "${target.name}.part")
        part.delete()

        val digest = MessageDigest.getInstance("SHA-256")
        val conn = AppUpdater.openTrustedConnection(asset.downloadUrl, "*/*", 45_000)
        try {
            val total = asset.sizeBytes.takeIf { it > 0L } ?: conn.contentLengthLong
            var downloaded = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        downloaded += n
                        if (downloaded > MAX_APK_BYTES) {
                            throw IOException("FFmpeg addon APK exceeded maximum allowed size.")
                        }
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                        if (total > 0L) {
                            onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 99))
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actualSha.equals(asset.sha256, ignoreCase = true)) {
            part.delete()
            throw SecurityException("SHA-256 verification failed for ${asset.name}.")
        }
        if (part.length() < MIN_APK_BYTES) {
            part.delete()
            throw IOException("Downloaded FFmpeg addon APK looks incomplete.")
        }

        target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        onProgress(100)
        return target
    }

    fun convertAudioToMp3(
        context: Context,
        inputFile: File,
        outputMp3: File,
        bitrateKbps: Int = 192,
        coverFile: File? = null,
        title: String? = null,
        artist: String? = null,
        clipStartSec: Int? = null,
        clipEndSec: Int? = null,
    ): Boolean {
        if (!isInstalled(context) || !hasTrustedAddonSignature(context) || !inputFile.isFile) return false
        val ipcDir = File(context.cacheDir, "ffmpeg_ipc/${UUID.randomUUID()}").apply { mkdirs() }
        val grantedUris = mutableListOf<Uri>()
        return try {
            val sharedIn = File(ipcDir, "in.media").also { inputFile.copyTo(it, overwrite = true) }
            val sharedOut = File(ipcDir, "out.mp3").apply { createNewFile() }
            val authority = "${context.packageName}.fileprovider"

            val inUri = FileProvider.getUriForFile(context, authority, sharedIn).also {
                context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                grantedUris += it
            }
            val outUri = FileProvider.getUriForFile(context, authority, sharedOut).also {
                context.grantUriPermission(
                    ADDON_PACKAGE_ID,
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                grantedUris += it
            }
            val coverUri = if (coverFile != null && coverFile.isFile && coverFile.length() > 64L) {
                val sharedCover = File(ipcDir, "cover.jpg").also { coverFile.copyTo(it, overwrite = true) }
                FileProvider.getUriForFile(context, authority, sharedCover).also {
                    context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    grantedUris += it
                }
            } else {
                null
            }

            val extras = Bundle().apply {
                putParcelable(KEY_INPUT_URI, inUri)
                putParcelable(KEY_OUTPUT_URI, outUri)
                coverUri?.let { putParcelable(KEY_COVER_URI, it) }
                putInt(KEY_BITRATE_KBPS, bitrateKbps)
                title?.let { putString(KEY_TITLE, it) }
                artist?.let { putString(KEY_ARTIST, it) }
                if (clipStartSec != null && clipEndSec != null && clipStartSec >= 0 && clipEndSec > clipStartSec) {
                    putInt(KEY_CLIP_START_SEC, clipStartSec)
                    putInt(KEY_CLIP_END_SEC, clipEndSec)
                }
            }
            val res = context.contentResolver.call(
                Uri.parse("content://$ADDON_AUTHORITY"),
                METHOD_CONVERT_MP3,
                null,
                extras,
            )
            if (res?.getBoolean(KEY_OK, false) == true && sharedOut.isFile && sharedOut.length() >= 1024L) {
                sharedOut.copyTo(outputMp3, overwrite = true)
                true
            } else {
                val err = res?.getString(KEY_ERROR) ?: "No response from FFmpeg addon"
                DiagnosticLog.log("FfmpegMp3Err", err)
                false
            }
        } catch (t: Throwable) {
            DiagnosticLog.log("FfmpegMp3Err", t.message ?: t::class.java.simpleName)
            false
        } finally {
            grantedUris.forEach { uri ->
                runCatching { context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            }
            ipcDir.deleteRecursively()
        }
    }

    fun muxToMp4(
        context: Context,
        videoFile: File,
        audioFile: File?,
        outputMp4: File,
    ): Boolean {
        if (!isInstalled(context) || !hasTrustedAddonSignature(context) || !videoFile.isFile) return false
        val ipcDir = File(context.cacheDir, "ffmpeg_ipc/${UUID.randomUUID()}").apply { mkdirs() }
        val grantedUris = mutableListOf<Uri>()
        return try {
            val sharedVideo = File(ipcDir, "video.media").also { videoFile.copyTo(it, overwrite = true) }
            val sharedOut = File(ipcDir, "out.mp4").apply { createNewFile() }
            val authority = "${context.packageName}.fileprovider"

            val videoUri = FileProvider.getUriForFile(context, authority, sharedVideo).also {
                context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                grantedUris += it
            }
            val audioUri = if (audioFile != null && audioFile.isFile && audioFile.length() > 256L) {
                val sharedAudio = File(ipcDir, "audio.media").also { audioFile.copyTo(it, overwrite = true) }
                FileProvider.getUriForFile(context, authority, sharedAudio).also {
                    context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    grantedUris += it
                }
            } else {
                null
            }
            val outUri = FileProvider.getUriForFile(context, authority, sharedOut).also {
                context.grantUriPermission(
                    ADDON_PACKAGE_ID,
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                grantedUris += it
            }

            val extras = Bundle().apply {
                putParcelable(KEY_VIDEO_URI, videoUri)
                audioUri?.let { putParcelable(KEY_AUDIO_URI, it) }
                putParcelable(KEY_OUTPUT_URI, outUri)
            }
            val res = context.contentResolver.call(
                Uri.parse("content://$ADDON_AUTHORITY"),
                METHOD_MUX_MP4,
                null,
                extras,
            )
            if (res?.getBoolean(KEY_OK, false) == true && sharedOut.isFile && sharedOut.length() >= 4096L) {
                sharedOut.copyTo(outputMp4, overwrite = true)
                true
            } else {
                val err = res?.getString(KEY_ERROR) ?: "No response from FFmpeg addon"
                DiagnosticLog.log("FfmpegMuxErr", err)
                false
            }
        } catch (t: Throwable) {
            DiagnosticLog.log("FfmpegMuxErr", t.message ?: t::class.java.simpleName)
            false
        } finally {
            grantedUris.forEach { uri ->
                runCatching { context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            }
            ipcDir.deleteRecursively()
        }
    }

    fun embedSubtitlesInMp4(
        context: Context,
        videoFile: File,
        subtitles: List<FfmpegSubtitleInput>,
        outputMp4: File,
    ): FfmpegEmbedResult {
        if (!isInstalled(context)) {
            return FfmpegEmbedResult(
                false,
                "FFmpeg Addon is required to embed subtitles in MP4. Install it in Settings.",
            )
        }
        if (!hasTrustedAddonSignature(context)) {
            return FfmpegEmbedResult(false, "FFmpeg Addon signature check failed.")
        }
        if (!videoFile.isFile || subtitles.isEmpty()) {
            return FfmpegEmbedResult(false, "Missing video or subtitle inputs.")
        }
        val ipcDir = File(context.cacheDir, "ffmpeg_ipc/${UUID.randomUUID()}").apply { mkdirs() }
        val grantedUris = mutableListOf<Uri>()
        return try {
            val sharedVideo = File(ipcDir, "video.mp4").also { videoFile.copyTo(it, overwrite = true) }
            val sharedOut = File(ipcDir, "out.mp4").apply { createNewFile() }
            val authority = "${context.packageName}.fileprovider"

            val videoUri = FileProvider.getUriForFile(context, authority, sharedVideo).also {
                context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                grantedUris += it
            }
            val outUri = FileProvider.getUriForFile(context, authority, sharedOut).also {
                context.grantUriPermission(
                    ADDON_PACKAGE_ID,
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                grantedUris += it
            }

            val subUris = ArrayList<Uri>()
            val subExts = ArrayList<String>()
            val subLangs = ArrayList<String>()
            val subTitles = ArrayList<String>()

            subtitles.forEachIndexed { idx, sub ->
                if (!sub.file.isFile || sub.file.length() == 0L) return@forEachIndexed
                val ext = sub.file.extension.lowercase(Locale.US).ifBlank { "srt" }
                val sharedSub = File(ipcDir, "sub_$idx.$ext").also { sub.file.copyTo(it, overwrite = true) }
                val subUri = FileProvider.getUriForFile(context, authority, sharedSub).also {
                    context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    grantedUris += it
                }
                subUris += subUri
                subExts += ext
                subLangs += sub.isoLang.ifBlank { "und" }
                subTitles += sub.title
            }
            if (subUris.isEmpty()) {
                return FfmpegEmbedResult(false, "No valid subtitle files to embed.")
            }

            val extras = Bundle().apply {
                putParcelable(KEY_VIDEO_URI, videoUri)
                putParcelable(KEY_OUTPUT_URI, outUri)
                putParcelableArrayList(KEY_SUBTITLE_URIS, subUris)
                putStringArrayList(KEY_SUBTITLE_EXTS, subExts)
                putStringArrayList(KEY_SUBTITLE_LANGS, subLangs)
                putStringArrayList(KEY_SUBTITLE_TITLES, subTitles)
            }
            val res = context.contentResolver.call(
                Uri.parse("content://$ADDON_AUTHORITY"),
                METHOD_EMBED_SUBTITLES,
                null,
                extras,
            )
            if (res?.getBoolean(KEY_OK, false) == true && sharedOut.isFile && sharedOut.length() >= 4096L) {
                sharedOut.copyTo(outputMp4, overwrite = true)
                FfmpegEmbedResult(true)
            } else {
                val rawErr = res?.getString(KEY_ERROR)
                val friendlyErr = friendlyEmbedError(rawErr)
                DiagnosticLog.log("FfmpegSubEmbedErr", rawErr ?: friendlyErr)
                FfmpegEmbedResult(false, friendlyErr)
            }
        } catch (t: Throwable) {
            val msg = t.message ?: t::class.java.simpleName
            DiagnosticLog.log("FfmpegSubEmbedErr", msg)
            FfmpegEmbedResult(false, msg)
        } finally {
            grantedUris.forEach { uri ->
                runCatching {
                    context.revokeUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
            ipcDir.deleteRecursively()
        }
    }

    fun embedChaptersInMedia(
        context: Context,
        mediaFile: File,
        ffmetadata: String,
        outputFile: File,
    ): FfmpegEmbedResult {
        if (!isInstalled(context)) {
            return FfmpegEmbedResult(false, "FFmpeg Addon is required to embed chapters.")
        }
        if (!hasTrustedAddonSignature(context)) {
            return FfmpegEmbedResult(false, "FFmpeg Addon signature check failed.")
        }
        if (!mediaFile.isFile || ffmetadata.isBlank()) {
            return FfmpegEmbedResult(false, "Missing media or chapter metadata.")
        }
        val ipcDir = File(context.cacheDir, "ffmpeg_ipc/${UUID.randomUUID()}").apply { mkdirs() }
        val grantedUris = mutableListOf<Uri>()
        return try {
            val ext = mediaFile.extension.lowercase(Locale.US).ifBlank { "mp4" }
            val sharedIn = File(ipcDir, "in.$ext").also { mediaFile.copyTo(it, overwrite = true) }
            val sharedMeta = File(ipcDir, "chapters.ffmeta").apply { writeText(ffmetadata, Charsets.UTF_8) }
            val sharedOut = File(ipcDir, "out.$ext").apply { createNewFile() }
            val authority = "${context.packageName}.fileprovider"

            val inUri = FileProvider.getUriForFile(context, authority, sharedIn).also {
                context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                grantedUris += it
            }
            val metaUri = FileProvider.getUriForFile(context, authority, sharedMeta).also {
                context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                grantedUris += it
            }
            val outUri = FileProvider.getUriForFile(context, authority, sharedOut).also {
                context.grantUriPermission(
                    ADDON_PACKAGE_ID,
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                grantedUris += it
            }

            val extras = Bundle().apply {
                putParcelable(KEY_VIDEO_URI, inUri)
                putParcelable(KEY_METADATA_URI, metaUri)
                putParcelable(KEY_OUTPUT_URI, outUri)
                putString(KEY_MEDIA_EXT, ext)
            }
            val res = context.contentResolver.call(
                Uri.parse("content://$ADDON_AUTHORITY"),
                METHOD_EMBED_CHAPTERS,
                null,
                extras,
            )
            if (res?.getBoolean(KEY_OK, false) == true && sharedOut.isFile && sharedOut.length() >= 1024L) {
                sharedOut.copyTo(outputFile, overwrite = true)
                FfmpegEmbedResult(true)
            } else {
                val err = res?.getString(KEY_ERROR) ?: "No response from FFmpeg addon"
                DiagnosticLog.log("FfmpegChaptersErr", err)
                FfmpegEmbedResult(false, err)
            }
        } catch (t: Throwable) {
            val msg = t.message ?: t::class.java.simpleName
            DiagnosticLog.log("FfmpegChaptersErr", msg)
            FfmpegEmbedResult(false, msg)
        } finally {
            grantedUris.forEach { uri ->
                runCatching {
                    context.revokeUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
            ipcDir.deleteRecursively()
        }
    }

    fun removeSegmentsFromMedia(
        context: Context,
        mediaFile: File,
        keepRanges: List<TimeRange>,
        outputFile: File,
        shiftedFfmetadata: String? = null,
    ): FfmpegEmbedResult {
        if (!isInstalled(context)) {
            return FfmpegEmbedResult(false, "FFmpeg Addon is required to remove SponsorBlock segments.")
        }
        if (!hasTrustedAddonSignature(context)) {
            return FfmpegEmbedResult(false, "FFmpeg Addon signature check failed.")
        }
        if (!mediaFile.isFile || keepRanges.isEmpty()) {
            return FfmpegEmbedResult(false, "Missing media or keep ranges.")
        }
        val ipcDir = File(context.cacheDir, "ffmpeg_ipc/${UUID.randomUUID()}").apply { mkdirs() }
        val grantedUris = mutableListOf<Uri>()
        return try {
            val ext = mediaFile.extension.lowercase(Locale.US).ifBlank { "mp4" }
            val sharedIn = File(ipcDir, "in.$ext").also { mediaFile.copyTo(it, overwrite = true) }
            val sharedOut = File(ipcDir, "out.$ext").apply { createNewFile() }
            val authority = "${context.packageName}.fileprovider"

            val inUri = FileProvider.getUriForFile(context, authority, sharedIn).also {
                context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                grantedUris += it
            }
            val metaUri = if (!shiftedFfmetadata.isNullOrBlank()) {
                val sharedMeta = File(ipcDir, "chapters.ffmeta").apply { writeText(shiftedFfmetadata, Charsets.UTF_8) }
                FileProvider.getUriForFile(context, authority, sharedMeta).also {
                    context.grantUriPermission(ADDON_PACKAGE_ID, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    grantedUris += it
                }
            } else {
                null
            }
            val outUri = FileProvider.getUriForFile(context, authority, sharedOut).also {
                context.grantUriPermission(
                    ADDON_PACKAGE_ID,
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                grantedUris += it
            }

            val extras = Bundle().apply {
                putParcelable(KEY_VIDEO_URI, inUri)
                putParcelable(KEY_OUTPUT_URI, outUri)
                metaUri?.let { putParcelable(KEY_METADATA_URI, it) }
                putString(KEY_MEDIA_EXT, ext)
                putStringArrayList(KEY_KEEP_RANGES, ChapterHelper.encodeKeepRanges(keepRanges))
            }
            val res = context.contentResolver.call(
                Uri.parse("content://$ADDON_AUTHORITY"),
                METHOD_REMOVE_SEGMENTS,
                null,
                extras,
            )
            if (res?.getBoolean(KEY_OK, false) == true && sharedOut.isFile && sharedOut.length() >= 1024L) {
                sharedOut.copyTo(outputFile, overwrite = true)
                FfmpegEmbedResult(true)
            } else {
                val err = res?.getString(KEY_ERROR) ?: "No response from FFmpeg addon"
                DiagnosticLog.log("FfmpegRemoveSegErr", err)
                FfmpegEmbedResult(false, err)
            }
        } catch (t: Throwable) {
            val msg = t.message ?: t::class.java.simpleName
            DiagnosticLog.log("FfmpegRemoveSegErr", msg)
            FfmpegEmbedResult(false, msg)
        } finally {
            grantedUris.forEach { uri ->
                runCatching {
                    context.revokeUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
            ipcDir.deleteRecursively()
        }
    }

    internal fun friendlyEmbedError(rawErr: String?): String {
        val text = rawErr?.trim().orEmpty()
        if (text.isEmpty()) return "No response from FFmpeg addon"
        val lower = text.lowercase(Locale.US)
        return when {
            "unsupported method" in lower ->
                "Installed FFmpeg Addon does not support subtitle embedding yet. Update it in Settings."
            "unknown encoder" in lower && "mov_text" in lower ->
                "Installed FFmpeg Addon is missing MP4 subtitle support (mov_text). Update FFmpeg Addon in Settings or use Separate .srt."
            "encoder not found" in lower ->
                "Installed FFmpeg Addon lacks the required MP4 subtitle encoder. Update FFmpeg Addon in Settings or use Separate .srt."
            else -> text
        }
    }

    internal fun isMatchingFfmpegAssetName(name: String): Boolean {
        val low = name.lowercase(Locale.US)
        return (low.startsWith("zardit-ffmpeg-addon") || low.startsWith("ffmpeg-android")) &&
            low.endsWith(".apk")
    }

    private fun selectBestAddonAsset(candidates: List<JSONObject>): JSONObject? {
        if (candidates.isEmpty()) return null
        val abis = Build.SUPPORTED_ABIS.map { it.lowercase(Locale.US) }
        for (abi in abis) {
            val match = candidates.firstOrNull {
                abi in it.optString("name").lowercase(Locale.US)
            }
            if (match != null) return match
        }
        return candidates.firstOrNull { "arm64" in it.optString("name").lowercase(Locale.US) }
            ?: candidates.firstOrNull()
    }
}
