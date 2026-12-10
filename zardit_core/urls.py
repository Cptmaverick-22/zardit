"""URL validation, platform detection, and local-network SSRF protection."""

from __future__ import annotations

import hashlib
import ipaddress
import re
import socket
import urllib.error
import urllib.request
from urllib.parse import parse_qs, parse_qsl, urlencode, urlparse, urlunparse

SUPPORTED_PLATFORMS = (
    ("YouTube", ("youtube.com", "youtu.be")),
    ("Instagram", ("instagram.com", "instagr.am")),
    ("Facebook", ("facebook.com", "fb.watch", "fb.com")),
    ("X / Twitter", ("twitter.com", "x.com", "t.co")),
    ("Threads", ("threads.net", "threads.com")),
)

_REDDIT_DOMAINS = ("reddit.com", "redd.it", "v.redd.it")

_URL_IN_TEXT = re.compile(r"https?://[^\s<>\"']+")
_CGNAT_NET = ipaddress.ip_network("100.64.0.0/10")
_BLOCKED_HOST_SUFFIXES = (".localhost", ".localdomain", ".local", ".internal", ".home", ".lan")

CROPPED_URL_RE = re.compile(
    r"(?:/[sp]\d+x\d+/|/c\d+\.\d+\.\d+\.\d+|dst-jpg_e\d+_[sp]|sqp=)",
    re.IGNORECASE,
)


def is_cropped_thumb_url(url):
    return bool(url and CROPPED_URL_RE.search(url))


def host_matches(hostname, domain):
    return hostname == domain or hostname.endswith(f".{domain}")


def is_unsupported_reddit_url(url):
    """True when URL points to Reddit (removed due to Reddit login/anti-bot blocking)."""

    try:
        hostname = (urlparse(str(url or "").strip()).hostname or "").lower()
    except ValueError:
        return False

    return any(host_matches(hostname, domain) for domain in _REDDIT_DOMAINS)


def detect_platform(url):
    """Return a readable platform name for a media URL."""

    try:
        hostname = (urlparse(url).hostname or "").lower()
    except ValueError:
        return "Web"

    for name, domains in SUPPORTED_PLATFORMS:
        if any(host_matches(hostname, d) for d in domains):
            return name

    return "Web"


def _is_public_ip_address(addr):
    """True when ipaddress object is a globally routable IP (not private/loopback/CGNAT)."""

    if not addr.is_global:
        return False
    if addr.version == 4 and addr in _CGNAT_NET:
        return False
    return True


def is_public_hostname(hostname):
    """True when hostname is a syntactically public host (not localhost or private IP)."""

    host = (hostname or "").strip().lower().rstrip(".")
    if (
        not host
        or host == "localhost"
        or any(host.endswith(suffix) for suffix in _BLOCKED_HOST_SUFFIXES)
    ):
        return False

    try:
        addr = ipaddress.ip_address(host)
    except ValueError:
        # Domain name: require at least one dot and no empty labels or leading/trailing dots.
        if "." not in host or host.startswith(".") or ".." in host:
            return False
        return True

    return _is_public_ip_address(addr)


def has_private_dns_resolution(hostname):
    """True when hostname resolves via DNS to any private, loopback, link-local, or CGNAT IP.

    Returns False on DNS lookup errors (e.g. offline environments or unresolvable test domains)
    so syntactic checks still work without network access.
    """

    host = (hostname or "").strip().lower().rstrip(".")
    if not host:
        return True

    try:
        addr = ipaddress.ip_address(host)
        return not _is_public_ip_address(addr)
    except ValueError:
        pass

    try:
        infos = socket.getaddrinfo(host, None)
    except OSError:
        return False

    for info in infos:
        sockaddr = info[4] if len(info) >= 5 else ()
        if not sockaddr:
            continue
        ip_str = str(sockaddr[0]).split("%", 1)[0]
        try:
            if not _is_public_ip_address(ipaddress.ip_address(ip_str)):
                return True
        except ValueError:
            return True
    return False


def validate_url(url, check_dns=False):
    """Validate a public HTTP/HTTPS media URL (blocking credentials and local IPs)."""

    if not isinstance(url, str) or any(ch.isspace() for ch in url.strip()):
        return False

    try:
        parsed = urlparse(url.strip())
        if parsed.scheme not in ("http", "https"):
            return False
        if parsed.username is not None or parsed.password is not None:
            return False
        if not is_public_hostname(parsed.hostname):
            return False
        if check_dns and has_private_dns_resolution(parsed.hostname):
            return False
        return True
    except (ValueError, AttributeError):
        return False


def validate_youtube_url(url):
    """Validate supported YouTube URLs."""

    if not validate_url(url):
        return False

    try:
        hostname = (urlparse(url).hostname or "").lower()
        return (
            hostname == "youtu.be"
            or hostname == "youtube.com"
            or hostname.endswith(".youtube.com")
        )
    except (ValueError, AttributeError):
        return False


def extract_media_url(text):
    """Extract the first valid media URL from clipboard or pasted text."""

    if not isinstance(text, str):
        return None

    stripped = text.strip()
    if not stripped:
        return None

    if validate_url(stripped):
        return stripped

    for match in _URL_IN_TEXT.finditer(stripped):
        candidate = match.group(0).rstrip(".,);]>'\"")
        if validate_url(candidate):
            return candidate

    return None


class _SafeRedirectHandler(urllib.request.HTTPRedirectHandler):
    """Validate every HTTP redirect target before following it."""

    def __init__(self, check_dns=True, require_https=False):
        self._check_dns = check_dns
        self._require_https = require_https

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not validate_url(newurl, check_dns=self._check_dns):
            raise urllib.error.URLError("Refused unsafe redirect URL.")
        if self._require_https and urlparse(newurl).scheme != "https":
            raise urllib.error.URLError("Refused non-HTTPS redirect URL.")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def safe_urlopen(
    req_or_url,
    timeout=10,
    check_dns=True,
    require_https=False,
    handlers=(),
    urlopen=None,
):
    """Open a public HTTP/HTTPS URL, validating initial, hop, and final targets."""

    target = req_or_url.full_url if hasattr(req_or_url, "full_url") else str(req_or_url)
    if not validate_url(target, check_dns=check_dns):
        raise urllib.error.URLError("Refused unsafe URL.")
    if require_https and urlparse(target).scheme != "https":
        raise urllib.error.URLError("Refused non-HTTPS URL.")

    if urlopen is not None:
        resp = urlopen(req_or_url, timeout=timeout)
    else:
        opener = urllib.request.build_opener(
            *handlers,
            _SafeRedirectHandler(check_dns=check_dns, require_https=require_https),
        )
        resp = opener.open(req_or_url, timeout=timeout)

    try:
        final_url = resp.geturl() or target
        if not validate_url(final_url, check_dns=check_dns):
            raise urllib.error.URLError("Refused unsafe redirected URL.")
        if require_https and urlparse(final_url).scheme != "https":
            raise urllib.error.URLError("Refused non-HTTPS redirected URL.")
    except Exception:
        resp.close()
        raise
    return resp


def list_id(url):
    """The playlist ID in a link's query string, or None."""

    try:
        values = parse_qs(urlparse(url).query).get("list")
    except ValueError:
        return None

    return values[0] if values else None


def is_mix_list(lid):
    """True for YouTube's personalised Mix lists (list=RD...)."""

    return bool(lid) and lid.startswith("RD") and not lid.startswith("RDCLAK")


def has_playlist_and_video(url):
    """True if a link points at a video that is inside a real playlist."""

    if not validate_youtube_url(url):
        return False

    lid = list_id(url)
    if not lid or is_mix_list(lid):
        return False

    parsed = urlparse(url)
    hostname = (parsed.hostname or "").lower()
    if hostname == "youtu.be":
        return bool(parsed.path.strip("/"))

    return (
        "v" in parse_qs(parsed.query)
        or parsed.path.startswith(("/shorts/", "/live/"))
    )


_SELECTION_TRACKING_PARAMS = frozenset({
    "si", "pp", "feature", "igsh", "ig_rid", "xmt", "slof", "fbclid",
})
_KNOWN_SELECTION_HOSTS = (
    "youtube.com", "youtu.be",
    "instagram.com", "instagr.am",
    "facebook.com", "fb.watch", "fb.com",
    "twitter.com", "x.com",
    "threads.net", "threads.com",
)


def _normalize_selection_host(hostname):
    host = (hostname or "").strip().lower().rstrip(".")
    for prefix in ("www.", "m.", "mobile."):
        if host.startswith(prefix):
            remainder = host[len(prefix):]
            if any(host_matches(remainder, domain) for domain in _KNOWN_SELECTION_HOSTS):
                host = remainder
                break
    if host == "threads.net":
        host = "threads.com"
    elif host == "twitter.com":
        host = "x.com"
    return host


def canonical_selection_url(url, is_playlist=False):
    """Normalize a media/playlist URL for stable cross-session selection keys."""

    raw = str(url or "").strip()
    if not raw or not validate_url(raw):
        return ""

    try:
        parsed = urlparse(raw)
    except ValueError:
        return ""

    host = _normalize_selection_host(parsed.hostname)
    if not host:
        return ""

    if is_playlist and validate_youtube_url(raw):
        lid = list_id(raw)
        if lid and not is_mix_list(lid):
            return f"https://youtube.com/playlist?list={lid}"

    scheme = parsed.scheme.lower()
    if scheme == "http" and any(host_matches(host, d) for d in _KNOWN_SELECTION_HOSTS):
        scheme = "https"

    netloc = f"{host}:{parsed.port}" if parsed.port else host
    path = parsed.path.rstrip("/") if parsed.path not in ("", "/") else ""

    kept_params = []
    for k, v in parse_qsl(parsed.query, keep_blank_values=True):
        kl = k.lower()
        if kl in _SELECTION_TRACKING_PARAMS or kl.startswith("utm_"):
            continue
        kept_params.append((k, v))
    kept_params.sort(key=lambda pair: (pair[0], pair[1]))
    query = urlencode(kept_params, doseq=True)

    return urlunparse((scheme, netloc, path, "", query, ""))


def selection_url_key(url, is_playlist=False):
    """Privacy-preserving SHA-256 prefix key for per-URL selection persistence."""

    canonical = canonical_selection_url(url, is_playlist=is_playlist)
    if not canonical:
        return ""
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()[:32]


def detect_known_platform_url(text):
    """Return (url, platform) if text holds a supported public platform URL, else None."""

    url = extract_media_url(text)
    if not url:
        return None
    platform = detect_platform(url)
    if platform == "Web":
        return None
    return url, platform
