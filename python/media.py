"""Media helper called by the Java bot. Prints exactly one JSON object to stdout.
   media.py info <link or search words>
   media.py download <url> <folder>
"""
import html
import json
import os
import re
import sys
import time
import urllib.request
from urllib.parse import urlparse

import yt_dlp

MAX_SECONDS = 3 * 60 * 60
# Set by the Java side from the free disk space.
MAX_BYTES = int(os.environ.get("BOT_MAX_BYTES", 300 * 1024 * 1024))
ALLOWED = ("youtube.com", "youtu.be", "tiktok.com", "spotify.com")


class StderrLogger:
    def debug(self, msg): pass
    def warning(self, msg): print(msg, file=sys.stderr)
    def error(self, msg): print(msg, file=sys.stderr)


BASE = {"quiet": True, "no_warnings": True, "noprogress": True,
        "noplaylist": True, "logger": StderrLogger(),
        "js_runtimes": {"deno": {}, "node": {}}}  # Deno first, Node if Deno is missing


def host_of(url):
    host = (urlparse(url).hostname or "").lower()
    return next((d for d in ALLOWED if host == d or host.endswith("." + d)), None)


# A YouTube client that needs no JavaScript challenge, so lookups and downloads start sooner.
NO_JS = {"youtube": {"player_client": ["visionos"], "player_skip": ["js"]}}


def extract(url, opts, download=False):
    """Tries the fast way first on YouTube, then yt-dlp's normal way if that fails."""
    if host_of(url) in ("youtube.com", "youtu.be"):
        try:
            with yt_dlp.YoutubeDL({**opts, "extractor_args": NO_JS}) as ydl:
                data = ydl.extract_info(url, download=download)
            if not download or data.get("requested_downloads"):
                return data
        except Exception as e:
            print(f"Fast path failed, solving the JS challenge instead: {e}", file=sys.stderr)
    with yt_dlp.YoutubeDL(opts) as ydl:
        return ydl.extract_info(url, download=download)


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

    flat = {**BASE, "extract_flat": "in_playlist"}
    data = extract(target, flat)
    if "entries" in data:
        if not target.startswith("ytsearch"):
            raise ValueError("Playlists aren't supported.")
        entries = list(data["entries"])
        if not entries:
            raise ValueError("No results.")
        data = extract(entries[0]["url"], BASE)

    duration = data.get("duration")
    if data.get("is_live") or not duration:
        raise ValueError("Live streams and items with unknown length aren't supported.")
    if duration > MAX_SECONDS:
        raise ValueError("That's longer than the 3 hour limit.")
    return {"title": data.get("title") or "Unknown", "duration": int(duration),
            "url": data.get("webpage_url") or target, "thumbnail": data.get("thumbnail") or ""}


def download(url, folder):
    if not host_of(url):
        raise ValueError("Unsupported link.")
    opts = {**BASE, "format": "bestaudio/best", "outtmpl": f"{folder}/audio.%(ext)s",
            "max_filesize": MAX_BYTES,
            "match_filter": yt_dlp.utils.match_filter_func(f"!is_live & duration <= {MAX_SECONDS}")}
    if MAX_BYTES <= 0:
        raise ValueError("The disk is almost full.")
    def progress(d):
        total = d.get("total_bytes") or d.get("total_bytes_estimate")
        if d["status"] == "downloading" and total:
            with open(f"{folder}/progress.txt", "w") as f:  # read by the Java side
                f.write(str(min(99, int(d.get("downloaded_bytes", 0) * 100 / total))))

    opts["progress_hooks"] = [progress]
    started = time.monotonic()
    data = extract(url, {**opts, "overwrites": True, "continuedl": False}, download=True)
    print(f"Downloaded in {time.monotonic() - started:.1f} s", file=sys.stderr)
    files = data.get("requested_downloads") or []
    if not files:
        raise ValueError(f"Download was refused (over {MAX_BYTES // 1048576} MB or 3 hours).")
    return {"path": files[0]["filepath"]}


def translate(path, target):
    from deep_translator import GoogleTranslator
    with open(path, encoding="utf-8") as f:
        text = f.read()[:4900]
    return {"text": GoogleTranslator(source="auto", target=target).translate(text) or text}


def system():
    """OS and hardware details for /botstats. Anything unreadable stays "Unknown"."""
    import ctypes
    import platform
    import subprocess
    from importlib.metadata import version

    def attempt(read):
        try:
            return str(read()).strip() or "Unknown"
        except Exception:
            return "Unknown"

    def command(*args):
        return subprocess.run(args, capture_output=True, text=True, timeout=20, check=True).stdout

    def registry(key, name):
        import winreg
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, key) as handle:
            return winreg.QueryValueEx(handle, name)[0]

    if platform.system() == "Windows":
        def windows_name():
            name = registry(r"SOFTWARE\Microsoft\Windows NT\CurrentVersion", "ProductName")
            build = int(platform.version().split(".")[-1])
            if build >= 22000:  # Windows 11 still calls itself 10 in the registry
                name = name.replace("Windows 10", "Windows 11")
            return f"{name} (build {build})"

        def uptime():
            tick = ctypes.windll.kernel32.GetTickCount64
            tick.restype = ctypes.c_uint64
            return tick() // 1000

        os_name = attempt(windows_name)
        cpu = attempt(lambda: registry(r"HARDWARE\DESCRIPTION\System\CentralProcessor\0", "ProcessorNameString"))
        gpu = attempt(lambda: ", ".join(command("powershell", "-NoProfile", "-Command",
                      "(Get-CimInstance Win32_VideoController).Name").split("\n")).strip(", "))
    else:
        def linux_cpu():
            with open("/proc/cpuinfo") as f:
                return next(line.split(":", 1)[1] for line in f if line.startswith("model name"))

        def uptime():
            with open("/proc/uptime") as f:
                return int(float(f.read().split()[0]))

        os_name = attempt(lambda: platform.freedesktop_os_release()["PRETTY_NAME"])
        cpu = attempt(linux_cpu) if platform.system() == "Linux" else attempt(platform.processor)
        gpu = attempt(lambda: next(line.split(": ", 1)[1] for line in command("lspci").splitlines()
                                   if "VGA" in line or "3D" in line))
    try:
        seconds = uptime()
    except Exception:
        seconds = -1
    return {"os": os_name, "arch": platform.machine(), "cpu": cpu, "gpu": gpu, "uptime": seconds,
            "python": platform.python_version(), "ytdlp": attempt(lambda: version("yt-dlp")),
            "ffmpeg": attempt(lambda: command("ffmpeg", "-version").split()[2].split("-")[0])}


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    try:
        mode, args = sys.argv[1], sys.argv[2:]
        result = {"info": info, "download": download, "translate": translate, "system": system}[mode](*args)
        print(json.dumps({"ok": True, **result}))
    except Exception as e:
        print(json.dumps({"ok": False, "error": str(e)[:300]}))
