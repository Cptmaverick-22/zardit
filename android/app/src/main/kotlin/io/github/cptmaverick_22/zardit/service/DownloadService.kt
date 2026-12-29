package io.github.cptmaverick_22.zardit.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.cptmaverick_22.zardit.MainActivity
import io.github.cptmaverick_22.zardit.R
import io.github.cptmaverick_22.zardit.ZarditApp
import io.github.cptmaverick_22.zardit.data.DiagnosticLog
import io.github.cptmaverick_22.zardit.data.FacebookAuth
import io.github.cptmaverick_22.zardit.data.HistoryItem
import io.github.cptmaverick_22.zardit.data.HistoryStore
import io.github.cptmaverick_22.zardit.data.ZarditPrefs
import io.github.cptmaverick_22.zardit.downloader.AudioOption
import io.github.cptmaverick_22.zardit.downloader.ClipRange
import io.github.cptmaverick_22.zardit.downloader.DownloadMode
import io.github.cptmaverick_22.zardit.downloader.DownloadState
import io.github.cptmaverick_22.zardit.downloader.FfmpegAddonManager
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.MediaPreview
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadConfig
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadMode
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadResolver
import io.github.cptmaverick_22.zardit.downloader.SubtitleDelivery
import io.github.cptmaverick_22.zardit.downloader.SubtitleWorkflowMode
import io.github.cptmaverick_22.zardit.downloader.ZarditEngine
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var activeJobToken: Long = 0L
    private var activeProcessId: String? = null
    private val cancelled = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private var lastTitle: String = "Zardit Download"
    private var lastPct: Float = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                paused.set(true)
                activeProcessId?.let { ZarditEngine.cancel(it) }
                activeJob?.cancel()
                val pct = lastPct
                _state.value = DownloadState.Paused(
                    title = lastTitle,
                    progressPercent = pct,
                    statusLine = if (pct > 0f) "Paused · ${pct.toInt()}%" else "Paused",
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                val resumeIntent = lastStartIntent
                if (resumeIntent != null) {
                    return onStartCommand(resumeIntent, flags, startId)
                }
                _state.value = DownloadState.Cancelled
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CANCEL -> {
                cancelled.set(true)
                paused.set(false)
                clearQuickQueue()
                activeProcessId?.let { ZarditEngine.cancel(it) }
                activeJob?.cancel()
                pausedWorkDir?.deleteRecursively()
                pausedWorkDir = null
                lastStartIntent = null
                _state.value = DownloadState.Cancelled
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_QUICK_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL)
                    ?.takeIf { ZarditParser.isSafePublicUrl(it) }
                    ?: return START_NOT_STICKY
                val overrideConfig = if (intent.getBooleanExtra(EXTRA_QUICK_HAS_OVERRIDE, false)) {
                    val qMode = runCatching {
                        QuickDownloadMode.valueOf(intent.getStringExtra(EXTRA_QUICK_MODE) ?: QuickDownloadMode.VIDEO.name)
                    }.getOrDefault(QuickDownloadMode.VIDEO)
                    val qImg = runCatching {
                        ImageFormat.valueOf(intent.getStringExtra(EXTRA_IMAGE_FORMAT) ?: ImageFormat.ORIGINAL.name)
                    }.getOrDefault(ImageFormat.ORIGINAL)
                    QuickDownloadConfig(
                        mode = qMode,
                        videoHeight = intent.getIntExtra(EXTRA_VIDEO_HEIGHT, 1080),
                        audioId = intent.getStringExtra(EXTRA_AUDIO_ID) ?: "orig_m4a",
                        imageFormat = qImg,
                        includeSubtitles = intent.getBooleanExtra(EXTRA_QUICK_SUBTITLES, false),
                        saveThumbnail = intent.getBooleanExtra(EXTRA_SAVE_THUMBNAIL, true),
                    )
                } else {
                    null
                }
                val request = QuickDownloadRequest(url = url, configOverride = overrideConfig)
                if (activeJob?.isActive == true) {
                    val pendingCount = enqueueQuickDownload(request)
                    ensureNotificationChannel()
                    val mgr = getSystemService(NotificationManager::class.java)
                    mgr.notify(
                        NOTIFICATION_ID + 2,
                        buildNotification(
                            title = "Quick Download queued",
                            text = "$pendingCount item${if (pendingCount == 1) "" else "s"} waiting",
                            progress = 0,
                            indeterminate = false,
                            ongoing = false,
                        ),
                    )
                    return START_NOT_STICKY
                }
                startQuickDownloadJob(request)
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val isResume = intent.getBooleanExtra(EXTRA_IS_RESUME, false)
                val url = intent.getStringExtra(EXTRA_URL)
                    ?.takeIf { ZarditParser.isSafePublicUrl(it) }
                    ?: return START_NOT_STICKY
                val mediaId = intent.getStringExtra(EXTRA_MEDIA_ID) ?: ""
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Zardit Download"
                val platform = intent.getStringExtra(EXTRA_PLATFORM) ?: ""
                val modeName = intent.getStringExtra(EXTRA_MODE) ?: DownloadMode.VIDEO.name
                val mode = runCatching { DownloadMode.valueOf(modeName) }.getOrDefault(DownloadMode.VIDEO)
                val videoHeight = intent.getIntExtra(EXTRA_VIDEO_HEIGHT, 1080)
                val audioId = intent.getStringExtra(EXTRA_AUDIO_ID)
                val audioOption = ZarditEngine.findAudioOption(audioId)
                val imageFormatName = intent.getStringExtra(EXTRA_IMAGE_FORMAT) ?: ImageFormat.ORIGINAL.name
                val imageFormat = runCatching { ImageFormat.valueOf(imageFormatName) }.getOrDefault(ImageFormat.ORIGINAL)
                val imageUrls = intent.getStringArrayListExtra(EXTRA_IMAGE_URLS)
                    .orEmpty()
                    .filter { ZarditParser.isSafePublicUrl(it) }
                val batchUrls = intent.getStringArrayListExtra(EXTRA_BATCH_URLS)
                    .orEmpty()
                    .filter { ZarditParser.isSafePublicUrl(it) }
                val batchTitles = intent.getStringArrayListExtra(EXTRA_BATCH_TITLES).orEmpty()
                val batchIds = intent.getStringArrayListExtra(EXTRA_BATCH_IDS).orEmpty()
                val batchThumbs = intent.getStringArrayListExtra(EXTRA_BATCH_THUMBS)
                    .orEmpty()
                    .map { if (it.isBlank() || ZarditParser.isSafePublicUrl(it)) it else "" }
                val batchKinds = intent.getStringArrayListExtra(EXTRA_BATCH_KINDS).orEmpty()
                val batchDirectVideos = intent.getStringArrayListExtra(EXTRA_BATCH_DIRECT_VIDEOS)
                    .orEmpty()
                    .map { if (it.isBlank() || ZarditParser.isSafePublicUrl(it)) it else "" }
                val batchDirectAudios = intent.getStringArrayListExtra(EXTRA_BATCH_DIRECT_AUDIOS)
                    .orEmpty()
                    .map { if (it.isBlank() || ZarditParser.isSafePublicUrl(it)) it else "" }
                val batchFormatIds = intent.getStringArrayListExtra(EXTRA_BATCH_FORMAT_IDS).orEmpty()
                val batchNeedsMux = intent.getBooleanArrayExtra(EXTRA_BATCH_NEEDS_MUX) ?: BooleanArray(0)
                val thumbnailUrl = intent.getStringExtra(EXTRA_THUMBNAIL_URL)
                    ?.takeIf { ZarditParser.isSafePublicUrl(it) }
                val directVideoUrl = intent.getStringExtra(EXTRA_DIRECT_VIDEO_URL)
                    ?.takeIf { ZarditParser.isSafePublicUrl(it) }
                val directAudioUrl = intent.getStringExtra(EXTRA_DIRECT_AUDIO_URL)
                    ?.takeIf { ZarditParser.isSafePublicUrl(it) }
                val useInstagramCookies = intent.getBooleanExtra(EXTRA_USE_IG_COOKIES, false)
                val customTitle = intent.getStringExtra(EXTRA_CUSTOM_TITLE)
                val formatId = intent.getStringExtra(EXTRA_FORMAT_ID)
                val needsAudioMux = intent.getBooleanExtra(EXTRA_NEEDS_AUDIO_MUX, false)
                val subtitleLang = intent.getStringExtra(EXTRA_SUBTITLE_LANG)
                val subtitleAuto = intent.getBooleanExtra(EXTRA_SUBTITLE_AUTO, false)
                val subtitleUrl = intent.getStringExtra(EXTRA_SUBTITLE_URL)
                    ?.takeIf { ZarditParser.isSafePublicUrl(it) }
                val subtitleExt = intent.getStringExtra(EXTRA_SUBTITLE_EXT)
                val subtitleWorkflowName = intent.getStringExtra(EXTRA_SUBTITLE_WORKFLOW)
                val subtitleWorkflow = subtitleWorkflowName?.let {
                    runCatching { SubtitleWorkflowMode.valueOf(it) }.getOrNull()
                } ?: if (!subtitleLang.isNullOrBlank()) {
                    SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES
                } else {
                    SubtitleWorkflowMode.VIDEO_ONLY
                }
                val subtitleDeliveryName = intent.getStringExtra(EXTRA_SUBTITLE_DELIVERY)
                val subtitleDelivery = subtitleDeliveryName?.let {
                    runCatching { SubtitleDelivery.valueOf(it) }.getOrNull()
                } ?: SubtitleDelivery.SEPARATE
                val subtitleLangs = intent.getStringArrayListExtra(EXTRA_SUBTITLE_LANGS).orEmpty()
                val subtitleAutos = intent.getBooleanArrayExtra(EXTRA_SUBTITLE_AUTOS) ?: BooleanArray(0)
                val subtitleUrls = intent.getStringArrayListExtra(EXTRA_SUBTITLE_URLS)
                    .orEmpty()
                    .map { if (it.isBlank() || ZarditParser.isSafePublicUrl(it)) it else "" }
                val subtitleExts = intent.getStringArrayListExtra(EXTRA_SUBTITLE_EXTS).orEmpty()
                val subtitleTitles = intent.getStringArrayListExtra(EXTRA_SUBTITLE_TITLES).orEmpty()
                val rawClipStart = intent.getIntExtra(EXTRA_CLIP_START_SEC, -1)
                val rawClipEnd = intent.getIntExtra(EXTRA_CLIP_END_SEC, -1)
                val clipStartSec = rawClipStart.takeIf { it >= 0 && rawClipEnd > it }
                val clipEndSec = rawClipEnd.takeIf { clipStartSec != null && it > clipStartSec }
                val saveThumbnail = intent.getBooleanExtra(EXTRA_SAVE_THUMBNAIL, true)

                if (!isResume) {
                    pausedWorkDir?.deleteRecursively()
                    pausedWorkDir = File(applicationContext.cacheDir, "zardit_dl_work_${mediaId.hashCode()}")
                }
                lastStartIntent = Intent(intent).apply { putExtra(EXTRA_IS_RESUME, true) }

                startDownload(
                    url = url,
                    mediaId = mediaId,
                    title = title,
                    platform = platform,
                    mode = mode,
                    videoHeight = videoHeight,
                    audioOption = audioOption,
                    imageFormat = imageFormat,
                    imageUrls = imageUrls,
                    batchUrls = batchUrls,
                    batchTitles = batchTitles,
                    batchIds = batchIds,
                    batchThumbs = batchThumbs,
                    batchKinds = batchKinds,
                    batchDirectVideos = batchDirectVideos,
                    batchDirectAudios = batchDirectAudios,
                    batchFormatIds = batchFormatIds,
                    batchNeedsMux = batchNeedsMux,
                    thumbnailUrl = if (saveThumbnail) thumbnailUrl else null,
                    directVideoUrl = directVideoUrl,
                    directAudioUrl = directAudioUrl,
                    useInstagramCookies = useInstagramCookies,
                    customTitle = customTitle,
                    formatId = formatId,
                    needsAudioMux = needsAudioMux,
                    subtitleLang = subtitleLang,
                    subtitleAuto = subtitleAuto,
                    subtitleUrl = subtitleUrl,
                    subtitleExt = subtitleExt,
                    subtitleWorkflow = subtitleWorkflow,
                    subtitleDelivery = subtitleDelivery,
                    subtitleLangs = subtitleLangs,
                    subtitleAutos = subtitleAutos,
                    subtitleUrls = subtitleUrls,
                    subtitleExts = subtitleExts,
                    subtitleTitles = subtitleTitles,
                    clipStartSec = clipStartSec,
                    clipEndSec = clipEndSec,
                    resumeWorkDir = if (isResume) pausedWorkDir else null,
                )
            }
        }
        return START_NOT_STICKY
    }

    private fun startDownload(
        url: String,
        mediaId: String,
        title: String,
        platform: String,
        mode: DownloadMode,
        videoHeight: Int,
        audioOption: AudioOption?,
        imageFormat: ImageFormat,
        imageUrls: List<String>,
        batchUrls: List<String>,
        batchTitles: List<String>,
        batchIds: List<String>,
        batchThumbs: List<String>,
        batchKinds: List<String> = emptyList(),
        batchDirectVideos: List<String> = emptyList(),
        batchDirectAudios: List<String> = emptyList(),
        batchFormatIds: List<String> = emptyList(),
        batchNeedsMux: BooleanArray = BooleanArray(0),
        thumbnailUrl: String?,
        directVideoUrl: String?,
        directAudioUrl: String?,
        useInstagramCookies: Boolean,
        customTitle: String?,
        formatId: String?,
        needsAudioMux: Boolean,
        subtitleLang: String? = null,
        subtitleAuto: Boolean = false,
        subtitleUrl: String? = null,
        subtitleExt: String? = null,
        subtitleWorkflow: SubtitleWorkflowMode = SubtitleWorkflowMode.VIDEO_ONLY,
        subtitleDelivery: SubtitleDelivery = SubtitleDelivery.SEPARATE,
        subtitleLangs: List<String> = emptyList(),
        subtitleAutos: BooleanArray = BooleanArray(0),
        subtitleUrls: List<String> = emptyList(),
        subtitleExts: List<String> = emptyList(),
        subtitleTitles: List<String> = emptyList(),
        clipStartSec: Int? = null,
        clipEndSec: Int? = null,
        resumeWorkDir: File? = null,
    ) {
        ensureNotificationChannel()
        cancelled.set(false)
        paused.set(false)
        lastTitle = title
        if (resumeWorkDir == null) lastPct = 0f

        val startPct = if (resumeWorkDir != null) lastPct else 0f
        val startLine = if (resumeWorkDir != null && startPct > 0f) {
            "Resuming from ${startPct.toInt()}%…"
        } else {
            "Awakening Charizard…"
        }

        val initialNotification = buildNotification(
            title = title,
            text = startLine,
            progress = startPct.toInt(),
            indeterminate = startPct <= 0f,
            ongoing = true,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        _state.value = DownloadState.Running(
            title = title,
            progressPercent = startPct,
            statusLine = startLine,
        )

        activeJob?.cancel()
        val jobToken = ++activeJobToken
        activeJob = scope.launch {
            try {
                val prefs = ZarditPrefs(applicationContext)
                val treeUri = prefs.getTreeUri()
                val historyStore = HistoryStore(applicationContext)

                if (mode == DownloadMode.IMAGE && imageUrls.isNotEmpty()) {
                    var lastLocation = ""
                    var lastContentUri: String? = null
                    var lastFileName = ""
                    var downloadedSlides = 0
                    imageUrls.forEachIndexed { idx, imgUrl ->
                        if (cancelled.get() || paused.get()) return@launch
                        val prefix = if (imageUrls.size > 1) "[${idx + 1}/${imageUrls.size}] " else ""
                        val itemId = if (imageUrls.size > 1) "${mediaId}_${idx + 1}" else mediaId
                        val existingSlide = ZarditEngine.findExistingDownload(
                            context = applicationContext,
                            mediaId = itemId,
                            qualityTag = imageFormat.id,
                            extension = imageFormat.ext,
                            treeUri = treeUri,
                        )
                        if (existingSlide != null) {
                            lastLocation = existingSlide
                            updateProgress(title, ((idx + 1) * 100f / imageUrls.size), "${prefix}Already saved, skipping…")
                            return@forEachIndexed
                        }
                        val historyId = "${itemId}_${imageFormat.id}_${imageFormat.ext}"
                        val saved = ZarditEngine.downloadImage(
                            context = applicationContext,
                            imageUrl = imgUrl,
                            title = title,
                            mediaId = itemId,
                            format = imageFormat,
                            treeUri = treeUri,
                        ) { pct, status ->
                            updateProgress(title, pct, "$prefix$status")
                        }
                        downloadedSlides++
                        lastLocation = saved.savedLocation
                        lastContentUri = saved.contentUri
                        lastFileName = saved.fileName
                        recordHistoryWithAsyncThumb(
                            historyStore,
                            HistoryItem(
                                id = historyId,
                                mediaId = itemId,
                                title = if (imageUrls.size > 1) "$title (${idx + 1})" else title,
                                platform = platform,
                                qualityLabel = imageFormat.label,
                                fileName = saved.fileName,
                                savedLocation = saved.savedLocation,
                                contentUri = saved.contentUri,
                                timestampMs = System.currentTimeMillis(),
                                thumbnailPath = null,
                                fileSizeBytes = saved.fileSizeBytes,
                            ),
                            imgUrl,
                        )
                    }
                    if (!cancelled.get() && !paused.get()) {
                        val summary = when {
                            imageUrls.size > 1 && downloadedSlides > 0 ->
                                "$downloadedSlides image${if (downloadedSlides == 1) "" else "s"} saved (latest: $lastLocation)"
                            imageUrls.size > 1 ->
                                "All ${imageUrls.size} images already saved (latest: $lastLocation)"
                            else -> lastLocation
                        }
                        finishCompleted(
                            title = title,
                            savedLocation = summary,
                            alreadyExisted = downloadedSlides == 0,
                            contentUri = if (imageUrls.size == 1) lastContentUri else null,
                            fileName = if (imageUrls.size == 1) lastFileName else "",
                        )
                    }
                    return@launch
                }

                if (batchUrls.isNotEmpty()) {
                    var lastLocation = ""
                    var downloadedCount = 0
                    val basePlatform = platform.substringBefore(" · ")
                    var pendingPreview: Deferred<MediaPreview?>? = null

                    batchUrls.forEachIndexed { idx, itemUrl ->
                        if (cancelled.get() || paused.get()) return@launch

                        val itemTitle = batchTitles.getOrElse(idx) { "Item ${idx + 1}" }
                        val itemId = batchIds.getOrElse(idx) { "${mediaId}_${idx + 1}" }
                        val itemThumb = batchThumbs.getOrNull(idx) ?: thumbnailUrl
                        val itemKind = batchKinds.getOrNull(idx)
                        val itemIsImage = itemKind == "image" || mode == DownloadMode.IMAGE
                        val itemMode = when {
                            itemIsImage -> DownloadMode.IMAGE
                            mode == DownloadMode.AUDIO -> DownloadMode.AUDIO
                            else -> DownloadMode.VIDEO
                        }
                        val itemQTag = ZarditEngine.qualityTag(itemMode, videoHeight, audioOption, imageFormat)
                        val itemExt = ZarditEngine.targetExtension(itemMode, audioOption, imageFormat)
                        val itemPlatform = "$basePlatform · ${
                            when (itemMode) {
                                DownloadMode.IMAGE -> "IMAGE"
                                DownloadMode.AUDIO -> "AUDIO"
                                else -> "VIDEO"
                            }
                        }"
                        val prefix = "[${idx + 1}/${batchUrls.size}] "

                        val existing = ZarditEngine.findExistingDownload(
                            context = applicationContext,
                            mediaId = itemId,
                            qualityTag = itemQTag,
                            extension = itemExt,
                            treeUri = treeUri,
                        )
                        if (existing != null) {
                            lastLocation = existing
                            updateProgress(title, ((idx + 1) * 100f / batchUrls.size), "${prefix}Already saved, skipping…")
                            return@forEachIndexed
                        }

                        val preDirectVideo = batchDirectVideos.getOrNull(idx)?.takeIf { it.isNotBlank() }
                        val preDirectAudio = batchDirectAudios.getOrNull(idx)?.takeIf { it.isNotBlank() }
                        val preFormatId = batchFormatIds.getOrNull(idx)?.takeIf { it.isNotBlank() }
                        val preNeedsMux = batchNeedsMux.getOrNull(idx) ?: false
                        val hasPreResolvedMedia = preDirectVideo != null || preDirectAudio != null || preFormatId != null

                        // Resolve the first item up front when not pre-resolved (e.g. flat playlists);
                        // later items are resolved while the previous one transfers.
                        if (idx == 0 && !itemIsImage && !hasPreResolvedMedia) {
                            pendingPreview = async(Dispatchers.IO) {
                                runCatching {
                                    ZarditEngine.fetchPreview(applicationContext, itemUrl)
                                }.getOrNull()
                            }
                        }
                        val prepared = pendingPreview?.await()
                        pendingPreview = null

                        val preparedVideo = prepared?.videoOptions
                            ?.firstOrNull { it.height <= videoHeight }
                            ?: prepared?.videoOptions?.firstOrNull()

                        // Only overlap while this item transfers directly: the Android yt-dlp
                        // wrapper is a shared instance, so a preview never runs beside an extraction.
                        val canTransferDirectly =
                            (itemMode == DownloadMode.VIDEO && (preDirectVideo != null || !preparedVideo?.directUrl.isNullOrBlank())) ||
                                (itemMode == DownloadMode.AUDIO && (preDirectAudio != null || !prepared?.directAudioUrl.isNullOrBlank()))
                        if (idx + 1 < batchUrls.size && !hasPreResolvedMedia && canTransferDirectly && !cancelled.get() && !paused.get()) {
                            val nextUrl = batchUrls[idx + 1]
                            val nextIsImg = batchKinds.getOrNull(idx + 1) == "image"
                            if (!nextIsImg) {
                                pendingPreview = async(Dispatchers.IO) {
                                    runCatching {
                                        ZarditEngine.fetchPreview(applicationContext, nextUrl)
                                    }.getOrNull()
                                }
                            }
                        }

                        val saved = if (itemIsImage) {
                            ZarditEngine.downloadImage(
                                context = applicationContext,
                                imageUrl = itemUrl,
                                title = customTitle ?: itemTitle,
                                mediaId = itemId,
                                format = imageFormat,
                                treeUri = treeUri,
                            ) { pct, status ->
                                updateProgress(title, pct, "$prefix$status")
                            }
                        } else {
                            val pid = UUID.randomUUID().toString()
                            activeProcessId = pid
                            ZarditEngine.download(
                                context = applicationContext,
                                url = itemUrl,
                                mode = itemMode,
                                videoHeight = videoHeight,
                                audioOption = audioOption,
                                treeUri = treeUri,
                                processId = pid,
                                customTitle = customTitle ?: itemTitle,
                                customMediaId = if (batchIds.isNotEmpty()) itemId else null,
                                directVideoUrl = if (itemMode == DownloadMode.VIDEO) preDirectVideo ?: preparedVideo?.directUrl else null,
                                directAudioUrl = preDirectAudio ?: prepared?.directAudioUrl,
                                formatId = preFormatId ?: preparedVideo?.formatId,
                                needsAudioMux = if (hasPreResolvedMedia) preNeedsMux else (preparedVideo?.needsAudioMux ?: false),
                                useInstagramCookies = useInstagramCookies,
                                resumeDir = resumeWorkDir,
                                shouldKeepWorkDirOnExit = { paused.get() },
                                coverUrl = itemThumb?.takeIf { it.isNotBlank() } ?: thumbnailUrl,
                                artistName = basePlatform.takeIf { it.isNotBlank() },
                            ) { pct, status ->
                                updateProgress(title, pct, "$prefix$status")
                            }
                        }
                        if (cancelled.get() || paused.get()) return@launch
                        downloadedCount++
                        lastLocation = saved.savedLocation
                        val historyId = "${itemId}_${itemQTag}_$itemExt"
                        val thumbSrc = if (itemIsImage) itemUrl else itemThumb
                        recordHistoryWithAsyncThumb(
                            historyStore,
                            HistoryItem(
                                id = historyId,
                                mediaId = itemId,
                                title = itemTitle,
                                platform = itemPlatform,
                                qualityLabel = if (itemIsImage) imageFormat.label else itemQTag,
                                fileName = saved.fileName,
                                savedLocation = saved.savedLocation,
                                contentUri = saved.contentUri,
                                timestampMs = System.currentTimeMillis(),
                                thumbnailPath = null,
                                fileSizeBytes = saved.fileSizeBytes,
                            ),
                            thumbSrc,
                        )
                    }

                    if (!cancelled.get() && !paused.get()) {
                        pausedWorkDir?.deleteRecursively()
                        pausedWorkDir = null
                        lastStartIntent = null
                        val summary = if (downloadedCount > 0) {
                            "$downloadedCount item${if (downloadedCount == 1) "" else "s"} saved (latest: $lastLocation)"
                        } else {
                            lastLocation
                        }
                        finishCompleted(title, summary, alreadyExisted = downloadedCount == 0)
                    }
                    return@launch
                }

                val subRequests = buildList {
                    if (subtitleLangs.isNotEmpty()) {
                        subtitleLangs.forEachIndexed { idx, lang ->
                            if (lang.isNotBlank()) {
                                add(
                                    ZarditEngine.SubtitleTrackRequest(
                                        lang = lang.trim(),
                                        isAuto = subtitleAutos.getOrElse(idx) { false },
                                        url = subtitleUrls.getOrNull(idx)?.takeIf { it.isNotBlank() },
                                        ext = subtitleExts.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "vtt",
                                        displayTitle = subtitleTitles.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: lang.trim(),
                                    ),
                                )
                            }
                        }
                    } else if (!subtitleLang.isNullOrBlank()) {
                        add(
                            ZarditEngine.SubtitleTrackRequest(
                                lang = subtitleLang.trim(),
                                isAuto = subtitleAuto,
                                url = subtitleUrl,
                                ext = subtitleExt ?: "vtt",
                                displayTitle = subtitleLang.trim(),
                            ),
                        )
                    }
                }

                // Subtitles Only mode: download .srt files without downloading or processing video
                if (mode == DownloadMode.VIDEO && subtitleWorkflow == SubtitleWorkflowMode.SUBTITLES_ONLY) {
                    val subPid = UUID.randomUUID().toString()
                    activeProcessId = subPid
                    val anchorName = ZarditEngine.subtitleAnchorFileName(customTitle ?: title, mediaId)
                    val multiOutcome = ZarditEngine.downloadSubtitlesOnly(
                        context = applicationContext,
                        url = url,
                        mediaFileName = anchorName,
                        tracks = subRequests,
                        useInstagramCookies = useInstagramCookies,
                        treeUri = treeUri,
                        processId = subPid,
                        checkExisting = true,
                    ) { pct, statusLine ->
                        updateProgress(title, pct, statusLine)
                    }
                    if (!cancelled.get() && !paused.get()) {
                        pausedWorkDir?.deleteRecursively()
                        pausedWorkDir = null
                        lastStartIntent = null
                        val savedFiles = multiOutcome.savedFiles
                        val existingFiles = multiOutcome.existingFiles
                        val errors = multiOutcome.errors
                        if (savedFiles.isEmpty() && existingFiles.isEmpty()) {
                            throw IllegalStateException(
                                errors.joinToString("\n").ifBlank { "Could not download the selected subtitles." },
                            )
                        }
                        val firstSaved = savedFiles.firstOrNull()
                        if (firstSaved != null) {
                            val historyId = "${mediaId}_subs_${savedFiles.size}"
                            recordHistoryWithAsyncThumb(
                                historyStore,
                                HistoryItem(
                                    id = historyId,
                                    mediaId = mediaId,
                                    title = title,
                                    platform = platform.substringBefore(" · ") + " · SUBS",
                                    qualityLabel = "${savedFiles.size} SRT",
                                    fileName = firstSaved.fileName,
                                    savedLocation = firstSaved.savedLocation,
                                    contentUri = firstSaved.contentUri,
                                    timestampMs = System.currentTimeMillis(),
                                    thumbnailPath = null,
                                    fileSizeBytes = savedFiles.sumOf { it.fileSizeBytes ?: 0L }.takeIf { it > 0L },
                                ),
                                thumbnailUrl,
                            )
                        }
                        val allNames = savedFiles.map { it.fileName } + existingFiles.map { it.substringAfterLast('/') }
                        val locationSummary = when {
                            savedFiles.size == 1 -> savedFiles.first().savedLocation
                            savedFiles.isNotEmpty() -> "${savedFiles.size} subtitle files saved"
                            existingFiles.isNotEmpty() -> existingFiles.first()
                            else -> "Downloads/Zardit"
                        }
                        finishCompleted(
                            title = title,
                            savedLocation = locationSummary,
                            alreadyExisted = savedFiles.isEmpty() && existingFiles.isNotEmpty() && errors.isEmpty(),
                            contentUri = firstSaved?.contentUri,
                            fileName = firstSaved?.fileName ?: existingFiles.firstOrNull()?.substringAfterLast('/').orEmpty(),
                            subtitleFileName = allNames.firstOrNull(),
                            subtitleError = errors.joinToString("; ").ifBlank { null },
                            subtitleFileNames = allNames,
                            subtitleErrors = errors,
                        )
                    }
                    return@launch
                }

                // Single Video or Audio item
                val clipRange = if (clipStartSec != null && clipEndSec != null && clipStartSec >= 0 && clipEndSec > clipStartSec) {
                    ClipRange(clipStartSec, clipEndSec)
                } else {
                    null
                }
                val qTag = ZarditEngine.qualityTag(mode, videoHeight, audioOption, clipRange = clipRange)
                val ext = ZarditEngine.targetExtension(mode, audioOption)
                val existing = ZarditEngine.findExistingDownload(
                    context = applicationContext,
                    mediaId = mediaId,
                    qualityTag = qTag,
                    extension = ext,
                    treeUri = treeUri,
                )
                if (existing != null && !(mode == DownloadMode.VIDEO && subRequests.isNotEmpty() && subtitleDelivery != SubtitleDelivery.SEPARATE)) {
                    val existingName = existing.substringAfterLast('/')
                    if (mode == DownloadMode.VIDEO && subRequests.isNotEmpty()) {
                        val subPid = UUID.randomUUID().toString()
                        activeProcessId = subPid
                        val multiOutcome = runCatching {
                            ZarditEngine.downloadSubtitlesOnly(
                                context = applicationContext,
                                url = url,
                                mediaFileName = existingName,
                                tracks = subRequests,
                                useInstagramCookies = useInstagramCookies,
                                treeUri = treeUri,
                                processId = subPid,
                                checkExisting = true,
                            ) { pct, statusLine ->
                                updateProgress(title, pct, statusLine)
                            }
                        }.getOrElse { err ->
                            val msg = ZarditParser.friendlySubtitleError(err.message ?: "")
                            DiagnosticLog.log("SubErr", msg)
                            ZarditEngine.MultiSubtitleOutcome(errors = listOf(msg))
                        }
                        if (!cancelled.get() && !paused.get()) {
                            pausedWorkDir?.deleteRecursively()
                            pausedWorkDir = null
                            lastStartIntent = null
                            val savedNames = multiOutcome.savedFiles.map { it.fileName }
                            val existingNames = multiOutcome.existingFiles.map { it.substringAfterLast('/') }
                            val allNames = savedNames + existingNames
                            finishCompleted(
                                title = title,
                                savedLocation = existing,
                                alreadyExisted = savedNames.isEmpty() && multiOutcome.errors.isEmpty(),
                                fileName = existingName,
                                subtitleFileName = allNames.firstOrNull(),
                                subtitleError = multiOutcome.errors.joinToString("; ").ifBlank { null },
                                subtitleFileNames = allNames,
                                subtitleErrors = multiOutcome.errors,
                            )
                        }
                        return@launch
                    }
                    finishCompleted(
                        title = title,
                        savedLocation = existing,
                        alreadyExisted = true,
                        fileName = existingName,
                    )
                    return@launch
                }

                val pid = UUID.randomUUID().toString()
                activeProcessId = pid
                val activeWorkDir = resumeWorkDir ?: pausedWorkDir
                val activeSubs = if (mode == DownloadMode.VIDEO && subtitleWorkflow == SubtitleWorkflowMode.VIDEO_WITH_SUBTITLES) {
                    subRequests
                } else {
                    emptyList()
                }
                val saved = ZarditEngine.download(
                    context = applicationContext,
                    url = url,
                    mode = mode,
                    videoHeight = videoHeight,
                    audioOption = audioOption,
                    treeUri = treeUri,
                    processId = pid,
                    directVideoUrl = directVideoUrl,
                    directAudioUrl = directAudioUrl,
                    useInstagramCookies = useInstagramCookies,
                    customTitle = customTitle,
                    formatId = formatId,
                    needsAudioMux = needsAudioMux,
                    resumeDir = activeWorkDir,
                    shouldKeepWorkDirOnExit = { paused.get() },
                    coverUrl = thumbnailUrl,
                    artistName = platform.substringBefore(" ·").takeIf { it.isNotBlank() },
                    subtitles = activeSubs,
                    subtitleDelivery = subtitleDelivery,
                    clipStartSec = clipRange?.startSeconds,
                    clipEndSec = clipRange?.endSeconds,
                ) { pct, statusLine ->
                    updateProgress(title, pct, statusLine)
                }

                if (!cancelled.get() && !paused.get()) {
                    pausedWorkDir?.deleteRecursively()
                    pausedWorkDir = null
                    lastStartIntent = null
                    val historyId = "${mediaId}_${qTag}_$ext"
                    recordHistoryWithAsyncThumb(
                        historyStore,
                        HistoryItem(
                            id = historyId,
                            mediaId = mediaId,
                            title = title,
                            platform = platform,
                            qualityLabel = qTag,
                            fileName = saved.fileName,
                            savedLocation = saved.savedLocation,
                            contentUri = saved.contentUri,
                            timestampMs = System.currentTimeMillis(),
                            thumbnailPath = null,
                            fileSizeBytes = saved.fileSizeBytes,
                        ),
                        thumbnailUrl,
                    )
                    finishCompleted(
                        title = title,
                        savedLocation = saved.savedLocation,
                        alreadyExisted = false,
                        contentUri = saved.contentUri,
                        fileName = saved.fileName,
                        subtitleFileName = saved.subtitleFileName,
                        subtitleError = saved.subtitleError,
                        subtitleFileNames = saved.subtitleFileNames,
                        subtitleErrors = saved.subtitleErrors,
                        embeddedSubtitleLabels = saved.embeddedSubtitleLabels,
                        embedError = saved.embedError,
                    )
                }
            } catch (t: Throwable) {
                if (!cancelled.get() && !paused.get()) {
                    pausedWorkDir?.deleteRecursively()
                    pausedWorkDir = null
                    DiagnosticLog.log("DownloadErr", t.message ?: t::class.java.simpleName)
                    val msg = t.message?.take(200) ?: "Download failed."
                    _state.value = DownloadState.Failed(msg)
                    val mgr = getSystemService(NotificationManager::class.java)
                    mgr.notify(
                        NOTIFICATION_ID + 1,
                        buildNotification(
                            title = "Download failed",
                            text = msg,
                            progress = 0,
                            indeterminate = false,
                            ongoing = false,
                        ),
                    )
                }
            } finally {
                if (jobToken == activeJobToken) {
                    val nextQueued = if (!cancelled.get() && !paused.get()) dequeueQuickDownload() else null
                    if (nextQueued != null) {
                        startQuickDownloadJob(nextQueued)
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
    }

    private fun startQuickDownloadJob(request: QuickDownloadRequest) {
        ensureNotificationChannel()
        cancelled.set(false)
        paused.set(false)
        val platformName = ZarditParser.detectPlatformName(request.url)
        val initialTitle = "Quick Download · $platformName"
        lastTitle = initialTitle
        lastPct = 0f

        val initNote = buildNotification(
            title = initialTitle,
            text = "Preparing download…",
            progress = 0,
            indeterminate = true,
            ongoing = true,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initNote,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, initNote)
        }
        _state.value = DownloadState.Running(
            title = initialTitle,
            progressPercent = 0f,
            statusLine = "Preparing download…",
        )

        activeJob?.cancel()
        val jobToken = ++activeJobToken
        activeJob = scope.launch {
            var handedOffToDownload = false
            try {
                val app = application as ZarditApp
                val initRes = app.initResult.filterNotNull().first()
                initRes.getOrThrow()
                if (cancelled.get() || paused.get()) return@launch

                val prefs = ZarditPrefs(applicationContext)
                if (prefs.isWifiOnlyDownloadsEnabled() && !ZarditEngine.isWifiConnected(applicationContext)) {
                    throw IllegalStateException("Wi-Fi only mode is enabled.")
                }

                updateProgress(initialTitle, 0f, "Fetching link info…")
                val preview = ZarditEngine.fetchPreview(applicationContext, request.url)
                if (cancelled.get() || paused.get()) return@launch

                val cfg = request.configOverride ?: prefs.getQuickDownloadConfig()
                val ffmpegOk = FfmpegAddonManager.isInstalled(applicationContext)
                val fbConnected = FacebookAuth.hasSession(applicationContext)
                val resolved = QuickDownloadResolver.resolve(
                    preview = preview,
                    config = cfg,
                    ffmpegAvailable = ffmpegOk,
                    facebookConnected = fbConnected,
                ) ?: throw IllegalStateException("No downloadable media found for this link.")

                val sub = resolved.selectedSubtitle
                val audioOpt = ZarditEngine.findAudioOption(resolved.audioId)
                pausedWorkDir?.deleteRecursively()
                pausedWorkDir = File(applicationContext.cacheDir, "zardit_dl_work_${resolved.mediaId.hashCode()}")
                handedOffToDownload = true
                startDownload(
                    url = resolved.url,
                    mediaId = resolved.mediaId,
                    title = resolved.title,
                    platform = resolved.platform,
                    mode = resolved.mode,
                    videoHeight = resolved.videoHeight ?: cfg.videoHeight,
                    audioOption = audioOpt,
                    imageFormat = resolved.imageFormat,
                    imageUrls = resolved.imageUrls,
                    batchUrls = resolved.batchUrls,
                    batchTitles = resolved.batchTitles,
                    batchIds = resolved.batchIds,
                    batchThumbs = resolved.batchThumbs,
                    batchKinds = resolved.batchKinds,
                    batchDirectVideos = resolved.batchDirectVideos,
                    batchDirectAudios = resolved.batchDirectAudios,
                    batchFormatIds = resolved.batchFormatIds,
                    batchNeedsMux = resolved.batchNeedsMux.toBooleanArray(),
                    thumbnailUrl = resolved.thumbnailUrl,
                    directVideoUrl = resolved.directVideoUrl,
                    directAudioUrl = resolved.directAudioUrl,
                    useInstagramCookies = resolved.useInstagramCookies,
                    customTitle = resolved.customTitle,
                    formatId = resolved.formatId,
                    needsAudioMux = resolved.needsAudioMux,
                    subtitleLang = sub?.lang,
                    subtitleAuto = sub?.isAuto ?: false,
                    subtitleUrl = sub?.url,
                    subtitleExt = sub?.formatExt,
                    subtitleWorkflow = resolved.subtitleWorkflow,
                    subtitleDelivery = resolved.subtitleDelivery,
                    subtitleLangs = if (sub != null) listOf(sub.lang) else emptyList(),
                    subtitleAutos = if (sub != null) booleanArrayOf(sub.isAuto) else BooleanArray(0),
                    subtitleUrls = if (sub != null) listOf(sub.url.orEmpty()) else emptyList(),
                    subtitleExts = if (sub != null) listOf(sub.formatExt) else emptyList(),
                    subtitleTitles = if (sub != null) listOf(sub.label) else emptyList(),
                )
            } catch (t: Throwable) {
                if (!cancelled.get() && !paused.get()) {
                    DiagnosticLog.log("QuickDlErr", t.message ?: t::class.java.simpleName)
                    val msg = t.message?.take(200) ?: "Quick Download failed."
                    _state.value = DownloadState.Failed(msg)
                    val retryIntent = Intent(this@DownloadService, MainActivity::class.java).apply {
                        action = Intent.ACTION_SEND
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, request.url)
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    val retryPending = PendingIntent.getActivity(
                        this@DownloadService,
                        request.url.hashCode(),
                        retryIntent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    val note = NotificationCompat.Builder(this@DownloadService, ALERT_CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_stat_zardit)
                        .setColor(NOTIFICATION_ACCENT_COLOR)
                        .setLargeIcon(BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher))
                        .setContentTitle("Quick Download failed — tap to open")
                        .setContentText(msg)
                        .setDefaults(NotificationCompat.DEFAULT_ALL)
                        .setOngoing(false)
                        .setAutoCancel(true)
                        .setContentIntent(retryPending)
                        .build()
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, note)
                }
            } finally {
                if (!handedOffToDownload && jobToken == activeJobToken) {
                    val nextQueued = if (!cancelled.get() && !paused.get()) dequeueQuickDownload() else null
                    if (nextQueued != null) {
                        startQuickDownloadJob(nextQueued)
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
    }

    private fun updateProgress(title: String, pct: Float, statusLine: String) {
        if (cancelled.get() || paused.get()) return
        lastPct = pct
        _state.value = DownloadState.Running(
            title = title,
            progressPercent = pct,
            statusLine = statusLine,
        )
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = title,
                text = statusLine,
                progress = pct.toInt(),
                indeterminate = pct <= 0f,
                ongoing = true,
            ),
        )
    }

    private fun finishCompleted(
        title: String,
        savedLocation: String,
        alreadyExisted: Boolean,
        contentUri: String? = null,
        fileName: String = "",
        subtitleFileName: String? = null,
        subtitleError: String? = null,
        subtitleFileNames: List<String> = emptyList(),
        subtitleErrors: List<String> = emptyList(),
        embeddedSubtitleLabels: List<String> = emptyList(),
        embedError: String? = null,
    ) {
        _state.value = DownloadState.Completed(
            title = title,
            savedLocation = savedLocation,
            alreadyExisted = alreadyExisted,
            contentUri = contentUri,
            fileName = fileName,
            subtitleFileName = subtitleFileName,
            subtitleError = subtitleError,
            subtitleFileNames = subtitleFileNames,
            subtitleErrors = subtitleErrors,
            embeddedSubtitleLabels = embeddedSubtitleLabels,
            embedError = embedError,
        )
        val hasFailures = subtitleErrors.isNotEmpty() || !subtitleError.isNullOrBlank() || !embedError.isNullOrBlank()
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(
            NOTIFICATION_ID + 1,
            buildNotification(
                title = if (hasFailures) "Saved (subtitles failed): $title" else "Saved: $title",
                text = if (hasFailures) "$savedLocation · ${subtitleErrors.firstOrNull() ?: embedError ?: subtitleError}" else savedLocation,
                progress = 100,
                indeterminate = false,
                ongoing = false,
            ),
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.deleteNotificationChannel(LEGACY_CHANNEL_ID)

            val progressChannel = NotificationChannel(
                PROGRESS_CHANNEL_ID,
                "Download Progress",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Live progress bar for active media downloads"
                setShowBadge(false)
            }

            val defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "Download Status",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alerts when downloads finish or fail"
                enableVibration(true)
                setSound(defaultSound, audioAttrs)
            }

            mgr.createNotificationChannel(progressChannel)
            mgr.createNotificationChannel(alertChannel)
        }
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
        ongoing: Boolean,
    ) = NotificationCompat.Builder(
        this,
        if (ongoing) PROGRESS_CHANNEL_ID else ALERT_CHANNEL_ID,
    )
        .setSmallIcon(R.drawable.ic_stat_zardit)
        .setColor(NOTIFICATION_ACCENT_COLOR)
        .setContentTitle(title)
        .setContentText(text)
        .setOnlyAlertOnce(ongoing)
        .setOngoing(ongoing)
        .setAutoCancel(!ongoing)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .apply {
            if (ongoing) {
                setProgress(100, progress, indeterminate)
                val cancelPending = PendingIntent.getService(
                    this@DownloadService,
                    1,
                    Intent(this@DownloadService, DownloadService::class.java).apply {
                        action = ACTION_CANCEL
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                addAction(0, "Cancel", cancelPending)
            } else {
                setDefaults(NotificationCompat.DEFAULT_ALL)
                setLargeIcon(BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher))
            }
        }
        .build()

    private fun recordHistoryWithAsyncThumb(
        historyStore: HistoryStore,
        item: HistoryItem,
        thumbUrl: String?,
    ) {
        if (ZarditPrefs(applicationContext).isIncognitoMode()) return
        historyStore.add(item)
        if (!thumbUrl.isNullOrBlank()) {
            scope.launch {
                val cached = runCatching {
                    ZarditEngine.cacheHistoryThumbnail(applicationContext, item.id, thumbUrl)
                }.getOrNull()
                if (!cached.isNullOrBlank()) {
                    historyStore.updateThumbnail(item.id, cached)
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val LEGACY_CHANNEL_ID = "zardit_downloads"
        internal const val PROGRESS_CHANNEL_ID = "zardit_download_progress_v2"
        internal const val ALERT_CHANNEL_ID = "zardit_download_alerts_v2"
        private const val NOTIFICATION_ACCENT_COLOR = 0xFFE11D48.toInt()
        private const val NOTIFICATION_ID = 1001

        private const val ACTION_START = "io.github.cptmaverick_22.zardit.action.START"
        private const val ACTION_QUICK_DOWNLOAD = "io.github.cptmaverick_22.zardit.action.QUICK_DOWNLOAD"
        private const val ACTION_PAUSE = "io.github.cptmaverick_22.zardit.action.PAUSE"
        private const val ACTION_RESUME = "io.github.cptmaverick_22.zardit.action.RESUME"
        private const val ACTION_CANCEL = "io.github.cptmaverick_22.zardit.action.CANCEL"
        private const val EXTRA_QUICK_HAS_OVERRIDE = "extra_quick_has_override"
        private const val EXTRA_QUICK_MODE = "extra_quick_mode"
        private const val EXTRA_QUICK_SUBTITLES = "extra_quick_subtitles"
        private const val EXTRA_SAVE_THUMBNAIL = "extra_save_thumbnail"
        private const val EXTRA_IS_RESUME = "extra_is_resume"
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_MEDIA_ID = "extra_media_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_PLATFORM = "extra_platform"
        private const val EXTRA_MODE = "extra_mode"
        private const val EXTRA_VIDEO_HEIGHT = "extra_video_height"
        private const val EXTRA_AUDIO_ID = "extra_audio_id"
        private const val EXTRA_IMAGE_FORMAT = "extra_image_format"
        private const val EXTRA_IMAGE_URLS = "extra_image_urls"
        private const val EXTRA_BATCH_URLS = "extra_batch_urls"
        private const val EXTRA_BATCH_TITLES = "extra_batch_titles"
        private const val EXTRA_BATCH_IDS = "extra_batch_ids"
        private const val EXTRA_BATCH_THUMBS = "extra_batch_thumbs"
        private const val EXTRA_BATCH_KINDS = "extra_batch_kinds"
        private const val EXTRA_BATCH_DIRECT_VIDEOS = "extra_batch_direct_videos"
        private const val EXTRA_BATCH_DIRECT_AUDIOS = "extra_batch_direct_audios"
        private const val EXTRA_BATCH_FORMAT_IDS = "extra_batch_format_ids"
        private const val EXTRA_BATCH_NEEDS_MUX = "extra_batch_needs_mux"
        private const val EXTRA_THUMBNAIL_URL = "extra_thumbnail_url"
        private const val EXTRA_DIRECT_VIDEO_URL = "extra_direct_video_url"
        private const val EXTRA_DIRECT_AUDIO_URL = "extra_direct_audio_url"
        private const val EXTRA_USE_IG_COOKIES = "extra_use_ig_cookies"
        private const val EXTRA_CUSTOM_TITLE = "extra_custom_title"
        private const val EXTRA_FORMAT_ID = "extra_format_id"
        private const val EXTRA_NEEDS_AUDIO_MUX = "extra_needs_audio_mux"
        private const val EXTRA_SUBTITLE_LANG = "extra_subtitle_lang"
        private const val EXTRA_SUBTITLE_AUTO = "extra_subtitle_auto"
        private const val EXTRA_SUBTITLE_URL = "extra_subtitle_url"
        private const val EXTRA_SUBTITLE_EXT = "extra_subtitle_ext"
        private const val EXTRA_SUBTITLE_WORKFLOW = "extra_subtitle_workflow"
        private const val EXTRA_SUBTITLE_DELIVERY = "extra_subtitle_delivery"
        private const val EXTRA_SUBTITLE_LANGS = "extra_subtitle_langs"
        private const val EXTRA_SUBTITLE_AUTOS = "extra_subtitle_autos"
        private const val EXTRA_SUBTITLE_URLS = "extra_subtitle_urls"
        private const val EXTRA_SUBTITLE_EXTS = "extra_subtitle_exts"
        private const val EXTRA_SUBTITLE_TITLES = "extra_subtitle_titles"
        private const val EXTRA_CLIP_START_SEC = "extra_clip_start_sec"
        private const val EXTRA_CLIP_END_SEC = "extra_clip_end_sec"

        private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
        val state: StateFlow<DownloadState> = _state.asStateFlow()

        @Volatile
        private var lastStartIntent: Intent? = null

        @Volatile
        private var pausedWorkDir: File? = null

        private data class QuickDownloadRequest(
            val url: String,
            val configOverride: QuickDownloadConfig? = null,
        )

        private val quickQueueLock = Any()
        private val quickQueue = ArrayDeque<QuickDownloadRequest>()

        private fun enqueueQuickDownload(req: QuickDownloadRequest): Int = synchronized(quickQueueLock) {
            quickQueue.addLast(req)
            quickQueue.size
        }

        private fun dequeueQuickDownload(): QuickDownloadRequest? = synchronized(quickQueueLock) {
            if (quickQueue.isEmpty()) null else quickQueue.removeFirst()
        }

        private fun clearQuickQueue() = synchronized(quickQueueLock) {
            quickQueue.clear()
        }

        fun isBusy(): Boolean = _state.value is DownloadState.Running

        fun startQuickDownload(
            context: Context,
            url: String,
            configOverride: QuickDownloadConfig? = null,
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_QUICK_DOWNLOAD
                putExtra(EXTRA_URL, url)
                if (configOverride != null) {
                    putExtra(EXTRA_QUICK_HAS_OVERRIDE, true)
                    putExtra(EXTRA_QUICK_MODE, configOverride.mode.name)
                    putExtra(EXTRA_VIDEO_HEIGHT, configOverride.videoHeight)
                    putExtra(EXTRA_AUDIO_ID, configOverride.audioId)
                    putExtra(EXTRA_IMAGE_FORMAT, configOverride.imageFormat.name)
                    putExtra(EXTRA_QUICK_SUBTITLES, configOverride.includeSubtitles)
                    putExtra(EXTRA_SAVE_THUMBNAIL, configOverride.saveThumbnail)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun resetState() {
            if (_state.value !is DownloadState.Running && _state.value !is DownloadState.Paused) {
                _state.value = DownloadState.Idle
            }
        }

        fun start(
            context: Context,
            url: String,
            mediaId: String,
            title: String,
            platform: String,
            mode: DownloadMode,
            videoHeight: Int?,
            audioId: String?,
            imageFormat: ImageFormat = ImageFormat.ORIGINAL,
            imageUrls: List<String> = emptyList(),
            batchUrls: List<String> = emptyList(),
            batchTitles: List<String> = emptyList(),
            batchIds: List<String> = emptyList(),
            batchThumbs: List<String> = emptyList(),
            batchKinds: List<String> = emptyList(),
            batchDirectVideos: List<String> = emptyList(),
            batchDirectAudios: List<String> = emptyList(),
            batchFormatIds: List<String> = emptyList(),
            batchNeedsMux: List<Boolean> = emptyList(),
            thumbnailUrl: String? = null,
            directVideoUrl: String? = null,
            directAudioUrl: String? = null,
            useInstagramCookies: Boolean = false,
            customTitle: String? = null,
            formatId: String? = null,
            needsAudioMux: Boolean = false,
            subtitleLang: String? = null,
            subtitleAuto: Boolean = false,
            subtitleUrl: String? = null,
            subtitleExt: String? = null,
            subtitleWorkflow: SubtitleWorkflowMode = SubtitleWorkflowMode.VIDEO_ONLY,
            subtitleDelivery: SubtitleDelivery = SubtitleDelivery.SEPARATE,
            subtitleTracks: List<ZarditEngine.SubtitleTrackRequest> = emptyList(),
            clipStartSec: Int? = null,
            clipEndSec: Int? = null,
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_MEDIA_ID, mediaId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_PLATFORM, platform)
                putExtra(EXTRA_MODE, mode.name)
                putExtra(EXTRA_VIDEO_HEIGHT, videoHeight ?: 1080)
                putExtra(EXTRA_AUDIO_ID, audioId)
                putExtra(EXTRA_IMAGE_FORMAT, imageFormat.name)
                putStringArrayListExtra(EXTRA_IMAGE_URLS, ArrayList(imageUrls))
                putStringArrayListExtra(EXTRA_BATCH_URLS, ArrayList(batchUrls))
                putStringArrayListExtra(EXTRA_BATCH_TITLES, ArrayList(batchTitles))
                putStringArrayListExtra(EXTRA_BATCH_IDS, ArrayList(batchIds))
                putStringArrayListExtra(EXTRA_BATCH_THUMBS, ArrayList(batchThumbs))
                putStringArrayListExtra(EXTRA_BATCH_KINDS, ArrayList(batchKinds))
                putStringArrayListExtra(EXTRA_BATCH_DIRECT_VIDEOS, ArrayList(batchDirectVideos))
                putStringArrayListExtra(EXTRA_BATCH_DIRECT_AUDIOS, ArrayList(batchDirectAudios))
                putStringArrayListExtra(EXTRA_BATCH_FORMAT_IDS, ArrayList(batchFormatIds))
                putExtra(EXTRA_BATCH_NEEDS_MUX, batchNeedsMux.toBooleanArray())
                putExtra(EXTRA_THUMBNAIL_URL, thumbnailUrl)
                putExtra(EXTRA_DIRECT_VIDEO_URL, directVideoUrl)
                putExtra(EXTRA_DIRECT_AUDIO_URL, directAudioUrl)
                putExtra(EXTRA_USE_IG_COOKIES, useInstagramCookies)
                putExtra(EXTRA_CUSTOM_TITLE, customTitle)
                putExtra(EXTRA_FORMAT_ID, formatId)
                putExtra(EXTRA_NEEDS_AUDIO_MUX, needsAudioMux)
                putExtra(EXTRA_SUBTITLE_LANG, subtitleLang)
                putExtra(EXTRA_SUBTITLE_AUTO, subtitleAuto)
                putExtra(EXTRA_SUBTITLE_URL, subtitleUrl)
                putExtra(EXTRA_SUBTITLE_EXT, subtitleExt)
                putExtra(EXTRA_SUBTITLE_WORKFLOW, subtitleWorkflow.name)
                putExtra(EXTRA_SUBTITLE_DELIVERY, subtitleDelivery.name)
                putStringArrayListExtra(EXTRA_SUBTITLE_LANGS, ArrayList(subtitleTracks.map { it.lang }))
                putExtra(EXTRA_SUBTITLE_AUTOS, subtitleTracks.map { it.isAuto }.toBooleanArray())
                putStringArrayListExtra(EXTRA_SUBTITLE_URLS, ArrayList(subtitleTracks.map { it.url.orEmpty() }))
                putStringArrayListExtra(EXTRA_SUBTITLE_EXTS, ArrayList(subtitleTracks.map { it.ext }))
                putStringArrayListExtra(EXTRA_SUBTITLE_TITLES, ArrayList(subtitleTracks.map { it.displayTitle }))
                if (clipStartSec != null && clipEndSec != null && clipStartSec >= 0 && clipEndSec > clipStartSec) {
                    putExtra(EXTRA_CLIP_START_SEC, clipStartSec)
                    putExtra(EXTRA_CLIP_END_SEC, clipEndSec)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun pause(context: Context) {
            if (_state.value !is DownloadState.Running) return
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_PAUSE
            }
            runCatching { context.startService(intent) }
        }

        fun resume(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_RESUME
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            if (_state.value is DownloadState.Paused) {
                pausedWorkDir?.deleteRecursively()
                pausedWorkDir = null
                lastStartIntent = null
                _state.value = DownloadState.Cancelled
                return
            }
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { context.startService(intent) }
        }
    }
}
