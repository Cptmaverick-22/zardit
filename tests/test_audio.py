import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import downloader
from config import AUDIO_BITRATES, AUDIO_CHOICES, ORIGINAL_AUDIO, audio_label
from downloader import DownloadError, _check_request, _plan
from downloader import find_existing_download

URL = "https://www.youtube.com/watch?v=abcdefghijk"


def step_keys(plan):
    return [step["key"] for step in plan["options"]["postprocessors"]]


class AudioChoiceTests(unittest.TestCase):
    def test_labels(self):
        self.assertEqual(audio_label(192), "192 kbps MP3")
        self.assertEqual(
            audio_label(ORIGINAL_AUDIO), "Original audio (no conversion)"
        )

    def test_original_comes_last(self):
        self.assertEqual(AUDIO_CHOICES[-1], ORIGINAL_AUDIO)
        self.assertEqual(AUDIO_CHOICES[:-1], AUDIO_BITRATES)


class PlanTests(unittest.TestCase):
    def test_original_audio_is_not_converted(self):
        plan = _plan("audio", ORIGINAL_AUDIO, False)

        self.assertEqual(plan["extension"], "m4a")
        self.assertEqual(plan["tag"], "[original]")
        self.assertEqual(plan["quality_label"], "original")
        self.assertEqual(plan["selection"]["format"], "bestaudio[ext=m4a]")
        self.assertNotIn("FFmpegExtractAudio", step_keys(plan))
        self.assertIn("EmbedThumbnail", step_keys(plan))
        self.assertIn("FFmpegMetadata", step_keys(plan))

    def test_mp3_is_converted_first(self):
        plan = _plan("audio", 192, False)

        self.assertEqual(plan["extension"], "mp3")
        self.assertEqual(plan["tag"], "[192kbps]")
        self.assertEqual(step_keys(plan)[0], "FFmpegExtractAudio")
        self.assertEqual(
            plan["options"]["postprocessors"][0]["preferredquality"], "192"
        )

    def test_plans_do_not_share_lists(self):
        first = _plan("audio", ORIGINAL_AUDIO, False)
        second = _plan("audio", ORIGINAL_AUDIO, False)

        self.assertIsNot(
            first["options"]["postprocessors"],
            second["options"]["postprocessors"],
        )

    def test_video_plan_embeds_thumbnail_without_sharing_lists(self):
        first = _plan("video", 1080, False)
        second = _plan("video", 720, True)

        self.assertEqual(first["options"]["merge_output_format"], "mp4")
        self.assertTrue(first["options"]["writethumbnail"])
        self.assertIn("FFmpegThumbnailsConvertor", step_keys(first))
        self.assertIn("EmbedThumbnail", step_keys(first))
        self.assertIsNot(
            first["options"]["postprocessors"],
            second["options"]["postprocessors"],
        )


class VideoCoverArtTests(unittest.TestCase):
    def test_thumbnail_pp_failure_falls_back_without_aborting_video(self):
        from yt_dlp.postprocessor.embedthumbnail import EmbedThumbnailPPError

        seen_calls = []

        def fake_run_once(options, url, info):
            seen_calls.append(options)
            if options.get("writethumbnail"):
                raise EmbedThumbnailPPError("Corrupted thumbnail payload")

        with mock.patch.object(downloader, "_run_once", side_effect=fake_run_once):
            downloader._run_with_retries(
                _plan("video", 720, False)["options"],
                URL,
                downloader.Reporter(),
                None,
                {"id": "abcdefghijk"},
            )

        self.assertEqual(len(seen_calls), 2)
        self.assertTrue(seen_calls[0].get("writethumbnail"))
        self.assertNotIn("writethumbnail", seen_calls[1])
        self.assertNotIn("postprocessors", seen_calls[1])

    def test_video_cover_art_preserved_across_clip_and_subtitle_embed(self):
        ffmpeg_bin = shutil.which("ffmpeg")
        ffprobe_bin = shutil.which("ffprobe")
        if not ffmpeg_bin or not ffprobe_bin:
            self.skipTest("ffmpeg/ffprobe unavailable")

        from mutagen.mp4 import MP4, MP4Cover
        from zardit_core.formats import ClipRange

        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary).resolve()
            src_mp4 = root / "Sample [720p] [covr12345].mp4"
            clipped_mp4 = root / "Sample [720p 00-01-00-03] [covr12345].mp4"
            thumb_jpg = root / "thumb.jpg"
            srt_file = root / "sub.en.srt"

            subprocess.run(
                [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-f", "lavfi", "-i", "color=c=black:s=160x90:d=4",
                    "-f", "lavfi", "-i", "anullsrc=r=44100:cl=mono",
                    "-t", "4", "-c:v", "libx264", "-c:a", "aac",
                    str(src_mp4),
                ],
                check=True,
            )
            subprocess.run(
                [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-f", "lavfi", "-i", "color=c=red:s=160x90:d=1",
                    "-vframes", "1", str(thumb_jpg),
                ],
                check=True,
            )
            thumb_bytes = thumb_jpg.read_bytes()
            mp4 = MP4(str(src_mp4))
            if mp4.tags is None:
                mp4.add_tags()
            mp4.tags["covr"] = [MP4Cover(thumb_bytes, imageformat=MP4Cover.FORMAT_JPEG)]
            mp4.save()

            clip = ClipRange(1, 3)
            out = downloader._trim_media_with_ffmpeg(
                src_mp4, clipped_mp4, clip, "video", 720, downloader.Reporter(), None
            )
            self.assertTrue(downloader._preserve_mp4_cover_art(src_mp4, out))
            self.assertEqual(list(MP4(str(out)).tags["covr"]), [thumb_bytes])

            srt_file.write_text("1\n00:00:00,000 --> 00:00:01,500\nHello\n", encoding="utf-8")
            embedded_labels, err = downloader._embed_subtitles_in_mp4(
                out, [(("en", False), srt_file)], downloader.Reporter(), None
            )
            self.assertIsNone(err)
            self.assertEqual(len(embedded_labels), 1)
            self.assertEqual(list(MP4(str(out)).tags["covr"]), [thumb_bytes])

    def test_ensure_mp4_cover_art_from_info_writes_tags_when_missing(self):
        ffmpeg_bin = shutil.which("ffmpeg")
        if not ffmpeg_bin:
            self.skipTest("ffmpeg unavailable")

        from mutagen.mp4 import MP4

        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary).resolve()
            mp4_path = root / "NoTags [360p] [notags123].mp4"
            thumb_jpg = root / "thumb.jpg"

            subprocess.run(
                [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-f", "lavfi", "-i", "color=c=black:s=160x90:d=1",
                    "-map_metadata", "-1", "-fflags", "+bitexact",
                    "-c:v", "libx264", str(mp4_path),
                ],
                check=True,
            )
            subprocess.run(
                [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-f", "lavfi", "-i", "color=c=blue:s=160x90:d=1",
                    "-vframes", "1", str(thumb_jpg),
                ],
                check=True,
            )
            thumb_bytes = thumb_jpg.read_bytes()

            class _FakeResp:
                def __enter__(self):
                    return self

                def __exit__(self, *args):
                    return False

                def read(self, _limit=-1):
                    return thumb_bytes

            with mock.patch.object(downloader, "_safe_open", return_value=_FakeResp()):
                ok = downloader._ensure_mp4_cover_art_from_info(
                    mp4_path, {"thumbnail": "https://i.ytimg.com/vi/abc/hqdefault.jpg"}
                )

            self.assertTrue(ok)
            self.assertEqual(list(MP4(str(mp4_path)).tags["covr"]), [thumb_bytes])


class RequestTests(unittest.TestCase):
    def setUp(self):
        patcher = mock.patch.object(
            downloader.shutil, "which", return_value="/usr/bin/ffmpeg"
        )
        patcher.start()
        self.addCleanup(patcher.stop)

    def test_audio_choices_are_accepted(self):
        for choice in AUDIO_CHOICES:
            _check_request(URL, "audio", choice)

    def test_unknown_audio_choice_is_refused(self):
        for choice in (999, "orig", None):
            with self.assertRaises(DownloadError):
                _check_request(URL, "audio", choice)

    def test_video_is_still_checked(self):
        _check_request(URL, "video", 720)

        with self.assertRaises(DownloadError):
            _check_request(URL, "video", ORIGINAL_AUDIO)


class ExistingDownloadTests(unittest.TestCase):
    def test_finds_any_listed_extension(self):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            (folder / "Song [original] [abc].m4a").write_text("x")

            found = find_existing_download(
                folder, "abc", ("m4a", "webm"), "original"
            )

            self.assertEqual(found.name, "Song [original] [abc].m4a")

    def test_other_extension_is_not_matched(self):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            (folder / "Song [original] [abc].m4a").write_text("x")

            self.assertIsNone(
                find_existing_download(folder, "abc", "mp3", "original")
            )
            self.assertIsNone(
                find_existing_download(folder, "abc", "m4a", "192kbps")
            )

    def test_any_quality_with_one_extension(self):
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            (folder / "Clip [360p] [abc].mp4").write_text("x")

            self.assertIsNotNone(find_existing_download(folder, "abc", "mp4"))


if __name__ == "__main__":
    unittest.main()