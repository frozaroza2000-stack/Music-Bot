"""Media helper called by the Java bot. Prints exactly one JSON object to stdout.
   media.py info <link or search words>
   media.py download <url> <folder>
"""
import html
import json
import re
import sys
import urllib.request
from urllib.parse import urlparse

import yt_dlp

MAX_SECONDS = 30 * 60
MAX_BYTES = 200 * 1024 * 1024
ALLOWED = ("youtube.com", "youtu.be", "tiktok.com", "spotify.com")


class StderrLogger:
    def debug(self, msg): pass
    def warning(self, msg): print(msg, file=sys.stderr)
    def error(self, msg): print(msg, file=sys.stderr)


BASE = {"quiet": True, "no_warnings": True, "noprogress": True,
        "noplaylist": True, "logger": StderrLogger()}


def host_of(url):
    host = (urlparse(url).hostname or "").lower()
    return next((d for d in ALLOWED if host == d or host.endswith("." + d)), None)


def spotify_search_terms(url):
    """Spotify audio is DRM protected, so read the title/artist and find it on YouTube."""
    if "/track/" not in url:
        raise ValueError("Only Spotify track links are supported (no albums or playlists).")
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (compatible; MusicBot/1.0)"})
    page = urllib.request.urlopen(req, timeout=20).read().decode("utf-8", "replace")

    def meta(name):
        m = re.search(rf'<meta property="og:{name}" content="([^"]*)"', page)
        return html.unescape(m.group(1)) if m else ""

    title = meta("title")
    artist = meta("description").split("·")[0].strip()
    if not title:
        raise ValueError("Couldn't read that Spotify track.")
    return f"{artist} {title}".strip()


def info(query):
    query = query.strip()
    if query.lower().startswith(("http://", "https://")):
        site = host_of(query)
        if not site:
            raise ValueError("Only YouTube, TikTok and Spotify links are supported.")
        target = f"ytsearch1:{spotify_search_terms(query)}" if site == "spotify.com" else query
    else:
        target = f"ytsearch1:{query}"

    with yt_dlp.YoutubeDL({**BASE, "extract_flat": "in_playlist"}) as ydl:
        data = ydl.extract_info(target, download=False)
        if "entries" in data:
            if not target.startswith("ytsearch"):
                raise ValueError("Playlists aren't supported.")
            entries = list(data["entries"])
            if not entries:
                raise ValueError("No results.")
            data = ydl.extract_info(entries[0]["url"], download=False)

    duration = data.get("duration")
    if data.get("is_live") or not duration:
        raise ValueError("Live streams and items with unknown length aren't supported.")
    if duration > MAX_SECONDS:
        raise ValueError("That's longer than the 30:00 limit.")
    return {"title": data.get("title") or "Unknown", "duration": int(duration),
            "url": data.get("webpage_url") or target, "thumbnail": data.get("thumbnail") or ""}


def download(url, folder):
    if not host_of(url):
        raise ValueError("Unsupported link.")
    opts = {**BASE, "format": "bestaudio/best", "outtmpl": f"{folder}/audio.%(ext)s",
            "max_filesize": MAX_BYTES,
            "match_filter": yt_dlp.utils.match_filter_func(f"!is_live & duration <= {MAX_SECONDS}")}
    with yt_dlp.YoutubeDL(opts) as ydl:
        data = ydl.extract_info(url, download=True)
    files = data.get("requested_downloads") or []
    if not files:
        raise ValueError("Download was refused (too large or too long).")
    return {"path": files[0]["filepath"]}


def translate(path, target):
    from deep_translator import GoogleTranslator
    with open(path, encoding="utf-8") as f:
        text = f.read()[:4900]
    return {"text": GoogleTranslator(source="auto", target=target).translate(text) or text}


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    try:
        mode, args = sys.argv[1], sys.argv[2:]
        result = {"info": info, "download": download, "translate": translate}[mode](*args)
        print(json.dumps({"ok": True, **result}))
    except Exception as e:
        print(json.dumps({"ok": False, "error": str(e)[:300]}))
