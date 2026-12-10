"""Shared format resolution and image-info helpers."""

from __future__ import annotations

import hashlib
import html
import math
import re
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from config import ORIGINAL_IMAGE
from zardit_core.urls import detect_platform

NOTE_PATTERN = re.compile(r"^(\d{3,4})p")

SUBTITLE_EXT_PRIORITY = ("srt", "vtt", "ass", "ssa", "ttml", "sbv", "lrc", "srv3", "srv2", "srv1")
SUBTITLE_TEXT_EXTS = frozenset(SUBTITLE_EXT_PRIORITY)

SUBTITLE_MODE_VIDEO_ONLY = "video_only"
SUBTITLE_MODE_VIDEO_WITH_SUBS = "video_with_subs"
SUBTITLE_MODE_SUBTITLES_ONLY = "subtitles_only"
SUBTITLE_WORKFLOW_MODES = (
    SUBTITLE_MODE_VIDEO_ONLY,
    SUBTITLE_MODE_VIDEO_WITH_SUBS,
    SUBTITLE_MODE_SUBTITLES_ONLY,
)

SUBTITLE_DELIVERY_SEPARATE = "separate"
SUBTITLE_DELIVERY_EMBED = "embed"
SUBTITLE_DELIVERY_BOTH = "both"
SUBTITLE_DELIVERIES = (
    SUBTITLE_DELIVERY_SEPARATE,
    SUBTITLE_DELIVERY_EMBED,
    SUBTITLE_DELIVERY_BOTH,
)

_ISO_639_1_TO_2 = {
    "ar": "ara",
    "bn": "ben",
    "cs": "ces",
    "da": "dan",
    "de": "deu",
    "el": "ell",
    "en": "eng",
    "es": "spa",
    "fa": "fas",
    "fi": "fin",
    "fr": "fra",
    "he": "heb",
    "hi": "hin",
    "hu": "hun",
    "id": "ind",
    "it": "ita",
    "ja": "jpn",
    "ko": "kor",
    "mr": "mar",
    "ms": "msa",
    "nl": "nld",
    "no": "nor",
    "pl": "pol",
    "pt": "por",
    "ro": "ron",
    "ru": "rus",
    "sv": "swe",
    "ta": "tam",
    "te": "tel",
    "th": "tha",
    "tr": "tur",
    "uk": "ukr",
    "ur": "urd",
    "vi": "vie",
    "zh": "zho",
}

_VTT_TS_RE = re.compile(
    r"^\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})(?:\s+.*)?$"
)
_VTT_INLINE_TAG_RE = re.compile(r"</?(?:c(?:\.[^>]*)?|v(?:\s+[^>]*)?|lang(?:\s+[^>]*)?|\d{1,2}:\d{2}(?::\d{2})?\.\d{3})>", re.IGNORECASE)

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


@dataclass
class FormatOption:
    value: int | str
    label: str
    badge: str = ""
    details: str = ""
    size: int | None = None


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


def iso639_2_code(lang):
    """Map a BCP-47 / yt-dlp subtitle code (e.g. 'en-US', 'hi-orig') to ISO 639-2."""

    code = str(lang or "").strip().lower()
    if not code:
        return "und"
    base = re.split(r"[-._]", code, maxsplit=1)[0]
    if base in _ISO_639_1_TO_2:
        return _ISO_639_1_TO_2[base]
    if len(base) == 3 and base.isalpha() and base.isascii():
        return base
    return "und"


def _normalize_srt_ts(ts):
    parts = ts.strip().replace(".", ",").split(":")
    if len(parts) == 2:
        return f"00:{parts[0].zfill(2)}:{parts[1]}"
    if len(parts) == 3:
        return f"{parts[0].zfill(2)}:{parts[1].zfill(2)}:{parts[2]}"
    return ts.strip().replace(".", ",")


def convert_vtt_to_srt(vtt_text):
    """Convert WebVTT text into SubRip (.srt) text without requiring FFmpeg."""

    if not vtt_text:
        return ""
    cleaned = str(vtt_text).lstrip("\ufeff").replace("\r\n", "\n").replace("\r", "\n")
    blocks = re.split(r"\n{2,}", cleaned.strip())
    cues = []
    for idx, block in enumerate(blocks):
        lines = [line for line in block.split("\n") if line.strip() != ""]
        if not lines:
            continue
        first = lines[0].strip()
        upper = first.upper()
        if idx == 0 and upper.startswith("WEBVTT"):
            continue
        if upper.startswith(("NOTE", "STYLE", "REGION")):
            continue

        timing_idx = -1
        for pos, line in enumerate(lines[:2]):
            if _VTT_TS_RE.match(line):
                timing_idx = pos
                break
        if timing_idx < 0:
            continue

        match = _VTT_TS_RE.match(lines[timing_idx])
        start = _normalize_srt_ts(match.group(1))
        end = _normalize_srt_ts(match.group(2))
        body_lines = []
        for raw_line in lines[timing_idx + 1 :]:
            text_line = _VTT_INLINE_TAG_RE.sub("", raw_line).strip()
            if text_line:
                body_lines.append(text_line)
        if not body_lines:
            continue
        cues.append(f"{len(cues) + 1}\n{start} --> {end}\n" + "\n".join(body_lines))

    return ("\n\n".join(cues) + "\n") if cues else ""


def normalize_subtitle_selections(subtitles=None, subtitle_lang=None, subtitle_auto=None):
    """Normalize single or multi subtitle selections into unique (lang, is_auto) tuples."""

    items = []
    if subtitles:
        for entry in subtitles:
            if isinstance(entry, SubtitleTrack):
                lang, is_auto = entry.lang, entry.is_auto
            elif isinstance(entry, dict):
                lang = entry.get("lang")
                is_auto = bool(entry.get("is_auto", False))
            elif isinstance(entry, (tuple, list)) and len(entry) >= 1:
                lang = entry[0]
                is_auto = bool(entry[1]) if len(entry) > 1 else False
            elif isinstance(entry, str):
                lang = entry
                is_auto = False
            else:
                continue
            code = str(lang or "").strip()
            if code:
                items.append((code, bool(is_auto)))
    elif subtitle_lang:
        code = str(subtitle_lang or "").strip()
        if code:
            items.append((code, bool(subtitle_auto)))

    deduped = []
    seen = set()
    for code, is_auto in items:
        key = (code.lower(), is_auto)
        if key not in seen:
            seen.add(key)
            deduped.append((code, is_auto))
    return deduped


def subtitle_track_display(track_or_lang, is_auto=False):
    """Human-readable subtitle label like 'English (en) · Manual'."""

    if isinstance(track_or_lang, SubtitleTrack):
        lang = track_or_lang.lang
        label = track_or_lang.label
        auto = track_or_lang.is_auto
    else:
        lang = str(track_or_lang or "").strip()
        label = _subtitle_lang_label(lang)
        auto = bool(is_auto)
    base = lang if label.lower() == lang.lower() else f"{label} ({lang})"
    return f"{base} · {'Auto' if auto else 'Manual'}"


def subtitle_selection_summary(tracks, selected_keys, empty_text="None (video only)"):
    """Summarize zero, one, or multiple selected subtitle tracks for UI triggers."""

    if not tracks:
        return "No subtitles available"
    selected_tracks = []
    track_by_key = {(t.lang.lower(), t.is_auto): t for t in tracks}
    for lang, is_auto in normalize_subtitle_selections(selected_keys):
        matched = track_by_key.get((lang.lower(), bool(is_auto)))
        if matched is not None:
            selected_tracks.append(matched)
    if not selected_tracks:
        return empty_text
    if len(selected_tracks) == 1:
        return subtitle_track_display(selected_tracks[0])
    preview = ", ".join(
        f"{t.lang} {'Auto' if t.is_auto else 'Manual'}" for t in selected_tracks[:2]
    )
    if len(selected_tracks) > 2:
        preview += f", +{len(selected_tracks) - 2}"
    return f"{len(selected_tracks)} subtitles ({preview})"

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


_CLIP_MM_SS_RE = re.compile(r"^(\d{1,3}):(\d{2})$")
_CLIP_HH_MM_SS_RE = re.compile(r"^(\d{1,3}):(\d{2}):(\d{2})$")
_SRT_CUE_TS_RE = re.compile(
    r"^\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})(.*)$"
)


def format_clip_timestamp(seconds: int | float) -> str:
    """Format non-negative integer seconds as MM:SS or HH:MM:SS."""

    total = max(0, int(seconds))
    hours, rem = divmod(total, 3600)
    minutes, secs = divmod(rem, 60)
    if hours > 0:
        return f"{hours:02d}:{minutes:02d}:{secs:02d}"
    return f"{minutes:02d}:{secs:02d}"


def format_clip_slug(seconds: int | float) -> str:
    """Format seconds as a filesystem-safe tag component (no colons)."""

    total = max(0, int(seconds))
    hours, rem = divmod(total, 3600)
    minutes, secs = divmod(rem, 60)
    if hours > 0:
        return f"{hours:02d}h{minutes:02d}m{secs:02d}s"
    return f"{minutes:02d}m{secs:02d}s"


@dataclass(frozen=True)
class ClipRange:
    """Validated start/end time range in seconds."""

    start_seconds: int
    end_seconds: int

    @property
    def duration_seconds(self) -> int:
        return self.end_seconds - self.start_seconds

    @property
    def start_label(self) -> str:
        return format_clip_timestamp(self.start_seconds)

    @property
    def end_label(self) -> str:
        return format_clip_timestamp(self.end_seconds)

    @property
    def duration_label(self) -> str:
        return format_clip_timestamp(self.duration_seconds)

    @property
    def file_tag(self) -> str:
        return f"{format_clip_slug(self.start_seconds)}-{format_clip_slug(self.end_seconds)}"


def parse_clip_timestamp(value: str | None) -> int | None:
    """Parse MM:SS or HH:MM:SS into non-negative integer seconds.

    Returns None when value is empty/blank; raises ValueError on malformed or
    negative inputs.
    """

    if value is None:
        return None
    if not isinstance(value, str):
        raise ValueError("Timestamp must be text in MM:SS or HH:MM:SS format.")
    text = value.strip()
    if not text:
        return None

    m_hms = _CLIP_HH_MM_SS_RE.match(text)
    if m_hms:
        hours = int(m_hms.group(1))
        minutes = int(m_hms.group(2))
        secs = int(m_hms.group(3))
        if minutes >= 60 or secs >= 60:
            raise ValueError("Invalid timestamp. Minutes and seconds must be below 60.")
        return hours * 3600 + minutes * 60 + secs

    m_ms = _CLIP_MM_SS_RE.match(text)
    if m_ms:
        minutes = int(m_ms.group(1))
        secs = int(m_ms.group(2))
        if secs >= 60:
            raise ValueError("Invalid timestamp. Seconds must be below 60.")
        return minutes * 60 + secs

    raise ValueError("Invalid timestamp. Use MM:SS or HH:MM:SS.")


def validate_clip_range(
    start_text: str | None,
    end_text: str | None,
    duration_seconds: int | float | None = None,
) -> tuple[ClipRange | None, str | None]:
    """Validate optional start/end timestamps against each other and source duration.

    Returns (ClipRange | None, error_message | None). When both inputs are empty,
    returns (None, None) to preserve full-length downloads.
    """

    s_raw = "" if start_text is None else str(start_text).strip()
    e_raw = "" if end_text is None else str(end_text).strip()

    if not s_raw and not e_raw:
        return None, None
    if s_raw and not e_raw:
        return None, "Enter an end time (or clear start time for the full video)."
    if e_raw and not s_raw:
        return None, "Enter a start time (or clear end time for the full video)."

    try:
        start_sec = parse_clip_timestamp(s_raw)
    except ValueError as err:
        return None, f"Start time: {err}"

    try:
        end_sec = parse_clip_timestamp(e_raw)
    except ValueError as err:
        return None, f"End time: {err}"

    if start_sec is None or end_sec is None or start_sec < 0 or end_sec < 0:
        return None, "Timestamps cannot be negative."
    if end_sec <= start_sec:
        return None, "End time must be greater than start time."

    dur_val = None
    if (
        isinstance(duration_seconds, (int, float))
        and not isinstance(duration_seconds, bool)
        and math.isfinite(duration_seconds)
        and duration_seconds > 0
    ):
        dur_val = float(duration_seconds)

    if dur_val is not None:
        dur_label = format_clip_timestamp(int(dur_val))
        if start_sec >= dur_val:
            return (
                None,
                f"Start time ({format_clip_timestamp(start_sec)}) must be less than duration ({dur_label}).",
            )
        if end_sec > dur_val:
            return (
                None,
                f"End time ({format_clip_timestamp(end_sec)}) exceeds duration ({dur_label}).",
            )

    return ClipRange(start_seconds=start_sec, end_seconds=end_sec), None


def parse_clip_range(
    start_text: str | None,
    end_text: str | None,
    duration_seconds: int | float | None = None,
) -> ClipRange | None:
    """Validate optional start/end timestamps, raising ValueError on failure."""

    clip, err = validate_clip_range(start_text, end_text, duration_seconds=duration_seconds)
    if err:
        raise ValueError(err)
    return clip


def _format_srt_ms(ms: int) -> str:
    ms = max(0, int(ms))
    hours, rem = divmod(ms, 3_600_000)
    minutes, rem = divmod(rem, 60_000)
    secs, millis = divmod(rem, 1_000)
    return f"{hours:02d}:{minutes:02d}:{secs:02d},{millis:03d}"


def trim_srt_to_range(srt_text: str, start_seconds: float, end_seconds: float) -> str:
    """Trim and shift SRT subtitle cues to [start_seconds, end_seconds] starting at 00:00:00."""

    if not srt_text or end_seconds <= start_seconds:
        return ""
    start_ms = max(0, int(round(start_seconds * 1000)))
    end_ms = max(start_ms, int(round(end_seconds * 1000)))
    cleaned = str(srt_text).lstrip("\ufeff").replace("\r\n", "\n").replace("\r", "\n")
    blocks = re.split(r"\n{2,}", cleaned.strip())
    kept = []

    for block in blocks:
        lines = [line for line in block.split("\n") if line.strip() != ""]
        if not lines:
            continue
        timing_idx = -1
        match = None
        for idx, line in enumerate(lines[:2]):
            m = _SRT_CUE_TS_RE.match(line)
            if m:
                timing_idx = idx
                match = m
                break
        if timing_idx < 0 or match is None:
            continue

        cue_start = (
            int(match.group(1)) * 3_600_000
            + int(match.group(2)) * 60_000
            + int(match.group(3)) * 1_000
            + int(match.group(4))
        )
        cue_end = (
            int(match.group(5)) * 3_600_000
            + int(match.group(6)) * 60_000
            + int(match.group(7)) * 1_000
            + int(match.group(8))
        )
        suffix = match.group(9) or ""
        if cue_end <= start_ms or cue_start >= end_ms:
            continue

        adj_start = max(0, cue_start - start_ms)
        adj_end = min(end_ms - start_ms, cue_end - start_ms)
        if adj_end <= adj_start:
            continue

        body = "\n".join(lines[timing_idx + 1 :]).strip()
        if not body:
            continue
        kept.append(
            f"{len(kept) + 1}\n{_format_srt_ms(adj_start)} --> {_format_srt_ms(adj_end)}{suffix}\n{body}"
        )

    return ("\n\n".join(kept) + "\n") if kept else ""


def format_selection_ranges(indices) -> str:
    """Format 1-based integers like [1, 2, 3, 5] as '1-3, 5'."""

    numbers = sorted({int(i) for i in indices if isinstance(i, int) and not isinstance(i, bool) and i >= 1})
    if not numbers:
        return ""

    parts = []
    start = end = numbers[0]
    for number in numbers[1:]:
        if number == end + 1:
            end = number
        else:
            parts.append(str(start) if start == end else f"{start}-{end}")
            start = end = number
    parts.append(str(start) if start == end else f"{start}-{end}")
    return ", ".join(parts)


def _has_open_ended_range(range_text: str) -> bool:
    for part in (range_text or "").split(","):
        p = part.strip()
        if not p or "-" not in p:
            continue
        if p.startswith("-") or p.endswith("-"):
            return True
    return False


def resolve_restored_selection(
    saved: dict | None,
    total: int,
    entry_ids: list[str] | None,
    parse_range_fn,
    expected_kind: str = "",
) -> tuple[list[int], str] | None:
    """Resolve a saved per-URL playlist/carousel selection safely against current items.

    Returns (sorted_1_based_indices, range_text) if a safe partial subset can
    be restored, or None when the caller should fall back to selecting all items.
    """

    if not isinstance(saved, dict) or total <= 1:
        return None

    saved_kind = str(saved.get("kind") or "").strip()
    if expected_kind and saved_kind and saved_kind != expected_kind:
        return None

    saved_range = str(saved.get("range") or "").strip()
    raw_indices = saved.get("indices")
    saved_indices = [
        i for i in (raw_indices if isinstance(raw_indices, list) else [])
        if isinstance(i, int) and not isinstance(i, bool)
    ]
    raw_ids = saved.get("item_ids")
    saved_ids = [
        str(x).strip()
        for x in (raw_ids if isinstance(raw_ids, list) else [])
        if str(x).strip()
    ]
    saved_total = saved.get("total")

    if saved_range and _has_open_ended_range(saved_range):
        parsed = parse_range_fn(saved_range, total)
        if not parsed or len(parsed) >= total:
            return None
        return sorted(parsed), saved_range

    clean_entry_ids = [str(x or "").strip() for x in (entry_ids or [])]
    has_distinct_ids = (
        len(clean_entry_ids) == total
        and all(clean_entry_ids)
        and len(set(clean_entry_ids)) == total
    )

    if saved_ids and has_distinct_ids:
        id_to_index = {eid: idx + 1 for idx, eid in enumerate(clean_entry_ids)}
        matched = sorted({id_to_index[sid] for sid in saved_ids if sid in id_to_index})
        if not matched or len(matched) >= total:
            return None
        parsed_saved = parse_range_fn(saved_range, total) if saved_range else None
        display_range = (
            saved_range
            if (saved_range and parsed_saved == set(matched))
            else format_selection_ranges(matched)
        )
        return matched, display_range

    if not isinstance(saved_total, int) or isinstance(saved_total, bool) or saved_total != total:
        return None

    if saved_range:
        parsed = parse_range_fn(saved_range, total)
        if not parsed or len(parsed) >= total:
            return None
        return sorted(parsed), saved_range

    valid_indices = sorted({i for i in saved_indices if 1 <= i <= total})
    if not valid_indices or len(valid_indices) >= total:
        return None
    return valid_indices, format_selection_ranges(valid_indices)
