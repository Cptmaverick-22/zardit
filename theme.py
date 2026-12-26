"""Shared Dark/Light/System theme tokens, QSS builder, and Rich themes."""

import os
import re
from config import load_settings, remember_setting

THEME_MODES = ("system", "light", "dark")

THEME_LABELS = {
    "system": "Auto",
    "light": "Light",
    "dark": "Dark",
}

ACCENT_MODES = ("red", "blue", "green", "purple", "teal", "orange", "pink")

ACCENT_PRESETS = {
    "red": {
        "label": "Red",
        "hex": "#E11D48",
        "hover": "#BE123C",
        "pressed": "#9F1239",
        "soft_dark": "rgba(225, 29, 72, 0.16)",
        "soft_light": "rgba(225, 29, 72, 0.10)",
        "border": "rgba(225, 29, 72, 0.36)",
        "fg": "#FFFFFF",
    },
    "blue": {
        "label": "Blue",
        "hex": "#2563EB",
        "hover": "#1D4ED8",
        "pressed": "#1E40AF",
        "soft_dark": "rgba(37, 99, 235, 0.18)",
        "soft_light": "rgba(37, 99, 235, 0.10)",
        "border": "rgba(37, 99, 235, 0.36)",
        "fg": "#FFFFFF",
    },
    "green": {
        "label": "Green",
        "hex": "#16A34A",
        "hover": "#15803D",
        "pressed": "#166534",
        "soft_dark": "rgba(22, 163, 74, 0.18)",
        "soft_light": "rgba(22, 163, 74, 0.10)",
        "border": "rgba(22, 163, 74, 0.36)",
        "fg": "#FFFFFF",
    },
    "purple": {
        "label": "Purple",
        "hex": "#7C3AED",
        "hover": "#6D28D9",
        "pressed": "#5B21B6",
        "soft_dark": "rgba(124, 58, 237, 0.18)",
        "soft_light": "rgba(124, 58, 237, 0.10)",
        "border": "rgba(124, 58, 237, 0.36)",
        "fg": "#FFFFFF",
    },
    "teal": {
        "label": "Teal",
        "hex": "#0D9488",
        "hover": "#0F766E",
        "pressed": "#115E59",
        "soft_dark": "rgba(13, 148, 136, 0.18)",
        "soft_light": "rgba(13, 148, 136, 0.10)",
        "border": "rgba(13, 148, 136, 0.36)",
        "fg": "#FFFFFF",
    },
    "orange": {
        "label": "Orange",
        "hex": "#EA580C",
        "hover": "#C2410C",
        "pressed": "#9A3412",
        "soft_dark": "rgba(234, 88, 12, 0.18)",
        "soft_light": "rgba(234, 88, 12, 0.10)",
        "border": "rgba(234, 88, 12, 0.36)",
        "fg": "#FFFFFF",
    },
    "pink": {
        "label": "Pink",
        "hex": "#DB2777",
        "hover": "#BE185D",
        "pressed": "#9D174D",
        "soft_dark": "rgba(219, 39, 119, 0.18)",
        "soft_light": "rgba(219, 39, 119, 0.10)",
        "border": "rgba(219, 39, 119, 0.36)",
        "fg": "#FFFFFF",
    },
}


def normalize_accent_mode(value):
    """Return a valid accent mode key, defaulting to 'red'."""

    if isinstance(value, str):
        cleaned = value.strip().lower()
        if cleaned in ACCENT_PRESETS:
            return cleaned
    return "red"


def get_saved_accent():
    """Load the persisted accent preference, defaulting to 'red'."""

    return normalize_accent_mode(load_settings().get("accent"))


def save_accent(accent):
    """Persist the chosen accent color key and return the normalized value."""

    normalized = normalize_accent_mode(accent)
    remember_setting("accent", normalized)
    return normalized


def normalize_theme_mode(value):
    """Return a valid theme mode ('system', 'light', or 'dark')."""

    if isinstance(value, str):
        cleaned = value.strip().lower()

        if cleaned == "auto":
            return "system"

        if cleaned in THEME_MODES:
            return cleaned

    return "system"


def get_saved_theme():
    """Load the persisted theme preference, defaulting to 'system'."""

    return normalize_theme_mode(load_settings().get("theme"))


def save_theme(mode):
    """Persist the chosen theme mode and return the normalized value."""

    normalized = normalize_theme_mode(mode)
    remember_setting("theme", normalized)
    return normalized


def cycle_theme_mode(current):
    """Return the next theme mode in sequence: system -> light -> dark."""

    normalized = normalize_theme_mode(current)
    index = THEME_MODES.index(normalized)
    return THEME_MODES[(index + 1) % len(THEME_MODES)]


def detect_terminal_theme():
    """Best-effort detection of 'light' or 'dark' terminal background.

    Inspects COLORFGBG (used by many terminal emulators as 'fg;bg') and
    returns 'light' for bright background indices, otherwise 'dark'.
    """

    colorfgbg = os.environ.get("COLORFGBG", "").strip()

    if colorfgbg:
        parts = [p for p in colorfgbg.replace(":", ";").split(";") if p.isdigit()]

        if parts:
            bg = int(parts[-1])

            if bg in (7, 15) or bg >= 248:
                return "light"

            return "dark"

    return "dark"


def resolve_terminal_theme(mode=None):
    """Resolve 'system'/None into 'light' or 'dark' for terminal rendering."""

    normalized = normalize_theme_mode(mode if mode is not None else get_saved_theme())

    if normalized == "system":
        return detect_terminal_theme()

    return normalized


# --------------------------------------------------------------------------
# GUI palettes & stylesheet
# --------------------------------------------------------------------------

GUI_PALETTES = {
    "light": {
        "bg": "#F6F7F9",
        "surface": "#FFFFFF",
        "surface_alt": "#EEF0F4",
        "surface_hover": "#E3E6EC",
        "input_bg": "#EEF0F4",
        "input_focus_bg": "#FFFFFF",
        "border": "rgba(15, 23, 42, 0.075)",
        "border_strong": "rgba(15, 23, 42, 0.14)",
        "divider": "rgba(15, 23, 42, 0.075)",
        "text": "#0F131B",
        "text_secondary": "#4E5666",
        "text_muted": "#778091",
        "accent": "#E11D48",
        "accent_hover": "#BE123C",
        "accent_pressed": "#9F1239",
        "accent_soft": "rgba(225, 29, 72, 0.10)",
        "accent_soft_border": "rgba(225, 29, 72, 0.36)",
        "accent_text": "#FFFFFF",
        "secondary_bg": "#EEF0F4",
        "secondary_hover": "#E3E6EC",
        "secondary_pressed": "#D5D9E2",
        "secondary_text": "#0F131B",
        "danger_bg": "rgba(244, 63, 94, 0.10)",
        "danger_hover": "rgba(244, 63, 94, 0.18)",
        "danger_border": "rgba(244, 63, 94, 0.32)",
        "danger_text": "#E11D48",
        "thumb_bg": "#E3E6EC",
        "shimmer_a": "#E8EBF0",
        "shimmer_b": "#F3F5F8",
        "list_alt": "#EEF0F4",
        "list_selected": "rgba(225, 29, 72, 0.10)",
        "list_selected_text": "#0F131B",
        "progress_track": "#E3E6EC",
        "badge_bg": "#EEF0F4",
        "badge_text": "#4E5666",
        "segment_bg": "#EEF0F4",
        "segment_active_bg": "#FFFFFF",
        "segment_active_text": "#0F131B",
        "scrollbar": "rgba(15, 23, 42, 0.16)",
        "scrollbar_hover": "rgba(15, 23, 42, 0.28)",
        "info_bg": "rgba(37, 99, 235, 0.10)",
        "info_border": "rgba(37, 99, 235, 0.28)",
        "info_text": "#2563EB",
        "success_bg": "rgba(16, 185, 129, 0.10)",
        "success_border": "rgba(16, 185, 129, 0.32)",
        "success_text": "#059669",
        "warning_bg": "rgba(245, 158, 11, 0.12)",
        "warning_border": "rgba(245, 158, 11, 0.32)",
        "warning_text": "#D97706",
        "error_bg": "rgba(244, 63, 94, 0.10)",
        "error_border": "rgba(244, 63, 94, 0.32)",
        "error_text": "#E11D48",
        "disabled_bg": "#E3E6EC",
        "disabled_text": "#778091",
    },
    "dark": {
        "bg": "#0B0C10",
        "surface": "#13151B",
        "surface_alt": "#1A1E26",
        "surface_hover": "#222632",
        "input_bg": "#1A1E26",
        "input_focus_bg": "#1E222D",
        "border": "rgba(255, 255, 255, 0.07)",
        "border_strong": "rgba(255, 255, 255, 0.13)",
        "divider": "rgba(255, 255, 255, 0.07)",
        "text": "#F4F5F8",
        "text_secondary": "#A2A9B8",
        "text_muted": "#6E7687",
        "accent": "#E11D48",
        "accent_hover": "#BE123C",
        "accent_pressed": "#9F1239",
        "accent_soft": "rgba(225, 29, 72, 0.16)",
        "accent_soft_border": "rgba(225, 29, 72, 0.36)",
        "accent_text": "#FFFFFF",
        "secondary_bg": "#1A1E26",
        "secondary_hover": "#222632",
        "secondary_pressed": "#2A2F3E",
        "secondary_text": "#F4F5F8",
        "danger_bg": "rgba(244, 63, 94, 0.12)",
        "danger_hover": "rgba(244, 63, 94, 0.22)",
        "danger_border": "rgba(244, 63, 94, 0.34)",
        "danger_text": "#FB7185",
        "thumb_bg": "#1A1E26",
        "shimmer_a": "#171A22",
        "shimmer_b": "#232734",
        "list_alt": "#161922",
        "list_selected": "rgba(225, 29, 72, 0.16)",
        "list_selected_text": "#F4F5F8",
        "progress_track": "#222632",
        "badge_bg": "#1A1E26",
        "badge_text": "#A2A9B8",
        "segment_bg": "#1A1E26",
        "segment_active_bg": "#13151B",
        "segment_active_text": "#F4F5F8",
        "scrollbar": "rgba(255, 255, 255, 0.14)",
        "scrollbar_hover": "rgba(255, 255, 255, 0.26)",
        "info_bg": "rgba(37, 99, 235, 0.14)",
        "info_border": "rgba(37, 99, 235, 0.30)",
        "info_text": "#60A5FA",
        "success_bg": "rgba(16, 185, 129, 0.12)",
        "success_border": "rgba(16, 185, 129, 0.34)",
        "success_text": "#10B981",
        "warning_bg": "rgba(245, 158, 11, 0.14)",
        "warning_border": "rgba(245, 158, 11, 0.32)",
        "warning_text": "#F59E0B",
        "error_bg": "rgba(244, 63, 94, 0.12)",
        "error_border": "rgba(244, 63, 94, 0.34)",
        "error_text": "#F43F5E",
        "disabled_bg": "#1A1E26",
        "disabled_text": "#6E7687",
    },
}


def get_gui_palette(theme_name, accent=None):
    """Return a theme palette dict with the chosen accent applied."""

    is_dark = theme_name == "dark"
    base = dict(GUI_PALETTES["dark" if is_dark else "light"])
    preset = ACCENT_PRESETS[normalize_accent_mode(accent)]
    base["accent"] = preset["hex"]
    base["accent_hover"] = preset["hover"]
    base["accent_pressed"] = preset["pressed"]
    base["accent_soft"] = preset["soft_dark"] if is_dark else preset["soft_light"]
    base["accent_soft_border"] = preset["border"]
    base["accent_text"] = preset["fg"]
    base["list_selected"] = base["accent_soft"]
    return base


def _scale_qss_metrics(qss: str, scale: float) -> str:
    """Scale QSS font sizes and input heights proportionally; no-op at scale=1.0."""

    if abs(scale - 1.0) < 0.01:
        return qss
    s = max(0.9, min(1.35, float(scale)))

    def _scale_font(match: re.Match) -> str:
        val = float(match.group(1))
        scaled = round(val * s * 2.0) / 2.0
        text = f"{int(scaled)}" if scaled.is_integer() else f"{scaled:.1f}"
        return f"font-size: {text}px"

    out = re.sub(r"font-size:\s*(\d+(?:\.\d+)?)px", _scale_font, qss)
    input_min_h = int(round(22 * s))
    out = out.replace("min-height: 22px;", f"min-height: {input_min_h}px;")
    check_sz = int(round(16 * s))
    out = re.sub(
        r"(QLabel#subtitleCheck\s*\{[^}]*?\})",
        lambda m: (
            m.group(1)
            .replace("min-width: 16px;", f"min-width: {check_sz}px;")
            .replace("max-width: 16px;", f"max-width: {check_sz}px;")
            .replace("min-height: 16px;", f"min-height: {check_sz}px;")
            .replace("max-height: 16px;", f"max-height: {check_sz}px;")
        ),
        out,
        count=1,
        flags=re.DOTALL,
    )
    return out


def build_qt_stylesheet(theme_name, accent=None, scale=1.0):
    """Generate a modern QSS stylesheet for 'light' or 'dark' theme, accent, and UI scale."""

    c = get_gui_palette(theme_name, accent=accent)

    qss = f"""
    QWidget {{
        color: {c["text"]};
        font-size: 13.5px;
    }}

    QWidget#mainWindow {{
        background-color: {c["bg"]};
        border: none;
    }}

    QWidget#scrollContent, QWidget#contentHost {{
        background-color: {c["bg"]};
    }}

    QWidget#titleBar {{
        background-color: {c["surface"]};
        border-bottom: 1px solid {c["border"]};
    }}

    QLabel#titleBarBrand {{
        font-size: 12.5px;
        font-weight: 700;
        color: {c["text"]};
    }}

    QLabel#titleBarLogo {{
        background-color: {c["accent"]};
        color: {c["accent_text"]};
        border-radius: 5px;
        font-size: 11px;
        font-weight: 800;
    }}

    QLabel#titleBarVersion {{
        font-size: 10.5px;
        font-weight: 500;
        color: {c["text_muted"]};
    }}

    QPushButton#windowCtrlBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 6px;
        padding: 0px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#windowCtrlBtn:hover {{
        background-color: {c["surface_hover"]};
        color: {c["text"]};
    }}

    QPushButton#windowCloseBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 6px;
        padding: 0px;
        font-size: 13px;
        font-weight: 600;
    }}

    QPushButton#windowCloseBtn:hover {{
        background-color: #E11D48;
        color: #FFFFFF;
    }}

    QFrame#sidebarRail {{
        background-color: {c["surface"]};
        border-right: 1px solid {c["border"]};
    }}

    QLabel#sidebarSectionLabel {{
        font-size: 10.5px;
        font-weight: 700;
        letter-spacing: 0.9px;
        color: {c["text_muted"]};
    }}

    QPushButton#sidebarNavBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: 1px solid transparent;
        border-radius: 10px;
        padding: 10px 12px;
        font-size: 13.5px;
        font-weight: 600;
        text-align: left;
    }}

    QPushButton#sidebarNavBtn:hover {{
        background-color: {c["surface_alt"]};
        color: {c["text"]};
    }}

    QPushButton#sidebarNavBtn:checked {{
        background-color: {c["accent_soft"]};
        color: {c["accent"]};
        border: 1px solid {c["accent_soft_border"]};
    }}

    QLabel#sidebarHistoryBadge {{
        background-color: {c["accent"]};
        color: {c["accent_text"]};
        border-radius: 9px;
        padding: 1px 6px;
        min-width: 16px;
        font-size: 10.5px;
        font-weight: 700;
    }}

    QLabel#sidebarHistoryBadge[muted="true"] {{
        background-color: {c["surface_hover"]};
        color: {c["text_secondary"]};
    }}

    QLabel#sidebarThemeValue {{
        color: {c["text_muted"]};
        font-size: 11.5px;
        font-weight: 500;
    }}

    QLabel#sidebarUpdateDot {{
        background-color: {c["accent"]};
        border-radius: 3px;
        min-width: 6px;
        max-width: 6px;
        min-height: 6px;
        max-height: 6px;
    }}

    QPushButton#sidebarFooterBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 9px;
        padding: 7px 10px;
        font-size: 12.5px;
        font-weight: 500;
        text-align: left;
    }}

    QPushButton#sidebarFooterBtn:hover {{
        background-color: {c["surface_alt"]};
        color: {c["text"]};
    }}

    QPushButton#sidebarFooterBtn[updateAvailable="true"] {{
        color: {c["warning_text"]};
        background-color: {c["warning_bg"]};
    }}

    QFrame#sidebarTransferCard {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["accent_soft_border"]};
        border-radius: 10px;
    }}

    QFrame#narrowTopNav {{
        background-color: {c["surface"]};
        border-bottom: 1px solid {c["border"]};
    }}

    QPushButton#narrowNavBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 8px;
        padding: 5px 9px;
        font-size: 11.5px;
        font-weight: 600;
    }}

    QPushButton#narrowNavBtn:hover {{
        color: {c["text"]};
        background-color: {c["surface_alt"]};
    }}

    QPushButton#narrowNavBtn:checked {{
        background-color: {c["accent_soft"]};
        color: {c["accent"]};
    }}

    QScrollArea#mainScroll, QScrollArea#optionsScroll {{
        background-color: transparent;
        border: none;
    }}

    QWidget#optionsScrollBody {{
        background-color: transparent;
    }}

    QFrame#rightOptionsCard {{
        background-color: {c["surface"]};
        border: 1px solid {c["border"]};
        border-radius: 16px;
    }}

    QFrame#dropZone {{
        background-color: {c["surface"]};
        border: 1.5px dashed {c["border_strong"]};
        border-radius: 16px;
    }}

    QFrame#dropZone[dropActive="true"] {{
        background-color: {c["accent_soft"]};
        border: 1.5px dashed {c["accent"]};
    }}

    QFrame#historyTableHeader {{
        background-color: {c["surface_alt"]};
        border-bottom: 1px solid {c["border"]};
        border-top-left-radius: 15px;
        border-top-right-radius: 15px;
    }}

    QLabel#tableColHeader {{
        font-size: 11px;
        font-weight: 600;
        color: {c["text_muted"]};
    }}

    QLabel#missingInline {{
        color: {c["warning_text"]};
        font-size: 11px;
        font-weight: 500;
    }}

    QLabel#kbdBadge {{
        background-color: {c["surface_alt"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 6px;
        padding: 2px 7px;
        font-size: 11px;
        font-weight: 600;
    }}

    QPushButton#utilityCard {{
        background-color: {c["surface"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 14px;
        padding: 12px 14px;
        font-size: 12.5px;
        font-weight: 600;
        text-align: left;
    }}

    QPushButton#utilityCard:hover {{
        background-color: {c["surface_alt"]};
        border-color: {c["border_strong"]};
    }}

    QPushButton#utilityCard[updateAvailable="true"] {{
        border-color: {c["warning_border"]};
        background-color: {c["warning_bg"]};
    }}

    QLabel {{
        background-color: transparent;
    }}

    QLabel#appTitle {{
        font-size: 20px;
        font-weight: 800;
        color: {c["text"]};
    }}

    QLabel#pageTitle {{
        font-size: 22px;
        font-weight: 700;
        color: {c["text"]};
    }}

    QLabel#appSubtitle {{
        font-size: 12px;
        color: {c["text_secondary"]};
    }}

    QLabel#versionBadge {{
        background-color: {c["badge_bg"]};
        color: {c["badge_text"]};
        border: 1px solid {c["border"]};
        border-radius: 9px;
        padding: 2px 8px;
        font-size: 11px;
        font-weight: 600;
    }}

    QLabel#sectionTitle {{
        font-size: 13px;
        font-weight: 600;
        color: {c["text_secondary"]};
    }}

    QLabel#cardHeading {{
        font-size: 15px;
        font-weight: 600;
        color: {c["text"]};
    }}

    QLabel#fieldLabel {{
        font-size: 12.5px;
        font-weight: 600;
        color: {c["text_secondary"]};
    }}

    QLabel#mediaTitle {{
        font-size: 16.5px;
        font-weight: 700;
        color: {c["text"]};
    }}

    QLabel#mediaMeta {{
        font-size: 13px;
        color: {c["text_secondary"]};
    }}

    QLabel#typeBadge, QLabel#audioBadge, QLabel#imageBadge, QLabel#platformBadge, QLabel#subtitlesBadge {{
        background-color: {c["accent_soft"]};
        color: {c["accent"]};
        border: none;
        border-radius: 5px;
        padding: 1px 6px;
        font-size: 10px;
        font-weight: 700;
        letter-spacing: 0.4px;
    }}

    QLabel#historyDateHeader {{
        color: {c["text_secondary"]};
        font-size: 11.5px;
        font-weight: 700;
        padding: 6px 2px 2px 2px;
    }}

    QLabel#missingTag {{
        color: {c["warning_text"]};
        background-color: transparent;
        border: none;
        font-size: 11px;
        font-weight: 500;
    }}

    QLabel#countBadge {{
        background-color: {c["badge_bg"]};
        color: {c["text_muted"]};
        border-radius: 7px;
        padding: 2px 8px;
        font-size: 11px;
        font-weight: 600;
    }}

    QLabel#mutedText {{
        color: {c["text_secondary"]};
        font-size: 12px;
    }}

    QLabel#progressDetail {{
        color: {c["text_secondary"]};
        font-size: 11.5px;
    }}

    QLabel#thumbPlaceholder {{
        background-color: {c["thumb_bg"]};
        color: {c["text_muted"]};
        border: none;
        border-radius: 10px;
        font-size: 11px;
        font-weight: 700;
        letter-spacing: 1.5px;
    }}

    QLabel#historyThumbFallback {{
        background-color: {c["surface_alt"]};
        color: {c["text_muted"]};
        border: none;
        border-radius: 8px;
        font-size: 9.5px;
        font-weight: 700;
        letter-spacing: 0.6px;
    }}

    QFrame#card, QFrame#mediaCard, QFrame#heroCard, QFrame#urlCard, QFrame#skeletonCard, QFrame#historyTableCard {{
        background-color: {c["surface"]};
        border: 1px solid {c["border"]};
        border-radius: 16px;
    }}

    QFrame#urlCard[dropActive="true"] {{
        background-color: {c["accent_soft"]};
        border: 1.5px dashed {c["accent"]};
    }}

    QFrame#skeletonBlock {{
        background-color: {c["surface_alt"]};
        border: none;
        border-radius: 8px;
    }}

    QFrame#clipboardPill {{
        background-color: {c["surface"]};
        border: 1px solid {c["accent_soft_border"]};
        border-radius: 14px;
    }}

    QFrame#completedCard {{
        background-color: {c["success_bg"]};
        border: 1px solid {c["success_border"]};
        border-radius: 16px;
    }}

    QFrame#clipCard {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["border"]};
        border-radius: 12px;
    }}

    QFrame#privacyCallout {{
        background-color: {c["success_bg"]};
        border: 1px solid {c["success_border"]};
        border-radius: 12px;
    }}

    QPushButton#segmentTab {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: 1px solid transparent;
        border-radius: 8px;
        padding: 7px 12px;
        font-size: 12.5px;
        font-weight: 600;
    }}

    QPushButton#segmentTab:hover {{
        color: {c["text"]};
        background-color: {c["surface_hover"]};
    }}

    QPushButton#segmentTab:checked {{
        background-color: {c["segment_active_bg"]};
        color: {c["text"]};
        border: 1px solid {c["border_strong"]};
    }}

    QPushButton#imageFormatPill {{
        background-color: {c["surface_alt"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 9px 14px;
        font-size: 13px;
        font-weight: 600;
    }}

    QPushButton#imageFormatPill:hover {{
        background-color: {c["surface_hover"]};
        border-color: {c["border_strong"]};
    }}

    QPushButton#imageFormatPill:checked {{
        background-color: {c["accent"]};
        color: {c["accent_text"]};
        border: 1px solid {c["accent"]};
    }}

    QPushButton#accentLinkBtn {{
        background-color: transparent;
        color: {c["accent"]};
        border: none;
        border-radius: 6px;
        padding: 2px 6px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#accentLinkBtn:hover {{
        background-color: {c["accent_soft"]};
    }}

    QPushButton#iconTrashBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: 1px solid {c["border"]};
        border-radius: 8px;
        padding: 0px;
    }}

    QPushButton#iconTrashBtn:hover {{
        background-color: {c["danger_bg"]};
        color: {c["danger_text"]};
        border-color: {c["danger_border"]};
    }}

    QFrame#utilityCardFrame {{
        background-color: {c["surface"]};
        border: 1px solid {c["border"]};
        border-radius: 14px;
    }}

    QFrame#utilityCardFrame:hover {{
        background-color: {c["surface_alt"]};
        border-color: {c["border_strong"]};
    }}

    QFrame#utilityCardFrame[updateAvailable="true"] {{
        background-color: {c["warning_bg"]};
        border-color: {c["warning_border"]};
    }}

    QLabel#clipDurationBadge {{
        color: {c["accent"]};
        font-size: 11.5px;
        font-weight: 700;
    }}

    QPushButton#dropIconBox {{
        background-color: {c["accent_soft"]};
        border: none;
        border-radius: 10px;
        padding: 0px;
    }}

    QLabel#modalIconBadge {{
        background-color: {c["accent_soft"]};
        border-radius: 11px;
    }}

    QFrame#dialogCard {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["border"]};
        border-radius: 12px;
    }}

    QToolButton#platformTile {{
        background-color: {c["surface_alt"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 13px;
        padding: 12px 6px 10px 6px;
        font-size: 12.5px;
        font-weight: 600;
    }}

    QToolButton#platformTile:hover {{
        background-color: {c["surface_hover"]};
        border-color: {c["border_strong"]};
    }}

    QToolButton#platformTile:pressed {{
        background-color: {c["accent_soft"]};
        border-color: {c["accent_soft_border"]};
    }}

    QPushButton#historyPlayBtn {{
        background-color: {c["accent"]};
        color: {c["accent_text"]};
        border: none;
        border-radius: 8px;
        padding: 4px 12px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#historyPlayBtn:hover {{
        background-color: {c["accent_hover"]};
    }}

    QPushButton#historyPlayBtn:pressed {{
        background-color: {c["accent_pressed"]};
    }}

    QPushButton#historyPlayBtn:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
        border: none;
    }}

    QFrame#recentTile {{
        background-color: {c["surface"]};
        border: none;
        border-bottom: 1px solid {c["border"]};
        border-radius: 0px;
    }}

    QFrame#recentTile:hover {{
        background-color: {c["surface_alt"]};
    }}

    QLabel#heroTitle {{
        font-size: 15px;
        font-weight: 700;
        color: {c["text"]};
    }}

    QLabel#heroBody {{
        font-size: 12.5px;
        color: {c["text_secondary"]};
    }}

    QFrame#insetBar {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["border"]};
        border-radius: 12px;
    }}

    QFrame#divider {{
        background-color: {c["divider"]};
        border: none;
        max-height: 1px;
        min-height: 1px;
    }}

    QFrame#segmentGroup {{
        background-color: {c["segment_bg"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
    }}

    QPushButton#segmentBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 8px;
        padding: 5px 10px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#segmentBtn:hover {{
        color: {c["text"]};
        background-color: {c["surface_hover"]};
    }}

    QPushButton#segmentBtn:checked {{
        background-color: {c["segment_active_bg"]};
        color: {c["segment_active_text"]};
        border: 1px solid {c["border"]};
    }}

    QPushButton#subSegmentBtn {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 8px;
        padding: 5px 10px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#subSegmentBtn:hover {{
        color: {c["text"]};
        background-color: {c["surface_hover"]};
    }}

    QPushButton#subSegmentBtn:checked {{
        background-color: {c["accent_soft"]};
        color: {c["accent"]};
        border: none;
    }}

    QFrame#subtitleDrawerCard {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["border"]};
        border-radius: 12px;
    }}

    QFrame#deliveryTrack {{
        background-color: {c["surface"]};
        border: 1px solid {c["border"]};
        border-radius: 9px;
    }}

    QPushButton#deliveryPill {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        border-radius: 7px;
        padding: 4px 10px;
        font-size: 11.5px;
        font-weight: 600;
    }}

    QPushButton#deliveryPill:hover {{
        color: {c["text"]};
    }}

    QPushButton#deliveryPill:checked {{
        background-color: {c["accent_soft"]};
        color: {c["accent"]};
    }}

    QLineEdit, QPlainTextEdit, QTextEdit {{
        background-color: {c["input_bg"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 7px 12px;
        min-height: 22px;
        selection-background-color: {c["accent"]};
        selection-color: {c["accent_text"]};
    }}

    QPlainTextEdit#offlineSourceInput {{
        min-height: 160px;
    }}

    QLineEdit:hover, QPlainTextEdit:hover, QTextEdit:hover {{
        border-color: {c["border_strong"]};
    }}

    QLineEdit:focus, QPlainTextEdit:focus, QTextEdit:focus {{
        background-color: {c["input_focus_bg"]};
        border: 1.5px solid {c["accent"]};
    }}

    QLineEdit:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
    }}

    QComboBox {{
        background-color: {c["input_bg"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 7px 32px 7px 12px;
        min-height: 22px;
        font-weight: 500;
    }}

    QComboBox:hover {{
        border-color: {c["border_strong"]};
    }}

    QComboBox:focus {{
        border: 1.5px solid {c["accent"]};
    }}

    QComboBox:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
    }}

    QComboBox::drop-down {{
        subcontrol-origin: padding;
        subcontrol-position: top right;
        width: 28px;
        border: none;
    }}

    QComboBox QAbstractItemView {{
        background-color: {c["surface"]};
        color: {c["text"]};
        border: 1px solid {c["border_strong"]};
        border-radius: 10px;
        padding: 4px;
        selection-background-color: {c["accent_soft"]};
        selection-color: {c["accent"]};
        outline: none;
    }}

    QPushButton#subtitleTrigger {{
        background-color: {c["surface_alt"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 11px;
        padding: 9px 14px;
        font-size: 13px;
        font-weight: 600;
        text-align: left;
    }}

    QPushButton#subtitleTrigger:hover {{
        background-color: {c["surface_hover"]};
        border-color: {c["border_strong"]};
    }}

    QPushButton#subtitleTrigger[selected="true"] {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["border"]};
    }}

    QPushButton#subtitleTrigger:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
    }}

    QRadioButton#pillRadio {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: 1px solid transparent;
        border-radius: 8px;
        padding: 7px 12px;
        font-size: 12.5px;
        font-weight: 600;
        spacing: 6px;
    }}

    QRadioButton#pillRadio:hover {{
        color: {c["text"]};
    }}

    QRadioButton#pillRadio:checked {{
        background-color: {c["segment_active_bg"]};
        color: {c["text"]};
        border: 1px solid {c["border_strong"]};
    }}

    QRadioButton#pillRadio:disabled {{
        color: {c["disabled_text"]};
    }}

    QRadioButton#pillRadio::indicator {{
        width: 0px;
        height: 0px;
        border: none;
        background: transparent;
        margin: 0px;
        padding: 0px;
    }}

    QPushButton {{
        background-color: {c["secondary_bg"]};
        color: {c["secondary_text"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 7px 14px;
        font-weight: 600;
    }}

    QPushButton:hover {{
        background-color: {c["secondary_hover"]};
        border-color: {c["border_strong"]};
    }}

    QPushButton:pressed {{
        background-color: {c["secondary_pressed"]};
    }}

    QPushButton:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
        border-color: transparent;
    }}

    QPushButton#primaryBtn {{
        background-color: {c["accent"]};
        color: {c["accent_text"]};
        border: none;
        border-radius: 11px;
        padding: 10px 20px;
        font-size: 14px;
        font-weight: 600;
    }}

    QPushButton#primaryBtn:hover {{
        background-color: {c["accent_hover"]};
    }}

    QPushButton#primaryBtn:pressed {{
        background-color: {c["accent_pressed"]};
    }}

    QPushButton#primaryBtn:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
    }}

    QPushButton#accentSoftBtn {{
        background-color: {c["accent_soft"]};
        color: {c["accent"]};
        border: 1px solid {c["accent_soft_border"]};
        border-radius: 10px;
        padding: 7px 14px;
        font-weight: 600;
    }}

    QPushButton#accentSoftBtn:hover {{
        background-color: {c["accent"]};
        color: {c["accent_text"]};
        border-color: {c["accent"]};
    }}

    QPushButton#softDangerBtn {{
        background-color: {c["danger_bg"]};
        color: {c["danger_text"]};
        border: 1px solid {c["danger_border"]};
        border-radius: 10px;
        padding: 8px 14px;
        font-size: 13px;
        font-weight: 600;
    }}

    QPushButton#softDangerBtn:hover {{
        background-color: {c["danger_border"]};
        color: {c["danger_text"]};
    }}

    QPushButton#softDangerBtn:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
        border-color: transparent;
    }}

    QPushButton#accentSoftBtn:disabled {{
        background-color: {c["disabled_bg"]};
        color: {c["disabled_text"]};
        border-color: transparent;
    }}

    QPushButton#dangerBtn {{
        background-color: {c["danger_bg"]};
        color: {c["danger_text"]};
        border: 1px solid {c["danger_border"]};
        border-radius: 9px;
        padding: 7px 14px;
        font-weight: 600;
    }}

    QPushButton#dangerBtn:hover {{
        background-color: {c["danger_hover"]};
    }}

    QPushButton#compactBtn {{
        background-color: {c["secondary_bg"]};
        color: {c["secondary_text"]};
        border: 1px solid {c["border"]};
        border-radius: 8px;
        padding: 5px 10px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#compactBtn:hover {{
        background-color: {c["surface_hover"]};
        border-color: {c["border_strong"]};
    }}

    QPushButton#updateBtn {{
        background-color: {c["surface_alt"]};
        color: {c["text_secondary"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 6px 12px;
        font-size: 12px;
        font-weight: 600;
    }}

    QPushButton#updateBtn:hover {{
        background-color: {c["surface_hover"]};
        color: {c["text"]};
    }}

    QPushButton#updateBtn[updateAvailable="true"] {{
        background-color: {c["warning_bg"]};
        color: {c["warning_text"]};
        border: 1px solid {c["warning_border"]};
    }}

    QListWidget {{
        background-color: {c["input_bg"]};
        color: {c["text"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 4px;
        outline: none;
    }}

    QListWidget::item {{
        padding: 6px 8px;
        border-radius: 7px;
    }}

    QListWidget::item:hover {{
        background-color: {c["surface_hover"]};
    }}

    QListWidget::item:selected {{
        background-color: {c["list_selected"]};
        color: {c["list_selected_text"]};
    }}

    QListWidget#formatList {{
        background-color: {c["surface_alt"]};
        border: 1px solid {c["border"]};
        border-radius: 12px;
        padding: 0px;
        outline: none;
    }}

    QListWidget#historyList {{
        background-color: transparent;
        border: none;
        padding: 0px;
        outline: none;
    }}

    QListWidget#subtitleList {{
        background-color: {c["surface"]};
        border: 1px solid {c["border"]};
        border-radius: 10px;
        padding: 2px;
        outline: none;
    }}

    QListWidget#formatList::item, QListWidget#subtitleList::item {{
        background-color: transparent;
        border: none;
        border-bottom: 1px solid {c["border"]};
        border-radius: 0px;
        margin: 0px;
        padding: 0px;
    }}

    QListWidget#historyList::item {{
        background-color: transparent;
        border: none;
        border-bottom: 1px solid {c["border"]};
        border-radius: 0px;
        margin: 0px;
        padding: 0px;
    }}

    QListWidget#formatList::item:hover, QListWidget#subtitleList::item:hover, QListWidget#historyList::item:hover {{
        background-color: {c["surface_hover"]};
    }}

    QListWidget#formatList::item:selected, QListWidget#subtitleList::item:selected {{
        background-color: {c["accent_soft"]};
        border-bottom: 1px solid {c["border"]};
    }}

    QListWidget#historyList::item:selected {{
        background-color: {c["surface_alt"]};
    }}

    QLabel#formatRadio {{
        min-width: 14px;
        max-width: 14px;
        min-height: 14px;
        max-height: 14px;
        border-radius: 9px;
        border: 2px solid {c["text_muted"]};
        background-color: transparent;
    }}

    QLabel#formatRadio[selected="true"] {{
        border: 5px solid {c["accent"]};
        background-color: {c["surface"]};
    }}

    QLabel#subtitleCheck {{
        min-width: 16px;
        max-width: 16px;
        min-height: 16px;
        max-height: 16px;
        border-radius: 5px;
        border: 1.5px solid {c["text_muted"]};
        background-color: transparent;
        color: {c["accent_text"]};
        font-size: 10px;
        font-weight: 800;
    }}

    QLabel#subtitleCheck[selected="true"] {{
        border: 1.5px solid {c["accent"]};
        background-color: {c["accent"]};
        color: {c["accent_text"]};
    }}

    QLabel#formatTitle {{
        font-size: 14px;
        font-weight: 700;
        color: {c["text"]};
    }}

    QLabel#formatDetail {{
        font-size: 12px;
        color: {c["text_secondary"]};
    }}

    QLabel#formatBadge {{
        background-color: transparent;
        color: {c["text_secondary"]};
        border: none;
        padding: 0px 2px;
        font-size: 11.5px;
        font-weight: 600;
    }}

    QLabel#formatBadge[selected="true"] {{
        background-color: transparent;
        color: {c["accent"]};
    }}

    QLabel#formatSize {{
        font-size: 12.5px;
        font-weight: 500;
        color: {c["text_secondary"]};
    }}

    QProgressBar {{
        background-color: {c["progress_track"]};
        border: none;
        border-radius: 4px;
    }}

    QProgressBar::chunk {{
        background-color: {c["accent"]};
        border-radius: 4px;
    }}

    QFrame#statusBanner {{
        border-radius: 12px;
        border: 1px solid {c["info_border"]};
        background-color: {c["info_bg"]};
    }}

    QFrame#statusBanner[statusLevel="info"] {{
        border-color: {c["info_border"]};
        background-color: {c["info_bg"]};
    }}

    QFrame#statusBanner[statusLevel="success"] {{
        border-color: {c["success_border"]};
        background-color: {c["success_bg"]};
    }}

    QFrame#statusBanner[statusLevel="warning"] {{
        border-color: {c["warning_border"]};
        background-color: {c["warning_bg"]};
    }}

    QFrame#statusBanner[statusLevel="error"] {{
        border-color: {c["error_border"]};
        background-color: {c["error_bg"]};
    }}

    QLabel#statusText[statusLevel="info"] {{
        color: {c["info_text"]};
        font-weight: 600;
    }}

    QLabel#statusText[statusLevel="success"] {{
        color: {c["success_text"]};
        font-weight: 600;
    }}

    QLabel#statusText[statusLevel="warning"] {{
        color: {c["warning_text"]};
        font-weight: 600;
    }}

    QLabel#statusText[statusLevel="error"] {{
        color: {c["error_text"]};
        font-weight: 600;
    }}

    QScrollBar:vertical {{
        background: transparent;
        width: 6px;
        margin: 2px 0px;
    }}

    QScrollBar::handle:vertical {{
        background: {c["scrollbar"]};
        border-radius: 3px;
        min-height: 28px;
    }}

    QScrollBar::handle:vertical:hover {{
        background: {c["scrollbar_hover"]};
    }}

    QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical,
    QScrollBar::add-page:vertical, QScrollBar::sub-page:vertical {{
        background: none;
        height: 0px;
    }}

    QDialog, QMessageBox, QProgressDialog {{
        background-color: {c["surface"]};
        color: {c["text"]};
    }}
    """
    return _scale_qss_metrics(qss, scale)


# --------------------------------------------------------------------------
# Terminal (Rich) palettes
# --------------------------------------------------------------------------

TERMINAL_PALETTES = {
    "dark": {
        "brand": "bold bright_red",
        "heading": "bold bright_white",
        "accent": "bright_cyan",
        "accent.bold": "bold bright_cyan",
        "muted": "grey66",
        "border": "grey42",
        "card.border": "cyan",
        "menu.border": "bright_black",
        "success": "bold bright_green",
        "warning": "bold gold1",
        "error": "bold bright_red",
        "info": "bright_cyan",
        "badge": "bold black on bright_cyan",
        "pill.ok": "bold green",
        "pill.warn": "bold gold1",
        "prompt": "bold bright_white",
        "progress.bar": "bright_red",
        "progress.complete": "bright_green",
    },
    "light": {
        "brand": "bold red3",
        "heading": "bold grey15",
        "accent": "blue3",
        "accent.bold": "bold blue3",
        "muted": "grey42",
        "border": "grey66",
        "card.border": "steel_blue",
        "menu.border": "grey58",
        "success": "bold dark_green",
        "warning": "bold dark_orange3",
        "error": "bold red3",
        "info": "blue3",
        "badge": "bold white on blue3",
        "pill.ok": "bold dark_green",
        "pill.warn": "bold dark_orange3",
        "prompt": "bold grey15",
        "progress.bar": "red3",
        "progress.complete": "dark_green",
    },
}
