"""Regression tests for Wave 1 & Wave 2 cross-platform preference settings."""

import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import config
import downloader
import history
import main
from zardit_core.naming import build_outtmpl, restrict_filename_chars, safe_folder_name, sanitize_name


class PreferenceConfigTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.cfg_dir = Path(self.tmp.name).resolve() / "cfg"
        self.cfg_file = self.cfg_dir / "settings.json"
        p1 = mock.patch.object(config, "CONFIG_DIR", self.cfg_dir)
        p2 = mock.patch.object(config, "SETTINGS_FILE", self.cfg_file)
        p1.start()
        p2.start()
        self.addCleanup(p1.stop)
        self.addCleanup(p2.stop)

    def test_defaults_and_persistence_validation(self):
        self.assertFalse(config.get_incognito_mode())
        self.assertFalse(config.get_crop_audio_artwork())
        self.assertEqual(config.get_rate_limit_mbps(), 0)
        self.assertFalse(config.get_force_ipv4())
        self.assertFalse(config.get_restrict_filenames())
        self.assertEqual(config.get_sponsorblock_mode(), "off")
        self.assertFalse(config.get_organize_subfolders())

        self.assertTrue(config.save_incognito_mode(True))
        self.assertTrue(config.save_crop_audio_artwork(True))
        self.assertEqual(config.save_rate_limit_mbps(5), 5)
        self.assertEqual(config.save_rate_limit_mbps(999), 0)
        self.assertTrue(config.save_force_ipv4(True))
        self.assertTrue(config.save_restrict_filenames(True))
        self.assertEqual(config.save_sponsorblock_mode("remove"), "remove")
        self.assertEqual(config.save_sponsorblock_mode("invalid"), "off")
        self.assertTrue(config.save_organize_subfolders(True))

        self.assertTrue(config.get_incognito_mode())
        self.assertTrue(config.get_crop_audio_artwork())
        self.assertEqual(config.get_rate_limit_mbps(), 0)
        self.assertTrue(config.get_force_ipv4())
        self.assertTrue(config.get_restrict_filenames())
        self.assertEqual(config.get_sponsorblock_mode(), "off")
        self.assertTrue(config.get_organize_subfolders())

    def test_embed_chapters_preference_and_label(self):
        self.assertFalse(config.get_embed_chapters())
        self.assertTrue(config.save_embed_chapters(True))
        self.assertTrue(config.get_embed_chapters())
        self.assertFalse(config.save_embed_chapters(False))
        self.assertEqual(config.sponsorblock_label("mark"), "Mark sponsors")
        self.assertEqual(config.sponsorblock_label("remove"), "Remove segments")
        self.assertEqual(config.sponsorblock_label("off"), "Off")

    def test_check_updates_every_launch_bypasses_24h_throttle(self):
        import time
        import updater
        from zardit_core import app_updater

        now = time.time()
        self.assertFalse(config.get_check_updates_every_launch())

        # Default (False): recent check is NOT due
        with mock.patch.object(updater, "_read_state", return_value={"checked": now}):
            self.assertFalse(updater.check_due(now=now + 60))

        # Enabled (True): always due even 1 second later
        config.save_check_updates_every_launch(True)
        with mock.patch.object(updater, "_read_state", return_value={"checked": now}):
            self.assertTrue(updater.check_due(now=now + 1))

        # app_updater respects every-launch toggle when auto-check is ON
        fake_info = app_updater.AppUpdateInfo(
            current_version="2.1.0",
            latest_version="2.2.0",
            tag_name="v2.2.0",
            available=True,
            same_tag_hotfix=False,
            release_url="https://github.com/Cptmaverick-22/zardit/releases/tag/v2.2.0",
            release_notes="",
            asset=None,
            install_mode="source",
        )
        with mock.patch.object(app_updater, "_read_state", return_value={"checked": now}), \
                mock.patch.object(app_updater, "check_for_app_update", return_value=fake_info) as check_mock:
            res = app_updater.background_check_app_update(now=now + 1)
            self.assertIsNotNone(res)
            check_mock.assert_called_once()

        # Master switch OFF still disables background checks even if every-launch is ON
        config.remember_setting("check_updates", False)
        with mock.patch.object(app_updater, "check_for_app_update") as check_mock:
            self.assertIsNone(app_updater.background_check_app_update(now=now + 1))
            check_mock.assert_not_called()

    def test_incognito_blocks_history_and_playlist_selections(self):
        media = Path(self.tmp.name).resolve() / "song.mp3"
        media.write_bytes(b"data")

        config.save_incognito_mode(True)
        self.assertIsNone(
            history.add_history_entry(title="Secret", file_path=media, kind="audio")
        )
        self.assertEqual(history.load_history(), [])

        config.save_playlist_selection("abc123", {"range": "1-2", "indices": [1, 2]})
        self.assertIsNone(config.get_playlist_selection("abc123"))

        config.save_incognito_mode(False)
        entry = history.add_history_entry(title="Public", file_path=media, kind="audio")
        self.assertIsNotNone(entry)
        self.assertEqual(len(history.load_history()), 1)

    def test_organize_subfolders_only_applies_to_default_dir(self):
        base = Path(self.tmp.name).resolve() / "dl"
        explicit = Path(self.tmp.name).resolve() / "custom"
        config.save_download_dir(base)
        config.save_organize_subfolders(True)

        self.assertEqual(downloader.get_output_directory(kind="video"), base / "Videos")
        self.assertEqual(downloader.get_output_directory(kind="audio"), base / "Audio")
        self.assertEqual(downloader.get_output_directory(kind="image"), base / "Images")
        self.assertEqual(downloader.get_output_directory(kind="subtitles"), base / "Subtitles")
        self.assertEqual(downloader.get_output_directory(explicit, kind="video"), explicit)


class FilenameAndNetworkOptionsTests(unittest.TestCase):
    def test_restrict_filename_chars_and_outtmpl_preserve_ids(self):
        self.assertEqual(restrict_filename_chars("Café Song (1080p)🎵"), "Cafe_Song_1080p")
        self.assertEqual(restrict_filename_chars("🎵🔥", fallback="safe"), "safe")
        self.assertEqual(restrict_filename_chars("CON", fallback="safe"), "_CON")
        self.assertEqual(
            sanitize_name("Héllo World!!", restrict_ascii=True),
            "Hello_World",
        )
        self.assertEqual(
            build_outtmpl(Path("/tmp"), "Héllo World", "abc123xyz00", "[720p]", restrict_ascii=True),
            "Hello_World [720p] [abc123xyz00].%(ext)s",
        )
        self.assertEqual(
            safe_folder_name("Mix: Summer 🎵", restrict_ascii=True),
            "Mix_-_Summer",
        )

    def test_ydl_respects_force_ipv4(self):
        with mock.patch.object(downloader, "get_force_ipv4", return_value=True), \
                mock.patch.object(downloader.yt_dlp, "YoutubeDL") as ydl_mock:
            downloader._ydl(noplaylist=True)
            passed = ydl_mock.call_args.args[0]
            self.assertEqual(passed.get("source_address"), "0.0.0.0")

    def test_sponsorblock_postprocessors_youtube_only(self):
        yt = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        ig = "https://www.instagram.com/reel/ABC123/"

        # Embed chapters off
        self.assertEqual(downloader._sponsorblock_postprocessors(yt, "off", embed_chapters=False), [])
        self.assertEqual(downloader._sponsorblock_postprocessors(ig, "remove", embed_chapters=False), [])
        self.assertEqual(downloader._sponsorblock_postprocessors(ig, "mark", embed_chapters=False), [])

        # Embed chapters on (offline, works on any platform without SponsorBlock query)
        yt_ch = downloader._sponsorblock_postprocessors(yt, "off", embed_chapters=True)
        self.assertEqual([p["key"] for p in yt_ch], ["FFmpegMetadata"])
        self.assertTrue(yt_ch[0]["add_chapters"])
        ig_ch = downloader._sponsorblock_postprocessors(ig, "off", embed_chapters=True)
        self.assertEqual([p["key"] for p in ig_ch], ["FFmpegMetadata"])
        self.assertTrue(ig_ch[0]["add_chapters"])

        # Non-YouTube with SponsorBlock enabled still skips SponsorBlock while keeping chapters
        ig_sb_ch = downloader._sponsorblock_postprocessors(ig, "mark", embed_chapters=True)
        self.assertEqual([p["key"] for p in ig_sb_ch], ["FFmpegMetadata"])

        # Remove segments (with and without creator chapters)
        rem = downloader._sponsorblock_postprocessors(yt, "remove", embed_chapters=False)
        self.assertEqual([p["key"] for p in rem], ["SponsorBlock", "ModifyChapters"])
        self.assertEqual(rem[1]["remove_sponsor_segments"], set(config.SPONSORBLOCK_CATEGORIES))

        rem_ch = downloader._sponsorblock_postprocessors(yt, "remove", embed_chapters=True)
        self.assertEqual([p["key"] for p in rem_ch], ["SponsorBlock", "ModifyChapters", "FFmpegMetadata"])
        self.assertEqual(rem_ch[1]["remove_sponsor_segments"], set(config.SPONSORBLOCK_CATEGORIES))
        self.assertTrue(rem_ch[2]["add_chapters"])

        # Mark sponsors only (no creator chapters)
        mark_only = downloader._sponsorblock_postprocessors(yt, "mark", embed_chapters=False)
        self.assertEqual(
            [p["key"] for p in mark_only],
            ["SponsorBlock", "ModifyChapters", "FilterSponsorChapters", "FFmpegMetadata"],
        )
        self.assertEqual(mark_only[1]["remove_sponsor_segments"], set())
        self.assertTrue(mark_only[3]["add_chapters"])

        # Mark sponsors + embed creator chapters (both kept)
        mark_both = downloader._sponsorblock_postprocessors(yt, "mark", embed_chapters=True)
        self.assertEqual([p["key"] for p in mark_both], ["SponsorBlock", "ModifyChapters", "FFmpegMetadata"])
        self.assertEqual(mark_both[1]["remove_sponsor_segments"], set())
        self.assertTrue(mark_both[2]["add_chapters"])

    def test_filter_sponsor_chapters_pp_keeps_only_sponsor_markers(self):
        info = {
            "duration": 200,
            "chapters": [
                {"start_time": 0, "end_time": 60, "title": "Intro"},
                {"start_time": 60, "end_time": 120, "title": "[SponsorBlock]: Sponsor"},
                {"start_time": 120, "end_time": 180, "title": "Main Topic"},
                {"start_time": 180, "end_time": 195, "title": "[SponsorBlock]: Self Promotion"},
            ],
        }
        pp = downloader._FilterSponsorChaptersPP()
        pp.run(info)
        titles = [c["title"] for c in info["chapters"]]
        self.assertNotIn("Intro", titles)
        self.assertNotIn("Main Topic", titles)
        sponsor_only = [c for c in info["chapters"] if c["title"].startswith("[SponsorBlock]:")]
        self.assertEqual(
            [(c["start_time"], c["end_time"], c["title"]) for c in sponsor_only],
            [(60.0, 120.0, "[SponsorBlock]: Sponsor"), (180.0, 195.0, "[SponsorBlock]: Self Promotion")],
        )
        # First chapter starts at 0.0 so MP4 muxers preserve exact timestamps
        self.assertEqual(info["chapters"][0]["start_time"], 0.0)
        self.assertEqual(info["chapters"][-1]["end_time"], 200.0)

    def test_square_cover_crop_pp_with_ffmpeg(self):
        ffmpeg = shutil.which("ffmpeg")
        ffprobe = shutil.which("ffprobe")
        if not ffmpeg or not ffprobe:
            self.skipTest("ffmpeg/ffprobe unavailable")

        with tempfile.TemporaryDirectory() as tmp:
            thumb = Path(tmp).resolve() / "cover.jpg"
            subprocess.run(
                [ffmpeg, "-y", "-f", "lavfi", "-i", "color=c=red:s=320x180", "-frames:v", "1", str(thumb)],
                check=True,
                capture_output=True,
            )
            pp = downloader._SquareCoverCropPP()
            pp.run({"thumbnails": [{"filepath": str(thumb)}]})
            probe = subprocess.run(
                [ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "csv=p=0:s=x", str(thumb)],
                check=True,
                capture_output=True,
                text=True,
            )
            self.assertEqual(probe.stdout.strip(), "180x180")

    def test_cli_parser_exposes_new_flags(self):
        parser = main.build_cli_parser()
        args = parser.parse_args(
            ["--incognito", "--ipv4", "--rate-limit", "5", "--restrict-filenames", "--sponsorblock", "remove", "--embed-chapters"]
        )
        self.assertTrue(args.incognito)
        self.assertTrue(args.ipv4)
        self.assertEqual(args.rate_limit, 5)
        self.assertTrue(args.restrict_filenames)
        self.assertEqual(args.sponsorblock, "remove")
        self.assertTrue(args.embed_chapters)
        args_no = parser.parse_args(["--no-embed-chapters"])
        self.assertFalse(args_no.embed_chapters)


if __name__ == "__main__":
    unittest.main()
