<div align="center">

<img src="assets/zardit.png" width="120" height="120" alt="Zardit Logo" />

# Zardit

**A privacy-conscious, cross-platform media downloader.**

*Blaze through videos, audio, subtitles, images, playlists & mixed carousels via a Desktop GUI, a Terminal UI, or an Android app.*

[![Latest Release](https://img.shields.io/github/v/release/Cptmaverick-22/zardit?style=for-the-badge&color=e63946)](https://github.com/Cptmaverick-22/zardit/releases/latest)
[![Linux CI](https://img.shields.io/github/actions/workflow/status/Cptmaverick-22/zardit/ci-linux.yml?branch=main&label=Linux%20CI&style=for-the-badge)](https://github.com/Cptmaverick-22/zardit/actions/workflows/ci-linux.yml)
[![Windows CI](https://img.shields.io/github/actions/workflow/status/Cptmaverick-22/zardit/ci-windows.yml?branch=main&label=Windows%20CI&style=for-the-badge)](https://github.com/Cptmaverick-22/zardit/actions/workflows/ci-windows.yml)
[![Android CI](https://img.shields.io/github/actions/workflow/status/Cptmaverick-22/zardit/ci-android.yml?branch=main&label=Android%20CI&style=for-the-badge)](https://github.com/Cptmaverick-22/zardit/actions/workflows/ci-android.yml)
[![Python](https://img.shields.io/badge/Python-3.11%E2%80%933.15-3776AB?style=for-the-badge&logo=python&logoColor=white)](https://www.python.org/)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(arm64)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Cptmaverick-22/zardit/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge)](LICENSE)

[Downloads](#-installation) · [Compatibility](#supported-platforms--interfaces) · [Features](#-features) · [Desktop](#-using-the-window-app) · [Terminal](#-using-the-terminal-app) · [Android](#-using-the-android-app) · [Privacy](#-privacy) · [Developers](#-for-developers)

</div>

---

> **Responsible use:** Only download content that you own, have permission to download, or are otherwise legally authorized to save. See [Legal and responsible use](#-legal-and-responsible-use).

## Supported Platforms & Interfaces

Zardit builds a complete application layer on top of [`yt-dlp`](https://github.com/yt-dlp/yt-dlp) across **three interfaces**:

- **Desktop App (`gui.py` / `Zardit`)** — Responsive PySide6 interface with a clean 3-tab **Downloader / History / Settings** shell, loading skeleton cards, drag-and-drop URL/`.txt` support, keyboard shortcuts, passive clipboard quick-detect, **Auto / Light / Dark** themes, clickable platform quick-launch tiles, one-tap **Paste & Fetch**, **IG / FB** private access (local browser cookies or offline page-source parser), visual **Clip Range** sliders & presets, multi-track **Subtitle** workflows, **Video & Photos** mixed carousel controls, interactive gallery previews, built-in **History** management with **Reveal in Folder**, and unified **Updates** (Zardit app + `yt-dlp`).
- **Terminal App (`main.py` / `zardit-cli`)** — Themed Rich menu-driven CLI plus direct `--url` / `--urls-file` batch downloads and `--start`/`--end` clip trimming, sharing settings, **IG / FB** access, multi-track subtitles (`.srt` / embedded MP4), app & `yt-dlp` updates, and searchable/filterable download history with the desktop app.
- **Android App (`android/`)** — Material 3 Jetpack Compose companion app (`arm64-v8a`) featuring a floating pill dock with **Liquid Glass**, **Frosted**, and **Solid** themes (plus scroll-aware minimize/expand, dock-only morphing active-transfer pill, and tab backstack navigation), **Home / History / Settings** tabs, shimmer loading skeletons, swipeable pinch-to-zoom lightbox preview, visual Material 3 clip `RangeSlider` + presets, passive clipboard resume suggestions, `LazyColumn` **History** with **Subs** filter, Material 3 multi-track **Subtitle** sheet, optional slim **FFmpeg Addon** (MP3 + MP4 `mov_text` soft subtitles), Android **Share-sheet** integration, **Auto / Light / Dark** themes + selectable **Accent Colors** (`Red`, `Blue`, `Green`, `Purple`, `Teal`, `Orange`, `Pink`), foreground download service & notifications, native `MediaMuxer` + Media3 `Mp4Muxer` assembly, Storage Access Framework (`Downloads/Zardit`), SHA-256 verified in-app **Updates**, and local AES-256-GCM encrypted **IG / FB** sign-in.

### Platform Compatibility

Media extraction depends on upstream platforms and the extractors shipped in your active `yt-dlp` / Android Engine version. Platform layouts, authentication gates, regional rules, and rate limits can change without notice — compatibility below is **best-effort and not a guarantee that every URL, account, or post type will work at all times**.

| Platform | Videos | Audio | Subtitles | Images / Galleries | Notes |
|---|---|---|---|---|---|
| **YouTube** | MP4 (`144p`–`2160p` desktop / Android) + Playlists | MP3 (desktop / Android + addon) / M4A | Manual & original auto-captions (`.srt` or embedded MP4) | Thumbnails (`Original` / PNG / JPG / WebP) | Deno recommended on desktop for JS challenges |
| **Instagram** | Reels, Posts & Video Slides | MP3 / Original | Track-dependent | Single photos, thumbnails, photo & mixed photo+video carousels | Private/follow-only posts require local **IG / FB** setup |
| **Facebook** | Videos & Reels | MP3 / Original | Track-dependent | Single & Multi-photo posts | Availability varies on login-gated posts |
| **X (Twitter)** | Videos | MP3 / Original | Track-dependent | Images | Some posts require session/upstream updates |
| **Threads** | Videos (including `/share/` links) & Video Slides | MP3 / Original | Track-dependent | Images, photo & mixed photo+video carousels | Higher DASH tiers & `/embed` slides resolved automatically |

Other websites supported by `yt-dlp` may also work, but are **best-effort** and not actively regression-tested.

---

## ✨ Features

### Downloading & Formats
- **Video as MP4** — Clean, deduplicated resolution list with estimated file sizes per stream (including probed direct-stream size estimates) and embedded MP4 cover-art thumbnails (`covr` atom) preserved across clips and soft subtitles on Desktop, CLI, and Android. *(Note: Linux GNOME Files / Nautilus uses system video-frame thumbnailers rather than `covr`, while Windows Explorer, macOS Finder, KDE Dolphin, VLC, and Android media taggers read embedded `covr` directly.)*
- **Time-Range Clip Downloads (Desktop, CLI & Android)** — Specify **Start** and **End** timestamps (`MM:SS` or `HH:MM:SS`), drag visual dual-handle clip range sliders, or tap quick presets (**First 30s**, **First 1m**, **Last 30s**) to download trimmed clips of single videos or audio tracks without touching full-length files; Desktop uses lossless stream copy when keyframe-aligned and re-encodes mid-GOP only when needed, CLI supports `--start`/`--end`, and Android trims natively with Media3.
- **Advanced Subtitle Workflows (Desktop, CLI & Android)** — Select **multiple subtitle tracks** simultaneously across languages while keeping **Manual** and **Auto** tracks independent (auto-translated `tlang=` duplicates filtered out). Choose from three modes:
  - **Video Only** — Standard MP4 download.
  - **Video + Subtitles** — Save **Separate `.srt`** sidecars, **Embed in MP4** (`mov_text` soft subtitles via FFmpeg), or **Both**.
  - **Subtitles Only** — Download `.srt` files directly without downloading or processing video (on Android, separate `.srt` and WebVTT-to-SRT conversion work without the FFmpeg addon).
- **Audio** — Desktop supports **128, 192, 256, or 320 kbps MP3** (with embedded cover art and metadata tags) or original audio. Android saves **Original / M4A** directly out of the box and supports **128–320 kbps MP3** via the optional in-app **FFmpeg** addon (keeping the main APK slim).
- **Images & Mixed Photo+Video Carousels** — Download native **Original** images or convert to **PNG**, **JPG**, or **WebP** across standalone photos, video thumbnails, playlists, and carousels. Mixed Instagram/Threads carousels preserve each slide's true media type under **Video & Photos** with independent video quality and image format controls (`[Photo]` / `[Video]` badges and `All / Photos / Videos / None` quick filters on Android).
- **Playlists & Smart Ranges** — Download everything, enter ranges like `1-3, 5, 8-10`, filter by title (desktop), or toggle individual items. Desktop GUI and Android automatically remember your last partial range and item selection per URL (stored via hashed URL keys with safe item-ID matching) and let you reset with one tap. Pasting a single video URL from inside a playlist lets you choose between downloading just that item or the full playlist. Background prefetching prepares the next playlist item while the current item downloads.

### Interface, Reliability & Convenience
- **Interface, Workflow & Modernization** — Structured loading skeletons while fetching across Desktop and Android; Desktop drag-and-drop URL/`.txt` link dropzone, keyboard shortcuts (`Ctrl+L`, `Ctrl+Shift+V`, `Ctrl+1..3`, `Esc`), and **Reveal in Folder** in History; passive in-memory clipboard quick-detect banners (`Fetch` / `Dismiss` — never auto-fetching without user action); swipeable pinch-to-zoom Android media lightbox pager; manual Android **Accent Colors**; and **Auto / Light / Dark** themes everywhere.
- **Android Floating Dock & Backstack Navigation** — Choose between **Liquid Glass**, **Frosted**, and **Solid** dock styles in **Settings**. Includes scroll-aware minimize/expand, a morphing active-transfer pill (`Pause` / `Resume` / `Cancel`) paired with live Home transfer details, and tab backstack navigation (`Home → History → Settings → Back → History → Home`).
- **Live Progress & Clean Cancel** — Real-time progress, speed, downloaded bytes, ETA (desktop), partial-failure isolation for multi-track subtitles, and automatic cleanup of leftover temporary files when cancelled.
- **Duplicate Prevention & Session Reuse** — Skips already-downloaded items at the same quality (including cross-matching Instagram share tokens vs. shortcodes across Desktop and Android), and caches recent desktop lookups for 15 minutes to speed up repeat fetches.
- **Retries & Disk-Space Safety** — Retries selected transient HTTP `403` / `429` / `5xx` errors and checks free storage before starting desktop downloads.
- **Unified In-App Updates** — Checks GitHub Releases for **Zardit** app updates (with SHA-256 verification and Android APK installer handoff) and updates `yt-dlp` / the Android extraction **Engine** (Desktop verifies PyPI SHA-256 checksums with rollback to built-in).
- **OS Integration & Diagnostics** — Linux notifications (`notify-send`), Windows Start Menu/taskbar integration, Android Share-sheet + notifications, and redacted **Copy diagnostics** / `--diagnostics` reports.

---

## 📦 Installation

Prebuilt packages on [GitHub Releases](https://github.com/Cptmaverick-22/zardit/releases/latest) are recommended: Linux and Windows bundles include Python, PySide6, `yt-dlp`, **FFmpeg**, and **Deno**; the Android APK targets `arm64-v8a` with R8 shrinking, native media muxing, and an optional slim FFmpeg add-on APK.

| OS | Package | Build & Verification Status |
|---|---|---|
| **Linux (x86_64)** | `Zardit-<version>-x86_64.AppImage` | Release build + Linux CI (Pyflakes, desktop validation & unit suite) |
| **Windows 10 / 11 (x64)** | `Zardit-<version>-win64-setup.exe` or `portable.zip` | Release build + Windows CI (Pyflakes & unit suite) |
| **Android 7.0+ (`arm64-v8a`)** | `Zardit-<version>-android-arm64.apk` (+ optional `Zardit-FFmpeg-Addon-<version>-android-arm64.apk`) | Release APKs + Android CI (`testDebugUnitTest` & release builds) |
| **macOS** | Source install (`brew` + `.venv`) | Source path provided; no prebuilt `.dmg` published |

> **Note:** CI builds confirm compilation and automated tests pass; they do not replace live testing on every target device and OS configuration. Check each release page for exact attached assets.

### Verify Release Downloads (Recommended)
When a release includes `SHA256SUMS.txt`, verify your download before installing:

- **Linux:**
  ```bash
  sha256sum -c SHA256SUMS.txt --ignore-missing
  ```
- **Windows PowerShell:**
  ```powershell
  Get-FileHash .\Zardit-<version>-win64-setup.exe -Algorithm SHA256
  ```
  Compare the printed hash with the matching line in `SHA256SUMS.txt`.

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
  *(Run `./packaging/linux/install_local.sh` without arguments to create desktop/CLI launchers backed by your local `.venv`.)*

### Windows (Installer & Portable ZIP)
- **Installer (`Zardit-<version>-win64-setup.exe`):** Per-user install (no admin rights required), Start Menu / optional Desktop shortcuts, and optional `zardit-cli` `PATH` entry.
- **Portable (`Zardit-<version>-win64-portable.zip`):** Extract anywhere and run `Zardit.exe` (GUI) or `zardit-cli.exe` in **Windows Terminal**.

### Android (`arm64-v8a` APK)
1. Open `Zardit-<version>-android-arm64.apk` on an Android 7.0+ (`arm64-v8a`) device and allow **"Install unknown apps"** if prompted.
2. Grant notification permission when asked (required for background download-service progress).
3. *(Optional)* Install **FFmpeg Addon** directly from **Settings → FFmpeg Addon** if you want **MP3 conversion** or **MP4 soft-subtitle embedding**.

---

<details>
<summary><strong>Install from Source (Linux, Windows, macOS)</strong></summary>

#### Requirements
- **Python 3.11 – 3.15**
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
Use **Windows Terminal** (recommended over `cmd.exe`):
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
*(If PowerShell blocks activation scripts, run `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` once.)*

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

## 🖥️ Using the Window App

1. **Paste, Drop, or Quick-Detect a link:** Paste a URL (`Ctrl+Shift+V` / **Paste & Fetch**), drag a link or `.txt` file onto the window, or use the passive clipboard quick-detect banner when switching back into Zardit (`Ctrl+L` focuses the URL bar).
2. Review the structured preview card (thumbnail, platform & format badge, title, creator, duration/date, or gallery count).
3. Choose **Video (MP4)** (or **Video & Photos** for mixed carousels), **Audio (MP3 / M4A)**, or **Image**.
4. Pick your **quality, clip range, format, or subtitle tracks** — your defaults and per-URL selections are remembered automatically:
   - Optionally adjust the **Clip range** via the dual-handle slider, quick presets (**First 30s**, **First 1m**, **Last 30s**), or `MM:SS` / `HH:MM:SS` inputs.
   - Under **Video**, switch between **Video Only**, **Video + Subtitles** (**Separate `.srt`**, **Embed in MP4**, or **Both**), and **Subtitles Only**, and search/select multiple **Manual** and **Auto** subtitle tracks from the compact subtitle drawer.
   - For playlists or galleries, select items via checkboxes, ranges (`1-3, 5, 8-10`), title filter, or the image preview modal. Mixed carousels expose separate **Video quality** and **Image quality** controls.
5. Check **Save to** (**Change…** to pick another folder) and click **Download** (`Esc` closes drawers or cancels an active transfer).
6. Use the **History** tab (`Ctrl+2`) to filter (`All / Video / Audio / Image / Subs`), play, **Reveal in Folder**, or remove past downloads alongside total saved storage metrics.
7. Open the **Settings** tab (`Ctrl+3`) to configure default video/audio quality, default download folder, **Auto / Light / Dark** appearance, **IG / FB** private access, unified **Updates** + daily check toggle, log folder access, and **About**:
   - **IG / FB Option 1 — Browser Cookies:** Pick a signed-in browser (**Chrome, Firefox, Edge, Brave, Chromium, Opera, or Vivaldi**). Zardit saves only the browser name in `settings.json` and lets `yt-dlp` read that browser's cookie store in memory during requests.
   - **IG / FB Option 2 — Paste Page Source (100% Offline):** Open the post in your browser, press **`Ctrl+U`** (or open `?__a=1&__d=dis`), copy the source, and extract video, audio, or carousels completely offline inside Zardit.

---

## 💻 Using the Terminal App

Start it with `zardit-cli`, `./Zardit-*-x86_64.AppImage --cli`, or `python main.py`:

```text
  ╭─ ▶ Zardit v1.9.0 ──────────────────────────────────────────────────────────╮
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

  › Choose an option (1-6, S = subs, I = image, H = history, G = IG, T = theme): 
```

- Enter **`1`–`6`**, **`S`**, **`I`**, **`H`**, **`G`**, or **`T`** (`tc` to quick-cycle **Auto / Light / Dark**, or launch with `--theme auto|light|dark`).
- Choose **`[S] Download Subtitles`** for direct `.srt` downloads without video, or select **Video + Subtitles** (`Separate .srt`, `Embed in MP4`, or `Both`) when downloading via **`[1]`**.
- In **`[H] Download History`**, enter **`F <term|type>`** (e.g., `F subs` or `F audio`) to filter entries by type or keyword, **`R <#>`** to remove, **`C`** to clear, or a number to play.
- Run non-interactive direct or batch downloads directly from the shell: `zardit-cli --url "<URL>" --kind video --quality 1080 --start 00:30 --end 01:15`, or `zardit-cli --urls-file urls.txt --kind audio --quality 320 --concurrency 2`.
- Choose **`[G] IG / FB Access`** to pick a signed-in browser or paste/load saved page HTML/JSON offline.
- Type **`Q`** at prompts to go back, or press **`Ctrl+C`** during a download to cancel cleanly.

---

## 📱 Using the Android App

1. **Paste, Share, or Quick-Detect a link:** Paste a URL and tap **Paste & Fetch** / **Fetch**, pick a **Quick browse platform** app, share links into **Zardit** via Android **Share**, or tap **Fetch** on the passive clipboard suggestion banner when returning to the app.
2. **Inspect & Choose Mode, Quality, Clips & Subtitles:** Tap any preview image or carousel zoom icon to open the swipeable, pinch-to-zoom lightbox (with an inline selection toggle). Switch between **Video (MP4)** (or **Video & Photos** on mixed carousels), **Audio** (**Original M4A**, or **128–320 kbps MP3** with the optional FFmpeg addon), and **Image** (**Original**, **PNG**, **JPG**, or **WebP**). Optionally trim single tracks via the Material 3 clip `RangeSlider`, quick presets, or `MM:SS` / `HH:MM:SS` fields, and select **Manual** / **Auto** subtitle tracks from the subtitle bottom sheet.
3. **Floating Dock & Output Folder:** Saves to `Downloads/Zardit` by default, or any folder picked via **Settings** / **Change…** (Storage Access Framework). Monitor live speed/percentage and **Pause / Resume / Cancel** directly in the morphing floating dock pill, and navigate back cleanly across visited tabs (`Home → History → Settings → Back`).
4. **History with Thumbnails, Filters & File Cleanup:** Scroll smoothly through virtualized `LazyColumn` **History** cards with **All / Video / Audio / Image / Subs** filters, total saved storage summary, **Open**, **Share**, remove single entries, or **Clear all** (`History only` vs. `Delete files too`). MP4/M4A downloads embed cover artwork (`covr`) directly and invoke `MediaScanner` indexing on Android `< 10` for file managers.
5. **Optional Instagram & Facebook Sign-In (`IG/FB`):** Tap **IG/FB** at the top to sign in locally (`Android Keystore AES-256-GCM`) using a realistic WebView session that persists across app updates.
6. **Settings, Accent Colors, Boost & Updates (`Settings` / `Updates`):** Configure theme (**Auto / Light / Dark** + manual **Accent color** swatches), **Dock style** (**Liquid Glass**, **Frosted**, or **Solid**), default video quality, default audio format, **Parallel fragment streams** (`2x`/`4x`/`6x`), **Multi-part download boost** (3-chunk parallel range transfers), Wi-Fi only mode, optional slim **FFmpeg Addon**, **Engine** (`yt-dlp`) updates, and **Zardit** app updates (with SHA-256 verification).

---

## 🎞️ Quality and Formats

| Media Type | Desktop (Linux / Windows / macOS) | Android (`arm64-v8a`) |
|---|---|---|
| **Video (MP4)** | `144p`–`2160p` (source-dependent). Prefers H.264 up to `1080p`; uses AV1 / VP9 + FFmpeg muxing at `1440p` / `2160p`; embeds `covr` cover artwork. | Native MP4 muxing (H.264 / HEVC / VP9 / AV1) via Jetpack Media3 `Mp4Muxer` + Android `MediaMuxer` plus pure-Kotlin `covr` cover-art embedding without bundling FFmpeg. |
| **Subtitles** | Multi-track **Manual** & **Auto** `.srt` sidecars, `mov_text` embedded MP4 subtitles via FFmpeg, or both; **Subtitles Only** mode. | Multi-track **Manual** & **Auto** `.srt` sidecars (including WebVTT-to-SRT) out of the box; `mov_text` MP4 embedding via the optional **FFmpeg Addon**. |
| **Audio** | MP3 (`128`, `192`, `256`, `320 kbps`) with cover art & metadata tags, or Original audio (`.m4a`). | Original audio (`.m4a` / AAC) out of the box, plus `128`–`320 kbps` MP3 with the optional in-app **FFmpeg Addon**. |
| **Images & Mixed** | **Original** or converted to **PNG** (lossless), **JPG**, or **WebP** while keeping native aspect ratio; **Video & Photos** mixed carousels. | **Original** or converted to **PNG**, **JPG**, or **WebP** across photos, video thumbnails, playlists & **Video & Photos** mixed carousels. |

> **Limitations:** Live streams, upcoming premieres, and DRM-protected or subscriber-only media are not supported. On Instagram and Facebook, even with local **IG / FB** auth enabled, access depends on your account's permissions and upstream APIs.

---

## 🔄 Updating Zardit & `yt-dlp` / Extraction Engine

Outdated extractors are the #1 reason fetches suddenly fail when platforms update their pages.

- **Zardit App Updates:** Both Desktop (**Settings → Updates** / CLI **`[5]`**) and Android (**Updates** / **Settings**) check GitHub Releases for newer builds (including hotfixes on the same version tag), verify **SHA-256** hashes, and launch the downloaded installer/APK on your confirmation.
- **`yt-dlp` / Engine Updates:**
  - **Desktop:** Open **Updates** inside the **Settings** tab (or **`[5]`** in the CLI). Zardit checks PyPI (`check_updates: false` in `settings.json` to disable daily checks), verifies **SHA-256** checksums, smoke-tests source updates, activates on restart, and lets you roll back to **"Use the built-in version"** any time.
  - **Android:** Open **Updates** in the top bar (or **Settings → Accounts & Updates**) to update the on-device extraction **Engine**.

---

## 📁 Where Files and Settings Are Stored

Downloads go into **`Zardit`** inside your Downloads folder by default (respecting XDG `user-dirs.dirs` on Linux and `Downloads/Zardit` via MediaStore/SAF on Android). Playlists and galleries are organized into subfolders.

| System | Config Directory |
|---|---|
| **Linux** | `~/.config/zardit/` (or `$XDG_CONFIG_HOME/zardit/`) |
| **Windows** | `%APPDATA%\zardit\` |
| **macOS** | `~/Library/Application Support/zardit/` |

| File / Folder | Purpose |
|---|---|
| `settings.json` | Saved download folder, quality/format/subtitle defaults, theme, `ig_browser` name (never cookies), and update preference. |
| `history.json` | Download history shared between GUI and CLI. |
| `zardit.log` | Rotating application log (`.1`, `.2`). |
| `updates/` | Downloaded PyPI `yt-dlp` wheel updates and activation state. |

On **Android**, preferences (including dock style & theme), history, and optional AES-GCM encrypted Instagram/Facebook cookies stay in the app's private data directory (`filesDir` / `SharedPreferences`), while downloads go to `Downloads/Zardit` or your selected SAF folder.

### File Naming
```text
<Title> [<quality>] [<media id>].<extension>
```
Examples: `Loose Emotions EP 12 [720p] [ZG98zgaVIGg].mp4`, `Loose Emotions EP 12 [192kbps] [ZG98zgaVIGg].mp3`, `Loose Emotions EP 12 [720p] [ZG98zgaVIGg].en.srt`.
Titles are sanitized for Linux, Windows, macOS, and Android SAF (`:` -> ` -`, `/ \ |` -> `-`, `"` -> `'`, `? * < >` stripped, Windows reserved names like `CON` / `NUL` prefixed with `_`, and byte-length safe truncation).

---

## 🔒 Privacy

- **Zero accounts or telemetry:** No analytics, tracking SDKs, or Zardit servers. Network calls go only to the media source and update endpoints (PyPI for desktop `yt-dlp` updates, and GitHub Releases for Zardit app / FFmpeg addon updates). Android enforces `network_security_config.xml` (`cleartextTrafficPermitted="false"`, system CAs only), `allowBackup="false"`, APK Signature Scheme v2/v3, signature-verified `FfmpegAddonProvider` IPC, hardened no-file-access WebViews, and strict cookie-domain + redirect-hop header stripping.
- **Local-only private Instagram & Facebook handling:**
  - On Desktop, **Option 1** saves only the selected browser name in `settings.json` (`null` when turned off) and reads your browser's cookies in memory; **Option 2** parses pasted source text offline in memory.
  - On Android, optional Instagram / Facebook sign-in stores only minimal session cookies encrypted locally with **Android Keystore (`AES/GCM/NoPadding`)**, clears temporary WebView state after extraction, and can be wiped with one tap.
- **Sanitized diagnostics:** Desktop logs and reports strip share-tracking parameters (`si=`, `utm_*`, etc.), mask your home directory with `~`, and redact IG/FB session cookies and bearer tokens; Android diagnostics apply the same cookie, tracking-parameter, and bearer-token redactions before storage and in exported reports. **Always review diagnostic output before sharing it publicly.**

---

## 🛠️ Troubleshooting

| Problem | What to try |
|---|---|
| Fetch fails or formats missing | Update `yt-dlp` / **Engine** via **Updates**, confirm the post is public (or connect **IG / FB** locally if private), and retry. |
| HTTP `403` or `429` | Rate limit or temporary block — wait a few minutes instead of retrying rapidly. |
| Private IG/FB failed in Chrome/Edge (Windows) | Windows Chrome/Edge (`v130+`) often lock or encrypt cookie databases while open; use **Firefox** or **IG / FB → Paste Page Source (100% Offline)**. |
| Android MP3 or MP4 soft-subtitle embedding unavailable | Install or update **FFmpeg Addon** in **Settings → FFmpeg Addon** (separate `.srt` subtitles work without the addon). |
| "Could not load Qt platform plugin" (Linux) | Install `xcb-util-cursor` (Fedora) or `libxcb-cursor0` (Ubuntu/Debian). |
| MP3 / cover art fails on Fedora | Replace `ffmpeg-free` with full `ffmpeg` from RPM Fusion (`dnf swap ffmpeg-free ffmpeg --allowerasing`). |
| Garbled text in Windows CLI | Launch `zardit-cli.exe` in **Windows Terminal** instead of legacy `cmd.exe`. |

### Reporting a Problem
1. Update Zardit and `yt-dlp` / **Engine** first via **Updates**.
2. Click **Copy diagnostics** (Desktop GUI), run `zardit-cli --diagnostics` / `python zardit_app.py --diagnostics`, or tap **Copy Diagnostics** in Android **Settings** / **Updates** / error cards.
3. **Review and strip anything personal** (usernames, private URLs, paths, or tokens — never attach cookie databases or credentials) and open a [GitHub Issue](https://github.com/Cptmaverick-22/zardit/issues).

---

## 👨‍💻 For Developers

```text
zardit/
├── zardit_app.py          # Unified GUI/CLI launcher (activates updater first)
├── gui.py                 # Desktop app (PySide6)
├── main.py                # Terminal app (Rich)
├── downloader.py          # Extraction, downloads, playlists, subtitles, galleries & image conversion
├── updater.py             # PyPI yt-dlp updater (stdlib only)
├── config.py              # Constants, defaults & settings persistence
├── theme.py               # Auto / Light / Dark palettes and QSS
├── history.py             # Shared download history
├── logs.py                # Rotating logs & redacted diagnostics
├── desktop.py             # Notifications & OS file/folder openers (open & reveal)
├── zardit_core/           # Shared core modules (URLs, errors, naming, formats, IG/FB, Threads, images, media probe, app updater)
├── android/               # Android app (Kotlin, Jetpack Compose, Material 3)
│   ├── app/src/main/kotlin/io/github/cptmaverick_22/zardit/
│   │   ├── MainActivity.kt        # Compose entry point, ACTION_SEND & clipboard focus hook
│   │   ├── ZarditApp.kt           # Engine initialization
│   │   ├── data/                  # Prefs, HistoryStore, EncryptedCookieStore, IG/FB auth, DiagnosticLog
│   │   ├── downloader/            # ZarditEngine, MediaTransfer, SubtitleDownloader, PlatformExtractors, ZarditParser, NativeMuxer, Mp4CoverArt, AppUpdater, FfmpegAddonManager, MediaModels
│   │   ├── service/               # DownloadService foreground notification worker
│   │   └── ui/                    # Material 3 screens, Lightbox, ViewModel, Dock themes, Settings, History (LazyColumn), Dialogs & Dynamic Theme
│   ├── app/src/test/              # Android JVM unit tests & shared cross-platform fixture loader
│   └── ffmpeg-addon/              # Optional slim arm64-v8a FFmpeg addon module (MP3 & mov_text muxing)
├── assets/                # SVG, PNG & multi-resolution ICO icons
├── docs/release-notes/    # Per-release changelogs
├── packaging/
│   ├── android/           # Custom slim arm64 FFmpeg build script
│   ├── linux/             # AppImage build script, AppRun, .desktop, AppStream & install_local.sh
│   └── windows/           # Windows PyInstaller spec, PowerShell build script & Inno Setup (.iss)
├── .github/workflows/     # Linux CI, Windows CI, Android CI & tagged Release workflow
├── requirements.txt
├── requirements-dev.txt
└── tests/                 # Desktop, core, subtitle, updater, privacy, GUI/CLI & shared JSON fixture test suites
```

> **Important:** `updater.activate()` must execute before anything imports `yt_dlp`. Keep it at the top of any desktop entry point.

### Run Tests & Lint Locally
```bash
# Desktop Python tests & Pyflakes lint
pip install -r requirements-dev.txt
QT_QPA_PLATFORM=offscreen python -m unittest discover -s tests -v
python -m pyflakes config.py desktop.py downloader.py gui.py history.py logs.py main.py theme.py updater.py zardit_app.py zardit_core/*.py tests/*.py

# Android JVM unit tests
cd android
./gradlew testDebugUnitTest --no-daemon
```

### Build Packages Locally
- **Linux AppImage:**
  ```bash
  pip install pyinstaller
  ./packaging/linux/build_appimage.sh   # or pass --use-system-tools
  ```
- **Windows x64 Installer & Portable ZIP:**
  ```powershell
  pip install pyinstaller
  powershell -ExecutionPolicy Bypass -File packaging\windows\build_windows.ps1
  ```
- **Android APK (`arm64-v8a`):**
  ```bash
  cd android
  ./gradlew :app:assembleRelease :ffmpeg-addon:assembleRelease --no-daemon
  ```

### Contributing
- Keep changes focused, add or update tests for changed behavior (parsing, format selection, cleanup, updater, or privacy rules), and report which local checks you ran.
- Never commit real credentials, browser cookie databases, session tokens, or private media fixtures.
- Open an issue before large refactors or new platform additions so maintenance trade-offs can be discussed first.

---

## 🗺️ Roadmap

Priorities may shift as upstream platforms change; listed items are goals rather than commitments:

- Multi-item background download queue across Desktop GUI and Android
- Expanded Android Jetpack Compose UI & instrumentation test coverage (`androidTest`)
- Continued upstream extractor resilience and packaging polish

## 📜 Legal and Responsible Use

Zardit is intended only for downloading media you own, have permission to download, or are legally authorized to save. Respect copyright laws and platform Terms of Service. Zardit is not affiliated with, endorsed by, or sponsored by YouTube, Instagram, Facebook, X, or Threads.

## License

Licensed under the [GNU General Public License v3.0 or later (GPL-3.0-or-later)](LICENSE). Copyright © 2026 Cptmaverick-22.
