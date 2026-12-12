# The Cinema Mod: design

Approved 2026-12-11. Fabric mod for Minecraft 26.4 that plays YouTube on in-world TV screens, singleplayer only.

## Identity
- Mod id `cinema`, name "The Cinema Mod", package `net.stxr.cinema`, version 1.0.0, MIT license, author stxr14.
- Fabric Loader 0.20.1+, Fabric API 0.169.3+26.4, Java 25 bytecode (built with JDK 27).
- `fabric.mod.json` environment `client`: dedicated servers never load it. Its block, items and `/tv` commands live in the
  integrated (singleplayer) server, so on multiplayer servers `/tv` does not exist and never clashes with a server's own `/tv`.
- Open to LAN: videos only play for the host; other players see the idle screen.

## TV Block
- `cinema:tv_block`: horizontal-facing block (faces the player on placement), dark bezel model, block entity `cinema:tv`.
- In the Functional Blocks creative tab and `/give`. Recipe: 4 black concrete + 4 glass panes + 1 redstone dust -> 2 TV Blocks.
- **Merging:** TV Blocks that touch on the same plane with the same facing form a screen. The screen is the largest full
  rectangle containing the clicked block found by flood fill; anything outside it is its own screen. Recomputed when a
  TV Block is placed or broken nearby.
- **Anchor:** the bottom-left block (as seen from the front) of a screen is its anchor. The anchor's block entity stores
  the screen's state and saves it with the world: current video (id, title, channel, length), position in seconds,
  paused, volume (0-100), autoplay, queue. Breaking the anchor hands the state to the new anchor if the screen survives.
- Client sync: the block entity sends its state via the vanilla block-entity update packet.

## Playback (real pixels)
- One texture per playing screen at the video's resolution, capped by quality setting (auto = monitor height, or
  720/1080/1440/2160) and the screen's aspect (letterboxed). Linear filtering, full-bright, drawn as one quad over the
  whole screen face by the block entity renderer of the anchor.
- Pipeline (from Voided TV): yt-dlp resolves direct stream URLs (`-g`, video+audio) -> two ffmpeg processes (video
  rawvideo RGBA at the target size and frame rate, audio s16le 48 kHz stereo) -> picture thread puts up each frame when
  the audio clock reaches it -> render thread uploads the newest frame.
- Fallback: if streaming fails to open, download with yt-dlp into `.minecraft/cinema/cache` and play the file.
- Sound: Java `SourceDataLine`; the sound card is the master clock. 3D: gain from distance to the screen (range 48
  blocks), stereo pan from the screen's left/right edges relative to the listener. Multiplied by Minecraft master volume,
  the screen's volume, and the mod's Cinema volume.
- Pauses whenever the game is paused. Seeking restarts both ffmpeg processes at the new position.
- Screens more than 96 blocks away or in another dimension stop decoding (keep their position); at most 4 screens play
  at once (closest win).
- Before a picture arrives the screen shows a painted loading card (title, status, progress) or an error card.

## Sign-in (required)
- `/tv signin [browser]`: detects or uses the named browser (Windows: Opera GX, Opera, Firefox, Edge, Chrome, Brave,
  Vivaldi; Linux equivalents incl. Flatpak). Verifies the account by reading one entry of the Liked feed (`:ytfav`) with
  yt-dlp. On success stores the browser choice in `config/cinema.properties` and a cookie copy in
  `.minecraft/cinema/youtube-login.txt` (this PC only). `/tv signout` deletes both.
- Not signed in: the remote shows a sign-in page and TVs show "Sign in with /tv signin". Nothing plays.

## Tools
- ffmpeg, yt-dlp, Deno. Uses ones on PATH or in `.minecraft/cinema/tools`. Otherwise a consent screen (shown on first
  need) offers to download the official builds (yt-dlp and Deno from their GitHub releases, ffmpeg from BtbN builds).
  No download without consent. yt-dlp self-updates only if the player allowed downloads.

## Feeds (yt-dlp `--flat-playlist -J`)
- Home `:ytrec`, Subscriptions `:ytsubs`, Liked `:ytfav`, Watch Later `:ytwatchlater`, History `:ythistory`,
  Search `ytsearch30:<words>`. Each entry: id, title, channel, duration. Thumbnails `https://i.ytimg.com/vi/<id>/mqdefault.jpg`
  loaded asynchronously into textures and cached in memory. Results cached 2 minutes per feed.

## Remote (right-click a TV, or `/tv remote`)
- Dark rounded panels, compact, smooth hover/slide animations, simple line icons.
- Left sidebar: Home, Search, Subscriptions, Liked, Watch Later, History, Queue.
- Main area: search box (Search tab) and a scrollable grid of video cards (thumbnail, duration badge, title, channel).
  Click = play now; a small "+" = add to queue.
- Bottom player bar: thumbnail + title, play/pause, seek bar with current/total time (drag to seek), volume slider,
  autoplay toggle.

## Commands (`/tv`)
Target: the screen you look at (64 blocks), else the nearest screen within 32 blocks; messages say when there is none.
`help`, `signin [browser]`, `signout`, `account`, `play <link|id|search words>`, `search <words>`, `pause`, `resume`,
`stop`, `seek <m:ss|seconds|+n|-n>`, `volume <0-100>`, `queue <link|words>`, `queue list`, `queue clear`, `skip`,
`autoplay <on|off>`, `remote`, `quality <auto|720|1080|1440|2160>`, `info`, `tools`.

## Errors
Friendly messages on the screen and in chat: private, age-restricted, unavailable, sign-in expired (with a sign-in
button), tools missing (with a download button), no network.

## Testing
- JUnit for pure logic: screen rectangle merging, link/id parsing, time parsing/formatting, yt-dlp JSON parsing.
- In-game: `gradlew runClient`, create a world, place TV walls, sign in, play, seek, pause on Esc, reload world.

## Deliverables
Jar, 64x64 pixel-art logo (+512x512 upscale) used as the mod icon, Modrinth description, README, LICENSE.
