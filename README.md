<div align="center">

<img src="assets/zardit.png" width="120" height="120" alt="Zardit Logo" />

# Zardit

**A privacy-conscious, cross-platform media downloader.**

*Blaze through videos, audio, subtitles, images, playlists & mixed carousels via a Desktop Studio app, a Terminal UI, or an Android app with one-tap Quick Download.*

[![Latest Release](https://img.shields.io/github/v/release/Cptmaverick-22/zardit?style=for-the-badge&color=e11d48)](https://github.com/Cptmaverick-22/zardit/releases/latest)
[![Linux CI](https://img.shields.io/github/actions/workflow/status/Cptmaverick-22/zardit/ci-linux.yml?branch=main&label=Linux%20CI&style=for-the-badge)](https://github.com/Cptmaverick-22/zardit/actions/workflows/ci-linux.yml)
[![Windows CI](https://img.shields.io/github/actions/workflow/status/Cptmaverick-22/zardit/ci-windows.yml?branch=main&label=Windows%20CI&style=for-the-badge)](https://github.com/Cptmaverick-22/zardit/actions/workflows/ci-windows.yml)
[![Android CI](https://img.shields.io/github/actions/workflow/status/Cptmaverick-22/zardit/ci-android.yml?branch=main&label=Android%20CI&style=for-the-badge)](https://github.com/Cptmaverick-22/zardit/actions/workflows/ci-android.yml)
[![Python](https://img.shields.io/badge/Python-3.11%E2%80%933.13-3776AB?style=for-the-badge&logo=python&logoColor=white)](https://www.python.org/)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(arm64)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Cptmaverick-22/zardit/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge)](LICENSE)

[Downloads](#-installation) · [Compatibility](#supported-platforms--interfaces) · [Features](#-features) · [Desktop](#-using-the-desktop-app) · [Terminal](#-using-the-terminal-app) · [Android](#-using-the-android-app) · [Quick Download](#-quick-download-android) · [Privacy](#-privacy) · [Developers](#-for-developers)

</div>

---

> **Responsible use:** Only download content that you own, have permission to download, or are otherwise legally authorized to save. See [Legal and responsible use](#-legal-and-responsible-use).

## Supported Platforms & Interfaces

Zardit builds a complete application layer on top of [`yt-dlp`](https://github.com/yt-dlp/yt-dlp) across **three interfaces**:

- **Desktop App (`gui.py` / `Zardit`)** — PySide6 studio shell with native OS window chrome, collapsible `220px` sidebar rail (`^1` / `^2` / `^3` shortcuts, live inline transfer progress card, collapsing to a compact top bar below `680px`), bundled `Plus Jakarta Sans` / `DM Sans` / `JetBrains Mono` variable fonts (native ClearType fonts preferred on Windows), **Auto / Light / Dark** themes + **7 curated accent colors**, split-scroll workspace (`>= 860px`), antialiased rounded list tables and translucent rounded dropdown popups, drag-and-drop URL/`.txt` dropzone, passive clipboard quick-detect, **IG / FB** private access (local browser cookies or offline page-source parser), visual **Clip Range** sliders & presets, multi-track **Subtitle** workflows, **Video & Photos** mixed carousels, aligned **History** table with **Reveal in Folder**, grayscale missing-file indicators & Incognito hint, centered 2-column **Settings** (including **Embed chapters** & opt-in **SponsorBlock**), and unified **Updates**.
- **Terminal App (`main.py` / `zardit-cli`)** — Themed Rich menu-driven CLI plus direct `--url` / `--urls-file` batch downloads, `--concurrency`, and `--start`/`--end` clip trimming, sharing settings, **IG / FB** access, multi-track subtitles (`.srt` / embedded MP4), app & `yt-dlp` updates, and searchable/filterable download history with the desktop app.
- **Android App (`android/`)** — Redesigned Material 3 Jetpack Compose companion app (`arm64-v8a`) featuring bundled variable fonts, a single-row `52dp` top bar, unified morphing floating dock (**Frosted** default, **Solid**, and **Liquid Glass** via Haze `1.6.10` with embedded active transfer strip and collapsed pill), **Quick download** Android share-sheet target (instant background download or optional translucent overlay sheet, full playlist/carousel mode, FIFO queue), `cancelFetch` subprocess cancellation, LRU JSON + `HEAD` caches, 4-chunk ranged HTTP boost, parallel yt-dlp video+audio downloads, swipeable pinch-to-zoom lightbox, visual Material 3 clip `RangeSlider`, date-grouped **History** with async missing-file detection, symmetric `3×2` video quality grid in **Settings**, **7 accent colors**, optional slim **FFmpeg Addon** (MP3 + MP4 `mov_text` soft subtitles), native Media3 muxing/trimming, pure-Kotlin MP4 `covr` cover art, SHA-256 verified **Updates**, and local AES-256-GCM encrypted **IG / FB** sign-in.

### Platform Compatibility

Media extraction depends on upstream platforms and the extractors shipped in your active `yt-dlp` / Android Engine version. Platform layouts, authentication gates, regional rules, and rate limits can change without notice — compatibility below is **best-effort and not a guarantee that every URL, account, or post type will work at all times**.

| Platform | Videos | Audio | Subtitles | Images / Galleries | Notes |
|---|---|---|---|---|---|
| **YouTube** | MP4 (`144p`–`2160p` desktop / `360p`–`2160p` Android) + Playlists | MP3 (desktop / Android + addon) / M4A | Manual & original auto-captions (`.srt` or embedded MP4) | Thumbnails (`Original` / PNG / JPG / WebP) | Deno recommended on desktop for JS challenges |
| **Instagram** | Reels, Posts & Video Slides | MP3 / Original | Track-dependent | Single photos, thumbnails, photo & mixed photo+video carousels | Private/follow-only posts require local **IG / FB** setup |
| **Facebook** | Videos & Reels | MP3 / Original | Track-dependent | Single & Multi-photo posts | Availability varies on login-gated posts |
| **X (Twitter)** | Videos | MP3 / Original | Track-dependent | Images | Some posts require session/upstream updates |
| **Threads** | Videos (including `/share/` links) & Video Slides | MP3 / Original | Track-dependent | Images, photo & mixed photo+video carousels | Higher DASH tiers & `/embed` slides resolved automatically |

Other websites supported by `yt-dlp` may also work, but are **best-effort** and not actively regression-tested.

---

## ✨ Features

### Downloading & Formats
- **Video as MP4** — Clean, deduplicated resolution list with estimated file sizes per stream (including parallel probed direct-stream size estimates) and embedded MP4 cover-art thumbnails (`covr` atom) preserved across clips and soft subtitles on Desktop, CLI, and Android. *(Note: Android `MediaProvider` / `Files by Google` extracts a video frame for MP4 previews rather than reading `covr`, while Windows Explorer, macOS Finder, KDE Dolphin, Linux GStreamer thumbnailers, VLC, and media taggers read embedded `covr` directly.)*
- **Time-Range Clip Downloads (Desktop, CLI & Android)** — Specify **Start** and **End** timestamps (`MM:SS` or `HH:MM:SS`), drag visual dual-handle clip range sliders, or tap quick presets (**First 30s**, **First 1m**, **Last 30s**) to download trimmed clips without touching full-length files. Desktop uses lossless stream copy when keyframe-aligned and re-encodes mid-GOP only when needed; CLI supports `--start`/`--end`; Android trims natively with Media3 (keyframe-aligned).
- **Advanced Subtitle Workflows (Desktop, CLI & Android)** — Select **multiple subtitle tracks** simultaneously across languages while keeping **Manual** and **Auto** tracks independent (rate-limited auto-translated `tlang=` tracks and duplicate HLS noise excluded). Choose from:
  - **Video Only** — Standard MP4 download.
  - **Video + Subtitles** — Save **Separate `.srt`** sidecars, **Embed in MP4** (`mov_text` soft subtitles via FFmpeg), or **Both**.
  - **Subtitles Only** — Download `.srt` files directly without downloading or processing video (on Android, separate `.srt` and WebVTT-to-SRT conversion work without the FFmpeg addon).
- **Audio** — Desktop supports **128, 192, 256, or 320 kbps MP3** (with embedded cover art, optional **1:1 square crop**, and metadata tags) or original audio. Android saves **Original M4A** out of the box and supports **128–320 kbps MP3** via the optional slim **FFmpeg Addon**.
- **Embed Chapters (Offline, Any Site)** — Toggle **Embed chapters** (*Off* by default) in **Settings** (or `--embed-chapters` / `--no-embed-chapters` on CLI) to embed native creator chapters from any supported site without making any external API request.
- **SponsorBlock (YouTube, Opt-In)** — Choose **Off** (default), **Mark sponsors** (embeds `[SponsorBlock]: ...` markers only — gap-padded so MP4 seekbars preserve exact timestamps without leaking creator chapters unless **Embed chapters** is also on), or **Remove segments** (cuts `sponsor`, `selfpromo`, and `interaction` segments). Queries `sponsor.ajay.app` only for YouTube URLs when opted in.
- **Images & Mixed Photo+Video Carousels** — Download native **Original** images or convert to **PNG**, **JPG**, or **WebP** across standalone photos, video thumbnails, playlists, and carousels. Mixed Instagram/Threads carousels preserve each slide's true media type under **Video & Photos** with independent video quality and image format controls (plus synced range input and quick filters on Android).
- **Playlists & Smart Ranges** — Download everything, enter ranges like `1-3, 5, 8-10`, filter by title (desktop), or toggle individual items. Desktop GUI and Android automatically remember your last partial range and item selection per URL (hashed SHA-256 URL keys, 50-entry LRU) with one-tap reset.

### Speed, Interface & Reliability
- **Faster Fetching & Parallel Transfers** — Desktop shares probe caches, warms a 15-minute session info cache, supports configurable **Playlist downloads** (`1–4`) and **Fragment streams** (`1–8`), and chunks HTTP streams at `10M`. Android adds `cancelFetch` subprocess cancellation, an 8-entry LRU in-memory JSON cache over its 16-file disk cache, single-wave parallel audio+video size probing, LRU `HEAD` range caching scaling direct HTTP transfers up to **4 chunks** (`>= 24 MB`), and parallel yt-dlp video+audio downloads with coordinated sibling cancellation.
- **Refined Visual Design & Typography** — Bundled `Plus Jakarta Sans` (display), `DM Sans` (body/controls), and `JetBrains Mono` (`tnum` tabular numbers) fonts across both Desktop and Android, paired with refreshed dark/light surfaces, **Auto / Light / Dark** themes, and **7 curated accent colors** (`Red`, `Blue`, `Green`, `Purple`, `Teal`, `Orange`, `Pink`).
- **One-Tap Quick Download (Android)** — Dedicated **Quick download** share-sheet target starts downloads silently in the background (or opens a sleek Seal-style translucent configuration overlay over the source app) with FIFO queueing and automatic full playlist/carousel downloads.
- **Duplicate Prevention & Live Progress** — Skips already-downloaded items at the same quality (including cross-matching Instagram share tokens vs. shortcodes), retries transient HTTP `403` / `429` / `5xx` errors, isolates per-track subtitle failures, and cleans temporary files cleanly on cancellation.
- **Unified In-App Updates & Redacted Diagnostics** — Checks GitHub Releases for **Zardit** app updates (SHA-256 verified) and updates `yt-dlp` / the Android extraction **Engine** (PyPI SHA-256 verification + rollback to built-in on Desktop), plus one-click redacted **Copy diagnostics** / `--diagnostics`.

---

## 📦 Installation

Prebuilt packages on [GitHub Releases](https://github.com/Cptmaverick-22/zardit/releases/latest) are recommended: Linux and Windows bundles include Python, PySide6, bundled fonts, `yt-dlp`, **FFmpeg**, and **Deno**; the Android APK targets `arm64-v8a` with R8 shrinking, native media muxing, and an optional slim FFmpeg add-on APK.

| OS | Package | Build & Verification Status |
|---|---|---|
| **Linux (x86_64)** | `Zardit-<version>-x86_64.AppImage` | Release build + Linux CI (Pyflakes, desktop validation & unit suite) |
| **Windows 10 / 11 (x64)** | `Zardit-<version>-win64-setup.exe` or `portable.zip` | Release build + Windows CI (Pyflakes & unit suite) |
| **Android 7.0+ (`arm64-v8a`)** | `Zardit-<version>-android-arm64.apk` (+ optional `Zardit-FFmpeg-Addon-<version>-android-arm64.apk`) | Release APKs + Android CI (`testDebugUnitTest` & release builds) |
| **macOS** | Source install (`brew` + `.venv`) | Source path provided; no prebuilt `.dmg` published |

### Verify Release Downloads (Recommended)
Every release includes `SHA256SUMS.txt`. Verify your download before installing:

- **Linux:**
  ```bash
  sha256sum -c SHA256SUMS.txt --ignore-missing
  ```
- **Windows PowerShell:**
  ```powershell
  Get-FileHash .\Zardit-<version>-win64-setup.exe -Algorithm SHA256
  ```

### Linux (AppImage — Recommended)
```bash
chmod +x Zardit-*-x86_64.AppImage
./Zardit-*-x86_64.AppImage
```
- Launch Terminal UI: `./Zardit-*-x86_64.AppImage --cli`
- Print diagnostics: `./Zardit-*-x86_64.AppImage --diagnostics`
- Register desktop app-menu icon & `zardit` / `zardit-cli` commands locally:
  ```bash
  ./packaging/linux/install_local.sh ~/Applications/Zardit-<version>-x86_64.AppImage
  ```

### Windows (Installer & Portable ZIP)
- **Installer (`Zardit-<version>-win64-setup.exe`):** Per-user install (no admin rights required), Start Menu / optional Desktop shortcuts, and optional `zardit-cli` `PATH` entry.
- **Portable (`Zardit-<version>-win64-portable.zip`):** Extract anywhere and run `Zardit.exe` (GUI) or `zardit-cli.exe` in **Windows Terminal**.

### Android (`arm64-v8a` APK)
1. Open `Zardit-<version>-android-arm64.apk` on an Android 7.0+ (`arm64-v8a`) device and allow **"Install unknown apps"** if prompted.
2. Grant notification permission when asked (required for background download-service progress).
3. *(Optional)* Install **FFmpeg Addon** directly from **Settings → Add-ons → FFmpeg Addon** if you want **MP3 conversion** or **MP4 soft-subtitle embedding**.

---

<details>
<summary><strong>Install from Source (Linux, Windows, macOS)</strong></summary>

#### Requirements
- **Python 3.11 – 3.13** *(CI-tested matrix; releases built on 3.13)*
- **FFmpeg** (merges video/audio, converts MP3/images, embeds cover art & `mov_text` soft subtitles)
- **Deno** (solves YouTube JavaScript extraction challenges)

#### Linux (from source)
*Fedora (with full FFmpeg from RPM Fusion for MP3 encoding):*
```bash
sudo dnf install python3 git curl unzip
sudo dnf install https://mirrors.rpmfusion.org/free/fedora/rpmfusion-free-release-$(rpm -E %fedora).noarch.rpm
sudo dnf swap ffmpeg-free ffmpeg --allowerasing
```

*Ubuntu / Debian / Linux Mint (Ubuntu 24.04+):*
```bash
sudo apt update
sudo apt install python3 python3-venv python3-pip git curl unzip ffmpeg libxcb-cursor0
```

*Install Deno, clone, and run:*
```bash
curl -fsSL https://deno.land/install.sh | sh
export PATH="$HOME/.deno/bin:$PATH"

git clone https://github.com/Cptmaverick-22/zardit.git
cd zardit
python3 -m venv .venv
source .venv/bin/activate
python -m pip install --upgrade pip
pip install -r requirements.txt
python zardit_app.py
```

#### Windows (from source)
```powershell
winget install Gyan.FFmpeg
winget install DenoLand.Deno
# Reopen terminal after installing, then:
git clone https://github.com/Cptmaverick-22/zardit.git
cd zardit
py -m venv .venv
.venv\Scripts\Activate.ps1
python -m pip install --upgrade pip
pip install -r requirements.txt
python zardit_app.py
```

#### macOS (from source)
```bash
brew install python ffmpeg deno git
git clone https://github.com/Cptmaverick-22/zardit.git
cd zardit
python3 -m venv .venv
source .venv/bin/activate
python -m pip install --upgrade pip
pip install -r requirements.txt
python zardit_app.py
```

</details>

---

## 🚀 Running from Source

| Action | Linux / macOS | Windows |
|---|---|---|
| Activate `.venv` | `source .venv/bin/activate` | `.venv\Scripts\Activate.ps1` |
| Unified launcher (GUI) | `python zardit_app.py` | `python zardit_app.py` |
| Unified launcher (CLI) | `python zardit_app.py --cli` | `python zardit_app.py --cli` |
| Window app directly | `python gui.py` | `python gui.py` |
| Terminal app directly | `python main.py` | `python main.py` |
| Force CLI theme | `python main.py --theme dark` | `python main.py --theme dark` |
| Diagnostics report | `python zardit_app.py --diagnostics` | `python zardit_app.py --diagnostics` |

---

## 🖥️ Using the Desktop App

The Desktop app uses native OS window chrome with a `220px` left sidebar rail (`Downloader ^1`, `History ^2`, `Settings ^3`, live inline transfer card, and quick footer actions for **IG / FB Access**, **Updates**, and **Theme**). Below `680px`, the sidebar collapses automatically to a compact top navigation bar.

1. **Paste, Drop, or Quick-Detect:** Paste a link (`Ctrl+Shift+V` / **Paste & Fetch**), drag a URL or `.txt` batch file onto the dashed dropzone, click a **Quick launch** tile, or accept the passive clipboard banner (`Ctrl+L` focuses the URL input).
2. **Split-Scroll Workspace (`>= 860px`):** Once fetched, the media card, save location, live progress, and status banner stay pinned on the left while format tabs (`Video (MP4)` / `Audio` / `Image`) and the primary action footer stay pinned on the right over an independently scrollable options list (stacks cleanly in a single scroll view below `860px`).
3. **Ordered Video Options:** Inside **Video (MP4)**, controls appear in order: **Video formats → Subtitles** (**Video Only**, **Video + Subtitles** as `.srt` / embedded MP4 / both, or **Subtitles Only**) **→ Clip range** (dual-handle slider, quick presets, `MM:SS` / `HH:MM:SS`).
4. **History Table (`Ctrl+2`):** Aligned `MEDIA / SIZE / SAVED / ACTIONS` table with thumbnails (grayscale + `"File missing from disk"` notice when moved/deleted), `All / Video / Audio / Image / Subs` filters, total saved storage summary, **Play**, **Folder** (Reveal in Folder), and **Remove**.
5. **Settings (`Ctrl+3`):** Centered 2-column layout with full-width **Default audio format** & **Fragment streams** dropdowns, **Default video quality** & **Playlist downloads**, **Preferences & privacy** (**Speed limit**, opt-in **SponsorBlock**, **Incognito mode**, **Embed chapters**, **Crop audio artwork (1:1)**, **Force IPv4**, **ASCII-safe filenames**, and **Organize subfolders**), **Auto / Light / Dark** theme selector, **7 accent color swatches**, **Keyboard Shortcuts** card, and a 4-card utility row (**IG / FB**, **Updates**, **Open Logs**, **About**).
   - **IG / FB Option 1 — Browser Cookies:** Pick a signed-in browser (**Chrome, Firefox, Edge, Brave, Chromium, Opera, or Vivaldi**); only the browser name is stored in `settings.json`.
   - **IG / FB Option 2 — Paste Page Source (100% Offline):** Copy page source (`Ctrl+U` or `?__a=1&__d=dis`) and parse offline in memory.

---

## 💻 Using the Terminal App

Start it with `zardit-cli`, `./Zardit-*-x86_64.AppImage --cli`, or `python main.py`:

```text
  ╭─ ▶ Zardit v2.1.1 ──────────────────────────────────────────────────────────╮
  │                                                                            │
  │  Tagline       Blaze through videos, audio & playlists across every platf… │
  │  Save to       ~/Downloads/Zardit                                          │
  │  Theme         Auto (Dark)                                                 │
  │  IG / FB Auth  Mozilla Firefox                                             │
  │  License       GPL-3.0-or-later                                            │
  │  Sites         YouTube · Instagram · Facebook · X · Threads                │
  │  Tools         FFmpeg ✔   Deno ✔                                           │
  │  ────────────────────────────────────────────────────────────────────────  │
  │    [1]         Download Video                         Single video as MP4  │
  │    [2]         Download Audio                       MP3 or original audio  │
  │    [3]         Download Playlist                     Batch select & range  │
  │    [S]         Download Subtitles        Subtitles only (.srt) without vi… │
  │    [I]         Download Image                Photo, gallery, or thumbnail  │
  │    [4]         Download Location                     Change output folder  │
  │    [5]         Updates                           Zardit app & yt-dlp engine  │
  │    [H]         Download History                   View, play & manage (3)  │
  │    [G]         IG / FB Access              Private IG/FB cookies or source │
  │    [T]         Switch Theme                          Current: Auto (Dark)  │
  │    [6]         Exit                                      Quit application  │
  │                                                                            │
  ╰───────────────────────────────────────────────────── Enter a choice below ─╯
```

- Enter **`1`–`6`**, **`S`**, **`I`**, **`H`**, **`G`**, or **`T`** (`tc` to cycle themes, or launch with `--theme auto|light|dark`).
- In **`[H] Download History`**, enter **`F <term|type>`** (e.g., `F subs` or `F audio`) to filter, **`R <#>`** to remove, **`C`** to clear, or a number to play.
- Direct / batch CLI mode: `zardit-cli --url "<URL>" --kind video --quality 1080 --start 00:30 --end 01:15`, or `zardit-cli --urls-file urls.txt --kind audio --quality 320 --concurrency 2`.
- Optional CLI flags: `--embed-chapters` / `--no-embed-chapters`, `--sponsorblock off|mark|remove`, `--incognito`, `--ipv4`, `--rate-limit <MB/s>`, and `--restrict-filenames`.
- Press **`Q`** to go back, or **`Ctrl+C`** to cancel cleanly.

---

## 📱 Using the Android App

1. **Paste, Share, or Quick-Detect:** Paste a link and tap **Paste & Fetch** / **Fetch** (with a **Cancel** action while extracting), tap a **Quick browse** app tile, share a link to **Zardit** (manual preview) or **Quick download** (background!), or accept the passive clipboard banner.
2. **Inspect & Configure:** Tap any preview image to open the swipeable pinch-to-zoom lightbox. Switch cleanly between **Video**, **Audio** (`Original M4A` or `128–320 kbps MP3` with addon), and **Image** (`Original` / `PNG` / `JPG` / `WebP`), select tracks in the **Subtitles** bottom sheet (`Video only` / `Video + subs` / `Subs only`), or trim single tracks with the slim dual-handle **Clip range** `RangeSlider` and presets.
3. **Morphing Floating Dock:** Choose **Frosted** (default), **Solid**, or **Liquid Glass** blur styles in **Settings**. Active transfers morph directly inside the floating dock pill (`Pause / Resume / Cancel` + `2dp` edge progress bar) with a single collapsed pill mode and tab backstack navigation (`Home → History → Settings → Back`).
4. **History & Settings:** Date-grouped **History** with borderless `All / Video / Audio / Image / Subs` filters and async missing-file detection (dimmed grayscale thumbnail + amber note). **Settings** includes a symmetric `3×2` default video quality grid (`2160p–360p`), audio dropdown, **7 accent colors**, **Parallel fragment streams** (`2x / 4x / 6x`), **Multi-part boost** (up to 4-chunk ranged HTTP), **Quick download** preferences, Wi-Fi only mode, optional **FFmpeg Addon**, and SHA-256 verified **Updates**.

### ⚡ Quick Download (Android)

Android's share sheet exposes **two** Zardit targets whenever you share a link from YouTube, Instagram, Facebook, X, or Threads:
- **Zardit** — opens the app for full preview and manual format picking.
- **Quick download** — downloads directly in the background without opening the main app UI.

Configure it under **Settings → Quick download**:
- **Show in Share sheet:** Enable or hide the `Quick download` entry in Android's share menu.
- **Configure before download:**
  - *Off (default):* Starts downloading immediately on share with a short toast and foreground progress notification.
  - *On:* Opens a compact Zardit-styled translucent bottom sheet directly over the source app to adjust **Download type** (`Audio` | `Video` | `Image`), **Format preference** (`2160p–360p`, `Audio format`, `Image format`), **Download subtitles**, and **Save thumbnail** before starting.
- **Automatic playlists, carousels & queueing:** Downloads all items in shared playlists, carousels, and multi-image posts automatically; queues consecutive Quick download shares in FIFO order while a transfer is active; respects Wi-Fi-only mode and duplicate checks; and taps straight into Zardit prefilled on failure.

---

## 🎞️ Quality and Formats

| Media Type | Desktop (Linux / Windows / macOS) | Android (`arm64-v8a`) |
|---|---|---|
| **Video (MP4)** | `144p`–`2160p` (source-dependent). Prefers H.264 up to `1080p`; AV1 / VP9 + FFmpeg muxing at `1440p` / `2160p`; embeds `covr` cover artwork. | Native MP4 muxing (H.264 / HEVC / VP9 / AV1) via Media3 `Mp4Muxer` + `MediaMuxer` plus pure-Kotlin `covr` cover-art embedding without FFmpeg. |
| **Subtitles** | Multi-track **Manual** & **Auto** `.srt` sidecars, `mov_text` embedded MP4 subtitles via FFmpeg, or both; **Subtitles Only** mode. | Multi-track **Manual** & **Auto** `.srt` sidecars (including WebVTT-to-SRT) out of the box; `mov_text` MP4 embedding via the optional **FFmpeg Addon**. |
| **Audio** | MP3 (`128–320 kbps`) with cover art & metadata tags, or Original audio (`.m4a`). | Original audio (`.m4a` / AAC) out of the box, plus `128–320 kbps` MP3 with the optional **FFmpeg Addon**. |
| **Images & Mixed** | **Original**, **PNG**, **JPG**, or **WebP** keeping native aspect ratio; **Video & Photos** mixed carousels. | **Original**, **PNG**, **JPG**, or **WebP** across photos, thumbnails, playlists & **Video & Photos** mixed carousels. |

> **Limitations:** Live streams, upcoming premieres, and DRM-protected or subscriber-only media are not supported. On Android, mid-GOP clip trimming snaps start timestamps to the nearest preceding video keyframe for lossless A/V sync.

---

## 🔄 Updating Zardit & `yt-dlp` / Extraction Engine

- **Zardit App Updates:** Desktop (**Settings → Updates** / CLI **`[5]`**) and Android (**Updates**) check GitHub Releases for newer builds (including hotfixes on the same version tag), verify **SHA-256** hashes, and hand off to the installer/APK on confirmation. Background checks run **once every 24 hours** by default; toggle **Check updates on every launch** inside the **Updates** dialog (Desktop & Android) to bypass the 24-hour cache on startup while keeping automatic checks enabled.
- **`yt-dlp` / Engine Updates:** Desktop checks PyPI (`check_updates: false` in `settings.json` to disable daily checks), verifies **SHA-256** checksums, smoke-tests source updates, activates on restart, and lets you roll back to the built-in version anytime. Android updates the on-device extraction **Engine** directly from **Updates**.

---

## 📁 Where Files and Settings Are Stored

Downloads go into **`Zardit`** inside your Downloads folder by default (respecting XDG `user-dirs.dirs` on Linux and `Downloads/Zardit` via MediaStore/SAF on Android).

| System | Config Directory |
|---|---|
| **Linux** | `~/.config/zardit/` (or `$XDG_CONFIG_HOME/zardit/`) |
| **Windows** | `%APPDATA%\zardit\` |
| **macOS** | `~/Library/Application Support/zardit/` |

| File / Folder | Purpose |
|---|---|
| `settings.json` | Download folder, defaults, theme, accent, concurrency, `ig_browser` name (never cookies), and update preferences. |
| `history.json` | Download history shared between GUI and CLI. |
| `zardit.log` | Rotating application log (`.1`, `.2`). |
| `updates/` | Downloaded PyPI `yt-dlp` wheel updates and activation state. |

On **Android**, preferences, history, and optional AES-GCM encrypted IG/FB cookies stay in private app storage (`filesDir` / `SharedPreferences`), while downloads go to `Downloads/Zardit` or your chosen SAF folder.

### File Naming
```text
<Title> [<quality>] [<media id>].<extension>
```
Examples: `Loose Emotions EP 12 [720p] [ZG98zgaVIGg].mp4`, `Loose Emotions EP 12 [192kbps] [ZG98zgaVIGg].mp3`, `Loose Emotions EP 12 [720p] [ZG98zgaVIGg].en.srt`.

---

## 🔒 Privacy

- **Zero accounts or telemetry:** No analytics, tracking SDKs, or Zardit servers. Network requests go only to media sources, update endpoints (PyPI / GitHub Releases), and — strictly when opted in for YouTube — `sponsor.ajay.app` for **SponsorBlock**. Android enforces `network_security_config.xml` (`cleartextTrafficPermitted="false"`, system CAs only), `allowBackup="false"`, API 29+ scoped `xml-v29/file_paths.xml`, APK v2/v3 signing, signature-verified `FfmpegAddonProvider` IPC, hardened no-file-access WebViews, and strict cookie-domain + redirect-hop header stripping.
- **Local-only private Instagram & Facebook handling:** Desktop saves only the selected browser name (or parses pasted page source offline). Android stores minimal session cookies encrypted with **Android Keystore (`AES/GCM/NoPadding`)**.
- **Sanitized diagnostics:** Logs and diagnostic exports strip tracking parameters (`si=`, `utm_*`, etc.), mask your home path with `~`, and redact cookies, headers, and Bearer tokens.

---

## 🛠️ Troubleshooting

| Problem | What to try |
|---|---|
| Fetch fails or formats missing | Update `yt-dlp` / **Engine** via **Updates**, confirm the post is public (or connect **IG / FB** locally), and retry. |
| HTTP `403` or `429` | Rate limit or temporary block — wait a few minutes instead of retrying rapidly. |
| Private IG/FB failed in Chrome/Edge (Windows) | Windows Chrome/Edge (`v130+`) often lock/encrypt cookies while open; use **Firefox** or **IG / FB → Paste Page Source (100% Offline)**. |
| Quick download not appearing in Android Share sheet | Confirm **Settings → Quick download → Show in Share sheet** is ON; some launchers cache share targets briefly after toggle. |
| New downloads don't appear in History | Check **Settings → Incognito mode** — when enabled, new downloads and playlist selections are intentionally not recorded (the empty History view also shows this hint). |
| Android MP3 or MP4 soft-subtitle embedding unavailable | Install **FFmpeg Addon** in **Settings → Add-ons** (separate `.srt` subtitles work without it). Chapter embedding & SponsorBlock segment removal also require a companion addon built with `ffmetadata`/`concat` demuxers. |
| "Could not load Qt platform plugin" (Linux) | Install `xcb-util-cursor` (Fedora) or `libxcb-cursor0` (Ubuntu/Debian). |
| MP3 / cover art fails on Fedora | Replace `ffmpeg-free` with full `ffmpeg` from RPM Fusion (`dnf swap ffmpeg-free ffmpeg --allowerasing`). |
| Garbled text in Windows CLI | Launch `zardit-cli.exe` in **Windows Terminal** instead of legacy `cmd.exe`. |

---

## 👨‍💻 For Developers

```text
zardit/
├── zardit_app.py          # Unified GUI/CLI launcher (calls updater.activate() first)
├── gui.py                 # Desktop app (PySide6 frameless studio UI)
├── main.py                # Terminal app (Rich CLI)
├── downloader.py          # Extraction, downloads, playlists, subtitles, galleries & cover art
├── updater.py             # PyPI yt-dlp updater (stdlib only)
├── config.py              # Constants, defaults & atomic settings persistence
├── theme.py               # Dark/Light/Auto palettes, 7 accent presets & QSS builder
├── history.py             # Shared download history
├── logs.py                # Rotating logs & redacted diagnostics
├── desktop.py             # Notifications & OS open/reveal helpers
├── zardit_core/           # urls, formats, naming, errors, images, media_probe, threads, instagram, facebook, app_updater
├── assets/
│   ├── fonts/             # Bundled variable TTFs (Plus Jakarta Sans, DM Sans, JetBrains Mono)
│   └── zardit.{ico,png,svg}
├── android/               # Kotlin, Jetpack Compose, Material 3 (arm64-v8a)
│   ├── app/src/main/kotlin/io/github/cptmaverick_22/zardit/
│   │   ├── MainActivity.kt            # Compose entry point, ACTION_SEND & clipboard hook
│   │   ├── QuickDownloadActivity.kt   # Transparent share-sheet target & overlay sheet
│   │   ├── ZarditApp.kt               # Async engine init
│   │   ├── data/                      # ZarditPrefs, HistoryStore, EncryptedCookieStore, IG/FB auth, DiagnosticLog
│   │   ├── downloader/                # ZarditEngine, MediaTransfer, SubtitleDownloader, PlatformExtractors, ZarditParser, QuickDownloadResolver, ChapterHelper, NativeMuxer, Mp4CoverArt, AppUpdater, FfmpegAddonManager, MediaModels
│   │   ├── service/                   # DownloadService (FGS + FIFO Quick download queue)
│   │   └── ui/                        # theme/ (Color, Type, Theme) & main/ (MainScreen, HomeTab, HistoryTab, SettingsTab, FloatingDock, ModalSheets, UpdatesDialog)
│   ├── app/src/main/res/              # font/ (variable TTFs), xml/ & xml-v29/ (NSC, FileProvider, backup rules)
│   ├── app/src/test/                  # JVM unit tests & shared cross-platform fixture loader
│   └── ffmpeg-addon/                  # Optional slim arm64-v8a FFmpeg addon module
├── docs/release-notes/    # Per-version release notes
├── packaging/             # Android FFmpeg build script, Linux AppImage & Windows PyInstaller/Inno Setup
├── .github/workflows/     # Linux CI, Windows CI, Android CI & zero-artifact Release workflow
└── tests/                 # Desktop, core, subtitle, updater, privacy, GUI/CLI & shared JSON fixture tests
```

> **Important:** `updater.activate()` must execute before anything imports `yt_dlp`. Keep it at the top of any desktop entry point.

### Run Tests & Lint Locally
```bash
# Linux / macOS — Desktop Python lint & full test suite
pip install -r requirements-dev.txt
python -m pyflakes config.py desktop.py downloader.py gui.py history.py logs.py main.py theme.py updater.py zardit_app.py zardit_core tests
QT_QPA_PLATFORM=offscreen python -m unittest discover -s tests -v

# Android JVM tests, debug APKs & lint
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug :ffmpeg-addon:assembleDebug --no-daemon
```

```powershell
# Windows PowerShell — Desktop Python lint & full test suite
pip install -r requirements-dev.txt
python -m pyflakes config.py desktop.py downloader.py gui.py history.py logs.py main.py theme.py updater.py zardit_app.py zardit_core tests
$env:QT_QPA_PLATFORM = "offscreen"
python -m unittest discover -s tests -v

# Android JVM tests, debug APKs & lint
cd android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug :ffmpeg-addon:assembleDebug --no-daemon
```

### Build Packages Locally
- **Linux AppImage:** `pip install pyinstaller && ./packaging/linux/build_appimage.sh`
- **Windows x64 Installer & Portable ZIP:** `pip install pyinstaller && powershell -ExecutionPolicy Bypass -File packaging\windows\build_windows.ps1`
- **Android APKs (`arm64-v8a`):** `cd android && ./gradlew :app:assembleRelease :ffmpeg-addon:assembleRelease --no-daemon` *(Windows: `.\gradlew.bat`)*

---

## 🗺️ Roadmap

- Multi-item background download queue for Desktop GUI (matching Android's Quick download FIFO queue)
- Expanded Android Jetpack Compose UI & instrumentation test coverage (`androidTest`)
- Continued upstream extractor resilience and packaging polish

## 📜 Legal and Responsible Use

Zardit is intended only for downloading media you own, have permission to download, or are legally authorized to save. Respect copyright laws and platform Terms of Service. Zardit is not affiliated with, endorsed by, or sponsored by YouTube, Instagram, Facebook, X, or Threads.

## License

Licensed under the [GNU General Public License v3.0 or later (GPL-3.0-or-later)](LICENSE). Copyright © 2026 Cptmaverick-22.
