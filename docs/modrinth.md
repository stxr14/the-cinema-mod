# The Cinema Mod

**Watch YouTube on real TV screens in your singleplayer world.** Build a wall of TV Blocks, sign in with your YouTube account, and play anything: your Home feed, subscriptions, liked videos, Watch Later or a search. It plays at full resolution with smooth frame pacing and 3D sound.

![A TV wall playing a video](https://raw.githubusercontent.com/stxr14/the-cinema-mod/main/art/screenshots/tv-wall-playing.png)

## Features

- **TV Block**: a new block in the Functional Blocks tab and `/give`. Place several side by side and they **merge into one big screen**, any size up to 1024 blocks.
- **Real pixels**: video is drawn at its real resolution (up to 4K), not as blocky map art. *Auto* quality matches your monitor.
- **Your YouTube**: Home, Subscriptions, Liked, Watch Later and History come straight from your account.
- **The remote**: right-click a TV for a polished remote. Browse your feeds with thumbnails, search, build a queue, and use the player bar to play, pause, seek, change the volume and turn autoplay on or off. The game keeps running behind it.
- **3D sound**: the audio comes from the screen and pans as you walk around it.
- **Remembers everything**: each screen saves its video, position, volume and queue with the world. Reload and it picks up where you left off.
- **Pauses with the game**: press Esc and the movie pauses.
- **`/tv` commands** for everything (see below).

## Getting started

1. Craft TV Blocks (4 black concrete, 4 glass panes, 1 redstone dust makes 2) or take them from the creative menu.
2. Place a wall of them, facing you.
3. Run `/tv signin`. The mod uses the YouTube account you're signed in to in your browser.
4. Right-click the screen and pick a video.

The first time you play something, the mod asks before it downloads three free programs it needs: **ffmpeg**, **yt-dlp** and **Deno** (about 150 MB, from their official GitHub releases). If you already have them installed, it uses yours.

## Commands

| Command | What it does |
|---|---|
| `/tv remote` | Open the remote (or right-click a TV) |
| `/tv play <link or words>` | Play a video now |
| `/tv search <words>` | Search YouTube in the remote |
| `/tv pause` · `resume` · `stop` · `skip` | Control playback |
| `/tv seek <1:23, +10, -30>` | Jump to a time, or forward and back |
| `/tv volume <0-100>` | The screen's volume |
| `/tv queue <link or words>` · `list` · `clear` | Manage the queue |
| `/tv autoplay <true/false>` | Play the queue by itself |
| `/tv quality <auto/720/1080/1440/2160>` | Picture sharpness |
| `/tv signin [browser]` · `signout` · `account` | Your YouTube sign-in |
| `/tv info` · `tools` | What's playing, and the video tools |

Commands act on the screen you're looking at, or the nearest one.

## Remote shortcuts

`Space` or `K` play/pause · `←`/`J` back 10 s · `→`/`L` forward 10 s · `Enter` search · `Esc` close

## Good to know

- **Singleplayer only.** It's a client mod. On multiplayer servers it does nothing and `/tv` stays free for the server's own commands.
- **Sign-in stays on your PC.** The mod reads your browser's YouTube cookies with yt-dlp and keeps a copy in `.minecraft/cinema`. Nothing is sent anywhere except YouTube. `/tv signout` deletes it.
- **Chrome and Edge on Windows** lock their cookies while open. If sign-in fails, close the browser and try again, or sign in to YouTube in Firefox and use `/tv signin firefox`.
- Works with Sodium and Iris.

## Requirements

Minecraft 26.4 · Fabric Loader 0.20.1+ · Fabric API · Windows or Linux

Source code and issues: [github.com/stxr14/the-cinema-mod](https://github.com/stxr14/the-cinema-mod) · MIT license
