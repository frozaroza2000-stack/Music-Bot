# Discord Music Bot (Java + Python)

Java (JDA) handles Discord, voice and the queue. Python (yt-dlp) looks up and downloads media. ffmpeg decodes it.

## Requirements
- JDK 25 (needed by JDAVE, the voice encryption Discord requires)
- Maven, Python 3.10+, ffmpeg and ffprobe on PATH
- [Deno](https://deno.com) on PATH (yt-dlp uses it for YouTube)
- Windows, macOS or glibc Linux. Plain Termux is not supported.

## Windows Server
Run `setup.bat` (as administrator the first time), put your token in `.env`, then run `start.bat`. Missing tools are downloaded into `tools\`.

## Setup (manual)
1. Create an app at https://discord.com/developers/applications and copy the bot token.
2. Invite it with scopes `bot` and `applications.commands`, and permissions View Channel, Send Messages, Embed Links, Connect, Speak. No privileged intents needed.
3. In this folder:

       python3 -m venv .venv
       .venv/bin/pip install -r python/requirements.txt    # Windows: .venv\Scripts\pip
       cp .env.example .env                                # then add your token
       # set PYTHON=.venv/bin/python in .env (Windows: .venv\Scripts\python.exe)
       mvn package
       java -jar target/musicbot.jar

Run it from the project folder.

## Commands
| Command | Who |
|---|---|
| /play `query` or `file`, /ping, /controls, /queuelist | everyone |
| Buttons: play/pause, stop, skip, -10s, +10s, loop | requester, whitelisted, owner |
| /volume, /pitch, /speed, /leavevc, /queueloop | whitelisted, owner |
| /skiploop | anyone; voting is for listeners in the channel |
| /whitelist add, remove, list | owner |

## Behaviour
- Limits: 30:00 per item, 20 queued after the current one, 200 MB per file.
- Queued items are downloaded ahead (two at a time) and deleted after playing, skipping or stopping.
- Spotify: track links only. The bot reads the title and artist and plays the closest YouTube result.
- Stop clears the whole queue and turns queue loop off.
- Queue loop keeps files until you stop or turn it off and they play out. Skip keeps the audio in the loop.
- /skiploop needs at least half of the listeners and removes the audio from the loop.
- The bot leaves after 25 minutes with nothing playing, playback paused, or nobody listening.
- The newest /controls message updates every 5 seconds.

## Notes
- If YouTube starts failing, update: `.venv/bin/pip install -U "yt-dlp[default]"`
- Downloading from YouTube, TikTok or Spotify-matched sources may break their terms. Use content you're allowed to.
- Never commit `.env`.

## Push
    git init && git add . && git commit -m "Music bot"
    git branch -M main && git remote add origin <your-repo-url> && git push -u origin main
