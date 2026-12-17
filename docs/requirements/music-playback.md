# Music playback and the queue

Playing albums, mixes, stations, playlists and tracks; the queue; Recently Played; the player's
controls and the system's. Design: [../design/music-playback.md](../design/music-playback.md).
Radio streams and podcasts: [radio.md](radio.md), [podcasts.md](podcasts.md).

## Playing

- **PLAY-1** What plays is a **queue** from the server: an album, an artist's mix (Shuffle,
  Popular, Radio), a station, a playlist, favorites, search results, or a single track (its
  track playlist, which goes on with similar tracks).
- **PLAY-2** Play from a chosen track, or **shuffled**.
- **PLAY-3** A track that's downloaded plays from the device (offline too); others stream.
- **PLAY-4** **Play next** puts one track after the current one; **add to queue** puts it at
  the end.
- **PLAY-5** **Repeat**: off, all, one. Repeat All stays for every queue until turned off;
  Repeat One is for the track playing, and a new queue goes back to the saved setting.
- **PLAY-6** Music pauses when a video or live channel starts.

## Recently Played

- **PLAY-7** The last 50 queues played on this device, newest first; replaying one moves it to
  the front, and resumes where it was left (track and position).
- **PLAY-8** Kept on the device only; cleared on sign-out (its URLs belong to that server);
  the viewer can clear it.

## The player

- **PLAY-9** Now Playing: cover, title, artist, album, a seek bar, previous · back 10 s ·
  play/pause · ahead 30 s · next, repeat, the queue, favorite.
- **PLAY-10** A small player (or bar) shows what's playing wherever the viewer is, and opens
  Now Playing.
- **PLAY-11** The system's controls work: media keys and headsets, the lock screen and
  notification (phone), Now Playing and remote commands (Mac/iOS), MPRIS (Linux, tofm),
  Android Auto (phone), the watch's tile and complication. A video or channel playing has them
  while it plays (VIDEO-13, LIVE-14).
- **PLAY-12** A track that can't play says why, and playback stops there (paused on it); play
  tries it again. It doesn't go on with the next: one cause (a podcast's host, the network, the
  server) usually fails the rest of the queue the same way, and skipping hides it. A stream
  tries its other sources first (**RADIO-2**).
- **PLAY-13** The track playing is marked wherever it shows in a track list (an album, search
  results, a playlist or the favorite tracks, an artist's popular tracks, a setlist, Recent
  Tracks and Activity): a speaker or equalizer in place of its number or over its cover, and its
  title in the accent colour. Paused, it stays marked; the mark moves with playback and goes when
  nothing plays. Matched by the track's ETag, as the same track has a different URL in each
  queue; streams and live radio have none, and mark nothing.
- **PLAY-14** On a mobile device (phone, watch, iPhone), playback rides out a **network change**
  (leaving home Wi-Fi for mobile data, a short drop): what's buffered plays on while the stream
  reconnects, and once the network is back it carries on where it was, unless the viewer paused
  meanwhile. That includes a drop as one track ends and the next, not yet loaded, starts: the
  next track waits for the network. A network error isn't a track that can't play (**PLAY-12**)
  or a failed stream source (**RADIO-2**): it doesn't skip to the next track or source. While it
  waits, the player says so ("Waiting for the network…") and pausing stops the wait. It keeps
  trying for as long as buffered audio plays; only once playback has stood still for a while
  (about a minute, out of audio or paused) does it stop and say why; play then tries again from
  where it was. A network error is any failure to load, however the dropped connection shows
  (a reset, a timeout, a stream cut short, an unknown host), unless the server answered (an
  HTTP error: a few quick retries, then it stops, as **PLAY-12**, or tries the stream's next source) or the file itself is at
  fault (it can't be read or isn't there: no retries). Downloaded and kept tracks aren't
  affected, and a download (or Playback Caching's copy) cut off by the drop starts again when
  the network is back.
- **PLAY-15** **Gapless**: one track runs into the next without silence (live albums, mixes,
  classical, concept albums): the next track is loaded before the current one ends and joined
  by the player.
- **PLAY-16** A track written on **one line** (Now Playing's "Up next" or "Next:", a radio
  station's song on now, a status line) is **Artist – Title**, the artist first, or the title
  alone when there's no artist. Where title and artist are stacked (a list row, a card, the
  player's own title and artist), the title is on top and the artist under it.
- **PLAY-17** On a TV, Now Playing is a picture on the wall: the controls and Up next fade after
  6 s without a key, leaving the cover, the titles and the progress (and LIVE or Behind live),
  which slide down as they fade to sit centred beside the cover, and back up when they return.
  Any key brings them back and does what it does; while hidden, focus waits on play, so OK
  pauses or plays. A track that can't play stays said.

## Status

| Rule | Phone | TV | Watch | Mac/iOS | Linux | tofm | Samsung TV |
|---|---|---|---|---|---|---|---|
| PLAY-1/2 queues, shuffle | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| PLAY-3 downloads first | ✅ | — streams only | ✅ | ✅ | ✅ | ✅ | — streams only |
| PLAY-4 play next, add to queue | ✅ | ✅ long press on a track | ❌ | ✅ | ✅ | ✅ | ✅ long press on a track |
| PLAY-5 repeat | ✅ | ✅ | ⚠️ the saved setting applies; no control on the watch | ✅ | ✅ | ✅ | ✅ |
| PLAY-7/8 Recently Played | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| PLAY-6 music pauses for video | ✅ audio focus | ✅ audio focus | — | ✅ | ✅ | ✅ | ✅ |
| PLAY-9 Now Playing controls | ✅ | ✅ | ⚠️ previous, play/pause, next | ✅ | ✅ | ✅ (keys `[` `]`) | ✅ |
| PLAY-10 small player | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ (the bar) | ✅ |
| PLAY-11 system controls | ✅ media session, Android Auto | ✅ media session | ✅ tile, complication | ✅ | ✅ MPRIS | ✅ MPRIS (`tofm`) | — (the remote's media keys) |
| PLAY-12 says why a track can't play, and stops there | ✅ (ExoPlayer stays on the failed item; play prepares it again) | ✅ (as the phone) | ❌ (stops, as the phone, but doesn't say why) | ✅ (says why and stops on it; play loads it again from its place; seen on the Mac and the iPhone simulator with `-failTrack 2`) | ✅ (mpv's error, as a notification; stops there, `tofm_test` checks it) | ✅ (the message line; the same player) | ✅ (says why and stops; Play tries it again) |
| PLAY-13 the track playing marked in lists | ✅ | ✅ (the equalizer for the number in an album, over the cover in track tiles and list rows; the title tinted unless focused; seen in an album and search results, and on the Chromecast) | ✅ (album tracks and Downloads: the equalizer as the icon or over the cover, the title tinted) | ✅ (a speaker for the number, else over the cover; the title tinted; seen on the Mac and iPhone) | ✅ | ✅ (♪ before the ♥, the title in green) | ✅ |
| PLAY-15 gapless | ✅ ExoPlayer's playlist | ✅ ExoPlayer's playlist | ✅ ExoPlayer's playlist | ✅ `AVQueuePlayer` | ✅ mpv's playlist (`gapless-audio=weak`) | ✅ mpv's playlist (`gapless-audio=weak`) | — deferred (about 1.1 s between tracks) |
| PLAY-16 one line is Artist – Title | ✅ (Next on air) | ✅ (Up next) | — (no one-line track) | ✅ (Next:) | ✅ (Next on air) | ✅ (the bar, its Next: and the queue; `tofm --status`) | ✅ (Up next) |
| PLAY-17 TV controls fade | — | ✅ (stays while the queue is open; the text slides with the fade, moved rather than laid out again; seen on the Chromecast) | — | — | — | — | ✅ (the text slides to the middle with the fade; seen on the Frame) |
| PLAY-14 rides out a network change | ✅ `NetworkWait` retries a load that fails for want of a network (any I/O error but an HTTP status or the file's own), 1–3 s apart, while buffered audio plays and for a minute after playback stops; each load and playback error is logged with its causes (release builds too); Now Playing says "Waiting for the network…"; a drop at a track change waited and went on when the network came back; after a minute it stops, paused ("No network: play to try again"), and play went on from there (emulator). Mid-track: Wi-Fi off with mobile data on played through; with no network at all it played its 3.5 min of buffered audio, retried meanwhile, stopped 62 s after the audio ran out, and play went on from there; a partly cached podcast reaching the end of its cached part offline waited and went on when mobile data came back (emulator). A cut-off download not yet seen | — (stays on one network) | ✅ the same (shared service): a drop at a track change waited ("Waiting for the network…") and went on (emulator) | ✅ mid-track drops play through (AVPlayer loads far ahead); a drop at a track change waits, retries every 5 s and on the network's return (`NetworkMonitor`), and went on on the Mac after a 40 s drop; on the iPhone simulator it waited, but the simulator stays offline after the Mac's Wi-Fi returns, so going on wasn't seen there | — (stays on one network) | — (stays on one network) | — (stays on one network) |
