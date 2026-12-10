"""Image metadata, probing, and format-option helpers."""

from __future__ import annotations

import urllib.request

from config import IMAGE_FORMATS, ORIGINAL_IMAGE
from zardit_core.formats import (
    _DIRECT_IMAGE_EXTS,
    _IMAGE_FORMAT_META,
    _IMAGE_MIME_TO_EXT,
    FormatOption,
    _image_ext_from_url,
    _make_image_info,
    parse_og_meta,
)
from zardit_core.urls import detect_platform, is_cropped_thumb_url, safe_urlopen, validate_url


def probe_direct_image(url, open_url=None, timeout=3):
    """Probe direct image URLs via HEAD and return image info dict or None."""

    if not isinstance(url, str) or not url.startswith("https://") or not validate_url(url, check_dns=True):
        return None

    open_fn = open_url or safe_urlopen
    ext_hint = _image_ext_from_url(url)
    try:
        req = urllib.request.Request(
            url, headers={"User-Agent": "Mozilla/5.0"}, method="HEAD"
        )
        with open_fn(req, timeout=timeout, check_dns=True, require_https=True) as resp:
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


def is_brand_logo_or_login_page(title, img_url):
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


def extract_og_image(url, open_url=None):
    """Fetch OpenGraph/Twitter image metadata from a generic public page."""

    open_fn = open_url or safe_urlopen
    try:
        req = urllib.request.Request(
            url, headers={"User-Agent": "Mozilla/5.0"}
        )
        with open_fn(req, timeout=8, check_dns=True, require_https=True) as resp:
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
    if is_brand_logo_or_login_page(title, img_url):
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
        uncropped = 1 if not is_cropped_thumb_url(url) else 0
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


def is_image_only_info(info, available_qualities_fn):
    """True when the fetched item is an image post without video streams."""

    if not info:
        return False
    if info.get("_zardit_media_kind") == "image":
        return True
    return not available_qualities_fn(info) and bool(best_image_url(info))


def image_format_options(info=None, available_qualities_fn=None):
    """Return structured FormatOption objects for image downloads (without size estimates)."""

    img_url = best_image_url(info)
    url_ext = _image_ext_from_url(img_url or "") if img_url else None
    info_ext = ((info or {}).get("ext") or "").lower()
    is_img_only = (
        is_image_only_info(info, available_qualities_fn)
        if available_qualities_fn is not None
        else bool(info and info.get("_zardit_media_kind") == "image")
    )
    if is_img_only and info_ext in _DIRECT_IMAGE_EXTS:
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
