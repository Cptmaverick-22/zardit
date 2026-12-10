"""Stream size probing, FFprobe inspection, and FFmpeg time-range clipping helpers."""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import sys
import time
import urllib.request
from pathlib import Path
from urllib.parse import urlparse

from zardit_core.errors import DownloadCancelled, DownloadError
from zardit_core.formats import format_clip_timestamp
from zardit_core.urls import safe_urlopen, validate_url

SIZE_PROBE_TIMEOUT = 3
MANIFEST_EXTS = (".m3u8", ".mpd")


def subprocess_creation_flags() -> dict:
    """Platform-specific subprocess flags (suppresses console flash on Windows)."""

    return {"creationflags": 0x08000000} if sys.platform == "win32" else {}


def probe_stream_size(stream, probe_cache, open_url=None):
    """Query Content-Length via HEAD (or 1-byte Range) for direct HTTPS streams."""

    url = stream.get("url")
    if not isinstance(url, str) or not url.startswith("https://") or not validate_url(url, check_dns=True):
        return None

    protocol = (stream.get("protocol") or "").lower()
    if protocol and protocol not in ("http", "https"):
        return None

    path = urlparse(url).path.lower()
    if path.endswith(MANIFEST_EXTS):
        return None

    if url in probe_cache:
        return probe_cache[url]

    open_fn = open_url or safe_urlopen
    headers = dict(stream.get("http_headers") or {})
    headers.setdefault("User-Agent", "Mozilla/5.0")
    headers.setdefault("Accept-Encoding", "identity")

    size = None
    try:
        req = urllib.request.Request(url, headers=headers, method="HEAD")
        with open_fn(req, timeout=SIZE_PROBE_TIMEOUT, check_dns=True, require_https=True) as resp:
            length = resp.headers.get("Content-Length")
            if length and length.isdigit() and int(length) > 0:
                size = int(length)
    except Exception:
        size = None

    if size is None:
        try:
            range_headers = {**headers, "Range": "bytes=0-0"}
            req = urllib.request.Request(url, headers=range_headers, method="GET")
            with open_fn(req, timeout=SIZE_PROBE_TIMEOUT, check_dns=True, require_https=True) as resp:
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


def streams_size(selected, probe_cache=None, open_url=None):
    """Combined size in bytes of a selection's streams, or None."""

    streams = selected.get("requested_formats") or [selected]
    duration = selected.get("duration")
    total = 0

    for stream in streams:
        size = stream.get("filesize") or stream.get("filesize_approx")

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
                size = probe_stream_size(stream, probe_cache, open_url=open_url)

        if not size:
            return None

        total += size

    return int(total)


def _is_cancelled(cancel) -> bool:
    return cancel is not None and cancel.is_set()


def run_ffmpeg_cancellable(cmd, cancel):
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
        **subprocess_creation_flags(),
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


def ffprobe_media_details(media_path, which_fn=None):
    """Inspect duration and stream presence via ffprobe, or None if unavailable."""

    which = which_fn or shutil.which
    ffprobe_bin = which("ffprobe")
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
            **subprocess_creation_flags(),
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


def ffprobe_nearest_keyframe_before(video_path, target_sec, which_fn=None):
    """Return the latest video keyframe PTS <= target_sec + 0.05s near target_sec, or None."""

    which = which_fn or shutil.which
    ffprobe_bin = which("ffprobe")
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
            **subprocess_creation_flags(),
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


def verify_clipped_output(out_path, kind, expected_dur, expect_audio=None, which_fn=None):
    """Verify clipped output file exists, is non-trivial, and has valid streams/duration."""

    path = Path(out_path)
    min_bytes = 1024 if kind == "video" else 256
    if not path.is_file() or path.stat().st_size <= min_bytes:
        return False

    details = ffprobe_media_details(path, which_fn=which_fn)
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


def trim_media_with_ffmpeg(
    src_path, dest_path, clip, kind, setting, reporter, cancel, which_fn=None
):
    """Trim src_path to [clip.start_seconds, clip.end_seconds] into dest_path.

    Uses lossless stream copy when accurate (audio streams, start == 0, or
    keyframe-aligned video start within 0.25s) and re-encodes video only when
    mid-GOP trimming requires frame accuracy. Never overwrites an existing
    valid dest_path.
    """

    which = which_fn or shutil.which
    ffmpeg_bin = which("ffmpeg")
    if not ffmpeg_bin:
        raise DownloadError("FFmpeg is required to trim media clips.")
    if _is_cancelled(cancel):
        raise DownloadCancelled()

    src = Path(src_path)
    dest = Path(dest_path)
    if not src.is_file() or src.stat().st_size == 0:
        raise DownloadError("Downloaded media file is missing or empty.")

    details = ffprobe_media_details(src, which_fn=which)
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

            rc, err = run_ffmpeg_cancellable(copy_cmd, cancel)
            if rc != 0 or not verify_clipped_output(tmp_out, "audio", clip_dur, which_fn=which):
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
                rc, err = run_ffmpeg_cancellable(reenc_cmd, cancel)
                if rc != 0 or not verify_clipped_output(tmp_out, "audio", clip_dur, which_fn=which):
                    tmp_out.unlink(missing_ok=True)
                    detail = err.strip().splitlines()[-1][:180] if err.strip() else f"FFmpeg exited with code {rc}."
                    raise DownloadError(f"Failed to trim audio clip: {detail}")
        else:
            if clip.start_seconds == 0:
                can_stream_copy = True
            else:
                nearest_kf = ffprobe_nearest_keyframe_before(src, float(clip.start_seconds), which_fn=which)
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
                rc, _ = run_ffmpeg_cancellable(copy_cmd, cancel)
                if rc == 0 and verify_clipped_output(tmp_out, "video", clip_dur, expect_audio=expect_audio, which_fn=which):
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
                    rc, err = run_ffmpeg_cancellable(reenc_cmd, cancel)
                    last_err = err
                    if rc == 0 and verify_clipped_output(tmp_out, "video", clip_dur, expect_audio=expect_audio, which_fn=which):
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
