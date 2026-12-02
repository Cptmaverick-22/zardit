"""Shared format resolution and image-info helpers."""

from __future__ import annotations

import hashlib
import html
import re
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from config import ORIGINAL_IMAGE
from zardit_core.urls import detect_platform

NOTE_PATTERN = re.compile(r"^(\d{3,4})p")

SUBTITLE_EXT_PRIORITY = ("srt", "vtt", "ass", "ssa", "ttml", "sbv", "lrc", "srv3", "srv2", "srv1")
SUBTITLE_TEXT_EXTS = frozenset(SUBTITLE_EXT_PRIORITY)

_COMMON_SUBTITLE_LANGS = {
    "ar": "Arabic",
    "bn": "Bengali",
    "cs": "Czech",
    "da": "Danish",
    "de": "German",
    "el": "Greek",
    "en": "English",
    "es": "Spanish",
    "fa": "Persian",
    "fi": "Finnish",
    "fr": "French",
    "he": "Hebrew",
    "hi": "Hindi",
    "hu": "Hungarian",
    "id": "Indonesian",
    "it": "Italian",
    "ja": "Japanese",
    "ko": "Korean",
    "mr": "Marathi",
    "ms": "Malay",
    "nl": "Dutch",
    "no": "Norwegian",
    "pl": "Polish",
    "pt": "Portuguese",
    "ro": "Romanian",
    "ru": "Russian",
    "sv": "Swedish",
    "ta": "Tamil",
    "te": "Telugu",
    "th": "Thai",
    "tr": "Turkish",
    "uk": "Ukrainian",
    "ur": "Urdu",
    "vi": "Vietnamese",
    "zh": "Chinese",
    "zh-cn": "Chinese (Simplified)",
    "zh-hans": "Chinese (Simplified)",
    "zh-hant": "Chinese (Traditional)",
    "zh-tw": "Chinese (Traditional)",
}


@dataclass(frozen=True)
class SubtitleTrack:
    """A selectable manual or original auto-generated subtitle track."""

    lang: str
    label: str
    is_auto: bool = False
    exts: tuple[str, ...] = ()


def _subtitle_url_is_translated(url):
    text = str(url or "").strip()
    if not text:
        return False
    try:
        query = parse_qs(urlparse(text).query)
    except ValueError:
        return False
    return bool(query.get("tlang"))


def _subtitle_url_is_hls(url, protocol=None):
    proto = str(protocol or "").strip().lower()
    if proto == "m3u8_native":
        return True
    return "hls_timedtext_playlist" in str(url or "").strip().lower()


def subtitle_track_type_label(track):
    """Return a user-facing origin badge for a SubtitleTrack."""

    if getattr(track, "is_auto", False):
        return "Auto"
    return "Manual"


def _subtitle_lang_label(lang):
    code = str(lang or "").strip()
    low = code.lower()
    if low in _COMMON_SUBTITLE_LANGS:
        return _COMMON_SUBTITLE_LANGS[low]
    base = low.split("-", 1)[0].split(".", 1)[0]
    if base in _COMMON_SUBTITLE_LANGS:
        return f"{_COMMON_SUBTITLE_LANGS[base]} ({code})"
    return code


def extract_subtitle_tracks(info):
    """Extract sorted manual and original auto-generated SubtitleTrack entries.

    Manual tracks come first, followed by original auto-generated tracks.
    Auto-translated tracks (``tlang=`` URLs) and HLS-only duplicates of manual
    tracks are excluded so only reliable original tracks are exposed. Manual and
    auto-generated tracks with the same language code are kept distinct.
    Non-text tracks such as YouTube ``live_chat`` or ``json3``-only entries are
    excluded.
    """

    if not isinstance(info, dict):
        return []

    tracks = []
    seen_tracks = set()
    manual_langs = set()

    for field_name, is_auto in (("subtitles", False), ("automatic_captions", True)):
        raw_map = info.get(field_name)
        if not isinstance(raw_map, dict):
            continue
        for lang, fmt_list in raw_map.items():
            code = str(lang or "").strip()
            if not code or code.lower() == "live_chat":
                continue
            track_key = (code.lower(), is_auto)
            if track_key in seen_tracks:
                continue
            if not isinstance(fmt_list, (list, tuple)):
                continue

            exts = []
            direct_exts = []
            non_hls_urls = []
            hls_urls = []
            name = ""
            for fmt in fmt_list:
                if not isinstance(fmt, dict):
                    continue
                ext = str(fmt.get("ext") or "").strip().lower()
                if ext in SUBTITLE_TEXT_EXTS:
                    if ext not in exts:
                        exts.append(ext)
                    fmt_url = str(fmt.get("url") or "").strip()
                    fmt_proto = fmt.get("protocol")
                    is_hls = _subtitle_url_is_hls(fmt_url, fmt_proto)
                    is_trans = _subtitle_url_is_translated(fmt_url)
                    if not is_hls and not is_trans and ext not in direct_exts:
                        direct_exts.append(ext)
                    if fmt_url:
                        if is_hls:
                            hls_urls.append(fmt_url)
                        else:
                            non_hls_urls.append(fmt_url)
                if not name and isinstance(fmt.get("name"), str):
                    candidate = fmt["name"].strip()
                    if candidate:
                        name = candidate

            if not exts:
                continue

            # Exclude tracks whose non-HLS URLs are all auto-translated (tlang=).
            if non_hls_urls and all(_subtitle_url_is_translated(u) for u in non_hls_urls):
                continue

            # Exclude stray HLS-only auto entries when a manual track already exists.
            if is_auto and not non_hls_urls and hls_urls and code.lower() in manual_langs:
                continue

            usable_exts = direct_exts or exts
            ordered_exts = tuple(
                sorted(
                    usable_exts,
                    key=lambda e: SUBTITLE_EXT_PRIORITY.index(e)
                    if e in SUBTITLE_EXT_PRIORITY
                    else len(SUBTITLE_EXT_PRIORITY),
                )
            )
            seen_tracks.add(track_key)
            if not is_auto:
                manual_langs.add(code.lower())
            tracks.append(
                SubtitleTrack(
                    lang=code,
                    label=name or _subtitle_lang_label(code),
                    is_auto=is_auto,
                    exts=ordered_exts,
                )
            )

    def _sort_key(track):
        low = track.lang.lower()
        is_en = low == "en" or low.startswith("en-")
        is_orig = low.endswith("-orig") or low.endswith(".orig")
        return (
            1 if track.is_auto else 0,
            0 if is_orig else 1,
            0 if is_en else 1,
            track.label.lower(),
            low,
        )

    tracks.sort(key=_sort_key)
    return tracks


def subtitle_availability_summary(tracks):
    """Return a concise availability label for UI quality pickers."""

    if not tracks:
        return "No subtitles"
    manual = sum(1 for t in tracks if not t.is_auto)
    auto = sum(1 for t in tracks if t.is_auto)
    if manual and auto:
        return f"{manual} manual · {auto} auto"
    if manual:
        return f"{manual} {'language' if manual == 1 else 'languages'}"
    return f"{auto} auto-generated"

_IMAGE_FORMAT_META = {
    ORIGINAL_IMAGE: ("No Conversion", "Native image format and resolution"),
    "png": ("Lossless", "PNG · High-quality lossless image"),
    "jpg": ("Universal", "JPG · Compact & widely compatible"),
    "webp": ("Modern", "WebP · Small file size"),
}

IMAGE_MAX_BYTES = 50 * 1024 * 1024
_IMAGE_MIME_TO_EXT = {
    "image/jpeg": "jpg",
    "image/jpg": "jpg",
    "image/png": "png",
    "image/webp": "webp",
    "image/gif": "gif",
    "image/bmp": "bmp",
    "image/avif": "avif",
}
_DIRECT_IMAGE_EXTS = ("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")
_OG_TAG_RE = re.compile(
    r'<meta[^>]+(?:property|name)=["\']([^"\']+)["\'][^>]+content=["\']([^"\']*)["\']'
    r'|<meta[^>]+content=["\']([^"\']*)["\'][^>]+(?:property|name)=["\']([^"\']+)["\']',
    re.IGNORECASE,
)


def parse_og_meta(raw_html):
    """Extract first-seen OpenGraph/Twitter meta tags from HTML."""

    meta = {}
    for match in _OG_TAG_RE.finditer(raw_html or ""):
        key = (match.group(1) or match.group(4) or "").lower()
        val = html.unescape(match.group(2) or match.group(3) or "").strip()
        if key and val and key not in meta:
            meta[key] = val
    return meta


def is_image_gallery_entries(entries):
    """True when playlist/carousel entries are all images."""

    return bool(entries) and all(
        e.get("_zardit_media_kind") == "image" for e in entries
    )


def playlist_kind_counts(entries):
    """Return (image_count, video_count) for a playlist or carousel entry list."""

    images = sum(1 for e in (entries or ()) if e.get("_zardit_media_kind") == "image")
    videos = len(entries or ()) - images
    return images, videos


def is_mixed_playlist_entries(entries):
    """True when playlist/carousel entries contain both images and videos."""

    images, videos = playlist_kind_counts(entries)
    return images > 0 and videos > 0


def resolution_label(video_format):
    """The resolution a source calls a format, such as 1080 for '1080p60'."""

    note = video_format.get("format_note") or ""
    match = NOTE_PATTERN.match(note)
    if match:
        return int(match.group(1))

    height = video_format.get("height")
    width = video_format.get("width")
    if height and width:
        return min(height, width)

    if height:
        return height

    ext = (video_format.get("ext") or "").lower()
    if ext in ("mp4", "webm", "mov", "mkv"):
        fmt_id = (video_format.get("format_id") or "").lower()
        note_low = note.lower()
        if fmt_id in ("hd", "dash_hd") or re.search(r"\bhd\b", note_low):
            return 720
        if fmt_id in ("sd", "dash_sd") or re.search(r"\bsd\b", note_low):
            return 480

    return None


def _image_ext_from_url(url):
    try:
        parsed = urlparse(url)
    except ValueError:
        return None

    path = parsed.path.lower()
    for ext in _DIRECT_IMAGE_EXTS:
        if path.endswith(f".{ext}"):
            return "jpg" if ext == "jpeg" else ext

    fmt = (parse_qs(parsed.query).get("format") or [None])[0]
    if fmt and fmt.lower() in _DIRECT_IMAGE_EXTS:
        return "jpg" if fmt.lower() == "jpeg" else fmt.lower()

    return None


def _make_image_info(
    url, title="", ext=None, size=None, channel="", media_id="", width=None, height=None, headers=None
):
    ext = ext or _image_ext_from_url(url) or "jpg"
    vid = media_id or hashlib.sha1(url.encode("utf-8", errors="ignore")).hexdigest()[:11]
    fmt_entry = {
        "format_id": "image",
        "url": url,
        "ext": ext,
        "vcodec": "images",
        "filesize": size,
        "width": width,
        "height": height,
    }
    if headers:
        fmt_entry["http_headers"] = dict(headers)
    info = {
        "_zardit_media_kind": "image",
        "id": vid,
        "title": title or Path(urlparse(url).path).stem or "Image",
        "uploader": channel or detect_platform(url),
        "thumbnail": url,
        "image_url": url,
        "ext": ext,
        "filesize": size,
        "width": width,
        "height": height,
        "webpage_url": url,
        "formats": [fmt_entry],
    }
    if headers:
        info["http_headers"] = dict(headers)
    return info
