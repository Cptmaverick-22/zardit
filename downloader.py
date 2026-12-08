"""Download logic for Zardit.

This module never prints and never asks questions. Interfaces (terminal, GUI)
pass in a Reporter to receive progress and messages, and a threading.Event
to cancel a download.
"""

from __future__ import annotations

import copy
import hashlib
import json
import logging
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
from concurrent.futures import Future, ThreadPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import urlparse
import urllib.request

import yt_dlp
from yt_dlp.utils import DownloadError as _YtdlpDownloadError
from yt_dlp.utils import UnavailableVideoError

_ORIG_URLOPEN = urllib.request.urlopen

from config import (
    AUDIO_BITRATES,
    AUDIO_CHOICES,
    IMAGE_FORMATS,
    ORIGINAL_AUDIO,
    ORIGINAL_IMAGE,
    PLAYLIST_QUALITIES,
    get_download_dir,
    get_ig_browser,
)
from zardit_core.errors import (
    ANSI_PATTERN,
    DISK_FULL,
    NAME_TOO_LONG,
    NO_PERMISSION,
    DownloadCancelled,
    DownloadError,
    PlaylistLinkError,
    friendly_error as _core_friendly_error,
)
from zardit_core.formats import (
    _DIRECT_IMAGE_EXTS,
    _IMAGE_FORMAT_META,
    _IMAGE_MIME_TO_EXT,
    IMAGE_MAX_BYTES,
    NOTE_PATTERN,
    SUBTITLE_DELIVERIES,
    SUBTITLE_DELIVERY_BOTH,
    SUBTITLE_DELIVERY_EMBED,
    SUBTITLE_DELIVERY_SEPARATE,
    SUBTITLE_TEXT_EXTS,
    SubtitleTrack,
    _image_ext_from_url,
    _make_image_info,
    _subtitle_url_is_hls,
    _subtitle_url_is_translated,
    convert_vtt_to_srt,
    extract_subtitle_tracks,
    format_clip_timestamp,
    iso639_2_code,
    normalize_subtitle_selections,
    parse_clip_range,
    parse_og_meta,
    resolution_label,
    subtitle_availability_summary,
    subtitle_selection_summary,
    subtitle_track_display,
    subtitle_track_type_label,
    trim_srt_to_range,
)
from zardit_core.facebook import fetch_facebook_media
from zardit_core.instagram import (
    _THREADS_DASH_RE,
    _THREADS_DIMS_RE,
    _THREADS_HEADERS,
    _THREADS_MEDIA_HEADERS,
    _THREADS_VIDEO_URL_RE,
    _THREADS_VIDEO_VERSIONS_RE,
    _decode_json_str,
    _ig_best_candidate_from_obj,
    _ig_formats_from_media_item,
    _parse_meta_dash_manifest,
    _parse_threads_dash_manifest,
    extract_threads_post_url,
    parse_instagram_source,
    parse_threads_embed_slides,
)
from zardit_core.naming import (
    MAX_TITLE_BYTES,
    REPLACEMENTS,
    RESERVED_SUFFIX_BYTES,
    TEMP_FILE_PATTERN,
    WINDOWS_PATH_LIMIT,
    WINDOWS_RESERVED,
    build_outtmpl,
    clean_ig_title as _clean_ig_title,
    format_duration,
    format_file_size,
    max_title_bytes,
    safe_folder_name,
    sanitize_name,
)
from zardit_core.urls import (
    CROPPED_URL_RE as _CROPPED_URL_RE,
    SUPPORTED_PLATFORMS,
    detect_platform,
    extract_media_url,
    has_playlist_and_video,
    host_matches as _host_matches,
    is_cropped_thumb_url as _is_cropped_thumb_url,
    is_mix_list,
    is_unsupported_reddit_url,
    list_id as _list_id,
    safe_urlopen,
    validate_url,
    validate_youtube_url,
)


def _safe_open(req_or_url, timeout=10, check_dns=True, require_https=False):
    patched = urllib.request.urlopen if urllib.request.urlopen is not _ORIG_URLOPEN else None
    return safe_urlopen(
        req_or_url,
        timeout=timeout,
        check_dns=check_dns,
        require_https=require_https,
        urlopen=patched,
    )

# Messages go to the log file once an interface calls logs.setup_logging().
log = logging.getLogger("zardit")
log.addHandler(logging.NullHandler())


def friendly_error(error):
    """Turn an exception into a short, readable message."""

    return _core_friendly_error(error, ig_browser_lookup=lambda: get_ig_browser())


__all__ = [
    "ANSI_PATTERN",
    "AUDIO_BITRATES",
    "AUDIO_CHOICES",
    "DISK_FULL",
    "DownloadCancelled",
    "DownloadError",
    "DownloadResult",
    "FormatOption",
    "IMAGE_FORMATS",
    "IMAGE_MAX_BYTES",
    "MAX_TITLE_BYTES",
    "NAME_TOO_LONG",
    "NOTE_PATTERN",
    "NO_PERMISSION",
    "ORIGINAL_AUDIO",
    "ORIGINAL_IMAGE",
    "PLAYLIST_QUALITIES",
    "PlaylistInfo",
    "PlaylistLinkError",
    "PlaylistResult",
    "ProgressTracker",
    "REPLACEMENTS",
    "RESERVED_SUFFIX_BYTES",
    "Reporter",
    "SPACE_FACTOR",
    "SPACE_SLACK",
    "SUPPORTED_PLATFORMS",
    "SUBTITLE_DELIVERIES",
    "SUBTITLE_DELIVERY_BOTH",
    "SUBTITLE_DELIVERY_EMBED",
    "SUBTITLE_DELIVERY_SEPARATE",
    "SUBTITLE_TEXT_EXTS",
    "SubtitleTrack",
    "TEMP_FILE_PATTERN",
    "VIDEO_ID_PATTERN",
    "VideoSummary",
    "WINDOWS_PATH_LIMIT",
    "WINDOWS_RESERVED",
    "_CROPPED_URL_RE",
    "_THREADS_DASH_RE",
    "_THREADS_DIMS_RE",
    "_THREADS_HEADERS",
    "_THREADS_MEDIA_HEADERS",
    "_THREADS_VIDEO_URL_RE",
    "_THREADS_VIDEO_VERSIONS_RE",
    "_check_disk_space",
    "_clean_ig_title",
    "_decode_json_str",
    "_host_matches",
    "_ig_best_candidate_from_obj",
    "_ig_cookie_options",
    "_ig_formats_from_media_item",
    "_image_ext_from_url",
    "_is_cropped_thumb_url",
    "_list_id",
    "_make_image_info",
    "_parse_meta_dash_manifest",
    "_parse_threads_dash_manifest",
    "_resolve_instagram_share_url",
    "available_qualities",
    "audio_format_options",
    "best_image_details",
    "best_image_url",
    "build_outtmpl",
    "cleanup_incomplete_files",
    "convert_vtt_to_srt",
    "detect_platform",
    "download_audio",
    "download_image",
    "download_playlist",
    "download_subtitles",
    "download_video",
    "extract_media_url",
    "extract_subtitle_tracks",
    "fetch_playlist",
    "fetch_video_info",
    "find_existing_download",
    "find_existing_subtitle",
    "format_duration",
    "format_file_size",
    "friendly_error",
    "get_output_directory",
    "has_playlist_and_video",
    "image_format_options",
    "is_image_only_info",
    "is_mix_list",
    "is_video_entry",
    "iso639_2_code",
    "max_title_bytes",
    "normalize_subtitle_selections",
    "parse_instagram_source",
    "parse_range",
    "resolution_label",
    "safe_folder_name",
    "sanitize_name",
    "select_formats",
    "subtitle_availability_summary",
    "subtitle_selection_summary",
    "subtitle_track_display",
    "subtitle_track_type_label",
    "summarize_video",
    "validate_url",
    "validate_youtube_url",
    "video_format_options",
    "video_selection",
]


class Reporter:
    """Receives events from the download functions.

    Interfaces subclass this and override what they need. Every method
    does nothing by default.
    """

    def message(self, text, level="info"):
        """A line of information. level is "info", "warning" or "error"."""

    def stage(self, text):
        """A processing step, such as merging or converting."""

    def progress(self, downloaded, total, speed, eta):
        """Overall progress in bytes. total, speed and eta may be None."""

    def progress_done(self):
        """The download phase has ended (finished, failed or cancelled)."""

    def playlist_item(self, number, total, title):
        """A playlist item is about to start."""


# --------------------------------------------------------------------------
# Results
# --------------------------------------------------------------------------

@dataclass
class VideoSummary:
    title: str
    channel: str
    duration: int | None
    upload_date: str
    thumbnail: str | None


@dataclass
class PlaylistInfo:
    title: str
    entries: list


@dataclass
class DownloadResult:
    status: str                    # "completed", "exists" or "cancelled"
    folder: Path | None = None
    filename: str | None = None    # set when status is "exists" or "completed"
    file_path: Path | None = None
    subtitle_path: Path | None = None
    subtitle_error: str | None = None
    subtitle_paths: list[Path] = field(default_factory=list)
    subtitle_errors: list[tuple[str, str]] = field(default_factory=list)
    embedded_subtitles: list[str] = field(default_factory=list)
    embed_error: str | None = None


@dataclass
class PlaylistResult:
    total: int
    folder: Path | None = None
    completed: int = 0
    skipped: int = 0
    failed: list = field(default_factory=list)   # (title, message) pairs
    cancelled: bool = False
    completed_items: list = field(default_factory=list)


@dataclass
class FormatOption:
    value: int | str
    label: str
    badge: str = ""
    details: str = ""
    size: int | None = None


# --------------------------------------------------------------------------
# yt-dlp access
# --------------------------------------------------------------------------

class _YtdlpLogger:
    """Sends yt-dlp's own messages to the log instead of the terminal."""

    def debug(self, message):
        log.debug(message)

    def info(self, message):
        log.info(message)

    def warning(self, message):
        log.warning(message)

    def error(self, message):
        log.error(message)


def _ydl(**options):
    """A quiet YoutubeDL instance whose messages go to the log."""

    settings = {"quiet": True, "logger": _YtdlpLogger()}
    settings.update(options)

    return yt_dlp.YoutubeDL(settings)


def _is_cancelled(cancel):
    return cancel is not None and cancel.is_set()


# --------------------------------------------------------------------------
# Small helpers & Meta helpers live in zardit_core
# --------------------------------------------------------------------------

VIDEO_ID_PATTERN = re.compile(r"^[0-9A-Za-z_-]{11}$")


def _ig_cookie_options(url):
    """Return yt-dlp cookiesfrombrowser options when enabled for Instagram or Facebook."""

    if detect_platform(url) not in ("Instagram", "Facebook"):
        return {}
    browser = get_ig_browser()
    return {"cookiesfrombrowser": (browser,)} if browser else {}


def _resolve_instagram_share_url(url):
    """Resolve instagram.com/share/... links to their canonical /p/ or /reel/ URL."""

    if detect_platform(url) != "Instagram":
        return url
    try:
        parsed = urlparse(url)
    except ValueError:
        return url
    if parsed.scheme != "https" or "/share/" not in parsed.path.lower():
        return url

    try:
        req = urllib.request.Request(url, headers=dict(_THREADS_HEADERS))
        with _safe_open(req, timeout=8, check_dns=True, require_https=True) as resp:
            final_url = resp.geturl()
            if detect_platform(final_url) == "Instagram":
                return final_url
    except Exception:
        pass
    return url


def _extract_threads_media(url):
    """Extract video (and fallback image) info directly from Threads HTML."""

    if detect_platform(url) != "Threads":
        return None

    try:
        req = urllib.request.Request(url, headers=dict(_THREADS_HEADERS))
        with _safe_open(req, timeout=10, check_dns=True, require_https=True) as resp:
            final_url = resp.geturl()
            if detect_platform(final_url) != "Threads":
                return None
            ctype = (resp.headers.get("Content-Type") or "").lower()
            if "html" not in ctype:
                return None
            body = resp.read(3 * 1024 * 1024).decode("utf-8", errors="replace")
    except Exception:
        return None

    meta = parse_og_meta(body)

    sc_match = re.search(r"/post/([A-Za-z0-9_-]+)", final_url)
    shortcode = sc_match.group(1) if sc_match else None

    search_windows = []
    if shortcode:
        for m in re.finditer(rf'"code"\s*:\s*"{re.escape(shortcode)}"', body):
            start = max(0, m.start() - 15000)
            end = min(len(body), m.end() + 15000)
            search_windows.append(body[start:end])
    search_windows.append(body)

    formats = []
    seen_urls = set()
    orig_w, orig_h = None, None

    for window in search_windows:
        if not orig_w or not orig_h:
            for dim_name, dim_val in _THREADS_DIMS_RE.findall(window):
                if dim_name == "width" and orig_w is None:
                    orig_w = int(dim_val)
                elif dim_name == "height" and orig_h is None:
                    orig_h = int(dim_val)

    for window in search_windows:
        for dm in _THREADS_DASH_RE.finditer(window):
            xml_text = _decode_json_str(dm.group(1))
            dash_fmts = _parse_threads_dash_manifest(xml_text)
            if dash_fmts:
                for f in dash_fmts:
                    if f["url"] not in seen_urls:
                        seen_urls.add(f["url"])
                        formats.append(f)
                break
        if formats:
            break

    if not formats:
        for window in search_windows:
            for vm in _THREADS_VIDEO_VERSIONS_RE.finditer(window):
                try:
                    versions = json.loads(vm.group(1))
                except Exception:
                    continue
                if isinstance(versions, list):
                    for idx, item in enumerate(versions):
                        if not isinstance(item, dict):
                            continue
                        v_url = item.get("url")
                        if (
                            isinstance(v_url, str)
                            and v_url.startswith("https://")
                            and "rsrc.php" not in v_url.lower()
                            and v_url not in seen_urls
                        ):
                            seen_urls.add(v_url)
                            vw = item.get("width") or orig_w
                            vh = item.get("height") or orig_h
                            note = f"{min(vw, vh)}p" if (vw and vh) else None
                            formats.append({
                                "format_id": f"threads-prog-{idx}",
                                "url": v_url,
                                "ext": "mp4",
                                "protocol": "https",
                                "vcodec": "h264",
                                "acodec": "aac",
                                "width": vw,
                                "height": vh,
                                "format_note": note,
                                "http_headers": dict(_THREADS_MEDIA_HEADERS),
                            })
                    if formats:
                        break
            if formats:
                break

    if not formats:
        og_video = (
            meta.get("og:video:secure_url")
            or meta.get("og:video")
            or meta.get("twitter:player:stream")
        )
        direct_candidates = [og_video] if og_video else []
        for window in search_windows:
            for vm in _THREADS_VIDEO_URL_RE.finditer(window):
                direct_candidates.append(_decode_json_str(vm.group(1)))
        for cand in direct_candidates:
            if (
                isinstance(cand, str)
                and cand.startswith("https://")
                and "rsrc.php" not in cand.lower()
                and cand not in seen_urls
            ):
                seen_urls.add(cand)
                vw = int(meta["og:video:width"]) if (meta.get("og:video:width") or "").isdigit() else orig_w
                vh = int(meta["og:video:height"]) if (meta.get("og:video:height") or "").isdigit() else orig_h
                formats.append({
                    "format_id": "threads-direct",
                    "url": cand,
                    "ext": "mp4",
                    "protocol": "https",
                    "vcodec": "h264",
                    "acodec": "aac",
                    "width": vw,
                    "height": vh or 720,
                    "format_note": f"{min(vw, vh)}p" if (vw and vh) else "720p",
                    "http_headers": dict(_THREADS_MEDIA_HEADERS),
                })
                break

    # Ensure progressive fallback always exposes at least one quality tier when
    # Threads omits dimensions and DASH manifest on that post.
    has_video_stream = any(f.get("vcodec") not in (None, "none") for f in formats)
    if has_video_stream and not any(resolution_label(f) for f in formats if f.get("vcodec") not in (None, "none")):
        for f in formats:
            if f.get("vcodec") not in (None, "none"):
                f["height"] = 720
                f["format_note"] = "720p"
                break

    img_url = meta.get("og:image:secure_url") or meta.get("og:image") or meta.get("twitter:image")
    title = meta.get("og:description") or meta.get("og:title") or meta.get("twitter:title") or "Threads video"
    author = meta.get("og:title") or "Threads"
    media_id = shortcode or hashlib.sha1(url.encode("utf-8", errors="ignore")).hexdigest()[:11]

    # Check the Threads embed endpoint for multi-slide carousels (photo+video or multi-video).
    post_url = extract_threads_post_url(body, final_url)
    if post_url is None and "/share/" in url.lower():
        try:
            crawler_req = urllib.request.Request(
                url,
                headers={
                    "User-Agent": "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)",
                    "Accept": "text/html,*/*",
                },
            )
            with _safe_open(crawler_req, timeout=8, check_dns=True, require_https=True) as cresp:
                cbody = cresp.read(512 * 1024).decode("utf-8", errors="replace")
                post_url = extract_threads_post_url(cbody, cresp.geturl())
                cmeta = parse_og_meta(cbody)
                if title == "Threads video":
                    title = cmeta.get("og:description") or cmeta.get("og:title") or title
                if author == "Threads":
                    author = cmeta.get("og:title") or author
        except Exception:
            pass

    if post_url:
        post_sc = re.search(r"/post/([A-Za-z0-9_-]+)", post_url)
        if post_sc:
            media_id = post_sc.group(1)
        embed_url = f"{post_url}/embed?_fb_noscript=1"
        try:
            embed_req = urllib.request.Request(embed_url, headers=dict(_THREADS_HEADERS))
            with _safe_open(embed_req, timeout=10, check_dns=True, require_https=True) as eresp:
                ebody = eresp.read(2 * 1024 * 1024).decode("utf-8", errors="replace")
        except Exception:
            ebody = ""
        slides = parse_threads_embed_slides(ebody)
        if len(slides) > 1:
            video_slide_count = sum(1 for k, _ in slides if k == "video")
            image_slide_urls = {u for k, u in slides if k != "video"}
            entries = []
            for idx, (slide_kind, slide_url) in enumerate(slides, start=1):
                slide_id = f"{media_id}_{idx}"
                if slide_kind == "video":
                    slide_formats = (
                        list(formats)
                        if (video_slide_count == 1 and has_video_stream)
                        else [{
                            "format_id": f"threads-embed-{idx}",
                            "url": slide_url,
                            "ext": "mp4",
                            "protocol": "https",
                            "vcodec": "h264",
                            "acodec": "aac",
                            "height": 720,
                            "format_note": "720p",
                            "http_headers": dict(_THREADS_MEDIA_HEADERS),
                        }]
                    )
                    entries.append({
                        "id": slide_id,
                        "title": f"Video {idx}",
                        "uploader": author,
                        "thumbnail": img_url if img_url not in image_slide_urls else None,
                        "webpage_url": post_url,
                        "extractor": "threads",
                        "extractor_key": "Threads",
                        "ext": "mp4",
                        "formats": slide_formats,
                    })
                else:
                    entries.append({
                        "_zardit_media_kind": "image",
                        "id": slide_id,
                        "title": f"Photo {idx}",
                        "uploader": author,
                        "url": slide_url,
                        "webpage_url": slide_url,
                        "image_url": slide_url,
                        "thumbnail": slide_url,
                        "http_headers": dict(_THREADS_MEDIA_HEADERS),
                    })
            return {
                "_type": "playlist",
                "id": media_id,
                "title": title,
                "uploader": author,
                "webpage_url": post_url,
                "entries": entries,
            }

    if formats and has_video_stream:
        return {
            "id": media_id,
            "title": title,
            "uploader": author,
            "thumbnail": img_url,
            "webpage_url": final_url,
            "original_url": url,
            "extractor": "threads",
            "extractor_key": "Threads",
            "ext": "mp4",
            "formats": formats,
        }

    if img_url and img_url.startswith("https://"):
        width = int(meta["og:image:width"]) if (meta.get("og:image:width") or "").isdigit() else None
        height = int(meta["og:image:height"]) if (meta.get("og:image:height") or "").isdigit() else None
        return _make_image_info(
            img_url,
            title=title,
            channel="Threads",
            media_id=media_id,
            width=width,
            height=height,
        )

    return None


def _try_image_fallback(url):
    """Attempt to extract image post/file metadata when yt-dlp has no video."""

    direct = _probe_direct_image(url)
    if direct is not None:
        return direct

    threads_info = _extract_threads_media(url)
    if threads_info is not None:
        return threads_info

    fb_info = _extract_facebook_images(url)
    if fb_info is not None:
        return fb_info

    return _extract_og_image(url)


_INFO_CACHE_TTL = 15 * 60
_INFO_CACHE_LIMIT = 32
_info_cache = {}
_info_cache_lock = threading.Lock()


def _cached_video_info(url):
    """A still-valid fetched info dict for this session, or None."""

    with _info_cache_lock:
        entry = _info_cache.get(url)
        if entry is None:
            return None
        stored_at, info = entry
        if time.monotonic() - stored_at > _INFO_CACHE_TTL:
            _info_cache.pop(url, None)
            return None
        return info


def _remember_video_info(url, info):
    """Keep the most recent fetched info dicts, dropping the oldest."""

    if not isinstance(info, dict):
        return
    with _info_cache_lock:
        _info_cache[url] = (time.monotonic(), info)
        while len(_info_cache) > _INFO_CACHE_LIMIT:
            _info_cache.pop(next(iter(_info_cache)))


def fetch_video_info(url, use_cache=False):
    """Return yt-dlp's information for a single video, image, or media post.

    With use_cache, an info dict fetched earlier in this session is reused so
    repeated downloads of the same link skip the extraction step. Interfaces
    that must always show current details leave it off.
    """

    if not validate_url(url):
        raise DownloadError("Invalid media URL.")

    if is_unsupported_reddit_url(url):
        raise DownloadError(
            "Reddit downloads were removed because Reddit now blocks unauthenticated "
            "access. Save Reddit videos directly from the Reddit app instead."
        )

    url = _resolve_instagram_share_url(url)

    if use_cache:
        cached = _cached_video_info(url)
        if cached is not None:
            log.debug("Reusing fetched information for %s", url)
            return cached

    direct = _probe_direct_image(url)
    if direct is not None:
        if use_cache:
            _remember_video_info(url, direct)
        return direct

    started = time.monotonic()

    try:
        with _ydl(
            noplaylist=True,
            skip_download=True,
            ignore_no_formats_error=True,
            **_ig_cookie_options(url),
        ) as ydl:
            info = ydl.extract_info(url, download=False)

    except Exception as error:
        err_text = str(error).lower()
        platform = detect_platform(url)
        if platform in ("Threads", "Facebook") or any(
            token in err_text
            for token in (
                "there is no video",
                "no video found",
                "no video formats",
                "only images",
                "unsupported url",
                "cannot parse data",
                "http error 404",
                "http error 400",
            )
        ):
            fallback = _try_image_fallback(url)
            if fallback is not None:
                if fallback.get("_type") == "playlist":
                    _remember_video_info(url, fallback)
                    raise PlaylistLinkError(
                        "This post contains multiple items."
                    ) from error
                if use_cache:
                    _remember_video_info(url, fallback)
                return fallback

        log.warning("Could not fetch %s: %s", url, error, exc_info=True)
        raise DownloadError(friendly_error(error)) from error

    log.info(
        "Fetched video information in %.1fs: %s",
        time.monotonic() - started, url,
    )

    if info.get("_type") == "playlist":
        raise PlaylistLinkError(
            "This is a playlist link. Use the playlist option instead."
        )

    if detect_platform(url) == "Threads":
        threads_carousel = _extract_threads_media(url)
        if threads_carousel is not None and threads_carousel.get("_type") == "playlist":
            _remember_video_info(url, threads_carousel)
            raise PlaylistLinkError("This post contains multiple items.")

    if info.get("live_status") in ("is_live", "is_upcoming"):
        raise DownloadError(
            "Live streams and upcoming premieres can't be downloaded. "
            "Try again after the stream has ended."
        )

    if not available_qualities(info):
        if detect_platform(url) == "Threads":
            threads_info = _extract_threads_media(url)
            if threads_info is not None:
                if use_cache:
                    _remember_video_info(url, threads_info)
                return threads_info
        img_url, width, height = best_image_details(info)
        if img_url:
            info["_zardit_media_kind"] = "image"
            info["image_url"] = img_url
            if width and not info.get("width"):
                info["width"] = width
            if height and not info.get("height"):
                info["height"] = height
        else:
            fallback = _try_image_fallback(url)
            if fallback is not None:
                if fallback.get("_type") == "playlist":
                    _remember_video_info(url, fallback)
                    raise PlaylistLinkError("This post contains multiple items.")
                if use_cache:
                    _remember_video_info(url, fallback)
                return fallback

    if use_cache:
        _remember_video_info(url, info)

    return info

def summarize_video(info):
    """Pick out the details an interface shows about a video."""

    upload = info.get("upload_date") or ""

    if len(upload) == 8:
        upload = f"{upload[:4]}-{upload[4:6]}-{upload[6:]}"

    return VideoSummary(
        title=info.get("title") or "Unknown",
        channel=info.get("uploader") or info.get("channel") or "Unknown channel",
        duration=info.get("duration"),
        upload_date=upload or "Unknown",
        thumbnail=info.get("thumbnail"),
    )


def is_video_entry(entry):
    """True for a playlist or carousel entry that is a downloadable video."""

    ie_key = entry.get("ie_key")
    if entry.get("_type") == "playlist" or ie_key == "YoutubeTab":
        return False

    if ie_key in (None, "Youtube"):
        if VIDEO_ID_PATTERN.match(entry.get("id") or ""):
            return True
        return bool(entry.get("url") or entry.get("webpage_url")) and ie_key is None

    return bool(entry.get("id") or entry.get("url") or entry.get("webpage_url"))


def fetch_playlist(url):
    """Return a playlist's title and entries (fast, no per-video details)."""

    if not validate_url(url):
        raise DownloadError("Invalid media URL.")

    url = _resolve_instagram_share_url(url)

    cached_pl = _cached_video_info(url)
    if cached_pl is not None and cached_pl.get("_type") == "playlist":
        entries = list(cached_pl.get("entries") or [])
        playlist_title = cached_pl.get("title") or "Threads Post"
        _normalize_playlist_entries(entries, playlist_title, cached_pl.get("webpage_url") or url)
        return PlaylistInfo(title=playlist_title, entries=entries)

    list_id = _list_id(url)

    if is_unsupported_reddit_url(url):
        raise DownloadError(
            "Reddit downloads were removed because Reddit now blocks unauthenticated "
            "access. Save Reddit videos directly from the Reddit app instead."
        )

    if is_mix_list(list_id):
        raise DownloadError(
            "YouTube Mix lists are personalised and can't be downloaded as "
            "a playlist. Use a normal playlist link, or download the video "
            "on its own."
        )

    if list_id in ("WL", "LL"):
        raise DownloadError(
            "Watch Later and Liked videos need you to be signed in, so they "
            "can't be downloaded here."
        )

    try:
        with _ydl(
            extract_flat="in_playlist",
            skip_download=True,
            ignore_no_formats_error=True,
            **_ig_cookie_options(url),
        ) as ydl:
            info = ydl.extract_info(url, download=False)

    except Exception as error:
        if detect_platform(url) == "Threads":
            threads_pl = _extract_threads_media(url)
            if threads_pl is not None and threads_pl.get("_type") == "playlist":
                entries = list(threads_pl.get("entries") or [])
                playlist_title = threads_pl.get("title") or "Threads Post"
                _normalize_playlist_entries(
                    entries, playlist_title, threads_pl.get("webpage_url") or url
                )
                return PlaylistInfo(title=playlist_title, entries=entries)
        fb_gallery = _extract_facebook_images(url)
        if fb_gallery is not None:
            entries = (
                fb_gallery.get("entries")
                if fb_gallery.get("_type") == "playlist"
                else [fb_gallery]
            )
            default_title = (
                "Facebook Photos"
                if fb_gallery.get("_type") == "playlist"
                or fb_gallery.get("_zardit_media_kind") == "image"
                else "Facebook Video"
            )
            return PlaylistInfo(
                title=fb_gallery.get("title") or default_title,
                entries=entries,
            )
        log.warning("Could not fetch playlist %s: %s", url, error, exc_info=True)
        raise DownloadError(friendly_error(error)) from error

    found = [entry for entry in (info.get("entries") or []) if entry]
    entries = [entry for entry in found if is_video_entry(entry)]
    playlist_title = info.get("title") or "Playlist"

    _normalize_playlist_entries(entries, playlist_title, url)

    log.info(
        "Playlist %s: %d entries, %d items", url, len(found), len(entries)
    )

    if not entries:
        fb_gallery = _extract_facebook_images(url)
        if fb_gallery is not None:
            fb_entries = (
                fb_gallery.get("entries")
                if fb_gallery.get("_type") == "playlist"
                else [fb_gallery]
            )
            default_title = (
                "Facebook Photos"
                if fb_gallery.get("_type") == "playlist"
                or fb_gallery.get("_zardit_media_kind") == "image"
                else "Facebook Video"
            )
            return PlaylistInfo(
                title=fb_gallery.get("title") or default_title,
                entries=fb_entries,
            )

        if found:
            raise DownloadError(
                "This looks like a channel or a page, not a playlist. "
                "Open one of its playlists and paste that link."
            )

        raise DownloadError("No videos or photos found. Is this a playlist or post link?")

    return PlaylistInfo(title=playlist_title, entries=entries)


def parse_range(text, total):
    """Turn a selection like '1-3, 5, 8-10' into a set of 1-based numbers.

    An empty text selects everything. '-4' means 1-4 and '7-' means 7 to the
    end. Returns None if any part is invalid or outside 1..total.
    """

    text = text.strip()

    if not text:
        return set(range(1, total + 1))

    indices = set()

    for part in text.split(","):
        part = part.strip()

        if not part:
            continue

        try:
            if "-" in part:
                first, last = part.split("-", 1)
                start = int(first) if first.strip() else 1
                end = int(last) if last.strip() else total
            else:
                start = end = int(part)

        except ValueError:
            return None

        if start < 1 or start > total or start > end:
            return None

        indices.update(range(start, min(end, total) + 1))

    return indices or None


# --------------------------------------------------------------------------
# Qualities and size estimates
# --------------------------------------------------------------------------

# Leftovers from yt-dlp's default format choice that must not
# influence a new selection.
STALE_FORMAT_KEYS = (
    "requested_formats", "requested_downloads", "requested_subtitles",
    "format", "format_id",
    "format_note", "ext", "url", "filesize", "filesize_approx", "tbr",
    "vbr", "abr", "asr", "fps", "width", "height", "resolution",
    "vcodec", "acodec", "dynamic_range", "protocol", "container",
    "language", "http_headers", "fragments",
)

_IMAGE_EXTS = {"mhtml", "jpg", "jpeg", "png", "webp"}
_VIDEO_CONTAINERS = {"mp4", "webm", "mov", "mkv", "m3u8"}


def available_qualities(info):
    """Find available video resolutions, highest first.

    Prefers labelled MP4 formats when present (avoiding HLS/odd duplicates
    on YouTube), and falls back to other video containers for platforms
    such as Instagram, Facebook, X/Twitter, and Threads.
    """

    mp4_labelled, mp4_guessed, other_video = set(), set(), set()
    has_unlabelled_video = False
    formats = info.get("formats") or (
        [info] if info.get("height") or info.get("width") else []
    )

    for video_format in formats:
        ext = (video_format.get("ext") or "").lower()
        vcodec = video_format.get("vcodec")
        note = video_format.get("format_note") or ""

        if (
            ext in _IMAGE_EXTS
            or vcodec in ("none", "images")
            or "storyboard" in note.lower()
        ):
            continue

        if vcodec is None and ext not in _VIDEO_CONTAINERS:
            continue

        label = resolution_label(video_format)

        if not label:
            if ext in _VIDEO_CONTAINERS:
                has_unlabelled_video = True
            continue

        if ext == "mp4":
            has_note = NOTE_PATTERN.match(note)
            (mp4_labelled if has_note else mp4_guessed).add(label)
        else:
            other_video.add(label)

    extractor = (info.get("extractor_key") or info.get("extractor") or "").lower()
    if extractor and "youtube" not in extractor and (
        mp4_labelled or mp4_guessed or other_video
    ):
        return sorted(mp4_labelled | mp4_guessed | other_video, reverse=True)
    qualities = sorted(mp4_labelled or mp4_guessed or other_video, reverse=True)
    if qualities:
        return qualities
    return [720] if has_unlabelled_video else []


def video_selection(quality, ceiling=False):
    """yt-dlp options that pick the streams for a resolution.

    "res" compares the picture size YouTube advertises, so wide and tall
    videos work like normal ones. "proto" puts direct downloads ahead of
    HLS streaming variants, and "vcodec:h264" then prefers H.264, which
    plays almost everywhere. YouTube has no H.264 above 1080p, so there
    the direct AV1 stream is used.
    """

    spec = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]"

    if ceiling:
        # Fallback for videos that have no MP4 streams.
        spec += "/bestvideo+bestaudio/best"

    return {
        "format": spec,
        "format_sort": [f"res:{quality}", "proto", "vcodec:h264"],
    }

def _without_selection(info):
    """A copy of the info without yt-dlp's earlier format choice."""

    clean = copy.deepcopy(info)

    for key in STALE_FORMAT_KEYS:
        clean.pop(key, None)

    return clean


def select_formats(info, selection):
    """What yt-dlp would pick for a selection, or None if it can't pick.

    Only used for estimates, so the formats are not test-downloaded.
    """

    try:
        with _ydl(noplaylist=True, check_formats=False, **selection) as ydl:
            return ydl.process_ie_result(
                _without_selection(info), download=False
            )
    except Exception:
        log.debug("Format selection failed for %s", selection, exc_info=True)
        return None
    
_SIZE_PROBE_TIMEOUT = 3
_MANIFEST_EXTS = (".m3u8", ".mpd")


def _probe_stream_size(stream, probe_cache):
    """Query Content-Length via HEAD (or 1-byte Range) for direct HTTPS streams."""

    url = stream.get("url")
    if not isinstance(url, str) or not url.startswith("https://") or not validate_url(url, check_dns=True):
        return None

    protocol = (stream.get("protocol") or "").lower()
    if protocol and protocol not in ("http", "https"):
        return None

    path = urlparse(url).path.lower()
    if path.endswith(_MANIFEST_EXTS):
        return None

    if url in probe_cache:
        return probe_cache[url]

    headers = dict(stream.get("http_headers") or {})
    headers.setdefault("User-Agent", "Mozilla/5.0")

    size = None
    try:
        req = urllib.request.Request(url, headers=headers, method="HEAD")
        with _safe_open(req, timeout=_SIZE_PROBE_TIMEOUT, check_dns=True, require_https=True) as resp:
            length = resp.headers.get("Content-Length")
            if length and length.isdigit() and int(length) > 0:
                size = int(length)
    except Exception:
        size = None

    if size is None:
        try:
            range_headers = {**headers, "Range": "bytes=0-0"}
            req = urllib.request.Request(url, headers=range_headers, method="GET")
            with _safe_open(req, timeout=_SIZE_PROBE_TIMEOUT, check_dns=True, require_https=True) as resp:
                content_range = resp.headers.get("Content-Range", "")
                if "/" in content_range:
                    total_str = content_range.rsplit("/", 1)[1].strip()
                    if total_str.isdigit() and int(total_str) > 0:
                        size = int(total_str)
                if size is None:
                    length = resp.headers.get("Content-Length")
                    if length and length.isdigit() and int(length) > 1:
                        size = int(length)
        except Exception:
            size = None

    probe_cache[url] = size
    return size


def _streams_size(selected, probe_cache=None):
    """Combined size in bytes of a selection's streams, or None."""

    streams = selected.get("requested_formats") or [selected]
    duration = selected.get("duration")
    total = 0

    for stream in streams:
        size = stream.get("filesize") or stream.get("filesize_approx")

        # Fall back to bitrate x duration (tbr/vbr/abr are in kbit/s).
        if not size:
            bitrate = stream.get("tbr") or (
                (stream.get("vbr") or 0) + (stream.get("abr") or 0)
            )
            stream_duration = stream.get("duration") or duration
            if bitrate and stream_duration:
                size = bitrate * 125 * stream_duration

        if not size and probe_cache is not None:
            stream_url = stream.get("url")
            if stream_url in probe_cache:
                size = probe_cache[stream_url]
            else:
                size = _probe_stream_size(stream, probe_cache)

        if not size:
            return None  # A partial total would be misleading.

        total += size

    return int(total)


_QUALITY_BADGES = {
    2160: "4K UHD",
    1440: "2K QHD",
    1080: "Full HD",
    720: "HD",
    480: "SD",
}


def _readable_vcodec(vcodec):
    """Turn raw yt-dlp vcodec strings into clean user-facing codec names."""

    code = (vcodec or "").lower()
    if code.startswith(("avc1", "h264")):
        return "H.264"
    if code.startswith(("av01", "av1")):
        return "AV1"
    if code.startswith(("vp9", "vp09")):
        return "VP9"
    if code.startswith(("hev1", "hvc1", "hevc")):
        return "HEVC"
    return ""


def video_format_options(info):
    """Return structured FormatOption objects for available video qualities."""

    started = time.monotonic()
    qualities = list(available_qualities(info))
    selections = []
    streams_to_probe = []
    seen_probe_urls = set()

    for quality in qualities:
        selected = select_formats(info, video_selection(quality))
        if selected is None:
            selected = select_formats(info, video_selection(quality, ceiling=True))
        selections.append((quality, selected))
        if selected:
            duration = selected.get("duration")
            for stream in selected.get("requested_formats") or [selected]:
                has_meta_size = bool(
                    stream.get("filesize")
                    or stream.get("filesize_approx")
                    or (
                        (stream.get("tbr") or (stream.get("vbr") or 0) + (stream.get("abr") or 0))
                        and (stream.get("duration") or duration)
                    )
                )
                s_url = stream.get("url")
                if not has_meta_size and isinstance(s_url, str) and s_url not in seen_probe_urls:
                    seen_probe_urls.add(s_url)
                    streams_to_probe.append(stream)

    probe_cache = {}
    if len(streams_to_probe) > 1:
        local_results = {}
        with ThreadPoolExecutor(max_workers=min(4, len(streams_to_probe))) as pool:
            futs = [(s.get("url"), pool.submit(_probe_stream_size, s, {})) for s in streams_to_probe]
            for s_url, fut in futs:
                try:
                    local_results[s_url] = fut.result()
                except Exception:
                    local_results[s_url] = None
        probe_cache.update(local_results)

    options = []
    for quality, selected in selections:
        size = _streams_size(selected, probe_cache=probe_cache) if selected else None

        details_parts = ["MP4"]
        if selected:
            for stream in selected.get("requested_formats") or [selected]:
                if stream.get("vcodec") not in (None, "none"):
                    codec = _readable_vcodec(stream.get("vcodec"))
                    if codec:
                        details_parts.append(codec)
                    fps = stream.get("fps")
                    if fps and fps > 30:
                        details_parts.append(f"{int(round(fps))}fps")
                    break

        options.append(
            FormatOption(
                value=quality,
                label=f"{quality}p",
                badge=_QUALITY_BADGES.get(quality, ""),
                details=" · ".join(details_parts),
                size=size,
            )
        )

    log.info(
        "Estimated sizes for %d qualities in %.1fs",
        len(options), time.monotonic() - started,
    )

    return options


def playlist_video_format_options(entries=None):
    """Return structured FormatOption objects for playlist/carousel video qualities."""

    detected_qualities = set()
    for entry in entries or ():
        if entry.get("_zardit_media_kind") == "image":
            continue
        detected_qualities.update(available_qualities(entry))

    if detected_qualities:
        return [
            FormatOption(
                value=quality,
                label=f"{quality}p",
                badge=_QUALITY_BADGES.get(quality, ""),
                details="MP4 · Best available up to limit",
                size=None,
            )
            for quality in sorted(detected_qualities, reverse=True)
        ]

    return [
        FormatOption(
            value=quality,
            label=f"Up to {quality}p",
            badge=_QUALITY_BADGES.get(quality, ""),
            details="MP4 · Best available up to limit",
            size=None,
        )
        for quality in PLAYLIST_QUALITIES
    ]


_AUDIO_META = {
    128: ("Compact", "MP3 · Small file size · Cover art & tags"),
    192: ("Recommended", "MP3 · Balanced quality · Cover art & tags"),
    256: ("High Quality", "MP3 · Crisp audio · Cover art & tags"),
    320: ("Maximum", "MP3 · Studio bitrate · Cover art & tags"),
    ORIGINAL_AUDIO: ("No Conversion", "M4A · Native source stream · Cover art & tags"),
}


def audio_format_options(info=None):
    """Return structured FormatOption objects for available audio choices."""

    duration = (info or {}).get("duration")
    original_size = None
    if info:
        selected = select_formats(info, {"format": "bestaudio[ext=m4a]"})
        if selected is None:
            selected = select_formats(info, {"format": "bestaudio/best"})
        original_size = _streams_size(selected, probe_cache={}) if selected else None

    options = []
    for choice in AUDIO_CHOICES:
        badge, details = _AUDIO_META.get(choice, ("", "Audio"))

        if choice == ORIGINAL_AUDIO:
            label = "Original Audio"
            size = original_size
        else:
            label = f"{choice} kbps MP3"
            size = int(choice * 125 * duration) if duration else None

        options.append(
            FormatOption(
                value=choice,
                label=label,
                badge=badge,
                details=details,
                size=size,
            )
        )

    return options


def _probe_direct_image(url):
    if not isinstance(url, str) or not url.startswith("https://") or not validate_url(url, check_dns=True):
        return None

    ext_hint = _image_ext_from_url(url)
    try:
        req = urllib.request.Request(
            url, headers={"User-Agent": "Mozilla/5.0"}, method="HEAD"
        )
        with _safe_open(req, timeout=_SIZE_PROBE_TIMEOUT, check_dns=True, require_https=True) as resp:
            ctype = (resp.headers.get("Content-Type") or "").split(";", 1)[0].strip().lower()
            length = resp.headers.get("Content-Length")
            size = int(length) if length and length.isdigit() else None
            if ctype in _IMAGE_MIME_TO_EXT or ctype.startswith("image/"):
                ext = _IMAGE_MIME_TO_EXT.get(ctype) or ext_hint or "jpg"
                return _make_image_info(url, ext=ext, size=size)
    except Exception:
        pass

    if ext_hint:
        return _make_image_info(url, ext=ext_hint)

    return None


def _is_brand_logo_or_login_page(title, img_url):
    """True when metadata points to a static platform brand icon or login shell."""

    low_img = (img_url or "").lower()
    if any(
        tok in low_img
        for tok in (
            "rsrc.php",
            "static.cdninstagram.com",
            "static.xx.fbcdn.net",
            "instagram_logo",
            "threads-logo",
            "/images/instagram",
            "favicon",
        )
    ):
        return True

    low_title = (title or "").strip().lower()
    if low_title in {
        "instagram",
        "log in • instagram",
        "login • instagram",
        "facebook",
        "log in to facebook",
        "log in or sign up to view",
        "threads",
        "x",
        "sign up",
    } or low_title.startswith(("log in", "login •")):
        return True

    return False


def _extract_og_image(url):
    try:
        req = urllib.request.Request(
            url, headers={"User-Agent": "Mozilla/5.0"}
        )
        with _safe_open(req, timeout=8, check_dns=True, require_https=True) as resp:
            ctype = (resp.headers.get("Content-Type") or "").lower()
            if ctype.startswith("image/"):
                ext = _IMAGE_MIME_TO_EXT.get(ctype.split(";", 1)[0].strip()) or "jpg"
                return _make_image_info(resp.geturl(), ext=ext)
            if "html" not in ctype:
                return None
            body = resp.read(512 * 1024).decode("utf-8", errors="replace")
    except Exception:
        return None

    meta = parse_og_meta(body)

    img_url = meta.get("og:image:secure_url") or meta.get("og:image") or meta.get("twitter:image")
    if not img_url or not img_url.startswith("https://"):
        return None

    title = meta.get("og:title") or meta.get("twitter:title") or ""
    if _is_brand_logo_or_login_page(title, img_url):
        return None
    width = int(meta["og:image:width"]) if (meta.get("og:image:width") or "").isdigit() else None
    height = int(meta["og:image:height"]) if (meta.get("og:image:height") or "").isdigit() else None
    return _make_image_info(
        img_url,
        title=title,
        channel=detect_platform(url),
        width=width,
        height=height,
    )


def _extract_facebook_images(url):
    """Extract video/reel or full-resolution images from a Facebook post/photo page."""

    return fetch_facebook_media(
        url, browser=get_ig_browser(), urlopen=urllib.request.urlopen
    ) if urllib.request.urlopen is not _ORIG_URLOPEN else fetch_facebook_media(
        url, browser=get_ig_browser()
    )


def _is_deferred_video_entry(entry):
    """True for flat/lazy playlist items that still need per-video extraction."""

    if entry.get("_zardit_media_kind") == "image":
        return False
    if available_qualities(entry):
        return True

    ext = (entry.get("ext") or "").lower()
    if ext in _DIRECT_IMAGE_EXTS or entry.get("vcodec") == "images":
        return False

    if entry.get("_type") in ("url", "url_transparent") or entry.get("ie_key"):
        return True
    if entry.get("duration"):
        return True

    entry_url = entry.get("url") or entry.get("webpage_url") or ""
    if (
        entry_url
        and not _image_ext_from_url(entry_url)
        and detect_platform(entry_url) == "YouTube"
    ):
        return True

    return False


def _normalize_playlist_entries(entries, playlist_title, source_url):
    """Ensure multi-photo and mixed carousel slides carry clean metadata & URLs."""

    for idx, entry in enumerate(entries, start=1):
        if not _is_deferred_video_entry(entry):
            img_url, width, height = best_image_details(entry)
            if img_url:
                entry["_zardit_media_kind"] = "image"
                entry["image_url"] = img_url
                entry["thumbnail"] = img_url
                if width and not entry.get("width"):
                    entry["width"] = width
                if height and not entry.get("height"):
                    entry["height"] = height
                dim = f" ({width}×{height})" if width and height else ""
                raw_title = (entry.get("title") or "").strip()
                generic = (
                    not raw_title
                    or raw_title == playlist_title
                    or raw_title.startswith(("Video by ", "Post by "))
                )
                if generic:
                    entry["title"] = f"Photo {idx}{dim}"
                elif dim and dim not in raw_title:
                    entry["title"] = f"{raw_title} · Photo {idx}{dim}"

        if not entry.get("webpage_url") and not entry.get("url"):
            entry["webpage_url"] = source_url

        if not entry.get("title"):
            entry["title"] = f"Item {idx}"


def best_image_details(info):
    """Return (url, width, height) for the best uncropped full-ratio image."""

    if not info:
        return (None, None, None)

    if info.get("image_url"):
        return (info["image_url"], info.get("width"), info.get("height"))

    def _score(item):
        url = item.get("url") or ""
        w = item.get("width") or 0
        h = item.get("height") or 0
        uncropped = 1 if not _is_cropped_thumb_url(url) else 0
        return (uncropped, w * h, item.get("preference") or 0)

    image_formats = [
        f for f in info.get("formats", [])
        if f.get("url") and (
            (f.get("ext") or "").lower() in _DIRECT_IMAGE_EXTS
            or f.get("vcodec") == "images"
        )
    ]
    if image_formats:
        best = max(image_formats, key=_score)
        return (best.get("url"), best.get("width"), best.get("height"))

    thumbs = [t for t in info.get("thumbnails", []) if t.get("url")]
    if thumbs:
        best = max(thumbs, key=_score)
        return (best.get("url"), best.get("width"), best.get("height"))

    return (info.get("thumbnail"), info.get("width"), info.get("height"))


def best_image_url(info):
    """Return the highest-resolution uncropped image URL found in info."""

    return best_image_details(info)[0]


def is_image_only_info(info):
    """True when the fetched item is an image post without video streams."""

    if not info:
        return False
    if info.get("_zardit_media_kind") == "image":
        return True
    return not available_qualities(info) and bool(best_image_url(info))


def image_format_options(info=None):
    """Return structured FormatOption objects for image downloads (without size estimates)."""

    img_url = best_image_url(info)
    url_ext = _image_ext_from_url(img_url or "") if img_url else None
    info_ext = ((info or {}).get("ext") or "").lower()
    if is_image_only_info(info) and info_ext in _DIRECT_IMAGE_EXTS:
        source_ext = info_ext
    elif url_ext in _DIRECT_IMAGE_EXTS:
        source_ext = url_ext
    elif info_ext in _DIRECT_IMAGE_EXTS:
        source_ext = info_ext
    else:
        source_ext = "jpg"

    options = []
    for fmt in IMAGE_FORMATS:
        badge, details = _IMAGE_FORMAT_META.get(fmt, ("", "Image"))
        if fmt == ORIGINAL_IMAGE:
            label = f"Original ({source_ext.upper()})"
            details = f"{source_ext.upper()} · Native resolution (no conversion)"
        else:
            label = f"{fmt.upper()} Image"

        options.append(
            FormatOption(
                value=fmt,
                label=label,
                badge=badge,
                details=details,
                size=None,
            )
        )

    return options


def _video_tag(selected, requested, clip=None):
    """The '[1080p]' part of a file name, from the picture actually chosen."""

    selected = selected or {}
    label = None

    for stream in selected.get("requested_formats") or [selected]:
        if stream.get("vcodec") not in (None, "none"):
            label = resolution_label(stream)
            break

    base = f"{label or requested}p"
    if clip is not None:
        return f"[{base} {clip.file_tag}]"
    return f"[{base}]"

# --------------------------------------------------------------------------
# Files and folders
# --------------------------------------------------------------------------

# Disk space needed, as a multiple of the estimated download size. A video
# needs room for its separate streams and the merged file at the same time.
SPACE_FACTOR = {"video": 2.1, "audio": 1.6}
SPACE_SLACK = 50 * 1024 * 1024


def get_output_directory(output_dir=None):
    """Resolve, validate, and create the destination directory."""

    directory = (
        Path(output_dir).expanduser().resolve()
        if output_dir is not None
        else get_download_dir()
    )

    if directory.exists() and not directory.is_dir():
        raise NotADirectoryError(
            f"Download location is not a directory: {directory}"
        )

    directory.mkdir(parents=True, exist_ok=True)

    return directory


def _check_disk_space(folder, expected_size, kind):
    """Raise DownloadError if the download clearly won't fit on the disk."""

    if not expected_size:
        return

    try:
        free = shutil.disk_usage(folder).free
    except OSError:
        return

    needed = int(expected_size * SPACE_FACTOR[kind]) + SPACE_SLACK

    if free < needed:
        raise DownloadError(
            f"Not enough free disk space in {folder}: about "
            f"{format_file_size(needed)} needed, "
            f"{format_file_size(free)} available."
        )


def find_existing_download(
    output_dir, video_id, extension, quality_label=None, alt_ids=None
):
    """Find an earlier download of this video.

    extension is one extension or a list of them. With a quality_label, only
    that quality matches. Without one, any quality of the video matches.
    alt_ids lets callers match aliases such as Instagram shortcodes vs share tokens.
    """

    extensions = (extension,) if isinstance(extension, str) else tuple(extension)
    cand_ids = []
    for cid in (video_id, *(alt_ids or ())):
        if isinstance(cid, str) and cid:
            for candidate in (cid, cid[:32], cid[:11] if len(cid) >= 30 else None):
                if candidate and candidate not in cand_ids:
                    cand_ids.append(candidate)

    suffixes = []
    prefixes_with_quality = []
    for cid in cand_ids:
        for ext in extensions:
            if quality_label:
                suffixes.append(f"[{quality_label}] [{cid}].{ext}")
                suffixes.append(f"[{cid}] [{quality_label}].{ext}")
                if len(cid) >= 11:
                    prefixes_with_quality.append((f"[{quality_label}] [{cid}", f"].{ext}"))
            else:
                suffixes.append(f"[{cid}].{ext}")
                if len(cid) >= 11:
                    prefixes_with_quality.append((f"[{cid}", f"].{ext}"))

    suffixes = tuple(suffixes)

    for file in output_dir.iterdir():
        if not file.is_file():
            continue
        if file.name.endswith(suffixes):
            return file
        for mid_marker, tail in prefixes_with_quality:
            if mid_marker in file.name and file.name.endswith(tail):
                return file

    return None


def _subtitle_matches_name(filename, stem, lang, auto_suffix=False):
    """True when filename matches <stem>.<lang>[.auto].<sub_ext>."""

    low = str(filename or "").lower()
    ext = Path(low).suffix.lstrip(".")
    if ext not in SUBTITLE_TEXT_EXTS:
        return False
    clean_lang = str(lang or "").strip().lower()
    if not clean_lang:
        return False
    mid = f"{clean_lang}.auto" if auto_suffix else clean_lang
    expected = f"{str(stem).lower()}.{mid}.{ext}"
    return low == expected


def find_existing_subtitle(media_path, lang, auto_suffix=False):
    """Find a non-empty subtitle sidecar saved next to media_path for lang, else None."""

    if not media_path or not lang:
        return None
    path = Path(media_path)
    parent = path.parent
    if not parent.is_dir():
        return None
    for candidate in parent.iterdir():
        if not candidate.is_file():
            continue
        if _subtitle_matches_name(candidate.name, path.stem, lang, auto_suffix=auto_suffix):
            try:
                if candidate.stat().st_size > 0:
                    return candidate
            except OSError:
                continue
    return None


def _cleanup_empty_subtitles(media_path, lang, auto_suffix=False):
    """Remove empty 0-byte subtitle files left behind after a failed attempt."""

    if not media_path or not lang:
        return
    path = Path(media_path)
    parent = path.parent
    if not parent.is_dir():
        return
    for candidate in parent.iterdir():
        if not candidate.is_file():
            continue
        if _subtitle_matches_name(candidate.name, path.stem, lang, auto_suffix=auto_suffix):
            try:
                if candidate.stat().st_size == 0:
                    candidate.unlink()
            except OSError:
                pass


def _ensure_srt_sidecar(sub_path, convert_vtt=True):
    """Convert .vtt sidecars to .srt in pure Python when FFmpeg is unavailable."""

    if not sub_path or not sub_path.is_file():
        return sub_path
    if not convert_vtt or shutil.which("ffmpeg"):
        return sub_path
    if sub_path.suffix.lower() != ".vtt":
        return sub_path
    try:
        vtt_text = sub_path.read_text(encoding="utf-8", errors="replace")
        srt_text = convert_vtt_to_srt(vtt_text)
        if not srt_text.strip():
            return sub_path
        srt_path = sub_path.with_suffix(".srt")
        srt_path.write_text(srt_text, encoding="utf-8")
        if srt_path != sub_path:
            sub_path.unlink(missing_ok=True)
        return srt_path
    except OSError:
        return sub_path


def _resolve_subtitle_is_auto(subtitle_lang, subtitle_auto, info):
    if subtitle_auto is not None:
        return bool(subtitle_auto)
    if isinstance(info, dict):
        lang_low = str(subtitle_lang).strip().lower()
        tracks = extract_subtitle_tracks(info)
        for track in tracks:
            if track.lang.lower() == lang_low:
                return track.is_auto
    return False


def _find_subtitle_track(info, subtitle_lang, subtitle_auto):
    if not isinstance(info, dict):
        return None
    lang_low = str(subtitle_lang or "").strip().lower()
    if not lang_low:
        return None
    for track in extract_subtitle_tracks(info):
        if track.lang.lower() == lang_low and (
            subtitle_auto is None or track.is_auto == bool(subtitle_auto)
        ):
            return track
    return None


def _has_matching_subtitle_track(info, subtitle_lang, subtitle_auto):
    if not isinstance(info, dict):
        return True
    return _find_subtitle_track(info, subtitle_lang, subtitle_auto) is not None


def _prepare_subtitle_info(info, subtitle_lang, subtitle_auto):
    """Return a shallow-copied info dict with tlang=/HLS formats stripped when direct formats exist."""

    if not isinstance(info, dict):
        return info
    is_auto = _resolve_subtitle_is_auto(subtitle_lang, subtitle_auto, info)
    field_name = "automatic_captions" if is_auto else "subtitles"
    raw_map = info.get(field_name)
    if not isinstance(raw_map, dict):
        return info
    lang_low = str(subtitle_lang or "").strip().lower()
    updated_map = None
    for key, fmt_list in raw_map.items():
        if str(key or "").strip().lower() != lang_low or not isinstance(fmt_list, (list, tuple)):
            continue
        direct_fmts = [
            fmt for fmt in fmt_list
            if isinstance(fmt, dict)
            and not _subtitle_url_is_translated(fmt.get("url"))
            and not _subtitle_url_is_hls(fmt.get("url"), fmt.get("protocol"))
        ]
        if direct_fmts and len(direct_fmts) < len(fmt_list):
            if updated_map is None:
                updated_map = dict(raw_map)
            updated_map[key] = direct_fmts
    if updated_map is None:
        return info
    copied = dict(info)
    copied[field_name] = updated_map
    return copied


def _subtitle_ydl_options(subtitle_lang, subtitle_auto, info=None):
    """Build yt-dlp options for downloading one subtitle sidecar next to media."""

    lang = str(subtitle_lang or "").strip()
    if not lang:
        return {}
    is_auto = _resolve_subtitle_is_auto(lang, subtitle_auto, info)
    opts = {
        "writesubtitles": not is_auto,
        "writeautomaticsub": is_auto,
        "subtitleslangs": [f"^{re.escape(lang)}$"],
        "subtitlesformat": "srt/vtt/best",
    }
    if shutil.which("ffmpeg"):
        opts["postprocessors"] = [
            {"key": "FFmpegSubtitlesConvertor", "format": "srt"}
        ]
    return opts


def cleanup_incomplete_files(output_dir, video_id):
    """Remove leftover files of one video. Returns the removed names."""

    removed = []

    if output_dir is None or not video_id:
        return removed

    marker = f"[{video_id}]"

    try:
        for file in output_dir.iterdir():
            if (
                file.is_file()
                and marker in file.name
                and TEMP_FILE_PATTERN.search(file.name)
            ):
                try:
                    file.unlink()
                    removed.append(file.name)
                except OSError:
                    pass

    except OSError:
        pass

    return removed


# --------------------------------------------------------------------------
# Downloading
# --------------------------------------------------------------------------

class ProgressTracker:
    """yt-dlp progress hook: one overall progress across all streams."""

    def __init__(self, reporter, expected_total=None, cancel=None):
        self.reporter = reporter
        self.expected_total = expected_total
        self.cancel = cancel
        self.streams = {}

    def __call__(self, d):
        if _is_cancelled(self.cancel):
            raise DownloadCancelled()

        status = d.get("status")
        key = d.get("filename") or "stream"

        if status == "finished":
            size = d.get("total_bytes") or d.get("downloaded_bytes")

            if size:
                self.streams[key] = size

        elif status == "downloading":
            self.streams[key] = d.get("downloaded_bytes") or 0

        else:
            return

        downloaded = sum(self.streams.values())

        if self.expected_total:
            self.expected_total = max(self.expected_total, downloaded)
            total = self.expected_total
        else:
            # Unknown total: fall back to the current stream's numbers.
            total = d.get("total_bytes") or d.get("total_bytes_estimate")
            downloaded = self.streams[key]

        speed = d.get("speed")
        eta = (
            max(0.0, (total - downloaded) / speed)
            if total and speed
            else None
        )

        self.reporter.progress(downloaded, total, speed, eta)


def _postprocessor_hook(reporter):
    messages = {
        "Merger": "Merging video and audio...",
        "ExtractAudio": "Converting to MP3...",
        "FFmpegExtractAudio": "Converting to MP3...",
    }
    shown = set()

    def hook(d):
        if d.get("status") != "started":
            return

        text = messages.get(d.get("postprocessor", ""))

        if text and text not in shown:
            shown.add(text)
            reporter.stage(text)

    return hook


RETRY_DELAYS = (3, 8)   # seconds to wait before the 2nd and 3rd attempt
SUBTITLE_429_DELAYS = (5, 15)   # longer bounded backoff for HTTP 429 on timedtext
RETRYABLE = re.compile(r"HTTP Error (403|429|5\d\d)")


def _run_once(options, url, info):
    """Download once.

    With info, the video isn't extracted again, which saves several seconds.
    If reusing the information fails unexpectedly, fall back to the normal way.
    """

    with _ydl(**options) as ydl:
        if info is not None:
            try:
                ydl.process_ie_result(_without_selection(info), download=True)
                return

            except UnavailableVideoError as error:
                ydl.report_error(error)   # Raises yt-dlp's DownloadError.

            except (KeyError, TypeError, AttributeError, ValueError):
                log.warning(
                    "Could not reuse the fetched information; "
                    "extracting again",
                    exc_info=True,
                )

        if ydl.download([url]):
            raise DownloadError("Download failed. See the log for details.")


def _run_with_retries(
    options, url, reporter, cancel, info=None, reuse_info_on_429=False
):
    """Run yt-dlp, retrying temporary HTTP errors.

    The first attempt reuses the already fetched information. A retry
    extracts again when a link may have expired (such as HTTP 403), unless
    reuse_info_on_429 is True and the failure is HTTP 429 rate-limiting, where
    re-scraping the page only increases request volume.
    Partial files are kept, so a retry resumes where it stopped.
    """

    current_info = info
    max_attempts = len(RETRY_DELAYS) + 1
    for attempt in range(max_attempts):
        try:
            _run_once(options, url, current_info)
            return

        except _YtdlpDownloadError as error:
            match = RETRYABLE.search(ANSI_PATTERN.sub("", str(error)))

            if not match or attempt == max_attempts - 1:
                raise

            code = match.group(1)
            delay = (
                SUBTITLE_429_DELAYS[attempt]
                if (reuse_info_on_429 and code == "429")
                else RETRY_DELAYS[attempt]
            )
            if not (reuse_info_on_429 and code == "429"):
                current_info = None

            log.warning(
                "HTTP %s for %s; retrying in %s seconds (attempt %d)",
                code, url, delay, attempt + 2,
            )
            reporter.message(
                f"Temporary error (HTTP {code}). "
                f"Retrying in {delay} seconds...",
                "warning",
            )

            if (cancel or threading.Event()).wait(delay):
                raise DownloadCancelled()

def _check_request(url, kind, setting, subtitle_delivery=SUBTITLE_DELIVERY_SEPARATE, clip=None):
    """Raise DownloadError if the request can't be carried out."""

    if not validate_url(url):
        raise DownloadError("Invalid media URL.")

    if subtitle_delivery not in SUBTITLE_DELIVERIES:
        raise DownloadError("Unsupported subtitle delivery mode.")

    if kind == "video":
        if (
            not isinstance(setting, int)
            or isinstance(setting, bool)
            or setting <= 0
        ):
            raise DownloadError("Invalid video resolution.")

    elif kind == "audio":
        if setting != ORIGINAL_AUDIO and setting not in AUDIO_BITRATES:
            raise DownloadError("Unsupported audio quality.")

    elif kind == "image":
        if setting not in IMAGE_FORMATS:
            raise DownloadError("Unsupported image format.")

    elif kind == "subtitles":
        pass

    else:
        raise DownloadError("Unsupported download type.")

    need_ffmpeg = (
        kind in ("video", "audio")
        or clip is not None
        or subtitle_delivery in (
            SUBTITLE_DELIVERY_EMBED,
            SUBTITLE_DELIVERY_BOTH,
        )
    )
    if need_ffmpeg and not shutil.which("ffmpeg"):
        raise DownloadError("FFmpeg is required but was not found.")


def _plan(kind, setting, ceiling, clip=None):
    """What to download and how, for a video or an audio request."""

    clip_suffix = f" {clip.file_tag}" if clip is not None else ""
    clip_desc = f", {clip.start_label}-{clip.end_label}" if clip is not None else ""

    if kind == "video":
        q_label = None if ceiling else f"{setting}p{clip_suffix}"
        return {
            "extension": "mp4",
            "quality_label": q_label,
            "description": (
                f"MP4 (up to {setting}p{clip_desc})" if ceiling else f"MP4 ({setting}p{clip_desc})"
            ),
            "selection": video_selection(setting, ceiling),
            # In ceiling mode the name uses the resolution actually chosen.
            "tag": None if ceiling else f"[{q_label}]",
            "options": {"merge_output_format": "mp4"},
        }

    # Tags and cover art, for both kinds of audio.
    finishing = [
        {"key": "FFmpegMetadata", "add_metadata": True},
        {
            "key": "FFmpegThumbnailsConvertor",
            "format": "jpg",
            "when": "before_dl",
        },
        {"key": "EmbedThumbnail"},
    ]

    if setting == ORIGINAL_AUDIO:
        q_label = f"{ORIGINAL_AUDIO}{clip_suffix}"
        return {
            "extension": "m4a",
            "quality_label": q_label,
            "description": f"original audio (M4A, no conversion{clip_desc})",
            "selection": {"format": "bestaudio[ext=m4a]"},
            "tag": f"[{q_label}]",
            "options": {
                "writethumbnail": True,
                "postprocessors": finishing,
            },
        }

    q_label = f"{setting}kbps{clip_suffix}"
    return {
        "extension": "mp3",
        "quality_label": q_label,
        "description": f"MP3 ({setting} kbps{clip_desc})",
        "selection": {"format": "bestaudio/best"},
        "tag": f"[{q_label}]",
        "options": {
            "writethumbnail": True,
            "postprocessors": [
                {
                    "key": "FFmpegExtractAudio",
                    "preferredcodec": "mp3",
                    "preferredquality": str(setting),
                },
                *finishing,
            ],
        },
    }

def _existing_result(folder, video_id, plan, alt_ids=None):
    """A DownloadResult("exists") if this was downloaded before, else None."""

    if not video_id:
        return None

    existing = find_existing_download(
        folder, video_id, plan["extension"], plan["quality_label"], alt_ids=alt_ids
    )

    if existing:
        log.debug("Already downloaded: %s", existing.name)
        return DownloadResult("exists", folder, existing.name, existing)

    return None


def _trim_subtitle_sidecar(sub_path, clip):
    """Trim and shift an .srt file to match a clipped video's [start, end] range."""

    if clip is None or sub_path is None or not Path(sub_path).is_file():
        return sub_path
    path = Path(sub_path)
    if path.suffix.lower() != ".srt":
        return path
    try:
        raw = path.read_text(encoding="utf-8", errors="replace")
        trimmed = trim_srt_to_range(raw, clip.start_seconds, clip.end_seconds)
        if not trimmed.strip():
            path.unlink(missing_ok=True)
            return None
        path.write_text(trimmed, encoding="utf-8")
        return path
    except OSError:
        return path


def _download_subtitle_sidecar(
    url, folder, media_path, video_id, sub_lang, subtitle_auto, info, reporter, cancel,
    auto_suffix=False, convert_vtt=True, clip=None,
):
    """Download one subtitle sidecar next to media_path without affecting the video.

    Returns (subtitle_path, error_message). DownloadCancelled is propagated so
    cancellation halts subtitle retries immediately.
    """

    if not sub_lang or not media_path:
        return None, None

    if info is None:
        info = fetch_video_info(url, use_cache=True)

    if not _has_matching_subtitle_track(info, sub_lang, subtitle_auto):
        msg = f"Subtitles ({sub_lang}) are not available for this video."
        reporter.message(msg, "warning")
        return None, msg

    sub_opts = _subtitle_ydl_options(sub_lang, subtitle_auto, info)
    sub_info = _prepare_subtitle_info(info, sub_lang, subtitle_auto)
    stem = Path(media_path).stem
    stem_tmpl = stem.replace("%", "%%")

    def _run_in_dir(target_dir):
        sub_run_opts = {
            "paths": {"home": str(target_dir)},
            "outtmpl": f"{stem_tmpl}.%(ext)s",
            "skip_download": True,
            "windowsfilenames": True,
            "noplaylist": True,
            "noprogress": True,
            "nooverwrites": True,
            "retries": 3,
            "extractor_retries": 2,
            "socket_timeout": 30,
            **sub_opts,
            **_ig_cookie_options(url),
        }
        reporter.message(f"Downloading subtitles ({sub_lang})...")
        _run_with_retries(
            sub_run_opts, url, reporter, cancel, sub_info, reuse_info_on_429=True
        )

    try:
        if auto_suffix:
            with tempfile.TemporaryDirectory(dir=str(folder), prefix=".zardit_sub_") as tmp_name:
                tmp_dir = Path(tmp_name)
                try:
                    _run_in_dir(tmp_dir)
                except (DownloadCancelled, KeyboardInterrupt):
                    cleanup_incomplete_files(tmp_dir, video_id)
                    cleanup_incomplete_files(folder, video_id)
                    _cleanup_empty_subtitles(media_path, sub_lang, auto_suffix=True)
                    raise
                found = find_existing_subtitle(tmp_dir / Path(media_path).name, sub_lang, auto_suffix=False)
                if found is None:
                    found = find_existing_subtitle(media_path, sub_lang, auto_suffix=False)
                if found is not None:
                    found = _ensure_srt_sidecar(found, convert_vtt=convert_vtt)
                    if clip is not None:
                        found = _trim_subtitle_sidecar(found, clip)
                        if found is None:
                            return None, f"No {sub_lang} subtitle cues in selected time range."
                    dest = Path(media_path).parent / f"{stem}.{sub_lang}.auto{found.suffix}"
                    os.replace(str(found), str(dest))
                    return dest, None
        else:
            _run_in_dir(folder)
            sub_path = find_existing_subtitle(media_path, sub_lang, auto_suffix=False)
            if sub_path is not None:
                sub_path = _ensure_srt_sidecar(sub_path, convert_vtt=convert_vtt)
                if clip is not None:
                    sub_path = _trim_subtitle_sidecar(sub_path, clip)
                    if sub_path is None:
                        return None, f"No {sub_lang} subtitle cues in selected time range."
                return sub_path, None
    except (DownloadCancelled, KeyboardInterrupt):
        cleanup_incomplete_files(folder, video_id)
        _cleanup_empty_subtitles(media_path, sub_lang, auto_suffix=auto_suffix)
        raise
    except Exception as err:
        cleanup_incomplete_files(folder, video_id)
        _cleanup_empty_subtitles(media_path, sub_lang, auto_suffix=auto_suffix)
        msg = friendly_error(err)
        log.warning(
            "Subtitle download failed for %s (%s): %s",
            url, sub_lang, err,
        )
        reporter.message(
            f"Subtitles ({sub_lang}) failed: {msg}", "warning"
        )
        return None, msg

    _cleanup_empty_subtitles(media_path, sub_lang, auto_suffix=auto_suffix)
    msg = f"No {sub_lang} subtitles were returned for this video."
    reporter.message(msg, "warning")
    return None, msg


def _download_subtitle_tracks(
    url,
    folder,
    anchor_path,
    video_id,
    selections,
    info,
    reporter,
    cancel,
    allow_existing=True,
    convert_vtt=True,
    clip=None,
):
    """Download multiple subtitle tracks while preserving successes on partial failure.

    Returns (track_pairs, errors, existing_count, downloaded_count, cancelled)
    where track_pairs is a list of (track_or_tuple, Path).
    """

    normalized = normalize_subtitle_selections(selections)
    manual_langs = {lang.lower() for lang, is_auto in normalized if not is_auto}

    track_pairs = []
    errors = []
    existing_count = 0
    downloaded_count = 0

    for lang, is_auto in normalized:
        if _is_cancelled(cancel):
            return track_pairs, errors, existing_count, downloaded_count, True

        auto_suffix = bool(is_auto and lang.lower() in manual_langs)
        matched_track = _find_subtitle_track(info, lang, is_auto) if isinstance(info, dict) else None
        track_ref = matched_track if matched_track is not None else (lang, is_auto)
        display_label = subtitle_track_display(track_ref, is_auto)

        if allow_existing:
            existing_sub = find_existing_subtitle(anchor_path, lang, auto_suffix=auto_suffix)
            if existing_sub is not None:
                track_pairs.append((track_ref, existing_sub))
                existing_count += 1
                continue

        try:
            sub_path, sub_err = _download_subtitle_sidecar(
                url,
                folder,
                anchor_path,
                video_id,
                lang,
                is_auto,
                info,
                reporter,
                cancel,
                auto_suffix=auto_suffix,
                convert_vtt=convert_vtt,
                clip=clip,
            )
        except (DownloadCancelled, KeyboardInterrupt):
            return track_pairs, errors, existing_count, downloaded_count, True

        if sub_path is not None:
            track_pairs.append((track_ref, sub_path))
            downloaded_count += 1
        else:
            errors.append((display_label, sub_err or f"No {lang} subtitles were returned."))

    return track_pairs, errors, existing_count, downloaded_count, False


def _embed_subtitles_in_mp4(video_path, track_pairs, reporter, cancel):
    """Embed downloaded subtitle tracks as selectable mov_text streams inside video_path.

    Returns (embedded_labels, error_message).
    """

    if not video_path or not Path(video_path).is_file() or not track_pairs:
        return [], None
    if _is_cancelled(cancel):
        return [], "Cancelled before embedding subtitles."

    ffmpeg_bin = shutil.which("ffmpeg")
    if not ffmpeg_bin:
        return [], "FFmpeg is required to embed subtitles into MP4."

    valid_tracks = [(t, Path(p)) for t, p in track_pairs if p and Path(p).is_file() and Path(p).stat().st_size > 0]
    if not valid_tracks:
        return [], None

    reporter.stage("Embedding subtitles into MP4...")
    tmp_out = Path(video_path).with_name(f"{Path(video_path).stem}.zardit_embed.tmp.mp4")
    tmp_out.unlink(missing_ok=True)

    cmd = [ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error", "-i", str(video_path)]
    for _, sub_file in valid_tracks:
        cmd.extend(["-i", str(sub_file)])
    cmd.extend(["-map", "0:v", "-map", "0:a?"])
    for idx in range(len(valid_tracks)):
        cmd.extend(["-map", f"{idx + 1}:s:0"])
    cmd.extend(["-c:v", "copy", "-c:a", "copy", "-c:s", "mov_text", "-movflags", "+faststart"])

    embedded_labels = []
    for idx, (track_ref, _) in enumerate(valid_tracks):
        lang_code = track_ref.lang if isinstance(track_ref, SubtitleTrack) else track_ref[0]
        is_auto = track_ref.is_auto if isinstance(track_ref, SubtitleTrack) else bool(track_ref[1])
        iso_lang = iso639_2_code(lang_code)
        title = subtitle_track_display(track_ref, is_auto)
        embedded_labels.append(title)
        cmd.extend([
            f"-metadata:s:s:{idx}", f"language={iso_lang}",
            f"-metadata:s:s:{idx}", f"title={title}",
        ])

    cmd.append(str(tmp_out))

    try:
        proc = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            check=False,
            **_subprocess_creation_flags(),
        )
        if proc.returncode != 0 or not tmp_out.is_file() or tmp_out.stat().st_size == 0:
            detail = (proc.stderr or proc.stdout or "").strip().splitlines()
            msg = detail[-1][:180] if detail else f"FFmpeg exited with code {proc.returncode}."
            tmp_out.unlink(missing_ok=True)
            reporter.message(f"Subtitle embedding failed: {msg}", "warning")
            return [], f"Failed to embed subtitles in MP4: {msg}"
        os.replace(str(tmp_out), str(video_path))
        return embedded_labels, None
    except Exception as err:
        tmp_out.unlink(missing_ok=True)
        msg = friendly_error(err)
        reporter.message(f"Subtitle embedding failed: {msg}", "warning")
        return [], f"Failed to embed subtitles in MP4: {msg}"


def _format_subtitle_errors(errors):
    if not errors:
        return None
    if len(errors) == 1:
        return errors[0][1]
    return "; ".join(f"{label}: {msg}" for label, msg in errors)


def _process_subtitles_for_video(
    url,
    folder,
    video_path,
    video_id,
    selections,
    delivery,
    info,
    reporter,
    cancel,
    clip=None,
):
    """Download and optionally embed selected subtitles for a video file.

    Returns (saved_paths, errors, embedded_labels, embed_error, existing_count, downloaded_count, cancelled).
    """

    if not selections or not video_path:
        return [], [], [], None, 0, 0, False

    want_separate = delivery in (SUBTITLE_DELIVERY_SEPARATE, SUBTITLE_DELIVERY_BOTH)
    want_embed = delivery in (SUBTITLE_DELIVERY_EMBED, SUBTITLE_DELIVERY_BOTH)

    if want_embed and not want_separate:
        with tempfile.TemporaryDirectory(dir=str(folder), prefix=".zardit_embed_subs_") as tmp_name:
            tmp_dir = Path(tmp_name)
            anchor = tmp_dir / f"{Path(video_path).stem}.srt"
            track_pairs, errors, existing_count, downloaded_count, cancelled = _download_subtitle_tracks(
                url,
                tmp_dir,
                anchor,
                video_id,
                selections,
                info,
                reporter,
                cancel,
                allow_existing=False,
                convert_vtt=True,
                clip=clip,
            )
            if cancelled:
                return [], errors, [], None, existing_count, downloaded_count, True
            embedded_labels, embed_error = _embed_subtitles_in_mp4(
                video_path, track_pairs, reporter, cancel
            )
            return [], errors, embedded_labels, embed_error, existing_count, downloaded_count, False

    track_pairs, errors, existing_count, downloaded_count, cancelled = _download_subtitle_tracks(
        url,
        folder,
        video_path,
        video_id,
        selections,
        info,
        reporter,
        cancel,
        allow_existing=True,
        convert_vtt=True,
        clip=clip,
    )
    saved_paths = [p for _, p in track_pairs]
    if cancelled:
        return saved_paths, errors, [], None, existing_count, downloaded_count, True

    embedded_labels = []
    embed_error = None
    if want_embed and track_pairs:
        embedded_labels, embed_error = _embed_subtitles_in_mp4(
            video_path, track_pairs, reporter, cancel
        )

    return saved_paths, errors, embedded_labels, embed_error, existing_count, downloaded_count, False


def _subprocess_creation_flags():
    return {"creationflags": 0x08000000} if sys.platform == "win32" else {}


def _run_ffmpeg_cancellable(cmd, cancel):
    """Run an FFmpeg command while honouring cancel requests cleanly."""

    if _is_cancelled(cancel):
        raise DownloadCancelled()

    proc = subprocess.Popen(
        cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
        **_subprocess_creation_flags(),
    )
    try:
        while True:
            rc = proc.poll()
            if rc is not None:
                _, stderr = proc.communicate()
                return rc, stderr or ""
            if _is_cancelled(cancel):
                proc.terminate()
                try:
                    proc.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
                raise DownloadCancelled()
            time.sleep(0.15)
    except BaseException:
        if proc.poll() is None:
            proc.kill()
            proc.wait()
        raise


def _ffprobe_media_details(media_path):
    """Inspect duration and stream presence via ffprobe, or None if unavailable."""

    ffprobe_bin = shutil.which("ffprobe")
    if not ffprobe_bin or not Path(media_path).is_file():
        return None
    try:
        proc = subprocess.run(
            [
                ffprobe_bin, "-v", "error",
                "-show_entries", "format=duration:stream=codec_type,codec_name,duration",
                "-of", "json", str(media_path),
            ],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            check=False,
            **_subprocess_creation_flags(),
        )
        if proc.returncode != 0:
            return None
        payload = json.loads(proc.stdout or "{}")
    except Exception:
        return None

    streams = payload.get("streams") or []
    fmt = payload.get("format") or {}
    has_video = any(s.get("codec_type") == "video" for s in streams)
    has_audio = any(s.get("codec_type") == "audio" for s in streams)

    dur = None
    raw_dur = fmt.get("duration")
    try:
        if raw_dur is not None:
            parsed = float(raw_dur)
            if parsed > 0:
                dur = parsed
    except (TypeError, ValueError):
        dur = None

    if dur is None:
        stream_durs = []
        for s in streams:
            try:
                val = float(s.get("duration"))
                if val > 0:
                    stream_durs.append(val)
            except (TypeError, ValueError):
                continue
        if stream_durs:
            dur = max(stream_durs)

    return {
        "duration": dur,
        "has_video": has_video,
        "has_audio": has_audio,
    }


def _ffprobe_nearest_keyframe_before(video_path, target_sec):
    """Return the latest video keyframe PTS <= target_sec + 0.05s near target_sec, or None."""

    ffprobe_bin = shutil.which("ffprobe")
    if not ffprobe_bin or not Path(video_path).is_file():
        return None
    window_start = max(0.0, float(target_sec) - 20.0)
    window_end = float(target_sec) + 1.0
    try:
        proc = subprocess.run(
            [
                ffprobe_bin, "-v", "error",
                "-read_intervals", f"{window_start:.3f}%{window_end:.3f}",
                "-select_streams", "v:0",
                "-show_entries", "packet=pts_time,flags",
                "-of", "csv=p=0", str(video_path),
            ],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            check=False,
            **_subprocess_creation_flags(),
        )
        if proc.returncode != 0:
            return None
        keyframes = []
        for line in (proc.stdout or "").splitlines():
            parts = line.strip().split(",")
            if len(parts) < 2 or "K" not in parts[1]:
                continue
            try:
                pts = float(parts[0])
            except ValueError:
                continue
            if pts <= float(target_sec) + 0.05:
                keyframes.append(pts)
        return max(keyframes) if keyframes else None
    except Exception:
        return None


def _verify_clipped_output(out_path, kind, expected_dur, expect_audio=None):
    """Verify clipped output file exists, is non-trivial, and has valid streams/duration."""

    path = Path(out_path)
    min_bytes = 1024 if kind == "video" else 256
    if not path.is_file() or path.stat().st_size <= min_bytes:
        return False

    details = _ffprobe_media_details(path)
    if details is None:
        return True

    if kind == "video":
        if not details["has_video"]:
            return False
        if expect_audio is True and not details["has_audio"]:
            return False
    elif kind == "audio":
        if not details["has_audio"]:
            return False

    actual_dur = details["duration"]
    if actual_dur is None or actual_dur < min(0.25, expected_dur * 0.4):
        return False
    return True


def _trim_media_with_ffmpeg(
    src_path, dest_path, clip, kind, setting, reporter, cancel
):
    """Trim src_path to [clip.start_seconds, clip.end_seconds] into dest_path.

    Uses lossless stream copy when accurate (audio streams, start == 0, or
    keyframe-aligned video start within 0.25s) and re-encodes video only when
    mid-GOP trimming requires frame accuracy. Never overwrites an existing
    valid dest_path.
    """

    ffmpeg_bin = shutil.which("ffmpeg")
    if not ffmpeg_bin:
        raise DownloadError("FFmpeg is required to trim media clips.")
    if _is_cancelled(cancel):
        raise DownloadCancelled()

    src = Path(src_path)
    dest = Path(dest_path)
    if not src.is_file() or src.stat().st_size == 0:
        raise DownloadError("Downloaded media file is missing or empty.")

    details = _ffprobe_media_details(src)
    if details and details["duration"] is not None:
        actual_dur = details["duration"]
        if clip.start_seconds >= actual_dur:
            raise DownloadError(
                f"Start time ({clip.start_label}) exceeds media duration "
                f"({format_clip_timestamp(int(actual_dur))})."
            )
        if clip.end_seconds > actual_dur + 1.0:
            raise DownloadError(
                f"End time ({clip.end_label}) exceeds media duration "
                f"({format_clip_timestamp(int(actual_dur))})."
            )

    clip_dur = clip.duration_seconds
    expect_audio = details["has_audio"] if details else None
    tmp_out = dest.with_name(f"{dest.stem}.zardit_clip.tmp{dest.suffix}")
    tmp_out.unlink(missing_ok=True)

    try:
        if kind == "audio":
            reporter.stage(f"Clipping audio ({clip.start_label} → {clip.end_label})...")
            copy_cmd = [
                ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                "-ss", str(clip.start_seconds),
                "-i", str(src),
                "-t", str(clip_dur),
                "-map", "0:a", "-map", "0:v?",
                "-c", "copy",
            ]
            if dest.suffix.lower() == ".mp3":
                copy_cmd.extend(["-id3v2_version", "3"])
            else:
                copy_cmd.extend(["-avoid_negative_ts", "make_zero", "-movflags", "+faststart"])
            copy_cmd.append(str(tmp_out))

            rc, err = _run_ffmpeg_cancellable(copy_cmd, cancel)
            if rc != 0 or not _verify_clipped_output(tmp_out, "audio", clip_dur):
                tmp_out.unlink(missing_ok=True)
                reenc_cmd = [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-ss", str(clip.start_seconds),
                    "-i", str(src),
                    "-t", str(clip_dur),
                    "-map", "0:a", "-map", "0:v?",
                ]
                if dest.suffix.lower() == ".mp3":
                    bitrate = setting if isinstance(setting, int) else 192
                    reenc_cmd.extend(["-c:a", "libmp3lame", "-b:a", f"{bitrate}k", "-c:v", "copy", "-id3v2_version", "3"])
                else:
                    reenc_cmd.extend(["-c:a", "aac", "-b:a", "192k", "-vn", "-movflags", "+faststart"])
                reenc_cmd.append(str(tmp_out))
                rc, err = _run_ffmpeg_cancellable(reenc_cmd, cancel)
                if rc != 0 or not _verify_clipped_output(tmp_out, "audio", clip_dur):
                    tmp_out.unlink(missing_ok=True)
                    detail = err.strip().splitlines()[-1][:180] if err.strip() else f"FFmpeg exited with code {rc}."
                    raise DownloadError(f"Failed to trim audio clip: {detail}")
        else:
            if clip.start_seconds == 0:
                can_stream_copy = True
            else:
                nearest_kf = _ffprobe_nearest_keyframe_before(src, float(clip.start_seconds))
                can_stream_copy = (
                    nearest_kf is not None
                    and (float(clip.start_seconds) - nearest_kf) <= 0.25
                )

            copied_ok = False
            if can_stream_copy:
                reporter.stage(f"Clipping video ({clip.start_label} → {clip.end_label}, stream copy)...")
                copy_cmd = [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-ss", str(clip.start_seconds),
                    "-i", str(src),
                    "-t", str(clip_dur),
                    "-map", "0:v:0", "-map", "0:a?",
                    "-c", "copy",
                    "-avoid_negative_ts", "make_zero",
                    "-movflags", "+faststart",
                    str(tmp_out),
                ]
                rc, _ = _run_ffmpeg_cancellable(copy_cmd, cancel)
                if rc == 0 and _verify_clipped_output(tmp_out, "video", clip_dur, expect_audio=expect_audio):
                    copied_ok = True
                else:
                    tmp_out.unlink(missing_ok=True)

            if not copied_ok:
                reporter.stage(f"Clipping video ({clip.start_label} → {clip.end_label}, accurate re-encode)...")
                encoders = [
                    ["-c:v", "libx264", "-crf", "18", "-preset", "veryfast", "-pix_fmt", "yuv420p"],
                    ["-c:v", "libopenh264", "-b:v", "4M", "-pix_fmt", "yuv420p"],
                    ["-c:v", "mpeg4", "-q:v", "3"],
                ]
                encoded_ok = False
                last_err = ""
                for vcodec_args in encoders:
                    tmp_out.unlink(missing_ok=True)
                    reenc_cmd = [
                        ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                        "-ss", str(clip.start_seconds),
                        "-i", str(src),
                        "-t", str(clip_dur),
                        "-map", "0:v:0", "-map", "0:a?",
                        *vcodec_args,
                        "-c:a", "aac", "-b:a", "192k",
                        "-movflags", "+faststart",
                        str(tmp_out),
                    ]
                    rc, err = _run_ffmpeg_cancellable(reenc_cmd, cancel)
                    last_err = err
                    if rc == 0 and _verify_clipped_output(tmp_out, "video", clip_dur, expect_audio=expect_audio):
                        encoded_ok = True
                        break
                    tmp_out.unlink(missing_ok=True)
                    low_err = err.lower()
                    if "unknown encoder" not in low_err and "encoder not found" not in low_err and "not found" not in low_err:
                        break

                if not encoded_ok:
                    detail = last_err.strip().splitlines()[-1][:180] if last_err.strip() else "FFmpeg clipping failed."
                    raise DownloadError(f"Failed to trim video clip: {detail}")

        if dest.exists():
            raise DownloadError(f"Destination file already exists: {dest.name}")
        os.replace(str(tmp_out), str(dest))
        return dest
    except BaseException:
        tmp_out.unlink(missing_ok=True)
        raise


def _download(
    url, kind, setting, output_dir, info, ceiling, reporter, cancel,
    video_id=None, subtitle_lang=None, subtitle_auto=None,
    subtitles=None, subtitle_delivery=SUBTITLE_DELIVERY_SEPARATE,
    start_time=None, end_time=None,
):
    """Download one video ("video") or audio track ("audio").

    A known video_id lets a finished item be skipped without any network
    request. When kind == "video" and subtitles are selected, subtitles are
    processed in an isolated step so individual subtitle failures never
    invalidate a completed video download or other successful subtitle tracks.
    When start_time/end_time are supplied, trims the downloaded media to that
    range into a clip-tagged output file without touching any full download.
    """

    reporter = reporter or Reporter()
    selections = (
        normalize_subtitle_selections(subtitles, subtitle_lang, subtitle_auto)
        if kind == "video"
        else []
    )
    delivery = subtitle_delivery or SUBTITLE_DELIVERY_SEPARATE

    try:
        clip = parse_clip_range(
            start_time,
            end_time,
            duration_seconds=(info or {}).get("duration") if isinstance(info, dict) else None,
        )
    except ValueError as err:
        raise DownloadError(str(err)) from err

    _check_request(
        url,
        kind,
        setting,
        subtitle_delivery=delivery if selections else SUBTITLE_DELIVERY_SEPARATE,
        clip=clip,
    )

    plan = _plan(kind, setting, ceiling, clip=clip)
    folder = None
    saved_file = None

    try:
        folder = get_output_directory(output_dir)

        if _is_cancelled(cancel):
            return DownloadResult("cancelled", folder)

        video_id = video_id or (info or {}).get("id")
        alt_ids = (info or {}).get("_alt_ids")

        def _handle_existing(existing_res):
            if not selections or not existing_res.file_path:
                return existing_res

            (
                saved_paths,
                sub_errors,
                embedded_labels,
                embed_error,
                existing_count,
                downloaded_count,
                sub_cancelled,
            ) = _process_subtitles_for_video(
                url,
                folder,
                existing_res.file_path,
                video_id,
                selections,
                delivery,
                info,
                reporter,
                cancel,
                clip=clip,
            )
            combined_err = _format_subtitle_errors(sub_errors)
            if embed_error:
                combined_err = f"{combined_err}; {embed_error}" if combined_err else embed_error

            if sub_cancelled:
                return DownloadResult(
                    "cancelled",
                    folder,
                    existing_res.filename,
                    existing_res.file_path,
                    subtitle_path=saved_paths[0] if saved_paths else None,
                    subtitle_error=combined_err,
                    subtitle_paths=saved_paths,
                    subtitle_errors=sub_errors,
                    embedded_subtitles=embedded_labels,
                    embed_error=embed_error,
                )

            did_work = downloaded_count > 0 or bool(embedded_labels)
            return DownloadResult(
                "completed" if did_work else "exists",
                folder,
                existing_res.file_path.name,
                existing_res.file_path,
                subtitle_path=saved_paths[0] if saved_paths else None,
                subtitle_error=combined_err,
                subtitle_paths=saved_paths,
                subtitle_errors=sub_errors,
                embedded_subtitles=embedded_labels,
                embed_error=embed_error,
            )

        found = _existing_result(folder, video_id, plan, alt_ids=alt_ids)

        if found:
            return _handle_existing(found)

        if info is None:
            info = fetch_video_info(url, use_cache=True)
            video_id = info.get("id")
            alt_ids = info.get("_alt_ids")

            if clip is not None:
                try:
                    clip = parse_clip_range(
                        start_time,
                        end_time,
                        duration_seconds=info.get("duration") if isinstance(info, dict) else None,
                    )
                except ValueError as err:
                    raise DownloadError(str(err)) from err

            found = _existing_result(folder, video_id, plan, alt_ids=alt_ids)

            if found:
                return _handle_existing(found)

        if not video_id:
            raise DownloadError("Could not identify this video.")

        log.info(
            "Downloading %s (%s) from %s into %s",
            kind, setting, url, folder,
        )
        reporter.message(f"Downloading {plan['description']}...")

        selected = select_formats(info, plan["selection"])
        active_selection = plan["selection"]
        active_options = plan["options"]
        if kind == "video" and selected is None and not ceiling:
            fallback_selection = video_selection(setting, ceiling=True)
            selected = select_formats(info, fallback_selection)
            if selected is not None:
                active_selection = fallback_selection
        elif kind == "audio" and setting == ORIGINAL_AUDIO and selected is None:
            fallback_selection = {"format": "bestaudio/best"}
            selected = select_formats(info, fallback_selection)
            if selected is not None:
                active_selection = fallback_selection
                if (selected.get("ext") or "").lower() != "m4a":
                    active_options = {
                        **plan["options"],
                        "postprocessors": [
                            {"key": "FFmpegExtractAudio", "preferredcodec": "m4a"},
                            *plan["options"]["postprocessors"],
                        ],
                    }

        expected = _streams_size(selected) if selected else None
        _check_disk_space(folder, expected, kind)

        tag = plan["tag"] or _video_tag(selected, setting, clip=clip)
        if clip is not None and ceiling:
            existing_clip = find_existing_download(
                folder, video_id, plan["extension"], tag.strip("[]"), alt_ids=alt_ids
            )
            if existing_clip:
                return _handle_existing(
                    DownloadResult("exists", folder, existing_clip.name, existing_clip)
                )

        tracker = ProgressTracker(reporter, expected, cancel)
        started = time.monotonic()

        if clip is not None:
            with tempfile.TemporaryDirectory(dir=str(folder), prefix=".zardit_clip_") as tmp_name:
                tmp_dir = Path(tmp_name)
                options = {
                    **active_selection,
                    "paths": {"home": str(tmp_dir)},
                    "outtmpl": build_outtmpl(tmp_dir, info.get("title"), video_id, tag),
                    "windowsfilenames": True,
                    "noplaylist": True,
                    "noprogress": True,
                    "nooverwrites": True,
                    "continuedl": True,
                    "retries": 5,
                    "fragment_retries": 10,
                    "extractor_retries": 3,
                    "socket_timeout": 30,
                    "progress_hooks": [tracker],
                    "postprocessor_hooks": [_postprocessor_hook(reporter)],
                }
                options.update(active_options)
                options.update(_ig_cookie_options(url))

                try:
                    _run_with_retries(options, url, reporter, cancel, info)
                finally:
                    reporter.progress_done()

                raw_file = find_existing_download(
                    tmp_dir, video_id, plan["extension"], tag.strip("[]")
                ) or find_existing_download(tmp_dir, video_id, plan["extension"])
                if raw_file is None:
                    candidates = [
                        p for p in tmp_dir.iterdir()
                        if p.is_file() and p.suffix.lower() == f".{plan['extension']}"
                    ]
                    raw_file = candidates[0] if candidates else None
                if raw_file is None or not raw_file.is_file() or raw_file.stat().st_size == 0:
                    raise DownloadError("Download finished, but the downloaded media file is missing or empty.")

                dest_path = folder / raw_file.name
                saved_file = _trim_media_with_ffmpeg(
                    raw_file, dest_path, clip, kind, setting, reporter, cancel
                )
        else:
            options = {
                **active_selection,
                "paths": {"home": str(folder)},
                "outtmpl": build_outtmpl(folder, info.get("title"), video_id, tag),
                "windowsfilenames": True,
                "noplaylist": True,
                "noprogress": True,
                "nooverwrites": True,
                "continuedl": True,
                "retries": 5,
                "fragment_retries": 10,
                "extractor_retries": 3,
                "socket_timeout": 30,
                "progress_hooks": [tracker],
                "postprocessor_hooks": [_postprocessor_hook(reporter)],
            }
            options.update(active_options)
            options.update(_ig_cookie_options(url))

            try:
                _run_with_retries(options, url, reporter, cancel, info)
            finally:
                reporter.progress_done()

            saved_file = find_existing_download(
                folder, video_id, plan["extension"], tag.strip("[]")
            ) or find_existing_download(folder, video_id, plan["extension"])

        saved_paths = []
        sub_errors = []
        embedded_labels = []
        embed_error = None
        if selections and saved_file is not None:
            (
                saved_paths,
                sub_errors,
                embedded_labels,
                embed_error,
                _,
                _,
                sub_cancelled,
            ) = _process_subtitles_for_video(
                url,
                folder,
                saved_file,
                video_id,
                selections,
                delivery,
                info,
                reporter,
                cancel,
                clip=clip,
            )
            if sub_cancelled:
                combined_err = _format_subtitle_errors(sub_errors)
                return DownloadResult(
                    "cancelled",
                    folder,
                    saved_file.name,
                    saved_file,
                    subtitle_path=saved_paths[0] if saved_paths else None,
                    subtitle_error=combined_err,
                    subtitle_paths=saved_paths,
                    subtitle_errors=sub_errors,
                    embedded_subtitles=embedded_labels,
                    embed_error=embed_error,
                )

        combined_err = _format_subtitle_errors(sub_errors)
        if embed_error:
            combined_err = f"{combined_err}; {embed_error}" if combined_err else embed_error

        log.info(
            "Completed: %s in %.1fs", url, time.monotonic() - started
        )

        return DownloadResult(
            "completed",
            folder,
            saved_file.name if saved_file else None,
            saved_file,
            subtitle_path=saved_paths[0] if saved_paths else None,
            subtitle_error=combined_err,
            subtitle_paths=saved_paths,
            subtitle_errors=sub_errors,
            embedded_subtitles=embedded_labels,
            embed_error=embed_error,
        )

    except (DownloadCancelled, KeyboardInterrupt):
        removed = cleanup_incomplete_files(folder, video_id)

        log.info("Cancelled: %s (removed %d leftover files)", url, len(removed))

        if removed:
            reporter.message(
                f"Removed {len(removed)} incomplete file(s).", "warning"
            )

        return DownloadResult(
            "cancelled",
            folder,
            saved_file.name if saved_file else None,
            saved_file,
        )

    except DownloadError as error:
        log.warning("Stopped: %s (%s)", error, url)
        raise

    except Exception as error:
        log.error("Download failed for %s", url, exc_info=True)
        raise DownloadError(friendly_error(error)) from error


def download_video(
    url, quality, output_dir=None, info=None, ceiling=False,
    reporter=None, cancel=None, subtitle_lang=None, subtitle_auto=None,
    subtitles=None, subtitle_delivery=SUBTITLE_DELIVERY_SEPARATE,
    start_time=None, end_time=None,
):
    """Download and merge video and audio into an MP4 file.

    With ceiling=True, quality is a maximum height rather than an exact one.
    When subtitles (or subtitle_lang) are provided, downloads and/or embeds
    those tracks according to subtitle_delivery ('separate', 'embed', or 'both').
    When start_time and end_time are provided, clips the downloaded media to
    that range without touching full downloads.
    Returns a DownloadResult, or raises DownloadError.
    """

    return _download(
        url, "video", quality, output_dir, info, ceiling, reporter, cancel,
        subtitle_lang=subtitle_lang, subtitle_auto=subtitle_auto,
        subtitles=subtitles, subtitle_delivery=subtitle_delivery,
        start_time=start_time, end_time=end_time,
    )


def download_subtitles(
    url, subtitles, output_dir=None, info=None, reporter=None, cancel=None, media_stem=None,
):
    """Download one or more subtitle tracks as .srt files without downloading video.

    Does not require FFmpeg and performs no video download or muxing.
    Preserves successful tracks when individual tracks fail.
    """

    reporter = reporter or Reporter()
    selections = normalize_subtitle_selections(subtitles)
    if not selections:
        raise DownloadError("Select at least one subtitle track.")

    _check_request(url, "subtitles", None, subtitle_delivery=SUBTITLE_DELIVERY_SEPARATE)

    folder = None
    try:
        folder = get_output_directory(output_dir)
        if _is_cancelled(cancel):
            return DownloadResult("cancelled", folder)

        if info is None:
            info = fetch_video_info(url, use_cache=True)

        video_id = (info or {}).get("id")
        if not video_id:
            raise DownloadError("Could not identify this video.")

        if media_stem:
            stem = str(media_stem).strip()
        else:
            safe_title = sanitize_name(
                (info or {}).get("title"),
                max_bytes=max_title_bytes(folder),
                fallback=video_id,
            )
            stem = f"{safe_title} [{video_id}]"

        anchor_path = folder / f"{stem}.srt"

        log.info("Downloading subtitles only (%d tracks) from %s into %s", len(selections), url, folder)
        track_pairs, errors, existing_count, downloaded_count, cancelled = _download_subtitle_tracks(
            url,
            folder,
            anchor_path,
            video_id,
            selections,
            info,
            reporter,
            cancel,
            allow_existing=True,
            convert_vtt=True,
        )
        saved_paths = [p for _, p in track_pairs]
        combined_err = _format_subtitle_errors(errors)

        if cancelled:
            return DownloadResult(
                "cancelled",
                folder,
                saved_paths[0].name if saved_paths else None,
                saved_paths[0] if saved_paths else None,
                subtitle_path=saved_paths[0] if saved_paths else None,
                subtitle_error=combined_err,
                subtitle_paths=saved_paths,
                subtitle_errors=errors,
            )

        if not saved_paths:
            raise DownloadError(combined_err or "Could not download the selected subtitles.")

        status = "exists" if downloaded_count == 0 and existing_count > 0 and not errors else "completed"
        return DownloadResult(
            status,
            folder,
            saved_paths[0].name,
            saved_paths[0],
            subtitle_path=saved_paths[0],
            subtitle_error=combined_err,
            subtitle_paths=saved_paths,
            subtitle_errors=errors,
        )

    except (DownloadCancelled, KeyboardInterrupt):
        return DownloadResult("cancelled", folder)

    except DownloadError:
        raise

    except Exception as error:
        log.error("Subtitle-only download failed for %s", url, exc_info=True)
        raise DownloadError(friendly_error(error)) from error


def download_audio(
    url, bitrate, output_dir=None, info=None, reporter=None, cancel=None,
    start_time=None, end_time=None,
):
    """Download audio with cover art and tags.

    bitrate is an MP3 bitrate (such as 192), or ORIGINAL_AUDIO to save
    source audio as it is, without converting it.
    When start_time and end_time are provided, clips the downloaded audio to
    that range.
    Returns a DownloadResult, or raises DownloadError.
    """

    return _download(
        url, "audio", bitrate, output_dir, info, False, reporter, cancel,
        start_time=start_time, end_time=end_time,
    )


def download_image(
    url, fmt=ORIGINAL_IMAGE, output_dir=None, info=None, reporter=None, cancel=None,
):
    """Download an image (or video thumbnail) as original, PNG, JPG, or WebP."""

    reporter = reporter or Reporter()
    _check_request(url, "image", fmt)

    folder = None
    media_id = None

    try:
        folder = get_output_directory(output_dir)

        if _is_cancelled(cancel):
            return DownloadResult("cancelled", folder)

        if info is None:
            info = fetch_video_info(url)

        image_url = best_image_url(info)
        if not image_url:
            raise DownloadError("No downloadable image found for this link.")

        if not validate_url(image_url, check_dns=True):
            raise DownloadError("Image link is not valid.")

        media_id = sanitize_name(
            info.get("id")
            or hashlib.sha1(image_url.encode("utf-8", errors="ignore")).hexdigest()[:11],
            max_bytes=32,
            fallback="image",
        )
        source_ext = (
            (info.get("ext") or _image_ext_from_url(image_url) or "jpg").lower()
        )
        if source_ext not in _DIRECT_IMAGE_EXTS:
            source_ext = "jpg"

        target_ext = source_ext if fmt == ORIGINAL_IMAGE else fmt
        quality_label = ORIGINAL_IMAGE if fmt == ORIGINAL_IMAGE else fmt

        existing = find_existing_download(
            folder, media_id, target_ext, quality_label, alt_ids=info.get("_alt_ids")
        )
        if existing:
            return DownloadResult("exists", folder, existing.name, existing)

        if fmt != ORIGINAL_IMAGE and target_ext != source_ext and not shutil.which("ffmpeg"):
            raise DownloadError(
                "FFmpeg is required to convert images. "
                "Try Original image instead or install FFmpeg."
            )

        title = info.get("title") or "Image"
        tag = f"[{quality_label}]"
        safe_title = sanitize_name(
            title, max_bytes=max_title_bytes(folder), fallback=media_id
        )
        final_path = folder / f"{safe_title} {tag} [{media_id}].{target_ext}"
        temp_path = folder / f"{safe_title} {tag} [{media_id}].tmp.{source_ext}"

        reporter.message(
            f"Downloading {target_ext.upper()} image..."
        )

        headers = dict(info.get("http_headers") or {})
        headers.setdefault("User-Agent", "Mozilla/5.0")
        req = urllib.request.Request(image_url, headers=headers)
        started = time.monotonic()
        downloaded = 0

        try:
            with _safe_open(req, timeout=20, check_dns=True) as resp:
                ctype = (resp.headers.get("Content-Type") or "").split(";", 1)[0].strip().lower()
                if ctype in _IMAGE_MIME_TO_EXT and not info.get("ext"):
                    detected = _IMAGE_MIME_TO_EXT[ctype]
                    if fmt == ORIGINAL_IMAGE and detected != target_ext:
                        target_ext = detected
                        final_path = folder / f"{safe_title} {tag} [{media_id}].{target_ext}"
                        existing = find_existing_download(
                            folder, media_id, target_ext, quality_label, alt_ids=info.get("_alt_ids")
                        )
                        if existing:
                            return DownloadResult("exists", folder, existing.name, existing)
                    source_ext = detected

                total_hdr = resp.headers.get("Content-Length")
                total = int(total_hdr) if total_hdr and total_hdr.isdigit() else None

                if total and total > IMAGE_MAX_BYTES:
                    raise DownloadError("Image file is larger than the 50 MB limit.")

                with open(temp_path, "wb") as handle:
                    while True:
                        if _is_cancelled(cancel):
                            raise DownloadCancelled()
                        chunk = resp.read(64 * 1024)
                        if not chunk:
                            break
                        downloaded += len(chunk)
                        if downloaded > IMAGE_MAX_BYTES:
                            raise DownloadError(
                                "Image file is larger than the 50 MB limit."
                            )
                        handle.write(chunk)

                        elapsed = max(0.05, time.monotonic() - started)
                        speed = downloaded / elapsed
                        eta = (
                            max(0.0, (total - downloaded) / speed)
                            if total and speed
                            else None
                        )
                        reporter.progress(downloaded, total, speed, eta)
        finally:
            reporter.progress_done()

        if target_ext == source_ext:
            temp_path.replace(final_path)
        else:
            reporter.stage(f"Converting to {target_ext.upper()}...")
            proc = subprocess.run(
                [
                    "ffmpeg", "-y", "-hide_banner", "-loglevel", "error",
                    "-i", str(temp_path), str(final_path),
                ],
                capture_output=True,
                text=True,
                encoding="utf-8",
                errors="replace",
                **_subprocess_creation_flags(),
            )
            try:
                temp_path.unlink()
            except OSError:
                pass
            if proc.returncode != 0 or not final_path.is_file():
                raise DownloadError("Could not convert image format.")

        log.info("Completed image download: %s -> %s", image_url, final_path.name)
        return DownloadResult("completed", folder, final_path.name, final_path)

    except (DownloadCancelled, KeyboardInterrupt):
        for candidate in list(folder.glob(f"*[{media_id}]*.tmp.*")) if folder and media_id else []:
            try:
                candidate.unlink()
            except OSError:
                pass
        return DownloadResult("cancelled", folder)

    except DownloadError:
        raise

    except Exception as error:
        log.error("Image download failed for %s", url, exc_info=True)
        raise DownloadError(friendly_error(error)) from error


def _playlist_entry_url(entry):
    """The page URL to download for one playlist entry."""

    video_id = entry.get("id")
    return (
        entry.get("webpage_url")
        or entry.get("url")
        or (f"https://www.youtube.com/watch?v={video_id}" if video_id else "")
    )


def _prefetch_playlist_info(entry, kind, setting, folder):
    """Fetch full metadata for an entry while the previous item transfers."""

    if kind == "image" or entry.get("_zardit_media_kind") == "image":
        return None
    if entry.get("formats"):
        return None

    video_id = entry.get("id")
    if video_id:
        existing = _existing_result(
            folder,
            video_id,
            _plan(kind, setting, True),
            alt_ids=entry.get("_alt_ids"),
        )
        if existing is not None:
            return None

    url = _playlist_entry_url(entry)
    if not url:
        return None

    try:
        return fetch_video_info(url, use_cache=True)
    except Exception:
        log.debug("Could not prefetch playlist item %s", url, exc_info=True)
        return None


def download_playlist(
    entries,
    kind,
    setting,
    folder_name,
    reporter=None,
    cancel=None,
    max_workers=1,
    image_format=ORIGINAL_IMAGE,
    subtitle_lang=None,
    subtitle_auto=None,
):
    """Download playlist entries sequentially or concurrently into their own folder.

    kind is "video" (setting = maximum height), "audio" (setting = bitrate),
    or "image" (setting = format). For mixed video+image carousels in "video"
    mode, image slides use image_format. A failing item is recorded and the
    playlist continues.
    """

    reporter = reporter or Reporter()

    try:
        folder = get_output_directory() / safe_folder_name(folder_name)
        folder.mkdir(parents=True, exist_ok=True)
    except OSError as error:
        log.error("Could not create playlist folder", exc_info=True)
        raise DownloadError(friendly_error(error)) from error

    log.info("Playlist of %d items into %s", len(entries), folder)
    reporter.message(f"Folder: {folder}")

    result = PlaylistResult(total=len(entries), folder=folder)
    workers = max(1, min(int(max_workers or 1), 4))
    lock = threading.Lock()
    video_locks = {}

    def _entry_lock(vid):
        if not vid:
            return None
        with lock:
            entry_lock = video_locks.get(vid)
            if entry_lock is None:
                entry_lock = threading.Lock()
                video_locks[vid] = entry_lock
            return entry_lock

    def _run_entry(number, entry, prefetched=None):
        if _is_cancelled(cancel):
            with lock:
                result.cancelled = True
            return

        video_id = entry.get("id")
        title = entry.get("title") or video_id or f"Item {number}"

        with lock:
            reporter.playlist_item(number, result.total, title)

        if not video_id and not (entry.get("webpage_url") or entry.get("url")):
            with lock:
                reporter.message(f"{title}: missing video ID.", "error")
                result.failed.append((title, "Missing video ID."))
            return

        entry_url = _playlist_entry_url(entry)
        id_lock = _entry_lock(video_id)

        try:
            is_image_entry = entry.get("_zardit_media_kind") == "image"
            if kind == "audio" and is_image_entry:
                with lock:
                    reporter.message(f"Skipped photo in audio mode: {title}")
                return
            if id_lock is not None:
                id_lock.acquire()
            try:
                if kind == "image" or (kind == "video" and is_image_entry):
                    entry_info = (
                        entry
                        if is_image_entry or best_image_url(entry)
                        else None
                    )
                    img_fmt = setting if kind == "image" else image_format
                    outcome = download_image(
                        entry_url,
                        img_fmt,
                        output_dir=folder,
                        info=entry_info,
                        reporter=reporter,
                        cancel=cancel,
                    )
                else:
                    pre_info = prefetched or (entry if entry.get("formats") else None)
                    dl_kwargs = {"video_id": video_id}
                    if subtitle_lang:
                        dl_kwargs["subtitle_lang"] = subtitle_lang
                        dl_kwargs["subtitle_auto"] = subtitle_auto
                    outcome = _download(
                        entry_url,
                        kind, setting, folder, pre_info, True, reporter, cancel,
                        **dl_kwargs,
                    )
            finally:
                if id_lock is not None:
                    id_lock.release()

        except DownloadError as error:
            with lock:
                reporter.message(str(error), "error")
                result.failed.append((title, str(error)))
            return

        with lock:
            if outcome.status == "completed":
                result.completed += 1
                if outcome.file_path is not None:
                    actual_kind = "image" if (kind == "image" or is_image_entry) else kind
                    chosen_img_fmt = setting if kind == "image" else image_format
                    desc = (
                        f"{chosen_img_fmt.upper()} image"
                        if actual_kind == "image"
                        else _plan(kind, setting, True)["description"]
                    )
                    result.completed_items.append({
                        "title": title,
                        "video_id": video_id,
                        "file_path": outcome.file_path,
                        "kind": actual_kind,
                        "quality": desc,
                        "duration": entry.get("duration"),
                    })

            elif outcome.status == "exists":
                result.skipped += 1
                reporter.message(
                    f"Already downloaded: {outcome.filename}", "warning"
                )

            else:
                result.cancelled = True

    def _submit_daemon_prefetch(entry):
        fut = Future()

        def _worker():
            try:
                fut.set_result(_prefetch_playlist_info(entry, kind, setting, folder))
            except BaseException as exc:
                fut.set_exception(exc)

        threading.Thread(target=_worker, name="zardit-prefetch", daemon=True).start()
        return fut

    if workers == 1 or len(entries) <= 1:
        pending = None

        for number, entry in enumerate(entries, start=1):
            if _is_cancelled(cancel) or result.cancelled:
                result.cancelled = True
                break

            # Collect the metadata resolved during the previous transfer.
            prefetched = None
            if pending is not None:
                try:
                    prefetched = pending.result()
                except Exception:
                    prefetched = None
                pending = None

            if number < len(entries) and not _is_cancelled(cancel):
                pending = _submit_daemon_prefetch(entries[number])

            _run_entry(number, entry, prefetched)

            if result.cancelled:
                break
    else:
        with ThreadPoolExecutor(max_workers=workers) as pool:
            futures = [pool.submit(_run_entry, number, entry) for number, entry in enumerate(entries, start=1)]
            for fut in futures:
                fut.result()

    log.info(
        "Playlist done: %d completed, %d skipped, %d failed%s",
        result.completed, result.skipped, len(result.failed),
        " (cancelled)" if result.cancelled else "",
    )

    return result