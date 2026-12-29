"""Zardit - graphical interface (Qt)."""

from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
import inspect
import logging
from pathlib import Path
import shutil
import sys
import threading
import time
import urllib.parse
import urllib.request

_ORIG_URLOPEN = urllib.request.urlopen

from PySide6.QtCore import QEvent, QObject, QPointF, QRectF, QSize, Qt, QThread, QTimer, QUrl, Signal
from PySide6.QtGui import (
    QBrush,
    QColor,
    QDesktopServices,
    QFont,
    QFontDatabase,
    QFontMetrics,
    QIcon,
    QImage,
    QKeySequence,
    QLinearGradient,
    QPainter,
    QPainterPath,
    QPalette,
    QPen,
    QPixmap,
    QPolygonF,
    QShortcut,
)
from PySide6.QtWidgets import (
    QAbstractItemView,
    QAbstractScrollArea,
    QApplication,
    QBoxLayout,
    QButtonGroup,
    QCheckBox,
    QComboBox,
    QDialog,
    QFileDialog,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLayout,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QMessageBox,
    QPlainTextEdit,
    QProgressBar,
    QProgressDialog,
    QPushButton,
    QRadioButton,
    QScrollArea,
    QSizePolicy,
    QStackedWidget,
    QStyle,
    QStyledItemDelegate,
    QSystemTrayIcon,
    QToolButton,
    QVBoxLayout,
    QWidget,
)

import updater

updater.activate()   # Must run before anything imports yt-dlp.

from updater import UpdateError
from zardit_core import app_updater
from zardit_core.app_updater import AppUpdateError
from zardit_core.formats import (
    is_image_gallery_entries,
    is_mixed_playlist_entries,
    playlist_kind_counts,
)
from zardit_core.urls import safe_urlopen

from config import (
    APP_LICENSE,
    APP_NAME,
    APP_SLUG,
    APP_TAGLINE,
    APP_VERSION,
    AUDIO_CHOICES,
    IG_BROWSER_LABELS,
    IG_BROWSERS,
    ORIGINAL_IMAGE,
    PLAYLIST_QUALITIES,
    RATE_LIMIT_CHOICES,
    SPONSORBLOCK_MODES,
    audio_label,
    get_crop_audio_artwork,
    get_embed_chapters,
    get_force_ipv4,
    get_incognito_mode,
    get_organize_subfolders,
    get_rate_limit_mbps,
    get_restrict_filenames,
    get_sponsorblock_mode,
    rate_limit_label,
    save_crop_audio_artwork,
    save_embed_chapters,
    save_force_ipv4,
    save_incognito_mode,
    save_organize_subfolders,
    save_rate_limit_mbps,
    save_restrict_filenames,
    save_sponsorblock_mode,
    sponsorblock_label,
    clear_playlist_selection,
    get_build_info,
    get_download_dir,
    get_fragment_concurrency,
    get_ig_browser,
    get_playlist_concurrency,
    get_playlist_selection,
    image_label,
    load_settings,
    remember_setting,
    resource_dir,
    save_download_dir,
    save_fragment_concurrency,
    save_ig_browser,
    save_playlist_concurrency,
    save_playlist_selection,
)

from desktop import notify, reveal_file

from downloader import (
    SUBTITLE_DELIVERY_BOTH,
    SUBTITLE_DELIVERY_EMBED,
    SUBTITLE_DELIVERY_SEPARATE,
    VIDEO_ID_PATTERN,
    DownloadError,
    PlaylistInfo,
    PlaylistLinkError,
    Reporter,
    _normalize_playlist_entries,
    audio_format_options,
    best_image_url,
    detect_platform,
    download_audio,
    download_image,
    download_playlist,
    download_subtitles,
    download_video,
    extract_media_url,
    extract_subtitle_tracks,
    fetch_playlist,
    fetch_video_info,
    format_duration,
    format_file_size,
    friendly_error,
    has_playlist_and_video,
    image_format_options,
    is_image_only_info,
    normalize_subtitle_selections,
    parse_instagram_source,
    parse_range,
    playlist_video_format_options,
    subtitle_availability_summary,
    subtitle_selection_summary,
    subtitle_track_type_label,
    summarize_video,
    video_format_options,
)
from zardit_core.formats import (
    SUBTITLE_MODE_SUBTITLES_ONLY,
    SUBTITLE_MODE_VIDEO_ONLY,
    SUBTITLE_MODE_VIDEO_WITH_SUBS,
    format_clip_timestamp,
    format_selection_ranges,
    resolve_restored_selection,
    validate_clip_range,
)
from zardit_core.urls import detect_known_platform_url, selection_url_key

from history import (
    add_history_entry,
    clear_history,
    load_history,
    remove_history_entry,
)

from logs import LOG_FILE, diagnostics_text, setup_logging
from theme import (
    ACCENT_MODES,
    ACCENT_PRESETS,
    GUI_PALETTES,
    THEME_LABELS,
    THEME_MODES,
    build_qt_stylesheet,
    get_gui_palette,
    get_saved_accent,
    get_saved_theme,
    normalize_theme_mode,
    save_accent,
    save_theme,
)


THUMBNAIL_MAX_BYTES = 5 * 1024 * 1024
CLOSE_WAIT_MS = 30000
NARROW_BREAKPOINT = 580
SIDEBAR_BREAKPOINT = 680
MEDIUM_BREAKPOINT = 860
WIDE_BREAKPOINT = 960

_BUNDLED_FONTS_LOADED = False
_FONT_FAMILIES = {
    "display": "",
    "sans": "",
    "mono": "",
}


def _preferred_font_hinting():
    if sys.platform == "win32":
        return QFont.HintingPreference.PreferDefaultHinting
    return QFont.HintingPreference.PreferNoHinting


def _pick_installed_font(candidates, installed):
    for name in candidates:
        if name in installed:
            return name
    return ""


def load_bundled_fonts():
    """Load platform-optimal UI fonts once; prefer native ClearType fonts on Windows."""

    global _BUNDLED_FONTS_LOADED
    if _BUNDLED_FONTS_LOADED:
        return dict(_FONT_FAMILIES)
    _BUNDLED_FONTS_LOADED = True

    if sys.platform == "win32" and QApplication.instance() is not None:
        installed = set(QFontDatabase.families())
        _FONT_FAMILIES["display"] = _pick_installed_font(
            ("Segoe UI Variable Display", "Segoe UI"), installed
        )
        _FONT_FAMILIES["sans"] = _pick_installed_font(
            ("Segoe UI Variable Text", "Segoe UI"), installed
        )
        _FONT_FAMILIES["mono"] = _pick_installed_font(
            ("Cascadia Mono", "Consolas"), installed
        )

    font_dir = resource_dir() / "assets" / "fonts"
    for key, fname, preferred in (
        ("display", "plus_jakarta_sans_var.ttf", "Plus Jakarta Sans"),
        ("sans", "dm_sans_var.ttf", "DM Sans"),
        ("mono", "jetbrains_mono_var.ttf", "JetBrains Mono"),
    ):
        if _FONT_FAMILIES[key]:
            continue
        fpath = font_dir / fname
        if fpath.is_file():
            fid = QFontDatabase.addApplicationFont(str(fpath))
            if fid >= 0:
                fams = QFontDatabase.applicationFontFamilies(fid)
                if preferred in fams:
                    _FONT_FAMILIES[key] = preferred
                elif fams:
                    _FONT_FAMILIES[key] = fams[0]
    return dict(_FONT_FAMILIES)


def make_mono_font(point_size=10, weight=QFont.Weight.Medium):
    fams = load_bundled_fonts()
    fam = fams.get("mono") or "monospace"
    f = QFont(fam, point_size)
    f.setWeight(weight)
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    f.setHintingPreference(_preferred_font_hinting())
    return f


# --------------------------------------------------------------------------
# Background work
# --------------------------------------------------------------------------

class TaskThread(QThread):
    """Runs a function off the window thread and reports back via signals."""

    done = Signal(object)
    failed = Signal(str)
    message = Signal(str, str)
    stage = Signal(str)
    progress = Signal(object, object, object, object)
    progress_done = Signal()
    playlist_item = Signal(int, int, str)

    def __init__(self, function, parent=None):
        super().__init__(parent)
        self.function = function

    def run(self):
        try:
            self.done.emit(self.function(self))

        except (DownloadError, UpdateError, AppUpdateError) as error:
            self.failed.emit(str(error))

        except Exception as error:
            logging.getLogger("zardit").error(
                "Unexpected error in a background task", exc_info=True
            )
            self.failed.emit(friendly_error(error))

    def detach(self):
        """Stop delivering results to the window (used while closing)."""

        for signal in (
            self.done, self.failed, self.message, self.stage,
            self.progress, self.progress_done, self.playlist_item,
        ):
            try:
                signal.disconnect()
            except (RuntimeError, TypeError):
                pass


class QtReporter(Reporter):
    """Forwards download events to the window through thread signals."""

    def __init__(self, thread):
        self.thread = thread
        self.last_progress = 0.0
        self._lock = threading.Lock()

    def message(self, text, level="info"):
        self.thread.message.emit(text, level)

    def stage(self, text):
        self.thread.stage.emit(text)

    def playlist_item(self, number, total, title):
        self.thread.playlist_item.emit(number, total, title)

    def progress(self, downloaded, total, speed, eta):
        # Limit updates to about ten per second across worker threads.
        now = time.monotonic()
        with self._lock:
            if now - self.last_progress < 0.1:
                return
            self.last_progress = now
        self.thread.progress.emit(downloaded, total, speed, eta)

    def progress_done(self):
        with self._lock:
            self.last_progress = 0.0
        self.thread.progress_done.emit()


class UpdateNotice(QObject):
    """Looks for newer yt-dlp and Zardit app builds in the background.

    A plain daemon thread is used, so it can never keep the app from closing.
    """

    found = Signal(str)
    app_found = Signal(object)

    def start(self):
        threading.Thread(target=self._run, daemon=True).start()

    def _run(self):
        version = updater.background_check()

        if version:
            try:
                self.found.emit(version)
            except RuntimeError:
                return   # The window was closed in the meantime.

        app_info = app_updater.background_check_app_update()
        if app_info and app_info.available:
            try:
                self.app_found.emit(app_info)
            except RuntimeError:
                pass


class PreviewNotice(QObject):
    """Loads carousel/playlist item preview images in background threads."""

    loaded = Signal(str, object)

    def __init__(self, parent=None):
        super().__init__(parent)
        self._batch_cancel = None

    def fetch(self, url):
        threading.Thread(
            target=self._run, args=(url,), daemon=True
        ).start()

    def fetch_batch(self, urls):
        unique = [u for u in dict.fromkeys(urls) if u]
        if self._batch_cancel is not None:
            self._batch_cancel.set()
        if not unique:
            self._batch_cancel = None
            return

        cancel = threading.Event()
        self._batch_cancel = cancel

        def worker():
            with ThreadPoolExecutor(max_workers=4) as pool:
                for url, data in zip(unique, pool.map(load_thumbnail, unique)):
                    if cancel.is_set():
                        return
                    if data:
                        try:
                            self.loaded.emit(url, data)
                        except RuntimeError:
                            return

        threading.Thread(target=worker, daemon=True).start()

    def _run(self, url):
        data = load_thumbnail(url)
        try:
            self.loaded.emit(url, data)
        except RuntimeError:
            pass


def load_thumbnail(url):
    """Download thumbnail bytes safely, or return None if unavailable."""

    if not url:
        return None

    try:
        request = urllib.request.Request(
            url, headers={"User-Agent": "Mozilla/5.0"}
        )
        patched = urllib.request.urlopen if urllib.request.urlopen is not _ORIG_URLOPEN else None

        with safe_urlopen(
            request,
            timeout=10,
            check_dns=True,
            require_https=True,
            urlopen=patched,
        ) as response:
            length = response.headers.get("Content-Length")

            if length and int(length) > THUMBNAIL_MAX_BYTES:
                return None

            data = response.read(THUMBNAIL_MAX_BYTES + 1)

            if len(data) > THUMBNAIL_MAX_BYTES:
                return None

            return data

    except Exception:
        return None


def _entry_thumb_url(entry):
    """Return the best thumbnail URL for a playlist/gallery entry."""

    url = best_image_url(entry) or entry.get("thumbnail")
    if not url and entry.get("ie_key") in (None, "Youtube"):
        vid = str(entry.get("id") or "")
        if VIDEO_ID_PATTERN.match(vid):
            url = f"https://i.ytimg.com/vi/{vid}/hqdefault.jpg"
    return url or ""


def playlist_thumbnail(playlist):
    """Thumbnail bytes for a playlist or carousel (its first item), or None."""

    if not playlist.entries:
        return None

    return load_thumbnail(_entry_thumb_url(playlist.entries[0]))


def _package_single_or_carousel(info):
    """Turn a fetched info or offline-parsed IG dict into an on_fetched tuple."""

    if info.get("_type") == "playlist":
        entries = info.get("entries") or []
        title = info.get("title") or "Instagram Post"
        _normalize_playlist_entries(
            entries,
            title,
            info.get("webpage_url") or "https://www.instagram.com/",
        )
        playlist = PlaylistInfo(title=title, entries=entries)
        return ("playlist", playlist, playlist_thumbnail(playlist))

    summary = summarize_video(info)
    if is_image_only_info(info):
        img_url = best_image_url(info) or summary.thumbnail
        thumb_bytes = load_thumbnail(img_url)
        return (
            "image",
            info,
            summary,
            image_format_options(info),
            thumb_bytes,
        )

    probe_cache = {}

    def _compute_formats():
        v_sig = inspect.signature(video_format_options).parameters
        v_opts = (
            video_format_options(info, probe_cache=probe_cache)
            if "probe_cache" in v_sig
            else video_format_options(info)
        )
        a_sig = inspect.signature(audio_format_options).parameters
        a_opts = (
            audio_format_options(info, probe_cache=probe_cache)
            if "probe_cache" in a_sig
            else audio_format_options(info)
        )
        return v_opts, a_opts

    with ThreadPoolExecutor(max_workers=2) as pool:
        thumb_fut = pool.submit(load_thumbnail, summary.thumbnail)
        fmt_fut = pool.submit(_compute_formats)
        video_opts, audio_opts = fmt_fut.result()
        thumb_bytes = thumb_fut.result()

    if isinstance(info, dict):
        info["_zardit_audio_options"] = audio_opts

    return (
        "video",
        info,
        summary,
        video_opts,
        thumb_bytes,
    )


def fetch_everything(url, prefer_playlist=False):
    """Fetch a single video or a playlist (runs in a thread)."""

    if not prefer_playlist:
        try:
            info = fetch_video_info(url)

        except PlaylistLinkError:
            pass  # A playlist link: fetch it as a playlist below.

        else:
            return _package_single_or_carousel(info)

    playlist = fetch_playlist(url)

    return ("playlist", playlist, playlist_thumbnail(playlist))


# --------------------------------------------------------------------------
# Small helpers
# --------------------------------------------------------------------------

def resource_path(relative):
    """Resolve an asset path in source runs or PyInstaller frozen bundles."""

    return resource_dir() / relative


def load_app_icon():
    """Return a multi-resolution Zardit QIcon for window titlebars and taskbars."""

    png_path = resource_path("assets/zardit.png")
    if png_path.is_file():
        source = QPixmap(str(png_path))
        if not source.isNull():
            icon = QIcon()
            for size in (16, 20, 24, 32, 40, 48, 64, 128, 256):
                icon.addPixmap(
                    source.scaled(
                        size,
                        size,
                        Qt.AspectRatioMode.KeepAspectRatio,
                        Qt.TransformationMode.SmoothTransformation,
                    )
                )
            if not icon.isNull():
                return icon

    candidates = (
        ("assets/zardit.ico", "assets/zardit.svg")
        if sys.platform == "win32"
        else ("assets/zardit.svg", "assets/zardit.ico")
    )
    for candidate in candidates:
        path = resource_path(candidate)
        if path.is_file():
            icon = QIcon(str(path))
            if not icon.isNull():
                return icon
    return QIcon()


def _apply_windows_taskbar_icon(widget):
    """Ensure Windows 10/11 receives explicit native ICON_BIG and ICON_SMALL handles."""

    if sys.platform != "win32" or getattr(widget, "_win_icons_applied", False):
        return
    try:
        import ctypes
        from ctypes import wintypes

        hwnd = int(widget.winId())
        if not hwnd:
            return

        user32 = ctypes.windll.user32
        big_w = user32.GetSystemMetrics(11) or 32
        big_h = user32.GetSystemMetrics(12) or 32
        small_w = user32.GetSystemMetrics(49) or 16
        small_h = user32.GetSystemMetrics(50) or 16

        h_big = None
        h_small = None
        ico_path = resource_path("assets/zardit.ico")
        if ico_path.is_file():
            user32.LoadImageW.restype = wintypes.HANDLE
            user32.LoadImageW.argtypes = [
                wintypes.HINSTANCE,
                wintypes.LPCWSTR,
                wintypes.UINT,
                ctypes.c_int,
                ctypes.c_int,
                wintypes.UINT,
            ]
            h_big = user32.LoadImageW(None, str(ico_path), 1, big_w, big_h, 0x0010)
            h_small = user32.LoadImageW(None, str(ico_path), 1, small_w, small_h, 0x0010)

        if not h_big and getattr(sys, "frozen", False):
            big_arr = (wintypes.HICON * 1)()
            small_arr = (wintypes.HICON * 1)()
            if ctypes.windll.shell32.ExtractIconExW(sys.executable, 0, big_arr, small_arr, 1) > 0:
                h_big = big_arr[0]
                h_small = small_arr[0]

        if h_big:
            user32.SendMessageW(hwnd, 0x0080, 1, h_big)
            set_cls = getattr(user32, "SetClassLongPtrW", None)
            if set_cls is not None:
                set_cls(hwnd, -14, h_big)
        if h_small:
            user32.SendMessageW(hwnd, 0x0080, 0, h_small)
            set_cls = getattr(user32, "SetClassLongPtrW", None)
            if set_cls is not None:
                set_cls(hwnd, -34, h_small)

        widget._win_hicons = (h_big, h_small)
        widget._win_icons_applied = True
    except Exception:
        pass


def plain_label(text="", bold=False, wrap=True, object_name=None):
    label = QLabel(text)
    label.setTextFormat(Qt.TextFormat.PlainText)
    label.setWordWrap(wrap)

    if object_name:
        label.setObjectName(object_name)

    if bold:
        label.setStyleSheet("font-weight: 700;")

    return label


def rounded_pixmap(pixmap, target_size, radius=8):
    """Scale pixmap cleanly and clip to rounded corners."""

    scaled = pixmap.scaled(
        target_size,
        Qt.AspectRatioMode.KeepAspectRatio,
        Qt.TransformationMode.SmoothTransformation,
    )

    if scaled.isNull():
        return scaled

    result = QPixmap(scaled.size())
    result.fill(Qt.GlobalColor.transparent)

    painter = QPainter(result)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    path = QPainterPath()
    path.addRoundedRect(0, 0, scaled.width(), scaled.height(), radius, radius)
    painter.setClipPath(path)
    painter.drawPixmap(0, 0, scaled)
    painter.end()

    return result


def build_qt_palette(theme_name):
    """Build a matching QPalette so native dialogs follow Light/Dark mode."""

    colors = GUI_PALETTES["dark" if theme_name == "dark" else "light"]
    palette = QPalette()
    palette.setColor(QPalette.ColorRole.Window, QColor(colors["bg"]))
    palette.setColor(QPalette.ColorRole.WindowText, QColor(colors["text"]))
    palette.setColor(QPalette.ColorRole.Base, QColor(colors["input_bg"]))
    palette.setColor(QPalette.ColorRole.AlternateBase, QColor(colors["list_alt"]))
    palette.setColor(QPalette.ColorRole.ToolTipBase, QColor(colors["surface"]))
    palette.setColor(QPalette.ColorRole.ToolTipText, QColor(colors["text"]))
    palette.setColor(QPalette.ColorRole.Text, QColor(colors["text"]))
    palette.setColor(QPalette.ColorRole.Button, QColor(colors["secondary_bg"]))
    palette.setColor(QPalette.ColorRole.ButtonText, QColor(colors["secondary_text"]))
    palette.setColor(QPalette.ColorRole.BrightText, QColor(colors["accent_text"]))
    palette.setColor(QPalette.ColorRole.Highlight, QColor(colors["accent"]))
    palette.setColor(QPalette.ColorRole.HighlightedText, QColor(colors["accent_text"]))
    palette.setColor(QPalette.ColorRole.PlaceholderText, QColor(colors["text_muted"]))
    return palette


def repolish(widget):
    """Force Qt to re-evaluate stylesheet rules after dynamic property changes."""

    style = widget.style()
    style.unpolish(widget)
    style.polish(widget)
    widget.update()


def make_platform_pixmap(platform_name, size=20):
    """Draw a crisp HiDPI vector brand emblem pixmap for supported platforms."""

    dpr = 2.0
    logical = max(12, int(round(size)))
    px = int(round(logical * dpr))
    pix = QPixmap(px, px)
    pix.setDevicePixelRatio(dpr)
    pix.fill(Qt.GlobalColor.transparent)
    painter = QPainter(pix)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing)
    painter.scale(logical / 20.0, logical / 20.0)
    base = 20
    white = QColor("#FFFFFF")

    if platform_name == "YouTube":
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QColor("#FF0033"))
        painter.drawRoundedRect(0, 2, 20, 16, 5, 5)
        painter.setBrush(white)
        tri = QPolygonF([QPointF(7.6, 5.8), QPointF(14.8, 10.0), QPointF(7.6, 14.2)])
        painter.drawPolygon(tri)
    elif platform_name == "Instagram":
        grad = QLinearGradient(0, base, base, 0)
        grad.setColorAt(0.0, QColor("#F58529"))
        grad.setColorAt(0.45, QColor("#DD2A7B"))
        grad.setColorAt(1.0, QColor("#8134AF"))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(grad)
        painter.drawRoundedRect(0, 0, base, base, 5.5, 5.5)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.setPen(QPen(white, 1.6))
        painter.drawRoundedRect(QRectF(4.0, 4.0, 12.0, 12.0), 3.3, 3.3)
        painter.drawEllipse(QRectF(7.2, 7.2, 5.6, 5.6))
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(white)
        painter.drawEllipse(QRectF(12.9, 5.4, 1.7, 1.7))
    elif platform_name == "Facebook":
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QColor("#1877F2"))
        painter.drawEllipse(0, 0, base, base)
        pen = QPen(white, 2.2, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin)
        painter.setPen(pen)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        path = QPainterPath()
        path.moveTo(10.6, 16.8)
        path.lineTo(10.6, 7.2)
        path.quadTo(10.6, 4.6, 13.4, 4.6)
        painter.drawPath(path)
        painter.drawLine(QPointF(7.8, 10.2), QPointF(13.0, 10.2))
    elif platform_name == "X / Twitter":
        painter.setPen(QPen(QColor("#2A2F3A"), 1.0))
        painter.setBrush(QColor("#111317"))
        painter.drawRoundedRect(QRectF(0.5, 0.5, base - 1.0, base - 1.0), 5.0, 5.0)
        pen = QPen(white, 1.85, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap)
        painter.setPen(pen)
        painter.drawLine(QPointF(5.5, 5.2), QPointF(14.5, 14.8))
        painter.drawLine(QPointF(14.5, 5.2), QPointF(5.5, 14.8))
    elif platform_name == "Threads":
        painter.setPen(QPen(QColor("#2A2F3A"), 1.0))
        painter.setBrush(QColor("#111317"))
        painter.drawRoundedRect(QRectF(0.5, 0.5, base - 1.0, base - 1.0), 5.0, 5.0)
        pen = QPen(white, 1.55, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap)
        painter.setPen(pen)
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.drawArc(QRectF(4.0, 3.8, 12.0, 12.4), 35 * 16, 285 * 16)
        painter.drawEllipse(QRectF(7.5, 7.8, 4.8, 4.8))
    else:
        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QColor("#E63946"))
        painter.drawRoundedRect(0, 0, base, base, 5, 5)
        painter.setBrush(white)
        painter.drawEllipse(QRectF(7.0, 7.0, 6.0, 6.0))

    painter.end()
    return pix


def make_platform_icon(platform_name, size=20):
    """Draw a crisp HiDPI vector brand icon for supported platforms."""

    return QIcon(make_platform_pixmap(platform_name, size=size))


_UI_ICON_CACHE = {}


def make_ui_icon(name, color_hex="#A2A9B8", size=16):
    """Draw a crisp Lucide-style vector UI icon with transparent background (cached)."""

    key = (name, str(color_hex), int(size))
    cached = _UI_ICON_CACHE.get(key)
    if cached is not None:
        return cached

    scale = 2
    px = size * scale
    pix = QPixmap(px, px)
    pix.fill(Qt.GlobalColor.transparent)
    p = QPainter(pix)
    p.setRenderHint(QPainter.RenderHint.Antialiasing)
    p.scale(px / 24.0, px / 24.0)
    col = QColor(color_hex)
    pen = QPen(col, 2.0, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin)
    p.setPen(pen)
    p.setBrush(Qt.BrushStyle.NoBrush)

    if name == "download":
        p.drawLine(QPointF(12, 3), QPointF(12, 15))
        p.drawPolyline(QPolygonF([QPointF(7, 10), QPointF(12, 15), QPointF(17, 10)]))
        p.drawLine(QPointF(5, 20), QPointF(19, 20))
    elif name == "history":
        p.drawArc(QRectF(3, 3, 18, 18), 0, 300 * 16)
        p.drawPolyline(QPolygonF([QPointF(3, 3), QPointF(3, 9), QPointF(9, 9)]))
        p.drawPolyline(QPolygonF([QPointF(12, 7), QPointF(12, 12), QPointF(15.5, 14)]))
    elif name == "settings":
        p.drawEllipse(QRectF(9, 9, 6, 6))
        p.drawEllipse(QRectF(4.5, 4.5, 15, 15))
        for deg in range(0, 360, 45):
            import math
            r = math.radians(deg)
            p.drawLine(
                QPointF(12 + math.cos(r) * 7.6, 12 + math.sin(r) * 7.6),
                QPointF(12 + math.cos(r) * 10.2, 12 + math.sin(r) * 10.2),
            )
    elif name == "shield":
        path = QPainterPath()
        path.moveTo(12, 3)
        path.lineTo(19, 6)
        path.lineTo(19, 12)
        path.quadTo(19, 17.5, 12, 21)
        path.quadTo(5, 17.5, 5, 12)
        path.lineTo(5, 6)
        path.closeSubpath()
        p.drawPath(path)
    elif name == "refresh":
        p.drawArc(QRectF(4, 4, 16, 16), 35 * 16, 260 * 16)
        p.drawPolyline(QPolygonF([QPointF(15, 4), QPointF(20, 4), QPointF(20, 9)]))
    elif name == "moon":
        path = QPainterPath()
        path.arcMoveTo(QRectF(4, 4, 16, 16), 55)
        path.arcTo(QRectF(4, 4, 16, 16), 55, 250)
        path.quadTo(QPointF(10, 12), QPointF(16.5, 5.5))
        p.drawPath(path)
    elif name == "sun":
        p.drawEllipse(QRectF(8, 8, 8, 8))
        for deg in range(0, 360, 45):
            import math
            r = math.radians(deg)
            p.drawLine(
                QPointF(12 + math.cos(r) * 6.5, 12 + math.sin(r) * 6.5),
                QPointF(12 + math.cos(r) * 9.5, 12 + math.sin(r) * 9.5),
            )
    elif name == "link":
        p.drawRoundedRect(QRectF(3, 8.5, 9, 7), 3.5, 3.5)
        p.drawRoundedRect(QRectF(12, 8.5, 9, 7), 3.5, 3.5)
        p.drawLine(QPointF(8.5, 12), QPointF(15.5, 12))
    elif name == "clipboard":
        p.drawRoundedRect(QRectF(5, 5, 14, 16), 2.5, 2.5)
        p.drawRoundedRect(QRectF(9, 2.5, 6, 4), 1.5, 1.5)
    elif name == "arrow_right":
        p.drawLine(QPointF(5, 12), QPointF(19, 12))
        p.drawPolyline(QPolygonF([QPointF(13, 6), QPointF(19, 12), QPointF(13, 18)]))
    elif name == "upload":
        p.drawLine(QPointF(12, 16), QPointF(12, 5))
        p.drawPolyline(QPolygonF([QPointF(7.5, 9.5), QPointF(12, 5), QPointF(16.5, 9.5)]))
        p.drawPolyline(QPolygonF([QPointF(4, 16), QPointF(4, 19.5), QPointF(20, 19.5), QPointF(20, 16)]))
    elif name == "play":
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(col)
        p.drawPolygon(QPolygonF([QPointF(7, 5), QPointF(19, 12), QPointF(7, 19)]))
    elif name == "folder":
        path = QPainterPath()
        path.moveTo(3, 7)
        path.lineTo(9, 7)
        path.lineTo(11, 9.5)
        path.lineTo(21, 9.5)
        path.lineTo(21, 19)
        path.lineTo(3, 19)
        path.closeSubpath()
        p.drawPath(path)
    elif name == "trash":
        p.drawLine(QPointF(4, 7), QPointF(20, 7))
        p.drawLine(QPointF(9, 7), QPointF(9, 4))
        p.drawLine(QPointF(15, 7), QPointF(15, 4))
        p.drawLine(QPointF(9, 4), QPointF(15, 4))
        p.drawRoundedRect(QRectF(6, 7, 12, 13), 2, 2)
        p.drawLine(QPointF(10, 11), QPointF(10, 16))
        p.drawLine(QPointF(14, 11), QPointF(14, 16))
    elif name == "video":
        p.drawRoundedRect(QRectF(3, 5, 18, 14), 3, 3)
        p.drawLine(QPointF(7, 5), QPointF(7, 19))
        p.drawLine(QPointF(17, 5), QPointF(17, 19))
        p.drawLine(QPointF(3, 12), QPointF(21, 12))
    elif name == "audio":
        p.drawLine(QPointF(9, 18), QPointF(9, 6))
        p.drawLine(QPointF(19, 16), QPointF(19, 4))
        p.drawLine(QPointF(9, 6), QPointF(19, 4))
        p.drawEllipse(QRectF(5, 15.5, 4.5, 4.5))
        p.drawEllipse(QRectF(15, 13.5, 4.5, 4.5))
    elif name == "image":
        p.drawRoundedRect(QRectF(3, 4, 18, 16), 3, 3)
        p.drawEllipse(QRectF(7.5, 8, 2.5, 2.5))
        p.drawPolyline(QPolygonF([QPointF(3.5, 17), QPointF(9, 12), QPointF(13.5, 16), QPointF(16.5, 13), QPointF(20.5, 17)]))
    elif name == "layers":
        p.drawPolygon(QPolygonF([QPointF(12, 3), QPointF(21, 8), QPointF(12, 13), QPointF(3, 8)]))
        p.drawPolyline(QPolygonF([QPointF(3, 12.5), QPointF(12, 17.5), QPointF(21, 12.5)]))
        p.drawPolyline(QPolygonF([QPointF(3, 16.5), QPointF(12, 21.5), QPointF(21, 16.5)]))
    elif name == "scissors":
        p.drawEllipse(QRectF(4, 4.5, 5, 5))
        p.drawEllipse(QRectF(4, 14.5, 5, 5))
        p.drawLine(QPointF(8.3, 8.7), QPointF(20, 18.5))
        p.drawLine(QPointF(8.3, 15.3), QPointF(20, 5.5))
    elif name == "search":
        p.drawEllipse(QRectF(4.5, 4.5, 12, 12))
        p.drawLine(QPointF(15, 15), QPointF(20, 20))
    elif name == "close":
        p.drawLine(QPointF(6, 6), QPointF(18, 18))
        p.drawLine(QPointF(18, 6), QPointF(6, 18))
    elif name == "check_circle":
        p.drawEllipse(QRectF(3, 3, 18, 18))
        p.drawPolyline(QPolygonF([QPointF(8, 12.5), QPointF(11, 15.5), QPointF(16.5, 9.5)]))
    elif name == "lock":
        p.drawRoundedRect(QRectF(5, 11, 14, 10), 2.5, 2.5)
        p.drawArc(QRectF(8, 4, 8, 10), 0, 180 * 16)
    elif name == "keyboard":
        p.drawRoundedRect(QRectF(2.5, 6, 19, 12), 2.5, 2.5)
        for x in (6.5, 10.5, 14.5, 17.5):
            p.drawPoint(QPointF(x, 10))
        p.drawLine(QPointF(7, 14.5), QPointF(17, 14.5))
    elif name == "file":
        p.drawRoundedRect(QRectF(5, 3, 14, 18), 2, 2)
        p.drawLine(QPointF(8.5, 8.5), QPointF(15.5, 8.5))
        p.drawLine(QPointF(8.5, 12.5), QPointF(15.5, 12.5))
        p.drawLine(QPointF(8.5, 16.5), QPointF(13, 16.5))
    elif name == "info":
        p.drawEllipse(QRectF(3, 3, 18, 18))
        p.drawLine(QPointF(12, 11), QPointF(12, 16.5))
        p.drawPoint(QPointF(12, 7.5))
    elif name == "bug":
        p.drawRoundedRect(QRectF(8, 7, 8, 11), 4, 4)
        p.drawLine(QPointF(4, 12), QPointF(8, 12))
        p.drawLine(QPointF(16, 12), QPointF(20, 12))
        p.drawLine(QPointF(5, 7.5), QPointF(8.5, 9.5))
        p.drawLine(QPointF(19, 7.5), QPointF(15.5, 9.5))
        p.drawLine(QPointF(5, 16.5), QPointF(8.5, 14.5))
        p.drawLine(QPointF(19, 16.5), QPointF(15.5, 14.5))
    elif name == "warning":
        p.drawPolygon(QPolygonF([QPointF(12, 3.5), QPointF(21, 19.5), QPointF(3, 19.5)]))
        p.drawLine(QPointF(12, 9.5), QPointF(12, 14))
        p.drawPoint(QPointF(12, 16.8))
    elif name == "sparkles":
        p.drawPolyline(QPolygonF([QPointF(12, 3), QPointF(14, 9.5), QPointF(20.5, 12), QPointF(14, 14.5), QPointF(12, 21), QPointF(10, 14.5), QPointF(3.5, 12), QPointF(10, 9.5), QPointF(12, 3)]))
    elif name == "auto":
        p.drawRoundedRect(QRectF(3, 4.5, 18, 12), 2, 2)
        p.drawLine(QPointF(8.5, 20), QPointF(15.5, 20))
        p.drawLine(QPointF(12, 16.5), QPointF(12, 20))

    p.end()
    pix.setDevicePixelRatio(scale)
    icon = QIcon(pix)
    _UI_ICON_CACHE[key] = icon
    return icon


class SpinnerWidget(QWidget):
    """Crisp circular indeterminate loading spinner (zero emoji / text clutter)."""

    def __init__(self, size=16, color_hex="#E11D48", parent=None):
        super().__init__(parent)
        self._angle = 0
        self._color = QColor(color_hex)
        self.setFixedSize(size, size)
        self._timer = QTimer(self)
        self._timer.setInterval(30)
        self._timer.timeout.connect(self._tick)

    def setColor(self, color_hex):
        self._color = QColor(color_hex)
        self.update()

    def start(self):
        if not self._timer.isActive():
            self._timer.start()

    def stop(self):
        self._timer.stop()

    def _tick(self):
        self._angle = (self._angle + 18) % 360
        self.update()

    def showEvent(self, event):
        self._timer.start()
        super().showEvent(event)

    def hideEvent(self, event):
        self._timer.stop()
        super().hideEvent(event)

    def paintEvent(self, _event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        margin = 2.2
        rect = QRectF(margin, margin, self.width() - margin * 2, self.height() - margin * 2)
        track = QColor(self._color)
        track.setAlpha(45)
        p.setPen(QPen(track, 2.2, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
        p.drawEllipse(rect)
        p.setPen(QPen(self._color, 2.2, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
        p.drawArc(rect, -self._angle * 16, 105 * 16)
        p.end()


class MediaHeroBanner(QWidget):
    """Full-width 16:9 thumbnail banner with dark bottom scrim and overlay pills."""

    clicked = Signal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self._pixmap = None
        self._placeholder = ""
        self._platform_text = ""
        self._platform_icon = None
        self._duration_text = ""
        self._bg_color = QColor("#1A1E26")
        self._muted_color = QColor("#6E7687")
        self._clickable = False
        self.setMinimumWidth(0)
        self.setMinimumHeight(150)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)

    def set_theme(self, bg_hex, muted_hex):
        self._bg_color = QColor(bg_hex)
        self._muted_color = QColor(muted_hex)
        self.update()

    def set_media(self, pixmap, platform_text="", platform_name="", duration_text="", placeholder="", clickable=False):
        self._pixmap = pixmap if (pixmap is not None and not pixmap.isNull()) else None
        self._platform_text = platform_text
        self._platform_icon = make_platform_icon(platform_name) if platform_name else None
        self._duration_text = duration_text
        self._placeholder = placeholder
        self._clickable = bool(clickable)
        self.setCursor(Qt.CursorShape.PointingHandCursor if self._clickable else Qt.CursorShape.ArrowCursor)
        self.update()

    def mouseReleaseEvent(self, event):
        if self._clickable and event.button() == Qt.MouseButton.LeftButton:
            self.clicked.emit()
        super().mouseReleaseEvent(event)

    def paintEvent(self, _event):
        w, h = self.width(), self.height()
        if w <= 2 or h <= 2:
            return
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        path = QPainterPath()
        path.addRoundedRect(QRectF(0, 0, w, h), 12.0, 12.0)
        p.setClipPath(path)

        p.fillRect(0, 0, w, h, self._bg_color)
        if self._pixmap is not None:
            scaled = self._pixmap.scaled(
                QSize(w, h),
                Qt.AspectRatioMode.KeepAspectRatioByExpanding,
                Qt.TransformationMode.SmoothTransformation,
            )
            sx = (scaled.width() - w) // 2
            sy = (scaled.height() - h) // 2
            p.drawPixmap(0, 0, scaled, sx, sy, w, h)
        elif self._placeholder:
            p.setPen(self._muted_color)
            f = p.font()
            f.setBold(True)
            f.setPointSize(11)
            p.setFont(f)
            p.drawText(QRectF(0, 0, w, h), Qt.AlignmentFlag.AlignCenter, self._placeholder)

        # Smooth dark bottom scrim for readable overlay pills
        scrim = QLinearGradient(0, h * 0.45, 0, h)
        scrim.setColorAt(0.0, QColor(0, 0, 0, 0))
        scrim.setColorAt(1.0, QColor(0, 0, 0, 195))
        p.fillRect(0, int(h * 0.45), w, h, scrim)

        f_pill = p.font()
        f_pill.setPixelSize(11)
        f_pill.setWeight(QFont.Weight.DemiBold)
        p.setFont(f_pill)
        fm = p.fontMetrics()

        # Bottom-left platform pill
        if self._platform_text:
            icon_w = 14 if self._platform_icon is not None else 0
            gap = 5 if icon_w else 0
            tw = fm.horizontalAdvance(self._platform_text)
            pw = tw + icon_w + gap + 16
            ph = 22
            px, py = 10, h - ph - 10
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(0, 0, 0, 170))
            p.drawRoundedRect(QRectF(px, py, pw, ph), 7, 7)
            tx = px + 8
            if self._platform_icon is not None:
                self._platform_icon.paint(p, int(tx), int(py + (ph - icon_w) / 2), icon_w, icon_w)
                tx += icon_w + gap
            p.setPen(QColor("#FFFFFF"))
            p.drawText(QRectF(tx, py, tw + 2, ph), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, self._platform_text)

        # Bottom-right duration / item count pill
        if self._duration_text:
            f_mono = make_mono_font(8, QFont.Weight.DemiBold)
            p.setFont(f_mono)
            fm_m = p.fontMetrics()
            tw = fm_m.horizontalAdvance(self._duration_text)
            pw = tw + 14
            ph = 22
            px, py = w - pw - 10, h - ph - 10
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(QColor(0, 0, 0, 178))
            p.drawRoundedRect(QRectF(px, py, pw, ph), 7, 7)
            p.setPen(QColor("#FFFFFF"))
            p.drawText(QRectF(px, py, pw, ph), Qt.AlignmentFlag.AlignCenter, self._duration_text)

        p.end()


class UtilityCardButton(QPushButton):
    """Clickable Settings utility card painting icon + bold title + muted subtitle without clipping."""

    def __init__(self, text="", parent=None):
        super().__init__(text, parent)
        self._title_color = QColor("#F1F5F9")
        self._sub_color = QColor("#94A3B8")
        self._bg_color = QColor("#141821")
        self._bg_hover = QColor("#1C2230")
        self._border_color = QColor("#262D3B")
        self._border_hover = QColor("#384255")
        self._warn_bg = QColor("#2A2112")
        self._warn_border = QColor("#854D0E")
        self._warn_title = QColor("#FDE68A")
        self._icon_bg = QColor(225, 29, 72, 28)
        self._hovered = False
        self._scale = 1.0
        self.setMinimumWidth(0)
        self.setFixedHeight(64)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

    def set_scale(self, scale):
        s = float(scale)
        if abs(s - self._scale) < 0.001:
            return
        self._scale = s
        h = 64 if s <= 1.01 else (76 if s < 1.2 else 88)
        isz = 16 if s <= 1.01 else (18 if s < 1.2 else 20)
        self.setFixedHeight(h)
        self.setIconSize(QSize(isz, isz))
        self.updateGeometry()
        self.update()

    def minimumSizeHint(self):
        return QSize(120, self.height())

    def sizeHint(self):
        return QSize(220, self.height())

    def set_theme_colors(self, c):
        self._title_color = QColor(c["text"])
        self._sub_color = QColor(c["text_secondary"])
        self._bg_color = QColor(c["surface"])
        self._bg_hover = QColor(c["surface_alt"])
        self._border_color = QColor(c["border"])
        self._border_hover = QColor(c["border_strong"])
        self._warn_bg = QColor(c["warning_bg"])
        self._warn_border = QColor(c["warning_border"])
        self._warn_title = QColor(c["warning_text"])
        acc = QColor(c["accent"])
        acc.setAlpha(28)
        self._icon_bg = acc
        self.update()

    def enterEvent(self, event):
        self._hovered = True
        self.update()
        super().enterEvent(event)

    def leaveEvent(self, event):
        self._hovered = False
        self.update()
        super().leaveEvent(event)

    def paintEvent(self, _event):
        w, h = self.width(), self.height()
        if w <= 4 or h <= 4:
            return
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)

        is_warn = str(self.property("updateAvailable") or "false") == "true"
        bg = self._warn_bg if is_warn else (self._bg_hover if self._hovered else self._bg_color)
        bdr = self._warn_border if is_warn else (self._border_hover if self._hovered else self._border_color)
        if not self.isEnabled():
            p.setOpacity(0.55)

        rect = QRectF(0.5, 0.5, w - 1.0, h - 1.0)
        p.setBrush(bg)
        p.setPen(QPen(bdr, 1.0))
        p.drawRoundedRect(rect, 13.0, 13.0)

        # Icon badge on the left
        s = self._scale
        badge_sz = 34 if s <= 1.01 else (38 if s < 1.2 else 44)
        bx = 12 if s <= 1.01 else (14 if s < 1.2 else 16)
        by = (h - badge_sz) // 2
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(self._icon_bg)
        p.drawRoundedRect(QRectF(bx, by, badge_sz, badge_sz), 9.0 * (badge_sz / 34.0), 9.0 * (badge_sz / 34.0))
        ico = self.icon()
        if not ico.isNull():
            isz = self.iconSize()
            iw = isz.width() if isz.width() > 0 else (16 if s <= 1.01 else (18 if s < 1.2 else 20))
            ih = isz.height() if isz.height() > 0 else iw
            ico.paint(p, bx + (badge_sz - iw) // 2, by + (badge_sz - ih) // 2, iw, ih)

        # Two crisp lines: title + subtitle (elided only when truly narrower than text)
        raw_lines = (self.text() or "").split("\n", 1)
        title = raw_lines[0].strip()
        sub = raw_lines[1].strip() if len(raw_lines) > 1 else ""
        tx = bx + badge_sz + (11 if s <= 1.01 else 14)
        tw = max(20, w - tx - (12 if s <= 1.01 else 14))

        f_title = p.font()
        f_title.setPixelSize(13 if s <= 1.01 else (14 if s < 1.2 else 16))
        f_title.setWeight(QFont.Weight.DemiBold)
        p.setFont(f_title)
        fm_t = p.fontMetrics()
        p.setPen(self._warn_title if is_warn else self._title_color)
        if sub:
            th = fm_t.height()
            f_sub = p.font()
            f_sub.setPixelSize(11 if s <= 1.01 else (13 if s < 1.2 else 14))
            f_sub.setWeight(QFont.Weight.Normal)
            fm_s = QFontMetrics(f_sub)
            sh = fm_s.height()
            gap = 2
            top_y = (h - (th + gap + sh)) / 2.0
            t_elided = fm_t.elidedText(title, Qt.TextElideMode.ElideRight, tw)
            p.drawText(QRectF(tx, top_y, tw, th), Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter, t_elided)
            p.setFont(f_sub)
            p.setPen(self._sub_color)
            s_elided = fm_s.elidedText(sub, Qt.TextElideMode.ElideRight, tw)
            p.drawText(QRectF(tx, top_y + th + gap, tw, sh), Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter, s_elided)
        else:
            t_elided = fm_t.elidedText(title, Qt.TextElideMode.ElideRight, tw)
            p.drawText(QRectF(tx, 0, tw, h), Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter, t_elided)
        p.end()


def _parse_qss_color(value, fallback="#000000"):
    """Parse a hex or rgba(...) token from GUI_PALETTES into a QColor."""

    text = str(value or "").strip()
    if text.lower().startswith("rgba(") and text.endswith(")"):
        parts = [p.strip() for p in text[5:-1].split(",")]
        if len(parts) == 4:
            try:
                r, g, b = int(float(parts[0])), int(float(parts[1])), int(float(parts[2]))
                a = float(parts[3])
                if a <= 1.0:
                    a = round(a * 255)
                return QColor(r, g, b, int(max(0, min(255, a))))
            except ValueError:
                pass
    color = QColor(text)
    return color if color.isValid() else QColor(fallback)


class RoundedRowDelegate(QStyledItemDelegate):
    """Paints hover/selected row fills clipped cleanly to the rounded list viewport."""

    def __init__(
        self,
        list_widget,
        top_radius=11.0,
        bottom_radius=11.0,
        selected_bg_key="accent_soft",
        parent=None,
    ):
        super().__init__(parent or list_widget)
        self._list_widget = list_widget
        self._top_radius = float(top_radius)
        self._bottom_radius = float(bottom_radius)
        self._selected_bg_key = selected_bg_key
        self._hover_color = QColor(255, 255, 255, 18)
        self._selected_color = QColor(225, 29, 72, 41)
        self._divider_color = QColor(255, 255, 255, 18)
        self._hovered_row = -1
        list_widget.viewport().setMouseTracking(True)
        list_widget.setAttribute(Qt.WidgetAttribute.WA_Hover, True)
        list_widget.viewport().installEventFilter(self)

    def set_theme_colors(self, palette_dict):
        self._hover_color = _parse_qss_color(palette_dict.get("surface_hover"), "#222632")
        self._selected_color = _parse_qss_color(palette_dict.get(self._selected_bg_key), "#E11D48")
        self._divider_color = _parse_qss_color(palette_dict.get("border"), "#333333")
        self._list_widget.viewport().update()

    def _viewport_clip_path(self):
        vp = self._list_widget.viewport()
        w = float(vp.width())
        h = float(vp.height())
        rt = min(self._top_radius, w / 2.0, h / 2.0)
        rb = min(self._bottom_radius, w / 2.0, h / 2.0)
        path = QPainterPath()
        if rt <= 0.0 and rb <= 0.0:
            path.addRect(QRectF(0.0, 0.0, w, h))
            return path
        if abs(rt - rb) < 0.01:
            path.addRoundedRect(QRectF(0.0, 0.0, w, h), rt, rt)
            return path
        path.moveTo(rt, 0.0)
        path.lineTo(w - rt, 0.0)
        if rt > 0.0:
            path.arcTo(QRectF(w - 2 * rt, 0.0, 2 * rt, 2 * rt), 90.0, -90.0)
        path.lineTo(w, h - rb)
        if rb > 0.0:
            path.arcTo(QRectF(w - 2 * rb, h - 2 * rb, 2 * rb, 2 * rb), 0.0, -90.0)
        path.lineTo(rb, h)
        if rb > 0.0:
            path.arcTo(QRectF(0.0, h - 2 * rb, 2 * rb, 2 * rb), -90.0, -90.0)
        path.lineTo(0.0, rt)
        if rt > 0.0:
            path.arcTo(QRectF(0.0, 0.0, 2 * rt, 2 * rt), 180.0, -90.0)
        path.closeSubpath()
        return path

    def eventFilter(self, obj, event):
        etype = event.type()
        if etype in (
            QEvent.Type.MouseMove,
            QEvent.Type.HoverMove,
            QEvent.Type.Leave,
            QEvent.Type.HoverLeave,
        ):
            try:
                if obj is self._list_widget.viewport():
                    if etype in (QEvent.Type.MouseMove, QEvent.Type.HoverMove):
                        pos = (
                            event.position().toPoint()
                            if hasattr(event, "position")
                            else event.pos()
                        )
                        idx = self._list_widget.indexAt(pos)
                        row = idx.row() if idx.isValid() else -1
                        if row != self._hovered_row:
                            self._hovered_row = row
                            obj.update()
                    elif self._hovered_row != -1:
                        self._hovered_row = -1
                        obj.update()
            except RuntimeError:
                return False
        return super().eventFilter(obj, event)

    def paint(self, painter, option, index):
        rect = option.rect
        if rect.width() <= 0 or rect.height() <= 0:
            return
        row = index.row()
        is_selected = bool(option.state & QStyle.StateFlag.State_Selected)
        is_hovered = bool(option.state & QStyle.StateFlag.State_MouseOver) or (
            row == self._hovered_row
        )
        is_last = row == (index.model().rowCount() - 1) if index.model() is not None else False

        painter.save()
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setClipPath(self._viewport_clip_path())

        if is_selected:
            painter.fillRect(rect, self._selected_color)
        elif is_hovered:
            painter.fillRect(rect, self._hover_color)

        if not is_last:
            y = rect.bottom() + 0.5
            painter.setPen(QPen(self._divider_color, 1.0))
            painter.drawLine(QPointF(rect.left(), y), QPointF(rect.right() + 1.0, y))

        painter.restore()


class RoundedComboItemDelegate(QStyledItemDelegate):
    """Paints antialiased rounded hover/selected pills inside dropdown popups."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self._text_color = QColor("#0F131B")
        self._hover_bg = QColor("#E3E6EC")
        self._selected_bg = QColor(225, 29, 72, 26)
        self._selected_text = QColor("#E11D48")

    def set_theme_colors(self, palette_dict):
        self._text_color = _parse_qss_color(palette_dict.get("text"), "#0F131B")
        self._hover_bg = _parse_qss_color(palette_dict.get("surface_hover"), "#E3E6EC")
        self._selected_bg = _parse_qss_color(palette_dict.get("accent_soft"), "#FCE7EC")
        self._selected_text = _parse_qss_color(palette_dict.get("accent"), "#E11D48")

    def sizeHint(self, option, index):
        hint = super().sizeHint(option, index)
        return QSize(hint.width() + 20, max(hint.height(), 30))

    def paint(self, painter, option, index):
        rect = option.rect
        if rect.width() <= 0 or rect.height() <= 0:
            return
        is_selected = bool(option.state & QStyle.StateFlag.State_Selected)
        is_hovered = bool(option.state & QStyle.StateFlag.State_MouseOver)

        painter.save()
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        if is_selected or is_hovered:
            pill = QRectF(rect).adjusted(2.0, 1.0, -2.0, -1.0)
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(self._selected_bg if is_selected else self._hover_bg)
            painter.drawRoundedRect(pill, 6.0, 6.0)

        text = str(index.data(Qt.ItemDataRole.DisplayRole) or "")
        painter.setFont(option.font)
        painter.setPen(self._selected_text if is_selected else self._text_color)
        text_rect = rect.adjusted(10, 0, -10, 0)
        painter.drawText(
            text_rect,
            int(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter),
            text,
        )
        painter.restore()


def apply_combo_popup_theme(combo, palette_dict):
    """Apply scoped rounded popup card CSS to QComboBox's internal popup container."""

    view = combo.view()
    if view is None:
        return
    delegate = getattr(combo, "_popup_delegate", None)
    if isinstance(delegate, RoundedComboItemDelegate):
        delegate.set_theme_colors(palette_dict)
    container = view.parentWidget()
    if container is None:
        return
    pal = container.palette()
    pal.setColor(QPalette.ColorRole.Window, Qt.GlobalColor.transparent)
    container.setPalette(pal)
    surface = palette_dict.get("surface", "#FFFFFF")
    border = palette_dict.get("border_strong", "rgba(15, 23, 42, 0.14)")
    text = palette_dict.get("text", "#0F131B")
    qss = (
        "QFrame#comboPopupContainer {"
        f" background-color: {surface};"
        f" border: 1px solid {border};"
        " border-radius: 10px;"
        " }"
        "QListView#comboPopupView {"
        " background: transparent;"
        f" color: {text};"
        " border: none;"
        " padding: 4px;"
        " outline: none;"
        " }"
    )
    if container.styleSheet() != qss:
        container.setStyleSheet(qss)
    view.viewport().update()


def configure_combo_popup(combo):
    """Make QComboBox's internal popup wrapper frameless and translucent so rounded borders render cleanly."""

    view = combo.view()
    if view is None:
        return
    view.setObjectName("comboPopupView")
    view.setAutoFillBackground(False)
    if view.viewport() is not None:
        view.viewport().setAutoFillBackground(False)
    if not isinstance(getattr(combo, "_popup_delegate", None), RoundedComboItemDelegate):
        delegate = RoundedComboItemDelegate(combo)
        combo._popup_delegate = delegate
        combo.setItemDelegate(delegate)
    container = view.parentWidget()
    if container is None:
        return
    if not getattr(container, "_zardit_popup_configured", False):
        container._zardit_popup_configured = True
        container.setObjectName("comboPopupContainer")
        flags = container.windowFlags()
        container.setWindowFlags(
            flags | Qt.WindowType.FramelessWindowHint | Qt.WindowType.NoDropShadowWindowHint
        )
        container.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        container.setAttribute(Qt.WidgetAttribute.WA_NoSystemBackground, False)
        container.setAutoFillBackground(False)
        if isinstance(container, QFrame):
            container.setFrameShape(QFrame.Shape.NoFrame)
        pal = container.palette()
        pal.setColor(QPalette.ColorRole.Window, Qt.GlobalColor.transparent)
        container.setPalette(pal)
    win = combo.window()
    theme_name = getattr(win, "active_theme", None)
    if theme_name not in ("light", "dark"):
        theme_name = "dark"
    accent = getattr(win, "accent_mode", None)
    apply_combo_popup_theme(combo, get_gui_palette(theme_name, accent=accent))


class ThemedComboBox(QComboBox):
    """Dropdown that draws an antialiased chevron arrow; supports full-width or capped modes."""

    def __init__(self, parent=None, max_width=205):
        super().__init__(parent)
        self._chevron_color = QColor("#64748B")
        self._max_width = max_width
        self._popup_delegate = None
        self.setSizePolicy(
            QSizePolicy.Policy.Expanding if max_width is None else QSizePolicy.Policy.Preferred,
            QSizePolicy.Policy.Fixed,
        )
        self.setMinimumWidth(0 if max_width is None else 130)
        if max_width:
            self.setMaximumWidth(max_width)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        configure_combo_popup(self)

    def showPopup(self):
        configure_combo_popup(self)
        super().showPopup()

    def minimumSizeHint(self):
        hint = super().minimumSizeHint()
        cap = 130 if self._max_width is None else max(130, self.minimumWidth())
        return QSize(min(hint.width(), cap), hint.height())

    def setChevronColor(self, color_hex):
        self._chevron_color = QColor(color_hex)
        self.update()

    def paintEvent(self, event):
        super().paintEvent(event)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        pen = QPen(
            self._chevron_color,
            1.7,
            Qt.PenStyle.SolidLine,
            Qt.PenCapStyle.RoundCap,
            Qt.PenJoinStyle.RoundJoin,
        )
        painter.setPen(pen)
        cx = self.width() - 15
        cy = self.height() / 2.0 + 1.0
        painter.drawPolyline(
            QPolygonF([
                QPointF(cx - 4.0, cy - 2.5),
                QPointF(cx, cy + 2.0),
                QPointF(cx + 4.0, cy - 2.5),
            ])
        )
        painter.end()


class ClickableLabel(QLabel):
    """Wrapping plain-text label that emits clicked() when pressed."""

    clicked = Signal()

    def mouseReleaseEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton and self.rect().contains(event.pos()):
            self.clicked.emit()
        super().mouseReleaseEvent(event)


class ElidedLabel(QLabel):
    """Single-line plain-text label that middle-elides long paths without inflating min width."""

    def __init__(self, text="", object_name=None, elide_mode=Qt.TextElideMode.ElideMiddle, parent=None):
        super().__init__(text, parent)
        self._elide_mode = elide_mode
        self.setTextFormat(Qt.TextFormat.PlainText)
        if object_name:
            self.setObjectName(object_name)
        self.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed)
        self.setMinimumWidth(0)
        if text:
            self.setToolTip(text)

    def minimumSizeHint(self):
        hint = super().minimumSizeHint()
        return QSize(0, hint.height())

    def setText(self, text):
        super().setText(text)
        self.setToolTip(text or "")
        self.update()

    def paintEvent(self, event):
        painter = QPainter(self)
        painter.setFont(self.font())
        painter.setPen(self.palette().color(self.foregroundRole()))
        elided = self.fontMetrics().elidedText(self.text(), self._elide_mode, max(0, self.width()))
        painter.drawText(self.rect(), int(self.alignment()) | Qt.AlignmentFlag.AlignVCenter, elided)
        painter.end()


class DualRangeSlider(QWidget):
    """Two-thumb horizontal range slider synchronized with clip timestamps."""

    rangeChanged = Signal(int, int)

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setMinimumHeight(26)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self._maximum = 0
        self._start = 0
        self._end = 0
        self._dragging = None  # "start" | "end" | None
        self._track_color = QColor("#E2E8F0")
        self._accent_color = QColor("#E63946")
        self._handle_border = QColor("#FFFFFF")

    def setPaletteColors(self, palette_dict):
        self._track_color = QColor(palette_dict.get("progress_track", "#E2E8F0"))
        self._accent_color = QColor(palette_dict.get("accent", "#E63946"))
        self._handle_border = QColor(palette_dict.get("surface", "#FFFFFF"))
        self.update()

    def setRangeBounds(self, duration_seconds):
        total = max(0, int(duration_seconds or 0))
        self._maximum = total
        self._start = 0
        self._end = total
        self.setEnabled(total > 1)
        self.update()

    def setValues(self, start_seconds, end_seconds):
        if self._maximum <= 1:
            return
        s = max(0, min(int(start_seconds), self._maximum - 1))
        e = max(s + 1, min(int(end_seconds), self._maximum))
        self._start = s
        self._end = e
        self.update()

    def _x_for_val(self, val):
        margin = 10
        span = max(1, self.width() - 2 * margin)
        if self._maximum <= 0:
            return margin
        return margin + int(round((val / self._maximum) * span))

    def _val_for_x(self, x):
        margin = 10
        span = max(1, self.width() - 2 * margin)
        ratio = max(0.0, min(1.0, (x - margin) / span))
        return int(round(ratio * self._maximum))

    def paintEvent(self, event):
        super().paintEvent(event)
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        margin = 10
        cy = self.height() // 2
        track_w = max(4, self.width() - 2 * margin)

        painter.setPen(Qt.PenStyle.NoPen)
        painter.setBrush(QBrush(self._track_color))
        painter.drawRoundedRect(QRectF(margin, cy - 3, track_w, 6), 3.0, 3.0)

        if self._maximum > 1 and self.isEnabled():
            x1 = self._x_for_val(self._start)
            x2 = self._x_for_val(self._end)
            painter.setBrush(QBrush(self._accent_color))
            painter.drawRoundedRect(QRectF(x1, cy - 3, max(2, x2 - x1), 6), 3.0, 3.0)

            for x in (x1, x2):
                painter.setPen(QPen(self._handle_border, 2.0))
                painter.setBrush(QBrush(self._accent_color))
                painter.drawEllipse(QPointF(x, cy), 7.5, 7.5)
        painter.end()

    def mousePressEvent(self, event):
        if not self.isEnabled() or self._maximum <= 1 or event.button() != Qt.MouseButton.LeftButton:
            return super().mousePressEvent(event)
        px = event.position().x()
        x1 = self._x_for_val(self._start)
        x2 = self._x_for_val(self._end)
        self._dragging = "start" if abs(px - x1) <= abs(px - x2) else "end"
        self._apply_drag(px)
        event.accept()

    def mouseMoveEvent(self, event):
        if self._dragging is None or not self.isEnabled():
            return super().mouseMoveEvent(event)
        self._apply_drag(event.position().x())
        event.accept()

    def mouseReleaseEvent(self, event):
        self._dragging = None
        super().mouseReleaseEvent(event)

    def _apply_drag(self, px):
        if self._maximum <= 1:
            return
        val = self._val_for_x(px)
        if self._dragging == "start":
            next_start = max(0, min(val, self._end - 1))
            if next_start != self._start:
                self._start = next_start
                self.update()
                self.rangeChanged.emit(self._start, self._end)
        elif self._dragging == "end":
            next_end = min(self._maximum, max(val, self._start + 1))
            if next_end != self._end:
                self._end = next_end
                self.update()
                self.rangeChanged.emit(self._start, self._end)


class AccentSwatchButton(QPushButton):
    """Circular accent color swatch with active double-ring and checkmark."""

    def __init__(self, accent_key, color_hex, label, parent=None):
        super().__init__(parent)
        self.accent_key = accent_key
        self._color = QColor(color_hex)
        self._label = label
        self._ring_bg = QColor("#13151B")
        self._scale = 1.0
        self.setCheckable(True)
        self.setFixedSize(34, 34)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip(f"{label} accent")
        self.setAccessibleName(f"{label} accent color")
        self.setFlat(True)
        self.setStyleSheet("background: transparent; border: none; padding: 0px;")

    def set_scale(self, scale):
        s = float(scale)
        if abs(s - self._scale) < 0.001:
            return
        self._scale = s
        sz = 34 if s <= 1.01 else (38 if s < 1.2 else 42)
        self.setFixedSize(sz, sz)
        self.update()

    def setRingBackground(self, color_hex):
        self._ring_bg = QColor(color_hex)
        self.update()

    def paintEvent(self, _event):
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        cx, cy = self.width() / 2.0, self.height() / 2.0
        k = self.width() / 34.0
        if self.isChecked():
            painter.setPen(QPen(self._color, 2.0))
            painter.setBrush(self._ring_bg)
            painter.drawEllipse(QPointF(cx, cy), 14.0 * k, 14.0 * k)
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(self._color)
            painter.drawEllipse(QPointF(cx, cy), 10.5 * k, 10.5 * k)
            # Crisp white check mark
            painter.setPen(QPen(QColor("#FFFFFF"), 2.1 * k, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
            painter.drawPolyline(
                QPolygonF([
                    QPointF(cx - 4.0 * k, cy + 0.2 * k),
                    QPointF(cx - 1.2 * k, cy + 3.0 * k),
                    QPointF(cx + 4.3 * k, cy - 2.8 * k),
                ])
            )
        else:
            painter.setPen(Qt.PenStyle.NoPen)
            painter.setBrush(self._color)
            painter.drawEllipse(QPointF(cx, cy), 11.5 * k, 11.5 * k)
        painter.end()


class RadioDotWidget(QWidget):
    """Razor-sharp antialiased circular radio ring (immune to QSS border-radius squaring)."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self._selected = False
        self._accent = QColor("#E11D48")
        self._muted = QColor("#6E7687")
        self.setFixedSize(18, 18)

    def set_selected(self, selected, accent_hex=None):
        self._selected = bool(selected)
        if accent_hex:
            self._accent = QColor(accent_hex)
        self.update()

    def paintEvent(self, _event):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        cx, cy = self.width() / 2.0, self.height() / 2.0
        if self._selected:
            p.setPen(QPen(self._accent, 2.0))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawEllipse(QPointF(cx, cy), 7.2, 7.2)
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(self._accent)
            p.drawEllipse(QPointF(cx, cy), 3.8, 3.8)
        else:
            p.setPen(QPen(self._muted, 1.7))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawEllipse(QPointF(cx, cy), 7.2, 7.2)
        p.end()


class ShimmerBlock(QWidget):
    """Rounded placeholder block painted with a smooth horizontal gradient shimmer."""

    def __init__(self, height=16, radius=8, parent=None):
        super().__init__(parent)
        self._radius = float(radius)
        self._phase = 0.0
        self._color_a = QColor("#171A22")
        self._color_b = QColor("#232734")
        self.setFixedHeight(height)
        self.setMinimumWidth(0)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)

    def set_shimmer_colors(self, a_hex, b_hex):
        self._color_a = QColor(a_hex)
        self._color_b = QColor(b_hex)
        self.update()

    def set_phase(self, phase):
        self._phase = float(phase)
        self.update()

    def paintEvent(self, _event):
        w, h = self.width(), self.height()
        if w <= 2 or h <= 2:
            return
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        path = QPainterPath()
        path.addRoundedRect(QRectF(0, 0, w, h), self._radius, self._radius)
        p.setClipPath(path)

        # Sweep highlight band from -0.8*w to +1.8*w across the block width (1.45s cycle)
        span = w * 2.6
        cx = -w * 0.8 + span * self._phase
        band = max(48.0, w * 0.55)
        grad = QLinearGradient(cx - band, 0, cx + band, 0)
        grad.setColorAt(0.0, self._color_a)
        grad.setColorAt(0.5, self._color_b)
        grad.setColorAt(1.0, self._color_a)
        p.fillRect(0, 0, w, h, grad)
        p.end()


class SkeletonFetchCard(QFrame):
    """2-column animated shimmer loading skeleton matching the 36%/64% split workspace."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setObjectName("skeletonCard")
        self.setStyleSheet("QFrame#skeletonCard { background: transparent; border: none; }")
        self._blocks = []
        self._phase = 0.0
        self._shimmer_timer = QTimer(self)
        self._shimmer_timer.setInterval(33)
        self._shimmer_timer.timeout.connect(self._advance_shimmer)

        self._outer = QBoxLayout(QBoxLayout.Direction.LeftToRight, self)
        self._outer.setContentsMargins(0, 0, 0, 0)
        self._outer.setSpacing(18)

        self._left_card = QFrame()
        self._left_card.setObjectName("card")
        self._left_card.setMinimumWidth(320)
        self._left_card.setMaximumWidth(460)
        left_col = QVBoxLayout(self._left_card)
        left_col.setContentsMargins(16, 16, 16, 16)
        left_col.setSpacing(12)

        self._thumb_block = self._make_block(height=210, radius=12)
        title_bar = self._make_block(height=18, radius=6)
        sub_bar = self._make_block(height=13, radius=5)
        sub_bar.setMaximumWidth(190)
        left_col.addWidget(self._thumb_block)
        left_col.addWidget(title_bar)
        left_col.addWidget(sub_bar)
        left_col.addStretch(1)

        right_card = QFrame()
        right_card.setObjectName("card")
        right_card.setMinimumWidth(0)
        right_col = QVBoxLayout(right_card)
        right_col.setContentsMargins(18, 18, 18, 18)
        right_col.setSpacing(12)
        chips = QHBoxLayout()
        chips.setSpacing(8)
        for _ in range(3):
            chips.addWidget(self._make_block(height=38, radius=9), 1)
        right_col.addLayout(chips)
        for _ in range(5):
            right_col.addWidget(self._make_block(height=42, radius=10))
        right_col.addStretch(1)

        self._outer.addWidget(self._left_card, 36)
        self._outer.addWidget(right_card, 64)

    def _make_block(self, height=16, radius=8):
        blk = ShimmerBlock(height=height, radius=radius, parent=self)
        self._blocks.append(blk)
        return blk

    def _advance_shimmer(self):
        # 33ms / 1450ms ≈ 0.0228 per frame matching CSS z-shimmer 1.45s loop
        self._phase = (self._phase + 0.0228) % 1.0
        for blk in self._blocks:
            blk.set_phase(self._phase)

    def set_shimmer_colors(self, a_hex, b_hex):
        for blk in self._blocks:
            blk.set_shimmer_colors(a_hex, b_hex)

    def showEvent(self, event):
        super().showEvent(event)
        if not self._shimmer_timer.isActive():
            self._shimmer_timer.start()

    def hideEvent(self, event):
        if self._shimmer_timer.isActive():
            self._shimmer_timer.stop()
        super().hideEvent(event)

    def set_narrow(self, narrow):
        self._outer.setDirection(
            QBoxLayout.Direction.TopToBottom if narrow else QBoxLayout.Direction.LeftToRight
        )
        self._left_card.setMinimumWidth(0 if narrow else 320)
        self._left_card.setMaximumWidth(16777215 if narrow else 460)
        self._thumb_block.setFixedHeight(160 if narrow else 210)


class FormatRowWidget(QWidget):
    """Single-line sleek format row matching zardit-ui-studio (radio · label · badge · codec · size)."""

    def __init__(self, option, scale=1.0, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self._row_layout = QHBoxLayout(self)
        self._scale = 0.0
        self.set_scale(scale)

        self.radio_dot = RadioDotWidget(self)
        self._row_layout.addWidget(self.radio_dot, 0, Qt.AlignmentFlag.AlignVCenter)

        self.title_label = plain_label(
            option.label, wrap=False, object_name="formatTitle"
        )
        self.title_label.setMinimumWidth(0)
        self._row_layout.addWidget(self.title_label, 0, Qt.AlignmentFlag.AlignVCenter)

        self.badge_label = None
        if option.badge:
            self.badge_label = plain_label(
                option.badge, wrap=False, object_name="formatBadge"
            )
            self.badge_label.setProperty("selected", "false")
            self._row_layout.addWidget(self.badge_label, 0, Qt.AlignmentFlag.AlignVCenter)

        if option.details:
            detail_label = ElidedLabel(
                option.details,
                object_name="formatDetail",
                elide_mode=Qt.TextElideMode.ElideRight,
            )
            detail_label.setMinimumWidth(0)
            detail_label.setSizePolicy(
                QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed
            )
            self._row_layout.addWidget(detail_label, 1, Qt.AlignmentFlag.AlignVCenter)
        else:
            self._row_layout.addStretch(1)

        self.size_label = None
        if option.size is not None:
            self.size_label = plain_label(
                f"~{format_file_size(option.size)}",
                wrap=False,
                object_name="formatSize",
            )
            self.size_label.setSizePolicy(
                QSizePolicy.Policy.Minimum, QSizePolicy.Policy.Fixed
            )
            self.size_label.setAlignment(
                Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter
            )
            self._row_layout.addWidget(self.size_label, 0, Qt.AlignmentFlag.AlignVCenter)

    def set_scale(self, scale):
        s = float(scale)
        if abs(s - self._scale) < 0.001:
            return
        self._scale = s
        h = 44 if s <= 1.01 else (50 if s < 1.2 else 56)
        self.setFixedHeight(h)
        pad_x = 14 if s <= 1.01 else int(round(14 * s))
        gap = 10 if s <= 1.01 else int(round(10 * s))
        self._row_layout.setContentsMargins(pad_x, 0, pad_x, 0)
        self._row_layout.setSpacing(gap)

    def set_selected(self, selected):
        value = "true" if selected else "false"
        if isinstance(self.radio_dot, RadioDotWidget):
            accent_hex = "#E11D48"
            win = self.window()
            if hasattr(win, "accent_mode"):
                accent_hex = ACCENT_PRESETS.get(win.accent_mode, ACCENT_PRESETS["red"])["hex"]
            self.radio_dot.set_selected(selected, accent_hex)
        else:
            self.radio_dot.setProperty("selected", value)
            repolish(self.radio_dot)

        if self.badge_label is not None:
            self.badge_label.setProperty("selected", value)
            repolish(self.badge_label)


class SubtitleRowWidget(QWidget):
    """Compact single-line row matching zardit-ui-studio subtitle drawer rows."""

    def __init__(self, title, badge="", ext_hint="", is_checkbox=True, selectable=True, scale=1.0, parent=None):
        super().__init__(parent)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self._is_checkbox = is_checkbox
        self._row_layout = QHBoxLayout(self)
        self._ext_label = None
        self._scale = 0.0

        self.radio_dot = QLabel()
        self.radio_dot.setObjectName("subtitleCheck" if is_checkbox else "formatRadio")
        self.radio_dot.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.radio_dot.setProperty("selected", "false")
        if not selectable:
            self.radio_dot.hide()
        self._row_layout.addWidget(self.radio_dot, 0, Qt.AlignmentFlag.AlignVCenter)

        self.title_label = plain_label(
            title, wrap=False, object_name="formatTitle"
        )
        self._row_layout.addWidget(self.title_label, 0, Qt.AlignmentFlag.AlignVCenter)

        if ext_hint:
            self._ext_label = plain_label(
                ext_hint, wrap=False, object_name="formatDetail"
            )
            self._ext_label.setFont(make_mono_font(9))
            self._row_layout.addWidget(self._ext_label, 0, Qt.AlignmentFlag.AlignVCenter)

        self._row_layout.addStretch(1)

        self.badge_label = None
        if badge:
            self.badge_label = plain_label(
                badge, wrap=False, object_name="formatBadge"
            )
            self.badge_label.setProperty("selected", "false")
            self._row_layout.addWidget(self.badge_label, 0, Qt.AlignmentFlag.AlignVCenter)

        self.set_scale(scale)

    def set_scale(self, scale):
        s = float(scale)
        if abs(s - self._scale) < 0.001:
            return
        self._scale = s
        h = 36 if s <= 1.01 else (40 if s < 1.2 else 45)
        self.setFixedHeight(h)
        pad_x = 12 if s <= 1.01 else int(round(12 * s))
        gap = 10 if s <= 1.01 else int(round(10 * s))
        self._row_layout.setContentsMargins(pad_x, 0, pad_x, 0)
        self._row_layout.setSpacing(gap)
        if self._ext_label is not None:
            self._ext_label.setFont(make_mono_font(9 if s <= 1.01 else (10 if s < 1.2 else 11)))

    def set_selected(self, selected):
        value = "true" if selected else "false"
        self.radio_dot.setProperty("selected", value)
        if self._is_checkbox:
            self.radio_dot.setText("✓" if selected else "")
        repolish(self.radio_dot)

        if self.badge_label is not None:
            self.badge_label.setProperty("selected", value)
            repolish(self.badge_label)


class HistoryRowWidget(QWidget):
    """Aligned desktop table row (Media / Size / Saved / Actions) that stacks when narrow."""

    def __init__(self, entry, on_play, on_remove, on_reveal=None, narrow=False, palette=None, scale=1.0, parent=None):
        super().__init__(parent)
        self.entry = entry
        self._narrow = bool(narrow)
        s = float(scale)
        pal = palette or get_gui_palette("dark")

        thumb_w, thumb_h = (74, 44) if s <= 1.01 else ((90, 54) if s < 1.2 else (112, 66))
        size_col_w = 76 if s <= 1.01 else (88 if s < 1.2 else 98)
        saved_col_w = 118 if s <= 1.01 else (132 if s < 1.2 else 148)
        self._actions_min_w = 184 if s <= 1.01 else (208 if s < 1.2 else 230)
        play_h = 30 if s <= 1.01 else (34 if s < 1.2 else 38)
        aux_h = 28 if s <= 1.01 else (32 if s < 1.2 else 36)
        play_ico = 11 if s <= 1.01 else (12 if s < 1.2 else 14)
        aux_ico = 13 if s <= 1.01 else (14 if s < 1.2 else 16)
        mono_lg = 9 if s <= 1.01 else (10 if s < 1.2 else 11)
        mono_sm = 8 if s <= 1.01 else (9 if s < 1.2 else 10)
        tag_w, tag_h = (25, 15) if s <= 1.01 else ((29, 17) if s < 1.2 else (34, 19))
        tag_px = 8 if s <= 1.01 else (9 if s < 1.2 else 10)

        self._main_layout = QVBoxLayout(self)
        pad_x = 14 if s <= 1.01 else int(round(14 * s))
        pad_y = 10 if s <= 1.01 else int(round(10 * s))
        self._main_layout.setContentsMargins(pad_x, pad_y, pad_x, pad_y)
        self._main_layout.setSpacing(8)

        self._content_row = QHBoxLayout()
        self._content_row.setContentsMargins(0, 0, 0, 0)
        self._content_row.setSpacing(12 if s <= 1.01 else int(round(12 * s)))

        kind = entry.get("kind", "video")
        if kind == "audio":
            badge_text = "AUD"
        elif kind == "image":
            badge_text = "IMG"
        elif kind == "subtitles":
            badge_text = "SUB"
        else:
            badge_text = "VID"

        file_exists = Path(entry.get("file_path", "")).is_file()

        thumb_wrap = QWidget()
        thumb_wrap.setFixedSize(thumb_w, thumb_h)
        self._thumb_label = QLabel(thumb_wrap)
        self._thumb_label.setGeometry(0, 0, thumb_w, thumb_h)
        self._thumb_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        thumb_path = entry.get("thumbnail_path") or ""
        thumb_pix = QPixmap()
        if thumb_path and Path(thumb_path).is_file() and thumb_pix.load(thumb_path):
            if not file_exists:
                img = thumb_pix.toImage().convertToFormat(QImage.Format.Format_Grayscale8)
                thumb_pix = QPixmap.fromImage(img)
            self._thumb_label.setPixmap(rounded_pixmap(thumb_pix, QSize(thumb_w, thumb_h), radius=7))
        else:
            self._thumb_label.setObjectName("historyThumbFallback")
            self._thumb_label.setText(badge_text)
        corner_tag = QLabel(badge_text, thumb_wrap)
        corner_tag.setGeometry(thumb_w - tag_w - 3, thumb_h - tag_h - 3, tag_w, tag_h)
        corner_tag.setAlignment(Qt.AlignmentFlag.AlignCenter)
        corner_tag.setStyleSheet(
            "background: rgba(0,0,0,0.72); color: #FFFFFF; border-radius: 4px; "
            f"font-size: {tag_px}px; font-weight: 700;"
        )
        self._content_row.addWidget(thumb_wrap, 0, Qt.AlignmentFlag.AlignVCenter)

        text_col = QVBoxLayout()
        text_col.setContentsMargins(0, 0, 0, 0)
        text_col.setSpacing(2 if s <= 1.01 else 4)

        self._title = plain_label(
            entry.get("title") or "Untitled",
            wrap=True,
            object_name="formatTitle",
        )
        self._title.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter)
        self._title.setMinimumWidth(0)
        self._title.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred
        )
        text_col.addWidget(self._title)

        meta_parts = [p for p in (entry.get("platform"), entry.get("channel"), entry.get("quality")) if p]
        self._meta_label = plain_label(
            " · ".join(meta_parts),
            wrap=True,
            object_name="formatDetail",
        )
        self._meta_label.setMinimumWidth(0)
        self._meta_label.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred
        )
        text_col.addWidget(self._meta_label)

        self._missing_badge = None
        if not file_exists:
            self._missing_badge = plain_label(
                "File missing from disk", wrap=False, object_name="missingInline"
            )
            self._missing_badge.setToolTip("File was moved or deleted from disk")
            text_col.addWidget(self._missing_badge)

        self._content_row.addLayout(text_col, 1)

        # Aligned desktop columns (scaled across viewport tiers)
        self._size_label = plain_label(
            format_file_size(entry["size"]) if entry.get("size") else "—",
            wrap=False,
            object_name="formatSize",
        )
        self._size_label.setFont(make_mono_font(mono_lg))
        self._size_label.setFixedWidth(size_col_w)
        self._size_label.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter)
        self._content_row.addWidget(self._size_label, 0, Qt.AlignmentFlag.AlignVCenter)

        saved_str = entry.get("downloaded_at", "").replace("T", " ")[:16] if entry.get("downloaded_at") else "—"
        self._date_label = plain_label(saved_str, wrap=False, object_name="progressDetail")
        self._date_label.setFont(make_mono_font(mono_sm))
        self._date_label.setFixedWidth(saved_col_w)
        self._date_label.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter)
        col_line_h = max(
            self._size_label.sizeHint().height(),
            self._date_label.sizeHint().height(),
        )
        self._size_label.setFixedHeight(col_line_h)
        self._date_label.setFixedHeight(col_line_h)
        self._content_row.addWidget(self._date_label, 0, Qt.AlignmentFlag.AlignVCenter)

        self.actions_widget = QWidget()
        self.actions_widget.setMinimumWidth(0)
        actions = QHBoxLayout(self.actions_widget)
        actions.setContentsMargins(0, 0, 0, 0)
        actions.setSpacing(6 if s <= 1.01 else 8)

        self._narrow_size_label = plain_label(
            format_file_size(entry["size"]) if entry.get("size") else "",
            wrap=False,
            object_name="formatSize",
        )
        self._narrow_size_label.setFont(make_mono_font(mono_lg))
        actions.addWidget(self._narrow_size_label)
        actions.addStretch(1)

        play_btn = QPushButton("Play")
        play_btn.setObjectName("historyPlayBtn")
        play_btn.setIcon(make_ui_icon("play", pal["accent_text"] if file_exists else pal["disabled_text"], play_ico))
        play_btn.setIconSize(QSize(play_ico, play_ico))
        play_btn.setEnabled(file_exists)
        play_btn.setFixedHeight(play_h)
        play_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        play_btn.setToolTip(
            "Play this media file" if file_exists else "File no longer exists on disk"
        )
        play_btn.clicked.connect(lambda _checked=False: on_play(self.entry))
        actions.addWidget(play_btn)

        if on_reveal is not None:
            reveal_btn = QPushButton("Folder")
            reveal_btn.setObjectName("compactBtn")
            reveal_btn.setIcon(make_ui_icon("folder", pal["text_secondary"], aux_ico))
            reveal_btn.setIconSize(QSize(aux_ico, aux_ico))
            reveal_btn.setFixedHeight(aux_h)
            reveal_btn.setEnabled(file_exists or Path(entry.get("file_path", "")).parent.is_dir())
            reveal_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            reveal_btn.setToolTip("Reveal file in folder")
            reveal_btn.clicked.connect(lambda _checked=False: on_reveal(self.entry))
            actions.addWidget(reveal_btn)

        remove_btn = QPushButton()
        remove_btn.setObjectName("iconTrashBtn")
        remove_btn.setIcon(make_ui_icon("trash", pal["text_secondary"], aux_ico))
        remove_btn.setIconSize(QSize(aux_ico, aux_ico))
        remove_btn.setFixedSize(aux_h, aux_h)
        remove_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        remove_btn.setToolTip("Remove from history (optionally delete file)")
        remove_btn.setAccessibleName("Remove from history")
        remove_btn.clicked.connect(lambda _checked=False: on_remove(self.entry))
        actions.addWidget(remove_btn)

        self._main_layout.addLayout(self._content_row)
        self._apply_layout_mode()

    def _apply_layout_mode(self):
        self._content_row.removeWidget(self.actions_widget)
        self._main_layout.removeWidget(self.actions_widget)
        self._size_label.setVisible(not self._narrow)
        self._date_label.setVisible(not self._narrow)
        self._narrow_size_label.setVisible(self._narrow)
        if self._narrow:
            self.actions_widget.setMaximumWidth(16777215)
            self.actions_widget.setMinimumWidth(0)
            self._content_row.setAlignment(self._thumb_label, Qt.AlignmentFlag.AlignTop)
            self._main_layout.addWidget(self.actions_widget)
        else:
            self.actions_widget.setMinimumWidth(self._actions_min_w)
            self._content_row.setAlignment(self._thumb_label, Qt.AlignmentFlag.AlignVCenter)
            self._content_row.addWidget(self.actions_widget, 0, Qt.AlignmentFlag.AlignVCenter)
        self._main_layout.invalidate()
        self.updateGeometry()

    def set_narrow(self, narrow):
        narrow = bool(narrow)
        if narrow == self._narrow:
            return
        self._narrow = narrow
        self._apply_layout_mode()

    def height_for_width(self, width):
        if width > 0 and self._main_layout.hasHeightForWidth():
            return max(66, self._main_layout.heightForWidth(width))
        return max(66, self.sizeHint().height())


class MediaPreviewDialog(QDialog):
    """Lightbox dialog to preview gallery/carousel photos before downloading."""

    def __init__(self, entries, start_index, checked_getter, checked_setter, preview_cache, preview_loader, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Preview Media")
        self.setMinimumSize(520, 460)
        self.resize(760, 620)

        self.entries = entries
        self.index = max(0, min(start_index, len(entries) - 1))
        self.checked_getter = checked_getter
        self.checked_setter = checked_setter
        self.preview_cache = preview_cache
        self.preview_loader = preview_loader
        self._current_url = ""
        self._current_pixmap = QPixmap()

        layout = QVBoxLayout(self)
        layout.setContentsMargins(18, 16, 18, 16)
        layout.setSpacing(12)

        top_bar = QHBoxLayout()
        top_bar.setSpacing(10)
        self.counter_badge = plain_label("", wrap=False, object_name="countBadge")
        self.title_label = plain_label("", bold=True, wrap=True, object_name="mediaTitle")
        top_bar.addWidget(self.counter_badge)
        top_bar.addWidget(self.title_label, 1)
        layout.addLayout(top_bar)

        self.image_frame = QFrame()
        self.image_frame.setObjectName("insetBar")
        frame_layout = QVBoxLayout(self.image_frame)
        frame_layout.setContentsMargins(12, 12, 12, 12)
        self.image_label = QLabel("Loading preview…")
        self.image_label.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.image_label.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding
        )
        frame_layout.addWidget(self.image_label)
        layout.addWidget(self.image_frame, 1)

        footer = QHBoxLayout()
        footer.setSpacing(10)

        self.include_check = QCheckBox("Include in download")
        self.include_check.setCursor(Qt.CursorShape.PointingHandCursor)
        self.include_check.toggled.connect(self._on_include_toggled)

        self.prev_btn = QPushButton("◀ Previous")
        self.prev_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.prev_btn.clicked.connect(lambda: self.go(-1))

        self.next_btn = QPushButton("Next ▶")
        self.next_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.next_btn.clicked.connect(lambda: self.go(1))

        close_btn = QPushButton("Close")
        close_btn.setObjectName("primaryBtn")
        close_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        close_btn.clicked.connect(self.accept)

        footer.addWidget(self.include_check)
        footer.addStretch(1)
        footer.addWidget(self.prev_btn)
        footer.addWidget(self.next_btn)
        footer.addWidget(close_btn)
        layout.addLayout(footer)

        QShortcut(QKeySequence(Qt.Key.Key_Left), self, activated=lambda: self.go(-1))
        QShortcut(QKeySequence(Qt.Key.Key_Right), self, activated=lambda: self.go(1))

        self.preview_loader.loaded.connect(self._on_loaded)
        self._render_current()

    def closeEvent(self, event):
        try:
            self.preview_loader.loaded.disconnect(self._on_loaded)
        except (RuntimeError, TypeError):
            pass
        super().closeEvent(event)

    def _entry_url(self, entry):
        return _entry_thumb_url(entry)

    def _render_current(self):
        entry = self.entries[self.index]
        total = len(self.entries)
        kind_tag = "[Photo]" if entry.get("_zardit_media_kind") == "image" else "[Video]"
        has_mixed = is_mixed_playlist_entries(self.entries)
        self.counter_badge.setText(
            f"{self.index + 1} of {total} · {kind_tag[1:-1]}" if has_mixed else f"{self.index + 1} of {total}"
        )
        self.title_label.setText(entry.get("title") or f"Item {self.index + 1}")

        self.prev_btn.setEnabled(self.index > 0)
        self.next_btn.setEnabled(self.index < total - 1)

        self.include_check.blockSignals(True)
        self.include_check.setChecked(bool(self.checked_getter(self.index)))
        self.include_check.blockSignals(False)

        self._current_url = self._entry_url(entry)
        self._current_pixmap = QPixmap()

        if self._current_url and self._current_url in self.preview_cache:
            self._apply_bytes(self.preview_cache[self._current_url])
        elif self._current_url:
            self.image_label.setPixmap(QPixmap())
            self.image_label.setText("Loading preview…")
            self.preview_loader.fetch(self._current_url)
        else:
            self.image_label.setPixmap(QPixmap())
            self.image_label.setText("No preview available")

    def _on_loaded(self, url, data):
        if url == self._current_url and data:
            self._apply_bytes(data)

    def _apply_bytes(self, data):
        pix = QPixmap()
        if data and pix.loadFromData(data):
            self._current_pixmap = pix
            self._rescale_pixmap()
        else:
            self.image_label.setText("Could not load preview")

    def _rescale_pixmap(self):
        if self._current_pixmap.isNull():
            return
        target = self.image_label.size()
        if target.width() < 20 or target.height() < 20:
            target = QSize(680, 440)
        self.image_label.setPixmap(
            self._current_pixmap.scaled(
                target,
                Qt.AspectRatioMode.KeepAspectRatio,
                Qt.TransformationMode.SmoothTransformation,
            )
        )

    def resizeEvent(self, event):
        super().resizeEvent(event)
        self._rescale_pixmap()

    def _on_include_toggled(self, checked):
        self.checked_setter(self.index, checked)

    def go(self, delta):
        nxt = self.index + delta
        if 0 <= nxt < len(self.entries):
            self.index = nxt
            self._render_current()


def read_license_text():
    """Return the bundled license text, or a concise fallback."""

    license_path = resource_path("LICENSE")
    if license_path.is_file():
        try:
            return license_path.read_text(encoding="utf-8").strip()
        except OSError:
            pass
    return (
        f"{APP_NAME} v{APP_VERSION} is licensed under the {APP_LICENSE} License.\n"
        "Copyright (c) 2026 Cptmaverick-22."
    )


class AboutDialog(QDialog):
    """Displays version, third-party tools, and license text."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setWindowTitle(f"About {APP_NAME}")
        self.resize(520, 440)
        icon = load_app_icon()
        if not icon.isNull():
            self.setWindowIcon(icon)

        layout = QVBoxLayout(self)
        layout.setContentsMargins(20, 18, 20, 18)
        layout.setSpacing(12)

        header = QHBoxLayout()
        header.setSpacing(12)

        if not icon.isNull():
            icon_lbl = QLabel()
            icon_lbl.setPixmap(icon.pixmap(48, 48))
            header.addWidget(icon_lbl, 0, Qt.AlignmentFlag.AlignTop)

        title_col = QVBoxLayout()
        title_col.setSpacing(2)
        title_lbl = QLabel(f"{APP_NAME} v{APP_VERSION}")
        title_lbl.setObjectName("appTitle")
        tag_lbl = QLabel(APP_TAGLINE)
        tag_lbl.setObjectName("mutedText")
        tag_lbl.setWordWrap(True)
        build = get_build_info()
        commit = (build.get("commit") or "")[:7]
        build_bit = f"  ·  Build {commit}" if commit else ""
        lic_lbl = QLabel(
            f"License: {APP_LICENSE}{build_bit}  ·  Built with yt-dlp, FFmpeg, Deno, PySide6 & Rich"
        )
        lic_lbl.setObjectName("mutedText")
        lic_lbl.setWordWrap(True)
        title_col.addWidget(title_lbl)
        title_col.addWidget(tag_lbl)
        title_col.addWidget(lic_lbl)
        header.addLayout(title_col, 1)
        layout.addLayout(header)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setObjectName("card")
        license_label = QLabel(read_license_text())
        license_label.setTextFormat(Qt.TextFormat.PlainText)
        license_label.setWordWrap(True)
        license_label.setTextInteractionFlags(
            Qt.TextInteractionFlag.TextSelectableByMouse
        )
        license_label.setContentsMargins(12, 12, 12, 12)
        scroll.setWidget(license_label)
        layout.addWidget(scroll, 1)

        buttons = QHBoxLayout()
        if hasattr(parent, "open_updates_dialog"):
            updates_btn = QPushButton("Check for updates")
            updates_btn.setObjectName("secondaryBtn")
            updates_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            updates_btn.clicked.connect(lambda: (self.accept(), parent.open_updates_dialog()))
            buttons.addWidget(updates_btn)
        buttons.addStretch(1)
        close_btn = QPushButton("Close")
        close_btn.setObjectName("primaryBtn")
        close_btn.clicked.connect(self.accept)
        buttons.addWidget(close_btn)
        layout.addLayout(buttons)


class UpdatesDialog(QDialog):
    """Minimal unified updater for both Zardit App and the yt-dlp engine."""

    def __init__(self, parent=None, app_info=None):
        super().__init__(parent)
        self.setWindowTitle(f"{APP_NAME} Updates")
        self.resize(560, 300)
        icon = load_app_icon()
        if not icon.isNull():
            self.setWindowIcon(icon)

        self.main_window = parent
        self.app_info = app_info
        pal = get_gui_palette(
            getattr(parent, "active_theme", "dark"),
            accent=getattr(parent, "accent_mode", "red"),
        )

        layout = QVBoxLayout(self)
        layout.setContentsMargins(20, 18, 20, 18)
        layout.setSpacing(14)

        hdr_row = QHBoxLayout()
        hdr_row.setSpacing(12)
        hdr_icon = QLabel()
        hdr_icon.setObjectName("modalIconBadge")
        hdr_icon.setFixedSize(40, 40)
        hdr_icon.setAlignment(Qt.AlignmentFlag.AlignCenter)
        hdr_icon.setPixmap(make_ui_icon("download", pal["accent"], 18).pixmap(18, 18))
        hdr_col = QVBoxLayout()
        hdr_col.setSpacing(2)
        hdr_title = QLabel(f"{APP_NAME} Updates")
        hdr_title.setObjectName("cardHeading")
        hdr_sub = plain_label(
            "SHA-256 verified GitHub Releases & PyPI yt-dlp updates",
            object_name="mutedText",
        )
        hdr_col.addWidget(hdr_title)
        hdr_col.addWidget(hdr_sub)
        hdr_row.addWidget(hdr_icon)
        hdr_row.addLayout(hdr_col, 1)
        layout.addLayout(hdr_row)

        # 2-column side-by-side cards (Zardit App | yt-dlp Engine)
        cards_row = QHBoxLayout()
        cards_row.setSpacing(12)

        app_card = QFrame()
        app_card.setObjectName("dialogCard")
        app_col = QVBoxLayout(app_card)
        app_col.setContentsMargins(14, 14, 14, 14)
        app_col.setSpacing(8)

        mode_labels = {
            "windows_installer": "Windows Installer",
            "windows_portable": "Windows Portable",
            "linux_appimage": "Linux AppImage",
            "windows_source": "Source (Windows)",
            "source": "Source Install",
        }
        mode_text = mode_labels.get(app_updater.detect_install_mode(), "Source")
        build = get_build_info()
        short_sha = (build.get("commit") or "")[:7]
        ver_meta = f"v{APP_VERSION}" if not short_sha else f"v{APP_VERSION}"
        sub_meta = f"Build {short_sha} · {mode_text}" if short_sha else f"{APP_LICENSE} · {mode_text}"

        app_top = QHBoxLayout()
        app_title = QLabel(f"{APP_NAME} Desktop")
        app_title.setObjectName("sectionTitle")
        self.app_ver_badge = QLabel(ver_meta)
        self.app_ver_badge.setObjectName("mutedText")
        self.app_ver_badge.setFont(make_mono_font(9))
        app_top.addWidget(app_title)
        app_top.addStretch(1)
        app_top.addWidget(self.app_ver_badge)
        app_col.addLayout(app_top)

        self.app_status_lbl = plain_label(
            sub_meta,
            object_name="mutedText",
        )
        app_col.addWidget(self.app_status_lbl)
        app_col.addStretch(1)

        self.app_check_btn = QPushButton("Check App")
        self.app_check_btn.setObjectName("compactBtn")
        self.app_check_btn.setFixedHeight(34)
        self.app_check_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.app_check_btn.clicked.connect(self.check_app)

        self.app_install_btn = QPushButton("Update & Install")
        self.app_install_btn.setObjectName("primaryBtn")
        self.app_install_btn.setFixedHeight(34)
        self.app_install_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.app_install_btn.clicked.connect(self.install_app)
        self.app_install_btn.hide()

        self.app_release_btn = QPushButton("View Release")
        self.app_release_btn.setObjectName("accentLinkBtn")
        self.app_release_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.app_release_btn.clicked.connect(self.open_release_page)
        self.app_release_btn.hide()

        app_col.addWidget(self.app_check_btn)
        app_col.addWidget(self.app_install_btn)
        app_col.addWidget(self.app_release_btn)
        cards_row.addWidget(app_card, 1)

        # Card 2: yt-dlp Extraction Engine
        engine_card = QFrame()
        engine_card.setObjectName("dialogCard")
        eng_col = QVBoxLayout(engine_card)
        eng_col.setContentsMargins(14, 14, 14, 14)
        eng_col.setSpacing(8)

        eng_top = QHBoxLayout()
        eng_title = QLabel("yt-dlp Engine")
        eng_title.setObjectName("sectionTitle")
        self.eng_ver_lbl = QLabel("PyPI")
        self.eng_ver_lbl.setObjectName("mutedText")
        self.eng_ver_lbl.setFont(make_mono_font(9))
        eng_top.addWidget(eng_title)
        eng_top.addStretch(1)
        eng_top.addWidget(self.eng_ver_lbl)
        eng_col.addLayout(eng_top)

        self.eng_status_lbl = plain_label(
            f"Active: {updater.describe()}",
            object_name="mutedText",
        )
        eng_col.addWidget(self.eng_status_lbl)
        eng_col.addStretch(1)

        self.eng_update_btn = QPushButton("Update yt-dlp")
        self.eng_update_btn.setObjectName("compactBtn")
        self.eng_update_btn.setIcon(make_ui_icon("refresh", pal["text_secondary"], 13))
        self.eng_update_btn.setFixedHeight(34)
        self.eng_update_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.eng_update_btn.clicked.connect(self.run_ytdlp_check)
        eng_col.addWidget(self.eng_update_btn)
        cards_row.addWidget(engine_card, 1)

        layout.addLayout(cards_row)

        self.app_notes_box = QPlainTextEdit()
        self.app_notes_box.setReadOnly(True)
        self.app_notes_box.setMaximumHeight(130)
        self.app_notes_box.hide()
        layout.addWidget(self.app_notes_box)

        # Bottom controls
        checks_col = QVBoxLayout()
        checks_col.setSpacing(4)
        self.daily_check = QCheckBox("Check automatically once a day")
        self.daily_check.setChecked(
            updater.auto_check_enabled() and app_updater.auto_check_enabled()
        )
        self.daily_check.toggled.connect(self._on_daily_toggled)
        checks_col.addWidget(self.daily_check)

        self.every_launch_check = QCheckBox("Check updates on every launch")
        self.every_launch_check.setToolTip(
            "Check GitHub & PyPI every time Zardit opens (default: once every 24 hours)"
        )
        self.every_launch_check.setChecked(
            updater.check_every_launch_enabled() or app_updater.check_every_launch_enabled()
        )
        self.every_launch_check.setEnabled(self.daily_check.isChecked())
        self.every_launch_check.toggled.connect(self._on_every_launch_toggled)
        checks_col.addWidget(self.every_launch_check)

        footer = QHBoxLayout()
        footer.setSpacing(8)
        footer.addLayout(checks_col, 1)

        if hasattr(self.main_window, "copy_diagnostics"):
            diag_btn = QPushButton("Copy diagnostics")
            diag_btn.setObjectName("compactBtn")
            diag_btn.setIcon(make_ui_icon("bug", pal["text_secondary"], 13))
            diag_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            diag_btn.clicked.connect(self.main_window.copy_diagnostics)
            footer.addWidget(diag_btn)

        if hasattr(self.main_window, "remove_ytdlp_update") and updater.pending_version():
            builtin_btn = QPushButton("Use built-in")
            builtin_btn.setObjectName("compactBtn")
            builtin_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            builtin_btn.clicked.connect(lambda: (self.accept(), self.main_window.remove_ytdlp_update()))
            footer.addWidget(builtin_btn)

        close_btn = QPushButton("Close")
        close_btn.setObjectName("compactBtn")
        close_btn.clicked.connect(self.accept)
        footer.addWidget(close_btn)
        layout.addLayout(footer)

        if app_info is not None:
            self._apply_app_info(app_info)

    def _on_daily_toggled(self, checked):
        updater.set_auto_check(checked)
        app_updater.set_auto_check(checked)
        if hasattr(self, "every_launch_check"):
            self.every_launch_check.setEnabled(bool(checked))

    def _on_every_launch_toggled(self, checked):
        updater.set_check_every_launch(checked)
        app_updater.set_check_every_launch(checked)

    def _apply_app_info(self, info):
        self.app_info = info
        if info.available:
            if info.same_tag_hotfix:
                self.app_status_lbl.setText(
                    f"A refreshed build of Zardit {info.tag_name} is available (SHA-256 verified)."
                )
            else:
                self.app_status_lbl.setText(
                    f"Zardit {info.tag_name} is available (you have v{info.current_version})."
                )
            notes_text = app_updater.summarize_release_notes(info.release_notes)
            if notes_text:
                self.app_notes_box.setPlainText(notes_text)
                self.app_notes_box.show()
            else:
                self.app_notes_box.setPlainText(
                    "No user-facing release notes provided for this update."
                )
                self.app_notes_box.show()

            if info.asset:
                if info.install_mode == "linux_appimage" and not app_updater.can_self_update_appimage():
                    self.app_install_btn.setText("Download AppImage")
                elif info.install_mode == "source":
                    self.app_install_btn.setText("Download Package")
                else:
                    self.app_install_btn.setText("Update & Install")
                self.app_install_btn.show()
            else:
                self.app_install_btn.hide()
            self.app_release_btn.show()
        else:
            self.app_status_lbl.setText(
                f"Zardit v{info.current_version} is up to date."
            )
            self.app_notes_box.hide()
            self.app_install_btn.hide()
            self.app_release_btn.show()

    def check_app(self):
        self.app_check_btn.setEnabled(False)
        self.app_check_btn.setText("Checking…")
        if hasattr(self.main_window, "start_task"):
            task = self.main_window.start_task(
                lambda _t: app_updater.check_for_app_update(),
                background=True,
            )
            self._check_task = task
            task.done.connect(self._on_app_checked)
            task.failed.connect(self._on_app_check_failed)
            task.start()
        else:
            try:
                info = app_updater.check_for_app_update()
                self._on_app_checked(info)
            except Exception as err:
                self._on_app_check_failed(str(err))

    def closeEvent(self, event):
        task = getattr(self, "_check_task", None)
        if task is not None:
            for slot in (self._on_app_checked, self._on_app_check_failed):
                try:
                    task.done.disconnect(slot)
                except (RuntimeError, TypeError):
                    pass
                try:
                    task.failed.disconnect(slot)
                except (RuntimeError, TypeError):
                    pass
            self._check_task = None
        super().closeEvent(event)

    def _on_app_checked(self, info):
        self.app_check_btn.setEnabled(True)
        self.app_check_btn.setText("Check for App Update")
        self._apply_app_info(info)
        if hasattr(self.main_window, "sync_app_update_state"):
            self.main_window.sync_app_update_state(info)

    def _on_app_check_failed(self, msg):
        self.app_check_btn.setEnabled(True)
        self.app_check_btn.setText("Check for App Update")
        self.app_status_lbl.setText(msg)

    def install_app(self):
        if not self.app_info:
            return
        self.accept()
        if hasattr(self.main_window, "install_app_update_flow"):
            self.main_window.install_app_update_flow(self.app_info)

    def open_release_page(self):
        url = self.app_info.release_url if self.app_info else app_updater.RELEASES_PAGE_URL
        QDesktopServices.openUrl(QUrl(url))

    def run_ytdlp_check(self):
        self.accept()
        if hasattr(self.main_window, "update_ytdlp"):
            self.main_window.update_ytdlp()


class InstagramAccessDialog(QDialog):
    """Compact tabbed modal for local browser cookies or offline IG/FB page source."""

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Private Instagram & Facebook Access")
        self.resize(540, 430)
        self.setMinimumWidth(380)
        icon = load_app_icon()
        if not icon.isNull():
            self.setWindowIcon(icon)

        self.parsed_info = None
        self.parsed_url = ""
        self.browser_changed = False

        accent_hex = "#E11D48"
        success_hex = "#16A34A"
        if parent is not None and hasattr(parent, "active_theme"):
            pal = get_gui_palette(parent.active_theme, accent=getattr(parent, "accent_mode", "red"))
            accent_hex = pal["accent"]
            success_hex = pal["success_text"]

        layout = QVBoxLayout(self)
        layout.setContentsMargins(20, 18, 20, 16)
        layout.setSpacing(14)

        # Header with shield icon badge + title + subtitle
        hdr_row = QHBoxLayout()
        hdr_row.setSpacing(12)
        icon_badge = QLabel()
        icon_badge.setObjectName("modalIconBadge")
        icon_badge.setFixedSize(40, 40)
        icon_badge.setAlignment(Qt.AlignmentFlag.AlignCenter)
        icon_badge.setPixmap(make_ui_icon("shield", accent_hex, 20).pixmap(20, 20))
        hdr_col = QVBoxLayout()
        hdr_col.setSpacing(1)
        hdr_title = QLabel("Private Instagram & Facebook Access")
        hdr_title.setObjectName("cardHeading")
        hdr_sub = plain_label(
            "Local-only cookies or offline page source.",
            object_name="mutedText",
        )
        hdr_col.addWidget(hdr_title)
        hdr_col.addWidget(hdr_sub)
        hdr_row.addWidget(icon_badge, 0, Qt.AlignmentFlag.AlignTop)
        hdr_row.addLayout(hdr_col, 1)
        layout.addLayout(hdr_row)

        # 2-tab segmented switcher
        seg_frame = QFrame()
        seg_frame.setObjectName("segmentGroup")
        seg_row = QHBoxLayout(seg_frame)
        seg_row.setContentsMargins(3, 3, 3, 3)
        seg_row.setSpacing(3)
        self._tab_group = QButtonGroup(self)
        self._tab_group.setExclusive(True)
        self._tab_browser_btn = QPushButton("Option 1: Browser Cookies")
        self._tab_source_btn = QPushButton("Option 2: Offline Source")
        for idx, btn in enumerate((self._tab_browser_btn, self._tab_source_btn)):
            btn.setObjectName("segmentTab")
            btn.setCheckable(True)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(lambda _c=False, i=idx: self._switch_tab(i))
            self._tab_group.addButton(btn)
            seg_row.addWidget(btn, 1)
        self._tab_browser_btn.setChecked(True)
        layout.addWidget(seg_frame)

        # Green-tinted local-only privacy callout
        callout = QFrame()
        callout.setObjectName("privacyCallout")
        c_row = QHBoxLayout(callout)
        c_row.setContentsMargins(12, 10, 12, 10)
        c_row.setSpacing(10)
        lock_ico = QLabel()
        lock_ico.setFixedSize(16, 16)
        lock_ico.setPixmap(make_ui_icon("lock", success_hex, 15).pixmap(15, 15))
        c_lbl = plain_label(
            "Sessions stay on this computer and are never uploaded. "
            "Firefox works reliably on all OSes; use Option 2 if Chrome/Edge encrypts cookies.",
            object_name="mutedText",
        )
        c_row.addWidget(lock_ico, 0, Qt.AlignmentFlag.AlignTop)
        c_row.addWidget(c_lbl, 1)
        layout.addWidget(callout)

        # Stacked content area
        self._stack = QStackedWidget()

        # Page 0: Browser cookies
        browser_page = QWidget()
        b_layout = QVBoxLayout(browser_page)
        b_layout.setContentsMargins(0, 4, 0, 0)
        b_layout.setSpacing(8)
        b_label = QLabel("Signed-in browser")
        b_label.setObjectName("fieldLabel")
        self.browser_combo = ThemedComboBox(max_width=None)
        if hasattr(parent, "active_theme"):
            pal = get_gui_palette(
                parent.active_theme, accent=getattr(parent, "accent_mode", None)
            )
            self.browser_combo.setChevronColor(pal["text_secondary"])
            apply_combo_popup_theme(self.browser_combo, pal)
        self.browser_combo.addItem("None (public media works without login)", None)
        for key in IG_BROWSERS:
            self.browser_combo.addItem(IG_BROWSER_LABELS.get(key, key.title()), key)
        current_browser = get_ig_browser()
        if current_browser:
            idx = self.browser_combo.findData(current_browser)
            if idx >= 0:
                self.browser_combo.setCurrentIndex(idx)
        self.browser_status = plain_label("", object_name="mutedText")
        turn_off_row = QHBoxLayout()
        clear_browser_btn = QPushButton("Turn Off Cookies")
        clear_browser_btn.setObjectName("compactBtn")
        clear_browser_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        clear_browser_btn.clicked.connect(self.disconnect_browser)
        turn_off_row.addWidget(clear_browser_btn)
        turn_off_row.addStretch(1)
        b_layout.addWidget(b_label)
        b_layout.addWidget(self.browser_combo)
        b_layout.addLayout(turn_off_row)
        b_layout.addWidget(self.browser_status)
        b_layout.addStretch(1)
        self._stack.addWidget(browser_page)

        # Page 1: Offline page source / JSON
        source_page = QWidget()
        s_layout = QVBoxLayout(source_page)
        s_layout.setContentsMargins(0, 4, 0, 0)
        s_layout.setSpacing(8)
        s_steps = plain_label(
            "Open the post in your browser → Ctrl+U (View Page Source) → Ctrl+A / Ctrl+C → paste below.",
            object_name="mutedText",
        )
        self.source_url_input = QLineEdit()
        self.source_url_input.setPlaceholderText(
            "Optional: post link (instagram.com/… or facebook.com/…)"
        )
        self.source_text = QPlainTextEdit()
        self.source_text.setObjectName("offlineSourceInput")
        self.source_text.setPlaceholderText(
            "Paste copied HTML page source or ?__a=1 JSON here…"
        )
        self.source_text.setMinimumHeight(165)
        self.error_label = plain_label("", object_name="statusText")
        self.error_label.setProperty("statusLevel", "error")
        repolish(self.error_label)
        self.error_label.hide()
        s_tools = QHBoxLayout()
        paste_btn = QPushButton("Paste Clipboard")
        paste_btn.setObjectName("compactBtn")
        paste_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        paste_btn.clicked.connect(self.paste_clipboard)
        s_tools.addWidget(paste_btn)
        s_tools.addStretch(1)
        s_layout.addWidget(s_steps)
        s_layout.addWidget(self.source_url_input)
        s_layout.addWidget(self.source_text, 1)
        s_layout.addWidget(self.error_label)
        s_layout.addLayout(s_tools)
        self._stack.addWidget(source_page)

        layout.addWidget(self._stack, 1)

        hdr_div = QFrame()
        hdr_div.setObjectName("divider")
        hdr_div.setFrameShape(QFrame.Shape.HLine)
        layout.addWidget(hdr_div)

        # Footer: Close + dynamic primary action
        bottom = QHBoxLayout()
        bottom.setSpacing(8)
        close_btn = QPushButton("Close")
        close_btn.setObjectName("secondaryBtn")
        close_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        close_btn.clicked.connect(self.reject)
        self._primary_btn = QPushButton("Save Preference")
        self._primary_btn.setObjectName("primaryBtn")
        self._primary_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._primary_btn.clicked.connect(self._on_primary_clicked)
        bottom.addStretch(1)
        bottom.addWidget(close_btn)
        bottom.addWidget(self._primary_btn)
        layout.addLayout(bottom)

    def _switch_tab(self, idx):
        self._stack.setCurrentIndex(idx)
        self._tab_browser_btn.setChecked(idx == 0)
        self._tab_source_btn.setChecked(idx == 1)
        self._primary_btn.setText("Save Preference" if idx == 0 else "Extract Media")
        target_h = 430 if idx == 0 else 535
        self.resize(max(self.width(), 540), target_h)

    def _on_primary_clicked(self):
        if self._stack.currentIndex() == 0:
            self.save_browser_choice()
        else:
            self.extract_offline()

    def save_browser_choice(self):
        chosen = self.browser_combo.currentData()
        saved = save_ig_browser(chosen)
        self.browser_changed = True
        self.browser_status.setText(
            f"Connected locally to {IG_BROWSER_LABELS.get(saved, saved)}."
            if saved
            else "Browser cookies turned off."
        )

    def disconnect_browser(self):
        self.browser_combo.setCurrentIndex(0)
        save_ig_browser(None)
        self.browser_changed = True
        self.browser_status.setText("Browser cookies turned off.")

    def paste_clipboard(self):
        clip = QApplication.clipboard().text() or ""
        if clip.strip():
            self.source_text.setPlainText(clip)
            self.error_label.hide()

    def extract_offline(self):
        raw = self.source_text.toPlainText().strip()
        src_url = self.source_url_input.text().strip()
        try:
            self.parsed_info = parse_instagram_source(raw, src_url or None)
        except DownloadError as error:
            self.error_label.setText(str(error))
            self.error_label.show()
            return
        self.parsed_url = (
            self.parsed_info.get("webpage_url")
            or src_url
            or "https://www.instagram.com/"
        )
        self.accept()


# --------------------------------------------------------------------------
# Main window
# --------------------------------------------------------------------------

class MainWindow(QWidget):
    def __init__(self):
        super().__init__()

        self.setObjectName("mainWindow")
        self.setWindowTitle(f"{APP_NAME} v{APP_VERSION}")
        self.setWindowFlags(Qt.WindowType.Window)
        self.setAttribute(Qt.WidgetAttribute.WA_StyledBackground, True)
        icon = load_app_icon()
        if not icon.isNull():
            self.setWindowIcon(icon)
        self.setMinimumSize(400, 440)
        self.resize(1120, 740)
        self._is_sidebar_collapsed = False
        self._split_2col = False
        self._ui_scale = 1.0

        self.state = "idle"      # idle, fetching, ready, downloading, done
        self.mode = "video"      # "video" or "playlist"
        self.task = None
        self._aux_tasks = set()
        self.cancel_event = None
        self.url = ""
        self.info = None
        self.summary = None
        self.video_options = []
        self.image_options = []
        self.subtitle_tracks = []
        self._has_selectable_subtitles = False
        self._selected_subtitles = []
        self._subtitle_workflow_mode = SUBTITLE_MODE_VIDEO_ONLY
        self._subtitle_delivery = SUBTITLE_DELIVERY_SEPARATE
        self._subtitle_drawer_open = False
        self._drawer_restore_height = None
        self.playlist = None
        self._playlist_selection_kind = ""
        self._playlist_selection_url = ""
        self.failed_items = []
        self.last_folder = None
        self.download_kind = "video"
        self.download_setting = None
        self.download_image_setting = None
        self.download_clip = None
        self._active_clip = None
        self._clip_error = None
        self._syncing_checks = False
        self._status_text = ""
        self._status_level = "info"
        self._thumb_data = None
        self._thumb_placeholder = ""
        self._preview_cache = OrderedDict()
        self._preview_url = ""
        self._is_narrow = False
        self._is_medium = False
        self._is_wide = False
        self._active_page = "downloader"
        self._history_filter = "all"
        self._available_ytdlp_version = None
        self._available_app_update = None
        self._suggested_clipboard_url = ""
        self._dismissed_clipboard_url = ""
        self.setAcceptDrops(True)

        self.theme_mode = get_saved_theme()
        self.accent_mode = get_saved_accent()
        self.active_theme = self.resolve_theme(self.theme_mode)

        self.build_ui()
        self._setup_shortcuts()
        self.apply_theme()
        self.refresh_history()
        self.set_state("idle")

        app = QApplication.instance()
        if app is not None:
            app.styleHints().colorSchemeChanged.connect(
                self.on_system_theme_changed
            )

        self.update_notice = UpdateNotice(self)
        self.update_notice.found.connect(self.on_update_available)
        self.update_notice.app_found.connect(self.on_app_update_available)
        self.update_notice.start()

        self.preview_loader = PreviewNotice(self)
        self.preview_loader.loaded.connect(self.on_preview_loaded)

        if not shutil.which("ffmpeg"):
            self.show_status(
                "FFmpeg was not found. Downloads will not work until "
                "it is installed.",
                "warning",
            )

    # ----- theme ----------------------------------------------------------

    def resolve_theme(self, mode):
        """Return 'light' or 'dark' for a theme mode ('system'/'light'/'dark')."""

        normalized = normalize_theme_mode(mode)

        if normalized in ("light", "dark"):
            return normalized

        app = QApplication.instance()
        if app is not None:
            scheme = app.styleHints().colorScheme()

            if scheme == Qt.ColorScheme.Dark:
                return "dark"

            if scheme == Qt.ColorScheme.Light:
                return "light"

            window_color = app.palette().color(QPalette.ColorRole.Window)
            return "dark" if window_color.lightness() < 128 else "light"

        return "light"

    def set_theme_mode(self, mode):
        self.theme_mode = save_theme(mode)
        self.apply_theme()

    def set_accent_mode(self, accent):
        self.accent_mode = save_accent(accent)
        self.apply_theme()

    def _cycle_theme(self):
        order = ("system", "light", "dark")
        idx = order.index(self.theme_mode) if self.theme_mode in order else 0
        self.set_theme_mode(order[(idx + 1) % len(order)])

    def on_system_theme_changed(self, _scheme):
        if self.theme_mode == "system":
            self.apply_theme()

    @staticmethod
    def _compute_ui_scale(width):
        if width >= 1600:
            return 1.24
        if width >= 1360:
            return 1.12
        return 1.0

    def _sidebar_width(self, scale=None):
        s = self._ui_scale if scale is None else float(scale)
        if s >= 1.2:
            return 264
        if s >= 1.1:
            return 242
        return 220

    def _apply_ui_scale_metrics(self):
        """Scale fixed-height controls, rows, swatches, and column widths for current tier."""
        s = self._ui_scale
        is_std = s <= 1.01
        is_xl = s >= 1.2

        if hasattr(self, "sidebar_rail"):
            self.sidebar_rail.setFixedWidth(self._sidebar_width(s))
        if hasattr(self, "_brand_icon"):
            bi = 22 if is_std else (24 if not is_xl else 26)
            self._brand_icon.setFixedSize(bi, bi)
            app_ico = load_app_icon()
            if not app_ico.isNull():
                self._brand_icon.setPixmap(app_ico.pixmap(bi, bi))
        if hasattr(self, "_brand_name"):
            bp = "14.5" if is_std else ("16" if not is_xl else "18")
            self._brand_name.setStyleSheet(f"font-size: {bp}px; font-weight: 800;")
        if hasattr(self, "_brand_ver"):
            self._brand_ver.setFont(make_mono_font(9 if is_std else (10 if not is_xl else 11)))

        nav_h = 40 if is_std else (44 if not is_xl else 48)
        nav_ico = 16 if is_std else (18 if not is_xl else 20)
        for btn in (
            getattr(self, "nav_downloader_btn", None),
            getattr(self, "nav_history_btn", None),
            getattr(self, "nav_settings_btn", None),
        ):
            if btn is not None:
                btn.setFixedHeight(nav_h)
                btn.setIconSize(QSize(nav_ico, nav_ico))
        foot_ico = 15 if is_std else (16 if not is_xl else 18)
        for btn in (
            getattr(self, "sidebar_ig_btn", None),
            getattr(self, "sidebar_updates_btn", None),
            getattr(self, "sidebar_theme_btn", None),
        ):
            if btn is not None:
                btn.setIconSize(QSize(foot_ico, foot_ico))

        url_h = 42 if is_std else (46 if not is_xl else 52)
        if hasattr(self, "url_input"):
            self.url_input.setFixedHeight(url_h)
        if hasattr(self, "paste_button"):
            self.paste_button.setFixedHeight(url_h)
            self.paste_button.setMinimumWidth(140 if is_std else (160 if not is_xl else 178))
            self.paste_button.setIconSize(QSize(foot_ico, foot_ico))
        if hasattr(self, "fetch_button"):
            self.fetch_button.setFixedHeight(url_h)
            self.fetch_button.setMinimumWidth(112 if is_std else (126 if not is_xl else 142))
            self.fetch_button.setIconSize(QSize(foot_ico, foot_ico))
        if hasattr(self, "fetch_busy_btn"):
            self.fetch_busy_btn.setFixedHeight(url_h)
            self.fetch_busy_btn.setMinimumWidth(112 if is_std else (126 if not is_xl else 142))
        if hasattr(self, "download_button"):
            self.download_button.setFixedHeight(46 if is_std else (50 if not is_xl else 56))
            self.download_button.setIconSize(QSize(nav_ico, nav_ico))
        if hasattr(self, "drop_icon_box"):
            box_sz = 40 if is_std else (46 if not is_xl else 52)
            box_ico = 18 if is_std else (20 if not is_xl else 22)
            self.drop_icon_box.setFixedSize(box_sz, box_sz)
            self.drop_icon_box.setIconSize(QSize(box_ico, box_ico))

        clip_w, clip_h = (76, 30) if is_std else ((86, 34) if not is_xl else (96, 38))
        clip_mono = 9 if is_std else (10 if not is_xl else 11)
        for inp in (getattr(self, "clip_start_input", None), getattr(self, "clip_end_input", None)):
            if inp is not None:
                inp.setFixedSize(clip_w, clip_h)
                inp.setFont(make_mono_font(clip_mono))

        for swatch in getattr(self, "accent_buttons", {}).values():
            swatch.set_scale(s)
        for ubtn in (
            getattr(self, "ig_button", None),
            getattr(self, "update_button", None),
            getattr(self, "settings_logs_btn", None),
            getattr(self, "about_button", None),
        ):
            if isinstance(ubtn, UtilityCardButton):
                ubtn.set_scale(s)
        combo_min_h = 0 if is_std else (44 if not is_xl else 50)
        for combo in getattr(self, "_themed_combos", ()):
            combo.setMinimumHeight(combo_min_h)

        if hasattr(self, "_hist_hdr_size"):
            self._hist_hdr_size.setFixedWidth(76 if is_std else (88 if not is_xl else 98))
            self._hist_hdr_saved.setFixedWidth(118 if is_std else (132 if not is_xl else 148))
            self._hist_hdr_actions.setFixedWidth(184 if is_std else (208 if not is_xl else 230))
        if hasattr(self, "_history_hdr_row"):
            pad_l = 16 if is_std else (17 if not is_xl else 19)
            pad_r = 16 if is_std else (19 if not is_xl else 22)
            gap = 12 if is_std else (13 if not is_xl else 15)
            self._history_hdr_row.setContentsMargins(pad_l, 9, pad_r, 9)
            self._history_hdr_row.setSpacing(gap)
        if hasattr(self, "sub_mode_frame") and not self._is_narrow:
            self.sub_mode_frame.setFixedHeight(38 if is_std else (42 if not is_xl else 46))

        fmt_row_h = 44 if is_std else (50 if not is_xl else 56)
        for list_w in (getattr(self, "format_list", None), getattr(self, "image_format_list", None)):
            if list_w is None or list_w.count() == 0:
                continue
            total_h = 0
            for idx in range(list_w.count()):
                item = list_w.item(idx)
                rw = list_w.itemWidget(item)
                if isinstance(rw, FormatRowWidget):
                    rw.set_scale(s)
                item.setSizeHint(QSize(0, fmt_row_h))
                total_h += fmt_row_h
            max_h = 310 if is_std else int(round(310 * s))
            min_h = 86 if is_std else int(round(86 * s))
            lh = min(max(total_h + 2, min_h), max_h)
            list_w.setMinimumHeight(lh)
            list_w.setMaximumHeight(lh)

        sub_row_h = 36 if is_std else (40 if not is_xl else 45)
        if hasattr(self, "subtitle_list") and self.subtitle_list.count() > 0:
            total_sub_h = 0
            for idx in range(self.subtitle_list.count()):
                item = self.subtitle_list.item(idx)
                sw = self.subtitle_list.itemWidget(item)
                if isinstance(sw, SubtitleRowWidget):
                    sw.set_scale(s)
                item.setSizeHint(QSize(0, sub_row_h))
                total_sub_h += sub_row_h
            max_sub_h = 180 if is_std else int(round(180 * s))
            self.subtitle_list.setFixedHeight(min(max_sub_h, max(sub_row_h + 2, total_sub_h)))

    def apply_theme(self):
        fams = load_bundled_fonts()
        self.active_theme = self.resolve_theme(self.theme_mode)
        stylesheet = build_qt_stylesheet(
            self.active_theme, accent=self.accent_mode, scale=self._ui_scale
        )
        if fams.get("sans"):
            sans_fallback = '"Segoe UI", sans-serif' if sys.platform == "win32" else "sans-serif"
            stylesheet += f'\nQWidget {{ font-family: "{fams["sans"]}", {sans_fallback}; }}'
        if fams.get("display"):
            display_fb = fams.get("sans", "") or ("Segoe UI" if sys.platform == "win32" else "")
            stylesheet += (
                f'\nQLabel#appTitle, QLabel#pageTitle, QLabel#heroTitle, QLabel#mediaTitle, '
                f'QLabel#titleBarBrand {{ font-family: "{fams["display"]}", "{display_fb}", sans-serif; }}'
            )
        if fams.get("mono"):
            mono_fb = '"Consolas", monospace' if sys.platform == "win32" else "monospace"
            stylesheet += (
                f'\nQLabel#versionBadge, QLabel#titleBarVersion, QLabel#kbdBadge, '
                f'QLabel#formatSize, QLabel#countBadge {{ font-family: "{fams["mono"]}", {mono_fb}; }}'
            )
        palette = build_qt_palette(self.active_theme)

        app = QApplication.instance()
        if app is not None:
            app.setPalette(palette)
            app.setStyleSheet(stylesheet)
        else:
            self.setPalette(palette)
            self.setStyleSheet(stylesheet)

        for mode, button in self.theme_buttons.items():
            button.blockSignals(True)
            button.setChecked(mode == self.theme_mode)
            button.blockSignals(False)

        c = get_gui_palette(self.active_theme, accent=self.accent_mode)
        for key, swatch in getattr(self, "accent_buttons", {}).items():
            swatch.blockSignals(True)
            swatch.setChecked(key == self.accent_mode)
            swatch.setRingBackground(c["surface"])
            swatch.blockSignals(False)
        if hasattr(self, "accent_active_label"):
            self.accent_active_label.setText(ACCENT_PRESETS[self.accent_mode]["label"])
        if hasattr(self, "sidebar_theme_btn"):
            self.sidebar_theme_btn.setText("Theme")
        if hasattr(self, "sidebar_theme_value"):
            self.sidebar_theme_value.setText(THEME_LABELS[self.theme_mode])
        if hasattr(self, "clip_slider"):
            self.clip_slider.setPaletteColors(c)
        for combo in getattr(self, "_themed_combos", ()):
            combo.setChevronColor(c["text_secondary"])
            apply_combo_popup_theme(combo, c)
        for delegate in getattr(self, "_rounded_row_delegates", ()):
            delegate.set_theme_colors(c)
        if hasattr(self, "fetch_spinner"):
            self.fetch_spinner.setColor(c["accent"])
        if hasattr(self, "skeleton_card"):
            self.skeleton_card.set_shimmer_colors(c["shimmer_a"], c["shimmer_b"])
        for ubtn in (
            getattr(self, "ig_button", None),
            getattr(self, "update_button", None),
            getattr(self, "settings_logs_btn", None),
            getattr(self, "about_button", None),
        ):
            if isinstance(ubtn, UtilityCardButton):
                ubtn.set_theme_colors(c)
        # Re-sync active list row radio dots/badges and History icons immediately
        for list_w in (
            getattr(self, "format_list", None),
            getattr(self, "image_format_list", None),
        ):
            if list_w is not None:
                cur = list_w.currentRow()
                for row_idx in range(list_w.count()):
                    row_widget = list_w.itemWidget(list_w.item(row_idx))
                    if row_widget is not None and hasattr(row_widget, "set_selected"):
                        row_widget.set_selected(row_idx == cur)
        if hasattr(self, "subtitle_list") and self.subtitle_list.count() > 0:
            self._sync_subtitle_row_checks()
        self._apply_ui_scale_metrics()
        self._refresh_ui_icons()
        if hasattr(self, "history_list") and hasattr(self, "recent_rows_layout"):
            self.refresh_history()

        self.show_status(self._status_text, self._status_level)

        if self._thumb_data is not None or self._thumb_placeholder:
            self.show_thumbnail(self._thumb_data, self._thumb_placeholder)

    # ----- layout ---------------------------------------------------------

    def build_ui(self):
        root_layout = QVBoxLayout(self)
        root_layout.setContentsMargins(0, 0, 0, 0)
        root_layout.setSpacing(0)

        # Native OS window chrome handles title bar, min/max/close, drag, resize & snapping.

        # Non-intrusive app update banner (hidden until a new release or hotfix arrives)
        self.app_update_banner = QFrame()
        self.app_update_banner.setObjectName("statusBanner")
        self.app_update_banner.setProperty("statusLevel", "info")
        app_upd_row = QHBoxLayout(self.app_update_banner)
        app_upd_row.setContentsMargins(14, 7, 14, 7)
        app_upd_row.setSpacing(10)

        self.app_update_banner_label = plain_label(object_name="statusText")
        self.app_update_banner_label.setProperty("statusLevel", "info")

        self.app_update_action_btn = QPushButton("Update")
        self.app_update_action_btn.setObjectName("compactBtn")
        self.app_update_action_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.app_update_action_btn.clicked.connect(self._on_banner_update_clicked)

        self.app_update_dismiss_btn = QPushButton("Later")
        self.app_update_dismiss_btn.setObjectName("compactBtn")
        self.app_update_dismiss_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.app_update_dismiss_btn.clicked.connect(self.dismiss_app_update_banner)

        app_upd_row.addWidget(self.app_update_banner_label, 1)
        app_upd_row.addWidget(self.app_update_action_btn, 0, Qt.AlignmentFlag.AlignVCenter)
        app_upd_row.addWidget(self.app_update_dismiss_btn, 0, Qt.AlignmentFlag.AlignVCenter)
        self.app_update_banner.hide()

        # Compact horizontal top nav strip (shown automatically when window < 680px)
        self.narrow_nav_bar = QFrame()
        self.narrow_nav_bar.setObjectName("narrowTopNav")
        narrow_nav_layout = QHBoxLayout(self.narrow_nav_bar)
        narrow_nav_layout.setContentsMargins(8, 6, 8, 6)
        narrow_nav_layout.setSpacing(4)

        self.narrow_nav_downloader_btn = QPushButton("Downloader")
        self.narrow_nav_history_btn = QPushButton("History")
        self.narrow_nav_settings_btn = QPushButton("Settings")
        narrow_nav_group = QButtonGroup(self)
        narrow_nav_group.setExclusive(True)
        for btn, page in (
            (self.narrow_nav_downloader_btn, "downloader"),
            (self.narrow_nav_history_btn, "history"),
            (self.narrow_nav_settings_btn, "settings"),
        ):
            btn.setObjectName("narrowNavBtn")
            btn.setCheckable(True)
            btn.setMinimumWidth(0)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(lambda _c=False, p=page: self.show_page(p))
            narrow_nav_group.addButton(btn)
            narrow_nav_layout.addWidget(btn)
        self.narrow_nav_downloader_btn.setChecked(True)
        narrow_nav_layout.addStretch(1)

        self.narrow_ig_btn = QPushButton("")
        self.narrow_ig_btn.setObjectName("narrowNavBtn")
        self.narrow_ig_btn.setIcon(make_ui_icon("shield", "#A2A9B8", 15))
        self.narrow_ig_btn.setIconSize(QSize(15, 15))
        self.narrow_ig_btn.setFixedWidth(32)
        self.narrow_ig_btn.setToolTip("IG / FB Private Access")
        self.narrow_ig_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.narrow_ig_btn.clicked.connect(self.open_instagram_access)
        self.narrow_theme_btn = QPushButton("")
        self.narrow_theme_btn.setObjectName("narrowNavBtn")
        self.narrow_theme_btn.setIcon(make_ui_icon("moon", "#A2A9B8", 15))
        self.narrow_theme_btn.setIconSize(QSize(15, 15))
        self.narrow_theme_btn.setFixedWidth(32)
        self.narrow_theme_btn.setToolTip("Cycle theme (Auto / Light / Dark)")
        self.narrow_theme_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.narrow_theme_btn.clicked.connect(self._cycle_theme)
        narrow_nav_layout.addWidget(self.narrow_ig_btn)
        narrow_nav_layout.addWidget(self.narrow_theme_btn)
        self.narrow_nav_bar.hide()
        root_layout.addWidget(self.narrow_nav_bar)

        # Horizontal split shell: fixed 220px left sidebar rail + content host
        shell_row = QHBoxLayout()
        shell_row.setContentsMargins(0, 0, 0, 0)
        shell_row.setSpacing(0)

        self.sidebar_rail = QFrame()
        self.sidebar_rail.setObjectName("sidebarRail")
        self.sidebar_rail.setFixedWidth(220)
        sidebar_col = QVBoxLayout(self.sidebar_rail)
        sidebar_col.setContentsMargins(12, 16, 12, 12)
        sidebar_col.setSpacing(4)

        # Compact brand header row inside sidebar (pairs with native OS chrome)
        brand_row = QHBoxLayout()
        brand_row.setContentsMargins(8, 0, 8, 12)
        brand_row.setSpacing(8)
        self._brand_icon = QLabel()
        self._brand_icon.setFixedSize(22, 22)
        app_ico = load_app_icon()
        if not app_ico.isNull():
            self._brand_icon.setPixmap(app_ico.pixmap(22, 22))
        self._brand_name = QLabel(APP_NAME)
        self._brand_name.setObjectName("titleBarBrand")
        self._brand_name.setStyleSheet("font-size: 14.5px; font-weight: 800;")
        self._brand_ver = QLabel(f"v{APP_VERSION}")
        self._brand_ver.setObjectName("titleBarVersion")
        self._brand_ver.setFont(make_mono_font(9))
        brand_row.addWidget(self._brand_icon)
        brand_row.addWidget(self._brand_name)
        brand_row.addWidget(self._brand_ver)
        brand_row.addStretch(1)
        self.sidebar_incognito_pill = plain_label("Incognito", wrap=False, object_name="versionBadge")
        self.sidebar_incognito_pill.setToolTip("Incognito mode is on — downloads aren't saved to History")
        self.sidebar_incognito_pill.setVisible(get_incognito_mode())
        brand_row.addWidget(self.sidebar_incognito_pill)
        sidebar_col.addLayout(brand_row)

        ws_label = QLabel("WORKSPACE")
        ws_label.setObjectName("sidebarSectionLabel")
        ws_label.setContentsMargins(10, 0, 0, 6)
        sidebar_col.addWidget(ws_label)

        self.nav_downloader_btn = QPushButton("Downloader")
        self.nav_history_btn = QPushButton("History")
        self.nav_settings_btn = QPushButton("Settings")
        nav_group = QButtonGroup(self)
        nav_group.setExclusive(True)
        for btn, page in (
            (self.nav_downloader_btn, "downloader"),
            (self.nav_history_btn, "history"),
            (self.nav_settings_btn, "settings"),
        ):
            btn.setObjectName("sidebarNavBtn")
            btn.setCheckable(True)
            btn.setIconSize(QSize(16, 16))
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(lambda _c=False, p=page: self.show_page(p))
            nav_group.addButton(btn)
            sidebar_col.addWidget(btn)
        self.nav_downloader_btn.setChecked(True)

        # Unread / count badge overlay pill anchored on the right of History nav row
        hist_badge_lay = QHBoxLayout(self.nav_history_btn)
        hist_badge_lay.setContentsMargins(0, 0, 10, 0)
        hist_badge_lay.addStretch(1)
        self.sidebar_history_badge = QLabel("0")
        self.sidebar_history_badge.setObjectName("sidebarHistoryBadge")
        self.sidebar_history_badge.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.sidebar_history_badge.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.sidebar_history_badge.hide()
        hist_badge_lay.addWidget(self.sidebar_history_badge, 0, Qt.AlignmentFlag.AlignVCenter)

        # Compact inline transfer status card shown in sidebar during active download
        self.sidebar_transfer_card = QFrame()
        self.sidebar_transfer_card.setObjectName("sidebarTransferCard")
        st_col = QVBoxLayout(self.sidebar_transfer_card)
        st_col.setContentsMargins(10, 9, 10, 9)
        st_col.setSpacing(6)
        st_row = QHBoxLayout()
        st_row.setSpacing(6)
        st_lbl = QLabel("Transferring")
        st_lbl.setStyleSheet("font-size: 11px; font-weight: 600;")
        self.sidebar_transfer_pct = QLabel("0%")
        self.sidebar_transfer_pct.setFont(make_mono_font(9, QFont.Weight.Bold))
        st_row.addWidget(st_lbl, 1)
        st_row.addWidget(self.sidebar_transfer_pct)
        self.sidebar_transfer_bar = QProgressBar()
        self.sidebar_transfer_bar.setTextVisible(False)
        self.sidebar_transfer_bar.setFixedHeight(5)
        st_col.addLayout(st_row)
        st_col.addWidget(self.sidebar_transfer_bar)
        self.sidebar_transfer_card.hide()
        sidebar_col.addSpacing(8)
        sidebar_col.addWidget(self.sidebar_transfer_card)

        sidebar_col.addStretch(1)

        sidebar_div = QFrame()
        sidebar_div.setObjectName("divider")
        sidebar_div.setFrameShape(QFrame.Shape.HLine)
        sidebar_col.addWidget(sidebar_div)
        sidebar_col.addSpacing(6)

        self.sidebar_ig_btn = QPushButton("IG / FB Access")
        self.sidebar_ig_btn.setObjectName("sidebarFooterBtn")
        self.sidebar_ig_btn.setIconSize(QSize(15, 15))
        self.sidebar_ig_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.sidebar_ig_btn.clicked.connect(self.open_instagram_access)
        self.sidebar_updates_btn = QPushButton("Updates")
        self.sidebar_updates_btn.setObjectName("sidebarFooterBtn")
        self.sidebar_updates_btn.setIconSize(QSize(15, 15))
        self.sidebar_updates_btn.setProperty("updateAvailable", "false")
        self.sidebar_updates_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.sidebar_updates_btn.clicked.connect(self.open_updates_dialog)
        upd_dot_lay = QHBoxLayout(self.sidebar_updates_btn)
        upd_dot_lay.setContentsMargins(0, 0, 10, 0)
        upd_dot_lay.addStretch(1)
        self.sidebar_update_dot = QLabel()
        self.sidebar_update_dot.setObjectName("sidebarUpdateDot")
        self.sidebar_update_dot.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.sidebar_update_dot.hide()
        upd_dot_lay.addWidget(self.sidebar_update_dot, 0, Qt.AlignmentFlag.AlignVCenter)

        self.sidebar_theme_btn = QPushButton("Theme")
        self.sidebar_theme_btn.setObjectName("sidebarFooterBtn")
        self.sidebar_theme_btn.setIconSize(QSize(15, 15))
        self.sidebar_theme_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.sidebar_theme_btn.clicked.connect(self._cycle_theme)
        theme_val_lay = QHBoxLayout(self.sidebar_theme_btn)
        theme_val_lay.setContentsMargins(0, 0, 10, 0)
        theme_val_lay.addStretch(1)
        self.sidebar_theme_value = QLabel(THEME_LABELS[self.theme_mode])
        self.sidebar_theme_value.setObjectName("sidebarThemeValue")
        self.sidebar_theme_value.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        theme_val_lay.addWidget(self.sidebar_theme_value, 0, Qt.AlignmentFlag.AlignVCenter)
        for fb in (self.sidebar_ig_btn, self.sidebar_updates_btn, self.sidebar_theme_btn):
            sidebar_col.addWidget(fb)

        # Keep legacy header layout attributes referenced by responsive helpers safely wired
        self.header_widget = QWidget()
        self.header_outer_layout = QVBoxLayout(self.header_widget)
        self.header_outer_layout.setContentsMargins(0, 0, 0, 0)
        self.header_layout = QBoxLayout(QBoxLayout.Direction.LeftToRight)
        self.header_controls_container = QWidget()
        self.header_controls_layout = QBoxLayout(
            QBoxLayout.Direction.LeftToRight, self.header_controls_container
        )
        self.header_outer_layout.addWidget(self.app_update_banner)
        self.header_widget.hide()

        content_host = QWidget()
        content_host.setObjectName("contentHost")
        content_host_col = QVBoxLayout(content_host)
        content_host_col.setContentsMargins(0, 0, 0, 0)
        content_host_col.setSpacing(0)
        self.header_outer_layout.removeWidget(self.app_update_banner)
        banner_wrap = QWidget()
        banner_wrap_layout = QVBoxLayout(banner_wrap)
        banner_wrap_layout.setContentsMargins(20, 8, 20, 0)
        banner_wrap_layout.setSpacing(0)
        banner_wrap_layout.addWidget(self.app_update_banner)
        content_host_col.addWidget(banner_wrap)

        # Main stacked pages (Downloader, History, Settings)
        self.pages = QStackedWidget()
        content_host_col.addWidget(self.pages, 1)

        shell_row.addWidget(self.sidebar_rail)
        shell_row.addWidget(content_host, 1)
        root_layout.addLayout(shell_row, 1)

        # Back-compat header layout holder (unused visually)
        self.header_outer_layout.addLayout(self.header_layout)

        self.scroll_area = QScrollArea()
        self.scroll_area.setObjectName("mainScroll")
        self.scroll_area.setWidgetResizable(True)
        self.scroll_area.setFrameShape(QFrame.Shape.NoFrame)
        self.scroll_area.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )

        self.scroll_content = QWidget()
        self.scroll_content.setObjectName("scrollContent")
        self.content_layout = QVBoxLayout(self.scroll_content)
        self.content_layout.setContentsMargins(24, 16, 24, 24)
        self.content_layout.setSpacing(14)

        self.scroll_area.setWidget(self.scroll_content)
        self.pages.addWidget(self.scroll_area)

        # Floating clipboard detected banner (above Media link card)
        self.clipboard_pill = QFrame()
        self.clipboard_pill.setObjectName("clipboardPill")
        clip_pill_row = QHBoxLayout(self.clipboard_pill)
        clip_pill_row.setContentsMargins(14, 9, 10, 9)
        clip_pill_row.setSpacing(10)
        self.clipboard_platform_icon = QLabel()
        self.clipboard_platform_icon.setFixedSize(20, 20)
        self.clipboard_pill_label = plain_label("", wrap=False, object_name="formatTitle")
        self.clipboard_fetch_btn = QPushButton("Fetch Link")
        self.clipboard_fetch_btn.setObjectName("primaryBtn")
        self.clipboard_fetch_btn.setFixedHeight(32)
        self.clipboard_fetch_btn.setStyleSheet("padding: 4px 14px; font-size: 12px; border-radius: 9px;")
        self.clipboard_fetch_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.clipboard_fetch_btn.clicked.connect(self.accept_clipboard_suggestion)
        self.clipboard_dismiss_btn = QPushButton()
        self.clipboard_dismiss_btn.setObjectName("windowCtrlBtn")
        self.clipboard_dismiss_btn.setIcon(make_ui_icon("close", "#A2A9B8", 14))
        self.clipboard_dismiss_btn.setFixedSize(28, 28)
        self.clipboard_dismiss_btn.setToolTip("Dismiss")
        self.clipboard_dismiss_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.clipboard_dismiss_btn.clicked.connect(self.dismiss_clipboard_suggestion)
        clip_pill_row.addWidget(self.clipboard_platform_icon)
        clip_pill_row.addWidget(self.clipboard_pill_label, 1)
        clip_pill_row.addWidget(self.clipboard_fetch_btn)
        clip_pill_row.addWidget(self.clipboard_dismiss_btn)
        self.clipboard_pill.hide()
        self.content_layout.addWidget(self.clipboard_pill)

        # URL card
        self.url_card = QFrame()
        self.url_card.setObjectName("urlCard")
        self.url_card.setProperty("dropActive", "false")
        self.url_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        url_card_layout = QVBoxLayout(self.url_card)
        url_card_layout.setContentsMargins(18, 14, 18, 14)
        url_card_layout.setSpacing(10)

        url_header = QHBoxLayout()
        url_header.setSpacing(8)
        url_label = QLabel("Media link")
        url_label.setObjectName("sectionTitle")
        self.url_hint = QLabel("YouTube · Instagram · Facebook · X · Threads")
        self.url_hint.setObjectName("mutedText")
        url_header.addWidget(url_label)
        url_header.addStretch(1)
        url_header.addWidget(self.url_hint)
        url_card_layout.addLayout(url_header)

        self.url_inputs_layout = QGridLayout()
        self.url_inputs_layout.setHorizontalSpacing(8)
        self.url_inputs_layout.setVerticalSpacing(8)

        self.url_input = QLineEdit()
        self.url_input.setMinimumWidth(0)
        self.url_input.setFixedHeight(42)
        self.url_input.setPlaceholderText(
            "Paste or drop a URL or .txt batch file…"
        )
        self.url_input.setClearButtonEnabled(True)
        self.url_input.returnPressed.connect(self.fetch)
        self.url_input.textEdited.connect(self.on_url_edited)
        self._url_link_action = self.url_input.addAction(
            make_ui_icon("link", "#6E7687", 15),
            QLineEdit.ActionPosition.LeadingPosition,
        )

        self.paste_button = QPushButton("Paste && Fetch")
        self.paste_button.setObjectName("accentSoftBtn")
        self.paste_button.setFixedHeight(42)
        self.paste_button.setMinimumWidth(140)
        self.paste_button.setIconSize(QSize(15, 15))
        self.paste_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.paste_button.setToolTip(
            "Paste a link from the clipboard and fetch it automatically (Ctrl+Shift+V)"
        )
        self.paste_button.clicked.connect(self.paste_and_fetch)

        self.fetch_button = QPushButton("Fetch")
        self.fetch_button.setObjectName("primaryBtn")
        self.fetch_button.setFixedHeight(42)
        self.fetch_button.setMinimumWidth(112)
        self.fetch_button.setIconSize(QSize(15, 15))
        self.fetch_button.setLayoutDirection(Qt.LayoutDirection.RightToLeft)
        self.fetch_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.fetch_button.clicked.connect(self.fetch)

        self.fetch_busy_btn = QPushButton("Cancel")
        self.fetch_busy_btn.setObjectName("compactBtn")
        self.fetch_busy_btn.setMinimumWidth(112)
        self.fetch_busy_btn.setFixedHeight(42)
        self.fetch_busy_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.fetch_busy_btn.clicked.connect(self.cancel_download)
        fb_lay = QHBoxLayout(self.fetch_busy_btn)
        fb_lay.setContentsMargins(10, 0, 10, 0)
        self.fetch_spinner = SpinnerWidget(14, ACCENT_PRESETS[self.accent_mode]["hex"], self.fetch_busy_btn)
        fb_lay.addWidget(self.fetch_spinner, 0, Qt.AlignmentFlag.AlignVCenter)
        fb_lay.addStretch(1)
        self.fetch_busy_btn.hide()

        self._layout_url_inputs(narrow=False)
        url_card_layout.addLayout(self.url_inputs_layout)

        self.content_layout.addWidget(self.url_card)

        # Idle welcome / Quick launch + Drag-and-Drop Dropzone + Recent Downloads
        self.hero_card = QFrame()
        self.hero_card.setObjectName("heroCard")
        self.hero_card.setStyleSheet("QFrame#heroCard { background: transparent; border: none; }")
        self.hero_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        hero_outer = QVBoxLayout(self.hero_card)
        hero_outer.setContentsMargins(0, 0, 0, 0)
        hero_outer.setSpacing(14)
        hero_outer.setSizeConstraint(QVBoxLayout.SizeConstraint.SetMinimumSize)

        self.idle_top_grid = QGridLayout()
        self.idle_top_grid.setContentsMargins(0, 0, 0, 0)
        self.idle_top_grid.setHorizontalSpacing(14)
        self.idle_top_grid.setVerticalSpacing(14)

        self.quick_launch_card = QFrame()
        self.quick_launch_card.setObjectName("card")
        self.quick_launch_card.setMinimumHeight(168)
        self.quick_launch_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred)
        ql_layout = QVBoxLayout(self.quick_launch_card)
        ql_layout.setContentsMargins(18, 16, 18, 18)
        ql_layout.setSpacing(14)

        ql_header = QHBoxLayout()
        ql_title = QLabel("Quick launch")
        ql_title.setObjectName("cardHeading")
        ql_hint = plain_label("Open site to copy link", wrap=False, object_name="progressDetail")
        ql_header.addWidget(ql_title)
        ql_header.addStretch(1)
        ql_header.addWidget(ql_hint)
        ql_layout.addLayout(ql_header)

        self.platforms_grid = QGridLayout()
        self.platforms_grid.setSpacing(10)
        self.platform_tiles = []
        platforms = (
            ("YouTube", "https://www.youtube.com/"),
            ("Instagram", "https://www.instagram.com/"),
            ("Facebook", "https://www.facebook.com/"),
            ("X / Twitter", "https://x.com/"),
            ("Threads", "https://www.threads.net/"),
        )
        for platform, launch_url in platforms:
            label_text = platform.split(" /")[0]
            tile = QToolButton()
            tile.setObjectName("platformTile")
            tile.setText("")
            tile.setIcon(QIcon())
            tile.setAccessibleName(label_text)
            tile.setFixedHeight(88)
            tile.setMinimumWidth(0)
            tile.setMaximumWidth(112)
            tile.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
            tile.setCursor(Qt.CursorShape.PointingHandCursor)
            tile.setToolTip(f"Open {platform} in browser to copy a link")

            tile_layout = QVBoxLayout(tile)
            tile_layout.setContentsMargins(6, 8, 6, 8)
            tile_layout.setSpacing(7)
            tile_layout.addStretch(1)
            icon_lbl = QLabel()
            icon_lbl.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
            icon_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            icon_lbl.setStyleSheet("background: transparent; border: none;")
            icon_lbl.setPixmap(make_platform_pixmap(platform, 28))
            text_lbl = QLabel(label_text)
            text_lbl.setObjectName("platformTileLabel")
            text_lbl.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
            text_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            tile_layout.addWidget(icon_lbl, 0, Qt.AlignmentFlag.AlignHCenter)
            tile_layout.addWidget(text_lbl, 0, Qt.AlignmentFlag.AlignHCenter)
            tile_layout.addStretch(1)

            tile._platform_name = platform
            tile._tile_layout = tile_layout
            tile._icon_label = icon_lbl
            tile._text_label = text_lbl
            tile.clicked.connect(
                lambda _c=False, u=launch_url: QDesktopServices.openUrl(QUrl(u))
            )
            self.platform_tiles.append(tile)
        self._layout_platform_tiles(narrow=False)
        ql_layout.addLayout(self.platforms_grid)
        ql_layout.addStretch(1)

        self.drop_zone_card = QFrame()
        self.drop_zone_card.setObjectName("dropZone")
        self.drop_zone_card.setProperty("dropActive", "false")
        self.drop_zone_card.setMinimumHeight(168)
        self.drop_zone_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred)
        dz_layout = QVBoxLayout(self.drop_zone_card)
        dz_layout.setContentsMargins(18, 18, 18, 18)
        dz_layout.setSpacing(8)
        dz_layout.addStretch(1)
        self.drop_icon_box = QPushButton()
        self.drop_icon_box.setObjectName("dropIconBox")
        self.drop_icon_box.setFixedSize(40, 40)
        self.drop_icon_box.setIconSize(QSize(18, 18))
        self.drop_icon_box.setEnabled(False)
        dz_title = plain_label("Drop URL or .txt batch file", wrap=True, object_name="cardHeading")
        dz_title.setAlignment(Qt.AlignmentFlag.AlignCenter)
        dz_sub = plain_label(
            "Or press Ctrl+Shift+V to paste & fetch",
            wrap=True,
            object_name="mutedText",
        )
        dz_sub.setAlignment(Qt.AlignmentFlag.AlignCenter)
        dz_layout.addWidget(self.drop_icon_box, 0, Qt.AlignmentFlag.AlignHCenter)
        dz_layout.addWidget(dz_title)
        dz_layout.addWidget(dz_sub)
        dz_layout.addStretch(1)

        self.idle_top_grid.addWidget(self.quick_launch_card, 0, 0)
        self.idle_top_grid.addWidget(self.drop_zone_card, 0, 1)
        self.idle_top_grid.setColumnStretch(0, 14)
        self.idle_top_grid.setColumnStretch(1, 10)
        hero_outer.addLayout(self.idle_top_grid)

        self.recent_section = QFrame()
        self.recent_section.setObjectName("card")
        recent_layout = QVBoxLayout(self.recent_section)
        recent_layout.setContentsMargins(0, 0, 0, 0)
        recent_layout.setSpacing(0)
        recent_layout.setSizeConstraint(QVBoxLayout.SizeConstraint.SetMinimumSize)
        recent_hdr_wrap = QWidget()
        self.recent_hdr_grid = QGridLayout(recent_hdr_wrap)
        self.recent_hdr_grid.setContentsMargins(16, 11, 16, 11)
        self.recent_hdr_grid.setSpacing(8)
        self.recent_title = plain_label(
            "Recent downloads", wrap=False, object_name="cardHeading"
        )
        self.recent_title.setMinimumWidth(0)
        self.recent_all_btn = QPushButton("View all")
        self.recent_all_btn.setObjectName("accentLinkBtn")
        self.recent_all_btn.setMinimumWidth(0)
        self.recent_all_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.recent_all_btn.clicked.connect(lambda: self.show_page("history"))
        self._layout_recent_header(narrow=False)
        recent_layout.addWidget(recent_hdr_wrap)
        recent_div = QFrame()
        recent_div.setObjectName("divider")
        recent_div.setFrameShape(QFrame.Shape.HLine)
        recent_layout.addWidget(recent_div)
        self.recent_rows_layout = QVBoxLayout()
        self.recent_rows_layout.setContentsMargins(0, 0, 0, 0)
        self.recent_rows_layout.setSpacing(0)
        recent_layout.addLayout(self.recent_rows_layout)
        self.recent_section.hide()
        hero_outer.addWidget(self.recent_section)

        self.content_layout.addWidget(self.hero_card)

        self.skeleton_card = SkeletonFetchCard()
        self.skeleton_card.hide()
        self.content_layout.addWidget(self.skeleton_card)

        # Split workspace (2-col pinned-left + independently scrollable right at >= 860px; stacked below)
        self.split_workspace = QWidget()
        self.split_grid = QGridLayout(self.split_workspace)
        self.split_grid.setContentsMargins(0, 0, 0, 0)
        self.split_grid.setHorizontalSpacing(14)
        self.split_grid.setVerticalSpacing(12)

        self.left_preview_col = QWidget()
        self.left_preview_col.setMinimumWidth(0)
        self.left_preview_layout = QVBoxLayout(self.left_preview_col)
        self.left_preview_layout.setContentsMargins(0, 0, 0, 0)
        self.left_preview_layout.setSpacing(12)

        # Video / playlist card (unified preview + integrated Save to row)
        self.card = QFrame()
        self.card.setObjectName("mediaCard")
        self._card_outer = QVBoxLayout(self.card)
        self._card_outer.setContentsMargins(16, 16, 16, 14)
        self._card_outer.setSpacing(10)
        self.card_layout = QBoxLayout(QBoxLayout.Direction.LeftToRight)
        self.card_layout.setContentsMargins(0, 0, 0, 0)
        self.card_layout.setSpacing(12)

        self.thumb = QLabel()
        self.thumb.setFixedSize(192, 108)
        self.thumb.setAlignment(Qt.AlignmentFlag.AlignCenter)

        text_column = QVBoxLayout()
        text_column.setSpacing(4)

        self.type_badge = QLabel("VIDEO")
        self.type_badge.setObjectName("typeBadge")
        self.type_badge.setSizePolicy(
            QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed
        )

        self.title_label = plain_label(object_name="mediaTitle")
        self.title_label.setMinimumWidth(0)
        self.meta_label = plain_label(object_name="mediaMeta")
        self.meta_label.setMinimumWidth(0)

        text_column.addWidget(self.type_badge, 0, Qt.AlignmentFlag.AlignLeft)
        text_column.addWidget(self.title_label)
        text_column.addWidget(self.meta_label)
        text_column.addStretch(1)

        self.card_layout.addWidget(
            self.thumb, 0, Qt.AlignmentFlag.AlignTop | Qt.AlignmentFlag.AlignLeft
        )
        self.card_layout.addLayout(text_column, 1)
        self._card_outer.addLayout(self.card_layout)
        self.left_preview_layout.addWidget(self.card)

        # Right options card (pinned tabs header + scrollable body + pinned footer)
        self.right_options_card = QFrame()
        self.right_options_card.setObjectName("rightOptionsCard")
        right_card_col = QVBoxLayout(self.right_options_card)
        right_card_col.setContentsMargins(0, 0, 0, 0)
        right_card_col.setSpacing(0)

        self.kind_header_bar = QWidget()
        kind_hdr_layout = QVBoxLayout(self.kind_header_bar)
        kind_hdr_layout.setContentsMargins(16, 12, 16, 12)
        kind_hdr_layout.setSpacing(0)

        self.kind_segment_frame = QFrame()
        self.kind_segment_frame.setObjectName("segmentGroup")
        self.kind_grid = QGridLayout(self.kind_segment_frame)
        self.kind_grid.setContentsMargins(4, 4, 4, 4)
        self.kind_grid.setSpacing(4)
        self.video_radio = QRadioButton("Video (MP4)")
        self.audio_radio = QRadioButton("Audio")
        self.image_radio = QRadioButton("Image")
        for btn in (self.video_radio, self.audio_radio, self.image_radio):
            btn.setObjectName("pillRadio")
            btn.setIconSize(QSize(15, 15))
            btn.setSizePolicy(
                QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed
            )
            btn.setMinimumWidth(0)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            pill_font = btn.font()
            pill_font.setWeight(QFont.Weight.DemiBold)
            btn.setFont(pill_font)
        self.video_radio.setChecked(True)

        group = QButtonGroup(self)
        group.addButton(self.video_radio)
        group.addButton(self.audio_radio)
        group.addButton(self.image_radio)
        self.video_radio.toggled.connect(self.populate_quality)
        self.audio_radio.toggled.connect(self.populate_quality)
        self.image_radio.toggled.connect(self.populate_quality)

        self._layout_kind_row(narrow=False)
        kind_hdr_layout.addWidget(self.kind_segment_frame)
        right_card_col.addWidget(self.kind_header_bar)

        kind_divider = QFrame()
        kind_divider.setObjectName("divider")
        kind_divider.setFrameShape(QFrame.Shape.HLine)
        right_card_col.addWidget(kind_divider)

        self.options_scroll = QScrollArea()
        self.options_scroll.setObjectName("optionsScroll")
        self.options_scroll.setWidgetResizable(True)
        self.options_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.options_scroll.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )

        # Format, quality, and playlist-specific options pane inside options_scroll
        self.options = QFrame()
        self.options.setObjectName("optionsScrollBody")
        self.options_grid = QGridLayout(self.options)
        self.options_grid.setContentsMargins(16, 14, 16, 14)
        self.options_grid.setHorizontalSpacing(18)
        self.options_grid.setVerticalSpacing(14)
        self.options_grid.setSizeConstraint(QGridLayout.SizeConstraint.SetMinimumSize)

        self.format_section = QWidget()
        self.format_section.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum
        )
        format_section_layout = QVBoxLayout(self.format_section)
        format_section_layout.setContentsMargins(0, 0, 0, 0)
        format_section_layout.setSpacing(12)
        format_section_layout.setSizeConstraint(QVBoxLayout.SizeConstraint.SetMinimumSize)

        self.quality_label = QLabel("Video formats")
        self.quality_label.setObjectName("sectionTitle")
        self.format_count_label = plain_label(
            "", wrap=False, object_name="countBadge"
        )
        self.format_count_label.setSizePolicy(
            QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed
        )

        label_pair = QHBoxLayout()
        label_pair.setSpacing(8)
        label_pair.addWidget(self.quality_label)
        label_pair.addWidget(self.format_count_label)
        label_pair.addStretch(1)

        format_section_layout.addLayout(label_pair)

        self.format_list = QListWidget()
        self.format_list.setObjectName("formatList")
        self.format_list.setSizeAdjustPolicy(
            QAbstractScrollArea.SizeAdjustPolicy.AdjustIgnored
        )
        self.format_list.setMinimumWidth(0)
        self.format_list.setSelectionMode(
            QAbstractItemView.SelectionMode.SingleSelection
        )
        self.format_list.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.format_list.setVerticalScrollMode(
            QAbstractItemView.ScrollMode.ScrollPerPixel
        )
        self.format_list.setMinimumHeight(140)
        self._format_list_delegate = RoundedRowDelegate(
            self.format_list, top_radius=11.0, bottom_radius=11.0, selected_bg_key="accent_soft"
        )
        self.format_list.setItemDelegate(self._format_list_delegate)
        self.format_list.currentRowChanged.connect(self.on_format_row_changed)
        format_section_layout.addWidget(self.format_list)

        # Horizontal 4-pill bar shown for Image mode (synced to format_list)
        self.image_pills_widget = QWidget()
        image_pills_row = QHBoxLayout(self.image_pills_widget)
        image_pills_row.setContentsMargins(0, 0, 0, 0)
        image_pills_row.setSpacing(8)
        self._image_pill_group = QButtonGroup(self)
        self._image_pill_group.setExclusive(True)
        self._image_pill_buttons = {}
        for img_key, img_lbl in (("original", "Original"), ("png", "PNG"), ("jpg", "JPG"), ("webp", "WebP")):
            pb = QPushButton(img_lbl)
            pb.setObjectName("imageFormatPill")
            pb.setCheckable(True)
            pb.setFixedHeight(40)
            pb.setMinimumWidth(0)
            pb.setCursor(Qt.CursorShape.PointingHandCursor)
            pb.clicked.connect(lambda _c=False, k=img_key: self._on_image_pill_clicked(k))
            self._image_pill_group.addButton(pb)
            image_pills_row.addWidget(pb, 1)
            self._image_pill_buttons[img_key] = pb
        self.image_pills_widget.hide()
        format_section_layout.addWidget(self.image_pills_widget)
        self._image_pills_spacer = QWidget()
        self._image_pills_spacer.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Expanding)
        self._image_pills_spacer.hide()
        format_section_layout.addWidget(self._image_pills_spacer, 1)

        # Subtitle selector section (shown inside video quality picker, directly after formats)
        self.subtitle_section = QWidget()
        self.subtitle_section.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum
        )
        subtitle_layout = QVBoxLayout(self.subtitle_section)
        subtitle_layout.setContentsMargins(0, 4, 0, 0)
        subtitle_layout.setSpacing(8)
        subtitle_layout.setSizeConstraint(QVBoxLayout.SizeConstraint.SetMinimumSize)

        sub_divider = QFrame()
        sub_divider.setObjectName("divider")
        sub_divider.setFrameShape(QFrame.Shape.HLine)
        subtitle_layout.addWidget(sub_divider)

        sub_label_pair = QHBoxLayout()
        sub_label_pair.setSpacing(8)
        self.subtitle_label = QLabel("Subtitles")
        self.subtitle_label.setObjectName("sectionTitle")
        self.subtitle_count_label = plain_label(
            "", wrap=False, object_name="countBadge"
        )
        self.subtitle_count_label.setSizePolicy(
            QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed
        )
        sub_label_pair.addWidget(self.subtitle_label)
        sub_label_pair.addWidget(self.subtitle_count_label)
        sub_label_pair.addStretch(1)
        subtitle_layout.addLayout(sub_label_pair)

        # Download mode selector: Video Only / Video + Subtitles / Subtitles Only
        self.sub_mode_frame = QFrame()
        self.sub_mode_frame.setObjectName("segmentGroup")
        self.sub_mode_frame.setFixedHeight(38)
        self.sub_mode_grid = QGridLayout(self.sub_mode_frame)
        self.sub_mode_grid.setContentsMargins(3, 3, 3, 3)
        self.sub_mode_grid.setSpacing(2)
        self.sub_mode_buttons = {}
        sub_mode_group = QButtonGroup(self)
        sub_mode_group.setExclusive(True)
        for mode_key, mode_label in (
            (SUBTITLE_MODE_VIDEO_ONLY, "Video Only"),
            (SUBTITLE_MODE_VIDEO_WITH_SUBS, "Video + Subtitles"),
            (SUBTITLE_MODE_SUBTITLES_ONLY, "Subtitles Only"),
        ):
            btn = QPushButton(mode_label)
            btn.setObjectName("subSegmentBtn")
            btn.setCheckable(True)
            btn.setMinimumWidth(0)
            btn.setFixedHeight(30)
            btn.setChecked(mode_key == SUBTITLE_MODE_VIDEO_ONLY)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(
                lambda _checked=False, m=mode_key: self._set_subtitle_workflow_mode(m)
            )
            sub_mode_group.addButton(btn)
            self.sub_mode_buttons[mode_key] = btn
        subtitle_layout.addWidget(self.sub_mode_frame)

        self.subtitle_toggle_btn = QPushButton("No subtitles available")
        self.subtitle_toggle_btn.setObjectName("subtitleTrigger")
        self.subtitle_toggle_btn.setMinimumWidth(0)
        self.subtitle_toggle_btn.setProperty("selected", "false")
        self.subtitle_toggle_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.subtitle_toggle_btn.setAccessibleName("Subtitle tracks")
        self.subtitle_toggle_btn.clicked.connect(self._toggle_subtitle_drawer)
        subtitle_layout.addWidget(self.subtitle_toggle_btn)

        self.subtitle_drawer = QFrame()
        self.subtitle_drawer.setObjectName("subtitleDrawerCard")
        drawer_layout = QVBoxLayout(self.subtitle_drawer)
        drawer_layout.setContentsMargins(10, 10, 10, 10)
        drawer_layout.setSpacing(8)
        drawer_layout.setSizeConstraint(QVBoxLayout.SizeConstraint.SetMinimumSize)

        drawer_actions = QHBoxLayout()
        drawer_actions.setSpacing(6)
        self.subtitle_search_input = QLineEdit()
        self.subtitle_search_input.setMinimumWidth(0)
        self.subtitle_search_input.setPlaceholderText("Filter languages or codes…")
        self.subtitle_search_input.setClearButtonEnabled(True)
        self.subtitle_search_input.setAccessibleName("Filter subtitles")
        self.subtitle_search_input.textChanged.connect(self._filter_subtitle_list)
        self.subtitle_search_input.hide()
        drawer_actions.addWidget(self.subtitle_search_input, 1)
        drawer_actions.addStretch(1)

        self.sub_select_all_btn = QPushButton("All")
        self.sub_select_all_btn.setObjectName("accentSoftBtn")
        self.sub_select_all_btn.setFixedHeight(28)
        self.sub_select_all_btn.setSizePolicy(QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed)
        self.sub_select_all_btn.setStyleSheet("padding: 2px 12px; font-size: 11.5px; border-radius: 7px;")
        self.sub_select_all_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.sub_select_all_btn.clicked.connect(self._select_all_subtitles)
        drawer_actions.addWidget(self.sub_select_all_btn)

        self.sub_clear_btn = QPushButton("Clear")
        self.sub_clear_btn.setObjectName("compactBtn")
        self.sub_clear_btn.setFixedHeight(28)
        self.sub_clear_btn.setSizePolicy(QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed)
        self.sub_clear_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.sub_clear_btn.clicked.connect(self._clear_subtitles)
        drawer_actions.addWidget(self.sub_clear_btn)
        drawer_layout.addLayout(drawer_actions)

        self.subtitle_list = QListWidget()
        self.subtitle_list.setObjectName("subtitleList")
        self.subtitle_list.setSizeAdjustPolicy(
            QAbstractScrollArea.SizeAdjustPolicy.AdjustIgnored
        )
        self.subtitle_list.setMinimumWidth(0)
        self.subtitle_list.setSelectionMode(
            QAbstractItemView.SelectionMode.NoSelection
        )
        self.subtitle_list.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.subtitle_list.setVerticalScrollMode(
            QAbstractItemView.ScrollMode.ScrollPerPixel
        )
        self._subtitle_list_delegate = RoundedRowDelegate(
            self.subtitle_list, top_radius=9.0, bottom_radius=9.0, selected_bg_key="accent_soft"
        )
        self.subtitle_list.setItemDelegate(self._subtitle_list_delegate)
        self.subtitle_list.itemClicked.connect(self._on_subtitle_item_clicked)
        self.subtitle_list.itemActivated.connect(self._on_subtitle_item_clicked)
        drawer_layout.addWidget(self.subtitle_list)

        self.subtitle_drawer.hide()
        subtitle_layout.addWidget(self.subtitle_drawer)

        # Delivery selector tucked cleanly inside the bottom of subtitle_drawer (Video + Subtitles)
        self.subtitle_delivery_row = QWidget()
        self.sub_delivery_outer = QBoxLayout(QBoxLayout.Direction.LeftToRight, self.subtitle_delivery_row)
        self.sub_delivery_outer.setContentsMargins(0, 2, 0, 0)
        self.sub_delivery_outer.setSpacing(8)
        del_label = plain_label("Output", wrap=False, object_name="sectionHint")
        self.sub_delivery_outer.addWidget(del_label)
        self.sub_delivery_frame = QFrame()
        self.sub_delivery_frame.setObjectName("deliveryTrack")
        self.sub_delivery_frame.setFixedHeight(34)
        self.sub_delivery_grid = QGridLayout(self.sub_delivery_frame)
        self.sub_delivery_grid.setContentsMargins(3, 3, 3, 3)
        self.sub_delivery_grid.setSpacing(2)
        self.sub_delivery_buttons = {}
        del_group = QButtonGroup(self)
        del_group.setExclusive(True)
        for del_key, del_text in (
            (SUBTITLE_DELIVERY_SEPARATE, "Separate .srt"),
            (SUBTITLE_DELIVERY_EMBED, "Embed in MP4"),
            (SUBTITLE_DELIVERY_BOTH, "Both"),
        ):
            btn = QPushButton(del_text)
            btn.setObjectName("deliveryPill")
            btn.setCheckable(True)
            btn.setMinimumWidth(0)
            btn.setFixedHeight(26)
            btn.setChecked(del_key == SUBTITLE_DELIVERY_SEPARATE)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(
                lambda _checked=False, d=del_key: self._set_subtitle_delivery(d)
            )
            del_group.addButton(btn)
            self.sub_delivery_buttons[del_key] = btn
        self._layout_subtitle_controls(narrow=False)
        self.sub_delivery_outer.addWidget(self.sub_delivery_frame, 1)
        self.subtitle_delivery_row.hide()
        drawer_layout.addWidget(self.subtitle_delivery_row)

        self.subtitle_section.hide()
        format_section_layout.addWidget(self.subtitle_section)

        # Time-range clip selector wrapped inside a crisp QFrame#clipCard
        self.clip_section = QWidget()
        self.clip_section.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Maximum)
        clip_outer_layout = QVBoxLayout(self.clip_section)
        clip_outer_layout.setContentsMargins(0, 6, 0, 0)
        clip_outer_layout.setSpacing(0)

        clip_card = QFrame()
        clip_card.setObjectName("clipCard")
        clip_layout = QVBoxLayout(clip_card)
        clip_layout.setContentsMargins(14, 12, 14, 12)
        clip_layout.setSpacing(8)
        clip_outer_layout.addWidget(clip_card)

        self.clip_header_grid = QGridLayout()
        self.clip_header_grid.setContentsMargins(0, 0, 0, 0)
        self.clip_header_grid.setSpacing(8)
        self.clip_icon_lbl = QLabel()
        self.clip_icon_lbl.setFixedSize(16, 16)
        self.clip_icon_lbl.setPixmap(make_ui_icon("scissors", "#E11D48", 14).pixmap(14, 14))
        self.clip_title_label = plain_label(
            "Clip range (optional)", wrap=True, object_name="sectionTitle"
        )
        self.clip_title_label.setMinimumWidth(0)
        self.clip_summary_label = plain_label(
            "Full length", wrap=False, object_name="clipDurationBadge"
        )
        self.clip_summary_label.setMinimumWidth(0)
        self.clip_summary_label.setSizePolicy(
            QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed
        )
        clip_layout.addLayout(self.clip_header_grid)

        self.clip_slider = DualRangeSlider()
        self.clip_slider.rangeChanged.connect(self._on_clip_slider_changed)
        self.clip_slider.hide()
        clip_layout.addWidget(self.clip_slider)

        self.clip_presets_widget = QWidget()
        self.clip_presets_grid = QGridLayout(self.clip_presets_widget)
        self.clip_presets_grid.setContentsMargins(0, 0, 0, 0)
        self.clip_presets_grid.setSpacing(6)
        self.clip_first30_btn = QPushButton("First 30s")
        self.clip_first60_btn = QPushButton("First 1m")
        self.clip_last30_btn = QPushButton("Last 30s")
        for preset_btn in (self.clip_first30_btn, self.clip_first60_btn, self.clip_last30_btn):
            preset_btn.setObjectName("compactBtn")
            preset_btn.setFixedHeight(30)
            preset_btn.setMinimumWidth(0)
            preset_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.clip_first30_btn.clicked.connect(lambda: self._apply_clip_preset("first30"))
        self.clip_first60_btn.clicked.connect(lambda: self._apply_clip_preset("first60"))
        self.clip_last30_btn.clicked.connect(lambda: self._apply_clip_preset("last30"))
        self.clip_presets_widget.hide()

        self.clip_inputs_grid = QGridLayout()
        self.clip_inputs_grid.setContentsMargins(0, 0, 0, 0)
        self.clip_inputs_grid.setSpacing(6)

        self.clip_start_label = QLabel("Start")
        self.clip_start_label.setObjectName("fieldLabel")
        self.clip_start_input = QLineEdit()
        self.clip_start_input.setFixedSize(76, 30)
        self.clip_start_input.setFont(make_mono_font(9))
        self.clip_start_input.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.clip_start_input.setPlaceholderText("00:00")
        self.clip_start_input.setAccessibleName("Clip start time")
        self.clip_start_input.setToolTip("Optional start time (MM:SS or HH:MM:SS)")
        self.clip_start_input.textChanged.connect(self._update_clip_feedback)

        self.clip_arrow_label = plain_label("→", wrap=False, object_name="mutedText")

        self.clip_end_label = QLabel("End")
        self.clip_end_label.setObjectName("fieldLabel")
        self.clip_end_input = QLineEdit()
        self.clip_end_input.setFixedSize(76, 30)
        self.clip_end_input.setFont(make_mono_font(9))
        self.clip_end_input.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.clip_end_input.setPlaceholderText("01:30")
        self.clip_end_input.setAccessibleName("Clip end time")
        self.clip_end_input.setToolTip("Optional end time (MM:SS or HH:MM:SS)")
        self.clip_end_input.textChanged.connect(self._update_clip_feedback)

        self.clip_clear_btn = QPushButton("Reset")
        self.clip_clear_btn.setObjectName("compactBtn")
        self.clip_clear_btn.setFixedHeight(26)
        self.clip_clear_btn.setMinimumWidth(0)
        self.clip_clear_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.clip_clear_btn.setEnabled(False)
        self.clip_clear_btn.clicked.connect(self._clear_clip_range)

        self.clip_bottom_row = QBoxLayout(QBoxLayout.Direction.LeftToRight)
        self.clip_bottom_row.setContentsMargins(0, 0, 0, 0)
        self.clip_bottom_row.setSpacing(10)
        self.clip_bottom_row.addWidget(self.clip_presets_widget)
        self.clip_bottom_row.addStretch(1)
        self.clip_bottom_row.addLayout(self.clip_inputs_grid)

        self._layout_clip_controls(narrow=False)
        clip_layout.addLayout(self.clip_bottom_row)

        self.clip_error_label = plain_label("", wrap=True, object_name="statusText")
        self.clip_error_label.setProperty("statusLevel", "error")
        self.clip_error_label.hide()
        clip_layout.addWidget(self.clip_error_label)

        self.clip_section.hide()
        format_section_layout.addWidget(self.clip_section)

        # Separate Image format options section (shown alongside Video options for mixed posts)
        self.image_format_section = QWidget()
        image_format_layout = QVBoxLayout(self.image_format_section)
        image_format_layout.setContentsMargins(0, 4, 0, 0)
        image_format_layout.setSpacing(10)

        img_divider = QFrame()
        img_divider.setObjectName("divider")
        img_divider.setFrameShape(QFrame.Shape.HLine)
        image_format_layout.addWidget(img_divider)

        img_label_pair = QHBoxLayout()
        img_label_pair.setSpacing(8)
        self.image_quality_label = QLabel("Image quality")
        self.image_quality_label.setObjectName("sectionTitle")
        self.image_format_count_label = plain_label(
            "", wrap=False, object_name="countBadge"
        )
        self.image_format_count_label.setSizePolicy(
            QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Fixed
        )
        img_label_pair.addWidget(self.image_quality_label)
        img_label_pair.addWidget(self.image_format_count_label)
        img_label_pair.addStretch(1)
        image_format_layout.addLayout(img_label_pair)

        self.image_format_list = QListWidget()
        self.image_format_list.setObjectName("formatList")
        self.image_format_list.setSizeAdjustPolicy(
            QAbstractScrollArea.SizeAdjustPolicy.AdjustIgnored
        )
        self.image_format_list.setMinimumWidth(0)
        self.image_format_list.setSelectionMode(
            QAbstractItemView.SelectionMode.SingleSelection
        )
        self.image_format_list.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.image_format_list.setVerticalScrollMode(
            QAbstractItemView.ScrollMode.ScrollPerPixel
        )
        self.image_format_list.setMinimumHeight(120)
        self._image_format_list_delegate = RoundedRowDelegate(
            self.image_format_list, top_radius=11.0, bottom_radius=11.0, selected_bg_key="accent_soft"
        )
        self.image_format_list.setItemDelegate(self._image_format_list_delegate)
        self.image_format_list.currentRowChanged.connect(
            self.on_image_format_row_changed
        )
        image_format_layout.addWidget(self.image_format_list, 1)
        self.image_format_section.hide()
        format_section_layout.addWidget(self.image_format_section)

        # Playlist-only options
        self.playlist_options = QWidget()
        playlist_layout = QVBoxLayout(self.playlist_options)
        playlist_layout.setContentsMargins(0, 0, 0, 0)
        playlist_layout.setSpacing(12)

        self.playlist_divider = QFrame()
        self.playlist_divider.setObjectName("divider")
        self.playlist_divider.setFrameShape(QFrame.Shape.HLine)
        playlist_layout.addWidget(self.playlist_divider)

        self.playlist_header_grid = QGridLayout()
        self.playlist_header_grid.setContentsMargins(0, 0, 0, 0)
        self.playlist_header_grid.setSpacing(8)

        self.playlist_title_label = QLabel("Playlist items")
        self.playlist_title_label.setObjectName("sectionTitle")
        self.playlist_title_label.setMinimumWidth(0)

        self.selection_count_label = plain_label(
            wrap=False, object_name="countBadge"
        )
        self.selection_count_label.setMinimumWidth(0)

        self.select_all_button = QPushButton("Select all")
        self.select_all_button.setObjectName("compactBtn")
        self.select_all_button.setMinimumWidth(0)
        self.select_all_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.select_all_button.setToolTip(
            "Check all videos (or all shown videos when filtered)"
        )
        self.select_all_button.clicked.connect(self.select_all_videos)

        self.select_none_button = QPushButton("Clear")
        self.select_none_button.setObjectName("compactBtn")
        self.select_none_button.setMinimumWidth(0)
        self.select_none_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.select_none_button.setToolTip(
            "Uncheck all videos (or all shown videos when filtered)"
        )
        self.select_none_button.clicked.connect(self.select_no_videos)

        self.preview_button = QPushButton("Preview")
        self.preview_button.setObjectName("compactBtn")
        self.preview_button.setMinimumWidth(0)
        self.preview_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.preview_button.setToolTip(
            "Open larger visual preview to browse and select pictures"
        )
        self.preview_button.clicked.connect(self.open_preview_dialog)

        self._layout_playlist_header(narrow=False)
        playlist_layout.addLayout(self.playlist_header_grid)

        self.playlist_inputs_layout = QGridLayout()
        self.playlist_inputs_layout.setHorizontalSpacing(10)
        self.playlist_inputs_layout.setVerticalSpacing(8)

        self.range_field_label = QLabel("Range")
        self.range_field_label.setObjectName("fieldLabel")
        self.range_input = QLineEdit()
        self.range_input.setMinimumWidth(0)
        self.range_input.setClearButtonEnabled(True)
        self.range_input.textEdited.connect(self.on_range_edited)
        self.range_input.editingFinished.connect(self._save_current_playlist_selection)

        self.filter_field_label = QLabel("Filter")
        self.filter_field_label.setObjectName("fieldLabel")
        self.search_input = QLineEdit()
        self.search_input.setMinimumWidth(0)
        self.search_input.setPlaceholderText("Filter videos by title…")
        self.search_input.setClearButtonEnabled(True)
        self.search_input.textChanged.connect(self.on_search_changed)

        self._layout_playlist_inputs(narrow=False)
        playlist_layout.addLayout(self.playlist_inputs_layout)

        self.playlist_list = QListWidget()
        self.playlist_list.setSizeAdjustPolicy(
            QAbstractScrollArea.SizeAdjustPolicy.AdjustIgnored
        )
        self.playlist_list.setMinimumWidth(0)
        self.playlist_list.setIconSize(QSize(78, 52))
        self.playlist_list.setMinimumHeight(210)
        self.playlist_list.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding
        )
        self.playlist_list.itemChanged.connect(self.on_checklist_item_changed)
        self.playlist_list.currentItemChanged.connect(
            self.on_playlist_item_preview
        )
        self.playlist_list.itemDoubleClicked.connect(
            lambda _item: self.open_preview_dialog()
        )
        playlist_layout.addWidget(self.playlist_list, 1)

        subfolder_row = QHBoxLayout()
        subfolder_row.setSpacing(10)
        subfolder_label = QLabel("Subfolder")
        subfolder_label.setObjectName("fieldLabel")
        self.subfolder_input = QLineEdit()
        self.subfolder_input.setMinimumWidth(0)
        self.subfolder_input.setClearButtonEnabled(True)
        subfolder_row.addWidget(subfolder_label)
        subfolder_row.addWidget(self.subfolder_input, 1)
        playlist_layout.addLayout(subfolder_row)

        self._layout_options_sections(wide=False)
        self.options_scroll.setWidget(self.options)
        right_card_col.addWidget(self.options_scroll, 1)

        self.folder_bar = QFrame()
        self.folder_bar.setObjectName("folderInlineRow")
        self.folder_bar.setStyleSheet("QFrame#folderInlineRow { background: transparent; border: none; }")
        folder_row = QHBoxLayout(self.folder_bar)
        folder_row.setContentsMargins(0, 8, 0, 0)
        folder_row.setSpacing(10)

        self.folder_label = ElidedLabel(
            str(get_download_dir()), object_name="mutedText"
        )
        self.folder_button = QPushButton("Change")
        self.folder_button.setObjectName("accentLinkBtn")
        self.folder_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.folder_button.clicked.connect(self.choose_folder)

        folder_row.addWidget(self.folder_label, 1)
        folder_row.addWidget(self.folder_button)
        self._card_folder_div = QFrame()
        self._card_folder_div.setObjectName("divider")
        self._card_folder_div.setFrameShape(QFrame.Shape.HLine)
        self._card_outer.addWidget(self._card_folder_div)
        self._card_outer.addWidget(self.folder_bar)

        # Pinned action buttons footer inside right options card
        action_divider = QFrame()
        action_divider.setObjectName("divider")
        action_divider.setFrameShape(QFrame.Shape.HLine)
        right_card_col.addWidget(action_divider)

        self.action_footer_bar = QWidget()
        action_footer_layout = QVBoxLayout(self.action_footer_bar)
        action_footer_layout.setContentsMargins(16, 12, 16, 12)
        action_footer_layout.setSpacing(0)

        self.action_buttons_grid = QGridLayout()
        self.action_buttons_grid.setContentsMargins(0, 0, 0, 0)
        self.action_buttons_grid.setSpacing(10)

        self.download_button = QPushButton("Download")
        self.download_button.setObjectName("primaryBtn")
        self.download_button.setMinimumWidth(0)
        self.download_button.setFixedHeight(46)
        self.download_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.download_button.clicked.connect(self.start_download)

        self.cancel_button = QPushButton("Cancel download")
        self.cancel_button.setObjectName("softDangerBtn")
        self.cancel_button.setMinimumWidth(0)
        self.cancel_button.setFixedHeight(36)
        self.cancel_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.cancel_button.clicked.connect(self.cancel_download)
        self.cancel_button.hide()

        self.open_button = QPushButton("Open folder")
        self.open_button.setMinimumWidth(0)
        self.open_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.open_button.clicked.connect(self.open_folder)

        self.failures_button = QPushButton("View failed")
        self.failures_button.setMinimumWidth(0)
        self.failures_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.failures_button.clicked.connect(self.show_failures)

        self._layout_action_buttons(narrow=False)
        action_footer_layout.addLayout(self.action_buttons_grid)
        right_card_col.addWidget(self.action_footer_bar)

        self.progress_box = QFrame()
        self.progress_box.setObjectName("card")
        progress_layout = QVBoxLayout(self.progress_box)
        progress_layout.setContentsMargins(16, 14, 16, 14)
        progress_layout.setSpacing(8)

        prog_hdr = QHBoxLayout()
        prog_hdr.setSpacing(8)
        self.progress_title_lbl = QLabel("Downloading…")
        self.progress_title_lbl.setObjectName("cardHeading")
        self.progress_pct_lbl = QLabel("")
        self.progress_pct_lbl.setFont(make_mono_font(9, QFont.Weight.Bold))
        self.progress_pct_lbl.setObjectName("clipDurationBadge")
        prog_hdr.addWidget(self.progress_title_lbl, 1)
        prog_hdr.addWidget(self.progress_pct_lbl)
        progress_layout.addLayout(prog_hdr)

        self.item_label = ElidedLabel("", elide_mode=Qt.TextElideMode.ElideRight)
        self.item_label.setStyleSheet("font-weight: 700;")
        self.progress_bar = QProgressBar()
        self.progress_bar.setTextVisible(False)
        self.progress_bar.setFixedHeight(8)
        self.progress_label = plain_label(object_name="progressDetail")
        self.progress_label.setMinimumWidth(0)

        progress_layout.addWidget(self.item_label)
        progress_layout.addWidget(self.progress_bar)
        progress_layout.addWidget(self.progress_label)
        progress_layout.addSpacing(2)
        progress_layout.addWidget(self.cancel_button)
        self.left_preview_layout.addWidget(self.progress_box)

        # Status banner (inside left preview column)
        self.status_banner = QFrame()
        self.status_banner.setObjectName("statusBanner")
        self.status_banner.setProperty("statusLevel", "info")
        self.status_row_layout = QBoxLayout(QBoxLayout.Direction.LeftToRight, self.status_banner)
        self.status_row_layout.setContentsMargins(14, 10, 14, 10)
        self.status_row_layout.setSpacing(12)

        self.status_label = plain_label(object_name="statusText")
        self.status_label.setMinimumWidth(0)
        self.status_label.setProperty("statusLevel", "info")

        self.diagnostics_button = QPushButton("Copy diagnostics")
        self.diagnostics_button.setObjectName("compactBtn")
        self.diagnostics_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.diagnostics_button.setToolTip(
            "Copy technical details to share when reporting a problem"
        )
        self.diagnostics_button.clicked.connect(self.copy_diagnostics)
        self.diagnostics_button.hide()

        self.status_row_layout.addWidget(self.status_label, 1)
        self.status_row_layout.addWidget(
            self.diagnostics_button, 0, Qt.AlignmentFlag.AlignVCenter
        )
        self.status_banner.hide()
        self.left_preview_layout.addWidget(self.status_banner)
        self.left_preview_layout.addStretch(1)

        self._split_2col = False
        self.split_grid.addWidget(self.left_preview_col, 0, 0)
        self.split_grid.addWidget(self.right_options_card, 1, 0)
        self.split_grid.setColumnStretch(0, 1)
        self.content_layout.addWidget(self.split_workspace, 0)
        self._content_bottom_spacer_idx = self.content_layout.count()
        self.content_layout.addStretch(1)

        # History page (stretches full window width and height)
        self._build_history_page()
        self.pages.addWidget(self.history_scroll)

        # Settings page (Appearance, Defaults, Accounts, Updates, Diagnostics, About)
        self._build_settings_page()
        self.pages.addWidget(self.settings_scroll)

    def _build_settings_page(self):
        self.settings_page = QWidget()
        self.settings_page.setObjectName("scrollContent")
        self.settings_layout = QVBoxLayout(self.settings_page)
        self.settings_layout.setContentsMargins(24, 16, 24, 24)
        self.settings_layout.setSpacing(14)

        def _setting_text(text, obj_name="fieldLabel"):
            lbl = plain_label(text, wrap=True, object_name=obj_name)
            lbl.setMinimumWidth(0)
            return lbl

        # Centered responsive container — fills 100% below 1080px, never crushed by stretches!
        self.settings_container = QWidget()
        self.settings_container.setMinimumWidth(0)
        self.settings_container.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Preferred
        )
        container_col = QVBoxLayout(self.settings_container)
        container_col.setContentsMargins(0, 0, 0, 0)
        container_col.setSpacing(14)

        # Page header
        hdr_col = QVBoxLayout()
        hdr_col.setSpacing(2)
        s_title = plain_label("Settings", wrap=False, object_name="pageTitle")
        s_sub = plain_label(
            "Configure defaults, appearance, shortcuts, and diagnostics.",
            wrap=True,
            object_name="mutedText",
        )
        hdr_col.addWidget(s_title)
        hdr_col.addWidget(s_sub)
        container_col.addLayout(hdr_col)

        # 2-column balanced grid (1.4fr / 1fr on wide, stacked below 680px)
        self.settings_main_grid = QGridLayout()
        self.settings_main_grid.setContentsMargins(0, 0, 0, 0)
        self.settings_main_grid.setHorizontalSpacing(14)
        self.settings_main_grid.setVerticalSpacing(14)

        # Left Card: Downloads & Defaults
        self.settings_dl_card = QFrame()
        self.settings_dl_card.setObjectName("card")
        dl_col = QVBoxLayout(self.settings_dl_card)
        dl_col.setContentsMargins(18, 16, 18, 16)
        dl_col.setSpacing(12)

        dl_title = _setting_text("Downloads & Defaults", "cardHeading")
        dl_col.addWidget(dl_title)

        self.settings_folder_grid = QGridLayout()
        self.settings_folder_grid.setHorizontalSpacing(8)
        self.settings_folder_grid.setVerticalSpacing(6)
        self.settings_folder_lbl = _setting_text("Save folder")
        self.settings_folder_label = ElidedLabel(
            str(get_download_dir()), object_name="mutedText"
        )
        self.settings_open_btn = QPushButton("Open")
        self.settings_open_btn.setObjectName("compactBtn")
        self.settings_open_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.settings_open_btn.clicked.connect(
            lambda: QDesktopServices.openUrl(QUrl.fromLocalFile(str(get_download_dir())))
        )
        self.settings_folder_btn = QPushButton("Change…")
        self.settings_folder_btn.setObjectName("compactBtn")
        self.settings_folder_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.settings_folder_btn.clicked.connect(self.choose_folder)
        self.settings_folder_btns_row = QWidget()
        folder_btns_layout = QHBoxLayout(self.settings_folder_btns_row)
        folder_btns_layout.setContentsMargins(0, 0, 0, 0)
        folder_btns_layout.setSpacing(6)
        folder_btns_layout.addWidget(self.settings_open_btn)
        folder_btns_layout.addWidget(self.settings_folder_btn)
        dl_col.addLayout(self.settings_folder_grid)

        divider_dl = QFrame()
        divider_dl.setObjectName("divider")
        divider_dl.setFrameShape(QFrame.Shape.HLine)
        dl_col.addWidget(divider_dl)

        prefs = load_settings()
        self.settings_vq_lbl = _setting_text("Default video quality")
        self.default_video_combo = ThemedComboBox(max_width=None)
        for q in PLAYLIST_QUALITIES:
            self.default_video_combo.addItem(f"{q}p", q)
        saved_vq = prefs.get("video_quality")
        if saved_vq in PLAYLIST_QUALITIES:
            self.default_video_combo.setCurrentIndex(PLAYLIST_QUALITIES.index(saved_vq))
        self.default_video_combo.currentIndexChanged.connect(
            lambda idx: remember_setting("video_quality", self.default_video_combo.itemData(idx))
        )

        self.settings_ab_lbl = _setting_text("Default audio format")
        self.default_audio_combo = ThemedComboBox(max_width=None)
        for choice in AUDIO_CHOICES:
            self.default_audio_combo.addItem(audio_label(choice), choice)
        saved_ab = prefs.get("audio_bitrate")
        if saved_ab in AUDIO_CHOICES:
            self.default_audio_combo.setCurrentIndex(AUDIO_CHOICES.index(saved_ab))
        self.default_audio_combo.currentIndexChanged.connect(
            lambda idx: remember_setting("audio_bitrate", self.default_audio_combo.itemData(idx))
        )

        self.settings_pc_lbl = _setting_text("Playlist downloads")
        self.playlist_concurrency_combo = ThemedComboBox(max_width=None)
        for count, text in (
            (1, "1 at a time (safest)"),
            (2, "2 in parallel"),
            (3, "3 in parallel"),
            (4, "4 in parallel"),
        ):
            self.playlist_concurrency_combo.addItem(text, count)
        self.playlist_concurrency_combo.setToolTip(
            "How many playlist items to download simultaneously (higher values can trigger site rate limits)"
        )
        saved_pc = get_playlist_concurrency()
        pc_idx = self.playlist_concurrency_combo.findData(saved_pc)
        self.playlist_concurrency_combo.setCurrentIndex(max(0, pc_idx))
        self.playlist_concurrency_combo.currentIndexChanged.connect(
            lambda idx: save_playlist_concurrency(self.playlist_concurrency_combo.itemData(idx))
        )

        self.settings_fc_lbl = _setting_text("Fragment streams")
        self.fragment_concurrency_combo = ThemedComboBox(max_width=None)
        for count, text in (
            (1, "1 stream"),
            (2, "2 streams"),
            (4, "4 streams (balanced)"),
            (6, "6 streams"),
            (8, "8 streams (fastest)"),
        ):
            self.fragment_concurrency_combo.addItem(text, count)
        self.fragment_concurrency_combo.setToolTip(
            "Parallel HTTP connections used for segmented DASH/HLS video and audio streams"
        )
        saved_fc = get_fragment_concurrency()
        fc_idx = self.fragment_concurrency_combo.findData(saved_fc)
        self.fragment_concurrency_combo.setCurrentIndex(max(0, fc_idx))
        self.fragment_concurrency_combo.currentIndexChanged.connect(
            lambda idx: save_fragment_concurrency(self.fragment_concurrency_combo.itemData(idx))
        )

        self._themed_combos = (
            self.default_video_combo,
            self.default_audio_combo,
            self.playlist_concurrency_combo,
            self.fragment_concurrency_combo,
        )

        self.settings_defaults_grid = QGridLayout()
        self.settings_defaults_grid.setHorizontalSpacing(12)
        self.settings_defaults_grid.setVerticalSpacing(6)
        dl_col.addLayout(self.settings_defaults_grid)

        divider_prefs = QFrame()
        divider_prefs.setObjectName("divider")
        divider_prefs.setFrameShape(QFrame.Shape.HLine)
        dl_col.addWidget(divider_prefs)

        prefs_heading = _setting_text("Preferences & privacy", "cardHeading")
        dl_col.addWidget(prefs_heading)

        self.settings_rl_lbl = _setting_text("Speed limit")
        self.rate_limit_combo = ThemedComboBox(max_width=None)
        for mbps in RATE_LIMIT_CHOICES:
            self.rate_limit_combo.addItem(rate_limit_label(mbps), mbps)
        self.rate_limit_combo.setToolTip(
            "Limit maximum download speed so large transfers don't saturate your network"
        )
        rl_idx = self.rate_limit_combo.findData(get_rate_limit_mbps())
        self.rate_limit_combo.setCurrentIndex(max(0, rl_idx))
        self.rate_limit_combo.currentIndexChanged.connect(
            lambda idx: save_rate_limit_mbps(self.rate_limit_combo.itemData(idx))
        )

        self.settings_sb_lbl = _setting_text("SponsorBlock")
        self.sponsorblock_combo = ThemedComboBox(max_width=None)
        for mode in SPONSORBLOCK_MODES:
            self.sponsorblock_combo.addItem(sponsorblock_label(mode), mode)
        self.sponsorblock_combo.setToolTip(
            "Opt-in (YouTube only): queries sponsor.ajay.app to mark sponsor/self-promo/interaction markers or cut them out"
        )
        sb_idx = self.sponsorblock_combo.findData(get_sponsorblock_mode())
        self.sponsorblock_combo.setCurrentIndex(max(0, sb_idx))
        self.sponsorblock_combo.currentIndexChanged.connect(
            lambda idx: save_sponsorblock_mode(self.sponsorblock_combo.itemData(idx))
        )

        self._themed_combos = (
            *self._themed_combos,
            self.rate_limit_combo,
            self.sponsorblock_combo,
        )

        self.settings_adv_grid = QGridLayout()
        self.settings_adv_grid.setHorizontalSpacing(12)
        self.settings_adv_grid.setVerticalSpacing(6)
        dl_col.addLayout(self.settings_adv_grid)

        def _make_toggle(text, tooltip, initial, setter):
            cb = QCheckBox(text)
            cb.setChecked(bool(initial))
            cb.setToolTip(tooltip)
            cb.setCursor(Qt.CursorShape.PointingHandCursor)
            cb.toggled.connect(setter)
            return cb

        self.incognito_checkbox = _make_toggle(
            "Incognito mode",
            "Don't record download history or remember playlist selections",
            get_incognito_mode(),
            self._on_incognito_toggled,
        )
        self.embed_chapters_checkbox = _make_toggle(
            "Embed chapters",
            "Embed native media chapters into downloaded video/audio when available (works offline, any site)",
            get_embed_chapters(),
            save_embed_chapters,
        )
        self.crop_artwork_checkbox = _make_toggle(
            "Crop audio artwork (1:1)",
            "Center-crop embedded audio thumbnails into square album art",
            get_crop_audio_artwork(),
            save_crop_audio_artwork,
        )
        self.force_ipv4_checkbox = _make_toggle(
            "Force IPv4",
            "Route yt-dlp connections over IPv4 (helps on broken IPv6 networks)",
            get_force_ipv4(),
            save_force_ipv4,
        )
        self.restrict_names_checkbox = _make_toggle(
            "ASCII-safe filenames",
            "Replace spaces and non-ASCII characters for USB/older device compatibility",
            get_restrict_filenames(),
            save_restrict_filenames,
        )
        self.subfolders_checkbox = _make_toggle(
            "Organize subfolders",
            "Save into Videos/, Audio/, Images/, and Subtitles/ subfolders",
            get_organize_subfolders(),
            save_organize_subfolders,
        )
        self.settings_toggles_grid = QGridLayout()
        self.settings_toggles_grid.setHorizontalSpacing(12)
        self.settings_toggles_grid.setVerticalSpacing(6)
        dl_col.addLayout(self.settings_toggles_grid)
        dl_col.addStretch(1)

        # Right Column: Appearance Card + Keyboard Shortcuts Card
        self.settings_right_col = QWidget()
        right_col_layout = QVBoxLayout(self.settings_right_col)
        right_col_layout.setContentsMargins(0, 0, 0, 0)
        right_col_layout.setSpacing(14)

        app_card = QFrame()
        app_card.setObjectName("card")
        app_col = QVBoxLayout(app_card)
        app_col.setContentsMargins(18, 16, 18, 16)
        app_col.setSpacing(12)
        app_title = _setting_text("Appearance", "cardHeading")
        app_col.addWidget(app_title)

        self.settings_theme_row = QBoxLayout(QBoxLayout.Direction.LeftToRight)
        self.settings_theme_row.setSpacing(10)
        theme_lbl = _setting_text("Theme")
        theme_frame = QFrame()
        theme_frame.setObjectName("segmentGroup")
        theme_layout = QHBoxLayout(theme_frame)
        theme_layout.setContentsMargins(3, 3, 3, 3)
        theme_layout.setSpacing(2)

        self.theme_buttons = {}
        theme_group = QButtonGroup(self)
        theme_group.setExclusive(True)
        for mode in THEME_MODES:
            btn = QPushButton(THEME_LABELS[mode])
            btn.setObjectName("segmentBtn")
            btn.setCheckable(True)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setToolTip(f"Use {THEME_LABELS[mode].lower()} appearance")
            btn.clicked.connect(
                lambda checked=False, m=mode: self.set_theme_mode(m)
            )
            theme_group.addButton(btn)
            theme_layout.addWidget(btn)
            self.theme_buttons[mode] = btn

        self.settings_theme_row.addWidget(theme_lbl)
        self.settings_theme_row.addWidget(theme_frame, 0, Qt.AlignmentFlag.AlignLeft)
        self.settings_theme_row.addStretch(1)
        app_col.addLayout(self.settings_theme_row)

        # Accent color swatches (7 presets, default Red #E11D48)
        accent_hdr = QHBoxLayout()
        accent_lbl = _setting_text("Accent color")
        self.accent_active_label = plain_label(
            ACCENT_PRESETS[self.accent_mode]["label"],
            wrap=False,
            object_name="mutedText",
        )
        accent_hdr.addWidget(accent_lbl)
        accent_hdr.addStretch(1)
        accent_hdr.addWidget(self.accent_active_label)
        app_col.addLayout(accent_hdr)

        accent_row = QHBoxLayout()
        accent_row.setContentsMargins(0, 2, 0, 2)
        accent_row.setSpacing(8)
        self.accent_buttons = {}
        accent_group = QButtonGroup(self)
        accent_group.setExclusive(True)
        for key in ACCENT_MODES:
            preset = ACCENT_PRESETS[key]
            swatch = AccentSwatchButton(key, preset["hex"], preset["label"])
            swatch.setChecked(key == self.accent_mode)
            swatch.clicked.connect(lambda _c=False, a=key: self.set_accent_mode(a))
            accent_group.addButton(swatch)
            accent_row.addWidget(swatch)
            self.accent_buttons[key] = swatch
        accent_row.addStretch(1)
        app_col.addLayout(accent_row)

        divider_app = QFrame()
        divider_app.setObjectName("divider")
        divider_app.setFrameShape(QFrame.Shape.HLine)
        app_col.addWidget(divider_app)

        daily_row = QHBoxLayout()
        daily_row.setContentsMargins(0, 0, 0, 0)
        daily_row.setSpacing(8)
        self.settings_daily_check = QCheckBox("")
        self.settings_daily_check.setAccessibleName(
            "Check automatically once a day for Zardit and yt-dlp updates"
        )
        self.settings_daily_check.setChecked(
            updater.auto_check_enabled() and app_updater.auto_check_enabled()
        )
        self.settings_daily_check.toggled.connect(self._on_settings_daily_toggled)
        self.settings_daily_label = ClickableLabel(
            "Check daily for Zardit & yt-dlp updates"
        )
        self.settings_daily_label.setTextFormat(Qt.TextFormat.PlainText)
        self.settings_daily_label.setWordWrap(True)
        self.settings_daily_label.setSizePolicy(
            QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Minimum
        )
        self.settings_daily_label.setMinimumWidth(0)
        self.settings_daily_label.setCursor(Qt.CursorShape.PointingHandCursor)
        self.settings_daily_label.clicked.connect(self.settings_daily_check.toggle)
        daily_row.addWidget(self.settings_daily_check, 0, Qt.AlignmentFlag.AlignTop)
        daily_row.addWidget(self.settings_daily_label, 1)
        app_col.addLayout(daily_row)
        right_col_layout.addWidget(app_card)

        # Keyboard Shortcuts card
        kbd_card = QFrame()
        kbd_card.setObjectName("card")
        kbd_col = QVBoxLayout(kbd_card)
        kbd_col.setContentsMargins(18, 14, 18, 14)
        kbd_col.setSpacing(8)
        kbd_col.addWidget(_setting_text("Keyboard Shortcuts", "cardHeading"))
        for desc, shortcut in (
            ("Focus URL input", "Ctrl+L"),
            ("Paste & fetch link", "Ctrl+Shift+V"),
            ("Switch workspace tabs", "Ctrl+1/2/3"),
            ("Close drawer / cancel", "Esc"),
        ):
            sc_row = QHBoxLayout()
            sc_row.setSpacing(8)
            sc_lbl = plain_label(desc, wrap=False, object_name="mutedText")
            sc_badge = QLabel(shortcut)
            sc_badge.setObjectName("kbdBadge")
            sc_badge.setFont(make_mono_font(9, QFont.Weight.DemiBold))
            sc_row.addWidget(sc_lbl, 1)
            sc_row.addWidget(sc_badge)
            kbd_col.addLayout(sc_row)
        right_col_layout.addWidget(kbd_card)

        container_col.addLayout(self.settings_main_grid)

        # Bottom Utility Row: 4 equal cards (1x4 wide, 2x2 narrow)
        sys_card = QFrame()
        sys_card.setObjectName("card")
        sys_col = QVBoxLayout(sys_card)
        sys_col.setContentsMargins(18, 16, 18, 16)
        sys_col.setSpacing(12)
        sys_title = _setting_text("Accounts, Updates & Diagnostics", "cardHeading")
        sys_col.addWidget(sys_title)

        self.settings_actions_grid = QGridLayout()
        self.settings_actions_grid.setHorizontalSpacing(10)
        self.settings_actions_grid.setVerticalSpacing(10)
        self.ig_button = UtilityCardButton("IG / FB Access\nNone (public only)")
        self.ig_button.setObjectName("utilityCard")
        self.ig_button.setIcon(make_ui_icon("shield", "#E11D48", 16))
        self.ig_button.setIconSize(QSize(16, 16))
        self.ig_button.setToolTip(
            "Configure private Instagram & Facebook browser cookies or extract offline from page source"
        )
        self.ig_button.clicked.connect(self.open_instagram_access)
        self.refresh_ig_button()

        self.update_button = UtilityCardButton(f"Updates\nv{APP_VERSION} · yt-dlp PyPI")
        self.update_button.setObjectName("utilityCard")
        self.update_button.setIcon(make_ui_icon("refresh", "#E11D48", 16))
        self.update_button.setIconSize(QSize(16, 16))
        self.update_button.setProperty("updateAvailable", "false")
        self.update_button.setToolTip(
            "Check for Zardit app and yt-dlp engine updates"
        )
        self.update_button.clicked.connect(self.open_updates_dialog)

        self.settings_logs_btn = UtilityCardButton("Open Logs\nzardit.log (redacted)")
        self.settings_logs_btn.setObjectName("utilityCard")
        self.settings_logs_btn.setIcon(make_ui_icon("file", "#A2A9B8", 16))
        self.settings_logs_btn.setIconSize(QSize(16, 16))
        self.settings_logs_btn.clicked.connect(
            lambda: QDesktopServices.openUrl(QUrl.fromLocalFile(str(LOG_FILE.parent)))
        )

        self.about_button = UtilityCardButton("About Zardit\nGPL-3.0 · Diagnostics")
        self.about_button.setObjectName("utilityCard")
        self.about_button.setIcon(make_ui_icon("info", "#A2A9B8", 16))
        self.about_button.setIconSize(QSize(16, 16))
        self.about_button.setToolTip(f"Version and {APP_LICENSE} license")
        self.about_button.clicked.connect(self.show_about)

        for w in (self.ig_button, self.update_button, self.settings_logs_btn, self.about_button):
            w.setFixedHeight(64)
            w.setMinimumWidth(0)
            w.setSizePolicy(QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed)
        sys_col.addLayout(self.settings_actions_grid)
        container_col.addWidget(sys_card)

        self.settings_layout.addWidget(self.settings_container)
        self.settings_layout.addStretch(1)

        self._layout_settings_page(narrow=False)

        self.settings_scroll = QScrollArea()
        self.settings_scroll.setObjectName("mainScroll")
        self.settings_scroll.setWidgetResizable(True)
        self.settings_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.settings_scroll.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.settings_scroll.setWidget(self.settings_page)

    def _on_settings_daily_toggled(self, checked):
        updater.set_auto_check(checked)
        app_updater.set_auto_check(checked)

    def _setup_shortcuts(self):
        QShortcut(QKeySequence("Ctrl+L"), self, self._focus_url_input)
        QShortcut(QKeySequence("Ctrl+Shift+V"), self, self.paste_and_fetch)
        QShortcut(QKeySequence("Ctrl+1"), self, lambda: self.show_page("downloader"))
        QShortcut(QKeySequence("Ctrl+2"), self, lambda: self.show_page("history"))
        QShortcut(QKeySequence("Ctrl+3"), self, lambda: self.show_page("settings"))
        QShortcut(QKeySequence(Qt.Key.Key_Escape), self, self._handle_escape_shortcut)

    def _focus_url_input(self):
        self.show_page("downloader")
        self.url_input.setFocus()
        self.url_input.selectAll()

    def _handle_escape_shortcut(self):
        if self._subtitle_drawer_open:
            self._set_subtitle_drawer_open(False)
        elif self.state == "downloading":
            self.cancel_download()
        elif self.clipboard_pill.isVisible():
            self.dismiss_clipboard_suggestion()

    def _extract_dropped_url(self, mime_data):
        if mime_data is None:
            return None
        if mime_data.hasUrls():
            for qurl in mime_data.urls():
                if qurl.isLocalFile():
                    local_path = Path(qurl.toLocalFile())
                    if local_path.is_file() and local_path.suffix.lower() == ".txt":
                        try:
                            text = local_path.read_text(encoding="utf-8", errors="ignore")
                            extracted = extract_media_url(text)
                            if extracted:
                                return extracted
                        except OSError:
                            pass
                else:
                    candidate = extract_media_url(qurl.toString())
                    if candidate:
                        return candidate
        if mime_data.hasText():
            return extract_media_url(mime_data.text())
        return None

    def _set_drop_highlight(self, active):
        flag = "true" if active else "false"
        for widget in (self.url_card, getattr(self, "drop_zone_card", None)):
            if widget is not None and widget.property("dropActive") != flag:
                widget.setProperty("dropActive", flag)
                repolish(widget)

    def dragEnterEvent(self, event):
        if self._extract_dropped_url(event.mimeData()):
            self._set_drop_highlight(True)
            event.acceptProposedAction()
            return
        super().dragEnterEvent(event)

    def dragLeaveEvent(self, event):
        self._set_drop_highlight(False)
        super().dragLeaveEvent(event)

    def dropEvent(self, event):
        self._set_drop_highlight(False)
        extracted = self._extract_dropped_url(event.mimeData())
        if extracted:
            self.show_page("downloader")
            self.url_input.setText(extracted)
            self.on_url_edited()
            self.show_status("Link dropped. Click Fetch when ready.", "info")
            event.acceptProposedAction()
            return
        super().dropEvent(event)

    def changeEvent(self, event):
        if event is not None and event.type() == QEvent.Type.WindowActivate:
            self._check_clipboard_suggestion()
        super().changeEvent(event)

    def _check_clipboard_suggestion(self):
        if self.state in ("fetching", "downloading"):
            return
        app = QApplication.instance()
        if app is None:
            return
        clip_text = app.clipboard().text().strip()
        detected = detect_known_platform_url(clip_text)
        if not detected:
            return
        url, platform = detected
        if url == self.url_input.text().strip() or url == self._dismissed_clipboard_url:
            return
        self._suggested_clipboard_url = url
        self.clipboard_pill_label.setText(f"{platform} link detected: {url}")
        if hasattr(self, "clipboard_platform_icon"):
            self.clipboard_platform_icon.setPixmap(make_platform_icon(platform).pixmap(20, 20))
        self.clipboard_pill.show()

    def accept_clipboard_suggestion(self):
        url = self._suggested_clipboard_url
        if not url:
            return
        self.clipboard_pill.hide()
        self._suggested_clipboard_url = ""
        self.url_input.setText(url)
        self.on_url_edited()
        self.fetch()

    def dismiss_clipboard_suggestion(self):
        if self._suggested_clipboard_url:
            self._dismissed_clipboard_url = self._suggested_clipboard_url
        self._suggested_clipboard_url = ""
        self.clipboard_pill.hide()

    def _build_history_page(self):
        self.history_page = QWidget()
        self.history_page.setObjectName("scrollContent")
        self.history_page_layout = QVBoxLayout(self.history_page)
        self.history_page_layout.setContentsMargins(24, 10, 24, 24)
        self.history_page_layout.setSpacing(10)

        # History header (clean title/subtitle + Clear All directly on page bg)
        self.history_toolbar = QFrame()
        self.history_toolbar.setObjectName("historyHeader")
        self.history_toolbar.setStyleSheet("QFrame#historyHeader { background: transparent; border: none; }")
        toolbar_layout = QVBoxLayout(self.history_toolbar)
        toolbar_layout.setContentsMargins(0, 4, 0, 8)
        toolbar_layout.setSpacing(12)

        self.history_top_grid = QGridLayout()
        self.history_top_grid.setContentsMargins(0, 0, 0, 0)
        self.history_top_grid.setHorizontalSpacing(10)
        self.history_top_grid.setVerticalSpacing(6)

        self.history_title_label = plain_label(
            "Download History", wrap=True, object_name="heroTitle"
        )
        self.history_title_label.setMinimumWidth(0)
        self.history_count_label = plain_label(
            "0 items", wrap=False, object_name="countBadge"
        )
        self.history_count_label.setMinimumWidth(0)
        self.history_count_label.setSizePolicy(
            QSizePolicy.Policy.Minimum, QSizePolicy.Policy.Fixed
        )
        self.clear_history_button = QPushButton("Clear All")
        self.clear_history_button.setObjectName("dangerBtn")
        self.clear_history_button.setMinimumWidth(0)
        self.clear_history_button.setCursor(Qt.CursorShape.PointingHandCursor)
        self.clear_history_button.setToolTip(
            "Clear all entries from history (optionally delete files)"
        )
        self.clear_history_button.clicked.connect(self.clear_all_history)

        toolbar_layout.addLayout(self.history_top_grid)

        self.history_filter_layout = QBoxLayout(QBoxLayout.Direction.LeftToRight)
        self.history_filter_layout.setSpacing(10)

        self.history_search = QLineEdit()
        self.history_search.setMinimumWidth(0)
        self.history_search.setPlaceholderText(
            "Search title, creator, platform, or format…"
        )
        self.history_search.setClearButtonEnabled(True)
        self._history_search_action = self.history_search.addAction(
            make_ui_icon("search", "#6E7687", 14),
            QLineEdit.ActionPosition.LeadingPosition,
        )
        self.history_search.textChanged.connect(self.refresh_history)

        self.history_filter_frame = QFrame()
        self.history_filter_frame.setObjectName("segmentGroup")
        self.history_filter_grid = QGridLayout(self.history_filter_frame)
        self.history_filter_grid.setContentsMargins(3, 3, 3, 3)
        self.history_filter_grid.setSpacing(2)

        self.history_filter_buttons = {}
        filter_group = QButtonGroup(self)
        filter_group.setExclusive(True)

        for key, label in (
            ("all", "All"),
            ("video", "Video"),
            ("audio", "Audio"),
            ("image", "Image"),
            ("subtitles", "Subs"),
        ):
            btn = QPushButton(label)
            btn.setObjectName("subSegmentBtn")
            btn.setCheckable(True)
            btn.setMinimumWidth(0)
            btn.setChecked(key == "all")
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.clicked.connect(
                lambda _checked=False, k=key: self.set_history_filter(k)
            )
            filter_group.addButton(btn)
            self.history_filter_buttons[key] = btn

        self.history_filter_layout.addWidget(self.history_search, 1)
        self.history_filter_layout.addWidget(self.history_filter_frame)
        toolbar_layout.addLayout(self.history_filter_layout)
        self.history_page_layout.addWidget(self.history_toolbar)

        # History table card (column header + list with hairline dividers)
        self.history_table_card = QFrame()
        self.history_table_card.setObjectName("historyTableCard")
        history_table_col = QVBoxLayout(self.history_table_card)
        history_table_col.setContentsMargins(0, 0, 0, 0)
        history_table_col.setSpacing(0)

        self.history_table_header = QFrame()
        self.history_table_header.setObjectName("historyTableHeader")
        hdr_row = QHBoxLayout(self.history_table_header)
        hdr_row.setContentsMargins(16, 9, 16, 9)
        hdr_row.setSpacing(12)
        self._history_hdr_row = hdr_row
        h_media = QLabel("MEDIA")
        h_media.setObjectName("sidebarSectionLabel")
        self._hist_hdr_size = QLabel("SIZE")
        self._hist_hdr_size.setObjectName("sidebarSectionLabel")
        self._hist_hdr_size.setFixedWidth(76)
        self._hist_hdr_size.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter)
        self._hist_hdr_saved = QLabel("SAVED")
        self._hist_hdr_saved.setObjectName("sidebarSectionLabel")
        self._hist_hdr_saved.setFixedWidth(118)
        self._hist_hdr_saved.setAlignment(Qt.AlignmentFlag.AlignLeft | Qt.AlignmentFlag.AlignVCenter)
        self._hist_hdr_actions = QLabel("ACTIONS")
        self._hist_hdr_actions.setObjectName("sidebarSectionLabel")
        self._hist_hdr_actions.setFixedWidth(184)
        self._hist_hdr_actions.setAlignment(Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter)
        hdr_row.addWidget(h_media, 1)
        hdr_row.addWidget(self._hist_hdr_size)
        hdr_row.addWidget(self._hist_hdr_saved)
        hdr_row.addWidget(self._hist_hdr_actions)
        history_table_col.addWidget(self.history_table_header)

        # History list (single outer QScrollArea handles vertical scrolling without nested scrollbars)
        self.history_list = QListWidget()
        self.history_list.setObjectName("historyList")
        self.history_list.setSizeAdjustPolicy(
            QAbstractScrollArea.SizeAdjustPolicy.AdjustIgnored
        )
        self.history_list.setSelectionMode(
            QAbstractItemView.SelectionMode.SingleSelection
        )
        self.history_list.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.history_list.setVerticalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.history_list.setSizePolicy(
            QSizePolicy.Policy.Ignored, QSizePolicy.Policy.Fixed
        )
        self.history_list.setVerticalScrollMode(
            QAbstractItemView.ScrollMode.ScrollPerPixel
        )
        self._history_list_delegate = RoundedRowDelegate(
            self.history_list, top_radius=0.0, bottom_radius=15.0, selected_bg_key="surface_alt"
        )
        self.history_list.setItemDelegate(self._history_list_delegate)
        self._rounded_row_delegates = (
            self._format_list_delegate,
            self._image_format_list_delegate,
            self._subtitle_list_delegate,
            self._history_list_delegate,
        )
        self.history_list.setToolTip("Click an item to play it")
        self.history_list.itemClicked.connect(self.on_history_item_activated)
        self.history_list.itemActivated.connect(self.on_history_item_activated)
        history_table_col.addWidget(self.history_list)
        self.history_page_layout.addWidget(self.history_table_card)

        # Empty history card
        self.history_empty_card = QFrame()
        self.history_empty_card.setObjectName("heroCard")
        empty_layout = QVBoxLayout(self.history_empty_card)
        empty_layout.setContentsMargins(24, 28, 24, 28)
        empty_layout.setSpacing(10)

        self.history_empty_title = QLabel("No downloads yet")
        self.history_empty_title.setObjectName("heroTitle")
        self.history_empty_body = QLabel(
            "Videos, audio tracks, and images you download will appear here so you can "
            "play or manage them anytime."
        )
        self.history_empty_body.setObjectName("heroBody")
        self.history_empty_body.setWordWrap(True)

        go_btn = QPushButton("Go to Downloader")
        go_btn.setObjectName("accentSoftBtn")
        go_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        go_btn.clicked.connect(lambda: self.show_page("downloader"))

        empty_layout.addWidget(self.history_empty_title)
        empty_layout.addWidget(self.history_empty_body)
        empty_layout.addWidget(go_btn, 0, Qt.AlignmentFlag.AlignLeft)
        self.history_page_layout.addWidget(self.history_empty_card)
        self.history_page_layout.addStretch(0)

        # Scroll the page itself, like the Downloader page does. Without this a
        # short window forces the toolbar and the empty-history card under their
        # minimum height, so the search row and the "No downloads yet" text got
        # clipped halfway through and the button was cut off.
        self.history_scroll = QScrollArea()
        self.history_scroll.setObjectName("mainScroll")
        self.history_scroll.setWidgetResizable(True)
        self.history_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.history_scroll.setHorizontalScrollBarPolicy(
            Qt.ScrollBarPolicy.ScrollBarAlwaysOff
        )
        self.history_scroll.setWidget(self.history_page)
        self._layout_history_toolbar(narrow=False)

    @staticmethod
    def _clear_grid_layout(grid):
        while grid.count():
            grid.takeAt(0)
        for col in range(grid.columnCount()):
            grid.setColumnStretch(col, 0)

    @staticmethod
    def _invalidate_layout_tree(root_widget):
        """Recursively clear cached size hints across nested layouts after breakpoint changes."""

        if root_widget is None:
            return
        nested = list(root_widget.findChildren(QLayout))
        for lay in nested:
            lay.invalidate()
        top_lay = root_widget.layout()
        if top_lay is not None:
            top_lay.invalidate()
        for lay in reversed(nested):
            lay.activate()
        if top_lay is not None:
            top_lay.activate()
        for child in root_widget.findChildren(QWidget):
            child.updateGeometry()
        root_widget.updateGeometry()

    def _layout_recent_header(self, narrow):
        self._clear_grid_layout(self.recent_hdr_grid)
        if narrow:
            self.recent_hdr_grid.addWidget(self.recent_title, 0, 0)
            self.recent_hdr_grid.addWidget(
                self.recent_all_btn, 1, 0, Qt.AlignmentFlag.AlignLeft
            )
            self.recent_hdr_grid.setColumnStretch(0, 1)
        else:
            self.recent_hdr_grid.addWidget(self.recent_title, 0, 0)
            self.recent_hdr_grid.setColumnStretch(1, 1)
            self.recent_hdr_grid.addWidget(self.recent_all_btn, 0, 2)
        self.recent_hdr_grid.invalidate()
        self.hero_card.updateGeometry()

    def _layout_kind_row(self, narrow):
        self._clear_grid_layout(self.kind_grid)
        if narrow:
            self.kind_grid.addWidget(self.video_radio, 0, 0, 1, 2)
            self.kind_grid.addWidget(self.audio_radio, 1, 0)
            self.kind_grid.addWidget(self.image_radio, 1, 1)
            self.kind_grid.setColumnStretch(0, 1)
            self.kind_grid.setColumnStretch(1, 1)
            self.kind_grid.setColumnStretch(2, 0)
        else:
            self.kind_grid.addWidget(self.video_radio, 0, 0)
            self.kind_grid.addWidget(self.audio_radio, 0, 1)
            self.kind_grid.addWidget(self.image_radio, 0, 2)
            self.kind_grid.setColumnStretch(0, 0)
            self.kind_grid.setColumnStretch(1, 0)
            self.kind_grid.setColumnStretch(2, 0)
            self.kind_grid.setColumnStretch(3, 1)
        self.kind_grid.invalidate()
        self.kind_header_bar.updateGeometry()

    def _layout_clip_controls(self, narrow):
        self._clear_grid_layout(self.clip_header_grid)
        self.clip_header_grid.addWidget(self.clip_icon_lbl, 0, 0)
        self.clip_header_grid.addWidget(self.clip_title_label, 0, 1)
        self.clip_header_grid.setColumnStretch(2, 1)
        self.clip_header_grid.addWidget(self.clip_summary_label, 0, 3)
        self.clip_header_grid.addWidget(self.clip_clear_btn, 0, 4)
        self.clip_header_grid.invalidate()

        self._clear_grid_layout(self.clip_presets_grid)
        presets = (self.clip_first30_btn, self.clip_first60_btn, self.clip_last30_btn)
        if narrow:
            for col, btn in enumerate(presets):
                self.clip_presets_grid.addWidget(btn, 0, col)
                self.clip_presets_grid.setColumnStretch(col, 1)
        else:
            for col, btn in enumerate(presets):
                self.clip_presets_grid.addWidget(btn, 0, col)
                self.clip_presets_grid.setColumnStretch(col, 0)

        self._clear_grid_layout(self.clip_inputs_grid)
        self.clip_start_label.hide()
        self.clip_end_label.hide()
        self.clip_inputs_grid.addWidget(self.clip_start_input, 0, 0)
        self.clip_inputs_grid.addWidget(self.clip_arrow_label, 0, 1)
        self.clip_inputs_grid.addWidget(self.clip_end_input, 0, 2)
        self.clip_bottom_row.setDirection(
            QBoxLayout.Direction.TopToBottom if narrow else QBoxLayout.Direction.LeftToRight
        )
        self.clip_presets_grid.invalidate()
        self.clip_presets_widget.updateGeometry()
        self.clip_inputs_grid.invalidate()
        if self.clip_section.layout() is not None:
            self.clip_section.layout().invalidate()
            self.clip_section.layout().activate()
        self.clip_section.updateGeometry()

    def _layout_subtitle_controls(self, narrow):
        self._clear_grid_layout(self.sub_mode_grid)
        mode_btns = [
            self.sub_mode_buttons[SUBTITLE_MODE_VIDEO_ONLY],
            self.sub_mode_buttons[SUBTITLE_MODE_VIDEO_WITH_SUBS],
            self.sub_mode_buttons[SUBTITLE_MODE_SUBTITLES_ONLY],
        ]
        if narrow:
            self.sub_mode_frame.setMinimumHeight(0)
            self.sub_mode_frame.setMaximumHeight(16777215)
            for row, btn in enumerate(mode_btns):
                self.sub_mode_grid.addWidget(btn, row, 0)
            self.sub_mode_grid.setColumnStretch(0, 1)
        else:
            s = self._ui_scale
            self.sub_mode_frame.setFixedHeight(38 if s <= 1.01 else (42 if s < 1.2 else 46))
            for col, btn in enumerate(mode_btns):
                self.sub_mode_grid.addWidget(btn, 0, col)
                self.sub_mode_grid.setColumnStretch(col, 1)

        self.sub_delivery_outer.setDirection(
            QBoxLayout.Direction.TopToBottom if narrow else QBoxLayout.Direction.LeftToRight
        )
        self._clear_grid_layout(self.sub_delivery_grid)
        del_btns = [
            self.sub_delivery_buttons[SUBTITLE_DELIVERY_SEPARATE],
            self.sub_delivery_buttons[SUBTITLE_DELIVERY_EMBED],
            self.sub_delivery_buttons[SUBTITLE_DELIVERY_BOTH],
        ]
        if narrow:
            self.sub_delivery_frame.setMinimumHeight(0)
            self.sub_delivery_frame.setMaximumHeight(16777215)
            for row, btn in enumerate(del_btns):
                self.sub_delivery_grid.addWidget(btn, row, 0)
            self.sub_delivery_grid.setColumnStretch(0, 1)
        else:
            self.sub_delivery_frame.setFixedHeight(34)
            for col, btn in enumerate(del_btns):
                self.sub_delivery_grid.addWidget(btn, 0, col)
                self.sub_delivery_grid.setColumnStretch(col, 1)

        self.sub_mode_grid.invalidate()
        self.sub_delivery_grid.invalidate()
        self.sub_delivery_outer.invalidate()
        self.subtitle_section.updateGeometry()

    def _layout_playlist_header(self, narrow):
        self._clear_grid_layout(self.playlist_header_grid)
        if narrow:
            self.playlist_header_grid.addWidget(self.playlist_title_label, 0, 0)
            self.playlist_header_grid.addWidget(
                self.selection_count_label, 0, 1, Qt.AlignmentFlag.AlignLeft
            )
            self.playlist_header_grid.addWidget(self.preview_button, 1, 0)
            self.playlist_header_grid.addWidget(self.select_all_button, 1, 1)
            self.playlist_header_grid.addWidget(self.select_none_button, 2, 0)
            self.playlist_header_grid.setColumnStretch(2, 1)
        else:
            self.playlist_header_grid.addWidget(self.playlist_title_label, 0, 0)
            self.playlist_header_grid.addWidget(self.selection_count_label, 0, 1)
            self.playlist_header_grid.setColumnStretch(2, 1)
            self.playlist_header_grid.addWidget(self.preview_button, 0, 3)
            self.playlist_header_grid.addWidget(self.select_all_button, 0, 4)
            self.playlist_header_grid.addWidget(self.select_none_button, 0, 5)
        self.playlist_header_grid.invalidate()
        self.playlist_options.updateGeometry()

    def _layout_action_buttons(self, narrow):
        self._clear_grid_layout(self.action_buttons_grid)
        for col in range(4):
            self.action_buttons_grid.setColumnStretch(col, 0)
        # Cancel lives inside left progress_box; right footer holds Download + Open/Failures
        btns = (self.download_button, self.open_button, self.failures_button)
        visible_btns = [b for b in btns if not b.isHidden()]
        if not visible_btns:
            visible_btns = [self.download_button]
        if narrow and len(visible_btns) > 1:
            for idx, btn in enumerate(visible_btns):
                self.action_buttons_grid.addWidget(btn, idx // 2, idx % 2)
            self.action_buttons_grid.setColumnStretch(0, 1)
            self.action_buttons_grid.setColumnStretch(1, 1)
        else:
            for col, btn in enumerate(visible_btns):
                self.action_buttons_grid.addWidget(btn, 0, col)
                self.action_buttons_grid.setColumnStretch(col, 2 if btn is self.download_button else 1)
        self.action_buttons_grid.invalidate()

    def _layout_history_toolbar(self, narrow):
        self._clear_grid_layout(self.history_top_grid)
        if narrow:
            self.history_top_grid.addWidget(self.history_title_label, 0, 0)
            self.history_top_grid.setColumnStretch(1, 1)
            self.history_top_grid.addWidget(self.clear_history_button, 0, 2)
            self.history_top_grid.addWidget(
                self.history_count_label, 1, 0, 1, 3, Qt.AlignmentFlag.AlignLeft
            )
        else:
            self.history_top_grid.addWidget(self.history_title_label, 0, 0)
            self.history_top_grid.addWidget(self.history_count_label, 0, 1)
            self.history_top_grid.setColumnStretch(2, 1)
            self.history_top_grid.addWidget(self.clear_history_button, 0, 3)

        self._clear_grid_layout(self.history_filter_grid)
        filter_keys = ("all", "video", "audio", "image", "subtitles")
        if narrow:
            # 6-column symmetric grid (3 x 2-span on row 0, 2 x 3-span on row 1) so
            # segmentGroup fills evenly with no dangling empty corner at narrow widths.
            self.history_filter_grid.addWidget(self.history_filter_buttons["all"], 0, 0, 1, 2)
            self.history_filter_grid.addWidget(self.history_filter_buttons["video"], 0, 2, 1, 2)
            self.history_filter_grid.addWidget(self.history_filter_buttons["audio"], 0, 4, 1, 2)
            self.history_filter_grid.addWidget(self.history_filter_buttons["image"], 1, 0, 1, 3)
            self.history_filter_grid.addWidget(self.history_filter_buttons["subtitles"], 1, 3, 1, 3)
            for col in range(6):
                self.history_filter_grid.setColumnStretch(col, 1)
        else:
            for col, key in enumerate(filter_keys):
                self.history_filter_grid.addWidget(self.history_filter_buttons[key], 0, col)
                self.history_filter_grid.setColumnStretch(col, 1)

        self.history_top_grid.invalidate()
        self.history_filter_grid.invalidate()
        self.history_filter_layout.invalidate()
        self.history_filter_frame.updateGeometry()
        if self.history_toolbar.layout() is not None:
            self.history_toolbar.layout().invalidate()
            self.history_toolbar.layout().activate()
        self.history_toolbar.updateGeometry()
        self.history_page_layout.invalidate()
        self.history_page_layout.activate()
        self.history_page.updateGeometry()

    def _sync_history_list_layout(self):
        """Synchronize History row widget widths, wrapping heights, and outer list height."""

        count = self.history_list.count()
        history_narrow = self.width() < MEDIUM_BREAKPOINT
        if hasattr(self, "history_table_header"):
            self.history_table_header.setVisible(not history_narrow and count > 0)
        if count <= 0:
            self.history_list.setFixedHeight(0)
            return
        margins = self.history_page_layout.contentsMargins()
        side_sum = margins.left() + margins.right()
        scroll_w = self.history_scroll.viewport().width()
        expected_list_w = max(
            240,
            (scroll_w if scroll_w > 120 else self.width()) - side_sum - 12,
        )
        viewport_w = self.history_list.viewport().width()
        if viewport_w <= 120 or abs(viewport_w - expected_list_w) > 24:
            viewport_w = expected_list_w
        row_w = max(220, viewport_w - 4)
        total_h = 0
        for idx in range(count):
            item = self.history_list.item(idx)
            row_widget = self.history_list.itemWidget(item)
            if isinstance(row_widget, HistoryRowWidget):
                row_widget.set_narrow(history_narrow)
                row_widget.setMaximumWidth(row_w)
                row_widget.resize(row_w, row_widget.sizeHint().height())
                row_h = row_widget.height_for_width(row_w) + 6
            else:
                row_h = 68
            item.setSizeHint(QSize(row_w, row_h))
            total_h += row_h + 2
        frame_pad = self.history_list.frameWidth() * 2 + 12
        self.history_list.setFixedHeight(max(76, total_h + frame_pad))
        if hasattr(self, "history_table_card"):
            self.history_table_card.updateGeometry()
        if hasattr(self, "history_page_layout"):
            self.history_page_layout.invalidate()
            self.history_page_layout.activate()
        if hasattr(self, "history_page"):
            self.history_page.updateGeometry()

    def _layout_options_sections(self, wide):
        """Keep Format and Playlist cleanly ordered inside the right options pane."""

        while self.options_grid.count():
            self.options_grid.takeAt(0)

        split = wide and self.mode == "playlist" and not self._split_2col
        self.playlist_divider.setVisible(not split)

        if split:
            self.options_grid.addWidget(self.format_section, 0, 0)
            self.options_grid.addWidget(self.playlist_options, 0, 1)
            self.options_grid.setColumnStretch(0, 2)
            self.options_grid.setColumnStretch(1, 3)
            self.options_grid.setRowStretch(1, 1)
            self.options_grid.setRowStretch(2, 0)
        else:
            self.options_grid.addWidget(self.format_section, 0, 0)
            self.options_grid.addWidget(self.playlist_options, 1, 0)
            self.options_grid.setColumnStretch(0, 1)
            self.options_grid.setColumnStretch(1, 0)
            self.options_grid.setRowStretch(1, 0)
            self.options_grid.setRowStretch(2, 1)
        self.options_grid.invalidate()
        self.options_grid.activate()
        self.options.updateGeometry()
        self._sync_options_scroll_mode()

    def _sync_options_scroll_mode(self):
        """Enable independent right-column scrolling in 2-col split mode; single outer scroll below."""

        if not hasattr(self, "options_scroll"):
            return
        if self._split_2col and self.state in ("ready", "downloading", "done"):
            self.scroll_area.setVerticalScrollBarPolicy(
                Qt.ScrollBarPolicy.ScrollBarAlwaysOff
            )
            self.options_scroll.setVerticalScrollBarPolicy(
                Qt.ScrollBarPolicy.ScrollBarAsNeeded
            )
            self.options_scroll.setMinimumHeight(0)
            self.options_scroll.setMaximumHeight(16777215)
        else:
            self.scroll_area.setVerticalScrollBarPolicy(
                Qt.ScrollBarPolicy.ScrollBarAsNeeded
            )
            self.options_scroll.setVerticalScrollBarPolicy(
                Qt.ScrollBarPolicy.ScrollBarAlwaysOff
            )
            self.options.adjustSize()
            if self.options.layout() is not None:
                self.options.layout().invalidate()
                self.options.layout().activate()
            vp_w = self.scroll_area.viewport().width()
            side_m = 16 if self._is_narrow else 24
            avail_w = max(240, (vp_w if vp_w > 100 else self.width()) - (2 * side_m) - 4)
            target_h = (
                self.options.layout().heightForWidth(avail_w)
                if self.options.layout() is not None and self.options.layout().hasHeightForWidth()
                else self.options.sizeHint().height()
            )
            target_h = max(target_h, self.options.minimumSizeHint().height(), 140)
            self.options_scroll.setMinimumHeight(target_h)
            self.options_scroll.setMaximumHeight(16777215)

    def _compute_split_thumb_size(self):
        """Return crisp 16:9 thumbnail size matched inside the responsive left card width."""
        if self._split_2col and self.state in ("ready", "downloading", "done"):
            s = self._ui_scale
            sidebar_w = 0 if self._is_sidebar_collapsed else self._sidebar_width(s)
            avail_w = max(320, self.width() - sidebar_w)
            m = self.content_layout.contentsMargins()
            inner_w = max(620, avail_w - m.left() - m.right() - 18)
            if s >= 1.2:
                ratio, min_l, max_l = 0.40, 520, 620
            elif s >= 1.1:
                ratio, min_l, max_l = 0.38, 420, 500
            else:
                ratio, min_l, max_l = 0.36, 320, 420
            left_w = max(min_l, min(max_l, int(inner_w * ratio)))
            tw = max(280, min(max_l - 38, left_w - 38))
            return QSize(tw, int(round(tw * 9 / 16)))
        if self._is_narrow:
            vp_w = max(260, self.width() - 68)
            tw = max(220, min(440, vp_w))
            return QSize(tw, int(round(tw * 9 / 16)))
        return QSize(192, 108)

    def _layout_split_workspace(self, split_2col):
        """Switch between prominent 2-column split workspace and stacked single column."""

        self._split_2col = bool(split_2col)
        while self.split_grid.count():
            self.split_grid.takeAt(0)
        for c in range(2):
            self.split_grid.setColumnStretch(c, 0)
        for r in range(2):
            self.split_grid.setRowStretch(r, 0)

        has_media = self.state in ("ready", "downloading", "done")
        if self._split_2col and has_media:
            s = self._ui_scale
            if s >= 1.2:
                min_l, max_l, s_left, s_right = 520, 620, 40, 60
            elif s >= 1.1:
                min_l, max_l, s_left, s_right = 420, 500, 38, 62
            else:
                min_l, max_l, s_left, s_right = 320, 420, 36, 64
            self.left_preview_col.setMinimumWidth(min_l)
            self.left_preview_col.setMaximumWidth(max_l)
            self.split_grid.addWidget(self.left_preview_col, 0, 0)
            self.split_grid.addWidget(self.right_options_card, 0, 1)
            self.split_grid.setColumnStretch(0, s_left)
            self.split_grid.setColumnStretch(1, s_right)
            self.split_grid.setRowStretch(0, 1)
            self.split_grid.setHorizontalSpacing(18)
            self.card_layout.setDirection(QBoxLayout.Direction.TopToBottom)
            self.card_layout.setAlignment(self.thumb, Qt.AlignmentFlag.AlignHCenter)
            self.thumb.setFixedSize(self._compute_split_thumb_size())
        else:
            self.left_preview_col.setMinimumWidth(0)
            self.left_preview_col.setMaximumWidth(16777215)
            self.split_grid.addWidget(self.left_preview_col, 0, 0)
            self.split_grid.addWidget(self.right_options_card, 1, 0)
            self.split_grid.setColumnStretch(0, 1)
            direction = (
                QBoxLayout.Direction.TopToBottom
                if self._is_narrow
                else QBoxLayout.Direction.LeftToRight
            )
            self.card_layout.setDirection(direction)
            self.card_layout.setAlignment(
                self.thumb,
                Qt.AlignmentFlag.AlignHCenter
                if self._is_narrow
                else (Qt.AlignmentFlag.AlignTop | Qt.AlignmentFlag.AlignLeft),
            )
            self.thumb.setFixedSize(self._compute_split_thumb_size())

        if self._thumb_data is not None or self._thumb_placeholder:
            self.show_thumbnail(self._thumb_data, self._thumb_placeholder)
        self._layout_options_sections(self._is_wide)
        self.split_grid.invalidate()
        self.split_grid.activate()
        self.split_workspace.updateGeometry()
        if hasattr(self, "format_list") and self.format_list.isVisible():
            self.format_list.doItemsLayout()
            self.format_list.updateGeometries()

    def _layout_url_inputs(self, narrow):
        """Place URL box + Paste & Fetch + Fetch on 1 row (wide) or 2 rows (narrow)."""

        while self.url_inputs_layout.count():
            self.url_inputs_layout.takeAt(0)

        if narrow:
            self.url_inputs_layout.addWidget(self.url_input, 0, 0, 1, 2)
            self.url_inputs_layout.addWidget(self.paste_button, 1, 0)
            self.url_inputs_layout.addWidget(self.fetch_button, 1, 1)
            self.url_inputs_layout.addWidget(self.fetch_busy_btn, 1, 0, 1, 2)
            self.url_inputs_layout.setColumnStretch(0, 1)
            self.url_inputs_layout.setColumnStretch(1, 1)
            self.url_inputs_layout.setColumnStretch(2, 0)
        else:
            self.url_inputs_layout.addWidget(self.url_input, 0, 0)
            self.url_inputs_layout.addWidget(self.paste_button, 0, 1)
            self.url_inputs_layout.addWidget(self.fetch_button, 0, 2)
            self.url_inputs_layout.addWidget(self.fetch_busy_btn, 0, 2)
            self.url_inputs_layout.setColumnStretch(0, 1)
            self.url_inputs_layout.setColumnStretch(1, 0)
            self.url_inputs_layout.setColumnStretch(2, 0)
        self.url_inputs_layout.invalidate()
        self.url_card.updateGeometry()

    def _layout_playlist_inputs(self, narrow):
        """Arrange Range and Filter controls in 2 columns (wide) or 1 column (narrow)."""

        while self.playlist_inputs_layout.count():
            self.playlist_inputs_layout.takeAt(0)

        if narrow:
            self.playlist_inputs_layout.addWidget(self.range_field_label, 0, 0)
            self.playlist_inputs_layout.addWidget(self.range_input, 0, 1)
            self.playlist_inputs_layout.addWidget(self.filter_field_label, 1, 0)
            self.playlist_inputs_layout.addWidget(self.search_input, 1, 1)
            self.playlist_inputs_layout.setColumnStretch(1, 1)
            self.playlist_inputs_layout.setColumnStretch(3, 0)
        else:
            self.playlist_inputs_layout.addWidget(self.range_field_label, 0, 0)
            self.playlist_inputs_layout.addWidget(self.range_input, 0, 1)
            self.playlist_inputs_layout.addWidget(self.filter_field_label, 0, 2)
            self.playlist_inputs_layout.addWidget(self.search_input, 0, 3)
            self.playlist_inputs_layout.setColumnStretch(1, 1)
            self.playlist_inputs_layout.setColumnStretch(3, 1)
        self.playlist_inputs_layout.invalidate()
        self.playlist_options.updateGeometry()

    def _layout_platform_tiles(self, narrow, wide=False):
        while self.platforms_grid.count():
            self.platforms_grid.takeAt(0)
        cols = 2 if narrow else 5
        for c in range(5):
            self.platforms_grid.setColumnStretch(c, 1 if c < cols else 0)
        s = self._ui_scale
        if narrow:
            tile_h, icon_sz, max_w, gap = 84, 26, 16777215, 6
        elif s >= 1.2:
            tile_h, icon_sz, max_w, gap = 126, 36, 164, 9
        elif wide or s >= 1.1:
            tile_h, icon_sz, max_w, gap = 106, 32, 136, 8
        else:
            tile_h, icon_sz, max_w, gap = 88, 28, 112, 7
        for idx, tile in enumerate(self.platform_tiles):
            tile.setFixedHeight(tile_h)
            tile.setMaximumWidth(max_w)
            if hasattr(tile, "_tile_layout"):
                tile._tile_layout.setSpacing(gap)
            if hasattr(tile, "_icon_label"):
                tile._icon_label.setPixmap(make_platform_pixmap(tile._platform_name, icon_sz))
            self.platforms_grid.addWidget(tile, idx // cols, idx % cols)
        self.platforms_grid.invalidate()
        self.hero_card.updateGeometry()

    def _layout_settings_page(self, narrow):
        """Reflow Settings 2-column grid and balanced 2x2 dropdowns cleanly at every width."""

        wide_grid = (not narrow) and self.width() >= 1360
        while self.settings_main_grid.count():
            self.settings_main_grid.takeAt(0)
        for col in range(2):
            self.settings_main_grid.setColumnStretch(col, 0)
        stack_main = narrow or self.width() < SIDEBAR_BREAKPOINT
        if stack_main:
            self.settings_main_grid.addWidget(self.settings_dl_card, 0, 0)
            self.settings_main_grid.addWidget(self.settings_right_col, 1, 0)
            self.settings_main_grid.setColumnStretch(0, 1)
        else:
            self.settings_main_grid.addWidget(self.settings_dl_card, 0, 0)
            self.settings_main_grid.addWidget(self.settings_right_col, 0, 1)
            self.settings_main_grid.setColumnStretch(0, 12 if wide_grid else 14)
            self.settings_main_grid.setColumnStretch(1, 10)

        while self.settings_folder_grid.count():
            self.settings_folder_grid.takeAt(0)
        for col in range(4):
            self.settings_folder_grid.setColumnStretch(col, 0)
        if narrow:
            self.settings_folder_grid.addWidget(self.settings_folder_lbl, 0, 0)
            self.settings_folder_grid.addWidget(self.settings_folder_label, 0, 1)
            self.settings_folder_grid.addWidget(
                self.settings_folder_btns_row, 1, 0, 1, 2, Qt.AlignmentFlag.AlignLeft
            )
            self.settings_folder_grid.setColumnStretch(1, 1)
        else:
            self.settings_folder_grid.addWidget(self.settings_folder_lbl, 0, 0)
            self.settings_folder_grid.addWidget(self.settings_folder_label, 0, 1)
            self.settings_folder_grid.addWidget(self.settings_folder_btns_row, 0, 2)
            self.settings_folder_grid.setColumnStretch(1, 1)

        while self.settings_defaults_grid.count():
            self.settings_defaults_grid.takeAt(0)
        for col in range(2):
            self.settings_defaults_grid.setColumnStretch(col, 0)

        # Full-width rows for long labels ("Original audio (no conversion)" / "Fragment streams")
        # and compact 2-col row for Video quality + Playlist downloads.
        self.settings_defaults_grid.setHorizontalSpacing(10 if narrow else 12)
        self.settings_defaults_grid.setVerticalSpacing(6)
        if narrow:
            row = 0
            for lbl, combo in (
                (self.settings_vq_lbl, self.default_video_combo),
                (self.settings_ab_lbl, self.default_audio_combo),
                (self.settings_pc_lbl, self.playlist_concurrency_combo),
                (self.settings_fc_lbl, self.fragment_concurrency_combo),
            ):
                self.settings_defaults_grid.addWidget(lbl, row, 0)
                self.settings_defaults_grid.addWidget(combo, row + 1, 0)
                row += 2
            self.settings_defaults_grid.setColumnStretch(0, 1)
        elif wide_grid:
            # Balanced 2x2 grid on widescreen/maximized avoids thin full-width strips
            self.settings_defaults_grid.setHorizontalSpacing(14)
            self.settings_defaults_grid.setVerticalSpacing(8)
            self.settings_defaults_grid.addWidget(self.settings_ab_lbl, 0, 0)
            self.settings_defaults_grid.addWidget(self.settings_vq_lbl, 0, 1)
            self.settings_defaults_grid.addWidget(self.default_audio_combo, 1, 0)
            self.settings_defaults_grid.addWidget(self.default_video_combo, 1, 1)
            self.settings_defaults_grid.addWidget(self.settings_pc_lbl, 2, 0)
            self.settings_defaults_grid.addWidget(self.settings_fc_lbl, 2, 1)
            self.settings_defaults_grid.addWidget(self.playlist_concurrency_combo, 3, 0)
            self.settings_defaults_grid.addWidget(self.fragment_concurrency_combo, 3, 1)
            self.settings_defaults_grid.setColumnStretch(0, 1)
            self.settings_defaults_grid.setColumnStretch(1, 1)
        else:
            # Row 0-1: Default audio format (full width)
            self.settings_defaults_grid.addWidget(self.settings_ab_lbl, 0, 0, 1, 2)
            self.settings_defaults_grid.addWidget(self.default_audio_combo, 1, 0, 1, 2)
            # Row 2-3: Default video quality | Playlist downloads (2 columns)
            self.settings_defaults_grid.addWidget(self.settings_vq_lbl, 2, 0)
            self.settings_defaults_grid.addWidget(self.settings_pc_lbl, 2, 1)
            self.settings_defaults_grid.addWidget(self.default_video_combo, 3, 0)
            self.settings_defaults_grid.addWidget(self.playlist_concurrency_combo, 3, 1)
            # Row 4-5: Fragment streams (full width)
            self.settings_defaults_grid.addWidget(self.settings_fc_lbl, 4, 0, 1, 2)
            self.settings_defaults_grid.addWidget(self.fragment_concurrency_combo, 5, 0, 1, 2)
            self.settings_defaults_grid.setColumnStretch(0, 1)
            self.settings_defaults_grid.setColumnStretch(1, 1)

        self.settings_theme_row.setDirection(
            QBoxLayout.Direction.TopToBottom if narrow else QBoxLayout.Direction.LeftToRight
        )

        if hasattr(self, "settings_adv_grid"):
            while self.settings_adv_grid.count():
                self.settings_adv_grid.takeAt(0)
            for col in range(2):
                self.settings_adv_grid.setColumnStretch(col, 0)
            if narrow:
                self.settings_adv_grid.addWidget(self.settings_rl_lbl, 0, 0)
                self.settings_adv_grid.addWidget(self.rate_limit_combo, 1, 0)
                self.settings_adv_grid.addWidget(self.settings_sb_lbl, 2, 0)
                self.settings_adv_grid.addWidget(self.sponsorblock_combo, 3, 0)
                self.settings_adv_grid.setColumnStretch(0, 1)
            else:
                self.settings_adv_grid.addWidget(self.settings_rl_lbl, 0, 0)
                self.settings_adv_grid.addWidget(self.settings_sb_lbl, 0, 1)
                self.settings_adv_grid.addWidget(self.rate_limit_combo, 1, 0)
                self.settings_adv_grid.addWidget(self.sponsorblock_combo, 1, 1)
                self.settings_adv_grid.setColumnStretch(0, 1)
                self.settings_adv_grid.setColumnStretch(1, 1)

        if hasattr(self, "settings_toggles_grid"):
            while self.settings_toggles_grid.count():
                self.settings_toggles_grid.takeAt(0)
            for col in range(2):
                self.settings_toggles_grid.setColumnStretch(col, 0)
            toggles = (
                self.incognito_checkbox,
                self.embed_chapters_checkbox,
                self.crop_artwork_checkbox,
                self.force_ipv4_checkbox,
                self.restrict_names_checkbox,
                self.subfolders_checkbox,
            )
            if narrow:
                for idx, cb in enumerate(toggles):
                    self.settings_toggles_grid.addWidget(cb, idx, 0)
                self.settings_toggles_grid.setColumnStretch(0, 1)
            else:
                for idx, cb in enumerate(toggles):
                    self.settings_toggles_grid.addWidget(cb, idx // 2, idx % 2)
                self.settings_toggles_grid.setColumnStretch(0, 1)
                self.settings_toggles_grid.setColumnStretch(1, 1)

        while self.settings_actions_grid.count():
            self.settings_actions_grid.takeAt(0)
        for col in range(4):
            self.settings_actions_grid.setColumnStretch(col, 0)
        action_btns = (
            self.ig_button,
            self.update_button,
            self.settings_logs_btn,
            self.about_button,
        )
        if narrow:
            for idx, btn in enumerate(action_btns):
                self.settings_actions_grid.addWidget(btn, idx, 0)
            self.settings_actions_grid.setColumnStretch(0, 1)
        elif self.width() < WIDE_BREAKPOINT:
            for idx, btn in enumerate(action_btns):
                self.settings_actions_grid.addWidget(btn, idx // 2, idx % 2)
            self.settings_actions_grid.setColumnStretch(0, 1)
            self.settings_actions_grid.setColumnStretch(1, 1)
        else:
            for col, btn in enumerate(action_btns):
                self.settings_actions_grid.addWidget(btn, 0, col)
                self.settings_actions_grid.setColumnStretch(col, 1)

        self.settings_main_grid.invalidate()
        self.settings_folder_grid.invalidate()
        self.settings_defaults_grid.invalidate()
        self.settings_actions_grid.invalidate()
        self.settings_layout.invalidate()
        self.settings_layout.activate()
        self.settings_page.updateGeometry()

    def _layout_idle_top_grid(self, stack, wide=False):
        while self.idle_top_grid.count():
            self.idle_top_grid.takeAt(0)
        for c in range(2):
            self.idle_top_grid.setColumnStretch(c, 0)
        s = self._ui_scale
        card_min_h = 230 if s >= 1.2 else (198 if (wide or s >= 1.1) else 168)
        self.quick_launch_card.setMinimumHeight(card_min_h)
        self.drop_zone_card.setMinimumHeight(card_min_h)
        if stack:
            self.idle_top_grid.addWidget(self.quick_launch_card, 0, 0)
            self.idle_top_grid.addWidget(self.drop_zone_card, 1, 0)
            self.idle_top_grid.setColumnStretch(0, 1)
        else:
            self.idle_top_grid.addWidget(self.quick_launch_card, 0, 0)
            self.idle_top_grid.addWidget(self.drop_zone_card, 0, 1)
            self.idle_top_grid.setColumnStretch(0, 11)
            self.idle_top_grid.setColumnStretch(1, 9)
        self.idle_top_grid.invalidate()

    @staticmethod
    def _apply_centered_margins(layout, avail_w, max_w, min_side, top, bottom):
        """Center wide content with balanced side margins; fill 100% below max_w."""
        extra = max(0, (avail_w - max_w) // 2)
        side = max(min_side, extra)
        layout.setContentsMargins(side, top, side, bottom)

    def update_responsive_layout(self, width):
        """Utilize full window width cleanly across narrow, standard, and maximized screens."""

        collapse_sidebar = width < SIDEBAR_BREAKPOINT
        narrow = width < NARROW_BREAKPOINT
        medium = width < MEDIUM_BREAKPOINT
        wide = width >= WIDE_BREAKPOINT
        xl_wide = width >= 1360
        new_scale = self._compute_ui_scale(width)
        scale_changed = abs(new_scale - self._ui_scale) > 0.001
        if scale_changed:
            self._ui_scale = new_scale
            self.apply_theme()

        sidebar_w = 0 if collapse_sidebar else self._sidebar_width(self._ui_scale)
        min_side = 16 if narrow else (32 if xl_wide else 24)
        avail_w = max(320, width - sidebar_w)

        self._apply_centered_margins(self.content_layout, avail_w, 1620, min_side, 18, 22)
        self._apply_centered_margins(self.history_page_layout, avail_w, 1620, min_side, 18, 24)
        self._apply_centered_margins(self.settings_layout, avail_w, 1520, min_side, 18, 24)

        sidebar_changed = collapse_sidebar != self._is_sidebar_collapsed
        if sidebar_changed:
            self._is_sidebar_collapsed = collapse_sidebar
        if hasattr(self, "sidebar_rail"):
            self.sidebar_rail.setFixedWidth(self._sidebar_width(self._ui_scale))
            self.sidebar_rail.setVisible(not collapse_sidebar)
        if hasattr(self, "narrow_nav_bar"):
            self.narrow_nav_bar.setVisible(collapse_sidebar)

        if medium != self._is_medium:
            self._is_medium = medium
            self.header_layout.setDirection(
                QBoxLayout.Direction.TopToBottom
                if medium
                else QBoxLayout.Direction.LeftToRight
            )

        narrow_changed = narrow != self._is_narrow
        wide_changed = wide != self._is_wide
        xl_changed = xl_wide != getattr(self, "_is_xl_wide", False)
        self._is_xl_wide = xl_wide

        if narrow_changed:
            self._is_narrow = narrow
            direction = (
                QBoxLayout.Direction.TopToBottom
                if narrow
                else QBoxLayout.Direction.LeftToRight
            )
            self.header_controls_layout.setDirection(direction)
            self.skeleton_card.set_narrow(narrow)
            self.status_row_layout.setDirection(direction)
            self.history_filter_layout.setDirection(direction)
            self.url_hint.setVisible(not narrow)
            self._layout_kind_row(narrow)
            self._layout_clip_controls(narrow)
            self._layout_subtitle_controls(narrow)
            self._layout_playlist_header(narrow)
            self._layout_action_buttons(narrow)
            self._layout_history_toolbar(narrow)
            self._layout_recent_header(narrow)
            self._layout_platform_tiles(narrow, wide=xl_wide)
            self._layout_url_inputs(narrow)
            self._layout_playlist_inputs(narrow)
        elif xl_changed or scale_changed:
            self._layout_platform_tiles(narrow, wide=xl_wide)

        if wide_changed:
            self._is_wide = wide

        if narrow_changed or sidebar_changed or wide_changed or xl_changed or scale_changed:
            self._layout_idle_top_grid(stack=narrow or collapse_sidebar, wide=xl_wide)
            self._layout_settings_page(narrow)
            self._layout_split_workspace(split_2col=(not medium))
            self._invalidate_layout_tree(self.scroll_content)
            self._invalidate_layout_tree(self.history_page)
            self._invalidate_layout_tree(self.settings_page)
        else:
            if hasattr(self, "options_scroll") and not self._split_2col:
                self._sync_options_scroll_mode()
            if self.state in ("ready", "downloading", "done"):
                new_sz = self._compute_split_thumb_size()
                if self.thumb.width() != new_sz.width() or self.thumb.height() != new_sz.height():
                    self.thumb.setFixedSize(new_sz)
                    if self._thumb_data is not None or self._thumb_placeholder:
                        self.show_thumbnail(self._thumb_data, self._thumb_placeholder)

        if self._active_page == "history" and self.history_list.count() > 0:
            self._sync_history_list_layout()

        # Remove custom frameless edge resizing — OS handles resize/snap/tiling natively.
    def showEvent(self, event):
        super().showEvent(event)
        _apply_windows_taskbar_icon(self)
        self.update_responsive_layout(self.width())

    def resizeEvent(self, event):
        super().resizeEvent(event)
        self.update_responsive_layout(event.size().width())

    # ----- state ----------------------------------------------------------

    def set_state(self, state):
        self.state = state

        busy = state in ("fetching", "downloading")
        has_media = state in ("ready", "downloading", "done")
        editable = state in ("ready", "done")
        is_playlist = self.mode == "playlist"

        self.url_input.setEnabled(not busy)
        self.paste_button.setEnabled(not busy)
        self.fetch_button.setEnabled(not busy)
        self.fetch_button.setText(
            "Fetching…" if state == "fetching" else "Fetch"
        )
        self.fetch_button.setObjectName(
            "secondaryBtn" if has_media else "primaryBtn"
        )
        repolish(self.fetch_button)
        if hasattr(self, "fetch_busy_btn"):
            is_fetching = state == "fetching"
            self.fetch_busy_btn.setVisible(is_fetching)
            self.fetch_busy_btn.setEnabled(True)
            self.fetch_busy_btn.setText("Cancel")
            self.fetch_button.setVisible(not is_fetching)
            self.paste_button.setVisible(not is_fetching)
            if is_fetching:
                self.fetch_spinner.start()
            else:
                self.fetch_spinner.stop()

        self.folder_button.setEnabled(not busy)
        self.update_button.setEnabled(not busy)

        self.hero_card.setVisible(state == "idle")
        self.skeleton_card.setVisible(state == "fetching")
        self.split_workspace.setVisible(state != "idle")
        if hasattr(self, "_content_bottom_spacer_idx"):
            split_idx = self.content_layout.indexOf(self.split_workspace)
            if split_idx >= 0:
                self.content_layout.setStretch(split_idx, 1 if has_media else 0)
            self.content_layout.setStretch(self._content_bottom_spacer_idx, 0 if has_media else 1)
        self.card.setVisible(has_media)
        self.folder_bar.setVisible(has_media)
        if hasattr(self, "_card_folder_div"):
            self._card_folder_div.setVisible(has_media)
        self.right_options_card.setVisible(has_media)
        self.options.setVisible(has_media)
        self.playlist_options.setVisible(has_media and is_playlist)
        self._layout_split_workspace(split_2col=(self.width() >= MEDIUM_BREAKPOINT))
        if hasattr(self, "sidebar_transfer_card"):
            self.sidebar_transfer_card.setVisible(state == "downloading")
            if state != "downloading":
                self.sidebar_transfer_bar.setValue(0)
                self.sidebar_transfer_pct.setText("0%")

        has_video_streams = self.mode != "image" and not (
            self.mode == "playlist"
            and self.playlist is not None
            and is_image_gallery_entries(self.playlist.entries)
        )
        self.video_radio.setEnabled(editable and has_video_streams)
        self.audio_radio.setEnabled(editable and has_video_streams)
        self.image_radio.setEnabled(editable)
        self.format_list.setEnabled(editable)
        can_pick_subs = editable and self._has_selectable_subtitles
        self.subtitle_toggle_btn.setEnabled(can_pick_subs)
        self.sub_mode_buttons[SUBTITLE_MODE_VIDEO_ONLY].setEnabled(editable)
        self.sub_mode_buttons[SUBTITLE_MODE_VIDEO_WITH_SUBS].setEnabled(can_pick_subs)
        self.sub_mode_buttons[SUBTITLE_MODE_SUBTITLES_ONLY].setEnabled(can_pick_subs)
        for btn in self.sub_delivery_buttons.values():
            btn.setEnabled(can_pick_subs)
        self.sub_select_all_btn.setEnabled(can_pick_subs)
        self.sub_clear_btn.setEnabled(can_pick_subs)
        if not can_pick_subs and self._subtitle_drawer_open:
            self._set_subtitle_drawer_open(False)
        self.image_format_list.setEnabled(editable)
        self.clip_start_input.setEnabled(editable)
        self.clip_end_input.setEnabled(editable)
        self.clip_clear_btn.setEnabled(
            editable
            and (
                bool(self.clip_start_input.text().strip())
                or bool(self.clip_end_input.text().strip())
            )
        )
        self.range_input.setEnabled(editable)
        self.search_input.setEnabled(editable)
        self.preview_button.setEnabled(editable)
        self.select_all_button.setEnabled(editable)
        self.select_none_button.setEnabled(editable)
        self.playlist_list.setEnabled(editable)
        self.subfolder_input.setEnabled(editable)

        self.download_button.setVisible(has_media)
        self.cancel_button.setVisible(state == "downloading")
        self.cancel_button.setEnabled(True)
        self.cancel_button.setText("Cancel download")
        self.open_button.setVisible(
            state == "done" and self.last_folder is not None
        )
        self.failures_button.setVisible(
            state == "done" and bool(self.failed_items)
        )
        self._layout_action_buttons(self._is_narrow)

        self.progress_box.setVisible(state == "downloading")
        if hasattr(self, "progress_title_lbl"):
            self.progress_title_lbl.setText(
                "Fetching media info…" if state == "fetching" else "Downloading…"
            )
        if state in ("fetching", "downloading") and self._status_level == "info":
            self.status_banner.hide()
        self.item_label.setVisible(
            state == "downloading"
            and is_playlist
            and bool(self.item_label.text())
        )

        if state == "idle":
            self._drawer_restore_height = None
        self.update_download_button()
        self._invalidate_layout_tree(self.scroll_content)
        self.fit_window(shrink=(state == "idle"))

    def _compute_needed_height(self):
        """Calculate ideal unclipped height for the current downloader content."""

        self.content_layout.invalidate()
        self.content_layout.activate()
        bar_h = 0
        if self._split_2col and self.state in ("ready", "downloading", "done"):
            # Split workspace scrolls options internally; keep a steady, comfortable desktop height.
            return max(self.minimumHeight(), min(680, self.height()))
        content_h = max(
            self.content_layout.sizeHint().height(),
            self.scroll_content.sizeHint().height(),
        )
        needed = max(self.minimumHeight(), bar_h + content_h + 6)
        screen = self.screen()
        if screen is not None:
            max_height = int(screen.availableGeometry().height() * 0.88)
            needed = min(needed, max_height)
        return needed

    def _adjust_window_for_transient_panel(self, expanded):
        """Expand if a transient panel needs room and restore exact pre-open height on collapse."""

        if (
            self.isMaximized()
            or self.isFullScreen()
            or self._active_page != "downloader"
        ):
            return
        needed = self._compute_needed_height()
        if expanded:
            if self.height() < needed:
                if self._drawer_restore_height is None:
                    self._drawer_restore_height = self.height()
                self.resize(self.width(), needed)
        elif self._drawer_restore_height is not None:
            restore_h = self._drawer_restore_height
            target_h = max(restore_h, needed)
            if needed <= restore_h:
                self._drawer_restore_height = None
            if self.height() > target_h:
                self.resize(self.width(), target_h)

    def fit_window(self, shrink=False):
        """Grow the window when content needs room; never override maximized windows."""

        if (
            self.isMaximized()
            or self.isFullScreen()
            or self._active_page != "downloader"
        ):
            return
        if self._split_2col and self.state in ("ready", "downloading", "done"):
            return

        needed = self._compute_needed_height()
        if shrink:
            # Never violently shrink user-sized / tall / wide windows when clearing to idle.
            return
        elif self.height() < needed:
            self.resize(self.width(), needed)

    def update_download_button(self):
        if self.state == "downloading":
            self.download_button.setText("Downloading…")
            self.download_button.setEnabled(False)
            return
        if self.mode == "playlist" and self.playlist is not None:
            count = self.checked_count()
            self.download_button.setText(
                f"Download {count} item{'s' if count != 1 else ''}"
            )
            self.download_button.setEnabled(count > 0)
            return

        is_subs_only = (
            self.mode == "video"
            and self.video_radio.isChecked()
            and self._subtitle_workflow_mode == SUBTITLE_MODE_SUBTITLES_ONLY
        )
        if is_subs_only:
            sub_count = len(self._selected_subtitles)
            if sub_count <= 0:
                self.download_button.setText("Choose subtitles")
                self.download_button.setEnabled(False)
            else:
                self.download_button.setText(f"Download {sub_count} .srt")
                self.download_button.setEnabled(True)
            return

        clip_suffix = ""
        if self._should_show_clip_section() and self._active_clip is not None:
            clip_suffix = f" clip ({self._active_clip.duration_label})"

        item = self.format_list.currentItem()
        row_w = self.format_list.itemWidget(item) if item is not None else None
        row_title = row_w.title_label.text() if isinstance(row_w, FormatRowWidget) else ""
        if self.image_radio.isChecked():
            img_lbl = str(self.selected_quality() or "Original").upper()
            if img_lbl == "ORIGINAL":
                img_lbl = "Original"
            self.download_button.setText(f"Save Thumbnail ({img_lbl})")
        elif self.audio_radio.isChecked():
            lbl = row_title or "Audio"
            self.download_button.setText(f"Download {lbl}{clip_suffix}")
        else:
            base = f"Download {row_title} MP4".strip() if row_title else "Download MP4"
            self.download_button.setText(f"{base}{clip_suffix}")
        clip_invalid = self._should_show_clip_section() and bool(self._clip_error)
        self.download_button.setEnabled(not clip_invalid)

    def show_status(self, text, level="info"):
        self._status_text = text or ""
        self._status_level = level if level in ("info", "success", "warning", "error") else "info"

        self.status_label.setText(self._status_text)
        self.status_banner.setProperty("statusLevel", self._status_level)
        self.status_label.setProperty("statusLevel", self._status_level)
        repolish(self.status_banner)
        repolish(self.status_label)

        self.diagnostics_button.setVisible(
            self._status_level == "error" and bool(self._status_text)
        )
        suppress_info = self._status_level == "info" and self.state in ("fetching", "downloading")
        self.status_banner.setVisible(bool(self._status_text) and not suppress_info)

    def copy_diagnostics(self):
        QApplication.clipboard().setText(diagnostics_text())
        self.show_status(
            "Diagnostics copied to the clipboard. "
            "Paste them when you report the problem.",
            "success",
        )

    # ----- background tasks -----------------------------------------------

    def start_task(self, function, background=False):
        """Create a background thread that cleans itself up when finished."""

        task = TaskThread(function, self)
        task.finished.connect(self._on_task_finished)
        task.finished.connect(task.deleteLater)

        if background:
            self._aux_tasks.add(task)
        else:
            self.task = task

        return task

    def _on_task_finished(self):
        sender = self.sender()
        self._aux_tasks.discard(sender)
        if sender is self.task:
            self.task = None

    # ----- thumbnails -----------------------------------------------------

    def show_thumbnail(self, data, placeholder=""):
        self._thumb_data = data
        self._thumb_placeholder = placeholder

        try:
            pixmap = QPixmap()
            self.thumb.setObjectName("")
            repolish(self.thumb)

            if data and pixmap.loadFromData(data):
                thumb_sz = self.thumb.size()
                if thumb_sz.width() < 80 or thumb_sz.height() < 50:
                    thumb_sz = QSize(192, 108)
                rounded = rounded_pixmap(pixmap, thumb_sz, radius=10)
                w, h = rounded.width(), rounded.height()
                if w >= 160 and h >= 90:
                    p = QPainter(rounded)
                    p.setRenderHint(QPainter.RenderHint.Antialiasing)
                    clip = QPainterPath()
                    clip.addRoundedRect(QRectF(0, 0, w, h), 10.0, 10.0)
                    p.setClipPath(clip)

                    # Smooth dark bottom gradient scrim for legible pills
                    scrim = QLinearGradient(0, h * 0.48, 0, h)
                    scrim.setColorAt(0.0, QColor(0, 0, 0, 0))
                    scrim.setColorAt(1.0, QColor(0, 0, 0, 195))
                    p.fillRect(0, int(h * 0.48), w, h, scrim)

                    platform_name = detect_platform(self.url) if self.url else ""
                    kind_word = (
                        "Playlist" if self.mode == "playlist"
                        else ("Image" if self.mode == "image" else "Video")
                    )
                    plat_text = f"{platform_name} · {kind_word}" if platform_name else kind_word
                    dur_text = ""
                    if self.mode == "video" and self.summary is not None and self.summary.duration:
                        d = format_duration(self.summary.duration)
                        if d and d != "Unknown":
                            dur_text = d
                    elif self.mode == "playlist" and self.playlist is not None:
                        cnt = len(self.playlist.entries)
                        dur_text = f"{cnt} item{'s' if cnt != 1 else ''}"

                    s = self._ui_scale
                    f_pill = p.font()
                    f_pill.setPixelSize(11 if s <= 1.01 else (12 if s < 1.2 else 13))
                    f_pill.setWeight(QFont.Weight.DemiBold)
                    p.setFont(f_pill)
                    fm = p.fontMetrics()
                    pill_h = 22 if s <= 1.01 else (25 if s < 1.2 else 28)
                    pill_pad_x = 7 if s <= 1.01 else (8 if s < 1.2 else 10)
                    pill_margin = 8 if s <= 1.01 else 10
                    if plat_text:
                        plat_ico = make_platform_icon(platform_name) if platform_name else None
                        ico_w = (13 if s <= 1.01 else (14 if s < 1.2 else 16)) if (plat_ico is not None and not plat_ico.isNull()) else 0
                        gap = 5 if ico_w else 0
                        tw = fm.horizontalAdvance(plat_text)
                        pw = tw + ico_w + gap + pill_pad_x * 2
                        px, py = pill_margin, h - pill_h - pill_margin
                        p.setPen(Qt.PenStyle.NoPen)
                        p.setBrush(QColor(0, 0, 0, 175))
                        p.drawRoundedRect(QRectF(px, py, pw, pill_h), 7, 7)
                        tx = px + pill_pad_x
                        if ico_w:
                            plat_ico.paint(p, int(tx), int(py + (pill_h - ico_w) / 2), ico_w, ico_w)
                            tx += ico_w + gap
                        p.setPen(QColor("#FFFFFF"))
                        p.drawText(
                            QRectF(tx, py, tw + 2, pill_h),
                            Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft,
                            plat_text,
                        )
                    if dur_text:
                        f_mono = make_mono_font(8 if s <= 1.01 else (9 if s < 1.2 else 10), QFont.Weight.DemiBold)
                        p.setFont(f_mono)
                        fm_m = p.fontMetrics()
                        tw = fm_m.horizontalAdvance(dur_text)
                        pw = tw + pill_pad_x * 2
                        px, py = w - pw - pill_margin, h - pill_h - pill_margin
                        p.setPen(Qt.PenStyle.NoPen)
                        p.setBrush(QColor(0, 0, 0, 185))
                        p.drawRoundedRect(QRectF(px, py, pw, pill_h), 7, 7)
                        p.setPen(QColor("#FFFFFF"))
                        p.drawText(QRectF(px, py, pw, pill_h), Qt.AlignmentFlag.AlignCenter, dur_text)
                    p.end()
                self.thumb.setPixmap(rounded)
                return

            self.thumb.clear()

            if placeholder:
                self.thumb.setText(placeholder)
                self.thumb.setObjectName("thumbPlaceholder")
                repolish(self.thumb)

        except Exception:
            logging.getLogger("zardit").warning(
                "Could not show the thumbnail", exc_info=True
            )
            self.thumb.clear()

    # ----- playlist checklist ---------------------------------------------

    def _entry_preview_url(self, entry):
        return _entry_thumb_url(entry)

    def _cache_preview(self, url, data):
        if not url or not data:
            return
        self._preview_cache[url] = data
        self._preview_cache.move_to_end(url)
        while len(self._preview_cache) > 64:
            self._preview_cache.popitem(last=False)

    def _icon_from_bytes(self, data):
        pix = QPixmap()
        if data and pix.loadFromData(data):
            return QIcon(rounded_pixmap(pix, QSize(78, 52), radius=6))
        return self._placeholder_icon()

    def _placeholder_icon(self):
        pix = QPixmap(78, 52)
        pix.fill(Qt.GlobalColor.transparent)
        painter = QPainter(pix)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        fill = QColor(GUI_PALETTES[self.active_theme]["thumb_bg"])
        painter.setBrush(fill)
        painter.setPen(Qt.PenStyle.NoPen)
        painter.drawRoundedRect(0, 0, 78, 52, 6, 6)
        painter.end()
        return QIcon(pix)

    def populate_playlist_checklist(self):
        """Fill the checklist with inline picture previews for all items."""

        self._syncing_checks = True
        self.playlist_list.clear()

        urls_to_fetch = []
        if self.playlist:
            kinds = {
                "image" if e.get("_zardit_media_kind") == "image" else "video"
                for e in self.playlist.entries
            }
            mixed = len(kinds) > 1
            placeholder = self._placeholder_icon()

            for index, entry in enumerate(self.playlist.entries, start=1):
                title = entry.get("title") or entry.get("id") or "Untitled"
                if mixed:
                    tag = "[Photo]" if entry.get("_zardit_media_kind") == "image" else "[Video]"
                    label = f"{index}.  {tag} {title}"
                else:
                    label = f"{index}.  {title}"
                item = QListWidgetItem(label)
                item.setData(Qt.ItemDataRole.UserRole, entry)
                preview_url = self._entry_preview_url(entry)
                item.setData(Qt.ItemDataRole.UserRole + 1, preview_url)
                if preview_url in self._preview_cache:
                    item.setIcon(
                        self._icon_from_bytes(self._preview_cache[preview_url])
                    )
                else:
                    item.setIcon(placeholder)
                    if preview_url:
                        urls_to_fetch.append(preview_url)
                item.setSizeHint(QSize(0, 62))
                item.setFlags(item.flags() | Qt.ItemFlag.ItemIsUserCheckable)
                item.setCheckState(Qt.CheckState.Checked)
                self.playlist_list.addItem(item)

        self._syncing_checks = False
        self.update_selection_count()
        if urls_to_fetch:
            self.preview_loader.fetch_batch(urls_to_fetch)

    def on_playlist_item_preview(self, current, _previous=None):
        if current is None or self.mode != "playlist":
            return

        entry = current.data(Qt.ItemDataRole.UserRole)
        if not isinstance(entry, dict):
            return

        thumb_url = self._entry_preview_url(entry)
        if not thumb_url:
            return

        self._preview_url = thumb_url
        if thumb_url in self._preview_cache:
            self.show_thumbnail(self._preview_cache[thumb_url])
            return

        self.preview_loader.fetch(thumb_url)

    def on_preview_loaded(self, url, data):
        if not data:
            return

        self._cache_preview(url, data)
        if url == self._preview_url and self.mode == "playlist":
            self.show_thumbnail(data)

        if self.mode == "playlist":
            icon = None
            for i in range(self.playlist_list.count()):
                item = self.playlist_list.item(i)
                if item.data(Qt.ItemDataRole.UserRole + 1) == url:
                    if icon is None:
                        icon = self._icon_from_bytes(data)
                    item.setIcon(icon)

    def open_preview_dialog(self):
        if not self.playlist or not self.playlist.entries:
            return

        start = max(0, self.playlist_list.currentRow())

        def is_checked(idx):
            item = self.playlist_list.item(idx)
            return item is not None and item.checkState() == Qt.CheckState.Checked

        def set_checked(idx, state):
            item = self.playlist_list.item(idx)
            if item is not None:
                item.setCheckState(
                    Qt.CheckState.Checked if state else Qt.CheckState.Unchecked
                )

        dlg = MediaPreviewDialog(
            self.playlist.entries,
            start,
            is_checked,
            set_checked,
            self._preview_cache,
            self.preview_loader,
            parent=self,
        )
        dlg.exec()
        self.playlist_list.setCurrentRow(dlg.index)

    def checked_count(self):
        return sum(
            self.playlist_list.item(i).checkState() == Qt.CheckState.Checked
            for i in range(self.playlist_list.count())
        )

    def on_search_changed(self, text):
        """Hide or show checklist items based on the title filter."""

        query = text.strip().lower()

        for i in range(self.playlist_list.count()):
            item = self.playlist_list.item(i)
            item.setHidden(bool(query) and query not in item.text().lower())

        self.update_selection_count()

    def update_selection_count(self):
        total = self.playlist_list.count()
        filtering = bool(self.search_input.text().strip())

        checked = shown = hidden_checked = 0

        for i in range(total):
            item = self.playlist_list.item(i)
            is_checked = item.checkState() == Qt.CheckState.Checked

            checked += is_checked
            shown += not item.isHidden()
            hidden_checked += is_checked and item.isHidden()

        text = f"{checked} of {total} selected"

        if filtering:
            text += f"  ·  {shown} shown"

            if hidden_checked:
                text += f"  ·  {hidden_checked} hidden"

        self.selection_count_label.setText(text)

        if checked == 0:
            hint = "Nothing selected"
        elif checked == total:
            hint = f"All (1-{total}), or e.g. 1-3, 5, 8-10"
        else:
            hint = ""

        self.range_input.setPlaceholderText(hint)
        self.update_download_button()

    @staticmethod
    def format_ranges(indices):
        """Format numbers like [1, 2, 3, 5] as '1-3, 5'."""

        return format_selection_ranges(indices)

    def _current_playlist_selection_key(self):
        target_url = getattr(self, "_playlist_selection_url", None) or self.url
        if not target_url:
            return ""
        return selection_url_key(target_url, is_playlist=True)

    def _save_current_playlist_selection(self):
        if self.mode != "playlist" or not self.playlist or len(self.playlist.entries) <= 1:
            return
        key = self._current_playlist_selection_key()
        if not key:
            return

        total = len(self.playlist.entries)
        range_text = self.range_input.text().strip()
        if range_text and parse_range(range_text, total) is None:
            return

        checked = [
            i + 1
            for i in range(self.playlist_list.count())
            if self.playlist_list.item(i).checkState() == Qt.CheckState.Checked
        ]
        if not checked:
            return
        if len(checked) == total and not range_text:
            clear_playlist_selection(key)
            return

        item_ids = [
            str(self.playlist.entries[idx - 1].get("id") or "").strip()
            for idx in checked
            if 1 <= idx <= total
        ]
        if len(item_ids) != len(checked) or any(not eid for eid in item_ids):
            item_ids = []

        save_playlist_selection(
            key,
            {
                "kind": getattr(self, "_playlist_selection_kind", "") or "playlist",
                "range": range_text,
                "indices": checked,
                "item_ids": item_ids,
                "total": total,
            },
        )

    def _restore_playlist_selection(self):
        if not self.playlist or len(self.playlist.entries) <= 1:
            return None
        key = self._current_playlist_selection_key()
        if not key:
            return None

        saved = get_playlist_selection(key)
        entry_ids = [str(e.get("id") or "").strip() for e in self.playlist.entries]
        resolved = resolve_restored_selection(
            saved,
            total=len(self.playlist.entries),
            entry_ids=entry_ids,
            parse_range_fn=parse_range,
            expected_kind=getattr(self, "_playlist_selection_kind", "") or "playlist",
        )
        if resolved is None:
            return None

        indices, display_range = resolved
        selected_set = set(indices)
        self._syncing_checks = True
        for idx in range(self.playlist_list.count()):
            self.playlist_list.item(idx).setCheckState(
                Qt.CheckState.Checked
                if (idx + 1) in selected_set
                else Qt.CheckState.Unchecked
            )
        self._syncing_checks = False
        self.range_input.setText(display_range)
        self.update_selection_count()
        return len(indices), len(self.playlist.entries)

    def sync_range_from_checks(self):
        """Make the range box describe the currently checked items."""

        total = self.playlist_list.count()
        checked = [
            i + 1
            for i in range(total)
            if self.playlist_list.item(i).checkState()
            == Qt.CheckState.Checked
        ]

        if not checked or len(checked) == total:
            self.range_input.clear()
        else:
            self.range_input.setText(self.format_ranges(checked))

    def on_range_edited(self, text):
        """Update the checkboxes to match the typed range."""

        if not self.playlist:
            return

        total = len(self.playlist.entries)
        indices = parse_range(text, total)

        if indices is None:
            return

        self._syncing_checks = True

        for index in range(total):
            self.playlist_list.item(index).setCheckState(
                Qt.CheckState.Checked
                if (index + 1) in indices
                else Qt.CheckState.Unchecked
            )

        self._syncing_checks = False
        self.update_selection_count()
        if not text.strip():
            self._save_current_playlist_selection()

    def on_checklist_item_changed(self, _item):
        if self._syncing_checks or not self.playlist:
            return

        self.sync_range_from_checks()
        self.update_selection_count()
        self._save_current_playlist_selection()

    def set_shown_checks(self, state):
        """Check or uncheck every item that is currently shown."""

        self._syncing_checks = True

        for i in range(self.playlist_list.count()):
            item = self.playlist_list.item(i)

            if not item.isHidden():
                item.setCheckState(state)

        self._syncing_checks = False

        self.sync_range_from_checks()
        self.update_selection_count()
        self._save_current_playlist_selection()

    def select_all_videos(self):
        self.set_shown_checks(Qt.CheckState.Checked)

    def select_no_videos(self):
        self.set_shown_checks(Qt.CheckState.Unchecked)

    def get_checked_entries(self):
        """The playlist entries whose checkboxes are checked."""

        if not self.playlist:
            return []

        return [
            entry
            for index, entry in enumerate(self.playlist.entries)
            if self.playlist_list.item(index).checkState()
            == Qt.CheckState.Checked
        ]

    # ----- fetching -------------------------------------------------------

    def on_url_edited(self):
        self.clipboard_pill.hide()
        if self.state in ("ready", "done"):
            self._save_current_playlist_selection()
            self.info = None
            self.playlist = None
            self._playlist_selection_kind = ""
            self._playlist_selection_url = ""
            self.failed_items = []
            self.set_state("idle")
            self.show_status("")

    def ask_mixed_url_choice(self):
        """Ask whether a video-inside-a-playlist link means one or all.

        Returns "video", "playlist", or None if cancelled.
        """

        dialog = QMessageBox(self)
        dialog.setWindowTitle(APP_NAME)
        dialog.setIcon(QMessageBox.Icon.Question)
        dialog.setText("This link is a video inside a playlist.")
        dialog.setInformativeText(
            "Would you like just this video, or the whole playlist?"
        )

        video_button = dialog.addButton(
            "Single Video", QMessageBox.ButtonRole.AcceptRole
        )
        playlist_button = dialog.addButton(
            "Whole Playlist", QMessageBox.ButtonRole.ActionRole
        )
        dialog.addButton(QMessageBox.StandardButton.Cancel)
        dialog.setDefaultButton(video_button)

        dialog.exec()
        clicked = dialog.clickedButton()

        if clicked == video_button:
            return "video"

        if clicked == playlist_button:
            return "playlist"

        return None

    def paste_and_fetch(self):
        """Paste a media link from the clipboard and start fetching right away."""

        if self.state in ("fetching", "downloading"):
            return

        clipboard_text = QApplication.clipboard().text().strip()
        if not clipboard_text:
            self.show_status(
                "Clipboard is empty. Copy a video or post link first.", "warning"
            )
            return

        extracted = extract_media_url(clipboard_text)
        if not extracted:
            self.url_input.setText(clipboard_text)
            self.on_url_edited()
            self.show_status(
                "Clipboard does not contain a valid media URL.", "error"
            )
            return

        self.url_input.setText(extracted)
        self.on_url_edited()
        self.fetch()

    def fetch(self):
        if self.state in ("fetching", "downloading"):
            return

        url = self.url_input.text().strip()

        if not url:
            self.show_status("Paste a media link first.", "error")
            return

        prefer_playlist = False

        if has_playlist_and_video(url):
            choice = self.ask_mixed_url_choice()

            if choice is None:
                return

            prefer_playlist = choice == "playlist"

        self._save_current_playlist_selection()
        self.url = url
        self.failed_items = []
        self.show_status(
            "Fetching playlist information…"
            if prefer_playlist
            else "Fetching information…"
        )
        self.item_label.setText("")
        self.progress_bar.setRange(0, 0)
        self.progress_label.setText("")
        self.set_state("fetching")

        task = self.start_task(
            lambda thread: fetch_everything(url, prefer_playlist)
        )
        task.done.connect(self.on_fetched)
        task.failed.connect(self.on_fetch_failed)
        task.start()

    def on_fetched(self, result):
        self.mode = result[0]
        platform = detect_platform(self.url) if self.url else ""
        badge_prefix = f"{platform.upper()} · " if platform else ""
        restored_counts = None

        if self.mode == "video":
            self._playlist_selection_kind = ""
            self._playlist_selection_url = ""
            self.video_radio.setText("Video (MP4)")
            self.image_radio.setText("Image")
            _, self.info, self.summary, self.video_options, thumbnail = result
            self.image_options = []
            self.subtitle_tracks = extract_subtitle_tracks(self.info)
            self.playlist = None
            self.search_input.clear()
            self.playlist_list.clear()

            self.type_badge.setText(f"{badge_prefix}VIDEO")
            self.title_label.setText(self.summary.title)
            self.title_label.setToolTip(self.summary.title)
            meta_bits = []
            if self.summary.channel and self.summary.channel != "Unknown channel":
                meta_bits.append(self.summary.channel)
            dur_text = format_duration(self.summary.duration)
            if dur_text and dur_text != "Unknown":
                meta_bits.append(dur_text)
            if self.summary.upload_date and self.summary.upload_date != "Unknown":
                meta_bits.append(self.summary.upload_date)
            chapters_list = (self.info or {}).get("chapters") if isinstance(self.info, dict) else None
            if isinstance(chapters_list, list) and chapters_list:
                ch_n = len(chapters_list)
                meta_bits.append(f"{ch_n} {'chapter' if ch_n == 1 else 'chapters'}")
            self.meta_label.setText("  ·  ".join(meta_bits) if meta_bits else "Instagram / Web Media")
            self.show_thumbnail(thumbnail)
            self._clear_clip_range(resize=False)
            if self.image_radio.isChecked():
                self.video_radio.setChecked(True)

        elif self.mode == "image":
            self._playlist_selection_kind = ""
            self._playlist_selection_url = ""
            self.video_radio.setText("Video (MP4)")
            self.image_radio.setText("Image")
            _, self.info, self.summary, self.image_options, thumbnail = result
            self.video_options = []
            self.subtitle_tracks = []
            self.playlist = None
            self.search_input.clear()
            self.playlist_list.clear()
            self._clear_clip_range(resize=False)

            self.type_badge.setText(f"{badge_prefix}IMAGE")
            self.title_label.setText(self.summary.title)
            meta_bits = [self.summary.channel]
            if self.summary.upload_date and self.summary.upload_date != "Unknown":
                meta_bits.append(self.summary.upload_date)
            self.meta_label.setText("  ·  ".join(meta_bits))
            self.show_thumbnail(thumbnail, placeholder="IMAGE")
            self.image_radio.setChecked(True)

        else:
            _, self.playlist, thumbnail = result
            self.info = None
            self.summary = None
            self.video_options = []
            self.image_options = []
            self.subtitle_tracks = []

            count = len(self.playlist.entries)
            img_count, vid_count = playlist_kind_counts(self.playlist.entries)
            is_image_gallery = is_image_gallery_entries(self.playlist.entries)
            is_mixed = img_count > 0 and vid_count > 0
            if thumbnail and self.playlist.entries:
                first_url = _entry_thumb_url(self.playlist.entries[0])
                if first_url:
                    self._cache_preview(first_url, thumbnail)
            if is_mixed:
                self.type_badge.setText(f"{badge_prefix}MIXED")
                photo_word = "photo" if img_count == 1 else "photos"
                video_word = "video" if vid_count == 1 else "videos"
                self.meta_label.setText(
                    f"Mixed post  ·  {img_count} {photo_word}, {vid_count} {video_word}"
                )
                self.playlist_title_label.setText("Post items")
                self.search_input.setPlaceholderText("Filter photos & videos…")
                self.video_radio.setText("Video & Photos")
                self.image_radio.setText("Photos only")
            elif is_image_gallery:
                self.type_badge.setText(f"{badge_prefix}GALLERY")
                self.meta_label.setText(
                    f"Gallery  ·  {count} {'image' if count == 1 else 'images'}"
                )
                self.playlist_title_label.setText("Photos")
                self.search_input.setPlaceholderText("Filter photos…")
                self.video_radio.setText("Video (MP4)")
                self.image_radio.setText("Image")
            else:
                self.type_badge.setText(f"{badge_prefix}PLAYLIST")
                self.meta_label.setText(
                    f"Playlist  ·  {count} {'video' if count == 1 else 'videos'}"
                )
                self.playlist_title_label.setText("Playlist items")
                self.search_input.setPlaceholderText("Filter videos by title…")
                self.video_radio.setText("Video (MP4)")
                self.image_radio.setText("Image")

            self.title_label.setText(self.playlist.title)
            self.show_thumbnail(
                thumbnail,
                placeholder="MIXED" if is_mixed else ("GALLERY" if is_image_gallery else "PLAYLIST"),
            )

            self.range_input.clear()
            self.search_input.clear()
            self.subfolder_input.setText(self.playlist.title)
            self.subfolder_input.setPlaceholderText(self.playlist.title)
            self._playlist_selection_kind = "carousel" if (is_image_gallery or is_mixed) else "playlist"
            self._playlist_selection_url = self.url
            self.populate_playlist_checklist()
            restored_counts = self._restore_playlist_selection()
            if is_image_gallery:
                self.image_radio.setChecked(True)
            elif self.image_radio.isChecked() or is_mixed:
                self.video_radio.setChecked(True)

        self.populate_quality()
        if self.mode == "playlist" and restored_counts is not None:
            sel_cnt, tot_cnt = restored_counts
            self.show_status(f"Restored previous selection ({sel_cnt} of {tot_cnt}).")
        else:
            self.show_status("")
        self.set_state("ready")
        if hasattr(self, "format_list"):
            self._invalidate_layout_tree(self.right_options_card)
            self.format_list.doItemsLayout()
            self.format_list.updateGeometries()

    def on_fetch_failed(self, message):
        self.show_status(message, "error")
        self.set_state("idle")

    def _populate_format_list_widget(
        self, list_widget, count_label, options, saved, row_changed_cb, max_height=310
    ):
        list_widget.blockSignals(True)
        list_widget.clear()

        count = len(options)
        count_label.setText(f"{count} {'format' if count == 1 else 'formats'}")

        selected_row = 0
        total_height = 0
        s = self._ui_scale
        row_height = 44 if s <= 1.01 else (50 if s < 1.2 else 56)
        scaled_max = max_height if s <= 1.01 else int(round(max_height * s))
        scaled_min = 86 if s <= 1.01 else int(round(86 * s))
        for row, option in enumerate(options):
            item = QListWidgetItem()
            item.setData(Qt.ItemDataRole.UserRole, option.value)
            widget = FormatRowWidget(option, scale=s)
            item.setSizeHint(QSize(0, row_height))
            total_height += row_height
            list_widget.addItem(item)
            list_widget.setItemWidget(item, widget)

            if option.value == saved:
                selected_row = row

        list_height = min(max(total_height + 2, scaled_min), scaled_max)
        list_widget.setMinimumHeight(list_height)
        list_widget.setMaximumHeight(list_height)
        list_widget.blockSignals(False)

        if count > 0:
            list_widget.setCurrentRow(selected_row)
            row_changed_cb(selected_row)

    def populate_quality(self):
        if self.mode in ("video", "image") and self.info is None:
            return

        if self.mode == "playlist" and self.playlist is None:
            return

        settings = load_settings()
        is_mixed = (
            self.mode == "playlist"
            and self.playlist is not None
            and is_mixed_playlist_entries(self.playlist.entries)
        )
        show_separate_image_options = is_mixed and self.video_radio.isChecked()

        if self.video_radio.isChecked():
            if self.mode == "video":
                self.quality_label.setText("Video formats")
                options = list(self.video_options)
            else:
                self.quality_label.setText(
                    "Video quality" if is_mixed else "Max video quality"
                )
                options = playlist_video_format_options(
                    self.playlist.entries if self.playlist else None
                )

            saved = settings.get("video_quality")

        elif self.audio_radio.isChecked():
            self.quality_label.setText("Audio formats")
            cached_audio = (
                self.info.get("_zardit_audio_options")
                if self.mode == "video" and isinstance(self.info, dict)
                else None
            )
            options = (
                list(cached_audio)
                if cached_audio is not None
                else audio_format_options(
                    self.info if self.mode == "video" else None
                )
            )
            saved = settings.get("audio_bitrate")

        else:
            self.quality_label.setText("Image formats")
            if self.mode == "image" and self.image_options:
                options = list(self.image_options)
            else:
                options = image_format_options(
                    self.info if self.mode == "video" else None
                )
            saved = settings.get("image_format")

        self._populate_format_list_widget(
            self.format_list,
            self.format_count_label,
            options,
            saved,
            self.on_format_row_changed,
            max_height=240 if show_separate_image_options else 420,
        )

        self.image_format_section.setVisible(show_separate_image_options)
        if show_separate_image_options:
            self._populate_format_list_widget(
                self.image_format_list,
                self.image_format_count_label,
                image_format_options(),
                settings.get("image_format"),
                self.on_image_format_row_changed,
                max_height=240,
            )
        else:
            self.image_format_list.clear()

        show_image_pills = (
            self.image_radio.isChecked()
            and hasattr(self, "image_pills_widget")
            and self.format_list.count() > 0
        )
        if hasattr(self, "image_pills_widget"):
            self.image_pills_widget.setVisible(show_image_pills)
            self.format_list.setVisible(not show_image_pills)
            if hasattr(self, "_image_pills_spacer"):
                self._image_pills_spacer.setVisible(show_image_pills)
            self._sync_image_pills_from_list()

        show_subtitles = self.video_radio.isChecked() and self.mode == "video"
        self.subtitle_section.setVisible(show_subtitles)
        if show_subtitles:
            self._populate_subtitle_selector()
        else:
            self.subtitle_list.clear()
            self._selected_subtitles = []
            self._subtitle_workflow_mode = SUBTITLE_MODE_VIDEO_ONLY
            self._has_selectable_subtitles = False
            self._set_subtitle_drawer_open(False, resize=False)
            self._sync_subtitle_visibility(resize=False)

        self._sync_clip_visibility(resize=False)
        self._layout_options_sections(self._is_wide)
        self._refresh_ui_icons()
        self.update_download_button()
        self.fit_window()

    def _on_image_pill_clicked(self, img_key):
        for row in range(self.format_list.count()):
            item = self.format_list.item(row)
            val = str(item.data(Qt.ItemDataRole.UserRole) or "").strip().lower()
            if val == img_key or (img_key == "jpg" and val == "jpeg"):
                self.format_list.setCurrentRow(row)
                break
        self.update_download_button()

    def _sync_image_pills_from_list(self):
        if not hasattr(self, "_image_pill_buttons"):
            return
        cur_val = str(self.selected_quality() or "original").strip().lower()
        if cur_val == "jpeg":
            cur_val = "jpg"
        for key, btn in self._image_pill_buttons.items():
            btn.blockSignals(True)
            btn.setChecked(key == cur_val)
            btn.blockSignals(False)

    def _on_clip_slider_changed(self, start_sec, end_sec):
        self.clip_start_input.blockSignals(True)
        self.clip_end_input.blockSignals(True)
        self.clip_start_input.setText(format_clip_timestamp(start_sec))
        self.clip_end_input.setText(format_clip_timestamp(end_sec))
        self.clip_start_input.blockSignals(False)
        self.clip_end_input.blockSignals(False)
        self._update_clip_feedback()

    def _apply_clip_preset(self, preset_key):
        duration = self.summary.duration if (self.summary is not None and self.mode == "video") else None
        if not duration or duration <= 1:
            return
        total = int(duration)
        if preset_key == "first30":
            s, e = 0, min(30, total)
        elif preset_key == "first60":
            s, e = 0, min(60, total)
        else:
            s, e = max(0, total - 30), total
        self._on_clip_slider_changed(s, e)

    def _should_show_clip_section(self):
        if self.mode != "video":
            return False
        if self.video_radio.isChecked():
            return self._subtitle_workflow_mode != SUBTITLE_MODE_SUBTITLES_ONLY
        return self.audio_radio.isChecked()

    def _sync_clip_visibility(self, resize=True):
        visible = self._should_show_clip_section()
        self.clip_section.setVisible(visible)
        duration = self.summary.duration if (self.summary is not None and self.mode == "video") else None
        total = int(duration) if duration and duration > 1 else 0
        self.clip_slider.setRangeBounds(total)
        self.clip_slider.setVisible(visible and total > 1)
        self.clip_presets_widget.setVisible(visible and total >= 10)
        if visible and total >= 10:
            self.clip_first30_btn.setText(f"First {total}s" if total < 30 else "First 30s")
            self.clip_first60_btn.setVisible(total >= 65)
            self.clip_last30_btn.setVisible(total > 35)
        self._update_clip_feedback()
        if resize:
            self.fit_window(shrink=False)

    def _clear_clip_range(self, resize=True):
        self.clip_start_input.blockSignals(True)
        self.clip_end_input.blockSignals(True)
        self.clip_start_input.clear()
        self.clip_end_input.clear()
        self.clip_start_input.blockSignals(False)
        self.clip_end_input.blockSignals(False)
        duration = self.summary.duration if (self.summary is not None and self.mode == "video") else None
        if duration and duration > 1:
            self.clip_slider.setValues(0, int(duration))
        self._update_clip_feedback()
        if resize:
            self.fit_window(shrink=False)

    def _update_clip_feedback(self):
        start_txt = self.clip_start_input.text().strip()
        end_txt = self.clip_end_input.text().strip()
        has_text = bool(start_txt or end_txt)
        editable = self.state in ("ready", "done")
        self.clip_clear_btn.setEnabled(editable and has_text)

        duration = self.summary.duration if (self.summary is not None and self.mode == "video") else None
        clip, err = validate_clip_range(start_txt, end_txt, duration_seconds=duration)
        self._active_clip = clip
        self._clip_error = err

        if duration and duration > 1:
            if clip is not None:
                self.clip_slider.setValues(clip.start_seconds, clip.end_seconds)
            elif not has_text:
                self.clip_slider.setValues(0, int(duration))

        if err:
            self.clip_summary_label.setText("Invalid range")
            self.clip_error_label.setText(err)
            self.clip_error_label.show()
        elif clip is not None:
            self.clip_summary_label.setText(
                f"Clip: {clip.duration_label} ({clip.start_label} → {clip.end_label})"
            )
            self.clip_error_label.hide()
        else:
            self.clip_summary_label.setText("Full length")
            self.clip_error_label.hide()

        self.update_download_button()

    def _sync_subtitle_visibility(self, resize=True):
        is_video_single = self.video_radio.isChecked() and self.mode == "video"
        mode = self._subtitle_workflow_mode if is_video_single else SUBTITLE_MODE_VIDEO_ONLY
        show_video_formats = not (is_video_single and mode == SUBTITLE_MODE_SUBTITLES_ONLY)
        show_sub_picker = (
            is_video_single
            and self._has_selectable_subtitles
            and mode != SUBTITLE_MODE_VIDEO_ONLY
        )
        self.quality_label.setVisible(show_video_formats)
        self.format_count_label.setVisible(show_video_formats)
        show_img_pills = (
            self.image_radio.isChecked()
            and hasattr(self, "image_pills_widget")
            and self.format_list.count() > 0
        )
        self.format_list.setVisible(show_video_formats and not show_img_pills)
        if hasattr(self, "image_pills_widget"):
            self.image_pills_widget.setVisible(show_img_pills)
        if hasattr(self, "_image_pills_spacer"):
            self._image_pills_spacer.setVisible(show_img_pills)
        self.subtitle_toggle_btn.setVisible(show_sub_picker)
        if not show_sub_picker and self._subtitle_drawer_open:
            self._subtitle_drawer_open = False
            self.subtitle_drawer.hide()
            self._update_subtitle_trigger()
        self.subtitle_delivery_row.setVisible(
            is_video_single
            and mode == SUBTITLE_MODE_VIDEO_WITH_SUBS
            and self._has_selectable_subtitles
        )
        if hasattr(self, "subtitle_drawer"):
            self.subtitle_drawer.setMinimumHeight(0)
            self.subtitle_drawer.setMaximumHeight(16777215)
            self.subtitle_drawer.updateGeometry()
        for key, btn in self.sub_mode_buttons.items():
            btn.blockSignals(True)
            btn.setChecked(key == mode)
            btn.blockSignals(False)
        for key, btn in self.sub_delivery_buttons.items():
            btn.blockSignals(True)
            btn.setChecked(key == self._subtitle_delivery)
            btn.blockSignals(False)
        self.clip_section.setVisible(self._should_show_clip_section())
        self._update_clip_feedback()
        if hasattr(self, "options"):
            self._layout_options_sections(self._is_wide)
            if self.options.layout() is not None:
                self.options.layout().activate()
            self.options.adjustSize()
        if resize:
            self._adjust_window_for_transient_panel(
                expanded=show_sub_picker and self._subtitle_drawer_open
            )

    def _set_subtitle_workflow_mode(self, mode, resize=True):
        if mode not in (
            SUBTITLE_MODE_VIDEO_ONLY,
            SUBTITLE_MODE_VIDEO_WITH_SUBS,
            SUBTITLE_MODE_SUBTITLES_ONLY,
        ):
            return
        if mode != SUBTITLE_MODE_VIDEO_ONLY and not self._has_selectable_subtitles:
            mode = SUBTITLE_MODE_VIDEO_ONLY
        self._subtitle_workflow_mode = mode
        if mode == SUBTITLE_MODE_VIDEO_ONLY:
            self._selected_subtitles = []
            if self._subtitle_drawer_open:
                self._set_subtitle_drawer_open(False, resize=False)
        elif not self._selected_subtitles and self._has_selectable_subtitles:
            self._set_subtitle_drawer_open(True, resize=False)
        self._rebuild_subtitle_list()
        self._update_subtitle_trigger()
        self._sync_subtitle_visibility(resize=resize)

    def _set_subtitle_delivery(self, delivery):
        if delivery in (
            SUBTITLE_DELIVERY_SEPARATE,
            SUBTITLE_DELIVERY_EMBED,
            SUBTITLE_DELIVERY_BOTH,
        ):
            self._subtitle_delivery = delivery
            self._sync_subtitle_visibility(resize=False)

    def _populate_subtitle_selector(self):
        tracks = list(self.subtitle_tracks)
        self._selected_subtitles = []
        self._subtitle_workflow_mode = SUBTITLE_MODE_VIDEO_ONLY
        self._subtitle_delivery = SUBTITLE_DELIVERY_SEPARATE
        self._subtitle_drawer_open = False
        self._drawer_restore_height = None
        self.subtitle_drawer.hide()
        self.subtitle_count_label.setText(subtitle_availability_summary(tracks))
        self._has_selectable_subtitles = bool(tracks)
        self.subtitle_search_input.blockSignals(True)
        self.subtitle_search_input.clear()
        self.subtitle_search_input.setVisible(len(tracks) > 6)
        self.subtitle_search_input.blockSignals(False)
        self._rebuild_subtitle_list()
        self._update_subtitle_trigger()
        can_pick = self.state in ("ready", "done") and self._has_selectable_subtitles
        self.subtitle_toggle_btn.setEnabled(can_pick)
        self.sub_mode_buttons[SUBTITLE_MODE_VIDEO_WITH_SUBS].setEnabled(can_pick)
        self.sub_mode_buttons[SUBTITLE_MODE_SUBTITLES_ONLY].setEnabled(can_pick)
        self._sync_subtitle_visibility(resize=False)

    def _format_subtitle_title(self, track):
        if track.label.lower() == track.lang.lower():
            return track.lang
        return f"{track.label} ({track.lang})"

    def _add_subtitle_row(self, title, data, badge="", ext_hint="", selectable=True, is_checkbox=True):
        item = QListWidgetItem(self.subtitle_list)
        if not selectable:
            item.setFlags(Qt.ItemFlag.NoItemFlags)
        else:
            item.setData(Qt.ItemDataRole.UserRole, data)
        s = self._ui_scale
        widget = SubtitleRowWidget(
            title,
            badge=badge,
            ext_hint=ext_hint,
            is_checkbox=is_checkbox,
            selectable=selectable,
            scale=s,
        )
        row_h = 36 if s <= 1.01 else (40 if s < 1.2 else 45)
        item.setSizeHint(QSize(0, max(row_h, widget.sizeHint().height())))
        self.subtitle_list.setItemWidget(item, widget)
        return item

    def _rebuild_subtitle_list(self):
        self.subtitle_list.blockSignals(True)
        self.subtitle_list.clear()

        tracks = list(self.subtitle_tracks)
        query = self.subtitle_search_input.text().strip().lower()
        selected_keys = {(l.lower(), bool(a)) for l, a in self._selected_subtitles}

        if tracks:
            if not query or "none" in query or "video only" in query:
                item = self._add_subtitle_row(
                    "None (video only)", (None, False), is_checkbox=False
                )
                widget = self.subtitle_list.itemWidget(item)
                if widget is not None:
                    widget.set_selected(not selected_keys)

            matched_count = 0
            for track in tracks:
                badge = subtitle_track_type_label(track)
                if query and (
                    query not in track.label.lower()
                    and query not in track.lang.lower()
                    and query not in badge.lower()
                ):
                    continue
                matched_count += 1
                ext_hint = f".{track.exts[0]}" if track.exts else ""
                item = self._add_subtitle_row(
                    self._format_subtitle_title(track),
                    (track.lang, track.is_auto),
                    badge=badge,
                    ext_hint=ext_hint,
                    is_checkbox=True,
                )
                widget = self.subtitle_list.itemWidget(item)
                if widget is not None:
                    widget.set_selected((track.lang.lower(), track.is_auto) in selected_keys)

            if matched_count == 0 and query:
                self._add_subtitle_row(
                    "No matching subtitles", None, selectable=False, is_checkbox=False
                )

        total_h = 0
        for row in range(self.subtitle_list.count()):
            hint_h = self.subtitle_list.item(row).sizeHint().height()
            total_h += max(36, hint_h)
        s = self._ui_scale
        min_sub_h = 38 if s <= 1.01 else int(round(38 * s))
        max_sub_h = 180 if s <= 1.01 else int(round(180 * s))
        sub_list_h = min(max_sub_h, max(min_sub_h, total_h))
        self.subtitle_list.setFixedHeight(sub_list_h)
        self.subtitle_drawer.setMinimumHeight(0)
        self.subtitle_drawer.setMaximumHeight(16777215)
        self.subtitle_drawer.setSizePolicy(
            QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum
        )
        self.subtitle_drawer.updateGeometry()
        self.subtitle_list.blockSignals(False)

    def _filter_subtitle_list(self, _text):
        self._rebuild_subtitle_list()

    def _update_subtitle_trigger(self):
        if not self._has_selectable_subtitles:
            self.subtitle_toggle_btn.setText("No subtitles available")
            self.subtitle_toggle_btn.setProperty("selected", "false")
            repolish(self.subtitle_toggle_btn)
            return

        chevron = "▴" if self._subtitle_drawer_open else "▾"
        empty_label = (
            "Select subtitles…"
            if self._subtitle_workflow_mode != SUBTITLE_MODE_VIDEO_ONLY
            else "None (video only)"
        )
        summary = subtitle_selection_summary(
            self.subtitle_tracks, self._selected_subtitles, empty_text=empty_label
        )
        self.subtitle_toggle_btn.setText(f"{summary}   {chevron}")
        self.subtitle_toggle_btn.setProperty(
            "selected", "true" if self._selected_subtitles else "false"
        )
        repolish(self.subtitle_toggle_btn)

    def _set_subtitle_drawer_open(self, opened, resize=True):
        want_open = (
            bool(opened)
            and self._has_selectable_subtitles
            and self._subtitle_workflow_mode != SUBTITLE_MODE_VIDEO_ONLY
        )
        self._subtitle_drawer_open = want_open
        if want_open:
            self._rebuild_subtitle_list()
        self.subtitle_drawer.setVisible(want_open)
        self._update_subtitle_trigger()
        self._invalidate_layout_tree(self.format_section)
        self._invalidate_layout_tree(self.options)
        self._sync_options_scroll_mode()
        if want_open and self.subtitle_search_input.isVisible():
            self.subtitle_search_input.setFocus()
        if resize:
            self._adjust_window_for_transient_panel(expanded=want_open)

    def _toggle_subtitle_drawer(self):
        self._set_subtitle_drawer_open(not self._subtitle_drawer_open)

    def _sync_subtitle_row_checks(self):
        selected_keys = {(l.lower(), bool(a)) for l, a in self._selected_subtitles}
        for row in range(self.subtitle_list.count()):
            item = self.subtitle_list.item(row)
            data = item.data(Qt.ItemDataRole.UserRole)
            widget = self.subtitle_list.itemWidget(item)
            if widget is None:
                continue
            if data == (None, False):
                widget.set_selected(not selected_keys)
            elif isinstance(data, tuple) and len(data) == 2 and data[0]:
                widget.set_selected((data[0].lower(), bool(data[1])) in selected_keys)

    def _on_subtitle_item_clicked(self, item):
        data = item.data(Qt.ItemDataRole.UserRole)
        if not (isinstance(data, tuple) and len(data) == 2):
            return
        lang, is_auto = data
        if not lang:
            self._clear_subtitles()
            self._set_subtitle_drawer_open(False)
            return
        key = (lang.lower(), bool(is_auto))
        current = list(self._selected_subtitles)
        existing_idx = next(
            (i for i, (l, a) in enumerate(current) if (l.lower(), bool(a)) == key),
            None,
        )
        if existing_idx is not None:
            current.pop(existing_idx)
        else:
            match = next(
                (t for t in self.subtitle_tracks if t.lang.lower() == key[0] and t.is_auto == key[1]),
                None,
            )
            if match is not None:
                current.append((match.lang, match.is_auto))
        self.select_subtitles(current)

    def _select_all_subtitles(self):
        self.select_subtitles([(t.lang, t.is_auto) for t in self.subtitle_tracks])

    def _clear_subtitles(self):
        self.select_subtitles([])

    def select_subtitles(self, selections):
        """Select zero, one, or multiple subtitle tracks by (lang, is_auto)."""

        track_by_key = {(t.lang.lower(), t.is_auto): t for t in self.subtitle_tracks}
        chosen = []
        seen = set()
        for lang, is_auto in normalize_subtitle_selections(selections):
            key = (lang.lower(), bool(is_auto))
            matched = track_by_key.get(key)
            if matched is not None and key not in seen:
                seen.add(key)
                chosen.append((matched.lang, matched.is_auto))
        self._selected_subtitles = chosen

        if chosen and self._subtitle_workflow_mode == SUBTITLE_MODE_VIDEO_ONLY:
            self._subtitle_workflow_mode = SUBTITLE_MODE_VIDEO_WITH_SUBS
        elif not chosen and self._subtitle_workflow_mode == SUBTITLE_MODE_VIDEO_WITH_SUBS:
            self._subtitle_workflow_mode = SUBTITLE_MODE_VIDEO_ONLY

        self._sync_subtitle_row_checks()
        self._update_subtitle_trigger()
        self._sync_subtitle_visibility(resize=False)

    def select_subtitle(self, lang, is_auto=False):
        """Backward-compatible single subtitle setter."""

        if not lang:
            self.select_subtitles([])
        else:
            self.select_subtitles([(lang, is_auto)])

    def selected_subtitles(self):
        return list(self._selected_subtitles)

    def selected_subtitle(self):
        if self._selected_subtitles:
            return self._selected_subtitles[0]
        return (None, False)

    def subtitle_workflow_mode(self):
        return self._subtitle_workflow_mode

    def subtitle_delivery_mode(self):
        return self._subtitle_delivery

    def _sync_list_selection(self, list_widget, current_row):
        for row in range(list_widget.count()):
            item = list_widget.item(row)
            widget = list_widget.itemWidget(item)
            if widget is not None:
                widget.set_selected(row == current_row)

    def on_format_row_changed(self, current_row):
        self._sync_list_selection(self.format_list, current_row)
        if self.image_radio.isChecked():
            self._sync_image_pills_from_list()
        self.update_download_button()

    def on_image_format_row_changed(self, current_row):
        self._sync_list_selection(self.image_format_list, current_row)

    def selected_quality(self):
        item = self.format_list.currentItem()
        if item is None:
            return None
        return item.data(Qt.ItemDataRole.UserRole)

    def selected_image_quality(self):
        item = self.image_format_list.currentItem()
        if item is None:
            return None
        return item.data(Qt.ItemDataRole.UserRole)

    # ----- downloading ----------------------------------------------------

    def start_download(self):
        is_subs_only = (
            self.mode == "video"
            and self.video_radio.isChecked()
            and self._subtitle_workflow_mode == SUBTITLE_MODE_SUBTITLES_ONLY
        )
        setting = self.selected_quality()

        if not is_subs_only and setting is None:
            self.show_status(
                "No supported quality options for this item. "
                "Try switching between Video, Audio, or Image.",
                "warning",
            )
            return

        if self.video_radio.isChecked():
            kind = "subtitles" if is_subs_only else "video"
        elif self.audio_radio.isChecked():
            kind = "audio"
        else:
            kind = "image"

        if (
            self.mode == "video"
            and kind in ("video", "subtitles")
            and self._subtitle_workflow_mode in (SUBTITLE_MODE_VIDEO_WITH_SUBS, SUBTITLE_MODE_SUBTITLES_ONLY)
            and not self._selected_subtitles
        ):
            self.show_status("Select at least one subtitle track.", "warning")
            if self._has_selectable_subtitles and not self._subtitle_drawer_open:
                self._set_subtitle_drawer_open(True)
            return

        active_clip = None
        clip_start_str = None
        clip_end_str = None
        if self.mode == "video" and kind in ("video", "audio"):
            duration = self.summary.duration if self.summary is not None else None
            clip_start_str = self.clip_start_input.text().strip() or None
            clip_end_str = self.clip_end_input.text().strip() or None
            active_clip, clip_err = validate_clip_range(
                clip_start_str, clip_end_str, duration_seconds=duration
            )
            if clip_err:
                self._update_clip_feedback()
                self.show_status(clip_err, "error")
                return

        self.cancel_event = threading.Event()
        cancel = self.cancel_event

        if self.mode == "playlist":
            total = len(self.playlist.entries)
            range_text = self.range_input.text().strip()

            if range_text and parse_range(range_text, total) is None:
                self.show_status(
                    f"Invalid range. Use numbers between 1 and {total}, "
                    "for example 1-3, 5, 8-10, or use the checkboxes.",
                    "error",
                )
                return

            selected = self.get_checked_entries()

            if not selected:
                self.show_status(
                    "Select at least one item to download.", "error"
                )
                return

            self._save_current_playlist_selection()

            is_mixed = is_mixed_playlist_entries(self.playlist.entries)
            image_fmt = ORIGINAL_IMAGE
            if is_mixed and kind == "video":
                image_fmt = self.selected_image_quality() or ORIGINAL_IMAGE
            elif is_mixed and kind == "image":
                selected = [
                    e for e in selected if e.get("_zardit_media_kind") == "image"
                ]
                if not selected:
                    self.show_status(
                        "No photos are selected. Check at least one photo or switch to Video & Photos.",
                        "warning",
                    )
                    return
            elif is_mixed and kind == "audio":
                selected = [
                    e for e in selected if e.get("_zardit_media_kind") != "image"
                ]
                if not selected:
                    self.show_status(
                        "No videos are selected for audio extraction.",
                        "warning",
                    )
                    return

            folder_name = (
                self.subfolder_input.text().strip() or self.playlist.title
            )
            workers = get_playlist_concurrency()
            self._playlist_workers = workers

            def job(thread):
                return download_playlist(
                    selected, kind, setting, folder_name,
                    reporter=QtReporter(thread), cancel=cancel,
                    max_workers=workers,
                    image_format=image_fmt,
                )

            done_handler = self.on_playlist_done
            self.download_image_setting = image_fmt if (is_mixed and kind == "video") else None
            self.download_clip = None

        else:
            if kind == "subtitles":
                selected_subs = self.selected_subtitles()
                url, info = self.url, self.info

                def job(thread):
                    return download_subtitles(
                        url,
                        selected_subs,
                        info=info,
                        reporter=QtReporter(thread),
                        cancel=cancel,
                    )
            else:
                if kind == "video":
                    function = download_video
                    selected_subs = (
                        self.selected_subtitles()
                        if self._subtitle_workflow_mode == SUBTITLE_MODE_VIDEO_WITH_SUBS
                        else []
                    )
                    sub_delivery = self._subtitle_delivery
                elif kind == "audio":
                    function = download_audio
                    selected_subs = []
                    sub_delivery = SUBTITLE_DELIVERY_SEPARATE
                else:
                    function = download_image
                    selected_subs = []
                    sub_delivery = SUBTITLE_DELIVERY_SEPARATE
                url, info = self.url, self.info

                def job(thread):
                    kwargs = {
                        "info": info,
                        "reporter": QtReporter(thread),
                        "cancel": cancel,
                    }
                    if kind == "video" and selected_subs:
                        kwargs["subtitles"] = selected_subs
                        kwargs["subtitle_delivery"] = sub_delivery
                    if kind in ("video", "audio") and active_clip is not None:
                        kwargs["start_time"] = clip_start_str
                        kwargs["end_time"] = clip_end_str
                    return function(url, setting, **kwargs)

            done_handler = self.on_download_done
            self.download_image_setting = None
            self.download_clip = active_clip if kind in ("video", "audio") else None

        self.download_kind = kind
        self.download_setting = setting
        self.failed_items = []

        self.show_status("")
        self.item_label.setText("")
        self.progress_bar.setRange(0, 0)
        self.progress_label.setText("")
        self.set_state("downloading")

        task = self.start_task(job)
        task.message.connect(self.show_status)
        task.stage.connect(self.on_stage)
        task.playlist_item.connect(self.on_playlist_item)
        task.progress.connect(self.on_progress)
        task.progress_done.connect(self.on_progress_done)
        task.done.connect(done_handler)
        task.failed.connect(self.on_download_failed)
        task.start()

    def cancel_download(self):
        if self.cancel_event is not None:
            self.cancel_event.set()

        self.cancel_button.setEnabled(False)
        self.cancel_button.setText("Cancelling…")
        if self.state == "fetching" and hasattr(self, "fetch_busy_btn"):
            self.fetch_busy_btn.setEnabled(False)
            self.fetch_busy_btn.setText("Cancelling…")

    def on_playlist_item(self, number, total, title):
        self.item_label.setText(f"({number}/{total})  {title}")
        self.item_label.setVisible(True)
        self.progress_bar.setRange(0, 0)
        self.progress_label.setText("")
        self.cancel_button.setEnabled(
            self.cancel_event is None or not self.cancel_event.is_set()
        )
        self.fit_window()

    def on_stage(self, text):
        # Merging and converting can't be interrupted; keep Cancel active if other
        # concurrent playlist workers are still running.
        if hasattr(self, "progress_title_lbl") and text:
            self.progress_title_lbl.setText(text)
        self.show_status(text)
        self.progress_bar.setRange(0, 0)
        self.progress_label.setText("")
        if not (self.mode == "playlist" and getattr(self, "_playlist_workers", 1) > 1):
            self.cancel_button.setEnabled(False)

    def on_progress(self, downloaded, total, speed, eta):
        if total:
            val = min(1000, int(downloaded * 1000 / total))
            self.progress_bar.setRange(0, 1000)
            self.progress_bar.setValue(val)
            pct = int(val / 10)
            if hasattr(self, "progress_pct_lbl"):
                self.progress_pct_lbl.setText(f"{pct}%")
            if hasattr(self, "sidebar_transfer_bar"):
                self.sidebar_transfer_bar.setRange(0, 1000)
                self.sidebar_transfer_bar.setValue(val)
                self.sidebar_transfer_pct.setText(f"{pct}%")
            parts = [
                f"{format_file_size(downloaded)} / {format_file_size(total)}"
            ]
        else:
            self.progress_bar.setRange(0, 0)
            if hasattr(self, "sidebar_transfer_bar"):
                self.sidebar_transfer_bar.setRange(0, 0)
                self.sidebar_transfer_pct.setText("…")
            parts = [format_file_size(downloaded)]

        if speed:
            parts.append(f"{format_file_size(speed)}/s")

        if eta is not None:
            parts.append(f"ETA {format_duration(eta)}")

        self.progress_label.setText("    ·    ".join(parts))

    def on_progress_done(self):
        self.progress_bar.setRange(0, 1000)
        self.progress_bar.setValue(0)
        self.progress_label.clear()
        if hasattr(self, "progress_pct_lbl"):
            self.progress_pct_lbl.clear()
        if hasattr(self, "sidebar_transfer_bar"):
            self.sidebar_transfer_bar.setRange(0, 1000)
            self.sidebar_transfer_bar.setValue(0)
            self.sidebar_transfer_pct.setText("0%")
            self.sidebar_transfer_card.hide()

    def remember_choice(self):
        if self.download_kind == "subtitles":
            return
        if self.download_kind == "video":
            key = "video_quality"
        elif self.download_kind == "audio":
            key = "audio_bitrate"
        else:
            key = "image_format"
        remember_setting(key, self.download_setting)
        if self.download_kind == "video" and self.download_image_setting:
            remember_setting("image_format", self.download_image_setting)

    def _quality_description(self):
        if self.download_kind == "subtitles":
            count = len(self._selected_subtitles)
            return f"{count} SRT subtitle{'s' if count != 1 else ''}"
        clip_note = (
            f" ({self.download_clip.start_label}-{self.download_clip.end_label})"
            if self.download_clip is not None
            else ""
        )
        if self.download_kind == "video":
            return f"{self.download_setting}p MP4{clip_note}"
        if self.download_kind == "image":
            return image_label(self.download_setting)
        return f"{audio_label(self.download_setting)}{clip_note}"

    def _on_incognito_toggled(self, checked):
        save_incognito_mode(checked)
        if hasattr(self, "sidebar_incognito_pill"):
            self.sidebar_incognito_pill.setVisible(bool(checked))
        self.refresh_history()

    def _record_single_history(self, result):
        if result.file_path is None:
            if result.status == "completed":
                logging.getLogger("zardit").warning(
                    "Completed download had no resolved file_path; skipping history record."
                )
            return

        if result.status == "exists":
            existing = {item.get("file_path") for item in load_history()}
            if str(Path(result.file_path).resolve()) in existing:
                return

        title = self.summary.title if self.summary else (result.filename or "Download")
        channel = self.summary.channel if self.summary else ""
        duration = (
            self.download_clip.duration_seconds
            if self.download_clip is not None
            else (self.summary.duration if self.summary else None)
        )
        video_id = (self.info or {}).get("id", "")

        add_history_entry(
            title=title,
            file_path=result.file_path,
            kind=self.download_kind,
            quality=self._quality_description(),
            channel=channel,
            video_id=video_id,
            duration=duration,
            platform=detect_platform(self.url) if self.url else "",
            thumbnail_bytes=self._thumb_data,
        )
        self.refresh_history()

    def on_download_done(self, result):
        self.last_folder = result.folder
        sub_err = getattr(result, "subtitle_error", None)
        sub_path = getattr(result, "subtitle_path", None)
        sub_paths = list(getattr(result, "subtitle_paths", None) or ([] if sub_path is None else [sub_path]))
        sub_errors = list(getattr(result, "subtitle_errors", None) or [])
        embedded = list(getattr(result, "embedded_subtitles", None) or [])
        embed_err = getattr(result, "embed_error", None)

        failure_lines = [f"{lbl}: {msg}" for lbl, msg in sub_errors]
        if embed_err:
            failure_lines.append(embed_err)
        if not failure_lines and sub_err:
            failure_lines.append(sub_err)
        failure_summary = "; ".join(failure_lines)

        def _sub_success_note():
            parts = []
            if sub_paths:
                names = ", ".join(p.name for p in sub_paths[:2])
                if len(sub_paths) > 2:
                    names += f", +{len(sub_paths) - 2}"
                parts.append(names)
            if embedded:
                parts.append(f"{len(embedded)} embedded")
            return f" (+ {' · '.join(parts)})" if parts else ""

        if result.status == "completed":
            if self.download_kind == "subtitles":
                count = len(sub_paths)
                names = ", ".join(p.name for p in sub_paths[:2])
                if count > 2:
                    names += f", +{count - 2}"
                if failure_summary:
                    self.show_status(
                        f"✔ Saved {count} subtitle file(s) ({names}), but {len(failure_lines)} failed: {failure_summary}",
                        "warning",
                    )
                    self.diagnostics_button.show()
                    notify("Subtitles partially downloaded", self.summary.title)
                else:
                    self.show_status(
                        f"✔ Downloaded {count} subtitle file(s): {names}",
                        "success",
                    )
                    notify("Subtitles downloaded", self.summary.title)
            elif failure_summary:
                ok_note = _sub_success_note()
                self.show_status(
                    f"✔ Video downloaded{ok_note}, but subtitles failed: {failure_summary}",
                    "warning",
                )
                self.diagnostics_button.show()
                notify("Download complete (subtitles failed)", self.summary.title)
            else:
                self.show_status(
                    f"✔ Download complete{_sub_success_note()}", "success"
                )
                notify("Download complete", self.summary.title)
            self.remember_choice()
            self._record_single_history(result)

        elif result.status == "exists":
            if self.download_kind == "subtitles":
                self.show_status(
                    f"Already downloaded: {len(sub_paths)} subtitle file(s)", "warning"
                )
            elif failure_summary:
                self.show_status(
                    f"Video already saved ({result.filename}){_sub_success_note()}, but subtitles failed: {failure_summary}",
                    "warning",
                )
                self.diagnostics_button.show()
            else:
                self.show_status(
                    f"Already downloaded: {result.filename}{_sub_success_note()}",
                    "warning",
                )
            self._record_single_history(result)

        else:
            if self.download_kind == "subtitles" and sub_paths:
                self.show_status(
                    f"Subtitle download cancelled ({len(sub_paths)} file(s) saved).",
                    "warning",
                )
                self._record_single_history(result)
            elif getattr(result, "file_path", None) is not None:
                self.show_status(
                    f"Video saved{_sub_success_note()}, but subtitle download was cancelled.",
                    "warning",
                )
                self._record_single_history(result)
            else:
                self.show_status("Download cancelled.", "warning")

        self.set_state("done")

    def on_playlist_done(self, result):
        self.last_folder = result.folder
        self.failed_items = result.failed

        for item in getattr(result, "completed_items", ()):
            entry_thumb_bytes = None
            vid = item.get("video_id")
            if self.playlist is not None and vid:
                for p_entry in self.playlist.entries:
                    if p_entry.get("id") == vid:
                        t_url = self._entry_preview_url(p_entry)
                        if t_url and t_url in self._preview_cache:
                            entry_thumb_bytes = self._preview_cache[t_url]
                        break
            add_history_entry(
                title=item.get("title"),
                file_path=item.get("file_path"),
                kind=item.get("kind"),
                quality=item.get("quality", ""),
                video_id=vid or "",
                duration=item.get("duration"),
                platform=detect_platform(self.url) if self.url else "",
                thumbnail_bytes=entry_thumb_bytes or self._thumb_data,
            )
        if getattr(result, "completed_items", None):
            self.refresh_history()

        summary_text = (
            f"{result.completed} completed, "
            f"{result.skipped} already downloaded, "
            f"{len(result.failed)} failed."
        )

        if result.cancelled:
            self.show_status(f"Playlist cancelled — {summary_text}", "warning")
        elif result.failed and result.completed == 0:
            self.show_status(f"Playlist failed — {summary_text}", "error")
        elif result.failed:
            self.show_status(
                f"Playlist finished with errors — {summary_text}", "warning"
            )
        else:
            self.show_status(f"✔ Playlist complete — {summary_text}", "success")

        if result.completed:
            notify(
                "Playlist finished",
                f"{result.completed} of {result.total} downloaded",
            )
            self.remember_choice()

        if result.failed:
            self.diagnostics_button.show()

        self.set_state("done")

    def on_download_failed(self, message):
        self.show_status(message, "error")
        self.set_state("ready")
        if hasattr(self, "format_list"):
            self._invalidate_layout_tree(self.right_options_card)
            self.format_list.doItemsLayout()
            self.format_list.updateGeometries()

    def show_failures(self):
        if not self.failed_items:
            return

        lines = [
            f"• {title}\n   {reason}"
            for title, reason in self.failed_items
        ]

        QMessageBox.warning(
            self, "Failed Playlist Items", "\n\n".join(lines)
        )

    # ----- folder ---------------------------------------------------------

    def choose_folder(self):
        chosen = QFileDialog.getExistingDirectory(
            self, "Choose download folder", str(get_download_dir())
        )

        if not chosen:
            return

        try:
            folder = save_download_dir(chosen)
        except (OSError, ValueError) as error:
            self.show_status(f"Could not use that folder: {error}", "error")
            return

        self.folder_label.setText(str(folder))
        if hasattr(self, "settings_folder_label"):
            self.settings_folder_label.setText(str(folder))

    def open_folder(self):
        if self.last_folder is not None:
            QDesktopServices.openUrl(
                QUrl.fromLocalFile(str(self.last_folder))
            )

    # ----- history --------------------------------------------------------

    def show_page(self, page):
        self._active_page = page
        is_history = page == "history"
        is_settings = page == "settings"
        if is_history:
            target = self.history_scroll
        elif is_settings:
            target = self.settings_scroll
        else:
            target = self.scroll_area
        self.pages.setCurrentWidget(target)

        for btn, checked in (
            (self.nav_downloader_btn, not is_history and not is_settings),
            (self.nav_history_btn, is_history),
            (self.nav_settings_btn, is_settings),
            (self.narrow_nav_downloader_btn, not is_history and not is_settings),
            (self.narrow_nav_history_btn, is_history),
            (self.narrow_nav_settings_btn, is_settings),
        ):
            btn.blockSignals(True)
            btn.setChecked(checked)
            btn.blockSignals(False)

        if is_history:
            self.refresh_history()
            self._invalidate_layout_tree(self.history_page)
            self.history_scroll.verticalScrollBar().setValue(0)
        elif is_settings:
            self._invalidate_layout_tree(self.settings_page)
        else:
            self._invalidate_layout_tree(self.scroll_content)
        if hasattr(self, "sidebar_history_badge"):
            self.sidebar_history_badge.setProperty("muted", "false" if is_history else "true")
            repolish(self.sidebar_history_badge)
        self._refresh_ui_icons()

    def _refresh_ui_icons(self):
        c = get_gui_palette(self.active_theme, accent=self.accent_mode)
        acc = c["accent"]
        sec = c["text_secondary"]
        mut = c["text_muted"]
        fg = c["accent_text"]
        s = getattr(self, "_ui_scale", 1.0)
        is_std = s <= 1.01
        is_xl = s >= 1.2
        ico_nav = 16 if is_std else (18 if not is_xl else 20)
        ico_sm = 15 if is_std else (16 if not is_xl else 18)
        ico_xs = 14 if is_std else (15 if not is_xl else 17)
        ico_drop = 18 if is_std else (20 if not is_xl else 22)

        if hasattr(self, "nav_downloader_btn"):
            self.nav_downloader_btn.setIcon(
                make_ui_icon("download", acc if self.nav_downloader_btn.isChecked() else sec, ico_nav)
            )
            self.nav_history_btn.setIcon(
                make_ui_icon("history", acc if self.nav_history_btn.isChecked() else sec, ico_nav)
            )
            self.nav_settings_btn.setIcon(
                make_ui_icon("settings", acc if self.nav_settings_btn.isChecked() else sec, ico_nav)
            )
        if hasattr(self, "sidebar_ig_btn"):
            self.sidebar_ig_btn.setIcon(make_ui_icon("shield", sec, ico_sm))
        if hasattr(self, "sidebar_updates_btn"):
            self.sidebar_updates_btn.setIcon(make_ui_icon("refresh", sec, ico_sm))
        if hasattr(self, "sidebar_theme_btn"):
            t_icon = "sun" if self.theme_mode == "light" else ("auto" if self.theme_mode == "system" else "moon")
            self.sidebar_theme_btn.setIcon(make_ui_icon(t_icon, sec, ico_sm))
        if hasattr(self, "narrow_ig_btn"):
            ig_active = bool(get_ig_browser())
            self.narrow_ig_btn.setIcon(make_ui_icon("shield", acc if ig_active else sec, ico_sm))
        if hasattr(self, "narrow_theme_btn"):
            t_icon = "sun" if self.theme_mode == "light" else ("auto" if self.theme_mode == "system" else "moon")
            self.narrow_theme_btn.setIcon(make_ui_icon(t_icon, sec, ico_sm))
        if hasattr(self, "clip_icon_lbl"):
            self.clip_icon_lbl.setPixmap(make_ui_icon("scissors", acc, ico_xs).pixmap(ico_xs, ico_xs))
        if hasattr(self, "ig_button"):
            self.ig_button.setIcon(make_ui_icon("shield", acc, ico_nav))
        if hasattr(self, "update_button"):
            self.update_button.setIcon(make_ui_icon("refresh", acc, ico_nav))
        if hasattr(self, "settings_logs_btn"):
            self.settings_logs_btn.setIcon(make_ui_icon("file", sec, ico_nav))
        if hasattr(self, "about_button"):
            self.about_button.setIcon(make_ui_icon("info", sec, ico_nav))
        if hasattr(self, "paste_button"):
            self.paste_button.setIcon(make_ui_icon("clipboard", acc, ico_sm))
        if hasattr(self, "fetch_button"):
            has_media = self.state in ("ready", "downloading", "done")
            self.fetch_button.setIcon(make_ui_icon("arrow_right", c["text"] if has_media else fg, ico_sm))
        if hasattr(self, "download_button"):
            self.download_button.setIcon(make_ui_icon("download", fg, ico_nav))
            self.download_button.setIconSize(QSize(ico_nav, ico_nav))
        if hasattr(self, "drop_icon_box"):
            self.drop_icon_box.setIcon(make_ui_icon("upload", acc, ico_drop))
        if hasattr(self, "video_radio"):
            is_mixed = (
                self.mode == "playlist"
                and self.playlist is not None
                and is_mixed_playlist_entries(self.playlist.entries)
            )
            self.video_radio.setIcon(
                make_ui_icon("layers" if is_mixed else "video", acc if self.video_radio.isChecked() else sec, ico_sm)
            )
            self.audio_radio.setIcon(
                make_ui_icon("audio", acc if self.audio_radio.isChecked() else sec, ico_sm)
            )
            self.image_radio.setIcon(
                make_ui_icon("image", acc if self.image_radio.isChecked() else sec, ico_sm)
            )
        if hasattr(self, "_url_link_action"):
            self._url_link_action.setIcon(make_ui_icon("link", mut, ico_sm))
        if hasattr(self, "clipboard_dismiss_btn"):
            self.clipboard_dismiss_btn.setIcon(make_ui_icon("close", sec, ico_xs))
        if hasattr(self, "_history_search_action"):
            self._history_search_action.setIcon(make_ui_icon("search", mut, ico_xs))

    def set_history_filter(self, kind):
        self._history_filter = kind
        for key, btn in self.history_filter_buttons.items():
            btn.blockSignals(True)
            btn.setChecked(key == kind)
            btn.blockSignals(False)
        self.refresh_history()

    def _refresh_recent_tiles(self, all_entries):
        while self.recent_rows_layout.count():
            child = self.recent_rows_layout.takeAt(0)
            widget = child.widget()
            if widget is not None:
                widget.hide()
                widget.setParent(None)
                widget.deleteLater()

        recent = all_entries[:3]
        self.recent_section.setVisible(bool(recent))
        s = getattr(self, "_ui_scale", 1.0)
        is_std = s <= 1.01
        is_xl = s >= 1.2
        thumb_w, thumb_h = (64, 38) if is_std else ((78, 46) if not is_xl else (96, 54))
        play_h = 30 if is_std else (34 if not is_xl else 38)
        folder_w, folder_h = (30, 28) if is_std else ((34, 32) if not is_xl else (38, 36))
        play_ico = 11 if is_std else (12 if not is_xl else 14)
        folder_ico = 13 if is_std else (14 if not is_xl else 16)
        pad_x = 14 if is_std else int(round(14 * s))
        pad_y = 10 if is_std else int(round(10 * s))
        for entry in recent:
            tile = QFrame()
            tile.setObjectName("recentTile")
            row = QHBoxLayout(tile)
            row.setContentsMargins(pad_x, pad_y, pad_x, pad_y)
            row.setSpacing(12 if is_std else int(round(12 * s)))

            file_exists = Path(entry.get("file_path", "")).is_file()
            thumb_lbl = QLabel()
            thumb_lbl.setFixedSize(thumb_w, thumb_h)
            thumb_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            t_path = entry.get("thumbnail_path") or ""
            pix = QPixmap()
            if t_path and Path(t_path).is_file() and pix.load(t_path):
                thumb_lbl.setPixmap(rounded_pixmap(pix, QSize(thumb_w, thumb_h), radius=6))
            else:
                thumb_lbl.setObjectName("historyThumbFallback")
                thumb_lbl.setText(str(entry.get("kind", "video")).upper()[:3])
            row.addWidget(thumb_lbl)

            text_col = QVBoxLayout()
            text_col.setSpacing(2 if is_std else 4)
            t_lbl = ElidedLabel(
                entry.get("title") or "Untitled",
                object_name="formatTitle",
                elide_mode=Qt.TextElideMode.ElideRight,
            )
            meta = " · ".join(
                p for p in (
                    entry.get("platform"),
                    entry.get("quality"),
                    format_file_size(entry["size"]) if entry.get("size") else "",
                ) if p
            )
            m_lbl = ElidedLabel(
                meta,
                object_name="formatDetail",
                elide_mode=Qt.TextElideMode.ElideRight,
            )
            text_col.addWidget(t_lbl)
            text_col.addWidget(m_lbl)
            row.addLayout(text_col, 1)

            c = get_gui_palette(getattr(self, "active_theme", "dark"), accent=getattr(self, "accent_mode", "red"))
            play_btn = QPushButton("Play")
            play_btn.setObjectName("compactBtn")
            play_btn.setIcon(make_ui_icon("play", c["text"] if file_exists else c["disabled_text"], play_ico))
            play_btn.setIconSize(QSize(play_ico, play_ico))
            play_btn.setFixedHeight(play_h)
            play_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            play_btn.setEnabled(file_exists)
            play_btn.clicked.connect(lambda _c=False, e=entry: self.play_history_entry(e))
            row.addWidget(play_btn)

            folder_btn = QPushButton()
            folder_btn.setObjectName("compactBtn")
            folder_btn.setIcon(make_ui_icon("folder", c["text_secondary"], folder_ico))
            folder_btn.setIconSize(QSize(folder_ico, folder_ico))
            folder_btn.setFixedSize(folder_w, folder_h)
            folder_btn.setToolTip("Open containing folder")
            folder_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            folder_btn.setEnabled(
                file_exists or Path(entry.get("file_path", "")).parent.is_dir()
            )
            folder_btn.clicked.connect(lambda _c=False, e=entry: self.reveal_history_entry(e))
            row.addWidget(folder_btn)
            self.recent_rows_layout.addWidget(tile)

    def refresh_history(self):
        if hasattr(self, "sidebar_incognito_pill"):
            self.sidebar_incognito_pill.setVisible(get_incognito_mode())
        all_entries = load_history()
        self._refresh_recent_tiles(all_entries)
        total_count = len(all_entries)
        self.nav_history_btn.setText(
            f"History ({total_count})" if total_count else "History"
        )
        if hasattr(self, "sidebar_history_badge"):
            self.sidebar_history_badge.hide()
        if hasattr(self, "narrow_nav_history_btn"):
            self.narrow_nav_history_btn.setText(
                f"History ({total_count})" if total_count else "History"
            )
        self.clear_history_button.setEnabled(total_count > 0)

        query = self.history_search.text().strip().lower()
        filtered = []
        for entry in all_entries:
            if (
                self._history_filter != "all"
                and entry.get("kind") != self._history_filter
            ):
                continue
            if query:
                haystack = " ".join([
                    entry.get("title", ""),
                    entry.get("channel", ""),
                    entry.get("quality", ""),
                ]).lower()
                if query not in haystack:
                    continue
            filtered.append(entry)

        shown = len(filtered)
        total_bytes = sum(
            int(e.get("size") or 0)
            for e in all_entries
            if isinstance(e.get("size"), (int, float))
        )
        size_note = f"  ·  {format_file_size(total_bytes)}" if total_bytes > 0 else ""
        self.history_count_label.setText(
            f"{shown} of {total_count} items{size_note}"
            if (query or self._history_filter != "all") and total_count
            else f"{total_count} {'item' if total_count == 1 else 'items'}{size_note}"
        )

        pal = get_gui_palette(getattr(self, "active_theme", "dark"), accent=getattr(self, "accent_mode", "red"))
        s = getattr(self, "_ui_scale", 1.0)
        min_row_h = 68 if s <= 1.01 else int(round(68 * s))
        self.history_list.clear()
        for entry in filtered:
            item = QListWidgetItem()
            item.setData(Qt.ItemDataRole.UserRole, entry)
            row_widget = HistoryRowWidget(
                entry,
                on_play=self.play_history_entry,
                on_remove=self.remove_history_item,
                on_reveal=self.reveal_history_entry,
                narrow=self._is_narrow,
                palette=pal,
                scale=s,
            )
            item.setSizeHint(
                QSize(0, max(min_row_h, row_widget.sizeHint().height() + 6))
            )
            self.history_list.addItem(item)
            self.history_list.setItemWidget(item, row_widget)

        has_rows = shown > 0
        self.history_table_card.setVisible(has_rows)
        self.history_list.setVisible(has_rows)
        self.history_empty_card.setVisible(not has_rows)
        self._sync_history_list_layout()

        if not total_count:
            self.history_empty_title.setText("No downloads yet")
            if get_incognito_mode():
                self.history_empty_body.setText(
                    "Incognito mode is currently on in Settings, so new downloads "
                    "are not being recorded in History."
                )
            else:
                self.history_empty_body.setText(
                    "Videos, audio tracks, and images you download will appear here "
                    "so you can play or manage them anytime."
                )
        elif not has_rows:
            self.history_empty_title.setText("No matching items")
            self.history_empty_body.setText(
                "Try clearing your search or switching the format filter above."
            )

    def on_history_item_activated(self, item):
        entry = item.data(Qt.ItemDataRole.UserRole)
        if entry:
            self.play_history_entry(entry)

    def play_history_entry(self, entry):
        path = Path(entry.get("file_path", ""))
        if not path.is_file():
            QMessageBox.warning(
                self,
                "File Not Found",
                f"The file is no longer at:\n{path}\n\n"
                "You can remove this entry from your history.",
            )
            self.refresh_history()
            return

        QDesktopServices.openUrl(QUrl.fromLocalFile(str(path)))

    def reveal_history_entry(self, entry):
        path = Path(entry.get("file_path", ""))
        if not path.exists() and not path.parent.is_dir():
            QMessageBox.warning(
                self,
                "Folder Not Found",
                f"Neither the file nor its folder exists:\n{path}",
            )
            return
        reveal_file(path)

    def remove_history_item(self, entry):
        title = entry.get("title") or "this item"
        path = Path(entry.get("file_path", ""))
        file_exists = path.is_file()

        box = QMessageBox(self)
        box.setWindowTitle("Remove from History")
        box.setIcon(QMessageBox.Icon.Question)
        box.setText(f"Remove \"{title}\" from download history?")

        delete_check = None
        if file_exists:
            box.setInformativeText(f"File: {path.name}")
            delete_check = QCheckBox("Also delete the downloaded file from disk")
            box.setCheckBox(delete_check)

        remove_btn = box.addButton("Remove", QMessageBox.ButtonRole.AcceptRole)
        box.addButton(QMessageBox.StandardButton.Cancel)
        box.setDefaultButton(remove_btn)
        box.exec()

        if box.clickedButton() is not remove_btn:
            return

        delete_file = bool(delete_check and delete_check.isChecked())
        remove_history_entry(entry.get("id"), delete_file=delete_file)
        self.refresh_history()

    def refresh_ig_button(self):
        browser = get_ig_browser()
        c = get_gui_palette(getattr(self, "active_theme", "dark"), accent=getattr(self, "accent_mode", "red"))
        if browser:
            self.ig_button.setText(f"IG / FB Access\n{browser.title()} (local)")
            if hasattr(self, "sidebar_ig_btn"):
                self.sidebar_ig_btn.setText(f"IG / FB · {browser.title()}")
            if hasattr(self, "narrow_ig_btn"):
                self.narrow_ig_btn.setText("")
                self.narrow_ig_btn.setIcon(make_ui_icon("shield", c["accent"], 15))
                self.narrow_ig_btn.setToolTip(f"IG / FB Access · {browser.title()} (local)")
        else:
            self.ig_button.setText("IG / FB Access\nNone (public only)")
            if hasattr(self, "sidebar_ig_btn"):
                self.sidebar_ig_btn.setText("IG / FB Access")
            if hasattr(self, "narrow_ig_btn"):
                self.narrow_ig_btn.setText("")
                self.narrow_ig_btn.setIcon(make_ui_icon("shield", c["text_secondary"], 15))
                self.narrow_ig_btn.setToolTip("IG / FB Private Access")
        self.ig_button.setObjectName("utilityCard")
        repolish(self.ig_button)

    def open_instagram_access(self):
        if self.state in ("fetching", "downloading"):
            return
        dlg = InstagramAccessDialog(self)
        accepted = dlg.exec() == QDialog.DialogCode.Accepted
        self.refresh_ig_button()
        if accepted and dlg.parsed_info is not None:
            parsed_info = dlg.parsed_info
            self.url = dlg.parsed_url
            self.url_input.setText(self.url)
            self.failed_items = []
            self.show_status("Preparing extracted media…")
            self.set_state("fetching")
            task = self.start_task(
                lambda _thread: _package_single_or_carousel(parsed_info)
            )
            task.done.connect(self.on_fetched)
            task.failed.connect(self.on_fetch_failed)
            task.start()

    def clear_all_history(self):
        entries = load_history()
        if not entries:
            return

        box = QMessageBox(self)
        box.setWindowTitle("Clear History")
        box.setIcon(QMessageBox.Icon.Warning)
        box.setText(
            f"Clear all {len(entries)} item{'s' if len(entries) != 1 else ''} "
            "from download history?"
        )

        any_files = any(
            Path(item.get("file_path", "")).is_file() for item in entries
        )
        delete_check = None
        if any_files:
            box.setInformativeText(
                "You can choose whether to keep or delete the downloaded media files."
            )
            delete_check = QCheckBox(
                "Also delete all downloaded media files from disk"
            )
            box.setCheckBox(delete_check)

        clear_btn = box.addButton(
            "Clear All", QMessageBox.ButtonRole.DestructiveRole
        )
        box.addButton(QMessageBox.StandardButton.Cancel)
        box.setDefaultButton(QMessageBox.StandardButton.Cancel)
        box.exec()

        if box.clickedButton() is not clear_btn:
            return

        delete_files = bool(delete_check and delete_check.isChecked())
        clear_history(delete_files=delete_files)
        self.refresh_history()

    # ----- yt-dlp & app updates -------------------------------------------

    def refresh_update_badge(self):
        count = (1 if self._available_ytdlp_version else 0) + (
            1 if (self._available_app_update and self._available_app_update.available) else 0
        )
        if count > 0:
            self.update_button.setText(f"Updates ({count})\nNew version available")
            self.update_button.setProperty("updateAvailable", "true")
            self.nav_settings_btn.setText(f"Settings ({count})")
            if hasattr(self, "narrow_nav_settings_btn"):
                self.narrow_nav_settings_btn.setText(f"Settings ({count})")
            if hasattr(self, "sidebar_updates_btn"):
                self.sidebar_updates_btn.setText(f"Updates ({count})")
                self.sidebar_updates_btn.setProperty("updateAvailable", "true")
                repolish(self.sidebar_updates_btn)
            if hasattr(self, "sidebar_update_dot"):
                self.sidebar_update_dot.show()
            tips = []
            if self._available_app_update and self._available_app_update.available:
                tips.append(f"Zardit {self._available_app_update.tag_name}")
            if self._available_ytdlp_version:
                tips.append(f"yt-dlp {self._available_ytdlp_version}")
            self.update_button.setToolTip("Updates available: " + " · ".join(tips))
        else:
            self.update_button.setText(f"Updates\nv{APP_VERSION} · yt-dlp PyPI")
            self.update_button.setProperty("updateAvailable", "false")
            self.nav_settings_btn.setText("Settings")
            if hasattr(self, "narrow_nav_settings_btn"):
                self.narrow_nav_settings_btn.setText("Settings")
            if hasattr(self, "sidebar_updates_btn"):
                self.sidebar_updates_btn.setText("Updates")
                self.sidebar_updates_btn.setProperty("updateAvailable", "false")
                repolish(self.sidebar_updates_btn)
            if hasattr(self, "sidebar_update_dot"):
                self.sidebar_update_dot.hide()
            self.update_button.setToolTip("Check for Zardit app and yt-dlp engine updates")
        repolish(self.update_button)

    def _notify_app_update_os(self, info):
        app = QApplication.instance()
        if app is not None and app.platformName() == "offscreen":
            return
        title = (
            f"{APP_NAME} {info.tag_name} update ready"
            if info.same_tag_hotfix
            else f"{APP_NAME} {info.tag_name} is available"
        )
        msg = "Click Updates inside Zardit to verify and install."
        notify(title, msg)
        if sys.platform == "win32" and QSystemTrayIcon.isSystemTrayAvailable():
            try:
                if not hasattr(self, "_update_tray"):
                    self._update_tray = QSystemTrayIcon(load_app_icon(), self)
                    self._update_tray.show()
                self._update_tray.showMessage(title, msg, QSystemTrayIcon.MessageIcon.Information, 6000)
            except Exception:
                pass

    def sync_app_update_state(self, info):
        if info and info.available:
            self._available_app_update = info
            if info.same_tag_hotfix:
                label = f"Updated build available for {APP_NAME} {info.tag_name} (SHA-256 verified)."
            else:
                label = f"{APP_NAME} {info.tag_name} is available (currently v{info.current_version})."
            self.app_update_banner_label.setText(label)
            self.app_update_action_btn.setText(
                "Download" if info.install_mode in ("linux_appimage", "source") else "Update"
            )
            self.app_update_banner.show()
        else:
            self._available_app_update = None
            self.app_update_banner.hide()
        self.refresh_update_badge()

    def on_app_update_available(self, info):
        self.sync_app_update_state(info)
        if info and info.available:
            self._notify_app_update_os(info)

    def _on_banner_update_clicked(self):
        if self._available_app_update:
            self.open_updates_dialog()

    def dismiss_app_update_banner(self):
        info = self._available_app_update
        if info:
            app_updater.dismiss_cached_update(
                asset_sha256=info.asset.sha256 if info.asset else "",
                latest_version=info.latest_version,
            )
        self.app_update_banner.hide()

    def open_updates_dialog(self):
        dlg = UpdatesDialog(self, app_info=self._available_app_update)
        dlg.exec()

    def install_app_update_flow(self, info):
        if self.state in ("fetching", "downloading"):
            self.show_status("Wait for the current download to finish before updating.", "warning")
            return
        progress = self.open_progress(f"Downloading {APP_NAME} {info.tag_name}…")
        progress.setWindowTitle(f"Update {APP_NAME}")

        def job(thread):
            return app_updater.install_app_update(
                info=info,
                report=lambda text: thread.message.emit(text, "info"),
            )

        task = self.start_task(job, background=True)
        task.message.connect(lambda text, _level: progress.setLabelText(text))
        task.done.connect(lambda result: self._on_app_update_installed(progress, info, result))
        task.failed.connect(lambda msg: self.on_update_failed(progress, msg))
        task.start()

    def _on_app_update_installed(self, progress, info, result):
        progress.close()
        action, path = result
        self._available_app_update = None
        self.app_update_banner.hide()
        self.refresh_update_badge()

        if action == "installer_launched":
            self.show_status("✔ Verified installer launched. Completing upgrade…", "success")
            self.close()
            app = QApplication.instance()
            if app is not None:
                app.quit()
        elif action == "portable_updating":
            self.show_status("✔ Verified portable update staged. Restarting…", "success")
            self.close()
            app = QApplication.instance()
            if app is not None:
                app.quit()
        elif action == "appimage_updating":
            self.show_status("✔ Verified AppImage update staged. Restarting…", "success")
            self.close()
            app = QApplication.instance()
            if app is not None:
                app.quit()
        else:
            QMessageBox.information(
                self,
                f"{APP_NAME} Update Downloaded",
                f"Verified package saved to:\n{path}\n\n"
                f"Release: {info.tag_name}",
            )
            self.show_status(f"✔ Verified update saved: {path}", "success")

    def on_update_available(self, version):
        self._available_ytdlp_version = version
        self.refresh_update_badge()

    def open_progress(self, text):
        dialog = QProgressDialog(text, "", 0, 0, self)
        dialog.setWindowTitle("Update yt-dlp")
        dialog.setCancelButton(None)
        dialog.setWindowModality(Qt.WindowModality.WindowModal)
        dialog.setMinimumDuration(0)
        dialog.setAutoClose(False)
        dialog.setAutoReset(False)
        dialog.show()

        return dialog

    def update_ytdlp(self):
        if self.state in ("fetching", "downloading"):
            return

        progress = self.open_progress("Checking for updates…")

        task = self.start_task(lambda thread: updater.check_for_update(), background=True)
        task.done.connect(lambda info: self.on_update_checked(progress, info))
        task.failed.connect(
            lambda message: self.on_update_failed(progress, message)
        )
        task.start()

    def on_update_failed(self, progress, message):
        progress.close()
        self.show_status(message, "error")

    def on_update_checked(self, progress, info):
        progress.close()

        if not info.available:
            self._available_ytdlp_version = None
            self.refresh_update_badge()

        box = QMessageBox(self)
        box.setWindowTitle("Update yt-dlp")

        daily = QCheckBox("Check for updates once a day")
        daily.setChecked(updater.auto_check_enabled())
        box.setCheckBox(daily)

        install_button = restart_button = builtin_button = None

        if info.available:
            box.setIcon(QMessageBox.Icon.Question)
            box.setText(f"yt-dlp {info.latest} is available.")
            box.setInformativeText(
                f"You have {info.current}. Download and install the update?"
            )
            install_button = box.addButton(
                "Update", QMessageBox.ButtonRole.AcceptRole
            )
            box.addButton("Not now", QMessageBox.ButtonRole.RejectRole)

        elif info.pending_restart:
            box.setIcon(QMessageBox.Icon.Information)
            box.setText("An update is already installed.")
            box.setInformativeText(
                f"yt-dlp {info.installed} will be used after the app restarts."
            )
            restart_button = box.addButton(
                "Restart now", QMessageBox.ButtonRole.AcceptRole
            )
            box.addButton("Later", QMessageBox.ButtonRole.RejectRole)

        else:
            box.setIcon(QMessageBox.Icon.Information)
            box.setText("yt-dlp is up to date.")
            box.setInformativeText(f"Version {info.current}")
            box.addButton(QMessageBox.StandardButton.Ok)

            if updater.update_active():
                builtin_button = box.addButton(
                    "Use the built-in version",
                    QMessageBox.ButtonRole.ActionRole,
                )

        box.exec()
        updater.set_auto_check(daily.isChecked())

        clicked = box.clickedButton()

        if install_button is not None and clicked is install_button:
            self.install_update(info)

        elif restart_button is not None and clicked is restart_button:
            self.restart_app()

        elif builtin_button is not None and clicked is builtin_button:
            updater.remove_update()
            self.show_status(
                "The built-in yt-dlp will be used after the app restarts."
            )

    def install_update(self, info):
        progress = self.open_progress("Starting the update…")

        def job(thread):
            return updater.install_update(
                report=lambda text: thread.message.emit(text, "info"),
                info=info,
            )

        task = self.start_task(job, background=True)
        task.message.connect(lambda text, level: progress.setLabelText(text))
        task.done.connect(
            lambda version: self.on_update_installed(progress, version)
        )
        task.failed.connect(
            lambda message: self.on_update_failed(progress, message)
        )
        task.start()

    def on_update_installed(self, progress, version):
        progress.close()
        self._available_ytdlp_version = None
        self.refresh_update_badge()
        self.show_status(
            f"✔ yt-dlp {version} is installed. Restart the app to use it.",
            "success",
        )

        answer = QMessageBox.question(
            self,
            "Update yt-dlp",
            f"yt-dlp {version} is installed.\n\n"
            "Restart the app now to use it?",
        )

        if answer == QMessageBox.StandardButton.Yes:
            self.restart_app()

    def show_about(self):
        dialog = AboutDialog(self)
        dialog.exec()

    def restart_app(self):
        if updater.restart():
            self.close()
        else:
            self.show_status(
                "Couldn't restart automatically. "
                "Please start the app again yourself.",
                "warning",
            )

    # ----- closing --------------------------------------------------------

    def closeEvent(self, event):
        self._save_current_playlist_selection()
        app = QApplication.instance()
        if app is not None:
            try:
                app.styleHints().colorSchemeChanged.disconnect(
                    self.on_system_theme_changed
                )
            except (RuntimeError, TypeError):
                pass

        task = self.task

        if task is not None and task.isRunning():
            if self.state == "downloading":
                answer = QMessageBox.question(
                    self,
                    APP_NAME,
                    "A download is in progress. Cancel it and quit?",
                )

                if answer != QMessageBox.StandardButton.Yes:
                    event.ignore()
                    return

                if self.cancel_event is not None:
                    self.cancel_event.set()

            # Fetching can't be cancelled, so stop listening to it, hide the
            # window and let the task finish in the background.
            task.detach()
            self.hide()

            if not task.wait(CLOSE_WAIT_MS):
                # Stuck (for example, no network). Stopping it abruptly is
                # acceptable because the program is exiting.
                task.terminate()
                task.wait(2000)

        for aux in list(self._aux_tasks):
            if aux is not None and aux.isRunning():
                aux.detach()
                if not aux.wait(1500):
                    aux.terminate()
                    aux.wait(500)

        if hasattr(self, "_update_tray"):
            try:
                self._update_tray.hide()
            except Exception:
                pass
        event.accept()


def _set_windows_app_id():
    """Give Zardit its own Windows taskbar identity and icon."""

    if sys.platform != "win32":
        return
    try:
        import ctypes

        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID(
            f"Cptmaverick22.{APP_NAME}.{APP_VERSION}"
        )
    except (AttributeError, OSError):
        pass


def main():
    setup_logging()
    _set_windows_app_id()
    app = QApplication(sys.argv)
    app.setStyle("Fusion")
    fams = load_bundled_fonts()
    if fams.get("sans"):
        ui_font = QFont(fams["sans"], 10)
        ui_font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
        ui_font.setHintingPreference(_preferred_font_hinting())
        app.setFont(ui_font)
    app.setApplicationName(APP_NAME)
    app.setDesktopFileName(APP_SLUG)
    icon = load_app_icon()
    if not icon.isNull():
        app.setWindowIcon(icon)

    window = MainWindow()
    window.show()

    sys.exit(app.exec())


if __name__ == "__main__":
    main()
