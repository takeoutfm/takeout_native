# Video audio and subtitle track choices

Which audio and subtitle tracks a movie, episode or live program plays with, and how a
viewer's choices carry over. Design: [../design/video-tracks.md](../design/video-tracks.md).
Decision: [003](../decisions/003-track-choices-by-language.md).

## Tracks

- **TRACKS-1** Audio and subtitles are the file's **embedded tracks only**; no server-side or
  downloaded subtitles.
- **TRACKS-2** Audio tracks are labelled by the shared rule: format and channels over language
  and name ("Dolby Digital · Surround 5.1" over "English · Commentary"), as files often name
  every track alike.
- **TRACKS-3** Subtitle tracks are labelled by language, name, Forced / SDH and format
  ("English · SDH · PGS"); the subtitle picker starts with *Off*.
- **TRACKS-4** Tracks the device can't decode are listed but can't be picked (where the player
  says so).

## Choosing

- **TRACKS-5** Each new title (or live program) gets the **best audio track** by the shared
  ranking, preferring the language of the audio track the viewer last picked by hand, else
  the device's language.
- **TRACKS-6** Each new title gets the subtitles in the **language the viewer last picked**:
  - never picked: the title's own default (forced subtitles show);
  - picked *Off*: none;
  - picked a language: the first track in it that isn't forced (forced tracks only subtitle the
    odd foreign line), a forced one only when that's all it has; if the title has none in it,
    its own default. The shared `pickSubtitleTrack` decides; where the player gives no forced
    flag (VLC), the track's name says.
- **TRACKS-7** Only the **viewer's picks** are remembered, never the app's own choices (the best
  audio track, a remembered subtitle language applied): the best track for a Japanese-only
  film must not make Japanese the preferred language.
- **TRACKS-8** A pick of a track with no language changes nothing remembered.
- **TRACKS-9** Choices are remembered by **language only**, not format or flags (decision 003).
- **TRACKS-10** Choices are **saved on the device**, and **shared by the video and live
  players**: a pick in either applies to the next title in both.
- **TRACKS-11** When the player reopens the title it's playing (a fresh signed URL after a long
  pause), the tracks playing are kept.
- **TRACKS-12** A choice made in the player applies at once to what's playing.

## Status

| Rule | Phone | TV | Mac/iOS | Linux | tofm | Watch | Samsung TV |
|---|---|---|---|---|---|---|---|
| TRACKS-1 embedded only | ✅ | ✅ | ✅ | ✅ | ✅ | — no video | ✅ |
| TRACKS-2 audio labels | ⚠️ Media3's own menu names them | ✅ | ✅ | ✅ | — mpv's | — | ✅ |
| TRACKS-3 subtitle labels | ⚠️ Media3's | ✅ | ✅ (Forced / SDH from the track's name: VLC has no flags) | ✅ | — mpv's | — | ⚠️ no forced flag; DVD bitmap tracks listed but not drawn; Blu-ray (PGS) tracks not listed at all (Jurassic World Rebirth) |
| TRACKS-5 best audio | ✅ | ✅ | ✅ | ✅ | — mpv picks | — | ✅ |
| TRACKS-6 subtitle language | ✅ (Media3's forced flag) | ✅ (the same) | ✅ (forced from the track's name) | ✅ (mpv's forced flag) | — mpv picks | — | ⚠️ the first track in the language (no forced flag) |
| TRACKS-7 only the viewer's picks | ✅ | ✅ (own pickers) | ✅ | ✅ | — | — | ✅ |
| TRACKS-10 saved, both players | ✅ | ✅ | ✅ | ✅ | — | — | ✅ |
| TRACKS-11 reopening keeps tracks | — the player follows URLs itself | — | — | ✅ | — | — | — |

Known gaps: tofm hands video to mpv, which chooses for itself.
