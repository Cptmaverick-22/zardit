"""Desktop integration: notifications and opening folders."""

import os
import shutil
import subprocess
import sys
from pathlib import Path

MAX_NOTIFICATION_CHARS = 200

def notify(title, message):
    """Show a desktop notification if the system supports it (Linux)."""

    if shutil.which("notify-send"):
        message = str(message)

        if len(message) > MAX_NOTIFICATION_CHARS:
            message = message[:MAX_NOTIFICATION_CHARS - 1] + "…"

        # "--" makes sure a video title that starts with "-" is not read as
        # an option.
        subprocess.run(["notify-send", "--", title, message], check=False)

def open_file(path):
    """Open a media file in the user's default application."""

    return open_folder(path)


def open_folder(path):
    """Open a folder in the file manager. Returns True if it was launched."""

    path = str(path)

    try:
        if sys.platform == "win32":
            os.startfile(path)
        elif sys.platform == "darwin":
            subprocess.Popen(["open", path])
        elif shutil.which("xdg-open"):
            subprocess.Popen(
                ["xdg-open", path],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        else:
            return False

    except OSError:
        return False

    return True


def reveal_file(path):
    """Reveal a downloaded file in the system file manager, or open its folder."""

    target = Path(path)
    if target.is_dir():
        return open_folder(target)
    if not target.exists():
        if target.parent.is_dir():
            return open_folder(target.resolve().parent)
        return False

    resolved = str(target.resolve())
    try:
        if sys.platform == "win32":
            subprocess.Popen(["explorer", f"/select,{os.path.normpath(resolved)}"])
            return True
        if sys.platform == "darwin":
            subprocess.Popen(["open", "-R", resolved])
            return True
        if shutil.which("dbus-send"):
            proc = subprocess.Popen(
                [
                    "dbus-send",
                    "--session",
                    "--dest=org.freedesktop.FileManager1",
                    "--type=method_call",
                    "/org/freedesktop/FileManager1",
                    "org.freedesktop.FileManager1.ShowItems",
                    f"array:string:{target.resolve().as_uri()}",
                    "string:",
                ],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            if proc is not None:
                return True
    except OSError:
        pass

    return open_folder(target.resolve().parent)
