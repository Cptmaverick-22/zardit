"""Threads post & carousel extraction helpers."""

from __future__ import annotations

import hashlib
import json
import re
import urllib.request

from zardit_core.formats import _make_image_info, parse_og_meta, resolution_label
from zardit_core.instagram import (
    _THREADS_DASH_RE,
    _THREADS_DIMS_RE,
    _THREADS_HEADERS,
    _THREADS_MEDIA_HEADERS,
    _THREADS_VIDEO_URL_RE,
    _THREADS_VIDEO_VERSIONS_RE,
    _decode_json_str,
    _parse_threads_dash_manifest,
    extract_threads_post_url,
    parse_threads_embed_slides,
)
from zardit_core.urls import detect_platform, safe_urlopen


def extract_threads_media(url, open_url=None):
    """Extract video (and fallback image/carousel) info directly from Threads HTML."""

    if detect_platform(url) != "Threads":
        return None

    open_fn = open_url or safe_urlopen

    try:
        req = urllib.request.Request(url, headers=dict(_THREADS_HEADERS))
        with open_fn(req, timeout=10, check_dns=True, require_https=True) as resp:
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
            with open_fn(crawler_req, timeout=8, check_dns=True, require_https=True) as cresp:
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
            with open_fn(embed_req, timeout=10, check_dns=True, require_https=True) as eresp:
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
