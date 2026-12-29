"""Zardit - modern terminal interface (Rich)."""

import argparse
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import shutil
import subprocess
import sys
import threading

import updater

updater.activate()   # Must run before anything imports yt-dlp.

from updater import UpdateError
from zardit_core import app_updater
from zardit_core.app_updater import AppUpdateError
from zardit_core.formats import (
    SUBTITLE_MODE_SUBTITLES_ONLY,
    SUBTITLE_MODE_VIDEO_ONLY,
    SUBTITLE_MODE_VIDEO_WITH_SUBS,
    is_image_gallery_entries,
    parse_clip_timestamp,
    validate_clip_range,
)

from rich import box
from rich.console import Console
from rich.markup import escape
from rich.padding import Padding
from rich.panel import Panel
from rich.progress import (
    BarColumn,
    DownloadColumn,
    Progress,
    SpinnerColumn,
    TextColumn,
    TimeRemainingColumn,
    TransferSpeedColumn,
)
from rich.rule import Rule
from rich.table import Table
from rich.theme import Theme

from config import (
    APP_LICENSE,
    APP_NAME,
    APP_TAGLINE,
    APP_VERSION,
    AUDIO_CHOICES,
    IG_BROWSER_LABELS,
    IG_BROWSERS,
    IMAGE_FORMATS,
    PLAYLIST_QUALITIES,
    RATE_LIMIT_CHOICES,
    SPONSORBLOCK_MODES,
    audio_label,
    get_download_dir,
    get_ig_browser,
    get_incognito_mode,
    get_playlist_concurrency,
    image_label,
    load_settings,
    remember_setting,
    save_download_dir,
    save_ig_browser,
)

from desktop import notify, open_file, open_folder

from downloader import (
    SUBTITLE_DELIVERY_BOTH,
    SUBTITLE_DELIVERY_EMBED,
    SUBTITLE_DELIVERY_SEPARATE,
    DownloadError,
    PlaylistInfo,
    PlaylistLinkError,
    Reporter,
    _normalize_playlist_entries,
    audio_format_options,
    detect_platform,
    download_audio,
    download_image,
    download_playlist,
    download_subtitles,
    download_video,
    extract_media_url,
    extract_subtitle_tracks,
    fetch_playlist,
    fetch_video_info,
    format_duration,
    format_file_size,
    has_playlist_and_video,
    image_format_options,
    is_image_only_info,
    normalize_subtitle_selections,
    parse_instagram_source,
    parse_range,
    playlist_video_format_options,
    subtitle_availability_summary,
    subtitle_track_display,
    subtitle_track_type_label,
    summarize_video,
    video_format_options,
)

from history import (
    add_history_entry,
    clear_history,
    load_history,
    remove_history_entry,
)
from logs import LOG_FILE, diagnostics_text, setup_logging
from theme import (
    TERMINAL_PALETTES,
    THEME_LABELS,
    THEME_MODES,
    cycle_theme_mode,
    get_saved_theme,
    normalize_theme_mode,
    resolve_terminal_theme,
    save_theme,
)


MIN_UI_WIDTH = 46
MAX_UI_WIDTH = 88
SIDE_MARGIN = 2


def build_console(theme_mode=None):
    """Create a Rich Console styled for the resolved light or dark theme."""

    resolved = resolve_terminal_theme(theme_mode)
    return Console(theme=Theme(TERMINAL_PALETTES[resolved]))


theme_mode = get_saved_theme()
console = build_console(theme_mode)


def refresh_console(new_mode=None):
    """Update the active console when the theme preference changes."""

    global theme_mode, console
    if new_mode is not None:
        theme_mode = save_theme(new_mode)
    console = build_console(theme_mode)
    return console


# --------------------------------------------------------------------------
# Responsive layout & output helpers
# --------------------------------------------------------------------------

def ui_width():
    """Responsive content width that respects terminal margins."""

    available = max(MIN_UI_WIDTH, console.width - (SIDE_MARGIN * 2))
    return min(available, MAX_UI_WIDTH)


def is_compact():
    """True when the terminal is narrow and needs compact layouts."""

    return ui_width() < 62


def truncate_middle(text, limit):
    """Shorten long text (such as paths) cleanly from the middle."""

    text = str(text)
    if len(text) <= limit or limit < 10:
        return text

    keep = (limit - 1) // 2
    return f"{text[:keep]}…{text[-keep:]}"


def print_block(renderable, top=1, bottom=0):
    """Print a renderable with consistent horizontal and vertical margins."""

    console.print(Padding(renderable, (top, SIDE_MARGIN, bottom, SIDE_MARGIN)))


def print_line(markup="", highlight=False):
    """Print styled text aligned with the outer left margin."""

    console.print(Padding(markup, (0, SIDE_MARGIN)), highlight=highlight)


def print_section(title):
    """Print a clean horizontal divider for a workflow step."""

    rule = Rule(
        f"[accent.bold]{escape(title)}[/]",
        style="border",
        align="left",
    )
    print_block(Padding(rule, (0, 0)), top=1, bottom=0)


def status_panel(message, title, border_style="card.border", icon=""):
    """Render a compact rounded status banner."""

    prefix = f"{icon}  " if icon else ""
    return Panel(
        f"{prefix}{message}",
        title=f"[{border_style}]{escape(title)}[/]",
        title_align="left",
        border_style=border_style,
        box=box.ROUNDED,
        width=ui_width(),
        padding=(0, 2),
    )


def prompt_line(label, hint=None):
    """Prompt the user with consistent indentation and styling."""

    hint_text = f" [muted]({escape(hint)})[/]" if hint else ""
    return console.input(
        f"\n  [accent.bold]›[/] [prompt]{escape(label)}[/]{hint_text}: "
    ).strip()


# --------------------------------------------------------------------------
# Terminal display of download events
# --------------------------------------------------------------------------

class RichReporter(Reporter):
    """Shows download events using Rich."""

    STYLES = {"info": "info", "warning": "warning", "error": "error"}

    def __init__(self):
        self.bar = None
        self.task = None

    def message(self, text, level="info"):
        style = self.STYLES.get(level)
        if style:
            print_line(f"[{style}]{escape(text)}[/]")
        else:
            print_line(escape(text))

    def stage(self, text):
        print_line(f"[warning]• {escape(text)}[/]")

    def playlist_item(self, number, total, title):
        console.print()
        print_line(
            f"[accent.bold]({number}/{total})[/] [heading]{escape(title)}[/]"
        )

    def progress(self, downloaded, total, speed, eta):
        if self.bar is None:
            columns = [
                TextColumn("  "),
                SpinnerColumn(style="accent"),
                TextColumn("[accent.bold]Downloading[/]"),
                BarColumn(
                    bar_width=None,
                    style="border",
                    complete_style="progress.bar",
                    finished_style="progress.complete",
                ),
                TextColumn("[heading]{task.percentage:>5.1f}%[/]"),
            ]

            if not is_compact():
                columns.extend([
                    DownloadColumn(),
                    TransferSpeedColumn(),
                    TimeRemainingColumn(),
                ])
            else:
                columns.append(DownloadColumn())

            self.bar = Progress(
                *columns,
                console=console,
                transient=True,
                expand=False,
            )
            self.bar.start()
            self.task = self.bar.add_task("download", total=total)

        self.bar.update(self.task, completed=downloaded, total=total)

    def progress_done(self):
        if self.bar is not None:
            self.bar.stop()
            self.bar = None


# --------------------------------------------------------------------------
# Small helpers
# --------------------------------------------------------------------------

def confirm(prompt):
    answer = console.input(
        f"\n  [accent.bold]?[/] [prompt]{escape(prompt)}[/] [muted](y/n)[/]: "
    ).strip().lower()
    return answer in ("y", "yes")


def show_error(error):
    print_block(
        status_panel(
            f"[error]{escape(str(error))}[/]",
            "Error",
            border_style="error",
            icon="[error]✖[/]",
        ),
        top=1,
        bottom=0,
    )


def missing_tools():
    """Return a list of external helper binaries that are missing."""

    return [tool for tool in ("ffmpeg", "deno") if not shutil.which(tool)]


def check_requirements():
    """Warn about missing tools cleanly."""

    missing = missing_tools()
    if missing:
        names = ", ".join(missing)
        print_block(
            status_panel(
                f"[warning]Missing required helper(s): {escape(names)}. "
                "Some downloads or merges may fail until installed.[/]",
                "Environment Check",
                border_style="warning",
                icon="[warning]![/]",
            ),
            top=1,
            bottom=0,
        )


def offer_open_folder(folder=None):
    if not confirm("Open download folder?"):
        return

    if not open_folder(folder or get_download_dir()):
        print_line("[warning]Could not open the folder automatically.[/]")


_CANCEL = object()


def select_option(options, label, default=None, cancel_value=None):
    hint = f"Enter = {default}, Q = cancel" if default in options else "Q = cancel"

    while True:
        choice = prompt_line(f"Select {label}", hint=hint).lower()

        if choice == "q":
            return cancel_value

        if choice == "" and default in options:
            return default

        if choice.isdigit():
            index = int(choice)

            if 1 <= index <= len(options):
                return options[index - 1]

        print_line("[error]Invalid selection. Enter a listed number or Q.[/]")


def read_clipboard_text():
    """Read text from the system clipboard if a platform tool is available."""

    commands = []
    if sys.platform == "darwin":
        commands = [["pbpaste"]]
    elif sys.platform == "win32":
        commands = [["powershell", "-NoProfile", "-Command", "Get-Clipboard"]]
    else:
        commands = [
            ["wl-paste", "--no-newline"],
            ["xclip", "-selection", "clipboard", "-o"],
            ["xsel", "--clipboard", "--output"],
        ]

    for cmd in commands:
        if not shutil.which(cmd[0]):
            continue

        try:
            res = subprocess.run(
                cmd, capture_output=True, text=True, timeout=2
            )
            if res.returncode == 0:
                return res.stdout.strip()
        except (OSError, subprocess.SubprocessError):
            continue

    return ""


def get_url():
    raw = prompt_line(
        "Media URL",
        hint="YouTube/IG/FB/X/Threads, P = paste, Q = cancel",
    )

    if not raw or raw.lower() == "q":
        if not raw:
            print_line("[error]URL cannot be empty.[/]")
        return None

    if raw.lower() == "p":
        clip = read_clipboard_text()
        if not clip:
            print_line("[warning]Clipboard is empty or unavailable.[/]")
            return None

        extracted = extract_media_url(clip)
        if not extracted:
            print_line("[error]Clipboard does not contain a valid media URL.[/]")
            return None

        print_line(f"[muted]Pasted:[/] [accent]{escape(extracted)}[/]")
        return extracted

    return raw


update_notice = {"version": None, "app": None}


def start_update_check():
    """Look for newer yt-dlp and Zardit app builds in the background (once daily)."""

    def work():
        update_notice["version"] = updater.background_check()
        update_notice["app"] = app_updater.background_check_app_update()

    threading.Thread(target=work, daemon=True).start()


def show_menu_notice():
    notices = []
    app_info = update_notice.get("app")
    if app_info and app_info.available:
        kind = "Updated build for " if app_info.same_tag_hotfix else ""
        notices.append(f"{kind}Zardit [accent.bold]{escape(app_info.tag_name)}[/] is available.")
    if update_notice.get("version"):
        notices.append(f"yt-dlp [accent.bold]{escape(update_notice['version'])}[/] is available.")

    if notices:
        notices.append("Choose [accent.bold]5[/] to update.")
        print_block(
            status_panel(
                " ".join(notices),
                "Update Available",
                border_style="warning",
                icon="[warning]↑[/]",
            ),
            top=1,
            bottom=0,
        )


def offer_daily_check_setting():
    enabled = updater.auto_check_enabled() and app_updater.auto_check_enabled()
    state, other = ("on", "off") if enabled else ("off", "on")

    if confirm(f"The daily update check is {state}. Turn it {other}?"):
        updater.set_auto_check(not enabled)
        app_updater.set_auto_check(not enabled)


def update_zardit_app():
    """Check for a newer Zardit app release (or refreshed same-tag build)."""

    print_section(f"Update {APP_NAME}")

    try:
        with console.status(f"  [accent]Checking GitHub for {APP_NAME} updates…[/]"):
            info = app_updater.check_for_app_update()
    except AppUpdateError as error:
        show_error(error)
        return

    update_notice["app"] = info if info.available else None

    details = Table.grid(padding=(0, 2))
    details.add_column(style="muted")
    details.add_column(style="accent.bold")
    details.add_row("Current", f"v{escape(info.current_version)}")
    details.add_row("Latest Release", escape(info.tag_name))
    if info.available and info.same_tag_hotfix:
        details.add_row("Build", "Refreshed build available (SHA-256 verified)")

    print_block(
        Panel(
            details,
            title=f"[heading]{APP_NAME} Version[/]",
            title_align="left",
            border_style="card.border",
            box=box.ROUNDED,
            width=ui_width(),
            padding=(1, 2),
        ),
        top=1,
    )

    if not info.available:
        print_block(
            status_panel(
                f"{APP_NAME} v{escape(info.current_version)} is up to date.",
                "Up to Date",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
        return

    notes_text = app_updater.summarize_release_notes(info.release_notes)
    if notes_text:
        print_line("  [heading]What's New[/]")
        for note_line in notes_text.splitlines():
            if not note_line:
                print_line("")
            elif note_line.startswith("• "):
                print_line(f"    [muted]{escape(note_line)}[/]")
            elif len(note_line) <= 60 and not note_line.endswith((".", "!")) and ": " not in note_line:
                print_line(f"  [bold]{escape(note_line)}[/]")
            else:
                print_line(f"  [muted]{escape(note_line)}[/]")
    else:
        print_line("  [muted]No user-facing release notes provided for this update.[/]")

    if not info.asset:
        print_line(f"  [muted]Download from: {escape(info.release_url)}[/]")
        return

    if not confirm(f"Download and verify {info.asset.name}?"):
        return

    try:
        with console.status(f"  [accent]Downloading {escape(info.asset.name)}…[/]") as status:
            action, target_path = app_updater.install_app_update(
                info=info, report=status.update
            )
    except AppUpdateError as error:
        show_error(error)
        return

    update_notice["app"] = None
    if action == "installer_launched":
        print_block(
            status_panel(
                "Verified installer launched. Closing terminal to finish setup…",
                "Installer Running",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
    elif action == "portable_updating":
        print_block(
            status_panel(
                "Verified portable update staged and applying…",
                "Updating",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
    elif action == "appimage_updating":
        print_block(
            status_panel(
                f"Verified AppImage update staged for [heading]{escape(str(target_path))}[/]. Applying on exit…",
                "Updating AppImage",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
    else:
        print_block(
            status_panel(
                f"Verified update saved to [heading]{escape(str(target_path))}[/]",
                "Downloaded",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )


def manage_updates():
    """Minimal unified menu for Zardit App updates and yt-dlp updates."""

    print_section("Updates")
    print_line("  [accent.bold][1][/]  Check / Update Zardit App")
    print_line("  [accent.bold][2][/]  Check / Update yt-dlp Engine")
    print_line("  [accent.bold][3][/]  Toggle daily auto-check")
    print_line("  [accent.bold][Q][/]  Back")

    sub = (prompt_line("Select update action", hint="Enter = 1") or "1").strip().lower()
    if sub == "1":
        update_zardit_app()
    elif sub == "2":
        update_ytdlp()
    elif sub == "3":
        offer_daily_check_setting()


def update_ytdlp():
    """Check for a newer yt-dlp and install it if the user agrees."""

    print_section("Update yt-dlp")

    try:
        with console.status("  [accent]Checking for updates…[/]"):
            info = updater.check_for_update()
    except UpdateError as error:
        show_error(error)
        return

    update_notice["version"] = info.latest if info.available else None

    details = Table.grid(padding=(0, 2))
    details.add_column(style="muted")
    details.add_column(style="accent.bold")
    details.add_row("Installed", escape(info.current))

    if info.available:
        details.add_row("Latest", escape(info.latest))

    print_block(
        Panel(
            details,
            title="[heading]yt-dlp Version[/]",
            title_align="left",
            border_style="card.border",
            box=box.ROUNDED,
            width=ui_width(),
            padding=(1, 2),
        ),
        top=1,
    )

    if info.available:
        if not confirm("Download and install this update?"):
            return

        try:
            with console.status("  [accent]Updating yt-dlp…[/]") as status:
                version = updater.install_update(
                    report=status.update, info=info
                )
        except UpdateError as error:
            show_error(error)
            return

        print_block(
            status_panel(
                f"yt-dlp [heading]{escape(str(version))}[/] is installed. "
                "Restart this app to use it.",
                "Updated",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
        update_notice["version"] = None
        return

    if info.pending_restart:
        print_block(
            status_panel(
                f"yt-dlp [heading]{escape(str(info.installed))}[/] is already "
                "installed. Restart this app to use it.",
                "Restart Required",
                border_style="warning",
                icon="[warning]![/]",
            ),
            top=1,
        )
    else:
        print_block(
            status_panel(
                "yt-dlp is already up to date.",
                "Up to Date",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )

    if updater.update_active() and confirm(
        "Go back to the yt-dlp that came with the app?"
    ):
        updater.remove_update()
        print_line("The built-in version will be used after a restart.")

    offer_daily_check_setting()


# --------------------------------------------------------------------------
# Theme switching & header / menu
# --------------------------------------------------------------------------

def theme_summary():
    resolved = resolve_terminal_theme(theme_mode)
    label = THEME_LABELS[theme_mode]
    if theme_mode == "system":
        return f"{label} ({THEME_LABELS[resolved]})"
    return label


def change_theme():
    """Let the user choose Auto, Light, or Dark theme or cycle quickly."""

    print_section("Appearance")

    table = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    table.add_column("#", justify="right", style="accent.bold", width=4)
    table.add_column("Theme", style="heading")
    table.add_column("Description", style="muted")

    descriptions = {
        "system": "Detect light/dark terminal automatically",
        "light": "High-contrast colors for light backgrounds",
        "dark": "Crisp vibrant colors for dark backgrounds",
    }

    for index, mode in enumerate(THEME_MODES, start=1):
        active_tag = " [success]● active[/]" if mode == theme_mode else ""
        table.add_row(
            str(index),
            f"{THEME_LABELS[mode]}{active_tag}",
            descriptions[mode],
        )

    print_block(table, top=1)

    chosen = select_option(list(THEME_MODES), "theme", default=theme_mode)
    if chosen is None:
        print_line("[warning]Cancelled.[/]")
        return

    refresh_console(chosen)
    print_block(
        status_panel(
            f"Terminal theme set to [heading]{escape(theme_summary())}[/].",
            "Theme Updated",
            border_style="success",
            icon="[success]✔[/]",
        ),
        top=1,
    )


def show_menu():
    width = ui_width()
    compact = is_compact()
    download_dir = str(get_download_dir(create=False))
    ffmpeg_ok = bool(shutil.which("ffmpeg"))
    deno_ok = bool(shutil.which("deno"))

    # Status strip above menu options
    meta = Table.grid(expand=True, padding=(0, 2))
    meta.add_column(style="muted", no_wrap=True)
    meta.add_column(ratio=1)

    path_limit = max(20, width - 22)
    meta.add_row("Tagline", f"[muted]{escape(APP_TAGLINE)}[/]")
    meta.add_row("Save to", f"[heading]{escape(truncate_middle(download_dir, path_limit))}[/]")
    meta.add_row("Theme", f"[accent.bold]{escape(theme_summary())}[/]")
    ig_browser = get_ig_browser()
    ig_status = IG_BROWSER_LABELS.get(ig_browser, ig_browser.title()) if ig_browser else "Off"
    meta.add_row("IG / FB Auth", f"[muted]{escape(ig_status)}[/]")
    meta.add_row("License", f"[muted]{escape(APP_LICENSE)}[/]")
    if not compact:
        meta.add_row("Sites", "[muted]YouTube · Instagram · Facebook · X · Threads[/]")

    ffmpeg_pill = "[pill.ok]FFmpeg ✔[/]" if ffmpeg_ok else "[pill.warn]FFmpeg missing[/]"
    deno_pill = "[pill.ok]Deno ✔[/]" if deno_ok else "[pill.warn]Deno missing[/]"
    meta.add_row("Tools", f"{ffmpeg_pill}   {deno_pill}")

    # Menu options grid
    menu_table = Table.grid(expand=True, padding=(0, 2))
    menu_table.add_column(width=4, justify="center")
    menu_table.add_column(style="heading", no_wrap=True)
    if not compact:
        menu_table.add_column(style="muted", justify="right")

    history_count = len(load_history())
    history_desc = (
        f"View, play & manage ({history_count})"
        if history_count
        else "View, play & manage"
    )

    items = [
        ("1", "Download Video", "Single video as MP4"),
        ("2", "Download Audio", "MP3 or original audio"),
        ("3", "Download Playlist", "Batch select & range"),
        ("S", "Download Subtitles", "Subtitles only (.srt) without video"),
        ("I", "Download Image", "Photo, gallery, or thumbnail"),
        ("4", "Download Location", "Change output folder"),
        ("5", "Updates", "Zardit app & yt-dlp engine"),
        ("H", "Download History", history_desc),
        ("G", "IG / FB Access", "Private IG/FB cookies or source"),
        ("T", "Switch Theme", f"Current: {theme_summary()}"),
        ("6", "Exit", "Quit application"),
    ]

    for key, label, desc in items:
        key_cell = f"[accent.bold][{key}][/]"
        if compact:
            menu_table.add_row(key_cell, label)
        else:
            menu_table.add_row(key_cell, label, desc)

    body = Table.grid(expand=True, padding=(0, 0))
    body.add_row(meta)
    body.add_row(Rule(style="border"))
    body.add_row(menu_table)

    panel = Panel(
        body,
        title=f"[brand]▶[/] [heading]{APP_NAME}[/] [muted]v{APP_VERSION}[/]",
        title_align="left",
        subtitle="[muted]Enter a choice below[/]",
        subtitle_align="right",
        border_style="card.border",
        box=box.ROUNDED,
        width=width,
        padding=(1, 2),
    )

    print_block(panel, top=1, bottom=0)
    show_menu_notice()


# --------------------------------------------------------------------------
# Single video and audio
# --------------------------------------------------------------------------

def show_video_card(info):
    """Display a video's details in a responsive rounded card."""

    summary = summarize_video(info)
    width = ui_width()

    grid = Table.grid(expand=True, padding=(0, 2))
    grid.add_column()

    grid.add_row(f"[badge] VIDEO [/]  [heading]{escape(summary.title)}[/]")
    grid.add_row(f"[muted]{escape(summary.channel)}[/]")
    grid.add_row("")

    if is_compact():
        grid.add_row(
            f"[muted]Duration:[/] {format_duration(summary.duration)}"
        )
        grid.add_row(f"[muted]Uploaded:[/] {summary.upload_date}")
    else:
        meta_line = Table.grid(padding=(0, 4))
        meta_line.add_column()
        meta_line.add_column()
        meta_line.add_row(
            f"[muted]Duration:[/] [heading]{format_duration(summary.duration)}[/]",
            f"[muted]Uploaded:[/] [heading]{summary.upload_date}[/]",
        )
        grid.add_row(meta_line)

    print_block(
        Panel(
            grid,
            border_style="card.border",
            box=box.ROUNDED,
            width=width,
            padding=(1, 2),
        ),
        top=1,
    )


def _render_format_table(options, title_col, default_value=None):
    """Display a responsive Rich table for video or audio format options."""

    compact = is_compact()
    table = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    table.add_column("#", justify="right", style="accent.bold", width=4)
    table.add_column(title_col, style="heading")

    if not compact:
        table.add_column("Details", style="muted")

    has_sizes = any(opt.size is not None for opt in options)
    if has_sizes:
        table.add_column("Est. size", justify="right", style="muted")

    for index, opt in enumerate(options, start=1):
        badge = f" [badge] {escape(opt.badge)} [/]" if opt.badge else ""
        default_tag = (
            "  [success]★ default[/]" if opt.value == default_value else ""
        )
        name_cell = f"{escape(opt.label)}{badge}{default_tag}"

        row = [str(index), name_cell]
        if not compact:
            row.append(escape(opt.details))
        if has_sizes:
            row.append(
                f"~{format_file_size(opt.size)}" if opt.size is not None else "--"
            )

        table.add_row(*row)

    print_block(table, top=1)


def show_quality_table(info, default_quality=None):
    """Display available resolutions with codec details and estimated sizes."""

    with console.status("  [accent]Calculating available formats…[/]"):
        options = video_format_options(info)

    if not options:
        print_block(
            status_panel(
                "No supported MP4 resolutions found for this video. "
                "Try Audio mode instead.",
                "No MP4 Formats",
                border_style="warning",
                icon="[warning]![/]",
            ),
            top=1,
        )
        return []

    _render_format_table(options, "Video Quality", default_quality)
    tracks = extract_subtitle_tracks(info)
    print_line(f"[muted]Subtitles:[/] {escape(subtitle_availability_summary(tracks))}")
    return [opt.value for opt in options]


def select_subtitle_tracks(info):
    """Display available subtitle tracks and let the user select one or more."""

    tracks = extract_subtitle_tracks(info)
    if not tracks:
        return []

    table = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    table.add_column("#", justify="right", style="accent.bold", width=4)
    table.add_column("Language", style="heading")
    table.add_column("Code", style="muted", width=12)
    table.add_column("Type", style="badge", width=16)

    shown_tracks = tracks[:30]
    for idx, track in enumerate(shown_tracks, start=1):
        table.add_row(
            str(idx),
            escape(track.label),
            escape(track.lang),
            subtitle_track_type_label(track),
        )
    print_block(table, top=1)
    if len(tracks) > len(shown_tracks):
        print_line(
            f"[muted]Showing {len(shown_tracks)} of {len(tracks)} tracks. "
            "You can also enter any language code directly (e.g. en, en:auto, es).[/]"
        )

    by_lang = {}
    for track in tracks:
        by_lang.setdefault(track.lang.lower(), track)
        tag = "auto" if track.is_auto else "manual"
        by_lang[f"{track.lang.lower()}:{tag}"] = track

    while True:
        raw = prompt_line(
            "Choose subtitle #(s) or codes",
            hint="e.g. 1, 3 or en, en:auto, all · Enter/Q = cancel",
        ).strip()
        if not raw or raw.lower() == "q":
            return []
        if raw.lower() == "all":
            return [(t.lang, t.is_auto) for t in tracks]

        chosen = []
        valid = True
        for token in (part.strip() for part in raw.split(",")):
            if not token:
                continue
            if "-" in token and all(p.strip().isdigit() for p in token.split("-", 1)):
                start_s, end_s = (p.strip() for p in token.split("-", 1))
                start_i, end_i = int(start_s), int(end_s)
                if 1 <= start_i <= end_i <= len(tracks):
                    for pos in range(start_i, end_i + 1):
                        picked = tracks[pos - 1]
                        chosen.append((picked.lang, picked.is_auto))
                    continue
                valid = False
                break
            if token.isdigit():
                idx = int(token)
                if 1 <= idx <= len(tracks):
                    picked = tracks[idx - 1]
                    chosen.append((picked.lang, picked.is_auto))
                    continue
                valid = False
                break
            picked = by_lang.get(token.lower())
            if picked is not None:
                chosen.append((picked.lang, picked.is_auto))
                continue
            valid = False
            break

        normalized = normalize_subtitle_selections(chosen)
        if valid and normalized:
            return normalized
        print_line("[error]Invalid subtitle choice. Try again.[/]")


def select_subtitle_track(info):
    """Display available subtitle languages and let the user pick one, or (None, False)."""

    tracks = extract_subtitle_tracks(info)
    if not tracks:
        return (None, False)
    if not confirm("Download subtitles too?"):
        return (None, False)
    picked = select_subtitle_tracks(info)
    return picked[0] if picked else (None, False)


def select_video_subtitle_mode(info):
    """Choose Video Only, Video + Subtitles, or Subtitles Only when subtitles exist."""

    tracks = extract_subtitle_tracks(info)
    if not tracks:
        return SUBTITLE_MODE_VIDEO_ONLY

    print_line(f"\n[muted]Subtitles:[/] {escape(subtitle_availability_summary(tracks))}")
    mode_table = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    mode_table.add_column("#", justify="right", style="accent.bold", width=4)
    mode_table.add_column("Download Mode", style="heading")
    mode_table.add_column("Details", style="muted")
    mode_table.add_row("1", "Video Only", "Download MP4 without subtitles")
    mode_table.add_row("2", "Video + Subtitles", "Download MP4 with selected subtitle(s)")
    mode_table.add_row("3", "Subtitles Only", "Download .srt files without video")
    print_block(mode_table, top=1)

    return select_option(
        [
            SUBTITLE_MODE_VIDEO_ONLY,
            SUBTITLE_MODE_VIDEO_WITH_SUBS,
            SUBTITLE_MODE_SUBTITLES_ONLY,
        ],
        "download mode",
        default=SUBTITLE_MODE_VIDEO_ONLY,
    )


def select_subtitle_delivery():
    """Choose Separate .srt, Embed in MP4, or Both."""

    del_table = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    del_table.add_column("#", justify="right", style="accent.bold", width=4)
    del_table.add_column("Subtitle Output", style="heading")
    del_table.add_column("Details", style="muted")
    del_table.add_row("1", "Separate .srt", "Save .srt file(s) next to the MP4")
    del_table.add_row("2", "Embed in MP4", "Mux selectable soft-subtitle tracks (FFmpeg)")
    del_table.add_row("3", "Both", "Save .srt file(s) and embed tracks in MP4")
    print_block(del_table, top=1)

    return select_option(
        [
            SUBTITLE_DELIVERY_SEPARATE,
            SUBTITLE_DELIVERY_EMBED,
            SUBTITLE_DELIVERY_BOTH,
        ],
        "subtitle output",
        default=SUBTITLE_DELIVERY_SEPARATE,
    )


def show_audio_table(default_bitrate=None, info=None):
    options = audio_format_options(info)
    _render_format_table(options, "Audio Format", default_bitrate)


def show_image_table(default_format=None, info=None):
    options = image_format_options(info)
    _render_format_table(options, "Image Format", default_format)
    return [opt.value for opt in options]


def choice_text(kind, value, ceiling=False):
    """How a quality choice reads on screen."""

    if kind == "subtitles":
        count = int(value or 0)
        return f"{count} SRT subtitle{'s' if count != 1 else ''}"

    if kind == "audio":
        return audio_label(value)

    if kind == "image":
        return image_label(value)

    return f"up to {value}p MP4" if ceiling else f"{value}p MP4"


def run_download(
    function,
    url,
    setting,
    info,
    kind="video",
    subtitle_lang=None,
    subtitle_auto=False,
    subtitles=None,
    subtitle_delivery=SUBTITLE_DELIVERY_SEPARATE,
    start_time=None,
    end_time=None,
):
    """Run one download and print the outcome.

    Returns True only when a new file was saved.
    """

    print_line(
        f"[muted]Saving to:[/] {escape(truncate_middle(get_download_dir(), ui_width() - 14))}"
    )
    console.print()

    selections = normalize_subtitle_selections(subtitles, subtitle_lang, subtitle_auto)
    clip_range, clip_err = validate_clip_range(
        start_time,
        end_time,
        duration_seconds=(info or {}).get("duration") if isinstance(info, dict) else None,
    )
    if clip_err:
        show_error(clip_err)
        return False

    try:
        kwargs = {"info": info, "reporter": RichReporter()}
        if kind == "subtitles":
            result = function(url, selections, **kwargs)
        else:
            if kind == "video" and selections:
                kwargs["subtitles"] = selections
                kwargs["subtitle_delivery"] = subtitle_delivery
            if kind in ("video", "audio") and clip_range is not None:
                kwargs["start_time"] = clip_range.start_label
                kwargs["end_time"] = clip_range.end_label
            if kind in ("video", "audio"):
                kwargs.update(_CLI_DOWNLOAD_OVERRIDES)
            result = function(url, setting, **kwargs)
    except DownloadError as error:
        show_error(error)
        print_line(f"[muted]Log details: {escape(str(LOG_FILE))}[/]")
        return False

    sub_paths = list(
        getattr(result, "subtitle_paths", None)
        or (
            [result.subtitle_path]
            if getattr(result, "subtitle_path", None) is not None
            else []
        )
    )
    sub_errors = list(getattr(result, "subtitle_errors", None) or [])
    embedded = list(getattr(result, "embedded_subtitles", None) or [])
    embed_err = getattr(result, "embed_error", None)
    sub_err = getattr(result, "subtitle_error", None)

    failure_lines = [f"{lbl}: {msg}" for lbl, msg in sub_errors]
    if embed_err:
        failure_lines.append(embed_err)
    if not failure_lines and sub_err:
        failure_lines.append(sub_err)

    def _sub_summary_lines():
        lines = []
        if sub_paths:
            lines.append(
                "[muted]Subtitles:[/] " + escape(", ".join(p.name for p in sub_paths))
            )
        if embedded:
            lines.append(
                f"[muted]Embedded in MP4:[/] {len(embedded)} track(s) "
                + f"({escape(', '.join(embedded))})"
            )
        return ("\n" + "\n".join(lines)) if lines else ""

    if result.status == "completed":
        if result.file_path is not None:
            summary = summarize_video(info)
            q_label = choice_text(kind, len(sub_paths) if kind == "subtitles" else setting)
            if clip_range is not None:
                q_label = f"{q_label} ({clip_range.start_label}-{clip_range.end_label})"
        if not _is_incognito():
            add_history_entry(
                title=summary.title,
                file_path=result.file_path,
                kind=kind,
                quality=q_label,
                channel=summary.channel,
                video_id=info.get("id", ""),
                duration=clip_range.duration_seconds if clip_range is not None else summary.duration,
                platform=detect_platform(url),
            )
        if failure_lines:
            fail_block = "\n".join(f"• [warning]{escape(line)}[/]" for line in failure_lines)
            header = (
                f"Saved {len(sub_paths)} subtitle file(s), but some tracks failed:"
                if kind == "subtitles"
                else "Video downloaded, but some subtitles failed:"
            )
            print_block(
                status_panel(
                    f"{header}{_sub_summary_lines()}\n{fail_block}",
                    "Subtitles Failed",
                    border_style="warning",
                    icon="[warning]![/]",
                ),
                top=1,
            )
            notify("Download complete (subtitles failed)", info.get("title", "Download"))
            return True

        print_block(
            status_panel(
                f"Download completed successfully!{_sub_summary_lines()}",
                "Done",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
        notify("Download complete", info.get("title", "Download"))
        return True

    if result.status == "exists":
        if failure_lines:
            fail_block = "\n".join(f"• [warning]{escape(line)}[/]" for line in failure_lines)
            print_block(
                status_panel(
                    f"Already exists:\n[heading]{escape(result.filename or '')}[/]{_sub_summary_lines()}\n{fail_block}",
                    "Subtitles Failed",
                    border_style="warning",
                    icon="[warning]![/]",
                ),
                top=1,
            )
        else:
            print_block(
                status_panel(
                    f"This file has already been downloaded:\n[heading]{escape(result.filename or '')}[/]{_sub_summary_lines()}",
                    "Already Exists",
                    border_style="warning",
                    icon="[warning]•[/]",
                ),
                top=1,
            )
    else:
        if getattr(result, "file_path", None) is not None:
            summary = summarize_video(info)
            q_label = choice_text(kind, len(sub_paths) if kind == "subtitles" else setting)
        if not _is_incognito():
            add_history_entry(
                title=summary.title,
                file_path=result.file_path,
                kind=kind,
                quality=q_label,
                channel=summary.channel,
                video_id=info.get("id", ""),
                duration=summary.duration,
                platform=detect_platform(url),
            )
            msg = (
                f"[warning]Download cancelled ({len(sub_paths)} subtitle file(s) saved).[/]"
                if kind == "subtitles"
                else "[warning]Video saved, but subtitle download was cancelled.[/]"
            )
            print_line(msg)
        else:
            print_line("[warning]Download cancelled.[/]")

    return False


def inspect_single(kind):
    """Download one video ("video"), track ("audio"), image ("image"), or subtitles ("subtitles")."""

    titles = {
        "video": "Download Video",
        "audio": "Download Audio",
        "image": "Download Image",
        "subtitles": "Download Subtitles",
    }
    print_section(titles.get(kind, "Download"))

    url = get_url()
    if not url:
        return

    if has_playlist_and_video(url):
        print_line("\n[warning]This link is a video inside a playlist.[/]")

        if confirm("Download the whole playlist instead of just this video?"):
            inspect_playlist(url=url, preset_kind="video" if kind == "subtitles" else kind)
            return

    try:
        with console.status("  [accent]Fetching media information…[/]"):
            info = fetch_video_info(url)

    except PlaylistLinkError:
        print_line("\n[warning]This is a playlist or gallery link.[/]")

        if confirm("Switch to batch download?"):
            inspect_playlist(url=url, preset_kind="video" if kind == "subtitles" else kind)

        return

    except DownloadError as error:
        show_error(error)
        return

    _handle_single_info(kind, url, info)


_CLIP_CANCEL = object()
_CLI_PRESET_CLIP = (None, None)
_CLI_CONCURRENCY = None
_CLI_INCOGNITO = False
_CLI_DOWNLOAD_OVERRIDES = {}


def _is_incognito():
    return bool(_CLI_INCOGNITO or get_incognito_mode())


def select_clip_range(duration_seconds=None, preset_start=None, preset_end=None):
    """Prompt optionally for clip start/end times (MM:SS or HH:MM:SS).

    Returns (start_text, end_text), (None, None) for full-length downloads,
    or _CLIP_CANCEL if the user cancels.
    """

    if preset_start or preset_end:
        clip, err = validate_clip_range(
            preset_start, preset_end, duration_seconds=duration_seconds
        )
        if err:
            show_error(err)
            return _CLIP_CANCEL
        return (clip.start_label, clip.end_label) if clip is not None else (None, None)

    print_section("Clip Range (Optional)")
    dur_note = (
        f"Source duration: {format_duration(duration_seconds)}"
        if duration_seconds
        else "Source duration unknown"
    )
    print_line(f"[muted]{escape(dur_note)} · Formats: MM:SS or HH:MM:SS[/]")

    while True:
        start_in = prompt_line(
            "Start time",
            hint="Enter = full length, MM:SS / HH:MM:SS, Q = cancel",
        )
        if start_in.lower() == "q":
            return _CLIP_CANCEL
        if not start_in:
            return (None, None)

        try:
            start_sec = parse_clip_timestamp(start_in)
        except ValueError as err:
            print_line(f"[error]{escape(str(err))}[/]")
            continue

        if duration_seconds and start_sec is not None and start_sec >= duration_seconds:
            print_line(
                f"[error]Start time exceeds duration ({escape(format_duration(duration_seconds))}).[/]"
            )
            continue

        end_in = prompt_line("End time", hint="MM:SS / HH:MM:SS, Q = cancel")
        if end_in.lower() == "q":
            return _CLIP_CANCEL

        clip, err = validate_clip_range(
            start_in, end_in, duration_seconds=duration_seconds
        )
        if err:
            print_line(f"[error]{escape(err)}[/]")
            continue
        return (clip.start_label, clip.end_label)


def _handle_single_info(kind, url, info):
    """Present fetched or offline-parsed single video/audio/image/subtitles options."""

    show_video_card(info)
    settings = load_settings()

    if kind not in ("image", "subtitles") and is_image_only_info(info):
        print_line("[info]Detected an image post — switching to Image mode.[/]")
        kind = "image"

    if kind == "subtitles":
        tracks = extract_subtitle_tracks(info)
        if not tracks:
            print_line("[warning]No subtitles are available for this video.[/]")
            return
        selections = select_subtitle_tracks(info)
        if not selections:
            print_line("[warning]Cancelled.[/]")
            return
        desc = ", ".join(subtitle_track_display(l, a) for l, a in selections)
        print_line(f"\n[muted]Selected:[/] [accent.bold]Subtitles Only ({escape(desc)})[/]")
        if not confirm("Start download?"):
            print_line("[warning]Cancelled.[/]")
            return
        if run_download(
            download_subtitles,
            url,
            len(selections),
            info,
            kind="subtitles",
            subtitles=selections,
        ):
            offer_open_folder()
        return

    if kind == "video":
        sub_mode = select_video_subtitle_mode(info)
        if sub_mode is None:
            print_line("[warning]Cancelled.[/]")
            return
        if sub_mode == SUBTITLE_MODE_SUBTITLES_ONLY:
            _handle_single_info("subtitles", url, info)
            return

        default_val = settings.get("video_quality")
        choices = show_quality_table(info, default_quality=default_val)

        if not choices:
            return

        label, key = "resolution", "video_quality"
        function = download_video

    elif kind == "audio":
        sub_mode = SUBTITLE_MODE_VIDEO_ONLY
        default_val = settings.get("audio_bitrate")
        show_audio_table(default_bitrate=default_val, info=info)

        choices = AUDIO_CHOICES
        label, key = "audio quality", "audio_bitrate"
        function = download_audio

    else:
        sub_mode = SUBTITLE_MODE_VIDEO_ONLY
        default_val = settings.get("image_format")
        choices = show_image_table(default_format=default_val, info=info)
        label, key = "image format", "image_format"
        function = download_image

    setting = select_option(choices, label, default=default_val)

    if setting is None:
        print_line("[warning]Cancelled.[/]")
        return

    selections = []
    delivery = SUBTITLE_DELIVERY_SEPARATE
    if kind == "video" and sub_mode == SUBTITLE_MODE_VIDEO_WITH_SUBS:
        selections = select_subtitle_tracks(info)
        if not selections:
            print_line("[warning]Cancelled.[/]")
            return
        delivery = select_subtitle_delivery()
        if delivery is None:
            print_line("[warning]Cancelled.[/]")
            return

    clip_start, clip_end = (None, None)
    if kind in ("video", "audio"):
        clip_choice = select_clip_range(
            duration_seconds=info.get("duration") if isinstance(info, dict) else None,
            preset_start=_CLI_PRESET_CLIP[0],
            preset_end=_CLI_PRESET_CLIP[1],
        )
        if clip_choice is _CLIP_CANCEL:
            print_line("[warning]Cancelled.[/]")
            return
        clip_start, clip_end = clip_choice

    sub_desc = ""
    if selections:
        labels = ", ".join(subtitle_track_display(l, a) for l, a in selections)
        sub_desc = f" + subtitles ({labels}; {delivery})"
    clip_desc = ""
    if clip_start and clip_end:
        clip_obj, _ = validate_clip_range(clip_start, clip_end)
        if clip_obj is not None:
            clip_desc = f" · Clip {clip_obj.start_label} → {clip_obj.end_label} ({clip_obj.duration_label})"
    print_line(
        f"\n[muted]Selected:[/] [accent.bold]{choice_text(kind, setting)}{escape(sub_desc)}{escape(clip_desc)}[/]"
    )

    if not confirm("Start download?"):
        print_line("[warning]Cancelled.[/]")
        return

    if run_download(
        function,
        url,
        setting,
        info,
        kind=kind,
        subtitles=selections,
        subtitle_delivery=delivery,
        start_time=clip_start,
        end_time=clip_end,
    ):
        remember_setting(key, setting)
        offer_open_folder()


def configure_instagram_access():
    """Configure local browser cookies or extract a private IG/FB post offline."""

    print_section("Private Instagram & Facebook Access")
    current = get_ig_browser()
    print_line(
        f"[muted]Current browser cookies:[/] [heading]{escape(IG_BROWSER_LABELS.get(current, 'Off (Public media works without login)'))}[/]"
    )

    menu = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    menu.add_column("#", justify="right", style="accent.bold", width=4)
    menu.add_column("Method", style="heading")
    menu.add_column("How it works", style="muted")
    menu.add_row("1", "Connect Browser Cookies", "Use Chrome/Firefox/Edge session locally")
    menu.add_row("2", "Extract from Page Source (Offline)", "Paste view-source HTML / ?__a=1 JSON or file")
    print_block(menu, top=1)

    mode = select_option(["browser", "source"], "option")
    if mode is None:
        print_line("[warning]Cancelled.[/]")
        return

    if mode == "browser":
        b_table = Table(
            box=box.ROUNDED,
            width=ui_width(),
            border_style="card.border",
            header_style="accent.bold",
            padding=(0, 2),
        )
        b_table.add_column("#", justify="right", style="accent.bold", width=4)
        b_table.add_column("Browser", style="heading")
        opts = [None, *IG_BROWSERS]
        for idx, b in enumerate(opts, start=1):
            label = "Off (Public media works without login)" if b is None else IG_BROWSER_LABELS.get(b, b.title())
            tag = " [success]● active[/]" if b == current else ""
            b_table.add_row(str(idx), f"{label}{tag}")
        print_block(b_table, top=1)
        chosen = select_option(opts, "browser", default=current, cancel_value=_CANCEL)
        if chosen is _CANCEL:
            print_line("[muted]Instagram & Facebook browser cookies unchanged.[/]")
            return
        if chosen is None and current is None:
            print_line("[muted]Instagram & Facebook browser cookies remain Off.[/]")
            return
        saved = save_ig_browser(chosen)
        print_block(
            status_panel(
                f"Instagram & Facebook browser cookies set to [heading]{escape(IG_BROWSER_LABELS.get(saved, 'Off'))}[/].",
                "Instagram & Facebook Access Updated",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )
        return

    src_url = prompt_line(
        "Optional post URL",
        hint="Enter = skip, Q = cancel",
    )
    if src_url.lower() == "q":
        print_line("[warning]Cancelled.[/]")
        return

    file_or_paste = prompt_line(
        "Path to saved HTML/JSON file, or press Enter to paste text",
        hint="Q = cancel",
    )
    if file_or_paste.lower() == "q":
        print_line("[warning]Cancelled.[/]")
        return

    raw_text = ""
    if file_or_paste:
        try:
            raw_text = Path(file_or_paste).expanduser().read_text(encoding="utf-8", errors="replace")
        except OSError as err:
            show_error(DownloadError(f"Could not read file: {err}"))
            return
    else:
        print_line("[muted]Paste view-source HTML or ?__a=1 JSON below, then type END on a new line:[/]")
        lines = []
        while True:
            try:
                line = input()
            except EOFError:
                break
            if line.strip() == "END":
                break
            lines.append(line)
        raw_text = "\n".join(lines)

    try:
        parsed = parse_instagram_source(raw_text, src_url or None)
    except DownloadError as error:
        show_error(error)
        return

    resolved_url = parsed.get("webpage_url") or src_url or "https://www.instagram.com/"
    if parsed.get("_type") == "playlist":
        entries = parsed.get("entries") or []
        title = parsed.get("title") or "Instagram Post"
        _normalize_playlist_entries(entries, title, resolved_url)
        pl = PlaylistInfo(title=title, entries=entries)
        _inspect_loaded_playlist(pl, resolved_url)
        return

    _handle_single_info("video", resolved_url, parsed)


def inspect_playlist(url=None, preset_kind=None):
    if url is None:
        print_section("Download Playlist")
        url = get_url()

    if not url:
        return

    try:
        with console.status("  [accent]Fetching playlist…[/]"):
            playlist = fetch_playlist(url)
    except DownloadError as error:
        show_error(error)
        return

    _inspect_loaded_playlist(playlist, url, preset_kind=preset_kind)


def _inspect_loaded_playlist(playlist, url, preset_kind=None):
    entries = playlist.entries
    count = len(entries)
    is_image_gallery = is_image_gallery_entries(entries)
    noun = "image" if is_image_gallery else "video"

    print_block(
        Panel(
            f"[badge] PLAYLIST [/]  [heading]{escape(playlist.title)}[/]\n"
            f"[muted]{count} {noun if count == 1 else noun + 's'}[/]",
            border_style="card.border",
            box=box.ROUNDED,
            width=ui_width(),
            padding=(1, 2),
        ),
        top=1,
    )

    if is_image_gallery:
        kind = "image"
    elif preset_kind in ("video", "audio", "image"):
        kind = preset_kind
    else:
        fmt_table = Table(
            box=box.ROUNDED,
            width=ui_width(),
            border_style="card.border",
            header_style="accent.bold",
            padding=(0, 2),
        )
        fmt_table.add_column("#", justify="right", style="accent.bold", width=4)
        fmt_table.add_column("Format", style="heading")
        fmt_table.add_row("1", "Video (MP4)")
        fmt_table.add_row("2", "Audio")
        fmt_table.add_row("3", "Image")
        print_block(fmt_table, top=1)
        kind = select_option(["video", "audio", "image"], "format")

    if kind is None:
        print_line("[warning]Cancelled.[/]")
        return

    if kind == "video":
        choices = PLAYLIST_QUALITIES
        label, key = "maximum resolution", "video_quality"
        format_opts = playlist_video_format_options()
        title_col = "Max Video Quality"
    elif kind == "audio":
        choices = AUDIO_CHOICES
        label, key = "audio quality", "audio_bitrate"
        format_opts = audio_format_options()
        title_col = "Audio Format"
    else:
        choices = IMAGE_FORMATS
        label, key = "image format", "image_format"
        format_opts = image_format_options()
        title_col = "Image Format"

    default_val = load_settings().get(key)
    _render_format_table(format_opts, title_col, default_val)

    setting = select_option(choices, label, default=default_val)

    if setting is None:
        print_line("[warning]Cancelled.[/]")
        return

    while True:
        text = prompt_line(
            "Range, e.g. 1-3, 5, 8-10",
            hint=f"Enter = all {count}, Q = cancel",
        )

        if text.lower() == "q":
            print_line("[warning]Cancelled.[/]")
            return

        indices = parse_range(text, count)

        if indices is not None:
            break

        print_line("[error]Invalid range. Try again.[/]")

    selected = [entries[i - 1] for i in sorted(indices)]

    folder_name = prompt_line(
        "Subfolder name",
        hint=f"Enter = {truncate_middle(playlist.title, 28)}",
    ) or playlist.title

    if not confirm(
        f"Download {len(selected)} item(s) as "
        f"{choice_text(kind, setting, ceiling=True)}?"
    ):
        print_line("[warning]Cancelled.[/]")
        return

    console.print()

    try:
        workers = (
            max(1, min(int(_CLI_CONCURRENCY), 4))
            if _CLI_CONCURRENCY is not None
            else get_playlist_concurrency()
        )
        result = download_playlist(
            selected,
            kind,
            setting,
            folder_name,
            reporter=RichReporter(),
            max_workers=workers,
        )
    except DownloadError as error:
        show_error(error)
        return

    for item in getattr(result, "completed_items", ()):
        if not _is_incognito():
            add_history_entry(
                title=item.get("title"),
                file_path=item.get("file_path"),
                kind=item.get("kind"),
                quality=item.get("quality", ""),
                video_id=item.get("video_id", ""),
                duration=item.get("duration"),
                platform=detect_platform(url),
            )

    summary = (
        f"[success]{result.completed} completed[/], "
        f"[muted]{result.skipped} already downloaded[/], "
        f"[{'error' if result.failed else 'muted'}]{len(result.failed)} failed[/]."
    )

    if result.cancelled:
        title, style = "Playlist Cancelled", "warning"
    elif result.failed and result.completed == 0:
        title, style = "Playlist Failed", "error"
    elif result.failed:
        title, style = "Finished With Errors", "warning"
    else:
        title, style = "Playlist Complete", "success"

    print_block(
        status_panel(summary, title, border_style=style),
        top=1,
    )

    if result.failed:
        print_line(f"[muted]Log details: {escape(str(LOG_FILE))}[/]")

    if result.completed:
        notify(
            "Playlist finished",
            f"{result.completed} of {result.total} downloaded",
        )
        remember_setting(key, setting)
        offer_open_folder(result.folder)


# --------------------------------------------------------------------------
# History
# --------------------------------------------------------------------------

def render_history_table(entries):
    """Display downloaded videos and audio in a responsive Rich table."""

    compact = is_compact()
    table = Table(
        box=box.ROUNDED,
        width=ui_width(),
        border_style="card.border",
        header_style="accent.bold",
        padding=(0, 2),
    )
    table.add_column("#", justify="right", style="accent.bold", width=4)
    table.add_column("Type", width=7)
    table.add_column("Title", style="heading")
    if not compact:
        table.add_column("Quality / Size", style="muted")
    table.add_column("Status", justify="right", width=9)

    for index, entry in enumerate(entries, start=1):
        kind = entry.get("kind", "video")
        if kind == "audio":
            type_cell = "[info]AUDIO[/]"
        elif kind == "image":
            type_cell = "[success]IMAGE[/]"
        elif kind == "subtitles":
            type_cell = "[accent]SUBS[/]"
        else:
            type_cell = "[brand]VIDEO[/]"
        title_cell = escape(truncate_middle(entry.get("title") or "Untitled", 44 if not compact else 24))
        exists = Path(entry.get("file_path", "")).is_file()
        status_cell = "[pill.ok]Ready[/]" if exists else "[warning]Missing[/]"

        row = [str(index), type_cell, title_cell]
        if not compact:
            parts = []
            if entry.get("quality"):
                parts.append(entry["quality"])
            if entry.get("size"):
                parts.append(format_file_size(entry["size"]))
            row.append(escape(" · ".join(parts) or "--"))
        row.append(status_cell)
        table.add_row(*row)

    print_block(table, top=1)


def _filter_history_entries(entries, query):
    """Filter history entries by media kind keyword or title/channel/quality substring."""

    clean = (query or "").strip().lower()
    if not clean:
        return list(entries)
    kind_aliases = {
        "video": "video",
        "videos": "video",
        "audio": "audio",
        "mp3": "audio",
        "image": "image",
        "images": "image",
        "photo": "image",
        "photos": "image",
        "subs": "subtitles",
        "sub": "subtitles",
        "subtitle": "subtitles",
        "subtitles": "subtitles",
    }
    target_kind = kind_aliases.get(clean)
    matched = []
    for entry in entries:
        if target_kind and entry.get("kind") == target_kind:
            matched.append(entry)
            continue
        hay = " ".join([
            str(entry.get("title") or ""),
            str(entry.get("channel") or ""),
            str(entry.get("platform") or ""),
            str(entry.get("quality") or ""),
            str(entry.get("kind") or ""),
        ]).lower()
        if clean in hay:
            matched.append(entry)
    return matched


def show_history():
    """Browse, filter, play, remove, or clear downloaded media."""

    print_section("Download History")
    active_filter = ""

    while True:
        all_entries = load_history()
        if not all_entries:
            print_block(
                status_panel(
                    "No downloaded media in history yet.",
                    "History Empty",
                    border_style="card.border",
                ),
                top=1,
            )
            return

        entries = _filter_history_entries(all_entries, active_filter)
        total_bytes = sum(int(e.get("size") or 0) for e in all_entries if isinstance(e.get("size"), (int, float)))
        size_summary = f" · {format_file_size(total_bytes)}" if total_bytes > 0 else ""
        filter_summary = f" · Filter: {escape(active_filter)}" if active_filter else ""
        print_line(f"[muted]{len(entries)} of {len(all_entries)} saved{size_summary}{filter_summary}[/]")

        if entries:
            render_history_table(entries)
        else:
            print_line("[warning]No history entries match that filter.[/]")

        print_line(
            "[muted]Enter a number to play, [heading]F <term|type>[/] to filter, "
            "[heading]R <num>[/] to remove, [heading]C[/] to clear all, or [heading]Q[/] to return.[/]"
        )

        action = prompt_line(
            "History action",
            hint=f"1-{len(entries)}, F <term>, R <#>, C, Q",
        ).lower()

        if not action or action == "q":
            return

        if action == "f" or action.startswith("f "):
            term = action[1:].strip()
            if not term:
                term = prompt_line("Filter by title, platform, or type", hint="video/audio/image/subs or blank to clear")
            active_filter = term.strip()
            continue

        if action == "c":
            if confirm(f"Clear all {len(all_entries)} item(s) from history?"):
                delete_files = confirm(
                    "Also delete downloaded video/audio files from disk?"
                )
                cleared, deleted = clear_history(delete_files=delete_files)
                msg = f"Cleared {cleared} history item(s)."
                if delete_files:
                    msg += f" Deleted {deleted} file(s) from disk."
                print_block(
                    status_panel(msg, "History Cleared", border_style="success", icon="[success]✔[/]"),
                    top=1,
                )
            continue

        if action.startswith("r"):
            target_str = action[1:].strip() or prompt_line(
                "Item number to remove", hint=f"1-{len(entries)}, Q = cancel"
            ).lower()
            if not target_str or target_str == "q":
                continue
            if not target_str.isdigit() or not (1 <= int(target_str) <= len(entries)):
                print_line("[error]Invalid item number.[/]")
                continue

            entry = entries[int(target_str) - 1]
            delete_file = False
            if Path(entry.get("file_path", "")).is_file():
                delete_file = confirm("Also delete the file from disk?")

            removed, file_deleted = remove_history_entry(
                entry.get("id"), delete_file=delete_file
            )
            if removed:
                msg = f"Removed \"{escape(removed.get('title', 'item'))}\"."
                if file_deleted:
                    msg += " File deleted from disk."
                print_line(f"[success]{msg}[/]")
            continue

        if action.isdigit() and 1 <= int(action) <= len(entries):
            entry = entries[int(action) - 1]
            path = Path(entry.get("file_path", ""))
            if not path.is_file():
                print_line(
                    f"[warning]File no longer exists: {escape(str(path))}[/]"
                )
                continue
            if open_file(path):
                print_line(f"[success]Playing:[/] {escape(path.name)}")
            else:
                print_line("[warning]Could not launch media player.[/]")
            continue

        print_line("[error]Invalid command.[/]")


# --------------------------------------------------------------------------
# Settings and main loop
# --------------------------------------------------------------------------

def change_download_location():
    print_section("Download Location")

    try:
        current = str(get_download_dir())
        print_block(
            status_panel(
                f"[accent.bold]{escape(current)}[/]",
                "Current Folder",
                border_style="card.border",
            ),
            top=1,
        )

        new_path = prompt_line("New download directory", hint="Q = cancel")

        if new_path.lower() == "q":
            print_line("[warning]Cancelled.[/]")
            return

        if not new_path:
            print_line("[error]Directory cannot be empty.[/]")
            return

        new_dir = save_download_dir(new_path)

        print_block(
            status_panel(
                f"[heading]{escape(str(new_dir))}[/]",
                "Location Updated",
                border_style="success",
                icon="[success]✔[/]",
            ),
            top=1,
        )

    except (OSError, ValueError) as error:
        show_error(f"Unable to change download location: {error}")


def parse_cli_theme(argv):
    """Extract optional --theme <auto|system|light|dark> from argv."""

    for index, arg in enumerate(argv):
        if arg == "--theme" and index + 1 < len(argv):
            return normalize_theme_mode(argv[index + 1])

        if arg.startswith("--theme="):
            return normalize_theme_mode(arg.split("=", 1)[1])

    return None


def main():
    check_requirements()
    start_update_check()

    while True:
        show_menu()

        choice = prompt_line("Choose an option", hint="1-6, S = subs, I = image, H = history, G = IG, T = theme").lower()

        if choice == "1":
            inspect_single("video")

        elif choice == "2":
            inspect_single("audio")

        elif choice == "3":
            inspect_playlist()

        elif choice == "s":
            inspect_single("subtitles")

        elif choice == "i":
            inspect_single("image")

        elif choice == "4":
            change_download_location()

        elif choice == "5":
            manage_updates()

        elif choice == "h":
            show_history()

        elif choice == "g":
            configure_instagram_access()

        elif choice == "t":
            change_theme()

        elif choice == "tc":
            refresh_console(cycle_theme_mode(theme_mode))
            print_line(f"[success]Theme switched to {escape(theme_summary())}.[/]")
            continue

        elif choice in ("6", "q", "exit"):
            print_line("\n[muted]Goodbye![/]\n")
            break

        else:
            print_line("[error]Invalid option. Enter 1-6, I, H, G, or T.[/]")

        console.input("\n  [muted]Press Enter to return to the menu…[/]")


def build_cli_parser():
    """Build the command-line argument parser for Zardit CLI."""

    parser = argparse.ArgumentParser(
        prog="zardit-cli",
        description="Zardit — privacy-conscious media downloader (Terminal UI & direct clip CLI).",
        epilog=(
            "Timestamp formats for --start and --end:\n"
            "  MM:SS     e.g. 01:30 (1 minute 30 seconds)\n"
            "  HH:MM:SS  e.g. 00:01:30 or 01:15:00\n"
            "Both --start and --end must be supplied together (with end > start), "
            "or omit both for a normal full-length download."
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument(
        "--theme",
        choices=("auto", "system", "light", "dark"),
        default=None,
        help="Terminal color theme override.",
    )
    parser.add_argument(
        "--diagnostics",
        action="store_true",
        help="Print redacted system and configuration diagnostics and exit.",
    )
    parser.add_argument(
        "--url",
        default=None,
        help="Media URL for direct download without entering the interactive menu.",
    )
    parser.add_argument(
        "--urls-file",
        default=None,
        metavar="PATH",
        help="Read media URLs (one per line, ignoring # comments) for sequential direct downloads.",
    )
    parser.add_argument(
        "--kind",
        choices=("video", "audio"),
        default="video",
        help="Download type when --url is specified (default: video).",
    )
    parser.add_argument(
        "--quality",
        default=None,
        help="Video resolution (e.g. 720, 1080) or audio bitrate (original, 128, 192, 256, 320).",
    )
    parser.add_argument(
        "--start",
        default=None,
        metavar="TIME",
        help="Optional clip start time in MM:SS or HH:MM:SS format (e.g. 00:30 or 00:01:30).",
    )
    parser.add_argument(
        "--end",
        default=None,
        metavar="TIME",
        help="Optional clip end time in MM:SS or HH:MM:SS format (e.g. 01:45 or 00:02:15).",
    )
    parser.add_argument(
        "--concurrency",
        type=int,
        default=None,
        metavar="N",
        help="Parallel download workers (1-4) for --urls-file batch or playlist downloads.",
    )
    parser.add_argument(
        "--incognito",
        action="store_true",
        help="Do not record downloaded items in history for this session.",
    )
    parser.add_argument(
        "--ipv4",
        action="store_true",
        default=None,
        help="Force yt-dlp requests and downloads over IPv4.",
    )
    parser.add_argument(
        "--rate-limit",
        type=int,
        choices=RATE_LIMIT_CHOICES,
        default=None,
        metavar="MBPS",
        help="Limit download speed in MB/s (0 = unlimited).",
    )
    parser.add_argument(
        "--restrict-filenames",
        action="store_true",
        default=None,
        help="Restrict output filenames to ASCII-safe characters.",
    )
    parser.add_argument(
        "--sponsorblock",
        choices=SPONSORBLOCK_MODES,
        default=None,
        help="Opt-in YouTube SponsorBlock mode: off, mark (sponsors only), or remove (queries sponsor.ajay.app).",
    )
    parser.add_argument(
        "--embed-chapters",
        action=argparse.BooleanOptionalAction,
        default=None,
        help="Embed native media chapters into downloaded video/audio when available (offline, any site).",
    )
    return parser


def _resolve_direct_setting(kind, quality_arg, info):
    settings = load_settings()
    if kind == "audio":
        if quality_arg is not None:
            raw = str(quality_arg).strip().lower()
            if raw == "original":
                return "original"
            if raw.isdigit() and int(raw) in AUDIO_CHOICES:
                return int(raw)
            raise DownloadError("Unsupported --quality for audio. Use original, 128, 192, 256, or 320.")
        return settings.get("audio_bitrate") or AUDIO_CHOICES[0]

    qualities = [opt.value for opt in video_format_options(info)]
    if not qualities:
        raise DownloadError("No downloadable video qualities found for this URL.")
    if quality_arg is not None:
        raw = str(quality_arg).strip().lower().rstrip("p")
        if not raw.isdigit():
            raise DownloadError("Unsupported --quality for video. Use a resolution like 720 or 1080.")
        req_q = int(raw)
        if req_q in qualities:
            return req_q
        lower_or_eq = [q for q in qualities if q <= req_q]
        return lower_or_eq[0] if lower_or_eq else qualities[0]
    default_q = settings.get("video_quality")
    return default_q if default_q in qualities else qualities[0]


def run_direct_cli(args):
    """Execute a direct CLI download (used when --url is supplied)."""

    check_requirements()
    clip, clip_err = validate_clip_range(args.start, args.end)
    if clip_err:
        show_error(clip_err)
        return 2

    try:
        with console.status("  [accent]Fetching media information…[/]"):
            info = fetch_video_info(args.url)
    except DownloadError as error:
        show_error(error)
        return 1

    if args.start or args.end:
        clip, clip_err = validate_clip_range(
            args.start, args.end, duration_seconds=info.get("duration")
        )
        if clip_err:
            show_error(clip_err)
            return 2

    try:
        setting = _resolve_direct_setting(args.kind, args.quality, info)
    except DownloadError as error:
        show_error(error)
        return 2

    function = download_audio if args.kind == "audio" else download_video
    ok = run_download(
        function,
        args.url,
        setting,
        info,
        kind=args.kind,
        start_time=clip.start_label if clip is not None else None,
        end_time=clip.end_label if clip is not None else None,
    )
    return 0 if ok else 1


def _load_urls_file(file_path):
    """Read valid public media URLs from a newline-delimited batch file."""

    path = Path(file_path)
    try:
        raw_lines = path.read_text(encoding="utf-8").splitlines()
    except OSError as exc:
        raise DownloadError(f"Could not read URLs file: {exc}") from exc

    urls = []
    for idx, raw_line in enumerate(raw_lines, start=1):
        stripped = raw_line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        valid_url = extract_media_url(stripped)
        if not valid_url:
            raise DownloadError(f"Line {idx} in URLs file is not a valid public URL.")
        urls.append(valid_url)

    if not urls:
        raise DownloadError("No downloadable URLs found in the URLs file.")
    return urls


def run_batch_cli(args):
    """Execute direct CLI downloads for every URL in --urls-file."""

    check_requirements()
    if args.concurrency is not None and args.concurrency < 1:
        show_error("--concurrency must be at least 1.")
        return 2

    try:
        urls = _load_urls_file(args.urls_file)
    except DownloadError as error:
        show_error(error)
        return 2

    workers = (
        max(1, min(int(args.concurrency), 4))
        if args.concurrency is not None
        else get_playlist_concurrency()
    )
    total = len(urls)

    if workers <= 1 or total <= 1:
        failures = 0
        for index, url in enumerate(urls, start=1):
            print_line(f"\n[accent.bold]Batch item {index}/{total}:[/] {escape(url)}")
            single_args = argparse.Namespace(**vars(args))
            single_args.url = url
            code = run_direct_cli(single_args)
            if code == 2:
                return 2
            if code != 0:
                failures += 1
    else:
        _, clip_err = validate_clip_range(args.start, args.end)
        if clip_err:
            show_error(clip_err)
            return 2

        output_lock = threading.Lock()
        history_lock = threading.Lock()

        class _BatchReporter(Reporter):
            def __init__(self, idx):
                self._idx = idx

            def message(self, text, level="info"):
                if level in ("warning", "error"):
                    style = "error" if level == "error" else "warning"
                    with output_lock:
                        print_line(f"[{style}][{self._idx}/{total}] {escape(text)}[/]")

        def _process_one(index, url):
            with output_lock:
                print_line(f"[accent.bold][{index}/{total}][/] Starting: {escape(url)}")
            try:
                info = fetch_video_info(url)
                clip = None
                if args.start or args.end:
                    clip, item_clip_err = validate_clip_range(
                        args.start, args.end, duration_seconds=info.get("duration")
                    )
                    if item_clip_err:
                        with output_lock:
                            print_line(f"[error][{index}/{total}] {escape(item_clip_err)}[/]")
                        return 2
                setting = _resolve_direct_setting(args.kind, args.quality, info)
                function = download_audio if args.kind == "audio" else download_video
                dl_kwargs = {"info": info, "reporter": _BatchReporter(index)}
                if clip is not None:
                    dl_kwargs["start_time"] = clip.start_label
                    dl_kwargs["end_time"] = clip.end_label
                dl_kwargs.update(_CLI_DOWNLOAD_OVERRIDES)
                result = function(url, setting, **dl_kwargs)
                with output_lock:
                    if result.status == "completed" and result.file_path is not None:
                        print_line(f"[success][{index}/{total}] Saved:[/] {escape(result.filename)}")
                    elif result.status == "exists":
                        print_line(f"[muted][{index}/{total}] Already downloaded:[/] {escape(result.filename)}")
                    else:
                        print_line(f"[warning][{index}/{total}] Cancelled[/]")
                        return 1
                if result.status == "completed" and result.file_path is not None:
                    q_label = choice_text(args.kind, setting)
                    if clip is not None:
                        q_label = f"{q_label} ({clip.start_label}-{clip.end_label})"
                    if not _is_incognito():
                        with history_lock:
                            add_history_entry(
                                title=info.get("title") or result.file_path.stem,
                                file_path=result.file_path,
                                kind=args.kind,
                                quality=q_label,
                                video_id=info.get("id", ""),
                                duration=clip.duration_seconds if clip is not None else info.get("duration"),
                                platform=detect_platform(url),
                            )
                return 0
            except DownloadError as err:
                with output_lock:
                    print_line(f"[error][{index}/{total}] {escape(str(err))}[/]")
                return 1

        print_line(f"[accent.bold]Running {total} batch items across {workers} parallel workers…[/]")
        failures = 0
        with ThreadPoolExecutor(max_workers=workers) as pool:
            codes = list(pool.map(lambda pair: _process_one(pair[0], pair[1]), enumerate(urls, start=1)))
        for code in codes:
            if code == 2:
                return 2
            if code != 0:
                failures += 1

    if failures:
        print_line(f"\n[warning]Batch completed with {failures} failure(s) out of {total}.[/]")
        return 1
    print_line(f"\n[success]All {total} batch item(s) completed.[/]")
    return 0


def run(argv=None):
    global _CLI_PRESET_CLIP, _CLI_CONCURRENCY, _CLI_INCOGNITO, _CLI_DOWNLOAD_OVERRIDES
    setup_logging()

    parser = build_cli_parser()
    args = parser.parse_args(sys.argv[1:] if argv is None else argv)

    if args.diagnostics:
        print(diagnostics_text())
        return 0

    if args.concurrency is not None and args.concurrency < 1:
        show_error("--concurrency must be at least 1.")
        return 2

    if args.theme is not None:
        refresh_console(normalize_theme_mode(args.theme))

    if args.start is not None or args.end is not None:
        _, clip_err = validate_clip_range(args.start, args.end)
        if clip_err:
            show_error(clip_err)
            return 2

    overrides = {}
    if args.rate_limit is not None:
        overrides["rate_limit_mbps"] = args.rate_limit
    if args.ipv4 is not None:
        overrides["force_ipv4"] = bool(args.ipv4)
    if args.restrict_filenames is not None:
        overrides["restrict_filenames"] = bool(args.restrict_filenames)
    if args.sponsorblock is not None:
        overrides["sponsorblock_mode"] = args.sponsorblock
    if args.embed_chapters is not None:
        overrides["embed_chapters"] = bool(args.embed_chapters)

    _CLI_INCOGNITO = bool(args.incognito)
    _CLI_DOWNLOAD_OVERRIDES = overrides

    try:
        if args.urls_file:
            if args.url:
                show_error("Specify either --url or --urls-file, not both.")
                return 2
            return run_batch_cli(args)

        if args.url:
            return run_direct_cli(args)

        _CLI_PRESET_CLIP = (args.start, args.end)
        _CLI_CONCURRENCY = args.concurrency
        main()
        return 0

    except (KeyboardInterrupt, EOFError):
        print("\n\nApplication interrupted. Goodbye!")
        return 0
    finally:
        _CLI_PRESET_CLIP = (None, None)
        _CLI_CONCURRENCY = None
        _CLI_INCOGNITO = False
        _CLI_DOWNLOAD_OVERRIDES = {}


if __name__ == "__main__":
    run()
