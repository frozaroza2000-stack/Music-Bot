# 🎵 Discord Music Bot

A voice-channel music bot built with **Java** (Discord, queue, playback) and **Python** (yt-dlp lookups and downloads).

## ✨ Features
- Plays mp3, mp4 and wav uploads, YouTube, TikTok and Spotify track links, or a YouTube search
- Queue of 20 with pre-download, and files are deleted after use
- Live `/controls` panel: play/pause, stop, skip, ±10s, loop
- Queue loop and vote-skip for looped audio
- Leaves after 25 idle minutes
- Auto-update and auto-start on Windows

## 🚀 Quick start (Windows)
1. Install Python 3.10+.
2. Run `scripts\setup.bat` (as administrator the first time). It gets Java 25 and the other tools if missing.
3. Open the **Set Token** shortcut (or edit `.env`).
4. Open **Start Bot**.

Setup creates the shortcuts. To remake them, run `scripts\shortcuts.bat`.

Invite the bot with the `bot` and `applications.commands` scopes, plus View Channel, Send Messages, Embed Links, Connect and Speak.

## 🐧 macOS / Linux
Install JDK 25, Maven, ffmpeg, Deno and Python 3.10+, then:

    python3 -m venv .venv
    .venv/bin/pip install -r python/requirements.txt
    cp .env.example .env      # add your token and set PYTHON=.venv/bin/python
    mvn package
    java -jar target/musicbot.jar

Plain Termux is not supported.

## 💬 Commands
| Command | What it does | Who |
|---|---|---|
| `/play` | Play or queue a link, search or file | everyone |
| `/controls` | Now playing with buttons | everyone (buttons: requester, whitelist, owner) |
| `/queuelist` | Current and upcoming audio | everyone |
| `/skiploop` | Vote to skip looped audio (at least half of listeners) | everyone |
| `/ping` | Latency | everyone |
| `/botstats` | Bot, system and hardware image | everyone, user install |
| `/quote`, Apps > Quote | Quote image | everyone, user install |
| `/translate`, Apps > Translate | Translate text (sent to Google) | everyone, user install |
| `/minesweeper` | Easy, medium or hard | everyone, user install |
| `/serverstats` | Server info image | everyone, bot must be in the server |
| `/volume` `/pitch` `/speed` | Change the sound | whitelist, owner |
| `/queueloop` | Loop the whole queue | whitelist, owner |
| `/leavevc` | Leave and clear the queue | whitelist, owner |
| `/whitelist` | Add, remove or list trusted users | owner |

## 🔄 Update and auto-start (Windows)
- `scripts\update.bat` (or the **Update** shortcut): pulls from Git, updates Python packages and portable tools, rebuilds. Stop the bot first. Java is not touched.
- `python autorun.py`: runs the bot, restarts it after crashes and checks Git every 5 minutes.
- `python autorun.py --install` (administrator): starts it at boot, or at sign-in if the account has no password.
- Stop: `schtasks /end /tn DiscordMusicBot`. Remove: `schtasks /delete /tn DiscordMusicBot`.
- Log: `autorun.log`. Don't run Start Bot at the same time.

## 👤 User install
In the Developer Portal open Installation, tick **User Install**, and give it the `applications.commands` scope.
Music commands still need the bot invited to the server.

`/quote` with a message link needs the Message Content intent (Portal > Bot), then `MESSAGE_CONTENT=true` in `.env`.

## 📝 Notes
- Limits: 30:00 and 200 MB per item.
- Spotify links play the closest YouTube match.
- Skip keeps audio in the queue loop, a passed vote removes it, and Stop clears everything.
- Only play content you're allowed to. Downloading may break a site's terms.
- Never commit `.env`.
