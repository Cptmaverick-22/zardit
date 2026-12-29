# AGENTS.md — Zardit Development Guide

## 1. Project Overview

Zardit (`GPL-3.0-or-later`) is a privacy-conscious, cross-platform media downloader built on `yt-dlp`, Python, Kotlin, and Jetpack Compose across three interfaces:

- **Desktop GUI (`gui.py`, `theme.py`, `desktop.py`):** PySide6 application launched via `zardit_app.py`.
- **Terminal CLI (`main.py`):** Rich interactive and flag-driven CLI sharing Desktop configuration, history, downloader, updater, and core modules (also launchable via `zardit_app.py --cli`).
- **Android (`android/`):** Kotlin, Jetpack Compose, Material 3 app (`arm64-v8a`) built around `ZarditEngine`, `ZarditParser`, `NativeMuxer`, `DownloadService`, encrypted local cookie storage, and an optional standalone `ffmpeg-addon` module.

Desktop and CLI share core logic in `zardit_core/`, `downloader.py`, `config.py`, `history.py`, `logs.py`, and `updater.py`. On desktop entry points, `updater.activate()` must run before anything imports `yt_dlp`.

Prioritize correctness, stability, user data safety, privacy, cross-platform consistency, and long-term maintainability over speed.

---

## 2. Mandatory Instructions and Documentation

Follow these document roles and boundaries:

- **`AGENTS.md`:** Permanent repository engineering rules and workflow policy for human contributors and AI agents. Do not turn this file into a roadmap or feature log.
- **`README.md`:** Public-facing documentation covering features, installation, developer layout, and troubleshooting.
- **`development.md` *(optional, local-only, git-ignored)*:** Internal engineering tracker for roadmap items, technical decisions, limitations, and verification history.
- **`docs/release-notes/`:** Curated per-version release notes created or updated only when a release is explicitly requested.

Rules for `development.md`:

- Read `development.md` **only when it exists** in the working tree. Do not assume it is present on fresh checkouts, and **never create or recreate `development.md` (or separate progress files such as `document.txt`) without explicit permission**.
- Update `development.md` when it exists and implementation status, technical decisions, known limitations, or verification results change.
- Never stage, commit, or push `development.md`. Do not duplicate the README or internal history inside `AGENTS.md`.

---

## 3. Repository Inspection

Before editing code or documentation:

1. Read `AGENTS.md`, relevant sections of `README.md`, and `development.md` (if present).
2. Check Git state (`git status --short`, current branch, `HEAD`, recent commits) so existing uncommitted work is preserved and understood.
3. Inspect the actual source files, callers across Desktop/CLI/Android, CI workflows (`.github/workflows/`), and existing tests before making assumptions.
4. Locate reusable helpers in `zardit_core/`, `downloader.py`, `android/.../downloader/`, and `android/.../data/` before writing new utilities.

Treat source files and actual command output as ground truth over memory or historical notes.

---

## 4. Development Workflow

Follow this sequence for every change:

1. **Plan:** Define expected behaviour, affected Desktop/CLI/Android components, failure/cancellation/cleanup edge cases, and required tests. Keep scope strictly limited to the requested task; share a brief plan before large or multi-platform changes.
2. **Implement:** Make small, focused edits consistent with existing conventions. Preserve existing functionality unless a change explicitly modifies it, and avoid unrelated refactoring or speculative rewrites.
3. **Verify:** Run relevant unit tests, static analysis, lint checks, and platform builds after the final edit. For media-processing changes, verify outputs using real media fixtures and `ffmpeg`/`ffprobe` where available.
4. **Document:** If `development.md` exists and project state changed, record what changed, key technical decisions, exact verification commands/results, and remaining limitations.
5. **Review & Report:** Inspect `git status --short`, `git diff --check`, and `git diff --stat`. Report only files read/edited and checks actually executed; explicitly distinguish verified checks from unverified behaviour (such as physical Android device runtime tests).

---

## 5. Architecture and Cross-Platform Guidelines

### Separation of Responsibilities

- Keep parsing, URL validation, format selection, downloading, muxing, and presentation separated; keep business logic out of PySide6 widgets (`gui.py`), Rich prompts (`main.py`), and Jetpack Compose screens (`ui/`).
- Evolve large modules incrementally by moving one responsibility at a time while preserving public interfaces. Do not combine unrelated features with architectural refactoring.
- Keep optional add-ons (such as Android `ffmpeg-addon`) genuinely optional and decoupled from core builds.

### Cross-Platform Consistency

- Keep Desktop GUI, CLI, and Android aligned in URL/input validation, format selection, duplicate detection, error messages, cancellation, and cleanup behaviour.
- Prefer equivalent user-facing behaviour over forced identical APIs when native platform capabilities differ (for example, desktop FFmpeg vs. Android Media3/`MediaMuxer`), and document unavoidable platform differences in `development.md` when present.
- Align shared Python and Kotlin parsing/formatting rules with matching fixtures in `tests/` and `android/app/src/test/`.

### Media & Subtitle Safety Invariants

- Never overwrite an existing valid download unexpectedly; isolate partial/temporary files cleanly and clean leftovers on failure or cancellation without deleting valid outputs.
- Isolate per-item and per-track failures so successful items/tracks are preserved when one fails.
- Avoid unnecessary media re-encoding, preserve A/V sync, handle missing FFmpeg gracefully, keep Manual and Auto subtitle tracks independently selectable, exclude auto-translated `tlang=` and duplicate HLS subtitle noise consistently, keep subtitle-only flows independent of video downloads, and keep valid `.srt` sidecars if MP4 embedding fails.

---

## 6. Code Quality and Maintainability

### General

- Write clear, readable, self-explanatory code with descriptive names, small functions, and explicit control flow.
- Handle expected exceptions at appropriate boundaries; avoid broad `except` / `catch` blocks that hide programming bugs.
- Remove unused imports, dead code, and obsolete comments introduced by your changes; preserve unrelated existing comments and docstrings.
- Prefer existing dependencies and platform APIs; do not add mandatory runtime dependencies without a clear technical justification and compatibility review.

### Python

- Match existing module conventions; add type hints to new public functions and core interfaces.
- Use context managers for files and temporary resources, and pass explicit `encoding="utf-8"` (with safe error handling where needed) for file I/O and subprocess text streams.
- Keep PySide6 worker tasks off the GUI thread and use safe atomic writes (`os.replace`) when replacing outputs or persisted state.

### Kotlin and Android

- Write state-driven, focused Compose components; never block the main thread (`Dispatchers.IO` / `Dispatchers.Default` for I/O and media work).
- Respect `DownloadService` foreground-service lifecycles, `ViewModel`/coroutine cancellation, Storage Access Framework / MediaStore compatibility, responsive layouts without control overflow, theme support, and predictable system Back navigation.

---

## 7. Testing and Verification

Every meaningful change must include targeted regression tests covering normal flows, invalid/empty inputs, failures/timeouts, cancellation, temp-file cleanup, duplicate handling, backward compatibility, and security edge cases. Use mocks and deterministic fixtures rather than live network services, and never weaken or delete tests simply to make a build pass.

Verify with the repository's standard commands after final edits:

```bash
# Linux / macOS — Python static analysis and full unit suite
.venv/bin/python -m pyflakes \
  config.py desktop.py downloader.py gui.py history.py logs.py \
  main.py theme.py updater.py zardit_app.py zardit_core tests
QT_QPA_PLATFORM=offscreen .venv/bin/python -m unittest discover -s tests -v
```

```powershell
# Windows PowerShell — Python static analysis and full unit suite
.venv\Scripts\python.exe -m pyflakes `
  config.py desktop.py downloader.py gui.py history.py logs.py `
  main.py theme.py updater.py zardit_app.py zardit_core tests
$env:QT_QPA_PLATFORM = "offscreen"
.venv\Scripts\python.exe -m unittest discover -s tests -v
```

```bash
# Android JVM unit tests, debug APKs, and lint (use --offline in offline environments)
# Linux / macOS
cd android
./gradlew :app:testDebugUnitTest --offline
./gradlew :app:assembleDebug :app:lintDebug :ffmpeg-addon:assembleDebug --offline

# Windows PowerShell
cd android
.\gradlew.bat :app:testDebugUnitTest --offline
.\gradlew.bat :app:assembleDebug :app:lintDebug :ffmpeg-addon:assembleDebug --offline
```

Use `--no-daemon` when mirroring CI outside offline local caches. Never report tests, lint, or builds as passing unless actually executed after the last edit with zero failures.

### Cross-Platform Windows & Linux CI Parity

Before pushing changes touching Python tests, Qt layouts, subprocesses, file paths, or packaging scripts:

- Resolve temporary directories (`Path(...).resolve()`) on both sides of path assertions so Windows 8.3 short paths (`RUNNER~1`) match canonical paths cleanly.
- Mock OS dispatch and subprocesses (`shutil.which`, `subprocess.Popen`, `desktop.open_folder`) cleanly in platform-branch tests so `win32`/`darwin`/`linux` branches never touch host binaries.
- For responsive PySide6 layouts and `minimumSizeHint()` checks, never assume Linux short paths or narrow fonts: constrain path labels (`ElidedLabel` / `QSizePolicy.Ignored`) and dropdown minimum width (`minimumSizeHint()` / `setMaximumWidth`), and test with long no-space paths + wide fonts locally.
- Validate modified shell/packaging scripts (`bash -n`) locally before pushing.

---

## 8. Security and Privacy

Treat all remote URLs, metadata, filenames, archives, and downloaded media as untrusted input.

- Never log, commit, or expose passwords, cookie databases, session tokens, or `Cookie`, `Set-Cookie`, `Authorization`, or Bearer credentials; preserve redaction rules in `logs.py`, `DiagnosticLog.kt`, and UI diagnostics.
- Validate URLs and every redirect hop to block localhost, private/link-local/CGNAT networks, embedded credentials, and unsafe schemes (`zardit_core/urls.py`, `ZarditParser`, `ZarditEngine`).
- Prevent path traversal and unsafe archive extraction (e.g., Zip Slip), verify update downloads/checksums before installing (`updater.py`, `zardit_core/app_updater.py`, `AppUpdater.kt`), and preserve Android `allowBackup="false"` and `EncryptedCookieStore`.
- Do not introduce telemetry, analytics, or unrequested external network calls. Security-related changes require dedicated tests.

---

## 9. Git and Release Safety

The default task is implementation and local verification—not publishing.

Unless explicitly requested by the user:

- Do not commit or push changes.
- Do not create or move Git tags, publish GitHub releases, or trigger release workflows.
- Do not bump `config.APP_VERSION`, Android `versionCode`/`versionName`, or modify `docs/release-notes/`.

Never stage or commit:

- `development.md`, `Diagnostics.txt`, `fixes/`, `Migration.md`
- `downloads/`, `settings.json`, `history.json`, `.venv/`
- Credentials, cookie files, temporary media, or build outputs (`dist/`, `build/`, `AppDir/`, `*.AppImage`, `packaging/cache/`)

Never run destructive Git commands or discard existing user work without explicit authorization. Keep commit messages concise and factual without AI attribution trailers. Always inspect `git status --short`, `git diff --check`, and `git diff --stat` before concluding.

### Staged Release Gate

Never create, force-move, or push a `v*` release tag in the same push as unverified `main` commits. Always push `main` first, verify `CI (Linux)`, `CI (Windows)`, and `CI (Android)` all complete with `success`, and only then push/re-tag `v*` to trigger `release.yml`.

---

## 10. Definition of Done

A task is complete only when:

- The requested behaviour is implemented accurately across applicable platforms without breaking existing functionality or adding unintended edits.
- Appropriate tests have been added or updated, and relevant unit tests, static analysis, lint, and builds passed after the final edit.
- Failure paths, security/privacy checks, cancellation, and temporary-file cleanup are handled cleanly.
- `development.md` is updated if it exists and project status changed (while remaining untracked).
- `git status --short` and `git diff` contain only intended changes, and all unverified behaviour or environment limitations are reported honestly.
