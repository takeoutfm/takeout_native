# Albums in compilations — plan

**Status: server and web built (server 0.34.0); the apps show a compilation's albums as the
web does (LIB-18 in [../requirements/library.md](../requirements/library.md)), not yet seen
against a server with `Albums`.** Android Auto opens a compilation to Play all and its albums (PLAT-1).
An album's own page and downloading one album: built in every app with the Albums row
(below; the TV's without Download); the watch has no Albums row yet.

A compilation such as Black Sabbath's *Anno Domini: 1989–1995*, the Eagles' *Legacy*, *The
Beatles in Mono* or Dire Straits' *The Studio Albums 1978–1991* is often a set of original
albums, one per disc (or two). Today the apps show it as one long release with "Disc N: name"
headings (LIB-7). The idea: **unpacking a compilation yields albums** that can be browsed and
played like individual releases, with the original album's name, year and cover.

## Decisions so far

- **Terms**: "compilation", as MusicBrainz says (release group type *Album + Compilation*);
  not "box set" (MusicBrainz has no such type; *Box* is only a packaging). Unpacking a
  compilation yields **albums**.
- **No made-up releases**: the server doesn't create release rows for the albums. Each album
  is a view over the compilation's discs, pointing at the real stored release it matched.
- **Start with the smallest step**, use case 1 (below): play, browse and download one album
  from a compilation. Albums are found during sync, stored as links between real releases,
  and returned in one additive field on the release view. Search, artist pages, the Want
  List and history come later, if at all.
- **Unpacking is by disc**: an album is a whole disc, or a run of same-named discs. Several
  albums on one disc (My Bloody Valentine's *EPs 1988–1991*, four EPs on disc 1) stay in the
  compilation.
- **Sync replaces each compilation's rows** as it recomputes it (no artist column), then drops
  rows for compilations no longer owned.
- **Only compilations are unpacked**: releases stored with `SecondaryType = 'Compilation'`.
  A compilation that is also a soundtrack is stored as `Soundtrack` (the server keeps one
  secondary type, preferring Soundtrack) and is skipped: those aren't a set of albums.
- **A disc can be any album or EP**: what it matches is decided by name and exact track
  count, not by the kind of release. So a disc can be an EP (*Feedback*), a compilation
  album of its own (Queen's *Greatest Hits II*) or a remix album (Kraftwerk's *The Mix*).
  Decided 2026-12-13 after checking a large library: allowing them added 11 matches, all
  right, and changed none.
- **Covers come from the release's artwork flags**, like any release in a list: the API sends
  the matched release, not an image URL.

## Which discs are albums: the rule

Built in `internal/music/compilation.go`. It uses only what sync already stores: every
release by the artist with its media (each disc's name, format and track count), `Status`,
`Type` / `SecondaryType` and the group name. First tested on MusicBrainz's data with
[compilation-albums-check.py](compilation-albums-check.py) (an earlier version of the rule),
then tuned on a large library (below).

1. **Which releases**: `SecondaryType = 'Compilation'`, more than one disc, tracks in the
   library. Anything else has no albums (and costs no matching).
2. **Which discs**: those with a name, and not DVD, DVD-Audio or VHS. Sync already leaves out
   DVD-Video and Blu-ray. A 5.1 DVD-Audio disc of an album (Rush's *Sector* sets) would
   otherwise join its CD in a run and match nothing.
3. **Names**: lowercase, fold accents and look-alike letters, "&" as "and", no punctuation or
   spaces (the setlist matcher's `normalizeTitle`); strip disc markers ("(1)", "CD2",
   "Disc 2") and anything in parentheses ("(2024 remaster)", "(2024 Tony Iommi remix)"), and
   a leading "The".
4. **Candidates**: the artist's releases of type `Album` or `EP`, any secondary type, whose
   release group has an **official** release, and not the compilation's own group. Every
   stored release counts, owned or not.
5. **Matching a name**, the first of these that matches any album decides: the group's name;
   a release's own name (German groups *Die Mensch·Maschine* and *Computerwelt* have English
   releases *The Man·Machine* and *Computer World*; Ministry's *ΚΕΦΑΛΗΞΘ* has *Psalm 69*);
   then, for names of 8 or more letters, the group's name with **one** letter wrong ("Technical
   Ecstacy", "Millenium Concert"; two letters let "Mono Masters" match the bootleg *More
   Masters*); then a release's name with one letter wrong. The group's name comes first because
   a release can be filed under the wrong group (a Japanese *The Last In Line* under *Holy
   Diver*).
6. **Track count, exact**: the disc's track count must equal a disc or a release total of some
   release of the album — or exactly **twice** one (mono and stereo on one disc: *Help!*,
   *Rubber Soul* in Mono, 28 = 2 × 14). No tolerance: ±1 let Legacy's mislabelled "Hell
   Freezes Over" (9 tracks; really *Long Road Out of Eden* disc 2) through.
7. **Consecutive discs with the same name are one album**, matched on their total:
   *Long Road Out of Eden* (CD1/CD2), *The Beatles* (the White Album), *Aluminum Tunes*.
8. **Several albums**: prefer the one with no secondary type (studio), then one with a date,
   then the earliest ("Eagles" is the 1972 album and a 1996 live album).
9. **The release**: among the album's releases whose counts fit, prefer one whose whole track
   count is the disc's (the 10-track *Eagles*, not a 20-track deluxe where one disc matched;
   *Rubber Soul* 14, not the 68-track Super Deluxe), then one with the disc's own name
   (*Radio-Activity*, not *Radio-Aktivität*). Sync's `pickRelease` chooses among those, as it
   does for the library's own tracks: official, with artwork, no disambiguation, preferred
   countries and formats.

### Results on a large library (2026-12-13)

A copy of a large test library (156,038 releases; 62 owned multi-disc compilations): **19
compilations unpack into 100 albums**, no wrong matches, in under 4 seconds. The other 43
are mostly greatest-hits and rarities sets, with no album discs.

| Compilation | Albums | Stays in the compilation (correctly) |
|---|---|---|
| Black Sabbath – Anno Domini: 1989–1995 | 4 of 4 discs | — |
| Dire Straits – The Studio Albums 1978–1991 | 6 of 6 | — |
| ZZ Top – The Complete Studio Albums 1970–1990 | 10 of 10 | — |
| Dio – 5 Classic Albums | 5 of 5 | — |
| The Cars – Original Album Series | 5 of 5 | — |
| Ministry – Original Album Series | 5 of 5 | — |
| Kraftwerk – The Catalogue | 8 of 8 | — |
| Eagles – Legacy | 12 discs, 11 albums | — (*Singles & B-Sides* is a release of its own) |
| The Beatles – The Beatles in Mono | 13 discs, 11 albums | — (*Mono Masters* is a release of its own) |
| Queen – Greatest Hits I, II & III | 3 of 3 | — |
| Rush – The Studio Albums 1989–2007 | 7 of 7 | — |
| Rush – Sector 1, 2, 3 | all CDs | the 5.1 DVD-Audio discs |
| Stereolab – Switched On Volumes 1–3 | 4 discs, 3 albums | — |
| Gary Numan – Asylum 2; Tubeway Army – Asylum 1 | 2 and 2 | discs with bonus tracks |
| Radiohead – KID A MNESIA | 2 of 3 | *Kid Amnesiae* (not a release) |
| Tones on Tail – Everything! | 1 of 2 | an unnamed disc |

Missed, wrongly but safely (the disc stays in the compilation), from the first MusicBrainz
check: Black Box's 6-track "Black Sabbath" (no release of the album has 6), and "The End:
Live in Birmingham" vs the live album *The End* (a subtitle after a colon; maybe also try the
name before ": ").

## The server (built)

The albums are worked out during sync and stored as links between real releases; the release
view only reads them.

**Design choice (the user's): do the work during sync, not at request time.** Sync happens
infrequently, so it's fine for it to take a bit longer; requests should do as little as
possible. It also lets the matches be checked across the whole library with SQL.

### The table

```go
// model/music.go
type CompilationAlbum struct {
	gorm.Model
	REID      string `gorm:"index:idx_compilation_albums_re_id"` // the compilation
	Disc      int    // first disc in the compilation
	DiscCount int    // discs it spans: 2 for Long Road Out of Eden
	AlbumREID string // the matched release
}
```

### The sync step

`syncCompilationsFor(artists)` in `internal/music/compilation.go`, run after the release sync
and the track-to-release fixes (it needs to know which compilations the user owns), before
popular, similar and artwork. For each owned compilation it deletes the compilation's rows and
inserts its matches; at the end it drops rows for compilations no longer owned.

- `SyncOptions.Compilations` (on in a normal sync; `NewSyncCompilations()` alone), and a
  `compilations` job to rerun it alone after the rule is tuned. A sync since a time does only the artists that changed.
- The candidates are two queries per compilation (releases, and their media joined to
  releases), with one shared filter.
- Matched releases join the artwork check (`releasesWithoutArtwork`), which fills in
  `OtherArtwork` and `GroupArtwork` (falling back to the release group's art), and the cover
  prefetch (`syncCoversFor`).

### The release view

`GET /api/releases/{id}` gains, for a compilation with albums (additive; older apps ignore it):

```go
// view/model.go
type Release struct {
	...
	Background string
	Albums     []CompilationAlbum `json:",omitempty"` // albums within a compilation
}

type CompilationAlbum struct {
	Disc      int // first disc in the compilation
	DiscCount int
	Release   model.Release // the matched release: Name, Date, RGID, Type, artwork flags…
}
```

- No image URL: like any release in a list, the cover comes from the release's artwork flags
  (`TakeoutPaths.releaseCoverPath` in `:shared`, `music.Cover` on the server); where that's
  empty, use the compilation's cover.
- The name to show is `Release.Name`, the year `Release.Date` (the group's first release).
- Only multi-disc compilations query the table; other releases (and the playlist and web views
  built from the same view) cost nothing. No route change: the commented routes
  `/api/releases/{id}/discs/{disc}` in `server.go` aren't needed for this step.
- The web UI's release page shows an **Albums** row (a tile plays the album) and, on each
  album's first disc heading, its name, year, Play, Shuffle and Add to queue. Each album's
  tracks are a list of their own, so a track plays on to the end of its album. It plays
  through a new playlist ref, `/music/releases/{id}/discs/{disc}/tracks` or
  `.../discs/{first}-{last}/tracks`.

### An album's cover on its tracks (built, after 0.34.0; not yet released)

**The problem.** Every playlist the server makes gives a track the cover of its own release
(`trackEntry` → `ctx.TrackImage(t)` → `music.TrackCover(t)`, cached by the track's REID), and
a compilation's tracks belong to the compilation. So playing an album from a compilation
showed the compilation's cover in the player, on the web and in the apps' Play all; the apps'
`discsQueue` worked around it for an album played on its own.

**As built** (`internal/server/resolve.go`): a track on an album's discs gets that album's
cover, else the compilation's as before. Nothing else about the entry changes: `Album` stays
the compilation's track title (e.g. "Tyr (2024 remaster) (Anno Domini: 1989–1995)"), and the
playlist's own image stays the compilation's.

- `albumCover(a)`: `music.CoverSmall` of the album's release when it has front or other
  artwork, else "" (the compilation's cover stands in). Like any release cover, that's the
  release group's image when the release has group artwork. Never `music.TrackCover`: it
  caches by the track's REID, which is the compilation's.
- `albumImages(albums)`: disc → cover for each album with a cover of its own, every disc of a
  multi-disc album included.
- `addCompilationTrackEntries(ctx, albums, tracks, entries)`: `addTrackEntries` with the
  album's cover swapped in by `t.DiscNum`.
- **The caller decides**: each of the three places that list a release's tracks calls
  `addCompilationTrackEntries` when the release has albums and plain `addTrackEntries`
  otherwise, so other releases take exactly the path they always did:
  - `ResolveReleasePlaylist` (`GET /api/releases/{id}/playlist`): the view's `Albums`, no
    extra query.
  - `resolveReleaseRef` (`/music/releases/{id}/tracks`): the view it builds already.
  - `resolveReleaseDiscsRef` (`/music/releases/{id}/discs/…/tracks`):
    `compilationAlbums(ctx.Music(), release)`, one query that only a multi-disc compilation
    makes.
- The web's `albumcover` template function uses `albumCover` too, so a tile and its tracks
  can't disagree.

**What it changes.**

- Web: playing an album, a disc, or the whole compilation shows each album's cover as it
  plays; the queue too.
- Apps: their queues come from `/api/releases/{id}/playlist`, so they get the covers from the
  server with no app change, whole compilation included. Their own swap in `discsQueue` sets
  the same URL; it stays for 0.34 servers and can go once the apps require the release after
  this one.
- Recently Played, the lock screen, Android Auto and the watch show what the queue says, so
  they follow.
- Not changed: a track listed elsewhere (search, Popular, Activity, Recent Tracks) still shows
  its own release's cover; that would need a disc lookup per track.
- No new route: the commented `GET /api/releases/{id}/discs/…/playlist` would only save the
  apps' second request.

Checked on a dev server: *Anno Domini*'s playlist gives discs 1–4 the covers of *Headless
Cross*, *Tyr*, *Cross Purposes* and *Forbidden*, the same as their tiles; *Switched On
Volumes 1-3* changes cover at discs 1, 2 and 3 (*Aluminum Tunes*, discs 3–4).

**Tests** (`internal/server/resolve_test.go`): `TestAlbumImages` over albums with a front
cover, other artwork, none, and a two-disc album, and no albums (nil);
`TestCompilationTemplateFuncs` for the tiles; `TestResolveReleaseRef` and
`TestResolveReleaseDiscsRef` unchanged.

### Tests

`internal/music/compilation_test.go`: names, one-letter matches, and a table test over stored
releases — Anno Domini (the 9-track *TYR* over a reissue), Legacy (the studio *Eagles* over
the live one and a deluxe, *Long Road Out of Eden* as two discs, the mislabelled disc),
The Beatles in Mono (mono + stereo, the bootleg *More Masters*), a DVD-Audio disc, German
group names, a misfiled release, an EP and compilation albums; plus the sync step (rows
replaced, unowned dropped, artwork and covers).

## The apps

As built (LIB-18): `AlbumDetails.albums` (`CompilationAlbum`: first disc, disc count, the
matched release as an `Album`, its cover the compilation's when it has none) and
`TakeoutMusicRepository.discsQueue(albumId, firstDisc, lastDisc, startIndex, title)`: the
album's playlist filtered to the tracks on those discs (by ETag, from the release view),
titled by the matching compilation album, each track showing that album's own cover (the
server's `/img/mb/re/<release>/front`, as on its tile; the compilation's when it has none: a
0.34 server's playlist gives every track the compilation's; later servers send the album's), with no `location` so Recently Played replays the
slice, not the whole compilation. The apps play an album, a disc, or a track to the end of its
album with it; the TV's queue ref is `discs:<album>:<first>:<last>:<start>`. On the
compilation's page a disc heading has no buttons once the album has its own page and card
menu (too busy, and the card does more): only Play disc, on a disc that isn't part of an
album. The plan as it
was:

- `:shared`: `ApiRelease…` gains `Albums` (`ApiCompilationAlbum`: disc, disc count, the
  release); `AlbumDetails` gains `albums: List<CompilationAlbum>` (name, year, cover from the
  release's artwork flags else the compilation's, first disc, disc count). An album's tracks
  are the compilation's tracks on its discs, so **playing, shuffling and downloading one**
  needs no server call: a queue of that slice (like `albumQueue`, with a disc range). Its id
  could be `<album id>:d<disc>`.
- **The compilation's page** (phone, TV, Mac/iOS, Linux, tofm): Play / Shuffle (all of it),
  then an **Albums** row of covers (name and year), then the tracks with their disc headings
  as now. An album opens a page like an album's: its cover, name and year, its tracks, Play /
  Shuffle / Download, "from *Legacy*" back to the compilation.
- **Android Auto** (`TakeoutBrowseTree`): a compilation with albums becomes browsable and
  playable: tapping plays it all; opening it lists Play all, then each album (playable).
- **Watch**: the compilation opens to its albums.

### An album's page and its download (Mac/iOS)

Built in `apple/TakeoutFM/AlbumViews.swift` (`CompilationAlbumView`, `Route.compilationAlbum`),
with nothing new in `:shared`:

- A card in the compilation's Albums row opens the page (its menu still plays, shuffles or
  queues the album). The page loads the compilation's `AlbumDetails` and keeps the tracks on
  the album's discs; an album a later sync no longer finds there shows "Couldn't load this".
- Play, Shuffle, Add to Queue and a track play `discsQueue`.
- **Download** downloads `discsQueue`'s items (each with the album's cover) as the group
  `<album id>/discs/<first>-<last>`, titled with the album's name: a group of its own on the
  Downloads page, apart from the compilation's (`/api/releases/<id>/playlist`) and from any
  other queue titled the same (`title:<name>`). The Download button shows the state of the
  album's tracks, whichever group they were downloaded in.
- "From *Legacy*" is text, not a link: the page opens only from the compilation, so Back goes
  there, and a List row's link to a page already in the stack shows as selected.

**The phone** (built): `CompilationAlbumScreen.kt`, `CompilationAlbumRoute(id, disc)`, the
same page and long-press menu (`AlbumShelf`'s `menu`); `MainViewModel.downloadDiscs` downloads
the group `<album id>/discs/<first>-<last>` titled with the album's name.

**Linux** (built): `CompilationAlbumPage.qml`, opened by a tile in the compilation's Albums
row; the tile's right-click (or Menu key) menu plays, shuffles or queues it. Download sets the
queue's `location` to the group key before `downloadQueue`.

**tofm** (built): `Tofm::compilationAlbumPage`; Enter on an Albums row opens it, `a` adds the
album. `downloadCall` takes the group key.

**The TV** (built): `CompilationAlbumScreen` in `AlbumScreen.kt`, route
`CompilationAlbum/{albumId}/{disc}`: the album screen's header (its cover, name, artist, year,
track count and "From …") with Play and Artist, as its other albums, and the tracks. No
Download (the TV has no downloads) and no card menu (its other album cards have none).

## Use cases

1. Play one album from a compilation ("I want to hear Tyr") — **chosen: the smallest step**.
2. Find it without knowing it's in a compilation: "play Tyr" by voice, search, the artist
   page — needs search and the artist view to know these albums (the server, beyond the
   release view; then routes like `/discs/{disc}` matter).
3. Browse the compilation as a shelf of albums — the smallest step.
4. Android Auto: a few taps to one album — the smallest step.
5. Download one album for offline — the smallest step.
6. History and stats say "Tyr", not "Anno Domini" — the deepest change; last, if ever.
7. The Want List doesn't list *TYR* as missing when it's in a compilation — server only.

## Next steps

1. ~~Server: the table, the sync step and its test, the `Albums` field~~ — released in 0.34.0.
2. ~~Shared: the field and the disc-range queue (`discsQueue`), tests in `commonTest`~~ —
   built. Download of a slice: not yet.
3. ~~The apps' compilation page, as the web's: the Albums row, Play / Shuffle / Add to queue
   per album, Play disc, a track playing to the end of its album; LIB-18 and `server-api.md`~~
   — built (the TV has Play and Play disc only, as its albums have no Shuffle). Android Auto
   — built: a compilation (`Album.compilation`: secondary type Compilation, more than one disc)
   is a folder, `compilation:<album id>`, of Play all, then each album and each disc that isn't
   one, as `play:discs:<album id>:<first>:<last>`. Not yet: the watch.
4. ~~The web UI's release page shows the albums~~ — released in 0.34.0.
5. ~~Server: an album's cover on its tracks in a compilation's playlists~~ — built, not yet
   released (after 0.34.0).
6. ~~**An album's own page and its download in every app**~~ — built (above; the TV
   without Download).
