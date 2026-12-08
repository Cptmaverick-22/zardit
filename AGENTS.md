
# AGENTS.md — Zardit Development Rules

## 1. Project Mission

Zardit is a privacy-conscious, cross-platform media downloader built with Python, yt-dlp, Kotlin, and Jetpack Compose.

It has three interfaces:

- **Desktop:** Python, PySide6 (`gui.py`, `zardit_app.py`)
- **CLI:** Python, Rich (`main.py`)
- **Android:** Kotlin, Jetpack Compose, Material 3 (`android/`)

The goal is to build reliable, secure, maintainable software while keeping all three interfaces consistent.

Prioritize correctness, stability, user experience, privacy, and long-term maintainability over implementation speed.

---

## 2. Mandatory Files and Documentation

Before making changes:

1. Read this `AGENTS.md`.
2. Read `development.txt` completely.
3. Read the relevant sections of `README.md`.
4. Inspect the actual source code and tests involved.
5. Check Git status, current branch, HEAD, and recent commits.

### Documentation responsibilities

- `AGENTS.md`: Permanent development rules and coding standards.
- `development.txt`: Internal roadmap, technical decisions, implementation history, progress, and verification results.
- `README.md`: Public-facing project documentation.
- `docs/release-notes/`: Public release notes when a release is explicitly requested.

**Strict `development.txt` policy:**

- It is local-only and listed in `.gitignore`.
- Update it when implementation status, technical decisions, or verification results change.
- Never stage, commit, or push it.
- Never create `document.txt` or separate per-feature progress files.

Do not duplicate the entire development history in other documentation files.

---

## 3. Development Workflow

Follow this workflow for every feature or bug fix.

### Step 1 — Inspect

- Understand the existing architecture and implementation.
- Identify the source files, dependencies, callers, and affected platforms.
- Read existing tests before modifying code.
- Check for existing utilities that can be reused.
- Identify backward-compatibility and security implications.
- Never assume historical documentation accurately reflects the current working tree.

### Step 2 — Plan

Before implementation:

- Define the expected behaviour.
- Identify affected Desktop, CLI, and Android components.
- Consider edge cases, failure handling, cancellation, and cleanup.
- Identify the required tests.
- Keep the implementation focused on the requested task.

For complex features, provide a concise implementation plan before editing.

### Step 3 — Implement

- Make small, logically grouped changes.
- Follow existing architecture and coding conventions.
- Reuse existing utilities and dependencies where practical.
- Avoid unnecessary abstractions and duplicated logic.
- Preserve existing behaviour unless the feature explicitly requires changing it.
- Do not silently remove existing functionality.
- Avoid unrelated refactoring.

### Step 4 — Verify

- Run relevant unit tests.
- Run static analysis and lint checks.
- Run platform builds where applicable.
- Test important workflows and edge cases.
- Inspect generated media with FFmpeg/ffprobe when relevant.
- Review the final diff for accidental changes.

Never claim that a test, build, or device check passed unless it was actually executed and passed.

### Step 5 — Document

Update `development.txt` with:

- Feature or fix description.
- Implementation status.
- Important technical decisions.
- Files and components changed.
- Actual test commands and results.
- Remaining limitations or unverified behaviour.

### Step 6 — Report

Provide a concise final report containing:

1. What was implemented.
2. Important files changed.
3. Tests and builds executed.
4. Actual verification results.
5. Known limitations.
6. Remaining work.

Clearly distinguish completed, partially completed, and unverified tasks.

---

## 4. Cross-Platform Consistency

Desktop, CLI, and Android must provide consistent core functionality wherever technically possible.

- Keep parsing and media-selection rules aligned.
- Keep download modes and expected output behaviour consistent.
- Keep errors understandable and actionable.
- Preserve equivalent cancellation and cleanup behaviour.
- Avoid platform-specific behaviour that silently changes user expectations.

When native platform differences are unavoidable, document them in `development.txt`.

Do not force identical implementations when platform APIs have different capabilities. Prefer equivalent user-facing behaviour.

---

## 5. Code Quality Standards

### General

- Write readable, maintainable, self-explanatory code.
- Use descriptive names and focused functions.
- Prefer explicit control flow over clever shortcuts.
- Handle expected exceptions at appropriate boundaries.
- Avoid broad exception handling that hides programming errors.
- Remove unused imports, dead code, and obsolete comments.
- Do not introduce unnecessary global state.
- Avoid duplicate implementations of existing utilities.

### Python

- Follow the existing project style.
- Use type hints for new public functions and important interfaces.
- Use context managers for resources.
- Avoid blocking the GUI thread.
- Use safe file operations and atomic writes where appropriate.
- Keep CLI, GUI, and shared-core responsibilities separated.

### Kotlin and Android

- Follow Kotlin and Jetpack Compose best practices.
- Keep composables focused and state-driven.
- Use appropriate coroutine dispatchers for I/O and CPU-intensive work.
- Respect Android lifecycle and foreground-service requirements.
- Avoid blocking the main thread.
- Handle Activity, Service, and ViewModel cancellation correctly.
- Preserve MediaStore and SAF compatibility.
- Keep optional components genuinely optional.

---

## 6. Architecture and Maintainability

- Prefer incremental improvements over large rewrites.
- Keep shared business logic out of UI components.
- Separate parsing, selection, networking, downloading, muxing, and presentation responsibilities.
- Maintain stable public interfaces when reorganizing internal code.
- Avoid circular dependencies.
- Keep modules focused on a clear responsibility.
- Add shared test fixtures when Python and Kotlin implementations must follow identical rules.

For modularization work, move one responsibility at a time and verify compatibility before continuing.

Do not combine unrelated features with architectural refactoring.

---

## 7. Testing Standards

Every meaningful change must include appropriate tests.

### Python

- Use the existing `unittest` test infrastructure.
- Use mocks and deterministic fixtures for network-dependent behaviour.
- Test both successful and failed execution paths.
- Keep tests independent of live services wherever possible.

Typical command:

```bash
QT_QPA_PLATFORM=offscreen .venv/bin/python -m unittest discover -s tests -v
```

Run static analysis where available:

```bash
.venv/bin/python -m pyflakes zardit_core history.py downloader.py gui.py main.py tests
```

### Android

Run relevant JVM tests:

```bash
cd android
./gradlew :app:testDebugUnitTest --offline
```

Run builds and lint:

```bash
./gradlew :app:assembleDebug :app:lintDebug --offline
```

Also build the FFmpeg add-on when it is affected:

```bash
./gradlew :ffmpeg-addon:assembleDebug --offline
```

### Test quality

Tests should cover:

- Normal operation.
- Invalid input.
- Empty and missing data.
- Network failures and timeouts.
- Cancellation.
- Partial failures.
- File cleanup.
- Duplicate handling.
- Backward compatibility.
- Security-sensitive edge cases.

Never weaken or delete a test merely to make a build pass. Fix the underlying issue or document a justified change.

Do not rely exclusively on mocked tests for media-processing functionality. Use real media fixtures and inspect output when practical.

---

## 8. Security and Privacy

Security is a core project requirement.

- Never expose passwords, cookies, session tokens, or authorization headers.
- Never log sensitive authentication data.
- Preserve existing secret-redaction rules.
- Validate URLs before network requests.
- Prevent access to localhost, private networks, and unsafe redirect destinations.
- Validate every redirect hop.
- Prevent path traversal and unsafe archive extraction.
- Use safe temporary files and atomic writes where appropriate.
- Verify downloaded files before installing or processing them.
- Keep private cookies and credentials stored locally and securely.
- Do not introduce unnecessary telemetry, tracking, or external services.
- Do not weaken Android backup exclusions or secure storage.

Treat remote metadata, filenames, URLs, and downloaded content as untrusted input.

Any security-related change requires dedicated tests.

---

## 9. Downloading and Media Processing

Downloading and media processing must prioritize file integrity and user data safety.

- Never overwrite an existing valid download unexpectedly.
- Handle partial downloads safely.
- Clean up temporary files without deleting successful outputs.
- Preserve completed files when another item in a batch fails.
- Support cancellation without leaving corrupted outputs.
- Avoid unnecessary media re-encoding.
- Preserve audio/video synchronization.
- Validate output containers and codecs where practical.
- Handle missing FFmpeg gracefully.
- Keep optional FFmpeg features optional.
- Report failures clearly without exposing sensitive information.

Subtitle rules:

- Keep Manual and Auto tracks independently selectable.
- Preserve existing `tlang=` exclusions and HLS duplicate filtering.
- Preserve successful subtitle tracks when other tracks fail.
- Keep subtitle-only downloads independent of video downloading.
- Do not remove valid sidecars if MP4 embedding fails.

---

## 10. UI and User Experience

- Keep interfaces clean, compact, responsive, and consistent with existing design.
- Prefer clear labels and predictable interactions.
- Provide meaningful loading, progress, empty, success, and error states.
- Avoid unnecessary dialogs and excessive confirmation steps.
- Prevent overflowing controls on smaller screens.
- Preserve theme support.
- Keep Android navigation and system Back behaviour predictable.
- Make cancellation accessible during long-running operations.
- Never block the UI while downloading, parsing, or processing media.

Do not redesign unrelated screens during feature implementation.

---

## 11. Dependencies and Performance

- Prefer existing dependencies and platform APIs.
- Do not add mandatory dependencies without a clear technical reason.
- Keep optional add-ons separate from the core application.
- Avoid unnecessary background threads, workers, and network requests.
- Reuse metadata and format information where safe.
- Bound caches and temporary resource usage.
- Avoid repeated parsing or downloading of identical information.
- Measure performance before claiming an optimization.

Any new dependency must have a clear purpose and compatibility justification.

---

## 12. Git and Release Safety

The default task is implementation and verification, not publishing.

Unless explicitly requested:

- Do not commit changes.
- Do not push changes.
- Do not create or move tags.
- Do not publish GitHub releases.
- Do not bump application versions.
- Do not change Android `versionCode`.
- Do not modify release assets or release notes.

Never stage:

- `development.txt`
- `downloads/`
- Test artifacts
- Temporary media files
- Local credentials or configuration
- Generated binaries unless explicitly required by the task

Before finishing, inspect:

```bash
git status --short
git diff --check
git diff --stat
```

Review staged and unstaged changes carefully.

Never use destructive Git commands or discard user changes without explicit authorization.

---

## 13. Feature Scope and Priorities

Follow the roadmap in `development.txt`.

- Complete the active feature before starting another.
- Do not silently begin future roadmap items.
- Do not combine C2, C3, and D1–D3 into one implementation.
- Keep modularization incremental.
- Update roadmap status only when supported by actual implementation and verification.

A feature is not `[DONE]` merely because code has been written. It must meet its acceptance criteria and have its available verification completed. Clearly mark unavailable device or integration testing as unverified.

---

## 14. Handling Uncertainty and Failures

When something is unclear:

- Inspect the source code and existing behaviour first.
- Prefer evidence over assumptions.
- Do not invent APIs, functions, test results, or repository state.
- Do not hide incomplete implementation behind success messages.
- If an environment limitation prevents testing, explain it accurately.
- If a requested approach is technically unsuitable, explain why and propose the safest alternative.

Do not make destructive or irreversible decisions without explicit approval.

---

## 15. Definition of Done

A task is complete only when:

- The requested behaviour is implemented.
- Existing functionality remains intact.
- Desktop, CLI, and Android behaviour is consistent where applicable.
- Relevant tests have been added or updated.
- Relevant tests and builds have been run.
- Static analysis and lint checks have been considered.
- Security, cancellation, cleanup, and failure paths are handled.
- `development.txt` reflects the verified state.
- The final Git diff contains only intended changes.
- Remaining limitations are explicitly documented.

**Final principle: Build Zardit as a reliable product, not just code that compiles. Prioritize user safety, data integrity, cross-platform consistency, maintainability, and verifiable results.**

