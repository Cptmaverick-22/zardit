---
name: ci-safe-release
description: >-
  Run Zardit's cross-platform pre-push parity checks, push main, wait for CI
  (Linux/Windows/Android) to pass, and safely tag or reissue GitHub releases.
  Use before pushing commits or creating/updating any v* release tag.
---

# CI-Safe Push and Release Runbook

Follow these steps whenever pushing to `main` or publishing/re-issuing a `v*` release tag:

## 1. Local Cross-Platform Parity Pre-Check
1. Run Python static analysis (`pyflakes`) and the full unit suite:
   - Linux/macOS: `.venv/bin/python -m pyflakes config.py desktop.py downloader.py gui.py history.py logs.py main.py theme.py updater.py zardit_app.py zardit_core tests` and `QT_QPA_PLATFORM=offscreen .venv/bin/python -m unittest discover -s tests -v`.
   - Windows PowerShell: `.venv\Scripts\python.exe -m pyflakes config.py desktop.py downloader.py gui.py history.py logs.py main.py theme.py updater.py zardit_app.py zardit_core tests` and `$env:QT_QPA_PLATFORM = "offscreen"; .venv\Scripts\python.exe -m unittest discover -s tests -v`.
2. When Qt layouts or responsive sizing changed, verify `settings_page` / `scroll_content` `minimumSizeHint().width()` with a long no-space directory path (simulating Windows runner temp paths) and a wide font before committing.
3. If `.sh` scripts changed, run `bash -n <script>` cleanly (via Git Bash / WSL on Windows).
4. When Android files changed, run `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug :ffmpeg-addon:assembleDebug --offline` (Linux/macOS) or `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug :ffmpeg-addon:assembleDebug --offline` (Windows PowerShell) from `android/`.

## 2. Stage 1 — Push `main` and Verify CI Green First
1. Check `git status --short`, `git diff --check`, and `git diff --stat`. Never stage untracked local files (`development.md`, `Migration.md`, `downloads/`, `.venv/`).
2. Commit and `git push origin main` **without** pushing any `v*` tag yet.
3. Inspect triggered workflow runs (`gh run list --limit 5 --json databaseId,workflowName,headBranch,status,conclusion`) and watch `CI (Linux)`, `CI (Windows)`, and `CI (Android)` (`gh run watch <run-id> --exit-status`).
4. If any matrix job fails, fetch logs with `gh run view <run-id> --log-failed`, fix the root cause locally, verify tests, and re-push `main` until all CI workflows are `success`.

## 3. Stage 2 — Tag and Verify `Release`
1. Only after `main` CI is green across all triggered workflows, verify release notes (`docs/release-notes/vX.Y.Z.md`) and version metadata are aligned.
2. Create or force-update the release tag (`git tag -f vX.Y.Z`) and push it (if re-issuing an existing tag: `git push origin :refs/tags/vX.Y.Z && git push origin vX.Y.Z`).
3. Watch `Release` (`gh run watch <release-run-id> --exit-status`) and verify `prepare-release`, `build-linux`, `build-windows`, `build-android`, and `publish-release` all finish with `success`.
