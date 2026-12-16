# Music playback — design

Requirements: [../requirements/music-playback.md](../requirements/music-playback.md).

## Shared (`:shared` `music/`)

- `TakeoutMusicRepository`: the queues (`albumQueue`, `artistQueue`, `stationQueue`,
  `playlistQueue`, `trackQueue`, `favoritesQueue`, …) as `MusicQueue` (title, items,
  start index and position, the server `location`).
- `QueueItem`: title, artist, album, cover, stream `uri`, ETag (a podcast episode's GUID),
  `podcast`.
- `MusicHistory`: Recently Played, the `played_queue` table (50 entries; `progress` saves where
  one got to). `StreamHistory`: songs heard on streams.
- `PlaySettings.repeatAll` (`RepeatSetting`).

## Per platform

| App | Player | System controls |
|---|---|---|
| Phone | `:android-media` `TakeoutMusicService` (a `MediaLibraryService`, Media3 ExoPlayer from `TakeoutPlayerFactory`); the UI talks to `MusicPlayer` (a `MediaController`, `NowPlaying` state); actions in `MainViewModel` | Media3's session and notification; Android Auto browses `auto/TakeoutBrowseTree` |
| TV | the TV's `playback/MusicService` subclass; `MusicPlayer` | Media3's session |
| Watch | the same `:android-media` service | `tile/PlayerTileService`, a complication |
| Mac/iOS | `AudioPlayer` (AVFoundation) | `MPNowPlayingInfoCenter`, `MPRemoteCommandCenter` |
| Linux, tofm | `linux/src/core/Player` (libmpv), shared by both | `Mpris` (bus name per app) |
| Samsung TV | `tizen/src/player/music.ts`: one `<audio>` element (ported from the Linux `Player`) | none: the remote's media keys |

## Gapless (PLAY-15)

No app has code of its own for it: each hands the queue to a player that loads the next track
ahead and joins the two itself. That's why it went unwritten until the Samsung TV, the first
player without it.

| App | How |
|---|---|
| Phone, TV, watch | The queue is ExoPlayer's playlist (`:android-media` `MusicPlayer` adds the tracks as media items); ExoPlayer buffers the next item and plays on without a gap. |
| Mac/iOS | `AudioPlayer`'s `AVQueuePlayer` holds the current item and those after it, and hands over to the next itself. (A track failing as it "handed over gaplessly" on the iPhone simulator is why its `-seekNearEnd` debug flag stops 10 s from the end, not 3.) |
| Linux, tofm | The queue is mpv's playlist, with `prefetch-playlist=yes` (the next file opened ahead) and `gapless-audio=weak` (joined when the two tracks' audio formats match; across a change of sample rate or channels mpv reopens the output, a short gap). |
| Samsung TV | **Not gapless; deferred** (the user's call, 2026-12-16). The one `<audio>` element gets the next track's `src` when a track ends: about 740 ms of silence in phase 0's test, about 1.1 s in the finished app (not yet measured where the extra goes: the listen report, Recently Played's save, Now Playing redrawing, or resolving the next address). |

What phase 0 ruled out on the Frame (`tizen.md`): a second `<audio>` element (loading it pauses
the one playing, so the next track can't wait in it), and a track fetched ahead and played from a
`blob:` URL (the platform player can't open one). Ways left, none tried:

1. **Trim the gap** (not gapless): resolve the next track's address ahead and do the work at a
   track change (the listen, Recently Played, redrawing) after the next one starts, back towards
   phase 0's 740 ms. Small and safe; the first step if this is picked up.
2. **Web Audio**: fetch and decode the next track and start it on the clock exactly as the
   current one ends. Truly gapless, but decoded audio is large (tens of MB for a FLAC track on a
   TV short of memory), and it's a second music player (seeking, pausing, media keys) beside
   the `<audio>` one; perhaps only for albums meant to play through.
3. **Media Source Extensions**: one continuous stream fed track by track. Chromium 69 takes MP3
   and AAC in MP4, but the library is mostly FLAC, which would need remuxing in JavaScript. Not
   worth it.
4. **AVPlay**: no playlist and one instance at a time (the video player has it), so no help.
