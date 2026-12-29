package io.github.cptmaverick_22.zardit.downloader

import android.content.Context
import android.net.Uri
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.FacebookAuth
import io.github.cptmaverick_22.zardit.data.InstagramAuth
import io.github.cptmaverick_22.zardit.data.ZarditPrefs
import java.io.File
import java.util.Locale
import java.util.concurrent.CancellationException

internal object SubtitleDownloader {

    fun executeYtDlpRequest(
        context: Context,
        url: String,
        req: YoutubeDLRequest,
        processId: String,
        useInstagramCookies: Boolean,
        fastTransfer: Boolean = false,
        progressCallback: (Float, Long, String) -> Unit,
    ) {
        val prefs = ZarditPrefs(context)
        req.addOption("-c")
        req.addOption("--no-warnings")
        if (prefs.isForceIpv4Enabled()) {
            req.addOption("--force-ipv4")
        }
        val rateMbps = prefs.getRateLimitMbps()
        if (rateMbps > 0 && fastTransfer) {
            req.addOption("--limit-rate", "${rateMbps}M")
        }
        val platform = ZarditParser.detectPlatformName(url)
        val sbMode = prefs.getSponsorBlockMode()
        if (fastTransfer && platform == "YouTube" && sbMode != "off" && FfmpegAddonManager.isInstalled(context)) {
            if (sbMode == "remove") {
                req.addOption("--sponsorblock-remove", ZarditPrefs.SPONSORBLOCK_CATEGORIES)
            } else if (sbMode == "mark") {
                req.addOption("--sponsorblock-mark", ZarditPrefs.SPONSORBLOCK_CATEGORIES)
            }
        }
        if (fastTransfer) {
            val fragments = prefs.getFragmentConcurrency()
            req.addOption("--concurrent-fragments", fragments.toString())
            req.addOption("--http-chunk-size", "10M")
            req.addOption("--buffer-size", "262144")
            req.addOption("--retries", "5")
            req.addOption("--fragment-retries", "10")
            req.addOption("--extractor-retries", "3")
            req.addOption("--file-access-retries", "5")
            req.addOption("--retry-sleep", "http:exp=1:4")
            req.addOption("--retry-sleep", "fragment:exp=1:4")
            req.addOption("--retry-sleep", "extractor:exp=1:4")
            req.addOption("--socket-timeout", "15")
            req.addOption("--no-check-formats")
        }
        if (platform == "Facebook" && FacebookAuth.hasSession(context)) {
            req.addOption("--user-agent", MediaTransfer.genuineBrowserUserAgent(context))
            req.addOption("--sleep-requests", "1")
            FacebookAuth.withTempCookieFile(context) { cookieFile ->
                req.addOption("--cookies", cookieFile.absolutePath)
                YoutubeDL.getInstance().execute(req, processId, progressCallback)
            }
        } else if (useInstagramCookies && InstagramAuth.hasSession(context)) {
            req.addOption("--user-agent", MediaTransfer.genuineBrowserUserAgent(context))
            req.addOption("--sleep-requests", "1")
            InstagramAuth.withTempCookieFile(context) { cookieFile ->
                req.addOption("--cookies", cookieFile.absolutePath)
                YoutubeDL.getInstance().execute(req, processId, progressCallback)
            }
        } else {
            YoutubeDL.getInstance().execute(req, processId, progressCallback)
        }
    }

    private fun sleepWithCancel(processId: String, delayMs: Long) {
        var remaining = delayMs
        while (remaining > 0L) {
            if (MediaTransfer.isCancelled(processId)) {
                throw CancellationException("Download cancelled or paused.")
            }
            val chunk = minOf(remaining, 250L)
            Thread.sleep(chunk)
            remaining -= chunk
        }
    }

    private fun normalizeSubtitleToSrt(file: File, clipRange: ClipRange? = null): File? {
        if (!file.isFile || file.length() == 0L) return file
        var current = file
        if (current.extension.equals("vtt", ignoreCase = true)) {
            val srtText = runCatching {
                ZarditParser.convertVttToSrt(current.readText(Charsets.UTF_8))
            }.getOrDefault("")
            if (srtText.isNotBlank()) {
                val srtFile = File(current.parentFile, "${current.nameWithoutExtension}.srt")
                val wrote = runCatching {
                    srtFile.writeText(srtText, Charsets.UTF_8)
                    if (srtFile != current) current.delete()
                    srtFile
                }.getOrNull()
                if (wrote != null) current = wrote
            }
        }
        if (clipRange != null && current.extension.equals("srt", ignoreCase = true)) {
            val raw = runCatching { current.readText(Charsets.UTF_8) }.getOrDefault("")
            val trimmed = ZarditParser.trimSrtToRange(raw, clipRange.startSeconds, clipRange.endSeconds)
            if (trimmed.isBlank()) {
                current.delete()
                return null
            }
            runCatching { current.writeText(trimmed, Charsets.UTF_8) }
        }
        return current
    }

    fun saveSubtitleSidecar(
        context: Context,
        url: String,
        workDir: File,
        processId: String,
        mediaFileName: String,
        subtitleLang: String,
        subtitleAuto: Boolean,
        subtitleUrl: String?,
        subtitleExt: String?,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        autoSuffix: Boolean = false,
        saveToOutput: Boolean = true,
        clipRange: ClipRange? = null,
        onProgress: (Float, String) -> Unit,
    ): ZarditEngine.SubtitleOutcome {
        if (subtitleLang.isBlank() || mediaFileName.isBlank()) return ZarditEngine.SubtitleOutcome()
        onProgress(97f, "97% · Downloading subtitles ($subtitleLang)…")
        val mediaStem = File(mediaFileName).nameWithoutExtension
        val ext = subtitleExt?.trim()?.lowercase(Locale.US)
            ?.takeIf { it in ZarditParser.subtitleExtPriority } ?: "vtt"

        var lastError: Throwable? = null
        if (!subtitleUrl.isNullOrBlank() && ZarditParser.isSafePublicUrl(subtitleUrl)) {
            val targetName = ZarditParser.subtitleSidecarFileName(mediaStem, subtitleLang, ext, autoSuffix)
            val directSubFile = File(workDir, targetName)
            val retryDelaysMs = longArrayOf(5_000L, 15_000L)
            for (attempt in 0..retryDelaysMs.size) {
                directSubFile.delete()
                val attemptErr = runCatching {
                    MediaTransfer.downloadDirectHttp(
                        fileUrl = subtitleUrl,
                        destFile = directSubFile,
                        progressStart = 97f,
                        progressSpan = 2f,
                        processId = processId,
                        allowResume = false,
                        onProgress = { _, _ -> },
                    )
                }.exceptionOrNull()
                if (attemptErr == null && directSubFile.isFile && directSubFile.length() > 0L) {
                    val prepared = normalizeSubtitleToSrt(directSubFile, clipRange)
                        ?: return ZarditEngine.SubtitleOutcome(error = "No $subtitleLang subtitle cues in selected time range.")
                    val saved = if (saveToOutput) {
                        MediaTransfer.saveOutputFile(context, prepared, DownloadMode.VIDEO, treeUri)
                    } else {
                        null
                    }
                    return ZarditEngine.SubtitleOutcome(saved = saved, localFile = prepared)
                }
                directSubFile.delete()
                if (attemptErr is CancellationException) throw attemptErr
                lastError = attemptErr
                val msg = attemptErr?.message.orEmpty()
                val is429 = "429" in msg
                if (!is429 || attempt == retryDelaysMs.size) {
                    break
                }
                val delayMs = retryDelaysMs[attempt]
                onProgress(97f, "97% · Subtitles rate-limited (HTTP 429), retrying in ${delayMs / 1000}s…")
                sleepWithCancel(processId, delayMs)
            }
            if ("429" in (lastError?.message.orEmpty())) {
                val friendly = ZarditParser.friendlySubtitleError(lastError?.message.orEmpty())
                DiagnosticLog.log("SubErr", friendly)
                return ZarditEngine.SubtitleOutcome(error = friendly)
            }
        }

        val subDir = File(workDir, "sub_tmp").apply { mkdirs() }
        val ytOutcome = runCatching {
            val req = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--skip-download")
                if (subtitleAuto) {
                    addOption("--write-auto-subs")
                } else {
                    addOption("--write-subs")
                }
                addOption("--sub-langs", "^${Regex.escape(subtitleLang)}$")
                addOption("--sub-format", "srt/vtt/best")
                addOption("-o", "${subDir.absolutePath}/$mediaStem.%(ext)s")
            }
            executeYtDlpRequest(
                context = context,
                url = url,
                req = req,
                processId = processId,
                useInstagramCookies = useInstagramCookies,
                progressCallback = { _, _, _ -> },
            )
            val written = subDir.listFiles()?.firstOrNull { file ->
                file.isFile && file.length() > 0L &&
                    ZarditParser.matchesExistingSubtitleName(file.name, mediaFileName, subtitleLang)
            } ?: subDir.listFiles()?.firstOrNull { file ->
                file.isFile && file.length() > 0L &&
                    file.extension.lowercase(Locale.US) in ZarditParser.subtitleExtPriority
            } ?: return@runCatching ZarditEngine.SubtitleOutcome(
                error = "No $subtitleLang subtitles were returned for this video.",
            )

            val desiredName = ZarditParser.subtitleSidecarFileName(
                mediaStem = mediaStem,
                subtitleLang = subtitleLang,
                ext = written.extension.lowercase(Locale.US),
                autoSuffix = autoSuffix,
            )
            val normalizedNameFile = if (written.name == desiredName) {
                written
            } else {
                val target = File(subDir, desiredName)
                if (written.renameTo(target)) target else written
            }
            val prepared = normalizeSubtitleToSrt(normalizedNameFile, clipRange)
                ?: return@runCatching ZarditEngine.SubtitleOutcome(
                    error = "No $subtitleLang subtitle cues in selected time range.",
                )
            val saved = if (saveToOutput) {
                MediaTransfer.saveOutputFile(context, prepared, DownloadMode.VIDEO, treeUri)
            } else {
                null
            }
            ZarditEngine.SubtitleOutcome(saved = saved, localFile = prepared)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            val friendly = ZarditParser.friendlySubtitleError(
                err.message ?: lastError?.message.orEmpty(),
            )
            DiagnosticLog.log("SubErr", friendly)
            ZarditEngine.SubtitleOutcome(error = friendly)
        }
        return ytOutcome
    }

    fun downloadSubtitleTracks(
        context: Context,
        url: String,
        workDir: File,
        processId: String,
        mediaFileName: String,
        tracks: List<ZarditEngine.SubtitleTrackRequest>,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        saveToOutput: Boolean,
        checkExisting: Boolean = false,
        clipRange: ClipRange? = null,
        onProgress: (Float, String) -> Unit,
    ): ZarditEngine.MultiSubtitleOutcome {
        val manualLangs = tracks.filter { !it.isAuto }.map { it.lang.trim().lowercase(Locale.US) }.toSet()
        val savedFiles = mutableListOf<SaveResult>()
        val localTracks = mutableListOf<Pair<ZarditEngine.SubtitleTrackRequest, File>>()
        val errors = mutableListOf<String>()
        val existingFiles = mutableListOf<String>()

        tracks.forEachIndexed { idx, req ->
            if (MediaTransfer.isCancelled(processId)) {
                throw CancellationException("Download cancelled or paused.")
            }
            val cleanLang = req.lang.trim()
            if (cleanLang.isEmpty()) return@forEachIndexed
            val autoSuffix = req.isAuto && cleanLang.lowercase(Locale.US) in manualLangs

            if (checkExisting && saveToOutput) {
                val existing = MediaTransfer.findExistingSubtitle(
                    context = context,
                    mediaFileName = mediaFileName,
                    subtitleLang = cleanLang,
                    treeUri = treeUri,
                    autoSuffix = autoSuffix,
                )
                if (existing != null) {
                    existingFiles += existing
                    return@forEachIndexed
                }
            }

            val trackDir = File(workDir, "t_$idx").apply { mkdirs() }
            val outcome = saveSubtitleSidecar(
                context = context,
                url = url,
                workDir = trackDir,
                processId = processId,
                mediaFileName = mediaFileName,
                subtitleLang = cleanLang,
                subtitleAuto = req.isAuto,
                subtitleUrl = req.url,
                subtitleExt = req.ext,
                useInstagramCookies = useInstagramCookies,
                treeUri = treeUri,
                autoSuffix = autoSuffix,
                saveToOutput = saveToOutput,
                clipRange = clipRange,
                onProgress = onProgress,
            )
            if (outcome.saved != null) {
                savedFiles += outcome.saved
            }
            if (outcome.localFile != null) {
                localTracks += req to outcome.localFile
            }
            if (outcome.error != null) {
                errors += "${req.displayTitle}: ${outcome.error}"
            }
        }

        return ZarditEngine.MultiSubtitleOutcome(
            savedFiles = savedFiles,
            localTracks = localTracks,
            errors = errors,
            existingFiles = existingFiles,
        )
    }

    fun downloadSubtitleOnly(
        context: Context,
        url: String,
        mediaFileName: String,
        subtitleLang: String,
        subtitleAuto: Boolean,
        subtitleUrl: String?,
        subtitleExt: String?,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        processId: String,
        autoSuffix: Boolean = false,
        onProgress: (Float, String) -> Unit,
    ): ZarditEngine.SubtitleOutcome {
        val workDir = File(context.cacheDir, "zardit_sub_$processId").apply {
            deleteRecursively()
            mkdirs()
        }
        return try {
            saveSubtitleSidecar(
                context = context,
                url = url,
                workDir = workDir,
                processId = processId,
                mediaFileName = mediaFileName,
                subtitleLang = subtitleLang.trim(),
                subtitleAuto = subtitleAuto,
                subtitleUrl = subtitleUrl,
                subtitleExt = subtitleExt,
                useInstagramCookies = useInstagramCookies,
                treeUri = treeUri,
                autoSuffix = autoSuffix,
                saveToOutput = true,
                onProgress = onProgress,
            )
        } finally {
            MediaTransfer.clearCancelled(processId)
            workDir.deleteRecursively()
        }
    }

    fun downloadSubtitlesOnly(
        context: Context,
        url: String,
        mediaFileName: String,
        tracks: List<ZarditEngine.SubtitleTrackRequest>,
        useInstagramCookies: Boolean,
        treeUri: Uri?,
        processId: String,
        checkExisting: Boolean = true,
        onProgress: (Float, String) -> Unit,
    ): ZarditEngine.MultiSubtitleOutcome {
        val workDir = File(context.cacheDir, "zardit_subs_$processId").apply {
            deleteRecursively()
            mkdirs()
        }
        return try {
            downloadSubtitleTracks(
                context = context,
                url = url,
                workDir = workDir,
                processId = processId,
                mediaFileName = mediaFileName,
                tracks = tracks,
                useInstagramCookies = useInstagramCookies,
                treeUri = treeUri,
                saveToOutput = true,
                checkExisting = checkExisting,
                onProgress = onProgress,
            )
        } finally {
            MediaTransfer.clearCancelled(processId)
            workDir.deleteRecursively()
        }
    }
}
