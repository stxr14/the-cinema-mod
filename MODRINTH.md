<!--
  Modrinth listing kit for The Cinema Mod (a Fabric mod).
  Everything between the "PAGE" markers is the project description: paste it into
  Modrinth -> project settings -> Description. The rest is for the other fields.

  Name:          The Cinema Mod
  URL slug:      the-cinema-mod
  Type:          Mod
  Summary:       Watch YouTube on real-pixel TV screens in singleplayer. Build a wall of TV Blocks, sign in with your browser's YouTube account, and play your feeds, searches and queue in up to 4K with 3D sound.
  Icon:          art/logo-512.png
  Loaders:       Fabric
  Versions:      26.4
  Environment:   Client: Required · Server: Unsupported (singleplayer only)
  Categories:    Decoration, Technology, Utility
  License:       MIT
  Source:        https://github.com/stxr14/the-cinema-mod
  Issues:        https://github.com/stxr14/the-cinema-mod/issues
  Upload:        dist/the-cinema-mod-1.0.0+26.4.jar (run `gradlew build`, it's also in build/libs),
                 version number 1.0.0, release channel Release,
                 changelog = the v1.0.0 section of CHANGELOG.md
  Dependencies:  (on the version upload page, "Add dependency")
                   Fabric API -> Required
  Gallery:       the screenshots in gallery/, in order:
                   1-home-cinema.jpg   "Home cinema"     A 16 x 9 screen of TV Blocks in a theater (featured)
                   2-remote.jpg        "The remote"      Search, thumbnails, the queue and the player bar
                   3-settings.jpg      "Settings"        Pick the quality (480p to 4K) and frame rate
                   4-living-room.jpg   "Living room TV"  A 7 x 4 TV on a wall
                   5-loading.jpg       "Loading screen"  What a screen shows while a video starts
-->

<!-- PAGE -->
# 🎬 The Cinema Mod

**Watch YouTube on real TV screens in your singleplayer world.** Build a wall of TV Blocks, sign in with the YouTube account in your browser, and play anything: your Home feed, subscriptions, liked videos, Watch Later or a search. Video plays at full resolution, smoothly paced to the sound, and the sound comes from the screen.

![A home cinema playing a film](https://raw.githubusercontent.com/stxr14/the-cinema-mod/main/gallery/1-home-cinema.jpg)

## ✨ Features

### The screen
- **TV Block**: a new block in the Functional Blocks tab and `/give`. Place several side by side and they **merge into one big screen**, any size up to 1024 blocks.
- **Real pixels**: video is drawn at its real resolution, up to 4K, not as blocky map art.
- **3D sound**: the audio comes from the screen and pans as you walk around it.
- **A proper loading screen**: while a video starts, the screen shows its thumbnail, title and a smooth spinning wheel.

### Your YouTube
- **Home, Subscriptions, Liked, Watch Later and History**, straight from your account, plus search.
- **The remote**: right-click a TV for a full remote. Browse with thumbnails, build a queue, and use the player bar to play, pause, seek, change the volume and turn autoplay on or off. The game keeps running behind it.

![The remote](https://raw.githubusercontent.com/stxr14/the-cinema-mod/main/gallery/2-remote.jpg)

### You're in control
- **Quality and frame rate**: *Auto* matches your monitor, or pick 480p, 720p, 1080p, 1440p or 4K and 24, 30 or 60 fps in the remote's Settings. Changes apply straight away, without losing your place.
- **Instant pause**: pausing and playing again is instant, and changing the volume or the queue never interrupts the video.
- **Light on your game**: frames go straight from the video decoder to your graphics card.

### Made for worlds
- **Remembers everything**: each screen saves its video, position, volume and queue with the world. Reload and it picks up where you left off.
- **Pauses with the game**: press Esc and the movie pauses.
- **`/tv` commands** for everything (see below).

## 📦 Getting started
**Requires [Fabric API](https://modrinth.com/mod/fabric-api).**

1. Install **Fabric Loader** and **Fabric API** for Minecraft 26.4, and drop the mod into your `mods` folder.
2. Craft TV Blocks (4 black concrete, 4 glass panes and 1 redstone dust make 2) or take them from the creative menu.
3. Place a wall of them, facing you.
4. Be signed in to YouTube in your browser. Then right-click the screen and click **Sign in** (or run `/tv signin`). Opera GX, Opera, Firefox, Edge, Chrome, Brave and Vivaldi work; pick one with `/tv signin <browser>`.
5. Pick a video.

The first time you play something, the mod asks to download the free video tools it needs (see *Privacy & downloads*).

> **Opera, Brave or Vivaldi?** They lock their sign-in while they're open. The first time you sign in, the mod closes the browser for a few seconds, the way its X button would, and reopens it with your tabs. After that it doesn't need to.

## ⌨️ Commands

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
| `/tv quality <auto/480/720/1080/1440/2160>` | Picture sharpness |
| `/tv fps <auto/24/30/60>` | Most frames a second |
| `/tv signin [browser]` · `signout` · `account` | Your YouTube sign-in |
| `/tv info` · `tools` | What's playing, and the video tools |

Commands act on the screen you're looking at, or the nearest one.

**Remote shortcuts:** `Space` or `K` play/pause · `←`/`J` back 10 s · `→`/`L` forward 10 s · `Enter` search · `Esc` close

## 🔒 Privacy & downloads
- **Your sign-in stays on your PC.** yt-dlp reads your browser's YouTube sign-in on your own PC; the mod never sees your password. It keeps a copy of that browser's cookies in `.minecraft/cinema/youtube-login.txt` (for when the browser has them locked) and uses it only to talk to YouTube. `/tv signout` deletes the copy; your browser stays signed in.
- **Video tools, only with your OK.** To play video the mod needs three free programs: **ffmpeg**, **yt-dlp** and **Deno**. If they're already installed it uses yours. If not, the first time you play something it asks before downloading them (about 150 MB) from yt-dlp's and Deno's own GitHub releases, and the BtbN ffmpeg builds that ffmpeg.org links to, into `.minecraft/cinema/tools`. Say no and nothing is downloaded. `/tv tools` shows what it found.

## 📝 Notes
- **Singleplayer only.** On multiplayer servers it does nothing, and `/tv` stays free for the server's own commands.
- Works alongside Sodium, Iris and Essential.
- Requires Minecraft 26.4 · Fabric Loader 0.20.1+ · Fabric API · Java 25+ · Windows or Linux.
- Not affiliated with YouTube or Google.

## 💻 Open source
MIT licensed on [GitHub](https://github.com/stxr14/the-cinema-mod). Bug reports, ideas and pull requests are welcome.
<!-- /PAGE -->
