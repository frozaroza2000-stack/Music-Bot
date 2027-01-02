"""Keeps the bot running and updates it when the Git remote has new commits.

    python autorun.py            run now
    python autorun.py --install  start at boot, or at sign-in if no password (run as administrator)
"""
import hashlib
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT / "tools"
JAR = ROOT / "target" / "musicbot.jar"
LOG = ROOT / "autorun.log"
CHECK_SECONDS = 30


def log(message):
    with LOG.open("a", encoding="utf-8") as f:
        f.write(f"{time.strftime('%Y-%m-%d %H:%M:%S')} {message}\n")


def environment():
    env = dict(os.environ)
    extra = [TOOLS / "jdk" / "bin", TOOLS / "maven" / "bin", TOOLS / "ffmpeg" / "bin", TOOLS / "deno", TOOLS / "node"]
    env["PATH"] = os.pathsep.join([str(p) for p in extra if p.exists()] + [env["PATH"]])
    env["PYTHON"] = str(ROOT / ".venv" / "Scripts" / "python.exe")
    env["NOPAUSE"] = "1"
    return env


def git(*args):
    result = subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, timeout=120)
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip())
    return result.stdout.strip()


def new_commit():
    """Returns the remote commit hash if it has commits we don't, else None."""
    try:
        git("fetch", "--quiet")
        if int(git("rev-list", "--count", "HEAD..@{u}")) > 0:
            return git("rev-parse", "@{u}")
    except Exception as e:
        log(f"Git check failed: {e}")
    return None


def start_bot():
    env = environment()
    java = shutil.which("java", path=env["PATH"])
    if not java or not JAR.exists():
        log("Java or musicbot.jar is missing. Run Setup in manage.py.")
        return None
    log("Starting bot")
    with LOG.open("a") as out:
        return subprocess.Popen([java, "--enable-native-access=ALL-UNNAMED", "-jar", str(JAR)],
                                cwd=ROOT, env=env, stdout=out, stderr=subprocess.STDOUT)


def stop_bot(bot):
    if bot and bot.poll() is None:
        bot.terminate()
        try:
            bot.wait(30)
        except subprocess.TimeoutExpired:
            bot.kill()
            bot.wait()


def kill_all_bots():
    """taskkill every copy, including ones started from manage.py."""
    import manage
    manage.log = log
    try:
        manage.kill_matching("java", "musicbot.jar")
    except Exception as e:
        log(f"Could not kill the bot: {e}")


def update():
    log("New commits found, stopping the bot and updating")
    kill_all_bots()
    with LOG.open("a") as out:
        code = subprocess.call([sys.executable.replace("pythonw.exe", "python.exe"), "manage.py", "update"], cwd=ROOT, env=environment(),
                               stdin=subprocess.DEVNULL, stdout=out, stderr=subprocess.STDOUT)
    log("Update finished" if code == 0 else f"Update failed (exit {code})")


def own_hash():
    data = Path(__file__).read_bytes() + (ROOT / "manage.py").read_bytes()
    return hashlib.sha256(data).hexdigest()


def run():
    started_as = own_hash()
    bot, failed, next_check = start_bot(), None, 0
    try:
        while True:
            if time.monotonic() >= next_check:
                next_check = time.monotonic() + CHECK_SECONDS
                commit = new_commit()
                if commit and commit != failed:
                    stop_bot(bot)
                    update()
                    failed = commit if new_commit() == commit else None
                    if own_hash() != started_as:
                        log("Updater changed, reloading")
                        sys.exit(subprocess.call([sys.executable, __file__]))
                    bot = start_bot()
            time.sleep(5)
            if bot is None or bot.poll() is not None:
                log("Bot is not running, restarting")
                bot = start_bot()
    finally:
        stop_bot(bot)


def install():
    script = """
$ErrorActionPreference = 'Stop'
$user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
if (Test-Path Env:BOT_PW) { $plain = $env:BOT_PW } elseif ($env:BOT_NOPW) { $plain = '' } else {
    $pw = Read-Host "Windows password for $user (just press Enter if it has none)" -AsSecureString
    $plain = [Net.NetworkCredential]::new('', $pw).Password
}
$action = New-ScheduledTaskAction -Execute $env:BOT_PY -Argument ('"' + $env:BOT_SCRIPT + '"') -WorkingDirectory $env:BOT_ROOT
$settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
$task = @{ TaskName = 'DiscordMusicBot'; Action = $action; Settings = $settings; Force = $true }
if ($plain) {
    Register-ScheduledTask @task -Trigger (New-ScheduledTaskTrigger -AtStartup) -User $user -Password $plain -RunLevel Highest | Out-Null
} else {
    # Windows won't run background tasks for blank passwords, so start at sign-in instead.
    $principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Highest
    Register-ScheduledTask @task -Trigger (New-ScheduledTaskTrigger -AtLogOn -User $user) -Principal $principal | Out-Null
}
Start-ScheduledTask -TaskName 'DiscordMusicBot'
Write-Host 'Installed and started.'
"""
    env = dict(os.environ, BOT_PY=sys.executable, BOT_SCRIPT=str(Path(__file__).resolve()), BOT_ROOT=str(ROOT))
    if env.get("BOT_PW") == "":
        env["BOT_NOPW"] = "1"
    sys.exit(subprocess.call(["powershell", "-NoProfile", "-Command", script], env=env))


if __name__ == "__main__":
    install() if "--install" in sys.argv else run()
