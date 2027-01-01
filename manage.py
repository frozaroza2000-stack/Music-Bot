"""Control panel for the bot. Run `python manage.py`. (`update` and `deps` run without a window.)"""
import os
import queue
import re
import shutil
import subprocess
import sys
import threading
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT / "tools"
JAR = ROOT / "target" / "musicbot.jar"
AUTOLOG = ROOT / "autorun.log"
WINDOWS = os.name == "nt"
NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)
VENV_PY = ROOT / ".venv" / ("Scripts/python.exe" if WINDOWS else "bin/python")

log = lambda text: print(text, flush=True)  # the window replaces this


def console_python():
    return sys.executable.replace("pythonw.exe", "python.exe")


def environment():
    env = dict(os.environ)
    extra = [TOOLS / "jdk" / "bin", TOOLS / "maven" / "bin", TOOLS / "ffmpeg" / "bin", TOOLS / "deno"]
    env["PATH"] = os.pathsep.join([str(p) for p in extra if p.exists()] + [env["PATH"]])
    env["PYTHON"] = str(VENV_PY)
    env["PYTHONIOENCODING"] = "utf-8"
    env["NO_COLOR"] = "1"  # keeps colour codes out of the log box
    if (TOOLS / "jdk").exists():
        env["JAVA_HOME"] = str(TOOLS / "jdk")
    return env


def which(name):
    return shutil.which(name, path=environment()["PATH"])


def popen(args, env=None):
    return subprocess.Popen(args, cwd=ROOT, env=env or environment(), stdin=subprocess.DEVNULL,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                            encoding="utf-8", errors="replace", creationflags=NO_WINDOW)


def run(*args, env=None, ok=(0,)):
    process = popen([str(a) for a in args], env)
    for line in process.stdout:
        log(line.rstrip())
    if process.wait() not in ok:
        raise RuntimeError(f"{Path(str(args[0])).name} failed (exit {process.returncode})")


def fetch(url, name):
    """Downloads a zip into tools/<name>."""
    log(f"Downloading {name}...")
    TOOLS.mkdir(exist_ok=True)
    archive, temp, target = TOOLS / f"{name}.zip", TOOLS / f"{name}_tmp", TOOLS / name
    request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(request, timeout=60) as response, archive.open("wb") as out:
        shutil.copyfileobj(response, out)
    shutil.rmtree(temp, ignore_errors=True)
    with zipfile.ZipFile(archive) as z:
        z.extractall(temp)
    items = list(temp.iterdir())
    if target.exists():
        shutil.rmtree(target)
    shutil.move(str(items[0] if len(items) == 1 and items[0].is_dir() else temp), str(target))
    shutil.rmtree(temp, ignore_errors=True)
    archive.unlink()


FFMPEG_URL = "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip"


def java_version():
    javac = which("javac")
    if not javac:
        return 0
    result = subprocess.run([javac, "-version"], capture_output=True, text=True, creationflags=NO_WINDOW)
    found = re.search(r"javac (\d+)", result.stdout + result.stderr)
    return int(found.group(1)) if found else 0


def install_tools():
    if not WINDOWS:
        return
    if not (TOOLS / "jdk").exists() and java_version() < 25:
        fetch("https://api.adoptium.net/v3/binary/latest/25/ga/windows/x64/jdk/hotspot/normal/eclipse", "jdk")
    if not which("mvn"):
        fetch("https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.zip", "maven")
    if not (which("ffmpeg") and which("ffprobe")):
        fetch(FFMPEG_URL, "ffmpeg")
    if not which("deno"):
        fetch("https://github.com/denoland/deno/releases/latest/download/deno-x86_64-pc-windows-msvc.zip", "deno")
    system = Path(os.environ["SystemRoot"]) / "System32"
    if not ((system / "msvcp140.dll").exists() and (system / "vcruntime140_1.dll").exists()):
        log("Installing the Visual C++ runtime (needs administrator)")
        TOOLS.mkdir(exist_ok=True)
        installer = TOOLS / "vc_redist.exe"
        urllib.request.urlretrieve("https://aka.ms/vs/17/release/vc_redist.x64.exe", installer)
        run(installer, "/install", "/quiet", "/norestart", ok=(0, 1638, 3010))


def pip_install():
    if not VENV_PY.exists():
        run(console_python(), "-m", "venv", ".venv")
    run(VENV_PY, "-m", "pip", "install", "--upgrade", "pip")
    run(VENV_PY, "-m", "pip", "install", "--upgrade", "-r", "python/requirements.txt")


def maven_command():
    """Starts Maven with Java directly, because mvn.cmd can fail while parsing Windows paths or variables."""
    mvn = which("mvn")
    if not mvn:
        raise RuntimeError("Maven not found. Press Setup.")
    home = Path(mvn).resolve().parent.parent
    jars = list((home / "boot").glob("plexus-classworlds-*.jar"))
    javac = which("javac")
    if not jars or not javac:
        return [mvn]
    java = Path(javac).with_name("java.exe" if WINDOWS else "java")
    return [java, "-classpath", jars[0], f"-Dclassworlds.conf={home / 'bin' / 'm2.conf'}",
            f"-Dmaven.home={home}", f"-Dmaven.multiModuleProjectDirectory={ROOT}",
            "org.codehaus.plexus.classworlds.launcher.Launcher"]


def build():
    """Builds the jar, putting the previous one back if the build fails."""
    maven = maven_command()
    TOOLS.mkdir(exist_ok=True)
    backup = TOOLS / "musicbot.bak"
    if JAR.exists():
        shutil.copy2(JAR, backup)
    try:
        run(*maven, "-B", "clean", "package")
    except Exception:
        if backup.exists():
            JAR.parent.mkdir(exist_ok=True)
            shutil.copy2(backup, JAR)
            log("Build failed, the previous bot was restored.")
        raise


def setup():
    install_tools()
    pip_install()
    build()
    if not (ROOT / ".env").exists():
        shutil.copy(ROOT / ".env.example", ROOT / ".env")


def deps():
    pip_install()
    try:
        if (TOOLS / "deno" / "deno.exe").exists():
            run(TOOLS / "deno" / "deno.exe", "upgrade")
        if (TOOLS / "ffmpeg").exists():
            fetch(FFMPEG_URL, "ffmpeg")
    except Exception as e:
        log(f"Tool update skipped: {e}")
    build()


def update():
    run("git", "pull", "--ff-only")
    run(console_python(), "manage.py", "deps")  # a fresh process runs the pulled version


def save_token(token):
    env_file = ROOT / ".env"
    source = env_file if env_file.exists() else ROOT / ".env.example"
    lines = [l for l in source.read_text(encoding="utf-8-sig").splitlines()
             if not l.startswith("DISCORD_TOKEN=")]
    env_file.write_text("\n".join([f"DISCORD_TOKEN={token}", *lines]) + "\n", encoding="utf-8")


def gui():
    global log
    import tkinter as tk
    from tkinter import messagebox, simpledialog
    from tkinter.scrolledtext import ScrolledText

    window = tk.Tk()
    window.title("Discord Music Bot")
    window.geometry("900x560")
    lines = queue.Queue()
    log = lines.put
    bot, busy, buttons = [None], [False], {}
    restart_wanted = [False]

    def running():
        return bot[0] is not None and bot[0].poll() is None

    def start():
        if running():
            return log("The bot is already running.")
        java = which("java")
        if not java or not JAR.exists():
            return log("Not built yet. Press Setup.")
        bot[0] = popen([java, "--enable-native-access=ALL-UNNAMED", "-jar", str(JAR)])

        def read(process):
            for line in process.stdout:
                log(line.rstrip())
            code = process.wait()
            log(f"Bot stopped (exit {code}).")
            if code == 75:  # the bot's scheduled restart
                restart_wanted[0] = True

        threading.Thread(target=read, args=(bot[0],), daemon=True).start()

    def stop():
        if running():
            bot[0].terminate()
            try:
                bot[0].wait(15)
            except subprocess.TimeoutExpired:
                bot[0].kill()

    def task(name, job, stops_bot=False):
        if busy[0]:
            return log("Please wait for the current task.")
        if stops_bot:
            stop()
        busy[0] = True
        log(f"--- {name} ---")

        def work():
            try:
                job()
                log(f"--- {name} finished ---")
            except Exception as e:
                log(f"--- {name} FAILED: {e} ---")
            finally:
                busy[0] = False

        threading.Thread(target=work, daemon=True).start()

    def token():
        value = simpledialog.askstring("Set token", "Paste your bot token:", show="*", parent=window)
        if value and value.strip():
            save_token(value.strip())
            log("Token saved to .env")

    def auto_on():
        password = simpledialog.askstring("Auto-start", "Windows password (leave empty if none):",
                                          show="*", parent=window)
        if password is None:
            return
        stop()  # the task starts its own copy
        env = dict(environment(), BOT_PW=password)
        task("Install auto-start", lambda: run(console_python(), "autorun.py", "--install", env=env))

    def auto_off():
        if messagebox.askyesno("Auto-start", "Stop and remove auto-start?", parent=window):
            def remove():
                run("schtasks", "/end", "/tn", "DiscordMusicBot", ok=(0, 1))
                run("schtasks", "/delete", "/tn", "DiscordMusicBot", "/f")
                log("If java.exe is still running, end it in Task Manager.")
            task("Remove auto-start", remove)

    def shortcut():
        script = ("$s=(New-Object -ComObject WScript.Shell).CreateShortcut("
                  "[Environment]::GetFolderPath('Desktop')+'\\Discord Music Bot.lnk');"
                  "$s.TargetPath=$env:APP_PY; $s.Arguments='manage.py'; $s.WorkingDirectory=$env:APP_DIR; $s.Save()")
        env = dict(os.environ, APP_PY=console_python().replace("python.exe", "pythonw.exe"), APP_DIR=str(ROOT))
        task("Desktop shortcut", lambda: run("powershell", "-NoProfile", "-Command", script, env=env))

    bar = tk.Frame(window)
    bar.pack(fill="x", padx=8, pady=8)
    actions = [("▶ Start", start), ("■ Stop", stop),
               ("Setup", lambda: task("Setup", setup, True)), ("Update", lambda: task("Update", update, True)),
               ("Set token", token), ("Auto-start on", auto_on), ("Auto-start off", auto_off),
               ("Shortcut", shortcut), ("Clear log", lambda: box.delete("1.0", "end"))]
    for text, command in actions:
        buttons[text] = tk.Button(bar, text=text, command=command)
        buttons[text].pack(side="left", padx=2)
    status = tk.Label(window, anchor="w")
    status.pack(fill="x", padx=10)
    box = ScrolledText(window, bg="#111318", fg="#d8dee9", font=("Consolas", 10), wrap="word")
    box.pack(fill="both", expand=True, padx=8, pady=8)

    offset = [AUTOLOG.stat().st_size if AUTOLOG.exists() else 0]

    def refresh():
        if restart_wanted[0]:
            restart_wanted[0] = False
            start()
        if AUTOLOG.exists():  # also show what the background auto-run is doing
            size = AUTOLOG.stat().st_size
            if size < offset[0]:
                offset[0] = 0
            if size > offset[0]:
                with AUTOLOG.open("rb") as f:
                    f.seek(offset[0])
                    for line in f.read().decode("utf-8", "replace").splitlines():
                        log("[auto] " + line)
                    offset[0] = f.tell()
        follow = box.yview()[1] > 0.99  # don't jump while the user is scrolled up
        for _ in range(500):
            if lines.empty():
                break
            box.insert("end", lines.get() + "\n")
        extra = int(box.index("end-1c").split(".")[0]) - 3000
        if extra > 0:
            box.delete("1.0", f"{extra + 1}.0")
        if follow:
            box.see("end")
        status.config(text=("Bot: running" if running() else "Bot: stopped") + ("  •  working..." if busy[0] else ""))
        window.after(200, refresh)

    def close():
        if (running() or busy[0]) and not messagebox.askyesno("Quit", "Stop the bot and quit?", parent=window):
            return
        stop()
        window.destroy()

    window.protocol("WM_DELETE_WINDOW", close)
    refresh()
    window.mainloop()


if __name__ == "__main__":
    command = sys.argv[1] if len(sys.argv) > 1 else ""
    if command in ("update", "deps"):
        try:
            update() if command == "update" else deps()
        except Exception as e:
            log(f"FAILED: {e}")
            sys.exit(1)
    else:
        gui()
