import io
import os
import sys
import tempfile
import threading
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from PySide6.QtCore import QSize, Qt
from PySide6.QtWidgets import QApplication, QBoxLayout, QScrollArea
from rich.console import Console
from rich.theme import Theme

from zardit_core import app_updater
import config
import downloader
import gui
import history
import main
import theme
import zardit_app


class ThemeTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        root = Path(self.temporary.name)

        for patcher in (
            mock.patch.object(config, "CONFIG_DIR", root / "config"),
            mock.patch.object(
                config, "SETTINGS_FILE", root / "config" / "settings.json"
            ),
        ):
            patcher.start()
            self.addCleanup(patcher.stop)

    def test_normalize_theme_mode(self):
        self.assertEqual(theme.normalize_theme_mode("dark"), "dark")
        self.assertEqual(theme.normalize_theme_mode("LIGHT"), "light")
        self.assertEqual(theme.normalize_theme_mode("auto"), "system")
        self.assertEqual(theme.normalize_theme_mode("invalid"), "system")
        self.assertEqual(theme.normalize_theme_mode(None), "system")

    def test_save_and_load_theme(self):
        self.assertEqual(theme.get_saved_theme(), "system")
        theme.save_theme("dark")
        self.assertEqual(theme.get_saved_theme(), "dark")
        theme.save_theme("light")
        self.assertEqual(theme.get_saved_theme(), "light")

    def test_detect_terminal_theme_from_colorfgbg(self):
        with mock.patch.dict(os.environ, {"COLORFGBG": "0;15"}, clear=False):
            self.assertEqual(theme.detect_terminal_theme(), "light")

        with mock.patch.dict(os.environ, {"COLORFGBG": "15;0"}, clear=False):
            self.assertEqual(theme.detect_terminal_theme(), "dark")

    def test_qt_stylesheet_builds_for_both_modes(self):
        light_qss = theme.build_qt_stylesheet("light")
        dark_qss = theme.build_qt_stylesheet("dark")

        self.assertIn(theme.GUI_PALETTES["light"]["bg"], light_qss)
        self.assertIn(theme.GUI_PALETTES["dark"]["bg"], dark_qss)
        self.assertNotEqual(light_qss, dark_qss)


class GuiInterfaceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app = QApplication.instance() or QApplication([])

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        root = Path(self.temporary.name)

        for patcher in (
            mock.patch.object(config, "CONFIG_DIR", root / "config"),
            mock.patch.object(
                config, "SETTINGS_FILE", root / "config" / "settings.json"
            ),
            mock.patch.object(
                config, "default_download_dir", lambda: root / "downloads"
            ),
            mock.patch.object(gui.UpdateNotice, "start", lambda _self: None),
        ):
            patcher.start()
            self.addCleanup(patcher.stop)

        self.window = gui.MainWindow()
        self.addCleanup(self._cleanup_window)

    def _cleanup_window(self):
        self.window.close()
        self.window.deleteLater()
        self.app.processEvents()

    @classmethod
    def tearDownClass(cls):
        cls.app.processEvents()
        cls.app = None

    def test_theme_switching_updates_active_theme_and_buttons(self):
        self.window.set_theme_mode("dark")
        self.assertEqual(self.window.active_theme, "dark")
        self.assertTrue(self.window.theme_buttons["dark"].isChecked())
        self.assertEqual(theme.get_saved_theme(), "dark")

        self.window.set_theme_mode("light")
        self.assertEqual(self.window.active_theme, "light")
        self.assertTrue(self.window.theme_buttons["light"].isChecked())
        self.assertEqual(theme.get_saved_theme(), "light")

    def test_responsive_layout_stretches_full_width(self):
        self.window.update_responsive_layout(520)
        self.assertTrue(self.window._is_narrow)
        self.assertFalse(self.window._is_wide)
        self.assertEqual(
            self.window.card_layout.direction(),
            QBoxLayout.Direction.TopToBottom,
        )
        margins = self.window.content_layout.contentsMargins()
        self.assertEqual(margins.left(), 16)
        self.assertEqual(margins.right(), 16)

        self.window.update_responsive_layout(1400)
        self.assertFalse(self.window._is_narrow)
        self.assertTrue(self.window._is_wide)
        self.assertEqual(
            self.window.card_layout.direction(),
            QBoxLayout.Direction.LeftToRight,
        )
        wide_margins = self.window.content_layout.contentsMargins()
        self.assertEqual(wide_margins.left(), 32)
        self.assertEqual(wide_margins.right(), 32)

    def test_history_page_scrolls_instead_of_clipping(self):
        # The history page used to be a bare widget: at the minimum window size
        # the toolbar and the empty card were forced under their minimum height,
        # which cut the search/filter row and the "No downloads yet" text in half.
        self.window.resize(520, 460)
        self.window.show_page("history")
        self.window.show()
        self.app.processEvents()

        self.assertIsInstance(self.window.history_scroll, QScrollArea)
        self.assertIs(self.window.history_scroll.widget(), self.window.history_page)
        self.assertIs(
            self.window.pages.currentWidget(), self.window.history_scroll
        )
        # Native OS chrome removed the 40px custom title bar, so the empty card fits
        # cleanly at 460px tall; verify scrollbar activates whenever content exceeds viewport.
        if self.window.history_page.minimumSizeHint().height() > self.window.history_scroll.viewport().height():
            self.assertTrue(self.window.history_scroll.verticalScrollBar().isVisible())
        else:
            self.assertEqual(
                self.window.history_scroll.verticalScrollBarPolicy(),
                gui.Qt.ScrollBarPolicy.ScrollBarAsNeeded,
            )

        toolbar = self.window.history_page_layout.itemAt(0).widget()
        for widget in (toolbar, self.window.history_empty_card):
            self.assertGreaterEqual(
                widget.height(), widget.layout().minimumSize().height()
            )

        # Populate enough items to exceed the 460px viewport and verify scrollbar appears.
        sample_entries = [
            {
                "id": f"scroll-{i}",
                "title": f"Scroll Test Item {i}",
                "channel": "Creator",
                "quality": "1080p MP4",
                "kind": "video",
                "size": 1024,
                "file_path": f"/tmp/nonexistent_scroll_{i}.mp4",
            }
            for i in range(10)
        ]
        with mock.patch.object(gui, "load_history", return_value=sample_entries):
            self.window.refresh_history()
            self.app.processEvents()
        self.assertTrue(self.window.history_scroll.verticalScrollBar().isVisible())

    def test_responsive_header_tiles_and_hints(self):
        # At narrow width (< 580), header stacks, header controls stack, url_hint hides, and tiles wrap to 2 columns.
        self.window.update_responsive_layout(480)
        self.assertTrue(self.window._is_medium)
        self.assertTrue(self.window._is_narrow)
        self.assertEqual(
            self.window.header_layout.direction(),
            QBoxLayout.Direction.TopToBottom,
        )
        self.assertEqual(
            self.window.header_controls_layout.direction(),
            QBoxLayout.Direction.TopToBottom,
        )
        self.assertTrue(self.window.url_hint.isHidden())
        self.assertEqual(len(self.window.platform_tiles), 5)
        # Third tile moves to row 1 in 2-column layout.
        idx = self.window.platforms_grid.indexOf(self.window.platform_tiles[2])
        row, col, _, _ = self.window.platforms_grid.getItemPosition(idx)
        self.assertEqual((row, col), (1, 0))

        # At medium width (700), header still stacks vertically while controls stay horizontal and tiles fit on 1 row.
        self.window.update_responsive_layout(700)
        self.assertTrue(self.window._is_medium)
        self.assertFalse(self.window._is_narrow)
        self.assertEqual(
            self.window.header_layout.direction(),
            QBoxLayout.Direction.TopToBottom,
        )
        self.assertEqual(
            self.window.header_controls_layout.direction(),
            QBoxLayout.Direction.LeftToRight,
        )
        self.assertFalse(self.window.url_hint.isHidden())
        idx_med = self.window.platforms_grid.indexOf(self.window.platform_tiles[4])
        row_m, col_m, _, _ = self.window.platforms_grid.getItemPosition(idx_med)
        self.assertEqual((row_m, col_m), (0, 4))

        # At wide width (1000), header returns to single horizontal bar.
        self.window.update_responsive_layout(1000)
        self.assertFalse(self.window._is_medium)
        self.assertEqual(
            self.window.header_layout.direction(),
            QBoxLayout.Direction.LeftToRight,
        )

        # Platform tiles launch external URL on click.
        with mock.patch.object(gui.QDesktopServices, "openUrl") as open_mock:
            self.window.platform_tiles[0].click()
            open_mock.assert_called_once()

    def test_history_view_play_filter_and_recording(self):
        media_dir = Path(self.temporary.name) / "media"
        media_dir.mkdir(parents=True, exist_ok=True)
        video_file = media_dir / "Clip [1080p] [abc].mp4"
        audio_file = media_dir / "Song [192kbps] [xyz].mp3"
        video_file.write_bytes(b"video-bytes")
        audio_file.write_bytes(b"audio-bytes")

        history.add_history_entry(
            title="Clip Title",
            file_path=video_file,
            kind="video",
            quality="1080p MP4",
            channel="Chan A",
            video_id="abc",
        )
        history.add_history_entry(
            title="Song Title",
            file_path=audio_file,
            kind="audio",
            quality="192 kbps MP3",
            channel="Chan B",
            video_id="xyz",
        )

        self.window.show_page("history")
        self.assertEqual(self.window.history_list.count(), 2)
        self.assertEqual(self.window.nav_history_btn.text(), "History (2)")
        self.assertTrue(self.window.sidebar_history_badge.isHidden())

        self.window.set_history_filter("audio")
        self.assertEqual(self.window.history_list.count(), 1)

        self.window.set_history_filter("all")
        self.window.history_search.setText("Clip")
        self.assertEqual(self.window.history_list.count(), 1)

        entry = self.window.history_list.item(0).data(Qt.ItemDataRole.UserRole)
        with mock.patch.object(gui.QDesktopServices, "openUrl") as open_mock:
            self.window.play_history_entry(entry)
            open_mock.assert_called_once()

        # Verify download completion automatically adds to history.
        new_file = media_dir / "Fresh [720p] [fresh].mp4"
        new_file.write_bytes(b"fresh")
        self.window.summary = SimpleNamespace(
            title="Fresh Video", channel="Fresh Chan", duration=60
        )
        self.window.info = {"id": "fresh"}
        self.window.download_kind = "video"
        self.window.download_setting = 720
        self.window.history_search.clear()
        with mock.patch.object(gui, "notify"):
            self.window.on_download_done(
                downloader.DownloadResult(
                    "completed", media_dir, new_file.name, new_file
                )
            )
        self.assertEqual(len(history.load_history()), 3)

    def test_history_thumbnails_recent_strip_and_cleanup(self):
        from PySide6.QtCore import QBuffer, QIODevice
        from PySide6.QtGui import QColor, QImage

        img = QImage(32, 24, QImage.Format.Format_RGB32)
        img.fill(QColor("#E63946"))
        buf = QBuffer()
        buf.open(QIODevice.OpenModeFlag.WriteOnly)
        img.save(buf, "PNG")
        png_bytes = bytes(buf.data())

        media_dir = Path(self.temporary.name) / "media"
        media_dir.mkdir(parents=True, exist_ok=True)
        clip = media_dir / "ThumbClip [1080p] [t1].mp4"
        clip.write_bytes(b"video")

        entry = history.add_history_entry(
            title="Thumb Clip",
            file_path=clip,
            kind="video",
            quality="1080p MP4",
            platform="YouTube",
            thumbnail_bytes=png_bytes,
        )
        self.assertIsNotNone(entry)
        thumb_path = Path(entry["thumbnail_path"])
        self.assertTrue(thumb_path.is_file())

        self.window.refresh_history()
        self.assertFalse(self.window.recent_section.isHidden())
        self.assertEqual(self.window.recent_rows_layout.count(), 1)
        self.assertEqual(self.window.history_list.count(), 1)

        history.remove_history_entry(entry["id"], delete_file=False)
        self.assertFalse(thumb_path.exists())

    def test_concurrent_playlist_and_parallel_stream_probing(self):
        info = {
            "id": "test",
            "title": "Test",
            "webpage_url": "https://www.youtube.com/watch?v=test",
            "extractor": "youtube",
            "formats": [
                {"format_id": "248", "vcodec": "avc1", "acodec": "none", "width": 1920, "height": 1080, "ext": "mp4", "protocol": "https", "url": "https://cdn.example.com/1080.mp4"},
                {"format_id": "136", "vcodec": "avc1", "acodec": "none", "width": 1280, "height": 720, "ext": "mp4", "protocol": "https", "url": "https://cdn.example.com/720.mp4"},
                {"format_id": "140", "vcodec": "none", "acodec": "mp4a.40.2", "ext": "m4a", "protocol": "https", "url": "https://cdn.example.com/audio.m4a"},
            ],
        }
        sizes = {
            "https://cdn.example.com/1080.mp4": 2_000_000,
            "https://cdn.example.com/720.mp4": 1_000_000,
            "https://cdn.example.com/audio.m4a": 250_000,
        }
        with mock.patch.object(
            downloader, "_probe_stream_size",
            side_effect=lambda stream, _cache: sizes.get(stream.get("url")),
        ) as probe_mock:
            opts = downloader.video_format_options(info)
            self.assertEqual([o.value for o in opts], [1080, 720])
            self.assertEqual(opts[0].size, 2_250_000)
            self.assertEqual(opts[1].size, 1_250_000)
            self.assertEqual(probe_mock.call_count, 3)

        out_dir = Path(self.temporary.name) / "pl_out"
        entries = [
            {"id": "v1", "title": "First"},
            {"id": "v2", "title": "Second"},
        ]

        def fake_dl(entry_url, kind, setting, folder, pre_info, is_pl, reporter, cancel, video_id=None):
            dest = folder / f"{video_id}.mp4"
            dest.write_bytes(b"ok")
            return downloader.DownloadResult("completed", folder, dest.name, dest)

        with mock.patch.object(downloader, "get_output_directory", return_value=out_dir), \
                mock.patch.object(downloader, "_download", side_effect=fake_dl):
            res = downloader.download_playlist(entries, "video", 1080, "TestList", max_workers=2)
            self.assertEqual(res.completed, 2)
            self.assertEqual(len(res.completed_items), 2)

    def test_playlist_prefetches_next_item_metadata(self):
        out_dir = Path(self.temporary.name) / "pl_prefetch"
        entries = [
            {"id": "v1", "title": "First"},
            {"id": "v2", "title": "Second"},
            {"id": "v3", "title": "Third"},
        ]
        fetched = {
            f"https://www.youtube.com/watch?v={entry['id']}": {
                "id": entry["id"],
                "title": entry["title"],
                "formats": [{"format_id": "18"}],
            }
            for entry in entries
        }
        seen = {}

        def fake_fetch(url, use_cache=False):
            self.assertTrue(use_cache)
            return fetched[url]

        def fake_dl(entry_url, kind, setting, folder, pre_info, is_pl, reporter, cancel, video_id=None):
            seen[video_id] = pre_info
            dest = folder / f"{video_id}.mp4"
            dest.write_bytes(b"ok")
            return downloader.DownloadResult("completed", folder, dest.name, dest)

        with mock.patch.object(downloader, "get_output_directory", return_value=out_dir), \
                mock.patch.object(downloader, "fetch_video_info", side_effect=fake_fetch) as fetch_mock, \
                mock.patch.object(downloader, "_download", side_effect=fake_dl):
            res = downloader.download_playlist(
                entries, "video", 1080, "Prefetch", max_workers=1
            )

        self.assertEqual(res.completed, 3)
        self.assertIsNone(seen["v1"])
        self.assertEqual(seen["v2"]["id"], "v2")
        self.assertEqual(seen["v3"]["id"], "v3")
        self.assertEqual(fetch_mock.call_count, 2)

    def test_session_info_cache_reuses_and_expires(self):
        url = "https://www.youtube.com/watch?v=cached"
        info = {"id": "cached", "formats": []}

        with downloader._info_cache_lock:
            downloader._info_cache.clear()
        self.addCleanup(downloader._info_cache.clear)

        downloader._remember_video_info(url, info)
        self.assertIs(downloader._cached_video_info(url), info)

        with mock.patch.object(downloader, "_INFO_CACHE_TTL", -1):
            self.assertIsNone(downloader._cached_video_info(url))

    def test_status_banner_visibility_and_diagnostics(self):
        self.window.show_status("Something failed", "error")
        self.assertFalse(self.window.status_banner.isHidden())
        self.assertFalse(self.window.diagnostics_button.isHidden())
        self.assertEqual(
            self.window.status_banner.property("statusLevel"), "error"
        )

        self.window.show_status("")
        self.assertTrue(self.window.status_banner.isHidden())

    def test_fetched_video_and_playlist_states(self):
        self.assertFalse(self.window.hero_card.isHidden())

        video_opts = [
            downloader.FormatOption(
                value=1080,
                label="1080p",
                badge="Full HD",
                details="MP4 · H.264 · 60fps",
                size=1024,
            ),
            downloader.FormatOption(
                value=720,
                label="720p",
                badge="HD",
                details="MP4 · H.264",
                size=512,
            ),
        ]
        summary = SimpleNamespace(
            title="Sample Video",
            channel="Sample Channel",
            duration=125,
            upload_date="2026-01-01",
            thumbnail=None,
        )
        self.window.on_fetched(
            ("video", {"title": "Sample Video", "duration": 125}, summary, video_opts, None)
        )
        self.assertEqual(self.window.state, "ready")
        self.assertTrue(self.window.hero_card.isHidden())
        self.assertEqual(self.window.type_badge.text(), "VIDEO")
        self.assertFalse(self.window.card.isHidden())
        self.assertTrue(self.window.playlist_options.isHidden())
        self.assertEqual(self.window.format_list.count(), 2)
        self.assertEqual(self.window.selected_quality(), 1080)

        self.window.audio_radio.setChecked(True)
        self.assertEqual(self.window.format_list.count(), len(config.AUDIO_CHOICES))

        playlist = SimpleNamespace(
            title="Sample Playlist",
            entries=[
                {"id": "a", "title": "First"},
                {"id": "b", "title": "Second"},
            ],
        )
        self.window.video_radio.setChecked(True)
        self.window.on_fetched(("playlist", playlist, None))
        self.assertEqual(self.window.type_badge.text(), "PLAYLIST")
        self.assertFalse(self.window.playlist_options.isHidden())
        self.assertEqual(
            self.window.format_list.count(), len(config.PLAYLIST_QUALITIES)
        )
        self.assertEqual(self.window.checked_count(), 2)
        self.assertEqual(self.window.size().width() >= 480, True)
        self.assertIsInstance(self.window.size(), QSize)

    def test_paste_and_fetch_from_clipboard(self):
        QApplication.clipboard().setText("")
        with mock.patch.object(self.window, "fetch") as fetch_mock:
            self.window.paste_and_fetch()
            fetch_mock.assert_not_called()
            self.assertEqual(
                self.window.status_banner.property("statusLevel"), "warning"
            )

        QApplication.clipboard().setText("not a media link")
        with mock.patch.object(self.window, "fetch") as fetch_mock:
            self.window.paste_and_fetch()
            fetch_mock.assert_not_called()
            self.assertEqual(
                self.window.status_banner.property("statusLevel"), "error"
            )

        QApplication.clipboard().setText(
            "Check this out https://www.instagram.com/reel/C12345/"
        )
        with mock.patch.object(self.window, "fetch") as fetch_mock:
            self.window.paste_and_fetch()
            self.assertEqual(
                self.window.url_input.text(),
                "https://www.instagram.com/reel/C12345/",
            )
            fetch_mock.assert_called_once()

    def test_extract_url_and_structured_formats(self):
        self.assertEqual(
            downloader.extract_media_url("  https://www.threads.net/@user/post/abc  "),
            "https://www.threads.net/@user/post/abc",
        )
        self.assertEqual(
            downloader.detect_platform("https://www.threads.net/@user/post/abc"),
            "Threads",
        )
        self.assertIsNone(downloader.extract_media_url("not a link"))

        non_mp4_info = {
            "formats": [
                {"ext": "webm", "vcodec": "vp9", "height": 1080, "width": 1920},
                {"ext": "webm", "vcodec": "vp9", "height": 720, "width": 1280},
            ]
        }
        self.assertEqual(downloader.available_qualities(non_mp4_info), [1080, 720])

        audio_opts = downloader.audio_format_options({"duration": 100})
        self.assertEqual(len(audio_opts), len(config.AUDIO_CHOICES))
        self.assertEqual(audio_opts[0].value, config.AUDIO_CHOICES[0])
        self.assertIsNotNone(audio_opts[0].size)

    def test_stream_size_estimates_via_vbr_and_head_probe(self):
        # Fallback to vbr + abr when tbr and filesize are absent.
        vbr_selected = {
            "duration": 20,
            "requested_formats": [
                {"vcodec": "avc1", "vbr": 1000},
                {"acodec": "mp4a", "abr": 128},
            ],
        }
        self.assertEqual(
            downloader._streams_size(vbr_selected),
            int((1000 + 128) * 125 * 20),
        )

        # Fallback to HTTPS HEAD Content-Length (e.g. Instagram CDN streams).
        class FakeResp:
            def __init__(self, url, length):
                self._url = url
                self.headers = {"Content-Length": str(length)}

            def geturl(self):
                return self._url

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

        ig_selected = {
            "requested_formats": [
                {
                    "vcodec": "avc1",
                    "protocol": "https",
                    "url": "https://cdninstagram.com/v/video.mp4",
                },
                {
                    "acodec": "mp4a",
                    "protocol": "https",
                    "url": "https://cdninstagram.com/v/audio.m4a",
                },
            ]
        }

        def fake_urlopen(req, timeout=3):
            if "video.mp4" in req.full_url:
                return FakeResp(req.full_url, 2_500_000)
            return FakeResp(req.full_url, 300_000)

        cache = {}
        with mock.patch.object(
            downloader.urllib.request, "urlopen", side_effect=fake_urlopen
        ) as opened:
            total = downloader._streams_size(ig_selected, probe_cache=cache)
            # Second call hits cache with zero extra requests.
            cached = downloader._streams_size(ig_selected, probe_cache=cache)

        self.assertEqual(total, 2_800_000)
        self.assertEqual(cached, 2_800_000)
        self.assertEqual(opened.call_count, 2)

    def test_image_download_and_gui_image_mode(self):
        img_bytes = b"\x89PNG\r\n\x1a\nfake-png-data"

        class FakeImgResp:
            def __init__(self, url):
                self._url = url
                self.headers = {
                    "Content-Type": "image/png",
                    "Content-Length": str(len(img_bytes)),
                }
                self._pos = 0

            def geturl(self):
                return self._url

            def read(self, n=-1):
                if self._pos >= len(img_bytes):
                    return b""
                chunk = img_bytes[self._pos:] if n < 0 else img_bytes[self._pos:self._pos + n]
                self._pos += len(chunk)
                return chunk

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

        out_dir = Path(self.temporary.name) / "images"
        img_info = downloader._make_image_info(
            "https://cdn.example.com/sample_img.png",
            title="Cool Photo",
            ext="png",
            size=len(img_bytes),
            channel="Threads",
            media_id="img123",
        )
        self.assertTrue(downloader.is_image_only_info(img_info))

        with mock.patch.object(
            downloader.urllib.request,
            "urlopen",
            side_effect=lambda req, timeout=20: FakeImgResp(req.full_url),
        ):
            res = downloader.download_image(
                "https://cdn.example.com/sample_img.png",
                fmt="original",
                output_dir=out_dir,
                info=img_info,
            )
            self.assertEqual(res.status, "completed")
            self.assertTrue(res.file_path.is_file())
            self.assertEqual(res.file_path.read_bytes(), img_bytes)

            dup = downloader.download_image(
                "https://cdn.example.com/sample_img.png",
                fmt="original",
                output_dir=out_dir,
                info=img_info,
            )
            self.assertEqual(dup.status, "exists")

        # Image format options must omit estimated sizes across all modes,
        # including when given a video info dict with a large video filesize.
        img_opts = downloader.image_format_options(img_info)
        self.assertEqual(len(img_opts), len(config.IMAGE_FORMATS))
        for opt in img_opts:
            self.assertIsNone(opt.size, f"Unexpected estimated size for {opt.value}")

        yt_video_info = {
            "id": "vj_2uNIQZ-A",
            "title": "Sample Video",
            "ext": "mp4",
            "filesize": 804_400_000,
            "width": 1920,
            "height": 1080,
            "thumbnail": "https://i.ytimg.com/vi/vj_2uNIQZ-A/maxresdefault.jpg",
            "formats": [{"format_id": "137", "ext": "mp4", "height": 1080, "vcodec": "avc1"}],
        }
        yt_img_opts = {
            opt.value: opt for opt in downloader.image_format_options(yt_video_info)
        }
        self.assertEqual(yt_img_opts["original"].label, "Original (JPG)")
        for opt in yt_img_opts.values():
            self.assertIsNone(opt.size)

        summary = downloader.summarize_video(img_info)
        self.window.url = "https://www.threads.net/@user/post/img123/"
        self.window.on_fetched(("image", img_info, summary, img_opts, None))
        self.assertEqual(self.window.type_badge.text(), "THREADS · IMAGE")
        self.assertTrue(self.window.image_radio.isChecked())
        self.assertFalse(self.window.video_radio.isEnabled())
        self.assertEqual(self.window.format_list.count(), len(config.IMAGE_FORMATS))

        history.add_history_entry(
            "Cool Photo", res.file_path, "image", "Original image", platform="Threads"
        )
        self.window.show_page("history")
        self.window.set_history_filter("image")
        self.assertEqual(self.window.history_list.count(), 1)

    def test_instagram_photo_uncropped_selection_and_carousel_preview(self):
        # Uncropped candidate must beat cropped square URLs even with same/high area.
        ig_post = {
            "id": "DgISySARxuv",
            "title": "Post by user",
            "thumbnails": [
                {
                    "url": "https://scontent.cdninstagram.com/v/t51.2885-15/s640x640/cropped.jpg",
                    "width": 640,
                    "height": 640,
                },
                {
                    "url": "https://scontent.cdninstagram.com/v/t51.2885-15/c0.135.1080.1080a/sq.jpg",
                    "width": 1080,
                    "height": 1080,
                },
                {
                    "url": "https://scontent.cdninstagram.com/v/t51.2885-15/original_portrait.jpg",
                    "width": 1080,
                    "height": 1350,
                },
            ],
        }
        chosen_url, w, h = downloader.best_image_details(ig_post)
        self.assertIn("original_portrait.jpg", chosen_url)
        self.assertEqual((w, h), (1080, 1350))

        # Carousel normalization (including generic 'Video by ...' titles) and live preview.
        carousel_entries = [
            {
                "id": "slide1",
                "title": "Video by 433",
                "thumbnails": [
                    {
                        "url": "https://scontent.cdninstagram.com/slide1.jpg",
                        "width": 1080,
                        "height": 1350,
                    }
                ],
            },
            {
                "id": "slide2",
                "title": "Post by 433",
                "thumbnails": [
                    {
                        "url": "https://scontent.cdninstagram.com/slide2.jpg",
                        "width": 1440,
                        "height": 1080,
                    }
                ],
            },
        ]
        downloader._normalize_playlist_entries(
            carousel_entries,
            "Post by 433",
            "https://www.instagram.com/p/DgISySARxuv/",
        )
        self.assertEqual(carousel_entries[0]["_zardit_media_kind"], "image")
        self.assertEqual(carousel_entries[1]["_zardit_media_kind"], "image")
        self.assertEqual(carousel_entries[0]["title"], "Photo 1 (1080×1350)")
        self.assertEqual(carousel_entries[1]["title"], "Photo 2 (1440×1080)")

        playlist = SimpleNamespace(title="Post by 433", entries=carousel_entries)
        self.window.url = "https://www.instagram.com/p/DgISySARxuv/"
        with mock.patch.object(
            self.window.preview_loader, "fetch_batch"
        ) as batch_mock:
            self.window.on_fetched(("playlist", playlist, None))
            batch_mock.assert_called_once_with([
                "https://scontent.cdninstagram.com/slide1.jpg",
                "https://scontent.cdninstagram.com/slide2.jpg",
            ])

        self.assertEqual(self.window.type_badge.text(), "INSTAGRAM · GALLERY")
        self.assertTrue(self.window.image_radio.isChecked())
        self.assertEqual(self.window.playlist_list.count(), 2)
        self.assertFalse(
            self.window.playlist_list.item(0).icon().isNull()
        )

        # Format radio buttons must not be clipped even in split wide mode.
        self.window.resize(1280, 800)
        self.app.processEvents()
        self.assertGreaterEqual(
            self.window.image_radio.width(),
            self.window.image_radio.sizeHint().width(),
        )

        with mock.patch.object(
            self.window.preview_loader, "fetch"
        ) as preview_fetch:
            self.window.playlist_list.setCurrentRow(1)
            preview_fetch.assert_called_once_with(
                "https://scontent.cdninstagram.com/slide2.jpg"
            )

        # Lightbox MediaPreviewDialog navigation & selection sync.
        from PySide6.QtCore import QBuffer, QIODevice
        from PySide6.QtGui import QImage

        img = QImage(16, 16, QImage.Format.Format_RGB32)
        img.fill(Qt.GlobalColor.red)
        buf = QBuffer()
        buf.open(QIODevice.OpenModeFlag.WriteOnly)
        img.save(buf, "PNG")
        fake_png = bytes(buf.data())
        self.window.on_preview_loaded(
            "https://scontent.cdninstagram.com/slide1.jpg", fake_png
        )
        self.window._preview_cache["https://scontent.cdninstagram.com/slide2.jpg"] = fake_png

        dlg = gui.MediaPreviewDialog(
            carousel_entries,
            0,
            lambda i: self.window.playlist_list.item(i).checkState() == Qt.CheckState.Checked,
            lambda i, s: self.window.playlist_list.item(i).setCheckState(
                Qt.CheckState.Checked if s else Qt.CheckState.Unchecked
            ),
            self.window._preview_cache,
            self.window.preview_loader,
            parent=self.window,
        )
        self.addCleanup(dlg.close)
        self.assertEqual(dlg.counter_badge.text(), "1 of 2")
        dlg.go(1)
        self.assertEqual(dlg.counter_badge.text(), "2 of 2")
        dlg.include_check.setChecked(False)
        self.assertEqual(
            self.window.playlist_list.item(1).checkState(),
            Qt.CheckState.Unchecked,
        )

    def test_facebook_multi_photo_extractor(self):
        html_body = (
            '<html><head><meta property="og:title" content="Trip Album"></head><body>'
            '{"viewer_image":{"uri":"https:\\/\\/scontent.xx.fbcdn.net\\/p1.jpg","height":1350,"width":1080}}'
            '{"photo_image":{"uri":"https:\\/\\/scontent.xx.fbcdn.net\\/p2.jpg","height":1080,"width":1440}}'
            '{"image":{"uri":"https:\\/\\/scontent.xx.fbcdn.net\\/avatar.jpg","height":80,"width":80}}'
            '</body></html>'
        ).encode("utf-8")

        class FakeFbResp:
            def geturl(self):
                return "https://www.facebook.com/user/posts/123"

            headers = {"Content-Type": "text/html; charset=utf-8"}

            def read(self, _n=-1):
                return html_body

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

        with mock.patch.object(
            downloader.urllib.request, "urlopen", return_value=FakeFbResp()
        ):
            res = downloader._extract_facebook_images(
                "https://www.facebook.com/user/posts/123"
            )

        self.assertEqual(res["_type"], "playlist")
        self.assertEqual(res["title"], "Trip Album")
        self.assertEqual(len(res["entries"]), 2)
        self.assertEqual(res["entries"][0]["width"], 1080)
        self.assertEqual(res["entries"][1]["height"], 1080)

    def test_youtube_flat_playlist_stays_video_playlist_not_image_gallery(self):
        flat_entries = [
            {
                "_type": "url",
                "ie_key": "Youtube",
                "id": "abcdefghijk",
                "title": "Track One",
                "url": "https://www.youtube.com/watch?v=abcdefghijk",
                "duration": 136,
                "thumbnails": [
                    {
                        "url": "https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg",
                        "width": 336,
                        "height": 188,
                    }
                ],
            },
            {
                "_type": "url",
                "ie_key": "Youtube",
                "id": "lmnopqrstuv",
                "title": "Track Two",
                "url": "https://www.youtube.com/watch?v=lmnopqrstuv",
                "duration": 180,
                "thumbnails": [
                    {
                        "url": "https://i.ytimg.com/vi/lmnopqrstuv/hqdefault.jpg",
                        "width": 336,
                        "height": 188,
                    }
                ],
            },
        ]
        downloader._normalize_playlist_entries(
            flat_entries,
            "small playlist",
            "https://www.youtube.com/playlist?list=PL123456",
        )
        for item in flat_entries:
            self.assertNotEqual(item.get("_zardit_media_kind"), "image")

        playlist = SimpleNamespace(title="small playlist", entries=flat_entries)
        self.window.url = "https://www.youtube.com/playlist?list=PL123456"
        with mock.patch.object(
            self.window.preview_loader, "fetch_batch"
        ):
            self.window.on_fetched(("playlist", playlist, None))

        self.assertEqual(self.window.type_badge.text(), "YOUTUBE · PLAYLIST")
        self.assertEqual(self.window.meta_label.text(), "Playlist  ·  2 videos")
        self.assertTrue(self.window.video_radio.isEnabled())
        self.assertTrue(self.window.audio_radio.isEnabled())
        self.assertTrue(self.window.image_radio.isEnabled())

    def test_threads_share_extracts_dash_video_and_audio_formats(self):
        mpd_xml = (
            '<MPD xmlns="urn:mpeg:dash:schema:mpd:2011"><Period>'
            '<AdaptationSet contentType="video">'
            '<Representation id="v720" mimeType="video/mp4" codecs="avc1.64001f" '
            'width="720" height="1280" bandwidth="1200000" FBContentLength="3200000" FBQualityLabel="720p">'
            '<BaseURL>https://scontent.cdninstagram.com/threads_720.mp4</BaseURL>'
            '</Representation></AdaptationSet>'
            '<AdaptationSet contentType="audio">'
            '<Representation id="a1" mimeType="audio/mp4" codecs="mp4a.40.5" '
            'bandwidth="64000" FBContentLength="170000">'
            '<BaseURL>https://scontent.cdninstagram.com/threads_audio.m4a</BaseURL>'
            '</Representation></AdaptationSet>'
            '</Period></MPD>'
        )
        import json as _json

        html_body = (
            '<html><head>'
            '<meta property="og:title" content="Outlook (@outlookindia) on Threads">'
            '<meta property="og:image" content="https://scontent.cdninstagram.com/thumb.jpg">'
            '</head><body><script>'
            + _json.dumps({
                "code": "DgKWddoj2TI",
                "video_dash_manifest": mpd_xml,
                "video_versions": [
                    {"type": 101, "url": "https://scontent.cdninstagram.com/threads_prog.mp4"}
                ],
            })
            + '</script></body></html>'
        ).encode("utf-8")

        class FakeThreadsResp:
            headers = {"Content-Type": "text/html; charset=utf-8"}

            def geturl(self):
                return "https://www.threads.com/@outlookindia/post/DgKWddoj2TI"

            def read(self, _n=-1):
                return html_body

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

        with mock.patch.object(
            downloader.urllib.request, "urlopen", return_value=FakeThreadsResp()
        ):
            info = downloader._extract_threads_media("https://www.threads.com/share/Fm32n67jx")

        self.assertIsNotNone(info)
        self.assertFalse(downloader.is_image_only_info(info))
        self.assertEqual(downloader.available_qualities(info), [720])
        vid_opts = downloader.video_format_options(info)
        self.assertEqual(vid_opts[0].value, 720)
        self.assertEqual(vid_opts[0].size, 3370000)
        audio_opts = downloader.audio_format_options(info)
        self.assertEqual(audio_opts[-1].size, 170000)

    def test_private_instagram_browser_config_share_resolve_and_source_parser(self):
        # 1. Config persistence & _ig_cookie_options
        self.assertIsNone(config.get_ig_browser())
        self.assertEqual(
            downloader._ig_cookie_options("https://www.instagram.com/reel/abc/"),
            {},
        )
        config.save_ig_browser("firefox")
        self.assertEqual(config.get_ig_browser(), "firefox")
        self.assertEqual(
            downloader._ig_cookie_options("https://www.instagram.com/reel/abc/"),
            {"cookiesfrombrowser": ("firefox",)},
        )
        self.assertEqual(
            downloader._ig_cookie_options("https://www.youtube.com/watch?v=abcdefghijk"),
            {},
        )
        self.window.refresh_ig_button()
        self.assertEqual(self.window.ig_button.text(), "IG / FB Access\nFirefox (local)")
        config.save_ig_browser(None)
        self.window.refresh_ig_button()
        self.assertEqual(self.window.ig_button.text(), "IG / FB Access\nNone (public only)")

        # 2. Offline JSON (?__a=1) 1080p DASH + carousel extraction
        import json as _json

        mpd_xml = (
            '<MPD xmlns="urn:mpeg:dash:schema:mpd:2011"><Period>'
            '<AdaptationSet contentType="video">'
            '<Representation id="v1080" mimeType="video/mp4" codecs="vp09.00.40.08" '
            'width="1080" height="1920" bandwidth="2300000" FBContentLength="3600000">'
            '<BaseURL>https://scontent.cdninstagram.com/priv_1080.mp4</BaseURL>'
            '</Representation></AdaptationSet>'
            '<AdaptationSet contentType="audio">'
            '<Representation id="a1" mimeType="audio/mp4" codecs="mp4a.40.5" '
            'bandwidth="64000" FBContentLength="180000">'
            '<BaseURL>https://scontent.cdninstagram.com/priv_aud.m4a</BaseURL>'
            '</Representation></AdaptationSet>'
            '</Period></MPD>'
        )
        api_json = _json.dumps({
            "items": [{
                "code": "PrivReel123",
                "caption": {"text": "Private Reel"},
                "user": {"username": "my_private_profile"},
                "video_duration": 13.4,
                "video_dash_manifest": mpd_xml,
                "image_versions2": {
                    "candidates": [{"url": "https://scontent.cdninstagram.com/t.jpg", "width": 1080, "height": 1920}]
                },
            }]
        })
        parsed = downloader.parse_instagram_source(api_json, "https://www.instagram.com/reel/PrivReel123/")
        self.assertEqual(parsed["id"], "PrivReel123")
        self.assertEqual(downloader.available_qualities(parsed), [1080])
        self.assertEqual(downloader.video_format_options(parsed)[0].size, 3780000)

        # 3. Offline view-source HTML carousel extraction via InstagramAccessDialog
        html_src = (
            '<html><head><link rel="canonical" href="https://www.instagram.com/p/PrivCar1/">'
            '<meta property="og:title" content="My Private Post"></head><body>'
            '{"display_url":"https:\\/\\/scontent.cdninstagram.com\\/p1.jpg"}'
            '{"display_url":"https:\\/\\/scontent.cdninstagram.com\\/p2.jpg"}'
            '</body></html>'
        )
        dlg = gui.InstagramAccessDialog(self.window)
        self.addCleanup(dlg.close)
        dlg.source_text.setPlainText(html_src)
        dlg.extract_offline()
        self.assertIsNotNone(dlg.parsed_info)
        self.assertEqual(dlg.parsed_info["_type"], "playlist")
        self.assertEqual(len(dlg.parsed_info["entries"]), 2)

        # 4. /share/ Instagram redirect resolution
        class FakeShareResp:
            def geturl(self):
                return "https://www.instagram.com/p/DbyevnHDzrM/"
            def __enter__(self):
                return self
            def __exit__(self, *args):
                return False

        with mock.patch.object(downloader.urllib.request, "urlopen", return_value=FakeShareResp()):
            resolved = downloader._resolve_instagram_share_url("https://www.instagram.com/share/BAWRAVe3vK")
        self.assertEqual(resolved, "https://www.instagram.com/p/DbyevnHDzrM/")

        # 5. Friendly Instagram guidance (when IG is Off vs Connected)
        msg_off = downloader.friendly_error("ERROR: [Instagram] XYZ: This content is only available for registered users")
        self.assertIn("Click IG / FB", msg_off)
        config.save_ig_browser("firefox")
        msg_on = downloader.friendly_error("ERROR: [Instagram] XYZ: empty media response")
        self.assertIn("Paste Page Source", msg_on)
        config.save_ig_browser(None)

        # 6. Clean title (no hashtag wall bloat), metadata, single image headers, & Option1/2 dedupe
        caption_html = (
            '<html><head>'
            '<meta property="og:description" content="12 likes - sourasish_ain on Aug 6: &quot;Code. Compile. Evolve.\n\n#coding #viral #reels #hotwheels&quot;">'
            '<meta property="og:image" content="https://scontent.cdninstagram.com/cover.jpg">'
            '</head><body>'
            '{"code":"DNRGa-5S8p7","username":"sourasish_ain","full_name":"Sourasish Ain",'
            '"video_duration":28.0,"taken_at":1754470000,'
            '"video_versions":[{"width":720,"height":1280,"url":"https://scontent.cdninstagram.com/v.mp4"}]}'
            '</body></html>'
        )
        parsed_vid = downloader.parse_instagram_source(caption_html)
        self.assertEqual(parsed_vid["title"], "Code. Compile. Evolve")
        self.assertEqual(parsed_vid["uploader"], "Sourasish Ain")
        self.assertEqual(parsed_vid["duration"], 28)
        self.assertTrue(parsed_vid["upload_date"].isdigit())

        # Option 1 saved a 39-char token; Option 2's 11-char shortcode must detect it
        dl_dir = Path(self.temporary.name) / "ig_dedup"
        dl_dir.mkdir(parents=True, exist_ok=True)
        existing_file = dl_dir / "Video by sourasish_ain [720p] [DNRGa-5S8p7c933kqqQH1UK0cmn2PQCh3NlFSk0].mp4"
        existing_file.write_bytes(b"mp4")
        self.assertEqual(
            downloader.find_existing_download(dl_dir, parsed_vid["id"], "mp4", "720p"),
            existing_file,
        )

        # Non-YouTube unlabelled/WebM 1080p stays available alongside 720p labelled MP4
        ig_mixed = {
            "extractor_key": "Instagram",
            "formats": [
                {"ext": "mp4", "vcodec": "avc1", "width": 720, "height": 1280, "format_note": "720p"},
                {"ext": "webm", "vcodec": "vp09", "width": 1080, "height": 1920},
            ],
        }
        self.assertEqual(downloader.available_qualities(ig_mixed), [1080, 720])

        # Single-photo ?__a=1 extraction with http_headers works without TypeError
        single_photo_json = _json.dumps({
            "items": [{
                "code": "PrivPhoto1",
                "caption": {"text": "Quiet view #nature #photo"},
                "user": {"username": "alice"},
                "image_versions2": {
                    "candidates": [{"url": "https://scontent.cdninstagram.com/one.jpg", "width": 1080, "height": 1350}]
                },
            }]
        })
        photo_info = downloader.parse_instagram_source(single_photo_json)
        self.assertEqual(photo_info["_zardit_media_kind"], "image")
        self.assertIn("Referer", photo_info["http_headers"])

    def test_mixed_post_separate_video_and_image_quality_options_and_threads_carousel(self):
        mixed_entries = [
            {
                "_zardit_media_kind": "image",
                "id": "mix_1",
                "title": "Photo 1",
                "image_url": "https://scontent.cdninstagram.com/photo1.jpg",
                "thumbnail": "https://scontent.cdninstagram.com/photo1.jpg",
            },
            {
                "id": "mix_2",
                "title": "Video 2",
                "ext": "mp4",
                "webpage_url": "https://www.instagram.com/p/MIXED/",
                "formats": [
                    {"format_id": "v1080", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "width": 1080, "height": 1920},
                    {"format_id": "v720", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "width": 720, "height": 1280},
                ],
            },
        ]
        playlist = SimpleNamespace(title="Mixed IG Post", entries=mixed_entries)
        self.window.url = "https://www.instagram.com/p/MIXED/"
        with mock.patch.object(self.window.preview_loader, "fetch_batch"):
            self.window.on_fetched(("playlist", playlist, None))

        self.assertEqual(self.window.type_badge.text(), "INSTAGRAM · MIXED")
        self.assertEqual(self.window.video_radio.text(), "Video & Photos")
        self.assertTrue(self.window.video_radio.isChecked())
        self.assertFalse(self.window.image_format_section.isHidden())
        self.assertEqual(self.window.format_list.count(), 2)
        self.assertEqual(self.window.image_format_list.count(), len(config.IMAGE_FORMATS))
        self.assertEqual(self.window.selected_quality(), 1080)

        # Selecting PNG for images while keeping 720p for videos passes both to download_playlist
        self.window.format_list.setCurrentRow(1)
        self.window.image_format_list.setCurrentRow(config.IMAGE_FORMATS.index("png"))
        self.assertEqual(self.window.selected_quality(), 720)
        self.assertEqual(self.window.selected_image_quality(), "png")

        # Switching to Audio hides the separate image format section; switching back restores it
        self.window.audio_radio.setChecked(True)
        self.assertTrue(self.window.image_format_section.isHidden())
        self.window.video_radio.setChecked(True)
        self.assertFalse(self.window.image_format_section.isHidden())

        # Threads embed carousel helper extracts ordered mixed photo+video and multi-video slides
        from zardit_core.instagram import parse_threads_embed_slides

        embed_html = (
            '<div class="AvatarContainer"><img src="https://scontent.cdninstagram.com/av.jpg" width="36" height="36" /></div>'
            '<div class="MediaScrollImageContainer"><video><source src="https://instagram.fna.fbcdn.net/v1.mp4" /></video></div>'
            '<div class="MediaScrollImageContainer"><img src="https://scontent.cdninstagram.com/p2.jpg" height="300" /></div>'
        )
        self.assertEqual(
            parse_threads_embed_slides(embed_html),
            [
                ("video", "https://instagram.fna.fbcdn.net/v1.mp4"),
                ("image", "https://scontent.cdninstagram.com/p2.jpg"),
            ],
        )

        # download_playlist passes image_format for image slides in video mode
        out_dir = Path(self.temporary.name) / "mixed_out"
        with mock.patch.object(config, "get_download_dir", return_value=out_dir), \
                mock.patch.object(downloader, "get_output_directory", return_value=out_dir), \
                mock.patch.object(downloader, "download_image", return_value=downloader.DownloadResult("completed", out_dir, "p.png", out_dir / "p.png")) as img_dl, \
                mock.patch.object(downloader, "_download", return_value=downloader.DownloadResult("completed", out_dir, "v.mp4", out_dir / "v.mp4")) as vid_dl:
            res = downloader.download_playlist(
                mixed_entries,
                "video",
                720,
                "Mixed IG Post",
                image_format="png",
            )
        self.assertEqual(res.completed, 2)
        img_dl.assert_called_once()
        self.assertEqual(img_dl.call_args.args[1], "png")
        vid_dl.assert_called_once()
        self.assertEqual(vid_dl.call_args.args[2], 720)

    def test_subtitle_extraction_summary_and_download_sidecar(self):
        info = {
            "id": "subVid123",
            "title": "Subtitle Test",
            "subtitles": {
                "es": [{"ext": "vtt", "name": "Spanish"}],
                "en-US": [{"ext": "srt", "name": "English (US)"}],
                "live_chat": [{"ext": "json", "name": "Live chat"}],
            },
            "automatic_captions": {
                "en-US": [{"ext": "vtt", "name": "English (auto)"}],
                "fr": [{"ext": "vtt", "name": "French"}],
                "xx": [{"ext": "json3", "name": "Only JSON3"}],
            },
            "formats": [
                {
                    "format_id": "22",
                    "ext": "mp4",
                    "height": 720,
                    "vcodec": "avc1.64001f",
                    "acodec": "mp4a.40.2",
                    "filesize": 1000,
                }
            ],
        }
        tracks = downloader.extract_subtitle_tracks(info)
        # Manual and automatic tracks with the same language code remain distinct.
        self.assertEqual(
            [(t.lang, t.is_auto) for t in tracks],
            [("en-US", False), ("es", False), ("en-US", True), ("fr", True)],
        )
        self.assertEqual(downloader.subtitle_availability_summary(tracks), "2 manual · 2 auto")
        self.assertEqual(downloader.subtitle_availability_summary([]), "No subtitles")

        with mock.patch("downloader.shutil.which", return_value=None):
            no_ffmpeg_opts = downloader._subtitle_ydl_options("fr", True, info)
            self.assertNotIn("postprocessors", no_ffmpeg_opts)
            self.assertTrue(no_ffmpeg_opts["writeautomaticsub"])

        root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))

        captured_opts = []

        def fake_run_once(options, url, passed_info):
            captured_opts.append(dict(options))
            stem = "Subtitle Test [720p] [subVid123]"
            if not options.get("skip_download"):
                (root / f"{stem}.mp4").write_bytes(b"mp4data")
            if options.get("writesubtitles"):
                (root / f"{stem}.en-US.srt").write_text("1\n00:00:00,000 --> 00:00:01,000\nHi\n", encoding="utf-8")
            elif options.get("writeautomaticsub"):
                (root / f"{stem}.fr.vtt").write_text("WEBVTT\n\n00:00:00.000 --> 00:00:01.000\nSalut\n", encoding="utf-8")

        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader._run_once", side_effect=fake_run_once):
            res = downloader.download_video(
                "https://www.youtube.com/watch?v=subVid123",
                720,
                output_dir=root,
                info=info,
                subtitle_lang="en-US",
                subtitle_auto=False,
            )
        self.assertEqual(res.status, "completed")
        self.assertIsNone(res.subtitle_error)
        self.assertIsNotNone(res.file_path)
        self.assertIsNotNone(res.subtitle_path)
        self.assertEqual(res.subtitle_path.name, "Subtitle Test [720p] [subVid123].en-US.srt")
        # Video download and subtitle download are decoupled into two steps.
        self.assertEqual(len(captured_opts), 2)
        self.assertFalse(captured_opts[0].get("writesubtitles", False))
        self.assertTrue(captured_opts[1]["skip_download"])
        self.assertTrue(captured_opts[1]["writesubtitles"])
        self.assertFalse(captured_opts[1]["writeautomaticsub"])
        self.assertEqual(captured_opts[1]["subtitleslangs"], [r"^en\-US$"])
        self.assertIn({"key": "FFmpegSubtitlesConvertor", "format": "srt"}, captured_opts[1]["postprocessors"])

        # Existing video + existing en-US subtitle -> "exists" without running yt-dlp
        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader._run_once") as no_run:
            res_exists = downloader.download_video(
                "https://www.youtube.com/watch?v=subVid123",
                720,
                output_dir=root,
                info=info,
                subtitle_lang="en-US",
                subtitle_auto=False,
            )
            no_run.assert_not_called()
        self.assertEqual(res_exists.status, "exists")
        self.assertEqual(res_exists.subtitle_path.name, "Subtitle Test [720p] [subVid123].en-US.srt")

        # Existing video + missing fr auto-subtitle -> skip_download=True writes only .fr.vtt
        captured_opts.clear()
        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader._run_once", side_effect=fake_run_once):
            res_sub_only = downloader.download_video(
                "https://www.youtube.com/watch?v=subVid123",
                720,
                output_dir=root,
                info=info,
                subtitle_lang="fr",
                subtitle_auto=True,
            )
        self.assertEqual(res_sub_only.status, "completed")
        self.assertTrue(captured_opts[0]["skip_download"])
        self.assertTrue(captured_opts[0]["writeautomaticsub"])
        self.assertEqual(res_sub_only.subtitle_path.name, "Subtitle Test [720p] [subVid123].fr.vtt")

    def test_subtitle_429_isolation_bounded_retry_cancellation_and_invalid_selection(self):
        from yt_dlp.utils import DownloadError as YtdlpDownloadError

        info = {
            "id": "Q8Sq9r50gc0",
            "title": "Multi Lang Video",
            "uploader": "Creator",
            "duration": 120,
            "subtitles": {
                "hi": [{"ext": "vtt", "name": "Hindi"}],
                "en": [{"ext": "vtt", "name": "English"}],
            },
            "automatic_captions": {
                "en": [{"ext": "vtt", "name": "English (auto)"}],
                "ak": [{
                    "ext": "vtt",
                    "name": "Akan",
                    "url": "https://www.youtube.com/api/timedtext?v=Q8Sq9r50gc0&lang=en&kind=asr&tlang=ak&fmt=vtt",
                }],
            },
            "formats": [
                {
                    "format_id": "18",
                    "ext": "mp4",
                    "height": 360,
                    "vcodec": "avc1.42001E",
                    "acodec": "mp4a.40.2",
                    "filesize": 1000,
                }
            ],
        }
        root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))
        stem = "Multi Lang Video [360p] [Q8Sq9r50gc0]"

        # 1. Hindi succeeds, then Akan (auto-translated, excluded) is rejected cleanly
        #    without touching video/existing files, and direct auto retry on 429 works:
        passed_infos = []
        sub_attempts = []

        def fake_run_once_hi_then_en_429(options, url, passed_info):
            if not options.get("skip_download"):
                (root / f"{stem}.mp4").write_bytes(b"video-bytes")
                return
            passed_infos.append(passed_info is not None)
            langs = options.get("subtitleslangs") or []
            if langs == [r"^hi$"]:
                (root / f"{stem}.hi.srt").write_text("1\n00:00:00,000 --> 00:00:01,000\nNamaste\n", encoding="utf-8")
            else:
                sub_attempts.append(langs)
                (root / f"{stem}.en.srt.part").write_bytes(b"partial")
                (root / f"{stem}.en.srt").write_bytes(b"")
                raise YtdlpDownloadError("ERROR: Unable to download video subtitles for 'en': HTTP Error 429: Too Many Requests")

        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader.SUBTITLE_429_DELAYS", (0, 0)), \
                mock.patch("downloader._run_once", side_effect=fake_run_once_hi_then_en_429):
            res_hi = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=root,
                info=info,
                subtitle_lang="hi",
                subtitle_auto=False,
            )
            self.assertEqual(res_hi.status, "completed")
            self.assertIsNotNone(res_hi.subtitle_path)
            self.assertEqual(res_hi.subtitle_path.name, f"{stem}.hi.srt")

            # Auto-translated track ('ak') is filtered out and cannot be downloaded
            res_ak = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=root,
                info=info,
                subtitle_lang="ak",
                subtitle_auto=True,
            )
            self.assertEqual(res_ak.status, "exists")
            self.assertIsNone(res_ak.subtitle_path)
            self.assertIn("not available", res_ak.subtitle_error)

            passed_infos.clear()
            res_en_429 = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=root,
                info=info,
                subtitle_lang="en",
                subtitle_auto=True,
            )

        self.assertEqual(res_en_429.status, "exists")
        self.assertEqual(res_en_429.file_path, root / f"{stem}.mp4")
        self.assertIsNone(res_en_429.subtitle_path)
        self.assertIn("429", res_en_429.subtitle_error)
        self.assertEqual(len(sub_attempts), 3)
        self.assertTrue(all(passed_infos))
        self.assertTrue((root / f"{stem}.mp4").is_file())
        self.assertTrue((root / f"{stem}.hi.srt").is_file())
        self.assertFalse((root / f"{stem}.en.srt.part").exists())
        self.assertFalse((root / f"{stem}.en.srt").exists())

        # 2. Fresh video download where selected direct subtitle fails with 429:
        #    video still completes and is preserved on disk; GUI reports partial warning
        fresh_root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(fresh_root, ignore_errors=True))

        def fake_fresh_video_sub_429(options, url, passed_info):
            if not options.get("skip_download"):
                (fresh_root / f"{stem}.mp4").write_bytes(b"fresh-video")
                return
            raise YtdlpDownloadError("HTTP Error 429: Too Many Requests")

        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader.SUBTITLE_429_DELAYS", (0, 0)), \
                mock.patch("downloader._run_once", side_effect=fake_fresh_video_sub_429):
            res_fresh = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=fresh_root,
                info=info,
                subtitle_lang="en",
                subtitle_auto=True,
            )
        self.assertEqual(res_fresh.status, "completed")
        self.assertEqual(res_fresh.file_path, fresh_root / f"{stem}.mp4")
        self.assertTrue(res_fresh.file_path.is_file())
        self.assertIsNone(res_fresh.subtitle_path)
        self.assertIn("429", res_fresh.subtitle_error)

        # GUI on_download_done preserves video access & surfaces subtitle warning
        self.window.url = "https://www.youtube.com/watch?v=Q8Sq9r50gc0"
        self.window.summary = downloader.summarize_video(info)
        self.window.info = info
        self.window.download_kind = "video"
        self.window.download_setting = 360
        with mock.patch("gui.notify"), mock.patch("gui.add_history_entry") as hist_add:
            self.window.on_download_done(res_fresh)
        hist_add.assert_called_once()
        self.assertIn("subtitles failed", self.window._status_text)
        self.assertEqual(self.window._status_level, "warning")
        self.assertTrue(self.window.open_button.isVisibleTo(self.window) or self.window.last_folder == fresh_root)

        # 3. Successful retry on 2nd attempt produces valid subtitle file
        retry_calls = []

        def fake_retry_succeeds(options, url, passed_info):
            retry_calls.append(1)
            if len(retry_calls) == 1:
                raise YtdlpDownloadError("HTTP Error 429: Too Many Requests")
            (fresh_root / f"{stem}.en.srt").write_text("1\n00:00:00,000 --> 00:00:01,000\nHello\n", encoding="utf-8")

        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader.SUBTITLE_429_DELAYS", (0, 0)), \
                mock.patch("downloader._run_once", side_effect=fake_retry_succeeds):
            res_retry_ok = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=fresh_root,
                info=info,
                subtitle_lang="en",
                subtitle_auto=True,
            )
        self.assertEqual(len(retry_calls), 2)
        self.assertEqual(res_retry_ok.status, "completed")
        self.assertIsNone(res_retry_ok.subtitle_error)
        self.assertEqual(res_retry_ok.subtitle_path, fresh_root / f"{stem}.en.srt")

        # 4. Cancellation stops subtitle retries immediately and preserves video
        cancel_ev = threading.Event()
        cancel_attempts = []

        def fake_cancel_during_wait(options, url, passed_info):
            cancel_attempts.append(1)
            cancel_ev.set()
            raise YtdlpDownloadError("HTTP Error 429: Too Many Requests")

        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader.SUBTITLE_429_DELAYS", (5, 15)), \
                mock.patch("downloader._run_once", side_effect=fake_cancel_during_wait):
            res_cancelled = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=fresh_root,
                info=info,
                cancel=cancel_ev,
                subtitle_lang="hi",
                subtitle_auto=False,
            )
        self.assertEqual(res_cancelled.status, "cancelled")
        self.assertEqual(len(cancel_attempts), 1)
        self.assertTrue((fresh_root / f"{stem}.mp4").is_file())
        self.assertTrue((fresh_root / f"{stem}.en.srt").is_file())

        # 5. Mixed direct + tlang= formats (e.g. multi-dub video) strip tlang= during download
        mixed_info = {
            **info,
            "automatic_captions": {
                "hi": [
                    {
                        "ext": "srt",
                        "name": "Hindi",
                        "url": "https://www.youtube.com/api/timedtext?v=Q8Sq9r50gc0&lang=en&kind=asr&tlang=hi&fmt=srt",
                    },
                    {
                        "ext": "srt",
                        "name": "Hindi",
                        "url": "https://www.youtube.com/api/timedtext?v=Q8Sq9r50gc0&lang=hi&kind=asr&fmt=srt",
                    },
                ],
            },
        }
        seen_sub_urls = []

        def fake_mixed_dl(options, url, passed_info):
            fmts = (passed_info or {}).get("automatic_captions", {}).get("hi", [])
            seen_sub_urls.extend(f.get("url") for f in fmts)
            (fresh_root / f"{stem}.hi.srt").write_text("1\n00:00:00,000 --> 00:00:01,000\nNamaste\n", encoding="utf-8")

        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader._run_once", side_effect=fake_mixed_dl):
            res_mixed = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=fresh_root,
                info=mixed_info,
                subtitle_lang="hi",
                subtitle_auto=True,
            )
        self.assertIsNone(res_mixed.subtitle_error)
        self.assertEqual(len(seen_sub_urls), 1)
        self.assertNotIn("tlang=", seen_sub_urls[0])

        # 6. Missing/invalid subtitle selection & no-subtitle video handled safely without failing video
        no_sub_info = {**info, "subtitles": {}, "automatic_captions": {}}
        with mock.patch("downloader.shutil.which", return_value="/usr/bin/ffmpeg"), \
                mock.patch("downloader._run_once") as no_sub_run:
            res_missing = downloader.download_video(
                "https://www.youtube.com/watch?v=Q8Sq9r50gc0",
                360,
                output_dir=fresh_root,
                info=no_sub_info,
                subtitle_lang="nonexistent",
                subtitle_auto=False,
            )
            no_sub_run.assert_not_called()
        self.assertEqual(res_missing.status, "exists")
        self.assertIn("not available", res_missing.subtitle_error)

    def test_gui_and_cli_show_subtitle_availability_and_selection(self):
        info = {
            "id": "uiSub123",
            "title": "UI Subtitle Video",
            "uploader": "Creator",
            "duration": 42,
            "subtitles": {"en": [{"ext": "srt", "name": "English"}]},
            "automatic_captions": {
                "en": [{"ext": "vtt", "name": "English"}],
                "de": [{"ext": "vtt", "name": "German"}],
            },
            "formats": [
                {
                    "format_id": "18",
                    "ext": "mp4",
                    "height": 360,
                    "vcodec": "avc1.42001E",
                    "acodec": "mp4a.40.2",
                    "filesize": 1000,
                }
            ],
        }
        # GUI MainWindow compact expandable selector shows availability & distinguishes Manual vs Auto
        summary = downloader.summarize_video(info)
        vid_opts = downloader.video_format_options(info)
        self.window.url = "https://www.youtube.com/watch?v=uiSub123"
        self.window.on_fetched(("video", info, summary, vid_opts, None))
        self.assertFalse(self.window.subtitle_section.isHidden())
        self.assertEqual(self.window.subtitle_count_label.text(), "1 manual · 2 auto")
        self.assertTrue(self.window.subtitle_toggle_btn.isHidden())
        self.assertTrue(self.window.subtitle_drawer.isHidden())
        self.assertTrue(self.window.subtitle_toggle_btn.isEnabled())
        self.assertIn("None (video only)", self.window.subtitle_toggle_btn.text())
        self.assertEqual(self.window.subtitle_list.count(), 4)
        self.assertEqual(self.window.selected_subtitle(), (None, False))

        # Switching to Video + Subtitles reveals trigger and expands drawer with compact rows
        self.window.sub_mode_buttons[gui.SUBTITLE_MODE_VIDEO_WITH_SUBS].click()
        self.assertFalse(self.window.subtitle_toggle_btn.isHidden())
        self.assertFalse(self.window.subtitle_drawer.isHidden())
        self.assertTrue(self.window.subtitle_search_input.isHidden())

        # Toggling manual 'en' and auto 'en' keeps drawer open for multi-selection
        self.window._on_subtitle_item_clicked(self.window.subtitle_list.item(1))
        self.assertEqual(self.window.selected_subtitles(), [("en", False)])
        self.assertEqual(self.window.selected_subtitle(), ("en", False))
        self.assertFalse(self.window.subtitle_drawer.isHidden())
        self.assertIn("Manual", self.window.subtitle_toggle_btn.text())
        self.assertEqual(self.window.subtitle_workflow_mode(), "video_with_subs")

        self.window._on_subtitle_item_clicked(self.window.subtitle_list.item(2))
        self.assertEqual(self.window.selected_subtitles(), [("en", False), ("en", True)])
        self.assertIn("2 subtitles", self.window.subtitle_toggle_btn.text())

        # Clicking row 1 again deselects manual 'en', leaving auto 'en'
        self.window._on_subtitle_item_clicked(self.window.subtitle_list.item(1))
        self.assertEqual(self.window.selected_subtitles(), [("en", True)])

        # Clicking "None (video only)" clears selection and collapses drawer
        self.window._on_subtitle_item_clicked(self.window.subtitle_list.item(0))
        self.assertEqual(self.window.selected_subtitles(), [])
        self.assertTrue(self.window.subtitle_drawer.isHidden())
        self.assertEqual(self.window.subtitle_workflow_mode(), "video_only")

        self.window.select_subtitle("de", True)
        self.assertEqual(self.window.selected_subtitle(), ("de", True))

        # Auto-translated (tlang=) tracks, m3u8_native+tlang= tracks, and HLS duplicates of manual
        # tracks are filtered out cleanly, while direct auto & mixed direct+tlang= tracks remain.
        trans_info = {
            **info,
            "subtitles": {
                "ar": [{"ext": "vtt", "name": "Arabic", "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=ar&fmt=vtt"}],
            },
            "automatic_captions": {
                "ar": [
                    {"ext": "vtt", "protocol": "m3u8_native", "url": "https://manifest.googlevideo.com/api/manifest/hls_timedtext_playlist/x"},
                    {"ext": "srt", "name": "Arabic", "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=hi&kind=asr&tlang=ar&fmt=srt"},
                ],
                "bn": [{
                    "ext": "srt",
                    "name": "Bangla",
                    "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=hi&kind=asr&tlang=bn&fmt=srt",
                }],
                "en": [{
                    "ext": "srt",
                    "name": "English",
                    "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=hi&kind=asr&tlang=en&fmt=srt",
                }],
                "hi": [
                    {
                        "ext": "srt",
                        "name": "Hindi",
                        "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=en&kind=asr&tlang=hi&fmt=srt",
                    },
                    {
                        "ext": "srt",
                        "name": "Hindi",
                        "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=hi&kind=asr&fmt=srt",
                    },
                ],
                "hi-orig": [{
                    "ext": "srt",
                    "name": "Hindi (Original)",
                    "url": "https://www.youtube.com/api/timedtext?v=uiSub123&lang=hi&kind=asr&fmt=srt",
                }],
            },
        }
        trans_tracks = downloader.extract_subtitle_tracks(trans_info)
        self.assertEqual(
            [(t.lang, t.is_auto) for t in trans_tracks],
            [("ar", False), ("hi-orig", True), ("hi", True)],
        )
        self.assertEqual(downloader.subtitle_availability_summary(trans_tracks), "1 manual · 2 auto")
        self.window.on_fetched(("video", trans_info, summary, vid_opts, None))
        self.assertEqual(self.window.subtitle_count_label.text(), "1 manual · 2 auto")
        self.assertEqual(self.window.subtitle_list.count(), 4)
        for row in range(self.window.subtitle_list.count()):
            widget = self.window.subtitle_list.itemWidget(self.window.subtitle_list.item(row))
            if widget.badge_label is not None:
                self.assertIn(widget.badge_label.text(), ("Manual", "Auto"))

        # Long track lists (> 6) enable inline search filtering and empty-match state
        many_info = {
            **info,
            "subtitles": {
                f"l{i}": [{"ext": "srt", "name": f"Lang {i}"}] for i in range(8)
            },
            "automatic_captions": {},
        }
        self.window.on_fetched(("video", many_info, summary, vid_opts, None))
        self.window.sub_mode_buttons[gui.SUBTITLE_MODE_VIDEO_WITH_SUBS].click()
        self.assertFalse(self.window.subtitle_drawer.isHidden())
        self.assertFalse(self.window.subtitle_search_input.isHidden())
        self.assertEqual(self.window.subtitle_list.count(), 9)
        self.window.subtitle_search_input.setText("Lang 3")
        self.assertEqual(self.window.subtitle_list.count(), 1)
        self.window.subtitle_search_input.setText("zzz-nope")
        self.assertEqual(self.window.subtitle_list.count(), 1)
        no_match_w = self.window.subtitle_list.itemWidget(self.window.subtitle_list.item(0))
        self.assertEqual(no_match_w.title_label.text(), "No matching subtitles")

        # Missing/malformed metadata is handled safely
        self.assertEqual(downloader.extract_subtitle_tracks(None), [])
        self.assertEqual(downloader.extract_subtitle_tracks({"subtitles": "bad", "automatic_captions": [1]}), [])

        # Video with no subtitles disables subtitle selector cleanly
        no_sub_info = {**info, "subtitles": {}, "automatic_captions": {}}
        self.window.on_fetched(("video", no_sub_info, summary, vid_opts, None))
        self.assertEqual(self.window.subtitle_count_label.text(), "No subtitles")
        self.assertFalse(self.window.subtitle_toggle_btn.isEnabled())
        self.assertTrue(self.window.subtitle_drawer.isHidden())
        self.assertEqual(self.window.subtitle_toggle_btn.text(), "No subtitles available")
        self.assertEqual(self.window.selected_subtitle(), (None, False))

        # CLI show_quality_table prints subtitle availability & select_subtitle_track picks track
        out = io.StringIO()
        test_console = Console(file=out, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "console", test_console):
            qualities = main.show_quality_table(info, default_quality=360)
        self.assertEqual(qualities, [360])
        self.assertIn("1 manual · 2 auto", out.getvalue())

        with mock.patch.object(main, "console", test_console), \
                mock.patch.object(main, "confirm", return_value=True), \
                mock.patch.object(main, "prompt_line", return_value="en"):
            self.assertEqual(main.select_subtitle_track(info), ("en", False))
        with mock.patch.object(main, "console", test_console), \
                mock.patch.object(main, "confirm", return_value=True), \
                mock.patch.object(main, "prompt_line", return_value="3"):
            self.assertEqual(main.select_subtitle_track(info), ("de", True))

        # CLI run_download reports subtitle failure without dropping saved video
        cli_root = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(cli_root, ignore_errors=True))
        saved_mp4 = cli_root / "UI Subtitle Video [360p] [uiSub123].mp4"
        saved_mp4.write_bytes(b"mp4")
        partial_res = downloader.DownloadResult(
            "completed",
            cli_root,
            saved_mp4.name,
            saved_mp4,
            subtitle_path=None,
            subtitle_error="Too many requests (HTTP 429). Wait a few minutes and try again.",
        )
        buf2 = io.StringIO()
        c2 = Console(file=buf2, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "add_history_entry") as cli_hist, \
                mock.patch.object(main, "notify"):
            ok = main.run_download(
                lambda *a, **kw: partial_res,
                "https://www.youtube.com/watch?v=uiSub123",
                360,
                info,
                kind="video",
                subtitle_lang="de",
                subtitle_auto=True,
            )
        self.assertTrue(ok)
        cli_hist.assert_called_once()
        self.assertIn("Subtitles Failed", buf2.getvalue())

    def test_c11_multi_subtitles_modes_partial_failure_embedding_and_cancellation(self):
        import json
        import shutil
        import subprocess
        from yt_dlp.utils import DownloadError as YtdlpDownloadError

        info = {
            "id": "advSub99",
            "title": "Advanced Subtitles Test",
            "uploader": "Creator",
            "duration": 10,
            "subtitles": {
                "en": [{"ext": "srt", "name": "English"}],
                "es": [{"ext": "vtt", "name": "Spanish"}],
            },
            "automatic_captions": {
                "en": [{"ext": "vtt", "name": "English"}],
                "de": [{"ext": "vtt", "name": "German"}],
                "fr": [{"ext": "vtt", "name": "French"}],
            },
            "formats": [
                {
                    "format_id": "18",
                    "ext": "mp4",
                    "height": 360,
                    "vcodec": "avc1.42001E",
                    "acodec": "mp4a.40.2",
                    "filesize": 2000,
                }
            ],
        }

        # 1. Subtitles Only mode works WITHOUT FFmpeg and WITHOUT downloading/processing video
        sub_only_dir = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(sub_only_dir, ignore_errors=True))

        seen_sub_only_opts = []

        def fake_sub_only_run(options, url, passed_info):
            seen_sub_only_opts.append(dict(options))
            assert options.get("skip_download") is True
            out_dir = Path(options["paths"]["home"])
            stem = "Advanced Subtitles Test [advSub99]"
            langs = options.get("subtitleslangs") or []
            if langs == [r"^en$"] and options.get("writesubtitles"):
                (out_dir / f"{stem}.en.srt").write_text(
                    "1\n00:00:00,000 --> 00:00:01,000\nManual EN\n", encoding="utf-8"
                )
            elif langs == [r"^en$"] and options.get("writeautomaticsub"):
                (out_dir / f"{stem}.en.vtt").write_text(
                    "WEBVTT\n\n00:00:00.000 --> 00:00:01.000\nAuto EN\n", encoding="utf-8"
                )
            elif langs == [r"^fr$"]:
                raise YtdlpDownloadError("HTTP Error 429: Too Many Requests")

        with mock.patch("downloader.shutil.which", return_value=None), \
                mock.patch("downloader.SUBTITLE_429_DELAYS", (0, 0)), \
                mock.patch("downloader._run_once", side_effect=fake_sub_only_run):
            res_sub_only = downloader.download_subtitles(
                "https://www.youtube.com/watch?v=advSub99",
                [("en", False), ("en", True), ("fr", True)],
                output_dir=sub_only_dir,
                info=info,
            )

        self.assertEqual(res_sub_only.status, "completed")
        self.assertEqual(len(seen_sub_only_opts), 5)  # 1 en manual + 1 en auto + 3 fr retries
        self.assertTrue(all(o.get("skip_download") for o in seen_sub_only_opts))
        self.assertEqual(
            sorted(p.name for p in res_sub_only.subtitle_paths),
            [
                "Advanced Subtitles Test [advSub99].en.auto.srt",
                "Advanced Subtitles Test [advSub99].en.srt",
            ],
        )
        self.assertEqual(len(res_sub_only.subtitle_errors), 1)
        self.assertIn("French (fr) · Auto", res_sub_only.subtitle_errors[0][0])
        self.assertIn("429", res_sub_only.subtitle_errors[0][1])
        self.assertFalse((sub_only_dir / "Advanced Subtitles Test [360p] [advSub99].mp4").exists())

        # All tracks failing in Subtitles Only raises DownloadError with separate failures
        with mock.patch("downloader.shutil.which", return_value=None), \
                mock.patch("downloader.SUBTITLE_429_DELAYS", (0, 0)), \
                mock.patch("downloader._run_once", side_effect=YtdlpDownloadError("HTTP Error 403: Forbidden")):
            with self.assertRaises(downloader.DownloadError) as ctx:
                downloader.download_subtitles(
                    "https://www.youtube.com/watch?v=advSub99",
                    [("fr", True), ("de", True)],
                    output_dir=sub_only_dir,
                    info=info,
                )
            self.assertIn("French", str(ctx.exception))
            self.assertIn("German", str(ctx.exception))

        # 2. Real FFmpeg soft-subtitle embedding integration test (embed & both)
        ffmpeg_bin = shutil.which("ffmpeg")
        ffprobe_bin = shutil.which("ffprobe")
        if ffmpeg_bin and ffprobe_bin:
            embed_dir = Path(tempfile.mkdtemp()).resolve()
            self.addCleanup(lambda: __import__("shutil").rmtree(embed_dir, ignore_errors=True))
            sample_mp4 = embed_dir / "Advanced Subtitles Test [360p] [advSub99].mp4"
            subprocess.run(
                [
                    ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                    "-f", "lavfi", "-i", "color=c=black:s=160x90:d=1",
                    "-f", "lavfi", "-i", "anullsrc=r=44100:cl=mono",
                    "-t", "1", "-c:v", "libx264", "-c:a", "aac",
                    str(sample_mp4),
                ],
                check=True,
            )
            base_mp4_bytes = sample_mp4.read_bytes()

            def fake_embed_dl(options, url, passed_info):
                if not options.get("skip_download"):
                    sample_mp4.write_bytes(base_mp4_bytes)
                    return
                out_dir = Path(options["paths"]["home"])
                stem = sample_mp4.stem
                if options.get("writesubtitles"):
                    (out_dir / f"{stem}.en.srt").write_text(
                        "1\n00:00:00,000 --> 00:00:00,900\nManual EN\n", encoding="utf-8"
                    )
                elif options.get("writeautomaticsub"):
                    (out_dir / f"{stem}.en.srt").write_text(
                        "1\n00:00:00,000 --> 00:00:00,900\nAuto EN\n", encoding="utf-8"
                    )

            with mock.patch("downloader._run_once", side_effect=fake_embed_dl):
                res_embed = downloader.download_video(
                    "https://www.youtube.com/watch?v=advSub99",
                    360,
                    output_dir=embed_dir,
                    info=info,
                    subtitles=[("en", False), ("en", True)],
                    subtitle_delivery="embed",
                )
            self.assertEqual(res_embed.status, "completed")
            self.assertEqual(res_embed.subtitle_paths, [])
            self.assertEqual(len(res_embed.embedded_subtitles), 2)
            self.assertIsNone(res_embed.embed_error)
            self.assertFalse((embed_dir / f"{sample_mp4.stem}.en.srt").exists())
            self.assertFalse((embed_dir / f"{sample_mp4.stem}.en.auto.srt").exists())

            probe = subprocess.run(
                [ffprobe_bin, "-v", "error", "-show_streams", "-of", "json", str(sample_mp4)],
                capture_output=True, text=True, check=True,
            )
            streams = json.loads(probe.stdout)["streams"]
            sub_streams = [s for s in streams if s.get("codec_type") == "subtitle"]
            self.assertEqual(len(sub_streams), 2)
            self.assertEqual([s.get("codec_name") for s in sub_streams], ["mov_text", "mov_text"])
            self.assertEqual([s.get("tags", {}).get("language") for s in sub_streams], ["eng", "eng"])

            # "both" saves .srt files AND embeds into MP4
            with mock.patch("downloader._run_once", side_effect=fake_embed_dl):
                res_both = downloader.download_video(
                    "https://www.youtube.com/watch?v=advSub99",
                    360,
                    output_dir=embed_dir,
                    info=info,
                    subtitles=[("en", False), ("en", True)],
                    subtitle_delivery="both",
                )
            self.assertEqual(res_both.status, "completed")
            self.assertEqual(len(res_both.subtitle_paths), 2)
            self.assertEqual(len(res_both.embedded_subtitles), 2)
            self.assertTrue((embed_dir / f"{sample_mp4.stem}.en.srt").is_file())
            self.assertTrue((embed_dir / f"{sample_mp4.stem}.en.auto.srt").is_file())

        # 3. Cancellation mid-multi-track preserves already completed track
        cancel_dir = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(cancel_dir, ignore_errors=True))
        cancel_ev = threading.Event()

        def fake_cancel_second_track(options, url, passed_info):
            out_dir = Path(options["paths"]["home"])
            stem = "Advanced Subtitles Test [advSub99]"
            langs = options.get("subtitleslangs") or []
            if langs == [r"^en$"]:
                (out_dir / f"{stem}.en.srt").write_text("1\n00:00:00,000 --> 00:00:01,000\nOK\n", encoding="utf-8")
                cancel_ev.set()
            else:
                raise AssertionError("Should not run 2nd track after cancel")

        with mock.patch("downloader.shutil.which", return_value=None), \
                mock.patch("downloader._run_once", side_effect=fake_cancel_second_track):
            res_cancel = downloader.download_subtitles(
                "https://www.youtube.com/watch?v=advSub99",
                [("en", False), ("de", True)],
                output_dir=cancel_dir,
                info=info,
                cancel=cancel_ev,
            )
        self.assertEqual(res_cancel.status, "cancelled")
        self.assertEqual(len(res_cancel.subtitle_paths), 1)
        self.assertTrue((cancel_dir / "Advanced Subtitles Test [advSub99].en.srt").is_file())

        # 4. GUI 3-mode workflow (Video Only / Video + Subtitles / Subtitles Only) & delivery pills
        summary = downloader.summarize_video(info)
        vid_opts = downloader.video_format_options(info)
        self.window.url = "https://www.youtube.com/watch?v=advSub99"
        self.window.on_fetched(("video", info, summary, vid_opts, None))
        self.assertEqual(self.window.subtitle_workflow_mode(), "video_only")
        self.assertFalse(self.window.format_list.isHidden())
        self.assertTrue(self.window.subtitle_delivery_row.isHidden())

        self.window._set_subtitle_workflow_mode("video_with_subs")
        self.assertFalse(self.window.subtitle_delivery_row.isHidden())
        self.window.select_subtitles([("en", False), ("en", True)])
        self.assertEqual(self.window.selected_subtitles(), [("en", False), ("en", True)])
        self.window._set_subtitle_delivery("both")
        self.assertEqual(self.window.subtitle_delivery_mode(), "both")

        self.window._set_subtitle_workflow_mode("subtitles_only")
        self.assertTrue(self.window.format_list.isHidden())
        self.assertTrue(self.window.subtitle_delivery_row.isHidden())

        # 5. CLI multi-select, mode selection, and Subtitles Only workflow
        out_cli = io.StringIO()
        c_cli = Console(file=out_cli, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "console", c_cli), \
                mock.patch.object(main, "prompt_line", return_value="en, en:auto, 5"):
            picked = main.select_subtitle_tracks(info)
        self.assertEqual(picked, [("en", False), ("en", True), ("de", True)])

        out_mode = io.StringIO()
        c_mode = Console(file=out_mode, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "console", c_mode), \
                mock.patch.object(main, "show_video_card"), \
                mock.patch.object(main, "select_video_subtitle_mode", return_value="subtitles_only"), \
                mock.patch.object(main, "select_subtitle_tracks", return_value=[("en", False)]), \
                mock.patch.object(main, "confirm", return_value=True), \
                mock.patch.object(main, "offer_open_folder"), \
                mock.patch.object(main, "show_quality_table") as q_tbl, \
                mock.patch.object(main, "run_download", return_value=True) as run_dl:
            main._handle_single_info("video", "https://www.youtube.com/watch?v=advSub99", info)
        q_tbl.assert_not_called()
        run_dl.assert_called_once()
        self.assertEqual(run_dl.call_args.kwargs["kind"], "subtitles")
        self.assertEqual(run_dl.call_args.kwargs["subtitles"], [("en", False)])

    def test_c2_clip_downloads_ffmpeg_verification_gui_and_cancellation(self):
        import json
        import shutil
        import subprocess

        ffmpeg_bin = shutil.which("ffmpeg")
        ffprobe_bin = shutil.which("ffprobe")
        self.assertIsNotNone(ffmpeg_bin, "FFmpeg is required for C2 fixture verification")
        self.assertIsNotNone(ffprobe_bin, "ffprobe is required for C2 fixture verification")

        work = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: shutil.rmtree(work, ignore_errors=True))
        dl_dir = work / "downloads"
        dl_dir.mkdir()
        fixtures = work / "fixtures"
        fixtures.mkdir()

        # 12s MP4 with keyframes every 5s (t=0, 5, 10) + 440Hz AAC audio
        src_mp4 = fixtures / "source.mp4"
        subprocess.run(
            [
                ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "testsrc2=size=320x240:rate=30:duration=12",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=12",
                "-c:v", "libx264", "-g", "150", "-keyint_min", "150", "-sc_threshold", "0",
                "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k",
                str(src_mp4),
            ],
            check=True,
        )

        # 10s MP3 with attached cover art + 10s M4A
        cover_jpg = fixtures / "cover.jpg"
        subprocess.run(
            [
                ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "color=c=red:s=64x64", "-frames:v", "1",
                str(cover_jpg),
            ],
            check=True,
        )
        src_mp3 = fixtures / "source.mp3"
        subprocess.run(
            [
                ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=10",
                "-i", str(cover_jpg), "-map", "0:a", "-map", "1:v",
                "-c:a", "libmp3lame", "-b:a", "192k", "-c:v", "mjpeg",
                "-id3v2_version", "3", "-disposition:v", "attached_pic",
                str(src_mp3),
            ],
            check=True,
        )
        src_m4a = fixtures / "source.m4a"
        subprocess.run(
            [
                ffmpeg_bin, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=10",
                "-c:a", "aac", "-b:a", "128k",
                str(src_m4a),
            ],
            check=True,
        )

        info = {
            "id": "c2Vid12",
            "title": "Clip Fixture Video",
            "uploader": "Creator",
            "duration": 12,
            "subtitles": {"en": [{"ext": "srt", "name": "English"}]},
            "formats": [
                {
                    "format_id": "18",
                    "ext": "mp4",
                    "height": 360,
                    "vcodec": "avc1.42001E",
                    "acodec": "mp4a.40.2",
                    "filesize": src_mp4.stat().st_size,
                },
                {
                    "format_id": "140",
                    "ext": "m4a",
                    "vcodec": "none",
                    "acodec": "mp4a.40.2",
                    "filesize": src_m4a.stat().st_size,
                },
            ],
        }

        class StageRecorder(downloader.Reporter):
            def __init__(self):
                self.stages = []

            def stage(self, text):
                self.stages.append(text)

        def fake_dl(options, url, passed_info):
            out_dir = Path(options["paths"]["home"])
            if options.get("skip_download"):
                stem = options["outtmpl"].removesuffix(".%(ext)s")
                (out_dir / f"{stem}.en.srt").write_text(
                    "1\n00:00:01,000 --> 00:00:02,000\nBefore\n\n"
                    "2\n00:00:04,000 --> 00:00:06,500\nInside\n",
                    encoding="utf-8",
                )
                return
            out_tmpl = options["outtmpl"]
            fmt = options.get("format", "")
            is_audio = options.get("merge_output_format") != "mp4" and "bestaudio" in fmt
            if is_audio:
                ext = "m4a" if "ext=m4a" in fmt else "mp3"
                target = out_dir / out_tmpl.replace("%(ext)s", ext)
                shutil.copy2(src_m4a if ext == "m4a" else src_mp3, target)
            else:
                target = out_dir / out_tmpl.replace("%(ext)s", "mp4")
                shutil.copy2(src_mp4, target)

        def probe_json(path):
            proc = subprocess.run(
                [
                    ffprobe_bin, "-v", "error",
                    "-show_entries", "format=duration:stream=codec_type,codec_name,duration,start_time",
                    "-of", "json", str(path),
                ],
                capture_output=True, text=True, encoding="utf-8", errors="replace", check=True,
            )
            return json.loads(proc.stdout)

        # 1. Backward-compatible full download + isolation from clipped outputs
        with mock.patch("downloader._run_once", side_effect=fake_dl):
            full_res = downloader.download_video(
                "https://www.youtube.com/watch?v=c2Vid12",
                360,
                output_dir=dl_dir,
                info=info,
            )
        self.assertEqual(full_res.status, "completed")
        full_bytes = full_res.file_path.read_bytes()

        # 2. Keyframe-aligned stream copy (00:05 -> 00:09, keyframe at 5.0s)
        rec_copy = StageRecorder()
        with mock.patch("downloader._run_once", side_effect=fake_dl):
            copy_res = downloader.download_video(
                "https://www.youtube.com/watch?v=c2Vid12",
                360,
                output_dir=dl_dir,
                info=info,
                reporter=rec_copy,
                start_time="00:05",
                end_time="00:09",
            )
        self.assertEqual(copy_res.status, "completed")
        self.assertIn("00m05s-00m09s", copy_res.filename)
        self.assertTrue(any("stream copy" in s for s in rec_copy.stages))
        self.assertEqual(full_res.file_path.read_bytes(), full_bytes)
        p_copy = probe_json(copy_res.file_path)
        self.assertAlmostEqual(float(p_copy["format"]["duration"]), 4.0, delta=0.35)
        copy_streams = {s["codec_type"]: s for s in p_copy["streams"]}
        self.assertIn("video", copy_streams)
        self.assertIn("audio", copy_streams)
        self.assertLess(
            abs(float(copy_streams["video"]["duration"]) - float(copy_streams["audio"]["duration"])),
            0.25,
        )

        # 3. Mid-GOP accurate re-encode (00:03 -> 00:07, keyframe at 0.0s -> must re-encode to ~4.0s)
        rec_reenc = StageRecorder()
        with mock.patch("downloader._run_once", side_effect=fake_dl):
            reenc_res = downloader.download_video(
                "https://www.youtube.com/watch?v=c2Vid12",
                360,
                output_dir=dl_dir,
                info=info,
                reporter=rec_reenc,
                start_time="00:03",
                end_time="00:07",
            )
        self.assertEqual(reenc_res.status, "completed")
        self.assertTrue(any("accurate re-encode" in s for s in rec_reenc.stages))
        p_reenc = probe_json(reenc_res.file_path)
        self.assertAlmostEqual(float(p_reenc["format"]["duration"]), 4.0, delta=0.25)
        reenc_streams = {s["codec_type"]: s for s in p_reenc["streams"]}
        self.assertAlmostEqual(float(reenc_streams["video"]["duration"]), 4.0, delta=0.25)
        self.assertAlmostEqual(float(reenc_streams["audio"]["duration"]), 4.0, delta=0.25)

        # Repeating same clip detects existing clip without overwriting
        with mock.patch("downloader._run_once") as no_dl:
            dup_res = downloader.download_video(
                "https://www.youtube.com/watch?v=c2Vid12",
                360,
                output_dir=dl_dir,
                info=info,
                start_time="00:03",
                end_time="00:07",
            )
        self.assertEqual(dup_res.status, "exists")
        no_dl.assert_not_called()

        # 4. Audio clipping (MP3 with cover art & Original M4A)
        with mock.patch("downloader._run_once", side_effect=fake_dl):
            mp3_clip = downloader.download_audio(
                "https://www.youtube.com/watch?v=c2Vid12",
                192,
                output_dir=dl_dir,
                info=info,
                start_time="00:02",
                end_time="00:06",
            )
            m4a_clip = downloader.download_audio(
                "https://www.youtube.com/watch?v=c2Vid12",
                "original",
                output_dir=dl_dir,
                info=info,
                start_time="00:02",
                end_time="00:06",
            )
        self.assertEqual(mp3_clip.status, "completed")
        self.assertEqual(m4a_clip.status, "completed")
        p_mp3 = probe_json(mp3_clip.file_path)
        self.assertAlmostEqual(float(p_mp3["format"]["duration"]), 4.0, delta=0.25)
        self.assertTrue(any(s["codec_type"] == "audio" for s in p_mp3["streams"]))
        p_m4a = probe_json(m4a_clip.file_path)
        self.assertAlmostEqual(float(p_m4a["format"]["duration"]), 4.0, delta=0.25)

        # 5. Video + Subtitles clipping trims & embeds SRT cues aligned to clip
        with mock.patch("downloader._run_once", side_effect=fake_dl):
            sub_clip = downloader.download_video(
                "https://www.youtube.com/watch?v=c2Vid12",
                360,
                output_dir=dl_dir,
                info=info,
                subtitles=[("en", False)],
                subtitle_delivery="both",
                start_time="00:03",
                end_time="00:08",
            )
        self.assertEqual(sub_clip.status, "completed")
        self.assertEqual(len(sub_clip.subtitle_paths), 1)
        srt_text = sub_clip.subtitle_paths[0].read_text(encoding="utf-8")
        self.assertNotIn("Before", srt_text)
        self.assertIn("00:00:01,000 --> 00:00:03,500\nInside", srt_text)
        p_sub_clip = probe_json(sub_clip.file_path)
        self.assertTrue(any(s.get("codec_name") == "mov_text" for s in p_sub_clip["streams"]))

        # 6. Unknown source duration at request time + actual source shorter than range fails safely
        unknown_dur_info = {k: v for k, v in info.items() if k != "duration"}
        with mock.patch("downloader._run_once", side_effect=fake_dl):
            with self.assertRaises(downloader.DownloadError) as ctx:
                downloader.download_video(
                    "https://www.youtube.com/watch?v=c2Vid12",
                    360,
                    output_dir=dl_dir,
                    info=unknown_dur_info,
                    start_time="00:20",
                    end_time="00:25",
                )
        self.assertIn("duration", str(ctx.exception).lower())
        self.assertFalse(any("00m20s" in p.name or ".zardit_clip_" in p.name for p in dl_dir.iterdir()))

        # 7. Cancellation cleans up temp files
        cancel_ev = threading.Event()
        cancel_ev.set()
        res_pre_cancel = downloader.download_video(
            "https://www.youtube.com/watch?v=c2Vid12",
            360,
            output_dir=dl_dir,
            info=info,
            cancel=cancel_ev,
            start_time="00:01",
            end_time="00:04",
        )
        self.assertEqual(res_pre_cancel.status, "cancelled")

        # 8. Desktop GUI clip inputs, validation, visibility, and download invocation
        summary = downloader.summarize_video(info)
        vid_opts = downloader.video_format_options(info)
        self.window.url = "https://www.youtube.com/watch?v=c2Vid12"
        self.window.on_fetched(("video", info, summary, vid_opts, None))
        self.assertFalse(self.window.clip_section.isHidden())
        self.assertEqual(self.window.clip_summary_label.text(), "Full length")
        self.assertTrue(self.window.download_button.isEnabled())

        # Invalid range disables download & shows inline error
        self.window.clip_start_input.setText("00:10")
        self.window.clip_end_input.setText("00:05")
        self.assertEqual(self.window.clip_summary_label.text(), "Invalid range")
        self.assertFalse(self.window.clip_error_label.isHidden())
        self.assertFalse(self.window.download_button.isEnabled())

        # Out-of-duration end time rejected
        self.window.clip_start_input.setText("00:02")
        self.window.clip_end_input.setText("00:20")
        self.assertFalse(self.window.download_button.isEnabled())

        # Valid range enables download & shows clip duration
        self.window.clip_start_input.setText("00:03")
        self.window.clip_end_input.setText("00:07")
        self.assertEqual(self.window.clip_summary_label.text(), "Clip: 00:04 (00:03 → 00:07)")
        self.assertTrue(self.window.clip_error_label.isHidden())
        self.assertTrue(self.window.download_button.isEnabled())

        # Subtitles Only hides clip section; Audio shows it; Image hides it
        self.window._set_subtitle_workflow_mode("subtitles_only")
        self.assertTrue(self.window.clip_section.isHidden())
        self.window._set_subtitle_workflow_mode("video_only")
        self.assertFalse(self.window.clip_section.isHidden())
        self.window.audio_radio.setChecked(True)
        self.assertFalse(self.window.clip_section.isHidden())
        self.window.image_radio.setChecked(True)
        self.assertTrue(self.window.clip_section.isHidden())
        self.window.video_radio.setChecked(True)

        # start_download forwards clip start/end to download_video
        with mock.patch("gui.download_video", return_value=downloader.DownloadResult("cancelled", dl_dir)) as dv_mock:
            self.window.start_task = lambda fn: SimpleNamespace(
                message=SimpleNamespace(connect=lambda *_: None),
                stage=SimpleNamespace(connect=lambda *_: None),
                playlist_item=SimpleNamespace(connect=lambda *_: None),
                progress=SimpleNamespace(connect=lambda *_: None),
                progress_done=SimpleNamespace(connect=lambda *_: None),
                done=SimpleNamespace(connect=lambda *_: None),
                failed=SimpleNamespace(connect=lambda *_: None),
                start=lambda: fn(SimpleNamespace()),
            )
            self.window.start_download()
        dv_mock.assert_called_once()
        self.assertEqual(dv_mock.call_args.kwargs["start_time"], "00:03")
        self.assertEqual(dv_mock.call_args.kwargs["end_time"], "00:07")

        # Clear resets inputs
        self.window._clear_clip_range()
        self.assertEqual(self.window.clip_start_input.text(), "")
        self.assertEqual(self.window.clip_end_input.text(), "")
        self.assertEqual(self.window.clip_summary_label.text(), "Full length")

    def test_playlist_and_carousel_selection_memory_and_safety(self):
        pl_url = "https://www.youtube.com/playlist?list=PL_TEST_MEM"
        entries = [
            {"id": f"vid_{i}", "title": f"Episode {i}", "url": f"https://www.youtube.com/watch?v=vid_{i}"}
            for i in range(1, 6)
        ]
        playlist = downloader.PlaylistInfo(title="Mem Playlist", entries=entries)

        self.window.url = pl_url
        self.window.on_fetched(("playlist", playlist, None))
        self.assertEqual(self.window.checked_count(), 5)

        # Edit range to partial selection and finish edit
        self.window.range_input.setText("1-2, 4")
        self.window.on_range_edited("1-2, 4")
        self.window._save_current_playlist_selection()
        self.assertEqual(self.window.checked_count(), 3)

        # Re-fetch same playlist via watch?v=...&list=... -> restores 1-2, 4 and shows cue
        self.window.url = "https://m.youtube.com/watch?v=vid_1&list=PL_TEST_MEM&si=track"
        self.window.on_fetched(("playlist", playlist, None))
        self.assertEqual(self.window.checked_count(), 3)
        self.assertEqual(self.window.range_input.text(), "1-2, 4")
        self.assertIn("Restored previous selection (3 of 5)", self.window.status_label.text())

        # Selecting None does NOT overwrite saved selection with 0 items
        self.window.select_no_videos()
        self.assertEqual(self.window.checked_count(), 0)
        self.window.on_fetched(("playlist", playlist, None))
        self.assertEqual(self.window.checked_count(), 3)

        # Selecting All clears saved entry so next fetch starts with all checked
        self.window.select_all_videos()
        self.assertEqual(self.window.checked_count(), 5)
        self.window.on_fetched(("playlist", playlist, None))
        self.assertEqual(self.window.checked_count(), 5)
        self.assertEqual(self.window.range_input.text(), "")
        self.assertTrue(self.window.status_banner.isHidden())

        # Carousel selection persists across window instances
        carousel_url = "https://www.instagram.com/p/C_MEM_123/?igsh=abc"
        carousel = downloader.PlaylistInfo(
            title="IG Carousel",
            entries=[
                {"id": "C_MEM_123_1", "title": "Slide 1", "_zardit_media_kind": "image", "image_url": "https://cdn.example.com/1.jpg"},
                {"id": "C_MEM_123_2", "title": "Slide 2", "_zardit_media_kind": "image", "image_url": "https://cdn.example.com/2.jpg"},
                {"id": "C_MEM_123_3", "title": "Slide 3", "_zardit_media_kind": "image", "image_url": "https://cdn.example.com/3.jpg"},
            ],
        )
        self.window.url = carousel_url
        self.window.on_fetched(("playlist", carousel, None))
        self.window.playlist_list.item(1).setCheckState(Qt.CheckState.Unchecked)
        self.assertEqual(self.window.checked_count(), 2)
        self.assertEqual(self.window.range_input.text(), "1, 3")

        new_win = gui.MainWindow()
        self.addCleanup(new_win.close)
        new_win.url = "https://instagram.com/p/C_MEM_123"
        new_win.on_fetched(("playlist", carousel, None))
        self.assertEqual(new_win.checked_count(), 2)
        self.assertEqual(new_win.range_input.text(), "1, 3")

    def test_gui_precomputed_audio_and_concurrency_settings(self):
        sample_info = {
            "id": "g1",
            "title": "Sample Video",
            "duration": 100,
            "thumbnail": "https://cdn.example.com/thumb.jpg",
            "formats": [
                {"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "h264", "acodec": "aac", "filesize": 1000},
                {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "filesize": 500},
            ],
        }
        with mock.patch.object(gui, "load_thumbnail", return_value=b""), \
                mock.patch("downloader._probe_stream_size", return_value=None):
            packaged = gui._package_single_or_carousel(sample_info)

        self.assertEqual(len(packaged), 5)
        self.assertIn("_zardit_audio_options", packaged[1])

        self.window.on_fetched(packaged)
        with mock.patch.object(gui, "audio_format_options", side_effect=AssertionError("Should use precomputed audio options")):
            self.window.audio_radio.setChecked(True)
            self.window.populate_quality()
        self.assertGreaterEqual(self.window.format_list.count(), 1)

        pc_combo = self.window.playlist_concurrency_combo
        fc_combo = self.window.fragment_concurrency_combo
        idx_p = pc_combo.findData(3)
        idx_f = fc_combo.findData(8)
        self.assertGreaterEqual(idx_p, 0)
        self.assertGreaterEqual(idx_f, 0)
        pc_combo.setCurrentIndex(idx_p)
        fc_combo.setCurrentIndex(idx_f)
        self.assertEqual(config.get_playlist_concurrency(), 3)
        self.assertEqual(config.get_fragment_concurrency(), 8)

    def test_settings_page_responsive_layout_and_compact_dropdowns(self):
        self.window.resize(420, 520)
        self.window.show_page("settings")
        self.window.show()
        self.app.processEvents()

        self.assertTrue(self.window._is_narrow)
        self.assertLessEqual(self.window.settings_page.minimumSizeHint().width(), 420)
        self.assertTrue(self.window.settings_daily_label.wordWrap())
        self.assertLessEqual(
            self.window.settings_daily_label.geometry().right(),
            self.window.settings_page.width(),
        )
        # Actions stack cleanly full-width (1x4) at narrow widths
        idx_about = self.window.settings_actions_grid.indexOf(self.window.about_button)
        r_a, c_a, _, _ = self.window.settings_actions_grid.getItemPosition(idx_about)
        self.assertEqual((r_a, c_a), (3, 0))
        # Defaults stack cleanly (label above combo) at narrow widths
        idx_fc = self.window.settings_defaults_grid.indexOf(self.window.fragment_concurrency_combo)
        r_fc, c_fc, _, _ = self.window.settings_defaults_grid.getItemPosition(idx_fc)
        self.assertEqual((r_fc, c_fc), (7, 0))

        # Standard desktop (1120x740) keeps scale=1.0, 220px sidebar, and full-width audio/fragment rows.
        self.window.resize(1120, 740)
        self.app.processEvents()
        self.assertFalse(self.window._is_narrow)
        self.assertEqual(self.window._ui_scale, 1.0)
        self.assertEqual(self.window.sidebar_rail.width(), 220)
        self.assertEqual(
            self.window.settings_defaults_grid.getItemPosition(idx_fc)[:2],
            (5, 0),
        )
        idx_ab = self.window.settings_defaults_grid.indexOf(self.window.default_audio_combo)
        self.assertEqual(
            self.window.settings_defaults_grid.getItemPosition(idx_ab),
            (1, 0, 1, 2),
        )
        self.assertGreater(self.window.default_audio_combo.width(), self.window.default_video_combo.width())
        self.assertGreater(self.window.fragment_concurrency_combo.width(), self.window.playlist_concurrency_combo.width())

        # Widescreen (1400x900) switches to balanced 2x2 Settings grid and scales up cleanly.
        self.window.resize(1400, 900)
        self.app.processEvents()
        self.assertAlmostEqual(self.window._ui_scale, 1.12, places=2)
        idx_ab = self.window.settings_defaults_grid.indexOf(self.window.default_audio_combo)
        idx_vq = self.window.settings_defaults_grid.indexOf(self.window.default_video_combo)
        idx_pc = self.window.settings_defaults_grid.indexOf(self.window.playlist_concurrency_combo)
        idx_fc = self.window.settings_defaults_grid.indexOf(self.window.fragment_concurrency_combo)
        self.assertEqual(self.window.settings_defaults_grid.getItemPosition(idx_ab), (1, 0, 1, 1))
        self.assertEqual(self.window.settings_defaults_grid.getItemPosition(idx_vq), (1, 1, 1, 1))
        self.assertEqual(self.window.settings_defaults_grid.getItemPosition(idx_pc), (3, 0, 1, 1))
        self.assertEqual(self.window.settings_defaults_grid.getItemPosition(idx_fc), (3, 1, 1, 1))
        self.assertEqual(len(self.window.accent_buttons), len(theme.ACCENT_MODES))
        self.assertEqual(theme.get_saved_accent(), "red")
        self.window.set_accent_mode("teal")
        self.assertEqual(theme.get_saved_accent(), "teal")
        self.assertTrue(self.window.accent_buttons["teal"].isChecked())

    def test_narrow_history_and_downloader_layout_no_clipping(self):
        from PySide6.QtCore import QBuffer, QIODevice
        from PySide6.QtGui import QColor, QImage

        img = QImage(32, 18, QImage.Format.Format_RGB32)
        img.fill(QColor("#E63946"))
        buf = QBuffer()
        buf.open(QIODevice.OpenModeFlag.WriteOnly)
        img.save(buf, "PNG")
        png_bytes = bytes(buf.data())

        media_dir = Path(self.temporary.name).resolve() / "media_narrow"
        media_dir.mkdir(parents=True, exist_ok=True)
        for idx, title in enumerate((
            "Everything YOU NEED Before Doomsday!",
            "SuperLongNoSpaceTitleWithoutBreaks_" + ("X" * 32),
        )):
            target = media_dir / f"Clip_{idx}.mp4"
            if idx == 0:
                target.write_bytes(b"video-bytes")
            history.add_history_entry(
                title=title,
                file_path=target,
                kind="video",
                quality=f"{240 - idx * 100}p MP4",
                platform="YouTube",
                channel="ComicVerse",
                video_id=f"nar{idx}",
                thumbnail_bytes=png_bytes,
            )

        self.window.resize(420, 460)
        self.window.show_page("history")
        self.window.show()
        self.app.processEvents()

        self.assertTrue(self.window._is_narrow)
        self.assertEqual(self.window.history_scroll.verticalScrollBar().value(), 0)
        toolbar = self.window.history_page_layout.itemAt(0).widget()
        hp_w = self.window.history_page.minimumSizeHint().width()
        vp_hist = self.window.history_scroll.viewport().width()
        self.assertLessEqual(
            hp_w,
            vp_hist,
            f"history_page={hp_w} > vp={vp_hist} "
            f"(toolbar={toolbar.minimumSizeHint().width()}, list={self.window.history_list.minimumSizeHint().width()})",
        )
        self.assertGreaterEqual(toolbar.geometry().top(), 0)
        self.assertLessEqual(
            self.window.clear_history_button.mapTo(
                self.window, self.window.clear_history_button.rect().bottomRight()
            ).x(),
            self.window.width(),
        )
        for key, btn in self.window.history_filter_buttons.items():
            self.assertLessEqual(
                btn.mapTo(self.window, btn.rect().bottomRight()).x(),
                self.window.width(),
                f"History filter '{key}' clipped horizontally",
            )
        from PySide6.QtCore import QPoint

        for i in range(self.window.history_list.count()):
            row_w = self.window.history_list.itemWidget(self.window.history_list.item(i))
            self.assertTrue(row_w._narrow)
            self.assertLessEqual(
                row_w.actions_widget.mapTo(
                    self.window, row_w.actions_widget.rect().bottomRight()
                ).x(),
                self.window.width(),
            )
            if row_w._missing_badge is not None:
                self.assertEqual(row_w._missing_badge.text(), "File missing from disk")
                self.assertGreaterEqual(
                    row_w._missing_badge.mapTo(row_w, QPoint(0, 0)).y(),
                    row_w._title.mapTo(row_w, QPoint(0, 0)).y(),
                )
        # Narrow filter bar fills row 0 (3x2-span) and row 1 (2x3-span) symmetrically.
        subs_btn = self.window.history_filter_buttons["subtitles"]
        audio_btn = self.window.history_filter_buttons["audio"]
        self.assertGreater(subs_btn.width(), audio_btn.width())

        # Wide screen shows aligned table header and places Size, Saved, and Actions horizontally.
        self.window.resize(1400, 900)
        self.app.processEvents()
        row0 = self.window.history_list.itemWidget(self.window.history_list.item(0))
        self.assertFalse(row0._narrow)
        self.assertTrue(self.window.history_table_header.isVisible())
        self.assertTrue(row0._size_label.isVisible())
        self.assertTrue(row0._date_label.isVisible())
        self.assertEqual(
            row0._size_label.mapTo(row0, QPoint(0, 0)).y() + row0._size_label.height() // 2,
            row0._date_label.mapTo(row0, QPoint(0, 0)).y() + row0._date_label.height() // 2,
        )

        # Downloader page with all option/downloading sections visible at 420x460 stays unclipped.
        self.window.resize(420, 460)
        self.window.show_page("downloader")
        self.window.card.show()
        self.window.options.show()
        self.window.clip_section.show()
        self.window.subtitle_section.show()
        self.window.subtitle_delivery_row.show()
        self.window.playlist_options.show()
        self.window.progress_box.show()
        self.window.item_label.setText("Downloading_" + ("Z" * 60))
        self.window.status_banner.show()
        self.window.diagnostics_button.show()
        self.window.skeleton_card.show()
        self.app.processEvents()

        vp_w = self.window.scroll_area.viewport().width()
        cw = self.window.scroll_area.widget()
        self.window._invalidate_layout_tree(cw)
        self.app.processEvents()
        def _wide_sections():
            return [
                f"{label}={ch.minimumSizeHint().width()}"
                for label, ch in (
                    ("url_card", self.window.url_card),
                    ("hero_card", self.window.hero_card),
                    ("skeleton_card", self.window.skeleton_card),
                    ("card", self.window.card),
                    ("options", self.window.options),
                    ("format_section", self.window.format_section),
                    ("clip_section", self.window.clip_section),
                    ("subtitle_section", self.window.subtitle_section),
                    ("playlist_options", self.window.playlist_options),
                    ("progress_box", self.window.progress_box),
                    ("status_banner", self.window.status_banner),
                )
                if ch.isVisible() and ch.minimumSizeHint().width() > 300
            ]

        cw_w = cw.minimumSizeHint().width()
        self.assertLessEqual(
            cw_w,
            vp_w,
            f"scroll_content={cw_w} > vp={vp_w}; narrow={self.window._is_narrow}; wide={_wide_sections()}",
        )
        self.assertLessEqual(self.window.skeleton_card.minimumSizeHint().width(), vp_w)

        # Wide-metric fallback fonts (matching Windows offscreen metrics) must still fit 420px.
        saved_qss = self.window.styleSheet()
        try:
            self.window.setStyleSheet(
                saved_qss
                + '\nQWidget { font-family: "Courier New", "DejaVu Sans Mono", monospace; }'
            )
            self.window._invalidate_layout_tree(cw)
            self.app.processEvents()
            cw_wide_w = cw.minimumSizeHint().width()
            self.assertLessEqual(
                cw_wide_w,
                vp_w,
                f"Wide-font narrow overflow: scroll_content={cw_wide_w} > vp={vp_w}; wide={_wide_sections()}",
            )
        finally:
            self.window.setStyleSheet(saved_qss)
            self.window._invalidate_layout_tree(cw)
            self.app.processEvents()

    def test_desktop_redesign_frameless_sidebar_split_scroll_and_order(self):
        # Native OS window chrome (resizable, no FramelessWindowHint)
        self.assertFalse(bool(self.window.windowFlags() & gui.Qt.WindowType.FramelessWindowHint))
        self.assertTrue(bool(self.window.windowFlags() & gui.Qt.WindowType.Window))
        self.assertLessEqual(self.window.minimumWidth(), 420)

        # Sidebar collapses to narrow top nav below 680px and restores at >= 680px
        self.window.show()
        self.window.resize(480, 560)
        self.app.processEvents()
        self.assertTrue(self.window._is_sidebar_collapsed)
        self.assertFalse(self.window.sidebar_rail.isVisible())
        self.assertTrue(self.window.narrow_nav_bar.isVisible())

        self.window.resize(1080, 680)
        self.app.processEvents()
        self.assertFalse(self.window._is_sidebar_collapsed)
        self.assertTrue(self.window.sidebar_rail.isVisible())
        self.assertFalse(self.window.narrow_nav_bar.isVisible())

        # Settings & Downloader scale up and utilize maximized width cleanly without huge side gutters
        self.window.show_page("settings")
        self.window.resize(1920, 1080)
        self.app.processEvents()
        self.assertGreaterEqual(self.window._ui_scale, 1.2)
        self.assertGreaterEqual(self.window.sidebar_rail.width(), 260)
        self.assertGreaterEqual(self.window.ig_button.height(), 84)
        self.assertGreaterEqual(self.window.download_button.height(), 54)
        self.assertGreaterEqual(self.window.settings_container.width(), 1400)
        idx_ab = self.window.settings_defaults_grid.indexOf(self.window.default_audio_combo)
        idx_fc = self.window.settings_defaults_grid.indexOf(self.window.fragment_concurrency_combo)
        self.assertEqual(self.window.settings_defaults_grid.getItemPosition(idx_ab), (1, 0, 1, 1))
        self.assertEqual(self.window.settings_defaults_grid.getItemPosition(idx_fc), (3, 1, 1, 1))
        self.assertEqual(theme.build_qt_stylesheet("dark", scale=1.0), theme.build_qt_stylesheet("dark"))
        scaled_qss = theme.build_qt_stylesheet("dark", scale=1.24)
        self.assertRegex(scaled_qss, r"QWidget\s*\{[^}]*font-size:\s*16px;")
        self.assertRegex(theme.build_qt_stylesheet("dark"), r"QWidget\s*\{[^}]*font-size:\s*13px;")
        self.window.show_page("downloader")
        self.app.processEvents()
        self.assertGreaterEqual(self.window.url_card.width(), 1500)
        # Returning to idle must never violently shrink a 1920x1080 window down to 620px
        self.window.set_state("idle")
        self.app.processEvents()
        self.assertGreaterEqual(self.window.height(), 1000)
        # Quick launch tiles stay balanced rounded cards (never flat stretched pancakes)
        tile0 = self.window.platform_tiles[0]
        self.assertLessEqual(tile0.width(), 170)
        self.assertGreaterEqual(tile0.height(), 120)
        self.assertLessEqual(tile0.width() / max(1, tile0.height()), 1.6)
        self.window.resize(1120, 740)
        self.app.processEvents()
        self.assertEqual(self.window._ui_scale, 1.0)
        self.assertEqual(self.window.sidebar_rail.width(), 220)
        self.window.resize(1080, 680)
        self.app.processEvents()

        # Fetching hides redundant progress_box and info status_banner; cancel updates fetch_busy_btn
        self.window.set_state("fetching")
        self.window.show_status("Fetching media info…", "info")
        self.assertTrue(self.window.progress_box.isHidden())
        self.assertTrue(self.window.status_banner.isHidden())
        self.window.cancel_download()
        self.assertFalse(self.window.fetch_busy_btn.isEnabled())
        self.assertEqual(self.window.fetch_busy_btn.text(), "Cancelling…")

        # Fetched video activates 2-col split-scroll at 1080x680 with Subtitle section BEFORE Clip range
        info = {
            "id": "splitTest1",
            "title": "Split Scroll Studio Verification",
            "uploader": "Creator",
            "duration": 240,
            "subtitles": {"en": [{"ext": "srt", "name": "English"}]},
            "formats": [
                {"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "h264", "acodec": "aac", "filesize": 1000},
            ],
        }
        summary = downloader.summarize_video(info)
        vid_opts = downloader.video_format_options(info)
        self.window.on_fetched(("video", info, summary, vid_opts, None))
        self.app.processEvents()

        self.assertTrue(self.window._split_2col)
        self.assertEqual(
            self.window.scroll_area.verticalScrollBarPolicy(),
            gui.Qt.ScrollBarPolicy.ScrollBarAlwaysOff,
        )
        self.assertEqual(
            self.window.options_scroll.verticalScrollBarPolicy(),
            gui.Qt.ScrollBarPolicy.ScrollBarAsNeeded,
        )
        fmt_lay = self.window.format_section.layout()
        idx_list = fmt_lay.indexOf(self.window.format_list)
        idx_sub = fmt_lay.indexOf(self.window.subtitle_section)
        idx_clip = fmt_lay.indexOf(self.window.clip_section)
        self.assertLess(idx_list, idx_sub)
        self.assertLess(idx_sub, idx_clip)

        # Subtitles Only CTA accuracy
        self.window._set_subtitle_workflow_mode(gui.SUBTITLE_MODE_SUBTITLES_ONLY, resize=False)
        self.assertEqual(self.window.download_button.text(), "Choose subtitles")
        self.assertFalse(self.window.download_button.isEnabled())
        self.window._selected_subtitles = [("en", False)]
        self.window.update_download_button()
        self.assertEqual(self.window.download_button.text(), "Download 1 .srt")
        self.assertTrue(self.window.download_button.isEnabled())
        self.window._set_subtitle_workflow_mode(gui.SUBTITLE_MODE_VIDEO_ONLY, resize=False)

        # Progress updates drive the inline sidebar transfer card & disable right CTA
        self.window.set_state("downloading")
        self.assertFalse(self.window.progress_box.isHidden())
        self.assertFalse(self.window.cancel_button.isHidden())
        self.assertEqual(self.window.download_button.text(), "Downloading…")
        self.assertFalse(self.window.download_button.isEnabled())
        self.window.on_progress(500, 1000, 1024, 2)
        self.assertFalse(self.window.sidebar_transfer_card.isHidden())
        self.assertEqual(self.window.sidebar_transfer_pct.text(), "50%")
        # Post-processing stage labels surface inside the left progress card
        self.window.on_stage("Merging with FFmpeg…")
        self.assertEqual(self.window.progress_title_lbl.text(), "Merging with FFmpeg…")
        self.window.on_progress_done()
        self.assertTrue(self.window.sidebar_transfer_card.isHidden())

        # Accent switch updates existing selected FormatRowWidget radio dot color immediately
        self.window.set_accent_mode("teal")
        row_w0 = self.window.format_list.itemWidget(self.window.format_list.item(0))
        self.assertEqual(row_w0.radio_dot._accent.name().lower(), theme.ACCENT_PRESETS["teal"]["hex"].lower())
        self.window.set_accent_mode("red")

        # Accent CSS injection reflects persisted preset
        qss_teal = theme.build_qt_stylesheet("dark", accent="teal")
        self.assertIn(theme.ACCENT_PRESETS["teal"]["hex"], qss_teal)
        qss_default = theme.build_qt_stylesheet("dark")
        self.assertIn(theme.ACCENT_PRESETS["red"]["hex"], qss_default)

        # Animated shimmer skeleton timer runs while fetching and stops when hidden
        self.window.set_state("fetching")
        self.app.processEvents()
        self.assertTrue(self.window.skeleton_card._shimmer_timer.isActive())
        self.window.set_state("ready")
        self.app.processEvents()
        self.assertFalse(self.window.skeleton_card._shimmer_timer.isActive())

        # Single-line FormatRowWidget stays compact & clip inputs stay tight
        row_item = self.window.format_list.item(0)
        self.assertLessEqual(row_item.sizeHint().height(), 46)
        self.assertLessEqual(self.window.clip_start_input.width(), 90)
        self.assertLessEqual(self.window.clip_end_input.width(), 90)

        # InstagramAccessDialog reserves generous vertical height for Tab 1 (Offline Source)
        ig_dlg = gui.InstagramAccessDialog(self.window)
        ig_dlg.show()
        self.app.processEvents()
        ig_dlg._switch_tab(1)
        self.app.processEvents()
        self.assertGreaterEqual(ig_dlg.height(), 520)
        self.assertGreaterEqual(ig_dlg.source_text.height(), 160)
        ig_dlg.close()


    def test_subtitle_drawer_toggle_preserves_window_height_and_video_only_hides_controls(self):
        info = {
            "id": "winSize1",
            "title": "Responsive Window Test",
            "uploader": "Creator",
            "duration": 180,
            "subtitles": {"en": [{"ext": "srt", "name": "English"}]},
            "automatic_captions": {"bn": [{"ext": "vtt", "name": "Bangla"}]},
            "formats": [
                {"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "h264", "acodec": "aac", "filesize": 1000},
            ],
        }
        summary = downloader.summarize_video(info)
        vid_opts = downloader.video_format_options(info)

        # Simulated half-screen tiled tall window (must never shrink/cut from bottom on close)
        self.window.resize(740, 960)
        self.window.show()
        self.window.on_fetched(("video", info, summary, vid_opts, None))
        self.app.processEvents()

        self.assertEqual(self.window.subtitle_workflow_mode(), gui.SUBTITLE_MODE_VIDEO_ONLY)
        self.assertTrue(self.window.subtitle_toggle_btn.isHidden())
        self.assertTrue(self.window.subtitle_drawer.isHidden())
        self.assertTrue(self.window.subtitle_delivery_row.isHidden())

        tall_height = self.window.height()
        self.window.sub_mode_buttons[gui.SUBTITLE_MODE_VIDEO_WITH_SUBS].click()
        self.app.processEvents()
        self.assertFalse(self.window.subtitle_toggle_btn.isHidden())
        self.assertFalse(self.window.subtitle_drawer.isHidden())

        self.window.subtitle_toggle_btn.click()
        self.app.processEvents()
        self.assertTrue(self.window.subtitle_drawer.isHidden())
        self.assertEqual(self.window.height(), tall_height)

        self.window.sub_mode_buttons[gui.SUBTITLE_MODE_VIDEO_ONLY].click()
        self.app.processEvents()
        self.assertTrue(self.window.subtitle_toggle_btn.isHidden())
        self.assertTrue(self.window.subtitle_drawer.isHidden())
        self.assertEqual(self.window.height(), tall_height)

    def test_audio_tab_spacing_has_no_stale_video_height_gap(self):
        self.window.resize(1120, 720)
        self.window.show()
        self.app.processEvents()

        info = {
            "id": "gapTest1",
            "title": "Long Video Title With Subtitles And Many Formats",
            "uploader": "Creator",
            "duration": 2041,
            "upload_date": "20261229",
            "subtitles": {"en": [{"ext": "srt", "name": "English"}]},
            "formats": [
                {"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "avc1", "acodec": "mp4a", "filesize": 30_000_000},
                {"format_id": "22", "ext": "mp4", "height": 720, "vcodec": "avc1", "acodec": "mp4a", "filesize": 90_000_000},
                {"format_id": "137", "ext": "mp4", "height": 1080, "vcodec": "avc1", "acodec": "none", "filesize": 200_000_000},
                {"format_id": "399", "ext": "mp4", "height": 1080, "vcodec": "av01", "acodec": "none", "filesize": 160_000_000},
                {"format_id": "400", "ext": "mp4", "height": 1440, "vcodec": "av01", "acodec": "none", "filesize": 320_000_000},
                {"format_id": "401", "ext": "mp4", "height": 2160, "vcodec": "av01", "acodec": "none", "filesize": 650_000_000},
                {"format_id": "140", "ext": "m4a", "abr": 128, "vcodec": "none", "acodec": "mp4a", "filesize": 31_500_000},
            ],
        }
        summary = downloader.summarize_video(info)
        vid_opts = downloader.video_format_options(info)
        info["_zardit_audio_options"] = downloader.audio_format_options(info)
        self.window.url = "https://youtu.be/gapTest1"
        self.window.on_fetched(("video", info, summary, vid_opts, None))
        self.app.processEvents()

        def assert_audio_gaps_compact():
            self.app.processEvents()
            w = self.window
            gap_top = w.quality_label.geometry().top()
            gap_mid = w.format_list.geometry().top() - w.quality_label.geometry().bottom() - 1
            gap_bot = w.clip_section.geometry().top() - w.format_list.geometry().bottom() - 1
            self.assertEqual(w.options_grid.totalSizeHint().height(), w.options_grid.sizeHint().height())
            self.assertEqual(gap_top, 0)
            self.assertLessEqual(gap_mid, 16)
            self.assertLessEqual(gap_bot, 20)

        self.window.audio_radio.setChecked(True)
        assert_audio_gaps_compact()

        self.window.video_radio.setChecked(True)
        self.app.processEvents()
        self.window.audio_radio.setChecked(True)
        assert_audio_gaps_compact()

        self.window.image_radio.setChecked(True)
        self.app.processEvents()
        self.window.audio_radio.setChecked(True)
        assert_audio_gaps_compact()

        # Verify tall window and subtitle drawer -> Audio reset cleanly too
        self.window.resize(1440, 1000)
        self.window.video_radio.setChecked(True)
        self.window._set_subtitle_workflow_mode(gui.SUBTITLE_MODE_VIDEO_WITH_SUBS, resize=False)
        self.window._set_subtitle_drawer_open(True, resize=False)
        self.app.processEvents()
        self.window.audio_radio.setChecked(True)
        assert_audio_gaps_compact()

    def test_rounded_row_delegates_clip_corners_and_sync_theme(self):
        w = self.window
        for list_w in (w.format_list, w.image_format_list, w.subtitle_list, w.history_list):
            self.assertIsInstance(list_w.itemDelegate(), gui.RoundedRowDelegate)

        # Ensure history list keeps flat top edge flush under historyTableHeader
        self.assertEqual(w.history_list.itemDelegate()._top_radius, 0.0)
        self.assertGreater(w.history_list.itemDelegate()._bottom_radius, 0.0)

        # Ensure theme/accent updates propagate into delegates
        w.set_theme_mode("light")
        w.set_accent_mode("teal")
        expected_teal = gui._parse_qss_color(theme.get_gui_palette("light", accent="teal")["accent_soft"])
        self.assertEqual(w.format_list.itemDelegate()._selected_color, expected_teal)
        w.set_accent_mode("red")

        # Ensure QSS leaves item fills transparent so the antialiased delegate owns them
        qss = theme.build_qt_stylesheet("dark")
        self.assertIn("QListWidget#formatList::item:hover", qss)
        self.assertNotIn("QListWidget#formatList::item:selected {\n        background-color: rgba(", qss)

        # Offscreen corner pixel check: row 0 / last row selected must not bleed past rounded border
        w.resize(1120, 720)
        w.show()
        info = {
            "id": "roundTest1",
            "title": "Corner Clip Test",
            "uploader": "Creator",
            "duration": 300,
            "formats": [
                {"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "avc1", "acodec": "mp4a"},
                {"format_id": "140", "ext": "m4a", "abr": 128, "vcodec": "none", "acodec": "mp4a"},
            ],
        }
        w.url = "https://youtu.be/roundTest1"
        w.on_fetched(("video", info, downloader.summarize_video(info), downloader.video_format_options(info), None))
        w.audio_radio.setChecked(True)
        w.format_list.setCurrentRow(0)
        self.app.processEvents()

        card_bg = gui._parse_qss_color(theme.get_gui_palette("light")["surface"]).name()
        fl = w.format_list
        fl_pos = fl.mapTo(w.right_options_card, fl.rect().topLeft())
        img_top = w.right_options_card.grab().toImage()
        self.assertEqual(img_top.pixelColor(fl_pos.x(), fl_pos.y()).name(), card_bg)
        self.assertEqual(img_top.pixelColor(fl_pos.x() + 2, fl_pos.y() + 2).name(), card_bg)

        fl.setCurrentRow(fl.count() - 1)
        self.app.processEvents()
        img_bot = w.right_options_card.grab().toImage()
        self.assertEqual(
            img_bot.pixelColor(fl_pos.x() + fl.width() - 1, fl_pos.y() + fl.height() - 1).name(),
            card_bg,
        )

    def test_combo_popups_are_frameless_translucent_with_rounded_items(self):
        dlg = gui.InstagramAccessDialog(self.window)
        self.assertIsInstance(dlg.browser_combo, gui.ThemedComboBox)
        combos = list(self.window._themed_combos) + [dlg.browser_combo]
        self.assertGreaterEqual(len(combos), 7)

        for combo in combos:
            self.assertIsInstance(combo.itemDelegate(), gui.RoundedComboItemDelegate)
            container = combo.view().parentWidget()
            self.assertIsNotNone(container)
            self.assertEqual(container.objectName(), "comboPopupContainer")
            self.assertEqual(combo.view().objectName(), "comboPopupView")
            flags = container.windowFlags()
            self.assertTrue(bool(flags & gui.Qt.WindowType.FramelessWindowHint))
            self.assertTrue(bool(flags & gui.Qt.WindowType.NoDropShadowWindowHint))
            self.assertTrue(container.testAttribute(gui.Qt.WidgetAttribute.WA_TranslucentBackground))
            self.assertFalse(container.testAttribute(gui.Qt.WidgetAttribute.WA_NoSystemBackground))
            self.assertEqual(container.frameShape(), gui.QFrame.Shape.NoFrame)
            qss_c = container.styleSheet()
            self.assertIn("QFrame#comboPopupContainer", qss_c)
            self.assertIn("QListView#comboPopupView", qss_c)
            self.assertNotIn("background: transparent; border: none;", qss_c)
        dlg.close()

        # Verify actual rendered popup has transparent outer corners and solid rounded body
        self.window.set_theme_mode("light")
        self.window.resize(1120, 720)
        self.window.show()
        self.window.show_page("settings")
        self.app.processEvents()
        c = self.window.rate_limit_combo
        cont = c.view().parentWidget()
        c.showPopup()
        self.app.processEvents()
        img = cont.grab().toImage()
        self.assertEqual(img.pixelColor(0, 0).alpha(), 0)
        self.assertEqual(img.pixelColor(img.width() - 1, img.height() - 1).alpha(), 0)
        mid = img.pixelColor(img.width() // 2, img.height() // 2)
        self.assertEqual(mid.alpha(), 255)
        self.assertEqual(mid.name(), theme.get_gui_palette("light")["surface"].lower())
        c.hidePopup()

        self.window.set_theme_mode("dark")
        self.app.processEvents()
        c.showPopup()
        self.app.processEvents()
        img_d = cont.grab().toImage()
        self.assertEqual(img_d.pixelColor(0, 0).alpha(), 0)
        mid_d = img_d.pixelColor(img_d.width() // 2, img_d.height() // 2)
        self.assertEqual(mid_d.alpha(), 255)
        self.assertEqual(mid_d.name(), theme.get_gui_palette("dark")["surface"].lower())
        c.hidePopup()

    def test_embed_chapters_toggle_and_incognito_history_hint(self):
        w = self.window
        self.assertTrue(hasattr(w, "embed_chapters_checkbox"))
        self.assertFalse(w.embed_chapters_checkbox.isChecked())
        self.assertFalse(hasattr(w, "check_every_launch_checkbox"))
        self.assertEqual(w.sponsorblock_combo.itemText(w.sponsorblock_combo.findData("mark")), "Mark sponsors")

        # Verify every-launch update toggle lives inside UpdatesDialog (and follows daily_check)
        upd_dlg = gui.UpdatesDialog(w)
        self.assertTrue(hasattr(upd_dlg, "every_launch_check"))
        self.assertFalse(upd_dlg.every_launch_check.isChecked())
        upd_dlg.daily_check.setChecked(False)
        self.assertFalse(upd_dlg.every_launch_check.isEnabled())
        upd_dlg.daily_check.setChecked(True)
        self.assertTrue(upd_dlg.every_launch_check.isEnabled())
        upd_dlg.close()

        with mock.patch.object(gui, "load_history", return_value=[]), \
                mock.patch.object(gui, "get_incognito_mode", return_value=True):
            w.refresh_history()
            self.assertIn("Incognito mode", w.history_empty_body.text())
            self.assertFalse(w.sidebar_incognito_pill.isHidden())

        with mock.patch.object(gui, "load_history", return_value=[]), \
                mock.patch.object(gui, "get_incognito_mode", return_value=False):
            w.refresh_history()
            self.assertNotIn("Incognito mode", w.history_empty_body.text())
            self.assertTrue(w.sidebar_incognito_pill.isHidden())

        # Single-video preview displays chapter count badge when native chapters exist
        info = {
            "id": "chBadge1",
            "title": "Chaptered Video",
            "uploader": "Creator",
            "duration": 180,
            "chapters": [
                {"start_time": 0, "end_time": 60, "title": "Intro"},
                {"start_time": 60, "end_time": 180, "title": "Body"},
            ],
            "formats": [{"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "h264", "acodec": "aac"}],
        }
        w.url = "https://youtu.be/chBadge1"
        w.on_fetched(("video", info, downloader.summarize_video(info), downloader.video_format_options(info), None))
        self.assertIn("2 chapters", w.meta_label.text())

        # Missing file_path on completed download logs a warning
        with self.assertLogs("zardit", level="WARNING") as cm:
            w._record_single_history(downloader.DownloadResult("completed", Path("."), None, None))
        self.assertTrue(any("file_path" in line for line in cm.output))


class TerminalUiTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        root = Path(self.temporary.name)

        for patcher in (
            mock.patch.object(config, "CONFIG_DIR", root / "config"),
            mock.patch.object(
                config, "SETTINGS_FILE", root / "config" / "settings.json"
            ),
            mock.patch.object(
                config, "default_download_dir", lambda: root / "downloads"
            ),
        ):
            patcher.start()
            self.addCleanup(patcher.stop)

    def _capture_console(self, width, resolved_theme):
        buffer = io.StringIO()
        return (
            Console(
                file=buffer,
                width=width,
                force_terminal=False,
                no_color=True,
                theme=Theme(theme.TERMINAL_PALETTES[resolved_theme]),
            ),
            buffer,
        )

    def test_menu_renders_cleanly_in_narrow_and_wide_terminals(self):
        for width in (52, 100):
            for mode in ("light", "dark"):
                with self.subTest(width=width, mode=mode):
                    test_console, buffer = self._capture_console(width, mode)
                    with (
                        mock.patch.object(main, "console", test_console),
                        mock.patch.object(main, "theme_mode", mode),
                    ):
                        main.show_menu()
                    output = buffer.getvalue()
                    self.assertIn(config.APP_NAME, output)
                    self.assertIn("Download Video", output)
                    self.assertIn("Switch Theme", output)

    def test_video_card_and_quality_table_render(self):
        test_console, buffer = self._capture_console(80, "light")
        info = {
            "title": "Test Title",
            "uploader": "Test Channel",
            "duration": 95,
            "upload_date": "20260115",
            "formats": [
                {
                    "vcodec": "avc1",
                    "acodec": "none",
                    "ext": "mp4",
                    "height": 720,
                    "filesize": 5_000_000,
                }
            ],
        }
        with mock.patch.object(main, "console", test_console):
            main.show_video_card(info)
            qualities = main.show_quality_table(info, default_quality=720)

        output = buffer.getvalue()
        self.assertIn("Test Title", output)
        self.assertIn("720p", output)
        self.assertIn("default", output)
        self.assertEqual(qualities, [720])

    def test_parse_cli_theme(self):
        self.assertEqual(main.parse_cli_theme(["--theme", "light"]), "light")
        self.assertEqual(main.parse_cli_theme(["--theme=dark"]), "dark")
        self.assertEqual(main.parse_cli_theme(["--theme", "auto"]), "system")
        self.assertIsNone(main.parse_cli_theme(["--diagnostics"]))

    def test_terminal_audio_table_and_clipboard_paste(self):
        test_console, buffer = self._capture_console(90, "dark")
        with (
            mock.patch.object(main, "console", test_console),
            mock.patch.object(
                main,
                "read_clipboard_text",
                return_value="https://youtu.be/dQw4w9WgXcQ",
            ),
            mock.patch.object(main, "prompt_line", return_value="p"),
        ):
            pasted = main.get_url()
            main.show_audio_table(default_bitrate=192, info={"duration": 120})

        output = buffer.getvalue()
        self.assertEqual(pasted, "https://youtu.be/dQw4w9WgXcQ")
        self.assertIn("192 kbps MP3", output)
        self.assertIn("Original Audio", output)
        self.assertIn("Recommended", output)

    def test_history_module_and_terminal_render(self):
        media_dir = Path(self.temporary.name) / "media"
        media_dir.mkdir(parents=True, exist_ok=True)
        first = media_dir / "one.mp4"
        second = media_dir / "two.mp3"
        first.write_bytes(b"111")
        second.write_bytes(b"222")

        e1 = history.add_history_entry("Video One", first, "video", "1080p MP4")
        e2 = history.add_history_entry("Audio Two", second, "audio", "320 kbps MP3")

        entries = history.load_history()
        self.assertEqual(len(entries), 2)
        self.assertEqual(entries[0]["title"], "Audio Two")

        test_console, buffer = self._capture_console(90, "light")
        with mock.patch.object(main, "console", test_console):
            main.render_history_table(entries)
            main.show_menu()

        rendered = buffer.getvalue()
        self.assertIn("Video One", rendered)
        self.assertIn("Audio Two", rendered)
        self.assertIn("Download History", rendered)

        removed, file_deleted = history.remove_history_entry(e1["id"], delete_file=True)
        self.assertIsNotNone(removed)
        self.assertTrue(file_deleted)
        self.assertFalse(first.exists())

        cleared, deleted_count = history.clear_history(delete_files=True)
        self.assertEqual(cleared, 1)
        self.assertEqual(deleted_count, 1)
        self.assertFalse(second.exists())
        self.assertEqual(history.load_history(), [])
        self.assertEqual(e2["kind"], "audio")

    def test_c2_cli_clip_args_help_validation_and_interactive_prompt(self):
        parser = main.build_cli_parser()
        help_text = parser.format_help()
        self.assertIn("--start", help_text)
        self.assertIn("--end", help_text)
        self.assertIn("MM:SS", help_text)
        self.assertIn("HH:MM:SS", help_text)

        # Invalid --start / --end returns exit code 2 before fetching
        buf = io.StringIO()
        c = Console(file=buf, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "console", c):
            rc = main.run(["--url", "https://youtu.be/abc123", "--start", "00:30", "--end", "00:10"])
        self.assertEqual(rc, 2)
        self.assertIn("greater than", buf.getvalue())

        # Direct CLI validates against duration and forwards clip range to download_video
        info = {
            "id": "cliClip1",
            "title": "CLI Clip Test",
            "uploader": "Channel",
            "duration": 60,
            "formats": [
                {"format_id": "22", "ext": "mp4", "height": 720, "vcodec": "avc1", "acodec": "mp4a"}
            ],
        }
        buf2 = io.StringIO()
        c2 = Console(file=buf2, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "fetch_video_info", return_value=info):
            rc_oob = main.run(["--url", "https://youtu.be/cliClip1", "--start", "00:10", "--end", "01:30"])
        self.assertEqual(rc_oob, 2)
        self.assertIn("exceeds duration", buf2.getvalue())

        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "fetch_video_info", return_value=info), \
                mock.patch.object(main, "run_download", return_value=True) as run_dl:
            rc_ok = main.run(["--url", "https://youtu.be/cliClip1", "--quality", "720", "--start", "00:10", "--end", "00:25"])
        self.assertEqual(rc_ok, 0)
        run_dl.assert_called_once()
        self.assertEqual(run_dl.call_args.kwargs["start_time"], "00:10")
        self.assertEqual(run_dl.call_args.kwargs["end_time"], "00:25")

        # Omitting clip args preserves normal full download
        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "fetch_video_info", return_value=info), \
                mock.patch.object(main, "run_download", return_value=True) as run_full:
            rc_full = main.run(["--url", "https://youtu.be/cliClip1", "--quality", "720"])
        self.assertEqual(rc_full, 0)
        self.assertIsNone(run_full.call_args.kwargs["start_time"])
        self.assertIsNone(run_full.call_args.kwargs["end_time"])

        # Interactive select_clip_range supports blank, retry on invalid, valid range, and Q cancel
        with mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "prompt_line", return_value=""):
            self.assertEqual(main.select_clip_range(duration_seconds=60), (None, None))
        with mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "prompt_line", return_value="q"):
            self.assertIs(main.select_clip_range(duration_seconds=60), main._CLIP_CANCEL)
        with mock.patch.object(main, "console", c2), \
                mock.patch.object(main, "prompt_line", side_effect=["bad", "00:10", "00:05", "00:10", "00:30"]):
            self.assertEqual(main.select_clip_range(duration_seconds=60), ("00:10", "00:30"))


class LauncherAndPackagingTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app = QApplication.instance() or QApplication([])

    def test_resource_path_and_app_icon_load(self):
        svg_path = gui.resource_path("assets/zardit.svg")
        png_path = gui.resource_path("assets/zardit.png")
        ico_path = gui.resource_path("assets/zardit.ico")
        self.assertTrue(svg_path.is_file())
        self.assertTrue(png_path.is_file())
        self.assertTrue(ico_path.is_file())
        icon = gui.load_app_icon()
        self.assertFalse(icon.isNull())

    def test_license_metadata_and_about_dialog(self):
        self.assertEqual(config.APP_LICENSE, "GPL-3.0-or-later")
        license_text = gui.read_license_text()
        self.assertIn("GNU GENERAL PUBLIC LICENSE", license_text)

        dlg = gui.AboutDialog()
        self.addCleanup(dlg.close)
        self.assertEqual(dlg.windowTitle(), f"About {config.APP_NAME}")

        test_console, buffer = TerminalUiTests()._capture_console(90, "dark")
        with mock.patch.object(main, "console", test_console):
            main.show_menu()
        self.assertIn("GPL-3.0-or-later", buffer.getvalue())

    def test_app_update_banner_and_updates_dialog(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            with mock.patch.object(config, "CONFIG_DIR", root / "config"), \
                    mock.patch.object(config, "SETTINGS_FILE", root / "config" / "settings.json"), \
                    mock.patch.object(config, "default_download_dir", lambda: root / "downloads"), \
                    mock.patch.object(gui.UpdateNotice, "start", lambda _self: None):
                win = gui.MainWindow()
                self.addCleanup(win.close)

                self.assertEqual(
                    win.update_button.text(),
                    f"Updates\nv{gui.APP_VERSION} · yt-dlp PyPI",
                )
                self.assertFalse(win.app_update_banner.isVisible())

                info = app_updater.AppUpdateInfo(
                    current_version=config.APP_VERSION,
                    latest_version="1.5",
                    tag_name="v1.5",
                    available=True,
                    same_tag_hotfix=False,
                    release_url=app_updater.RELEASES_PAGE_URL,
                    release_notes="Better updater",
                    asset=app_updater.ReleaseAsset(
                        "Zardit-1.5-win64-setup.exe",
                        "https://github.com/Cptmaverick-22/zardit/releases/download/v1.5/Zardit-1.5-win64-setup.exe",
                        "a" * 64,
                        1024,
                        0,
                    ),
                    install_mode="windows_installer",
                )
                win.on_app_update_available(info)
                self.assertFalse(win.app_update_banner.isHidden())
                self.assertEqual(
                    win.update_button.text(),
                    "Updates (1)\nNew version available",
                )

                win.on_update_available("2099.01.01")
                self.assertEqual(
                    win.update_button.text(),
                    "Updates (2)\nNew version available",
                )

                dlg = gui.UpdatesDialog(win, app_info=info)
                self.addCleanup(dlg.close)
                self.assertIn("v1.5", dlg.app_status_lbl.text())

                win.dismiss_app_update_banner()
                self.assertTrue(win.app_update_banner.isHidden())

    def test_configure_bundled_tools_path_for_frozen_builds(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            exe_dir = root / "app"
            bin_dir = exe_dir / "bin"
            bin_dir.mkdir(parents=True)
            exe_path = exe_dir / "Zardit.exe"
            exe_path.write_bytes(b"")

            with mock.patch.object(sys, "frozen", True, create=True), \
                    mock.patch.object(sys, "executable", str(exe_path)), \
                    mock.patch.dict(os.environ, {"PATH": "/usr/bin"}, clear=False):
                zardit_app.configure_bundled_tools_path()
                parts = os.environ["PATH"].split(os.pathsep)
                self.assertEqual(parts[0], str(exe_dir.resolve()))
                self.assertEqual(parts[1], str(bin_dir.resolve()))

    def test_zardit_app_routes_gui_and_cli(self):
        with mock.patch("gui.main", return_value=0) as gui_main, \
                mock.patch("main.run", return_value=0) as cli_run, \
                mock.patch.object(sys, "argv", ["Zardit.exe"]):
            self.assertEqual(zardit_app.main([]), 0)
            gui_main.assert_called_once_with()
            cli_run.assert_not_called()

        with mock.patch("gui.main", return_value=0) as gui_main, \
                mock.patch("main.run", return_value=0) as cli_run, \
                mock.patch.object(sys, "argv", ["zardit-cli.exe"]):
            self.assertEqual(zardit_app.main([]), 0)
            gui_main.assert_not_called()
            cli_run.assert_called_once_with()

        with mock.patch("gui.main", return_value=0) as gui_main, \
                mock.patch("main.run", return_value=0) as cli_run, \
                mock.patch.object(sys, "argv", ["zardit"]):
            self.assertEqual(zardit_app.main(["--cli", "--diagnostics"]), 0)
            gui_main.assert_not_called()
            cli_run.assert_called_once_with()
            self.assertEqual(sys.argv, ["zardit", "--diagnostics"])

        with mock.patch("gui.main", return_value=0) as gui_main, \
                mock.patch("main.run", return_value=0) as cli_run, \
                mock.patch.object(sys, "argv", ["zardit"]):
            self.assertEqual(zardit_app.main(["--diagnostics"]), 0)
            gui_main.assert_not_called()
            cli_run.assert_called_once_with()
            self.assertEqual(sys.argv, ["zardit", "--diagnostics"])

    def test_cli_manage_updates_and_ig_cancel_preserve_state(self):
        out = io.StringIO()
        test_console = Console(file=out, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "console", test_console), \
                mock.patch.object(main, "prompt_line", return_value="q") as p_mock:
            main.manage_updates()
            p_mock.assert_called_once_with("Select update action", hint="Enter = 1")

        root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))
        with mock.patch.object(config, "CONFIG_DIR", root / "config"), \
                mock.patch.object(config, "SETTINGS_FILE", root / "config" / "settings.json"), \
                mock.patch.object(main, "console", test_console):
            config.save_ig_browser("firefox")
            with mock.patch.object(main, "prompt_line", side_effect=["1", "q"]):
                main.configure_instagram_access()
            self.assertEqual(config.get_ig_browser(), "firefox")

    def test_download_image_rejects_local_ssrf_and_history_prunes_thumbnails(self):
        root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))
        with self.assertRaises(downloader.DownloadError):
            downloader.download_image(
                "http://127.0.0.1/secret.png",
                output_dir=root,
                info={"id": "x", "image_url": "http://127.0.0.1/secret.png"},
            )

        with mock.patch.object(config, "CONFIG_DIR", root / "config"), \
                mock.patch.object(history, "MAX_HISTORY_ENTRIES", 1):
            f1 = root / "one.mp4"
            f2 = root / "two.mp4"
            f1.write_bytes(b"1")
            f2.write_bytes(b"2")
            e1 = history.add_history_entry("One", f1, "video", thumbnail_bytes=b"img1")
            e2 = history.add_history_entry("Two", f2, "video", thumbnail_bytes=b"img2")
            self.assertFalse(Path(e1["thumbnail_path"]).exists())
            self.assertTrue(Path(e2["thumbnail_path"]).exists())

    def test_desktop_3tab_settings_skeleton_dnd_clipboard_and_clip_slider(self):
        root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))
        with mock.patch.object(config, "CONFIG_DIR", root / "config"), \
                mock.patch.object(config, "SETTINGS_FILE", root / "config" / "settings.json"), \
                mock.patch.object(config, "default_download_dir", lambda: root / "downloads"), \
                mock.patch.object(gui.UpdateNotice, "start", lambda _self: None):
            win = gui.MainWindow()
            self.addCleanup(win.close)

            # Settings tab navigation & persistence
            win.show_page("settings")
            self.assertTrue(win.nav_settings_btn.isChecked())
            idx_720 = win.default_video_combo.findData(720)
            self.assertGreaterEqual(idx_720, 0)
            win.default_video_combo.setCurrentIndex(idx_720)
            idx_mp3 = win.default_audio_combo.findData(192)
            self.assertGreaterEqual(idx_mp3, 0)
            win.default_audio_combo.setCurrentIndex(idx_mp3)
            saved = config.load_settings()
            self.assertEqual(saved.get("video_quality"), 720)
            self.assertEqual(saved.get("audio_bitrate"), 192)

            # Fetch skeleton visibility
            win.show_page("downloader")
            win.set_state("fetching")
            self.assertFalse(win.skeleton_card.isHidden())
            self.assertTrue(win.hero_card.isHidden())

            # Clipboard detection is purely passive (never auto-fetches)
            win.set_state("idle")
            gui.QApplication.clipboard().setText("Watch https://www.youtube.com/watch?v=dQw4w9WgXcQ")
            with mock.patch.object(win, "fetch") as fetch_mock:
                win._check_clipboard_suggestion()
                fetch_mock.assert_not_called()
            self.assertFalse(win.clipboard_pill.isHidden())
            self.assertIn("YouTube", win.clipboard_pill_label.text())
            win.dismiss_clipboard_suggestion()
            self.assertTrue(win.clipboard_pill.isHidden())
            win._check_clipboard_suggestion()
            self.assertTrue(win.clipboard_pill.isHidden())

            # Drag-and-drop URL & .txt URL extraction
            from PySide6.QtCore import QMimeData, QUrl
            mime = QMimeData()
            mime.setUrls([QUrl("https://www.instagram.com/reel/ABC123/")])
            self.assertEqual(win._extract_dropped_url(mime), "https://www.instagram.com/reel/ABC123/")

            urls_txt = root / "links.txt"
            urls_txt.write_text("# comment\nhttps://x.com/user/status/42\n", encoding="utf-8")
            file_mime = QMimeData()
            file_mime.setUrls([QUrl.fromLocalFile(str(urls_txt))])
            self.assertEqual(win._extract_dropped_url(file_mime), "https://x.com/user/status/42")

            # DualRangeSlider + clip presets sync
            win.on_fetched((
                "video",
                {"id": "v1", "title": "Sample", "duration": 120, "formats": [{"format_id": "18", "ext": "mp4", "height": 360, "vcodec": "h264", "acodec": "aac"}]},
                downloader.summarize_video({"id": "v1", "title": "Sample", "duration": 120}),
                [downloader.FormatOption(value=360, label="360p", badge="SD", details="MP4", size=1000)],
                None,
            ))
            win._apply_clip_preset("last30")
            self.assertEqual(win.clip_start_input.text(), "01:30")
            self.assertEqual(win.clip_end_input.text(), "02:00")
            self.assertIn("00:30", win.clip_summary_label.text())

    def test_cli_history_filter_and_urls_file_batch(self):
        sample_entries = [
            {"id": "1", "title": "Python Tutorial", "kind": "video", "platform": "YouTube", "quality": "1080p"},
            {"id": "2", "title": "English Subtitles", "kind": "subtitles", "platform": "YouTube", "quality": "en.srt"},
            {"id": "3", "title": "Lo-fi Mix", "kind": "audio", "platform": "YouTube", "quality": "320 kbps"},
        ]
        self.assertEqual(len(main._filter_history_entries(sample_entries, "subs")), 1)
        self.assertEqual(len(main._filter_history_entries(sample_entries, "lo-fi")), 1)

        out = io.StringIO()
        test_console = Console(file=out, theme=Theme(theme.TERMINAL_PALETTES["dark"]), force_terminal=False, width=80)
        with mock.patch.object(main, "load_history", return_value=sample_entries), \
                mock.patch.object(main, "console", test_console), \
                mock.patch.object(main, "prompt_line", side_effect=["f subs", "q"]):
            main.show_history()
        self.assertIn("1 of 3 saved", out.getvalue())

        root = Path(tempfile.mkdtemp()).resolve()
        self.addCleanup(lambda: __import__("shutil").rmtree(root, ignore_errors=True))
        good_file = root / "batch.txt"
        good_file.write_text("# queue\n\nhttps://youtu.be/abc\nhttps://www.instagram.com/p/xyz/\n", encoding="utf-8")
        self.assertEqual(
            main._load_urls_file(good_file),
            ["https://youtu.be/abc", "https://www.instagram.com/p/xyz/"],
        )

        bad_file = root / "bad.txt"
        bad_file.write_text("http://127.0.0.1/secret\n", encoding="utf-8")
        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "console", test_console):
            self.assertEqual(main.run(["--urls-file", str(bad_file)]), 2)

        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "console", test_console), \
                mock.patch.object(main, "run_direct_cli", return_value=0) as direct_mock:
            self.assertEqual(main.run(["--urls-file", str(good_file), "--kind", "audio"]), 0)
            self.assertEqual(direct_mock.call_count, 2)

        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "console", test_console):
            self.assertEqual(main.run(["--urls-file", str(good_file), "--concurrency", "0"]), 2)

        saved_paths = []
        sample_info = {"id": "b1", "title": "Batch Video", "duration": 30, "formats": []}
        with mock.patch.object(main, "setup_logging"), \
                mock.patch.object(main, "check_requirements"), \
                mock.patch.object(main, "console", test_console), \
                mock.patch.object(main, "fetch_video_info", return_value=sample_info), \
                mock.patch.object(main, "video_format_options", return_value=[downloader.FormatOption(value=720, label="720p", badge="HD", details="MP4", size=100)]), \
                mock.patch.object(main, "download_video", side_effect=lambda u, s, **kw: (saved_paths.append(u), downloader.DownloadResult("completed", root, "v.mp4", root / "v.mp4"))[1]), \
                mock.patch.object(main, "add_history_entry"):
            self.assertEqual(main.run(["--urls-file", str(good_file), "--concurrency", "2"]), 0)
        self.assertEqual(len(saved_paths), 2)


if __name__ == "__main__":
    unittest.main()
