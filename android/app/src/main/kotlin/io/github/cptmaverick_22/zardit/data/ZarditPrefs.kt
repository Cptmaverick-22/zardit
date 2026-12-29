package io.github.cptmaverick_22.zardit.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.cptmaverick_22.zardit.downloader.AccentColor
import io.github.cptmaverick_22.zardit.downloader.DockStyle
import io.github.cptmaverick_22.zardit.downloader.ImageFormat
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadConfig
import io.github.cptmaverick_22.zardit.downloader.QuickDownloadMode
import io.github.cptmaverick_22.zardit.downloader.SavedSelectionEntry
import io.github.cptmaverick_22.zardit.downloader.ThemeMode
import io.github.cptmaverick_22.zardit.downloader.ZarditParser

class ZarditPrefs(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("zardit_prefs", Context.MODE_PRIVATE)

    fun getThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME, ThemeMode.AUTO.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.AUTO.name) }
            .getOrDefault(ThemeMode.AUTO)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
    }

    fun getDockStyle(): DockStyle {
        val raw = prefs.getString(KEY_DOCK_STYLE, DockStyle.FROSTED.name)
        return runCatching { DockStyle.valueOf(raw ?: DockStyle.FROSTED.name) }
            .getOrDefault(DockStyle.FROSTED)
    }

    fun setDockStyle(style: DockStyle) {
        prefs.edit().putString(KEY_DOCK_STYLE, style.name).apply()
    }

    fun getDefaultVideoQuality(): Int = prefs.getInt(KEY_DEFAULT_VIDEO_QUALITY, 1080)

    fun setDefaultVideoQuality(height: Int) {
        prefs.edit().putInt(KEY_DEFAULT_VIDEO_QUALITY, height).apply()
    }

    fun getDefaultAudioId(): String = prefs.getString(KEY_DEFAULT_AUDIO_ID, "orig_m4a") ?: "orig_m4a"

    fun setDefaultAudioId(audioId: String) {
        val clean = audioId.trim().ifEmpty { "orig_m4a" }
        prefs.edit().putString(KEY_DEFAULT_AUDIO_ID, clean).apply()
    }

    fun getAccentColor(): AccentColor {
        val raw = prefs.getString(KEY_ACCENT_COLOR, AccentColor.RED.name)
        return runCatching { AccentColor.valueOf(raw ?: AccentColor.RED.name) }
            .getOrDefault(AccentColor.RED)
    }

    fun setAccentColor(accent: AccentColor) {
        prefs.edit().putString(KEY_ACCENT_COLOR, accent.name).apply()
    }

    fun isWifiOnlyDownloadsEnabled(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, false)

    fun setWifiOnlyDownloadsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, enabled).apply()
    }

    fun getFragmentConcurrency(): Int =
        prefs.getInt(KEY_FRAGMENT_CONCURRENCY, DEFAULT_FRAGMENT_CONCURRENCY)
            .coerceIn(MIN_FRAGMENT_CONCURRENCY, MAX_FRAGMENT_CONCURRENCY)

    fun setFragmentConcurrency(count: Int) {
        prefs.edit().putInt(
            KEY_FRAGMENT_CONCURRENCY,
            count.coerceIn(MIN_FRAGMENT_CONCURRENCY, MAX_FRAGMENT_CONCURRENCY),
        ).apply()
    }

    fun isMultiRangeDownloadEnabled(): Boolean = prefs.getBoolean(KEY_MULTI_RANGE_DOWNLOAD, true)

    fun setMultiRangeDownloadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MULTI_RANGE_DOWNLOAD, enabled).apply()
    }

    fun isQuickDownloadEnabled(): Boolean = prefs.getBoolean(KEY_QUICK_DL_ENABLED, true)

    fun setQuickDownloadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_QUICK_DL_ENABLED, enabled).apply()
    }

    fun isQuickDownloadAskBefore(): Boolean = prefs.getBoolean(KEY_QUICK_DL_ASK_BEFORE, false)

    fun setQuickDownloadAskBefore(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_QUICK_DL_ASK_BEFORE, enabled).apply()
    }

    fun getQuickDownloadMode(): QuickDownloadMode {
        val raw = prefs.getString(KEY_QUICK_DL_MODE, QuickDownloadMode.VIDEO.name)
        return runCatching { QuickDownloadMode.valueOf(raw ?: QuickDownloadMode.VIDEO.name) }
            .getOrDefault(QuickDownloadMode.VIDEO)
    }

    fun setQuickDownloadMode(mode: QuickDownloadMode) {
        prefs.edit().putString(KEY_QUICK_DL_MODE, mode.name).apply()
    }

    fun getQuickDownloadVideoHeight(): Int =
        prefs.getInt(KEY_QUICK_DL_VIDEO_HEIGHT, getDefaultVideoQuality())

    fun setQuickDownloadVideoHeight(height: Int) {
        prefs.edit().putInt(KEY_QUICK_DL_VIDEO_HEIGHT, height).apply()
    }

    fun getQuickDownloadAudioId(): String =
        prefs.getString(KEY_QUICK_DL_AUDIO_ID, getDefaultAudioId()) ?: getDefaultAudioId()

    fun setQuickDownloadAudioId(audioId: String) {
        val clean = audioId.trim().ifEmpty { "orig_m4a" }
        prefs.edit().putString(KEY_QUICK_DL_AUDIO_ID, clean).apply()
    }

    fun getQuickDownloadImageFormat(): ImageFormat {
        val raw = prefs.getString(KEY_QUICK_DL_IMAGE_FORMAT, ImageFormat.ORIGINAL.name)
        return runCatching { ImageFormat.valueOf(raw ?: ImageFormat.ORIGINAL.name) }
            .getOrDefault(ImageFormat.ORIGINAL)
    }

    fun setQuickDownloadImageFormat(format: ImageFormat) {
        prefs.edit().putString(KEY_QUICK_DL_IMAGE_FORMAT, format.name).apply()
    }

    fun isQuickDownloadSubtitlesEnabled(): Boolean = prefs.getBoolean(KEY_QUICK_DL_SUBTITLES, false)

    fun setQuickDownloadSubtitlesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_QUICK_DL_SUBTITLES, enabled).apply()
    }

    fun isQuickDownloadSaveThumbnailEnabled(): Boolean = prefs.getBoolean(KEY_QUICK_DL_SAVE_THUMB, true)

    fun setQuickDownloadSaveThumbnailEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_QUICK_DL_SAVE_THUMB, enabled).apply()
    }

    fun getQuickDownloadConfig(): QuickDownloadConfig = QuickDownloadConfig(
        mode = getQuickDownloadMode(),
        videoHeight = getQuickDownloadVideoHeight(),
        audioId = getQuickDownloadAudioId(),
        imageFormat = getQuickDownloadImageFormat(),
        includeSubtitles = isQuickDownloadSubtitlesEnabled(),
        saveThumbnail = isQuickDownloadSaveThumbnailEnabled(),
    )

    fun getTreeUri(): Uri? {
        val raw = prefs.getString(KEY_TREE_URI, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun setTreeUri(uri: Uri?) {
        if (uri == null) {
            prefs.edit().remove(KEY_TREE_URI).apply()
        } else {
            prefs.edit().putString(KEY_TREE_URI, uri.toString()).apply()
        }
    }

    fun getFolderDisplayName(): String {
        val uri = getTreeUri() ?: return "Downloads/Zardit"
        val doc = DocumentFile.fromTreeUri(appContext, uri)
        return doc?.name?.ifBlank { null } ?: "Custom folder"
    }

    fun isAppUpdateAutoCheckEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)

    fun setAppUpdateAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
    }

    fun isCheckUpdatesEveryLaunchEnabled(): Boolean =
        prefs.getBoolean(KEY_CHECK_UPDATES_EVERY_LAUNCH, false)

    fun setCheckUpdatesEveryLaunchEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CHECK_UPDATES_EVERY_LAUNCH, enabled).apply()
    }

    fun getLastAppUpdateCheckMs(): Long = prefs.getLong(KEY_LAST_APP_UPDATE_CHECK, 0L)

    fun setLastAppUpdateCheckMs(tsMs: Long) {
        prefs.edit().putLong(KEY_LAST_APP_UPDATE_CHECK, tsMs).apply()
    }

    fun getInstalledApkSha256(): String = prefs.getString(KEY_INSTALLED_APK_SHA, "") ?: ""

    fun setInstalledApkSha256(sha: String) {
        prefs.edit().putString(KEY_INSTALLED_APK_SHA, sha).apply()
    }

    fun getDismissedApkSha256(): String = prefs.getString(KEY_DISMISSED_APK_SHA, "") ?: ""

    fun setDismissedApkSha256(sha: String) {
        prefs.edit().putString(KEY_DISMISSED_APK_SHA, sha).apply()
    }

    fun getDismissedVersion(): String = prefs.getString(KEY_DISMISSED_VERSION, "") ?: ""

    fun setDismissedVersion(version: String) {
        prefs.edit().putString(KEY_DISMISSED_VERSION, version).apply()
    }

    @Synchronized
    fun getPlaylistSelection(urlKey: String): SavedSelectionEntry? {
        if (urlKey.isBlank()) return null
        val map = ZarditParser.decodeSavedSelections(prefs.getString(KEY_PLAYLIST_SELECTIONS, ""))
        return map[urlKey.trim()]
    }

    @Synchronized
    fun savePlaylistSelection(urlKey: String, entry: SavedSelectionEntry) {
        if (urlKey.isBlank() || isIncognitoMode()) return
        val cleanKey = urlKey.trim()
        val map = ZarditParser.decodeSavedSelections(prefs.getString(KEY_PLAYLIST_SELECTIONS, ""))
        map.remove(cleanKey)
        map[cleanKey] = entry.copy(updatedAtSec = System.currentTimeMillis() / 1000L)
        prefs.edit().putString(KEY_PLAYLIST_SELECTIONS, ZarditParser.encodeSavedSelections(map)).apply()
    }

    fun isIncognitoMode(): Boolean = prefs.getBoolean(KEY_INCOGNITO_MODE, false)

    fun setIncognitoMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INCOGNITO_MODE, enabled).apply()
    }

    fun isCropAudioArtworkEnabled(): Boolean = prefs.getBoolean(KEY_CROP_AUDIO_ARTWORK, false)

    fun setCropAudioArtworkEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CROP_AUDIO_ARTWORK, enabled).apply()
    }

    fun getRateLimitMbps(): Int {
        val raw = prefs.getInt(KEY_RATE_LIMIT_MBPS, 0)
        return if (raw in RATE_LIMIT_CHOICES) raw else 0
    }

    fun setRateLimitMbps(mbps: Int) {
        val safe = if (mbps in RATE_LIMIT_CHOICES) mbps else 0
        prefs.edit().putInt(KEY_RATE_LIMIT_MBPS, safe).apply()
    }

    fun isForceIpv4Enabled(): Boolean = prefs.getBoolean(KEY_FORCE_IPV4, false)

    fun setForceIpv4Enabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FORCE_IPV4, enabled).apply()
    }

    fun isRestrictFilenamesEnabled(): Boolean = prefs.getBoolean(KEY_RESTRICT_FILENAMES, false)

    fun setRestrictFilenamesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RESTRICT_FILENAMES, enabled).apply()
    }

    fun getSponsorBlockMode(): String {
        val raw = prefs.getString(KEY_SPONSORBLOCK_MODE, "off")?.trim()?.lowercase() ?: "off"
        return if (raw in SPONSORBLOCK_MODES) raw else "off"
    }

    fun setSponsorBlockMode(mode: String) {
        val norm = mode.trim().lowercase()
        val safe = if (norm in SPONSORBLOCK_MODES) norm else "off"
        prefs.edit().putString(KEY_SPONSORBLOCK_MODE, safe).apply()
    }

    fun isEmbedChaptersEnabled(): Boolean = prefs.getBoolean(KEY_EMBED_CHAPTERS, false)

    fun setEmbedChaptersEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EMBED_CHAPTERS, enabled).apply()
    }

    fun isOrganizeSubfoldersEnabled(): Boolean = prefs.getBoolean(KEY_ORGANIZE_SUBFOLDERS, false)

    fun setOrganizeSubfoldersEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ORGANIZE_SUBFOLDERS, enabled).apply()
    }

    @Synchronized
    fun clearPlaylistSelection(urlKey: String) {
        if (urlKey.isBlank()) return
        val cleanKey = urlKey.trim()
        val map = ZarditParser.decodeSavedSelections(prefs.getString(KEY_PLAYLIST_SELECTIONS, ""))
        if (map.remove(cleanKey) != null) {
            prefs.edit().putString(KEY_PLAYLIST_SELECTIONS, ZarditParser.encodeSavedSelections(map)).apply()
        }
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        private const val KEY_DOCK_STYLE = "dock_style"
        private const val KEY_DEFAULT_VIDEO_QUALITY = "default_video_quality"
        private const val KEY_DEFAULT_AUDIO_ID = "default_audio_id"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
        private const val KEY_TREE_URI = "download_tree_uri"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_app_updates"
        private const val KEY_CHECK_UPDATES_EVERY_LAUNCH = "check_updates_every_launch"
        private const val KEY_LAST_APP_UPDATE_CHECK = "last_app_update_check_ms"
        private const val KEY_INSTALLED_APK_SHA = "installed_apk_sha256"
        private const val KEY_DISMISSED_APK_SHA = "dismissed_apk_sha256"
        private const val KEY_DISMISSED_VERSION = "dismissed_app_version"
        private const val KEY_PLAYLIST_SELECTIONS = "playlist_selections"
        private const val KEY_FRAGMENT_CONCURRENCY = "fragment_concurrency"
        private const val KEY_MULTI_RANGE_DOWNLOAD = "multi_range_download"
        private const val KEY_QUICK_DL_ENABLED = "quick_dl_enabled"
        private const val KEY_QUICK_DL_ASK_BEFORE = "quick_dl_ask_before"
        private const val KEY_QUICK_DL_MODE = "quick_dl_mode"
        private const val KEY_QUICK_DL_VIDEO_HEIGHT = "quick_dl_video_height"
        private const val KEY_QUICK_DL_AUDIO_ID = "quick_dl_audio_id"
        private const val KEY_QUICK_DL_IMAGE_FORMAT = "quick_dl_image_format"
        private const val KEY_QUICK_DL_SUBTITLES = "quick_dl_subtitles"
        private const val KEY_QUICK_DL_SAVE_THUMB = "quick_dl_save_thumbnail"
        private const val KEY_INCOGNITO_MODE = "incognito_mode"
        private const val KEY_CROP_AUDIO_ARTWORK = "crop_audio_artwork"
        private const val KEY_RATE_LIMIT_MBPS = "rate_limit_mbps"
        private const val KEY_FORCE_IPV4 = "force_ipv4"
        private const val KEY_RESTRICT_FILENAMES = "restrict_filenames"
        private const val KEY_SPONSORBLOCK_MODE = "sponsorblock_mode"
        private const val KEY_EMBED_CHAPTERS = "embed_chapters"
        private const val KEY_ORGANIZE_SUBFOLDERS = "organize_subfolders"
        const val MIN_FRAGMENT_CONCURRENCY = 2
        const val DEFAULT_FRAGMENT_CONCURRENCY = 4
        const val MAX_FRAGMENT_CONCURRENCY = 6
        val RATE_LIMIT_CHOICES = listOf(0, 1, 2, 5, 10, 20)
        val SPONSORBLOCK_MODES = listOf("off", "remove", "mark")
        const val SPONSORBLOCK_CATEGORIES = "sponsor,selfpromo,interaction"
    }
}
