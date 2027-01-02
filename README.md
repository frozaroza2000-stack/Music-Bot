# 🎵 Discord Music Bot

A voice-channel music bot built with **Java** (Discord, queue, playback) and **Python** (yt-dlp lookups and downloads).

## ✨ Features
- Plays mp3, mp4, wav, webm and MIDI uploads, YouTube, TikTok and Spotify track links, or a YouTube search
- Queue of 20 with pre-download, and files are deleted after use
- Live `/controls` panel: play/pause, stop, skip, ±10s, loop
- Queue loop and vote-skip for looped audio
- Leaves after 25 idle minutes
- Auto-update and auto-start on Windows

## 🚀 Quick start (Windows)
1. Install Python 3.10+ (with Tcl/Tk).
2. Run `python manage.py` and accept the administrator prompt.
3. Press **Setup** (run as administrator if the Visual C++ runtime is missing), **Set token**, then **Start**.

The window shows the log live and has Update, auto-start and desktop shortcut buttons.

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
| Apps > Play to VC | Play the link or audio file in a message | everyone in a voice channel |
| `/botstats` | Bot, system and hardware image | everyone, user install |
| `/quote`, Apps > Quote | Quote image | everyone, user install |
| `/translate`, Apps > Translate | Translate text (sent to Google) | everyone, user install |
| `/minesweeper` | Easy, medium or hard | everyone, user install |
| `/serverstats` | Server info image | everyone, bot must be in the server |
| `/volume` `/pitch` `/speed` | Change the sound | whitelist, owner |
| `/queueloop` | Loop the whole queue | whitelist, owner |
| `/leavevc` | Leave and clear the queue | whitelist, owner |
| `/whitelist` | Add, remove or list trusted users | owner |

## 🔄 Update and auto-start
**Update** pulls from Git, updates packages and tools, and rebuilds. **Auto-start on** runs `autorun.py` in the background, which checks Git every 30 seconds, force-kills every copy of the bot before updating, and runs with administrator rights. Its output appears in the window as `[auto]` lines.

## 👤 User install
In the Developer Portal open Installation, tick **User Install**, and give it the `applications.commands` scope.
Music commands still need the bot invited to the server.

`/quote` with a message link needs the Message Content intent (Portal > Bot), then `MESSAGE_CONTENT=true` in `.env`.

## 📝 Notes
- Setup and Update install Node.js LTS as a second JavaScript runtime for yt-dlp. Deno is used first.
- MIDI files are rendered with the GeneralUser GS soundfont by S. Christian Collins (`soundfonts/`).
- 30 seconds after someone joins an empty voice channel, the bot offers to play music (at most once per 30 minutes per server). Turn it off with `KNOCK=false` in `.env`.
- **Stop** kills every copy of the bot, including auto-start. Press **Auto-start on** to resume it.
- The voice channel status shows the current song. Give the bot **Set Voice Channel Status**.
- The bot restarts itself every 2 days (waiting up to 6 extra hours for music to end). Uptime keeps counting. It needs `manage.py` or auto-start to bring it back.
- Limits: 3 hours per item. The file size limit follows free disk space: a fifth of what is left after keeping 2 GB spare, up to 1 GB.
- Spotify links play the closest YouTube match.
- Skip keeps audio in the queue loop, a passed vote removes it, and Stop clears everything.
- Only play content you're allowed to. Downloading may break a site's terms.
- Never commit `.env`.
