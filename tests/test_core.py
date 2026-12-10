import json
import socket
import sys
import tempfile
import threading
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from zardit_core.formats import (
    ClipRange,
    convert_vtt_to_srt,
    extract_subtitle_tracks,
    format_clip_timestamp,
    format_selection_ranges,
    iso639_2_code,
    normalize_subtitle_selections,
    parse_clip_timestamp,
    resolve_restored_selection,
    trim_srt_to_range,
    validate_clip_range,
)
from zardit_core.urls import (
    canonical_selection_url,
    detect_known_platform_url,
    has_private_dns_resolution,
    is_unsupported_reddit_url,
    selection_url_key,
)
import desktop
from downloader import (
    DownloadCancelled,
    DownloadError,
    PlaylistLinkError,
    ProgressTracker,
    Reporter,
    cleanup_incomplete_files,
    detect_platform,
    find_existing_download,
    format_duration,
    format_file_size,
    has_playlist_and_video,
    is_mix_list,
    is_video_entry,
    parse_range,
    sanitize_name,
    validate_url,
    validate_youtube_url,
)


class SanitizeNameTests(unittest.TestCase):
    def test_replaces_and_removes_unsafe_characters(self):
        self.assertEqual(
            sanitize_name('Part 1: What?? | "Best" *Live*...'),
            "Part 1 - What - 'Best' Live",
        )

    def test_slashes_become_dashes(self):
        self.assertEqual(sanitize_name("a/b\\c"), "a-b-c")

    def test_reserved_windows_names(self):
        self.assertEqual(sanitize_name("CON"), "_CON")

    def test_empty_uses_fallback(self):
        self.assertEqual(sanitize_name(""), "untitled")
        self.assertEqual(sanitize_name("???", fallback="x"), "x")

    def test_leading_and_trailing_dots(self):
        self.assertEqual(sanitize_name("..hidden."), "hidden")

    def test_invisible_characters_removed(self):
        self.assertEqual(sanitize_name("a\u200bb"), "ab")

    def test_length_limit_in_bytes(self):
        self.assertEqual(len(sanitize_name("a" * 300)), 150)

    def test_never_cuts_a_character_in_half(self):
        result = sanitize_name("ह" * 100, max_bytes=10)
        self.assertEqual(result, "ह" * 3)
        self.assertLessEqual(len(result.encode("utf-8")), 10)


class ParseRangeTests(unittest.TestCase):
    def test_empty_means_everything(self):
        self.assertEqual(parse_range("", 5), {1, 2, 3, 4, 5})
        self.assertEqual(parse_range("  ", 5), {1, 2, 3, 4, 5})

    def test_mixed_selection(self):
        self.assertEqual(parse_range("1-3, 5", 10), {1, 2, 3, 5})

    def test_open_ended_ranges(self):
        self.assertEqual(parse_range("-4", 10), {1, 2, 3, 4})
        self.assertEqual(parse_range("7-", 10), {7, 8, 9, 10})

    def test_end_is_clamped_to_total(self):
        self.assertEqual(parse_range("5-999", 10), set(range(5, 11)))

    def test_duplicates_collapse(self):
        self.assertEqual(parse_range("2, 2", 10), {2})

    def test_empty_parts_are_skipped(self):
        self.assertEqual(parse_range("1,,3", 10), {1, 3})

    def test_invalid_input(self):
        for text in ("0", "999", "3-1", "abc", "1-a", "0-3", ",", "1-3, 999-1000"):
            with self.subTest(text=text):
                self.assertIsNone(parse_range(text, 10))


class LinkTests(unittest.TestCase):
    def test_validate_youtube_url(self):
        good = (
            "https://youtu.be/abc",
            "https://www.youtube.com/watch?v=abc",
            "http://music.youtube.com/watch?v=abc",
        )
        bad = (
            "",
            "ftp://youtube.com/x",
            "https://notyoutube.com/x",
            "https://youtube.com.evil.com/x",
            "not a link",
        )
        for url in good:
            self.assertTrue(validate_youtube_url(url), url)
        for url in bad:
            self.assertFalse(validate_youtube_url(url), url)

    def test_video_inside_playlist(self):
        self.assertTrue(has_playlist_and_video(
            "https://www.youtube.com/watch?v=abc123abc12&list=PLxyz"))
        self.assertTrue(has_playlist_and_video(
            "https://youtu.be/abc123abc12?list=PLxyz"))
        self.assertTrue(has_playlist_and_video(
            "https://www.youtube.com/watch?v=abc&list=RDCLAKxyz"))

    def test_not_a_video_inside_a_playlist(self):
        self.assertFalse(has_playlist_and_video(
            "https://www.youtube.com/playlist?list=PLxyz"))
        self.assertFalse(has_playlist_and_video(
            "https://www.youtube.com/watch?v=abc"))
        self.assertFalse(has_playlist_and_video(
            "https://example.com/watch?v=a&list=PL1"))

    def test_mix_lists_are_not_playlists(self):
        self.assertFalse(has_playlist_and_video(
            "https://www.youtube.com/watch?v=abc&list=RDabc"))
        self.assertTrue(is_mix_list("RDabc"))
        self.assertTrue(is_mix_list("RDMM"))
        self.assertFalse(is_mix_list("RDCLAKxyz"))
        self.assertFalse(is_mix_list("PLabc"))
        self.assertFalse(is_mix_list(None))

    def test_video_entries(self):
        self.assertTrue(is_video_entry({"id": "dQw4w9WgXcQ", "ie_key": "Youtube"}))
        self.assertTrue(is_video_entry({"id": "dQw4w9WgXcQ"}))
        self.assertTrue(is_video_entry({"id": "ig_12345", "ie_key": "Instagram"}))
        self.assertTrue(is_video_entry({"id": "tw_987", "ie_key": "Twitter"}))
        self.assertFalse(is_video_entry(
            {"id": "UC1234567890123456789012", "ie_key": "YoutubeTab"}))
        self.assertFalse(is_video_entry({"id": "short"}))
        self.assertFalse(is_video_entry({}))

    def test_multiplatform_url_validation_and_detection(self):
        cases = [
            ("https://www.youtube.com/watch?v=abc", "YouTube"),
            ("https://youtu.be/abc", "YouTube"),
            ("https://www.instagram.com/reel/C12345/", "Instagram"),
            ("https://www.facebook.com/watch/?v=12345", "Facebook"),
            ("https://fb.watch/abc123/", "Facebook"),
            ("https://x.com/user/status/12345", "X / Twitter"),
            ("https://twitter.com/user/status/12345", "X / Twitter"),
            ("https://www.threads.net/@user/post/abc", "Threads"),
            ("https://www.threads.com/@user/post/abc", "Threads"),
        ]
        for url, platform in cases:
            with self.subTest(url=url):
                self.assertTrue(validate_url(url))
                self.assertEqual(detect_platform(url), platform)

        self.assertTrue(is_unsupported_reddit_url("https://www.reddit.com/r/python/comments/abc/title/"))
        self.assertTrue(is_unsupported_reddit_url("https://v.redd.it/xyz123"))
        self.assertFalse(is_unsupported_reddit_url("https://www.threads.net/@user/post/abc"))

        for bad in (
            "",
            "not a link",
            "ftp://instagram.com/p/1",
            "https://localhost/video",
            "https://localhost.localdomain/test",
            "http://127.0.0.1/",
            "http://192.168.1.1/",
            "http://10.0.0.1/media",
            "http://169.254.169.254/latest/meta-data",
            "http://100.64.0.1/status",
            "http://[::1]/",
            "http://[fe80::1]/",
            "http://example.com@127.0.0.1/",
            "http://printer.local/clip.mp4",
        ):
            with self.subTest(bad=bad):
                self.assertFalse(validate_url(bad))

    def test_dns_rebinding_resolution_blocks_private_ips(self):
        with mock.patch.object(
            socket, "getaddrinfo",
            return_value=[(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("127.0.0.1", 0))],
        ):
            self.assertTrue(has_private_dns_resolution("rebind.example.com"))
            self.assertFalse(validate_url("https://rebind.example.com/video.mp4", check_dns=True))

        with mock.patch.object(
            socket, "getaddrinfo",
            return_value=[(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", 0))],
        ):
            self.assertFalse(has_private_dns_resolution("example.com"))
            self.assertTrue(validate_url("https://example.com/video.mp4", check_dns=True))

        with mock.patch.object(socket, "getaddrinfo", side_effect=socket.gaierror("offline")):
            self.assertFalse(has_private_dns_resolution("offline.example.com"))
            self.assertTrue(validate_url("https://offline.example.com/video.mp4", check_dns=True))


class FormattingTests(unittest.TestCase):
    def test_brand_logo_or_login_page_filter(self):
        from downloader import _is_brand_logo_or_login_page

        self.assertTrue(
            _is_brand_logo_or_login_page(
                "Instagram",
                "https://static.cdninstagram.com/rsrc.php/v4/yI/r/VsNE-OHk_8a.png",
            )
        )
        self.assertTrue(_is_brand_logo_or_login_page("Log in • Instagram", "https://example.com/a.jpg"))
        self.assertFalse(_is_brand_logo_or_login_page("Sunset clip", "https://scontent.cdninstagram.com/v/t51/real.jpg"))

    def test_file_size(self):
        self.assertEqual(format_file_size(None), "Unknown")
        self.assertEqual(format_file_size(500), "500.0 B")
        self.assertEqual(format_file_size(1536), "1.5 KB")

    def test_duration(self):
        self.assertEqual(format_duration(None), "Unknown")
        self.assertEqual(format_duration(3725), "01:02:05")

    def test_playlist_error_is_a_download_error(self):
        self.assertTrue(issubclass(PlaylistLinkError, DownloadError))


class CleanupTests(unittest.TestCase):
    def test_removes_only_leftovers_of_this_video(self):
        remove = [
            "Title [720p] [abc].f137.mp4",
            "Title [720p] [abc].f140.m4a.part",
            "Title [720p] [abc].mp4.part",
            "Title [720p] [abc].mp4.part-Frag3",
            "Title [720p] [abc].mp4.ytdl",
            "Title [128kbps] [abc].webp",
            "Title [128kbps] [abc].temp.mp3",
        ]
        keep = [
            "Title [720p] [abc].mp4",
            "Title [128kbps] [abc].mp3",
            "Song.final [720p] [abc].mp4",
            "Other [720p] [zzz].f137.mp4",
        ]

        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)

            for name in remove + keep:
                (folder / name).write_text("x")

            removed = cleanup_incomplete_files(folder, "abc")

            self.assertEqual(set(removed), set(remove))
            self.assertEqual(
                {file.name for file in folder.iterdir()}, set(keep)
            )


class ProgressTrackerTests(unittest.TestCase):
    class Recorder(Reporter):
        def __init__(self):
            self.calls = []

        def progress(self, downloaded, total, speed, eta):
            self.calls.append((downloaded, total, speed, eta))

    def test_reports_overall_progress_and_eta(self):
        recorder = self.Recorder()
        tracker = ProgressTracker(recorder, expected_total=100)

        tracker({"status": "downloading", "filename": "a",
                 "downloaded_bytes": 50, "speed": 10})

        self.assertEqual(recorder.calls[-1], (50, 100, 10, 5.0))

    def test_total_grows_and_eta_is_never_negative(self):
        recorder = self.Recorder()
        tracker = ProgressTracker(recorder, expected_total=100)

        tracker({"status": "downloading", "filename": "a",
                 "downloaded_bytes": 150, "speed": 10})

        downloaded, total, _, eta = recorder.calls[-1]
        self.assertEqual((downloaded, total), (150, 150))
        self.assertGreaterEqual(eta, 0)

    def test_streams_add_up(self):
        recorder = self.Recorder()
        tracker = ProgressTracker(recorder, expected_total=200)

        tracker({"status": "finished", "filename": "video",
                 "total_bytes": 120})
        tracker({"status": "downloading", "filename": "audio",
                 "downloaded_bytes": 30, "speed": 10})

        self.assertEqual(recorder.calls[-1][0], 150)

    def test_cancel_stops_the_download(self):
        cancel = threading.Event()
        cancel.set()
        tracker = ProgressTracker(self.Recorder(), cancel=cancel)

        with self.assertRaises(DownloadCancelled):
            tracker({"status": "downloading", "filename": "a",
                     "downloaded_bytes": 1})


class SubtitleHelpersTests(unittest.TestCase):
    def test_convert_vtt_to_srt_handles_headers_short_timestamps_and_inline_tags(self):
        vtt = (
            "\ufeffWEBVTT\n"
            "Kind: captions\n"
            "Language: en\n\n"
            "NOTE skip this comment\n\n"
            "00:01.250 --> 00:03.500 align:start position:0%\n"
            "Hello <00:00:02.000><c>world</c>\n\n"
            "01:02:03.400 --> 01:02:05.900\n"
            "Second line\n"
        )
        srt = convert_vtt_to_srt(vtt)
        self.assertEqual(
            srt,
            "1\n00:00:01,250 --> 00:00:03,500\nHello world\n\n"
            "2\n01:02:03,400 --> 01:02:05,900\nSecond line\n",
        )
        self.assertEqual(convert_vtt_to_srt("WEBVTT\n\n"), "")

    def test_iso639_2_code_and_normalize_selections(self):
        self.assertEqual(iso639_2_code("en-US"), "eng")
        self.assertEqual(iso639_2_code("hi-orig"), "hin")
        self.assertEqual(iso639_2_code("zh-Hans"), "zho")
        self.assertEqual(iso639_2_code("ase"), "ase")
        self.assertEqual(iso639_2_code(""), "und")

        normalized = normalize_subtitle_selections(
            [("en", False), ("EN", False), ("en", True), ("fr", True)]
        )
        self.assertEqual(normalized, [("en", False), ("en", True), ("fr", True)])


class ClipRangeTests(unittest.TestCase):
    def test_parse_clip_timestamp_valid_and_empty(self):
        self.assertIsNone(parse_clip_timestamp(None))
        self.assertIsNone(parse_clip_timestamp(""))
        self.assertIsNone(parse_clip_timestamp("   "))
        self.assertEqual(parse_clip_timestamp("00:00"), 0)
        self.assertEqual(parse_clip_timestamp("0:05"), 5)
        self.assertEqual(parse_clip_timestamp("01:30"), 90)
        self.assertEqual(parse_clip_timestamp("59:59"), 3599)
        self.assertEqual(parse_clip_timestamp("75:00"), 4500)
        self.assertEqual(parse_clip_timestamp("00:00:00"), 0)
        self.assertEqual(parse_clip_timestamp("1:02:03"), 3723)
        self.assertEqual(parse_clip_timestamp(" 01:02:03 "), 3723)
        self.assertEqual(format_clip_timestamp(90), "01:30")
        self.assertEqual(format_clip_timestamp(3723), "01:02:03")

    def test_parse_clip_timestamp_rejects_malformed_and_negative(self):
        for bad in (
            "-00:10",
            "00:-10",
            "+00:10",
            "00:60",
            "01:60:00",
            "01:00:60",
            "1:5",
            "1:2:3",
            ":30",
            "30:",
            "90",
            "00:10.5",
            "1:2:3:4",
            "ab:cd",
            123,
        ):
            with self.subTest(bad=bad):
                with self.assertRaises(ValueError):
                    parse_clip_timestamp(bad)

    def test_validate_clip_range_boundaries_and_unknown_duration(self):
        self.assertEqual(validate_clip_range("", "", duration_seconds=120), (None, None))
        self.assertEqual(validate_clip_range(None, None, duration_seconds=None), (None, None))

        _, err_no_end = validate_clip_range("00:10", "", duration_seconds=120)
        self.assertIsNotNone(err_no_end)
        _, err_no_start = validate_clip_range("", "00:30", duration_seconds=120)
        self.assertIsNotNone(err_no_start)

        _, err_eq = validate_clip_range("00:30", "00:30", duration_seconds=120)
        self.assertIn("greater than", err_eq)
        _, err_rev = validate_clip_range("00:45", "00:15", duration_seconds=120)
        self.assertIn("greater than", err_rev)

        clip_full, err_ok = validate_clip_range("00:00", "02:00", duration_seconds=120)
        self.assertIsNone(err_ok)
        self.assertEqual(clip_full, ClipRange(0, 120))
        self.assertEqual(clip_full.duration_seconds, 120)
        self.assertEqual(clip_full.file_tag, "00m00s-02m00s")

        _, err_start_oob = validate_clip_range("02:00", "02:05", duration_seconds=120)
        self.assertIn("duration", err_start_oob)
        _, err_end_oob = validate_clip_range("01:00", "02:01", duration_seconds=120)
        self.assertIn("exceeds duration", err_end_oob)

        # Missing/unknown/zero duration skips upper bound safely
        for unknown_dur in (None, 0, -5, "Unknown", float("nan")):
            with self.subTest(duration=unknown_dur):
                clip, err = validate_clip_range("00:10", "01:30", duration_seconds=unknown_dur)
                self.assertIsNone(err)
                self.assertEqual(clip, ClipRange(10, 90))

    def test_trim_srt_to_range_shifts_clamps_and_drops(self):
        srt = (
            "1\n00:00:02,000 --> 00:00:04,000\nBefore clip\n\n"
            "2\n00:00:08,000 --> 00:00:12,500\nOverlap start\n\n"
            "3\n00:00:15,000 --> 00:00:18,000\nMiddle\n\n"
            "4\n00:00:25,000 --> 00:00:30,000\nAfter clip\n"
        )
        trimmed = trim_srt_to_range(srt, 10, 20)
        self.assertEqual(
            trimmed,
            "1\n00:00:00,000 --> 00:00:02,500\nOverlap start\n\n"
            "2\n00:00:05,000 --> 00:00:08,000\nMiddle\n",
        )
        self.assertEqual(trim_srt_to_range(srt, 31, 40), "")

    def test_canonical_selection_url_and_hashed_keys(self):
        # Tracking params & mobile/www prefixes normalize identically
        a = "https://www.youtube.com/playlist?list=PL12345&si=track123"
        b = "https://m.youtube.com/watch?v=abc&list=PL12345&index=3&feature=share"
        self.assertEqual(
            canonical_selection_url(a, is_playlist=True),
            "https://youtube.com/playlist?list=PL12345",
        )
        self.assertEqual(
            canonical_selection_url(a, is_playlist=True),
            canonical_selection_url(b, is_playlist=True),
        )
        self.assertEqual(
            selection_url_key(a, is_playlist=True),
            selection_url_key(b, is_playlist=True),
        )
        key = selection_url_key(a, is_playlist=True)
        self.assertEqual(len(key), 32)
        self.assertNotIn("PL12345", key)

        # Threads .net -> .com and Instagram tracking stripped
        t1 = "http://www.threads.net/@alice/post/C123/?xmt=foo"
        t2 = "https://threads.com/@alice/post/C123"
        self.assertEqual(canonical_selection_url(t1), canonical_selection_url(t2))
        self.assertEqual(selection_url_key(t1), selection_url_key(t2))

        # Mix list is not collapsed as a real playlist
        mix = "https://www.youtube.com/watch?v=vid1&list=RDvid1"
        self.assertIn("v=vid1", canonical_selection_url(mix, is_playlist=True))
        self.assertEqual(canonical_selection_url("http://127.0.0.1/pl"), "")

    def test_resolve_restored_selection_safety_and_matching(self):
        self.assertEqual(format_selection_ranges([1, 2, 3, 5, 8, 9]), "1-3, 5, 8-9")

        # ID matching survives items appended or inserted at start
        saved = {
            "kind": "playlist",
            "range": "1, 3",
            "indices": [1, 3],
            "item_ids": ["v1", "v3"],
            "total": 4,
        }
        restored = resolve_restored_selection(
            saved,
            total=5,
            entry_ids=["v0", "v1", "v2", "v3", "v4"],
            parse_range_fn=parse_range,
            expected_kind="playlist",
        )
        self.assertEqual(restored, ([2, 4], "2, 4"))

        # Zero IDs matched -> abort safely
        self.assertIsNone(
            resolve_restored_selection(
                saved,
                total=3,
                entry_ids=["x1", "x2", "x3"],
                parse_range_fn=parse_range,
                expected_kind="playlist",
            )
        )

        # Open-ended range scales to growing playlist
        open_saved = {
            "kind": "playlist",
            "range": "4-",
            "indices": [4, 5],
            "item_ids": ["v4", "v5"],
            "total": 5,
        }
        self.assertEqual(
            resolve_restored_selection(
                open_saved,
                total=7,
                entry_ids=["v1", "v2", "v3", "v4", "v5", "v6", "v7"],
                parse_range_fn=parse_range,
                expected_kind="playlist",
            ),
            ([4, 5, 6, 7], "4-"),
        )

        # ID-less carousel requires exact total match; kind mismatch rejected
        idless = {
            "kind": "carousel",
            "range": "1, 3",
            "indices": [1, 3],
            "item_ids": [],
            "total": 4,
        }
        self.assertEqual(
            resolve_restored_selection(
                idless, total=4, entry_ids=[], parse_range_fn=parse_range, expected_kind="carousel"
            ),
            ([1, 3], "1, 3"),
        )
        self.assertIsNone(
            resolve_restored_selection(
                idless, total=5, entry_ids=[], parse_range_fn=parse_range, expected_kind="carousel"
            )
        )
        self.assertIsNone(
            resolve_restored_selection(
                idless, total=4, entry_ids=[], parse_range_fn=parse_range, expected_kind="playlist"
            )
        )


class SharedParserFixtureTests(unittest.TestCase):
    def test_shared_cross_platform_parser_fixtures(self):
        fixture_path = Path(__file__).resolve().parent / "fixtures" / "parser_shared_cases.json"
        data = json.loads(fixture_path.read_text(encoding="utf-8"))

        for case in data["sanitize_title"]:
            expected = case.get("expected_python") or case["expected_common"]
            fallback = case.get("fallback", "untitled")
            self.assertEqual(sanitize_name(case["raw"], fallback=fallback), expected)

        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            for case in data["duplicate_matching"]:
                fpath = folder / case["file_name"]
                fpath.write_bytes(b"x")
                found = find_existing_download(
                    folder, case["media_id"], case["ext"], case["quality_tag"]
                )
                self.assertEqual(found is not None, case["expected"], case)
                fpath.unlink()

        for case in data["subtitle_filtering"]:
            info = {
                "subtitles": case["subtitles"],
                "automatic_captions": case["automatic_captions"],
            }
            got = [{"lang": t.lang, "is_auto": t.is_auto} for t in extract_subtitle_tracks(info)]
            self.assertEqual(got, case["expected"], case["name"])

        for case in data["selection_url_keys"]:
            self.assertEqual(
                canonical_selection_url(case["url"], is_playlist=case["is_playlist"]),
                case["expected_canonical"],
            )
            self.assertEqual(
                selection_url_key(case["url"], is_playlist=case["is_playlist"]),
                case["expected_key"],
            )

        for case in data["clip_ranges"]:
            clip, err = validate_clip_range(
                case["start"], case["end"], duration_seconds=case["duration"]
            )
            if case["ok"]:
                self.assertIsNone(err)
                if case.get("is_empty"):
                    self.assertIsNone(clip)
                else:
                    self.assertEqual(clip.start_seconds, case["start_seconds"])
                    self.assertEqual(clip.end_seconds, case["end_seconds"])
                    self.assertEqual(clip.file_tag, case["file_tag"])
            else:
                self.assertIsNotNone(err)
                self.assertIsNone(clip)

        for case in data["srt_trimming"]:
            self.assertEqual(
                trim_srt_to_range(case["srt"], case["start_seconds"], case["end_seconds"]),
                case["expected"],
            )

    def test_clipboard_platform_detection_and_timestamp_round_trip(self):
        self.assertEqual(
            detect_known_platform_url("Check out https://youtu.be/dQw4w9WgXcQ please"),
            ("https://youtu.be/dQw4w9WgXcQ", "YouTube"),
        )
        self.assertEqual(
            detect_known_platform_url("https://www.threads.net/@user/post/ABC123"),
            ("https://www.threads.net/@user/post/ABC123", "Threads"),
        )
        self.assertIsNone(detect_known_platform_url("https://example.com/article"))
        self.assertIsNone(detect_known_platform_url("http://127.0.0.1/watch?v=secret"))
        self.assertIsNone(detect_known_platform_url(""))

        for sec in (0, 5, 65, 3599, 3661):
            label = format_clip_timestamp(sec)
            self.assertEqual(parse_clip_timestamp(label), sec)

    def test_desktop_reveal_file_handles_existing_missing_and_fallback(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp).resolve()
            media_file = root / "clip.mp4"
            media_file.write_bytes(b"mp4")
            with mock.patch.object(desktop.sys, "platform", "linux"), \
                    mock.patch("desktop.shutil.which", return_value=None), \
                    mock.patch("desktop.open_folder", return_value=True) as open_mock:
                self.assertTrue(desktop.reveal_file(media_file))
                open_mock.assert_called_once_with(media_file.resolve().parent)

            with mock.patch.object(desktop.sys, "platform", "win32"), \
                    mock.patch("desktop.subprocess.Popen") as popen_mock:
                self.assertTrue(desktop.reveal_file(media_file))
                popen_mock.assert_called_once()
                cmd = popen_mock.call_args[0][0]
                self.assertEqual(cmd[0], "explorer")
                self.assertTrue(cmd[1].startswith("/select,"))

            missing = root / "missing.mp4"
            with mock.patch("desktop.open_folder", return_value=True) as open_mock:
                self.assertTrue(desktop.reveal_file(missing))
                open_mock.assert_called_once_with(root)

            totally_missing = root / "nope" / "missing.mp4"
            self.assertFalse(desktop.reveal_file(totally_missing))

    def test_probe_stream_size_uses_identity_encoding_and_caches(self):
        from zardit_core import media_probe

        seen_headers = []

        class _Resp:
            headers = {"Content-Length": "2048"}
            def __enter__(self):
                return self
            def __exit__(self, *args):
                return False

        def fake_open(req, **kwargs):
            seen_headers.append(dict(req.header_items()))
            return _Resp()

        cache = {}
        url = "https://cdn.example.com/video.mp4"
        with mock.patch.object(media_probe, "validate_url", return_value=True):
            self.assertEqual(media_probe.probe_stream_size({"url": url}, cache, open_url=fake_open), 2048)
            self.assertEqual(media_probe.probe_stream_size({"url": url}, cache, open_url=fake_open), 2048)
        self.assertEqual(len(seen_headers), 1)
        self.assertEqual(seen_headers[0].get("Accept-encoding"), "identity")

        # Manifest URLs skip HTTP probe
        with mock.patch.object(media_probe, "validate_url", return_value=True):
            self.assertIsNone(
                media_probe.probe_stream_size({"url": "https://cdn.example.com/index.m3u8"}, cache, open_url=fake_open)
            )
        self.assertEqual(len(seen_headers), 1)

    def test_shared_probe_cache_and_concurrent_playlist_progress(self):
        import downloader
        from zardit_core import media_probe

        info = {
            "id": "v_perf",
            "title": "Perf Sample",
            "formats": [
                {
                    "format_id": "137",
                    "ext": "mp4",
                    "height": 1080,
                    "vcodec": "avc1",
                    "acodec": "none",
                    "url": "https://cdn.example.com/v1080.mp4",
                },
                {
                    "format_id": "140",
                    "ext": "m4a",
                    "vcodec": "none",
                    "acodec": "mp4a.40.2",
                    "url": "https://cdn.example.com/a140.m4a",
                },
            ],
        }
        calls = []

        def fake_core_probe(stream, probe_cache, open_url=None):
            u = stream.get("url")
            if u in probe_cache:
                return probe_cache[u]
            calls.append(u)
            val = 5_000_000 if u.endswith(".mp4") else 1_000_000
            probe_cache[u] = val
            return val

        shared_cache = {}
        with mock.patch.object(downloader, "_core_probe_stream_size", side_effect=fake_core_probe), \
                mock.patch.object(media_probe, "probe_stream_size", side_effect=fake_core_probe):
            vid_opts = downloader.video_format_options(info, probe_cache=shared_cache)
            aud_opts = downloader.audio_format_options(info, probe_cache=shared_cache)

        self.assertEqual(calls.count("https://cdn.example.com/a140.m4a"), 1)
        self.assertEqual(vid_opts[0].size, 6_000_000)
        orig_opt = next(o for o in aud_opts if o.value == downloader.ORIGINAL_AUDIO)
        self.assertEqual(orig_opt.size, 1_000_000)

        # _ydl defaults include socket_timeout and extractor_retries
        with mock.patch("downloader.yt_dlp.YoutubeDL") as ydl_cls:
            downloader._ydl(noplaylist=True)
            ydl_cls.assert_called_once()
            opts = ydl_cls.call_args[0][0]
            self.assertEqual(opts["socket_timeout"], 20)
            self.assertEqual(opts["extractor_retries"], 2)

        # Concurrent playlist aggregates worker progress cleanly
        class _RecordingReporter(downloader.Reporter):
            def __init__(self):
                self.progress_updates = []
                self.done_count = 0

            def progress(self, downloaded, total, speed, eta):
                self.progress_updates.append((downloaded, total))

            def progress_done(self):
                self.done_count += 1

        rep = _RecordingReporter()
        entries = [
            {"id": "p1", "title": "One", "webpage_url": "https://youtu.be/p1"},
            {"id": "p2", "title": "Two", "webpage_url": "https://youtu.be/p2"},
        ]

        def fake_dl(url, kind, setting, folder, pre_info, ceiling, r, cancel, **kw):
            r.progress(500, 1000, 100.0, 5.0)
            r.progress_done()
            return downloader.DownloadResult("completed", folder, f"{kw['video_id']}.mp4", folder / f"{kw['video_id']}.mp4")

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with mock.patch.object(downloader, "get_output_directory", return_value=root), \
                    mock.patch.object(downloader, "_download", side_effect=fake_dl):
                res = downloader.download_playlist(entries, "video", 720, "Mix", reporter=rep, max_workers=2)
        self.assertEqual(res.completed, 2)
        self.assertEqual(rep.done_count, 1)
        self.assertGreaterEqual(len(rep.progress_updates), 2)


if __name__ == "__main__":
    unittest.main()