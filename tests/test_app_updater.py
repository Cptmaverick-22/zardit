import hashlib
import io
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import config
from zardit_core import app_updater


class _FakeResponse:
    def __init__(self, body: bytes, final_url: str):
        self._buf = io.BytesIO(body)
        self._url = final_url
        self.headers = {"Content-Length": str(len(body))}

    def read(self, n=-1):
        return self._buf.read(n)

    def geturl(self):
        return self._url

    def close(self):
        pass

    def __enter__(self):
        return self

    def __exit__(self, *_args):
        self.close()


class AppUpdaterTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        root = Path(self.temp.name)
        for patcher in (
            mock.patch.object(config, "CONFIG_DIR", root / "config"),
            mock.patch.object(config, "SETTINGS_FILE", root / "config" / "settings.json"),
            mock.patch.object(config, "APP_VERSION", "1.4.1"),
            mock.patch.object(
                config,
                "get_build_info",
                lambda: {"version": "1.4.1", "commit": "a" * 40, "built_at": 1700000000},
            ),
        ):
            patcher.start()
            self.addCleanup(patcher.stop)

    def test_version_and_checksum_parsing(self):
        self.assertGreater(
            app_updater.parse_app_version("1.5.0"),
            app_updater.parse_app_version("v1.4.1"),
        )
        self.assertEqual(
            app_updater.parse_app_version("v1.4"),
            app_updater.parse_app_version("1.4"),
        )
        sums = app_updater.parse_sha256sums(
            f"{'b' * 64}  Zardit-1.4.1-win64-setup.exe\n"
            f"{'c' * 64} *Zardit-1.4.1-android-arm64.apk\n"
            "# comment\n"
        )
        self.assertEqual(sums["Zardit-1.4.1-win64-setup.exe"], "b" * 64)
        self.assertEqual(sums["Zardit-1.4.1-android-arm64.apk"], "c" * 64)

    def test_trusted_host_guard_rejects_untrusted_urls(self):
        app_updater.require_trusted_app_url("https://api.github.com/repos/Cptmaverick-22/zardit/releases/latest")
        app_updater.require_trusted_app_url("https://objects.githubusercontent.com/abc")
        for bad in (
            "http://github.com/Cptmaverick-22/zardit",
            "https://evil.com/Zardit-1.4.1-win64-setup.exe",
            "https://user:pass@github.com/Cptmaverick-22/zardit",
            "https://127.0.0.1/latest",
        ):
            with self.assertRaises(app_updater.AppUpdateError):
                app_updater.require_trusted_app_url(bad)

    def test_detects_newer_semver_release(self):
        sha = "d" * 64
        release_payload = {
            "tag_name": "v1.5",
            "html_url": "https://github.com/Cptmaverick-22/zardit/releases/tag/v1.5",
            "body": "New feature\nSecurity fix",
            "assets": [
                {
                    "name": "SHA256SUMS.txt",
                    "browser_download_url": "https://github.com/Cptmaverick-22/zardit/releases/download/v1.5/SHA256SUMS.txt",
                },
                {
                    "name": "Zardit-1.5-win64-setup.exe",
                    "browser_download_url": "https://github.com/Cptmaverick-22/zardit/releases/download/v1.5/Zardit-1.5-win64-setup.exe",
                    "size": 1024,
                    "updated_at": "2026-11-27T10:00:00Z",
                },
            ],
        }
        with mock.patch.object(app_updater, "_get_json", return_value=release_payload), \
                mock.patch.object(app_updater, "_get_text", return_value=f"{sha}  Zardit-1.5-win64-setup.exe\n"), \
                mock.patch.object(app_updater, "detect_install_mode", return_value="windows_installer"):
            info = app_updater.check_for_app_update()

        self.assertTrue(info.available)
        self.assertFalse(info.same_tag_hotfix)
        self.assertEqual(info.tag_name, "v1.5")
        self.assertIsNotNone(info.asset)
        self.assertEqual(info.asset.sha256, sha)

    def test_detects_same_tag_hotfix_via_commit_and_skips_when_already_installed(self):
        sha = "e" * 64
        release_payload = {
            "tag_name": "v1.4.1",
            "html_url": "https://github.com/Cptmaverick-22/zardit/releases/tag/v1.4.1",
            "body": "Hotfix rebuild",
            "assets": [
                {
                    "name": "SHA256SUMS.txt",
                    "browser_download_url": "https://github.com/Cptmaverick-22/zardit/releases/download/v1.4.1/SHA256SUMS.txt",
                },
                {
                    "name": "Zardit-1.4.1-win64-portable.zip",
                    "browser_download_url": "https://github.com/Cptmaverick-22/zardit/releases/download/v1.4.1/Zardit-1.4.1-win64-portable.zip",
                    "size": 2048,
                    "updated_at": "2023-11-14T22:15:00Z",
                },
            ],
        }

        def fake_json(url, timeout=15):
            if "/commits/" in url:
                return {"sha": "f" * 40}
            return release_payload

        with mock.patch.object(app_updater, "_get_json", side_effect=fake_json), \
                mock.patch.object(app_updater, "_get_text", return_value=f"{sha}  Zardit-1.4.1-win64-portable.zip\n"), \
                mock.patch.object(app_updater, "detect_install_mode", return_value="windows_portable"):
            info = app_updater.check_for_app_update()
            self.assertTrue(info.available)
            self.assertTrue(info.same_tag_hotfix)

            # Once installed SHA matches, hotfix should no longer re-prompt.
            app_updater._write_state(installed_asset_sha256=sha)
            info_after = app_updater.check_for_app_update()
            self.assertFalse(info_after.available)

    def test_detects_same_tag_hotfix_via_asset_timestamp_when_built_earlier(self):
        sha = "1" * 64
        release_payload = {
            "tag_name": "v1.4.1",
            "html_url": "https://github.com/Cptmaverick-22/zardit/releases/tag/v1.4.1",
            "body": "Rebuilt asset",
            "assets": [
                {
                    "name": "SHA256SUMS.txt",
                    "browser_download_url": "https://github.com/Cptmaverick-22/zardit/releases/download/v1.4.1/SHA256SUMS.txt",
                },
                {
                    "name": "Zardit-1.4.1-win64-setup.exe",
                    "browser_download_url": "https://github.com/Cptmaverick-22/zardit/releases/download/v1.4.1/Zardit-1.4.1-win64-setup.exe",
                    "size": 2048,
                    "updated_at": "2023-11-15T00:00:00Z",  # >20m after 1700000000
                },
            ],
        }
        with mock.patch.object(app_updater, "_get_json", return_value=release_payload), \
                mock.patch.object(app_updater, "_get_text", return_value=f"{sha}  Zardit-1.4.1-win64-setup.exe\n"), \
                mock.patch.object(app_updater, "detect_install_mode", return_value="windows_installer"):
            info = app_updater.check_for_app_update(check_same_tag_commit=False)

        self.assertTrue(info.available)
        self.assertTrue(info.same_tag_hotfix)

    def test_download_verifies_sha256_and_rejects_mismatch(self):
        payload = b"zardit-binary-content"
        good_sha = hashlib.sha256(payload).hexdigest()
        dest = Path(self.temp.name) / "dl"

        asset_ok = app_updater.ReleaseAsset(
            name="Zardit-1.4.1-win64-setup.exe",
            url="https://github.com/Cptmaverick-22/zardit/releases/download/v1.4.1/Zardit-1.4.1-win64-setup.exe",
            sha256=good_sha,
            size=len(payload),
            updated_at=0,
        )
        with mock.patch.object(app_updater, "_open_trusted", return_value=_FakeResponse(payload, asset_ok.url)):
            out = app_updater.download_and_verify_asset(asset_ok, dest)
        self.assertTrue(out.is_file())
        self.assertEqual(out.read_bytes(), payload)

        asset_bad = app_updater.ReleaseAsset(
            name="Zardit-1.4.1-win64-setup.exe",
            url=asset_ok.url,
            sha256="0" * 64,
            size=len(payload),
            updated_at=0,
        )
        with mock.patch.object(app_updater, "_open_trusted", return_value=_FakeResponse(payload, asset_bad.url)):
            with self.assertRaises(app_updater.AppUpdateError):
                app_updater.download_and_verify_asset(asset_bad, dest)

    def test_safe_extract_zip_blocks_zip_slip(self):
        bad_zip = Path(self.temp.name) / "evil.zip"
        with zipfile.ZipFile(bad_zip, "w") as zf:
            zf.writestr("../../evil.exe", b"bad")
        with self.assertRaises(app_updater.AppUpdateError):
            app_updater._safe_extract_zip(bad_zip, Path(self.temp.name) / "out")

    def test_background_check_respects_cache_and_dismiss(self):
        info = app_updater.AppUpdateInfo(
            current_version="1.4.1",
            latest_version="1.5",
            tag_name="v1.5",
            available=True,
            same_tag_hotfix=False,
            release_url=app_updater.RELEASES_PAGE_URL,
            release_notes="",
            asset=app_updater.ReleaseAsset("Zardit-1.5-win64-setup.exe", "https://github.com/a", "a" * 64, 10, 0),
            install_mode="windows_installer",
        )
        with mock.patch.object(app_updater, "check_for_app_update", return_value=info) as chk:
            found = app_updater.background_check_app_update(now=1000.0)
            self.assertIsNotNone(found)
            self.assertEqual(chk.call_count, 1)

        app_updater._write_state(
            checked=1000.0,
            available=True,
            latest_version="1.5",
            tag_name="v1.5",
            asset_name="Zardit-1.5-win64-setup.exe",
            asset_url="https://github.com/a",
            asset_sha256="a" * 64,
        )
        # Within 24h returns cached without network call.
        with mock.patch.object(app_updater, "check_for_app_update") as chk2:
            cached = app_updater.background_check_app_update(now=2000.0)
            chk2.assert_not_called()
            self.assertIsNotNone(cached)

        # Dismissing suppresses future background notifications for the same asset.
        app_updater.dismiss_cached_update(asset_sha256="a" * 64, latest_version="1.5")
        self.assertIsNone(app_updater.background_check_app_update(now=2500.0))

    def test_release_notes_markdown_cleanup(self):
        cleaned = app_updater._summarize_release_notes(
            "## Zardit v1.4.2\n"
            "---\n"
            "### What's New\n"
            "- **Private Facebook:** Works with `IG / FB` cookies & [Release](https://github.com/a/b).\n"
            "**Full Changelog:** https://github.com/a/b\n"
        )
        self.assertNotIn("##", cleaned)
        self.assertNotIn("**", cleaned)
        self.assertNotIn("Full Changelog", cleaned)
        self.assertIn("What's New", cleaned)
        self.assertIn("• Private Facebook: Works with IG / FB cookies & Release.", cleaned)

    def test_release_notes_filter_verification_tables_and_internal_sections(self):
        raw = (
            "## Zardit 1.6.3\n\n"
            "True backdrop blur for the floating dock.\n\n"
            "### Dock & Appearance\n\n"
            "- **Real blur behind the dock:** Frosted and Liquid glass blur scrolling content.\n"
            "- **Solid remains opaque:** Solid keeps its opaque surface.\n\n"
            "### Bug Fixes\n\n"
            "- **Release Notes:** Excluded verification logs cleanly.\n\n"
            "### Verification & Cleanup\n\n"
            "- 211 Python unit tests pass and pyflakes is clean.\n"
            "- Android JVM unit tests pass and debug/release builds succeed.\n\n"
            "### Developer Notes\n\n"
            "- Checklist: manual build check.\n\n"
            "### Empty Section\n\n"
            "<!-- internal comment -->\n"
            "```\ninternal build log\n```\n\n"
            "### Downloads\n\n"
            "| Platform | Asset |\n"
            "| --- | --- |\n"
            "| Linux x86_64 | `Zardit-1.6.3-x86_64.AppImage` |\n\n"
            "`SHA256SUMS.txt` covers every asset.\n\n"
            "**Full changelog:** https://github.com/Cptmaverick-22/zardit/compare/v1.6.2...v1.6.3\n"
            "EOF\n"
        )
        cleaned = app_updater.summarize_release_notes(raw)
        self.assertIn("True backdrop blur for the floating dock.", cleaned)
        self.assertIn("Dock & Appearance", cleaned)
        self.assertIn("• Real blur behind the dock: Frosted and Liquid glass blur scrolling content.", cleaned)
        self.assertIn("Bug Fixes", cleaned)
        self.assertIn("• Release Notes: Excluded verification logs cleanly.", cleaned)
        self.assertNotIn("Verification", cleaned)
        self.assertNotIn("211 Python", cleaned)
        self.assertNotIn("Developer Notes", cleaned)
        self.assertNotIn("Empty Section", cleaned)
        self.assertNotIn("Downloads", cleaned)
        self.assertNotIn("Platform | Asset", cleaned)
        self.assertNotIn("SHA256SUMS", cleaned)
        self.assertNotIn("EOF", cleaned)
        self.assertNotIn("internal build log", cleaned)
        # Re-summarizing already-filtered notes is idempotent.
        self.assertEqual(app_updater.summarize_release_notes(cleaned), cleaned)

    def test_release_notes_handle_missing_empty_malformed_and_unsectioned(self):
        self.assertEqual(app_updater.summarize_release_notes(None), "")
        self.assertEqual(app_updater.summarize_release_notes("   \n\n  "), "")
        self.assertEqual(
            app_updater.summarize_release_notes(
                "<!-- comment -->\n| a | b |\n| --- | --- |\nEOF\n```sh\ntest\n```"
            ),
            "",
        )
        unsectioned = app_updater.summarize_release_notes(
            "- Fixed crash on startup.<br>- 211 Python unit tests pass.\n"
            "Verification: all green\n"
        )
        self.assertEqual(unsectioned, "• Fixed crash on startup.")

    def test_cached_info_and_cli_render_multiline_filtered_notes(self):
        app_updater._write_state(
            available=True,
            latest_version="9.9.9",
            tag_name="v9.9.9",
            release_notes=(
                "## Zardit 9.9.9\n"
                "### Features\n"
                "- Improved dock blur.\n"
                "- Cleaner release notes.\n"
                "### Verification\n"
                "- All unit tests pass.\n"
            ),
        )
        cached = app_updater._cached_info_if_valid()
        self.assertIsNotNone(cached)
        self.assertIn("Features", cached.release_notes)
        self.assertIn("• Improved dock blur.", cached.release_notes)
        self.assertIn("• Cleaner release notes.", cached.release_notes)
        self.assertNotIn("Verification", cached.release_notes)

        import main as cli_main

        printed = []
        with mock.patch.object(app_updater, "check_for_app_update", return_value=cached), \
                mock.patch.object(cli_main, "print_section"), \
                mock.patch.object(cli_main.console, "status"), \
                mock.patch.object(cli_main, "print_block"), \
                mock.patch.object(cli_main, "print_line", side_effect=printed.append):
            cli_main.update_zardit_app()

        joined = "\n".join(printed)
        self.assertIn("Features", joined)
        self.assertIn("• Improved dock blur.", joined)
        self.assertIn("• Cleaner release notes.", joined)
        self.assertNotIn("Verification", joined)

    def test_gui_updates_dialog_displays_filtered_notes_and_empty_fallback(self):
        import os

        os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
        from PySide6.QtWidgets import QApplication
        import gui

        app = QApplication.instance() or QApplication([])
        self.assertIsNotNone(app)

        rich_info = app_updater.AppUpdateInfo(
            current_version="1.6.2",
            latest_version="1.6.3",
            tag_name="v1.6.3",
            available=True,
            same_tag_hotfix=False,
            release_url=app_updater.RELEASES_PAGE_URL,
            release_notes=(
                "## Zardit 1.6.3\n"
                "### Dock & Appearance\n"
                "- **Real blur:** True backdrop blur via Haze.\n"
                "### Verification\n"
                "- 214 tests pass.\n"
            ),
            asset=None,
            install_mode="source",
        )
        dlg = gui.UpdatesDialog(None, app_info=rich_info)
        self.addCleanup(dlg.close)
        self.assertFalse(dlg.app_notes_box.isHidden())
        notes_plain = dlg.app_notes_box.toPlainText()
        self.assertIn("Dock & Appearance", notes_plain)
        self.assertIn("• Real blur: True backdrop blur via Haze.", notes_plain)
        self.assertNotIn("Verification", notes_plain)

        empty_info = app_updater.AppUpdateInfo(
            current_version="1.6.2",
            latest_version="1.6.3",
            tag_name="v1.6.3",
            available=True,
            same_tag_hotfix=False,
            release_url=app_updater.RELEASES_PAGE_URL,
            release_notes="",
            asset=None,
            install_mode="source",
        )
        dlg._apply_app_info(empty_info)
        self.assertFalse(dlg.app_notes_box.isHidden())
        self.assertIn("No user-facing release notes", dlg.app_notes_box.toPlainText())

    def test_linux_appimage_self_update_stages_and_launches_swapper(self):
        payload = b"new-appimage-binary"
        sha = hashlib.sha256(payload).hexdigest()
        app_dir = Path(self.temp.name) / "apps"
        app_dir.mkdir(parents=True)
        current_appimage = app_dir / "Zardit-1.4.1-x86_64.AppImage"
        current_appimage.write_bytes(b"old-appimage")

        info = app_updater.AppUpdateInfo(
            current_version="1.4.1",
            latest_version="1.4.2",
            tag_name="v1.4.2",
            available=True,
            same_tag_hotfix=False,
            release_url=app_updater.RELEASES_PAGE_URL,
            release_notes="",
            asset=app_updater.ReleaseAsset(
                "Zardit-1.4.2-x86_64.AppImage",
                "https://github.com/Cptmaverick-22/zardit/releases/download/v1.4.2/Zardit-1.4.2-x86_64.AppImage",
                sha,
                len(payload),
                0,
            ),
            install_mode="linux_appimage",
        )
        with mock.patch.object(app_updater.sys, "platform", "linux"), \
                mock.patch.dict("os.environ", {"APPIMAGE": str(current_appimage)}), \
                mock.patch.object(app_updater, "_open_trusted", return_value=_FakeResponse(payload, info.asset.url)), \
                mock.patch.object(app_updater.subprocess, "Popen") as popen_mock:
            action, target = app_updater.install_app_update(info)

        self.assertEqual(action, "appimage_updating")
        self.assertEqual(target, current_appimage.resolve())
        # Should NOT record installed_asset_sha256 before the swapper verifies success.
        state_before = app_updater._read_state()
        self.assertEqual(state_before.get("installed_asset_sha256", ""), "")
        self.assertEqual(state_before.get("pending_asset_sha256"), sha)

        popen_mock.assert_called_once()
        cmd = popen_mock.call_args.args[0]
        self.assertEqual(cmd[0], "/bin/sh")
        script_path = Path(cmd[1])
        self.assertTrue(script_path.is_file())
        script_text = script_path.read_text(encoding="utf-8")
        self.assertIn("unset APPDIR APPIMAGE ARGV0 OWD PYTHONHOME PYTHONPATH LD_LIBRARY_PATH", script_text)
        self.assertIn("FAILED_MARKER=", script_text)
        self.assertIn("APPLIED_MARKER=", script_text)

    def test_finalize_pending_update_handles_success_and_failure(self):
        sha = "f" * 64
        app_updater._write_state(
            pending_asset_sha256=sha,
            pending_staged_dir="/tmp/staged-zardit",
            pending_started_at=1000.0,
            available=True,
        )
        # Failure marker preserves staged folder, keeps available=True, and does NOT mark installed.
        app_updater._state_dir().mkdir(parents=True, exist_ok=True)
        app_updater._failed_marker_file().write_text(
            '{"error": "Copy failed because files were locked."}',
            encoding="utf-8",
        )
        err = app_updater.finalize_pending_update(now=1005.0)
        self.assertIsNotNone(err)
        self.assertIn("Copy failed", err)
        self.assertIn("/tmp/staged-zardit", err)
        st_fail = app_updater._read_state()
        self.assertEqual(st_fail.get("installed_asset_sha256", ""), "")
        self.assertTrue(st_fail.get("available"))
        self.assertEqual(st_fail.get("pending_asset_sha256"), "")

        # Applied marker promotes sha into installed_asset_sha256 and clears pending state.
        app_updater._write_state(pending_asset_sha256=sha, pending_started_at=1000.0, available=True)
        app_updater._applied_marker_file().write_text(
            f'{{"sha256": "{sha}"}}',
            encoding="utf-8",
        )
        self.assertIsNone(app_updater.finalize_pending_update(now=1005.0))
        st_ok = app_updater._read_state()
        self.assertEqual(st_ok.get("installed_asset_sha256"), sha)
        self.assertFalse(st_ok.get("available"))

    def test_windows_portable_swap_script_stops_and_preserves_staging_on_copy_error(self):
        staging = Path(self.temp.name) / "zardit-portable-test"
        staged_root = staging / "unpacked"
        staged_root.mkdir(parents=True)
        (staged_root / "Zardit.exe").write_bytes(b"exe")
        install_dir = Path(self.temp.name) / "install"
        install_dir.mkdir(parents=True)

        with mock.patch.object(app_updater.subprocess, "Popen") as popen_mock:
            app_updater._launch_windows_portable_swap(
                staged_root,
                install_dir,
                pid=4321,
                asset_sha256="a" * 64,
            )

        popen_mock.assert_called_once()
        cmd_script = (staging / "apply_portable_update.cmd").read_text(encoding="utf-8")
        self.assertIn("exit /b 1", cmd_script)
        self.assertIn("update_failed.json", cmd_script)
        self.assertIn("backup\\Zardit.exe", cmd_script)

    def test_safe_extract_zip_rejects_drive_paths_and_streaming_oversize(self):
        drive_zip = Path(self.temp.name) / "drive.zip"
        with zipfile.ZipFile(drive_zip, "w") as zf:
            zf.writestr("C:evil.txt", b"bad")
        with self.assertRaises(app_updater.AppUpdateError):
            app_updater._safe_extract_zip(drive_zip, Path(self.temp.name) / "out1")

        big_zip = Path(self.temp.name) / "big.zip"
        with zipfile.ZipFile(big_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            zf.writestr("payload.bin", b"A" * 2048)
        with mock.patch.object(app_updater, "MAX_UNPACKED_BYTES", 512):
            with self.assertRaises(app_updater.AppUpdateError):
                app_updater._safe_extract_zip(big_zip, Path(self.temp.name) / "out2")


if __name__ == "__main__":
    unittest.main()
