"""Application constants and per-user settings.

Settings live in the user's config folder, not next to the program, so an
installed (read-only) copy of the app can still save them.
"""

import json
import logging
import os
import sys
import tempfile
import threading
import time
from pathlib import Path

log = logging.getLogger("zardit")
_SETTINGS_LOCK = threading.RLock()

APP_NAME = "Zardit"
APP_SLUG = "zardit"
APP_TAGLINE = "Blaze through videos, audio & playlists across every platform."
APP_VERSION = "2.1.1"   # The only place the version is set.
APP_LICENSE = "GPL-3.0-or-later"

IG_BROWSERS = ("chrome", "firefox", "edge", "brave", "chromium", "opera", "vivaldi")
IG_BROWSER_LABELS = {
    "chrome": "Google Chrome",
    "firefox": "Mozilla Firefox",
    "edge": "Microsoft Edge",
    "brave": "Brave",
    "chromium": "Chromium",
    "opera": "Opera",
    "vivaldi": "Vivaldi",
}

AUDIO_BITRATES = [128, 192, 256, 320]
ORIGINAL_AUDIO = "original"     # Source audio saved as it is, no conversion
AUDIO_CHOICES = AUDIO_BITRATES + [ORIGINAL_AUDIO]
PLAYLIST_QUALITIES = [2160, 1440, 1080, 720, 480, 360]

DEFAULT_FRAGMENT_CONCURRENCY = 4
MAX_FRAGMENT_CONCURRENCY = 8
DEFAULT_PLAYLIST_CONCURRENCY = 1
MAX_PLAYLIST_CONCURRENCY = 4

RATE_LIMIT_CHOICES = [0, 1, 2, 5, 10, 20]  # 0 = Unlimited, otherwise MB/s
SPONSORBLOCK_MODES = ("off", "remove", "mark")
SPONSORBLOCK_CATEGORIES = ("sponsor", "selfpromo", "interaction")
MEDIA_SUBFOLDERS = {
    "video": "Videos",
    "audio": "Audio",
    "image": "Images",
    "subtitles": "Subtitles",
}

ORIGINAL_IMAGE = "original"
IMAGE_FORMATS = [ORIGINAL_IMAGE, "png", "jpg", "webp"]


def rate_limit_label(mbps):
    """How a download speed cap reads on screen."""

    try:
        val = int(mbps or 0)
    except (TypeError, ValueError):
        val = 0
    return "Unlimited" if val <= 0 else f"{val} MB/s"


def sponsorblock_label(mode):
    """How a SponsorBlock mode reads on screen."""

    return {
        "remove": "Remove segments",
        "mark": "Mark sponsors",
    }.get(str(mode or "off").strip().lower(), "Off")


def audio_label(setting):
    """How an audio choice reads on screen."""

    if setting == ORIGINAL_AUDIO:
        return "Original audio (no conversion)"

    return f"{setting} kbps MP3"


def image_label(setting):
    """How an image format choice reads on screen."""

    if setting == ORIGINAL_IMAGE:
        return "Original image (no conversion)"

    return f"{str(setting).upper()} image"

# --------------------------------------------------------------------------
# Locations
# --------------------------------------------------------------------------

def _xdg_config_home():
    return Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config")


def _config_dir():
    """Per-user config folder for each operating system."""

    if sys.platform == "win32":
        base = Path(
            os.environ.get("APPDATA") or Path.home() / "AppData" / "Roaming"
        )
    elif sys.platform == "darwin":
        base = Path.home() / "Library" / "Application Support"
    else:
        base = _xdg_config_home()

    return base / APP_SLUG


CONFIG_DIR = _config_dir()
SETTINGS_FILE = CONFIG_DIR / "settings.json"

def default_download_dir():
    """The 'Zardit' folder inside the user's Downloads folder."""

    downloads = Path.home() / "Downloads"

    if sys.platform.startswith("linux"):
        # Respect the desktop's Downloads folder, which may be translated.
        try:
            text = (_xdg_config_home() / "user-dirs.dirs").read_text(
                encoding="utf-8"
            )

            for line in text.splitlines():
                if line.startswith("XDG_DOWNLOAD_DIR="):
                    value = line.split("=", 1)[1].strip().strip('"')
                    downloads = Path(value.replace("$HOME", str(Path.home())))
                    break

        except OSError:
            pass

    return downloads / APP_NAME


# --------------------------------------------------------------------------
# Reading and writing settings
# --------------------------------------------------------------------------

def _read_json(path):
    """Return a dict from a JSON file, or None if missing or invalid."""

    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None

    return data if isinstance(data, dict) else None


def _write_settings(settings):
    """Save settings atomically (write a unique temporary file, then replace)."""

    with _SETTINGS_LOCK:
        CONFIG_DIR.mkdir(parents=True, exist_ok=True)
        fd, tmp_name = tempfile.mkstemp(
            dir=str(CONFIG_DIR),
            prefix=f"{SETTINGS_FILE.stem}.",
            suffix=".tmp",
        )
        temporary_file = Path(tmp_name)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                json.dump(settings, handle, indent=4)
            os.replace(temporary_file, SETTINGS_FILE)
        except Exception:
            temporary_file.unlink(missing_ok=True)
            raise


def load_settings():
    """Return saved settings, or an empty dict if missing or broken."""

    with _SETTINGS_LOCK:
        return _read_json(SETTINGS_FILE) or {}


def save_setting(key, value):
    """Save one setting without losing the others."""

    with _SETTINGS_LOCK:
        settings = load_settings()
        settings[key] = value
        _write_settings(settings)

def remember_setting(key, value):
    """Save a preference, ignoring failures (not worth an error)."""

    try:
        save_setting(key, value)
    except OSError:
        pass


MAX_PLAYLIST_SELECTIONS = 50
_PLAYLIST_SELECTIONS_KEY = "playlist_selections"


def get_playlist_selection(url_key: str) -> dict | None:
    """Return a saved selection record for a hashed canonical URL, or None."""

    if not isinstance(url_key, str) or not url_key.strip():
        return None

    with _SETTINGS_LOCK:
        raw = load_settings().get(_PLAYLIST_SELECTIONS_KEY)
        if not isinstance(raw, dict):
            return None
        entry = raw.get(url_key.strip())
        return dict(entry) if isinstance(entry, dict) else None


def save_playlist_selection(url_key: str, entry: dict) -> None:
    """Persist a bounded LRU per-URL playlist/carousel selection record."""

    if get_incognito_mode():
        return

    if not isinstance(url_key, str) or not url_key.strip() or not isinstance(entry, dict):
        return

    clean_key = url_key.strip()
    record = dict(entry)
    record["updated_at"] = int(time.time())

    with _SETTINGS_LOCK:
        settings = load_settings()
        raw = settings.get(_PLAYLIST_SELECTIONS_KEY)
        selections = dict(raw) if isinstance(raw, dict) else {}
        selections.pop(clean_key, None)
        selections[clean_key] = record

        # Prune invalid entries and enforce bounded LRU capacity.
        valid_items = [
            (k, v)
            for k, v in selections.items()
            if isinstance(k, str) and isinstance(v, dict)
        ]
        if len(valid_items) > MAX_PLAYLIST_SELECTIONS:
            valid_items.sort(key=lambda kv: int(kv[1].get("updated_at") or 0))
            valid_items = valid_items[-MAX_PLAYLIST_SELECTIONS:]

        settings[_PLAYLIST_SELECTIONS_KEY] = dict(valid_items)
        try:
            _write_settings(settings)
        except OSError:
            pass


def clear_playlist_selection(url_key: str) -> None:
    """Remove any saved selection record for a hashed canonical URL."""

    if not isinstance(url_key, str) or not url_key.strip():
        return

    clean_key = url_key.strip()
    with _SETTINGS_LOCK:
        settings = load_settings()
        raw = settings.get(_PLAYLIST_SELECTIONS_KEY)
        if not isinstance(raw, dict) or clean_key not in raw:
            return
        selections = dict(raw)
        selections.pop(clean_key, None)
        settings[_PLAYLIST_SELECTIONS_KEY] = selections
        try:
            _write_settings(settings)
        except OSError:
            pass


def get_ig_browser():
    """Return the configured browser name for local Instagram cookies, or None."""

    value = load_settings().get("ig_browser")
    if isinstance(value, str):
        norm = value.strip().lower()
        if norm in IG_BROWSERS:
            return norm
    return None


def save_ig_browser(browser):
    """Save or clear the local browser used for Instagram cookies."""

    norm = str(browser or "").strip().lower()
    if norm not in IG_BROWSERS:
        norm = None
    save_setting("ig_browser", norm)
    return norm

# --------------------------------------------------------------------------
# Download folder
# --------------------------------------------------------------------------

def get_download_dir(create=True):
    """Return the saved download folder, or the default if unusable.

    With create=False nothing is created on disk, which suits status
    displays such as the diagnostics report.
    """

    saved_path = load_settings().get("download_dir")
    fallback = default_download_dir()

    try:
        if isinstance(saved_path, str) and saved_path.strip():
            download_dir = Path(saved_path).expanduser().resolve()

            if download_dir.exists() and not download_dir.is_dir():
                raise ValueError("Saved download path is not a directory.")

            if create:
                download_dir.mkdir(parents=True, exist_ok=True)

            return download_dir

    except (OSError, ValueError) as error:
        log.warning(
            "The saved download folder %s can't be used (%s); using %s",
            saved_path, error, fallback,
        )

    if create:
        fallback.mkdir(parents=True, exist_ok=True)

    return fallback.resolve()

def save_download_dir(path):
    """Validate and save the preferred download directory."""

    if not str(path).strip():
        raise ValueError("Directory cannot be empty.")

    download_dir = Path(path).expanduser().resolve()

    if download_dir.exists() and not download_dir.is_dir():
        raise ValueError("The selected path is not a directory.")

    download_dir.mkdir(parents=True, exist_ok=True)

    save_setting("download_dir", str(download_dir))

    return download_dir


def resource_dir():
    """Return the root directory containing bundled assets and build metadata."""

    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))


def get_build_info():
    """Return embedded release build metadata (commit, built_at epoch) if available."""

    info_path = resource_dir() / "build_info.json"
    info = {"version": APP_VERSION, "commit": "", "built_at": 0}
    try:
        if info_path.is_file():
            raw = json.loads(info_path.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                info["commit"] = str(raw.get("commit") or "").strip()
                built = raw.get("built_at")
                if isinstance(built, (int, float)):
                    info["built_at"] = int(built)
    except (OSError, ValueError):
        pass
    return info


def get_fragment_concurrency():
    """Return bounded parallel fragment count (1..8) for DASH/HLS downloads."""

    raw = load_settings().get("fragment_concurrency", DEFAULT_FRAGMENT_CONCURRENCY)
    try:
        value = int(raw)
    except (TypeError, ValueError):
        value = DEFAULT_FRAGMENT_CONCURRENCY
    return max(1, min(value, MAX_FRAGMENT_CONCURRENCY))


def save_fragment_concurrency(count):
    """Persist bounded parallel fragment count (1..8)."""

    try:
        value = max(1, min(int(count), MAX_FRAGMENT_CONCURRENCY))
    except (TypeError, ValueError):
        value = DEFAULT_FRAGMENT_CONCURRENCY
    save_setting("fragment_concurrency", value)
    return value


def get_playlist_concurrency():
    """Return bounded concurrent playlist item worker count (1..4)."""

    raw = load_settings().get("playlist_concurrency", DEFAULT_PLAYLIST_CONCURRENCY)
    try:
        value = int(raw)
    except (TypeError, ValueError):
        value = DEFAULT_PLAYLIST_CONCURRENCY
    return max(1, min(value, MAX_PLAYLIST_CONCURRENCY))


def save_playlist_concurrency(count):
    """Persist bounded concurrent playlist item worker count (1..4)."""

    try:
        value = max(1, min(int(count), MAX_PLAYLIST_CONCURRENCY))
    except (TypeError, ValueError):
        value = DEFAULT_PLAYLIST_CONCURRENCY
    save_setting("playlist_concurrency", value)
    return value


def _get_bool_setting(key: str, default: bool = False) -> bool:
    raw = load_settings().get(key, default)
    return raw if isinstance(raw, bool) else default


def _save_bool_setting(key: str, enabled: bool) -> bool:
    val = bool(enabled)
    save_setting(key, val)
    return val


def get_incognito_mode() -> bool:
    """When True, skip recording history and per-URL playlist selections."""

    return _get_bool_setting("incognito_mode", False)


def save_incognito_mode(enabled: bool) -> bool:
    return _save_bool_setting("incognito_mode", enabled)


def get_crop_audio_artwork() -> bool:
    """When True, center-crop embedded audio cover art to a 1:1 square."""

    return _get_bool_setting("crop_audio_artwork", False)


def save_crop_audio_artwork(enabled: bool) -> bool:
    return _save_bool_setting("crop_audio_artwork", enabled)


def get_rate_limit_mbps() -> int:
    """Return download rate limit in MB/s (0 means unlimited)."""

    raw = load_settings().get("rate_limit_mbps", 0)
    try:
        value = int(raw)
    except (TypeError, ValueError):
        return 0
    return value if value in RATE_LIMIT_CHOICES else 0


def save_rate_limit_mbps(mbps: int) -> int:
    try:
        value = int(mbps or 0)
    except (TypeError, ValueError):
        value = 0
    if value not in RATE_LIMIT_CHOICES:
        value = 0
    save_setting("rate_limit_mbps", value)
    return value


def get_force_ipv4() -> bool:
    """When True, force yt-dlp requests and downloads over IPv4."""

    return _get_bool_setting("force_ipv4", False)


def save_force_ipv4(enabled: bool) -> bool:
    return _save_bool_setting("force_ipv4", enabled)


def get_restrict_filenames() -> bool:
    """When True, limit output filenames to ASCII-safe characters."""

    return _get_bool_setting("restrict_filenames", False)


def save_restrict_filenames(enabled: bool) -> bool:
    return _save_bool_setting("restrict_filenames", enabled)


def get_sponsorblock_mode() -> str:
    """Return opt-in SponsorBlock mode ('off', 'remove', or 'mark')."""

    raw = str(load_settings().get("sponsorblock_mode", "off") or "off").strip().lower()
    return raw if raw in SPONSORBLOCK_MODES else "off"


def save_sponsorblock_mode(mode: str) -> str:
    norm = str(mode or "off").strip().lower()
    if norm not in SPONSORBLOCK_MODES:
        norm = "off"
    save_setting("sponsorblock_mode", norm)
    return norm


def get_embed_chapters() -> bool:
    """When True, embed native media chapters into downloaded video/audio."""

    return _get_bool_setting("embed_chapters", False)


def save_embed_chapters(enabled: bool) -> bool:
    return _save_bool_setting("embed_chapters", enabled)


def get_check_updates_every_launch() -> bool:
    """When True, check for app and yt-dlp updates on every launch instead of once per 24h."""

    return _get_bool_setting("check_updates_every_launch", False)


def save_check_updates_every_launch(enabled: bool) -> bool:
    return _save_bool_setting("check_updates_every_launch", enabled)


def get_organize_subfolders() -> bool:
    """When True, route downloads into Videos/, Audio/, Images/, Subtitles/."""

    return _get_bool_setting("organize_subfolders", False)


def save_organize_subfolders(enabled: bool) -> bool:
    return _save_bool_setting("organize_subfolders", enabled)