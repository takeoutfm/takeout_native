# Library and browsing

What the server's library offers and how the apps show it: home, artists, releases, movies
and TV, search, favorites, playlists, activity, and browsing offline. Design:
[../design/library.md](../design/library.md).

## The library

- **LIB-1** Which sections exist comes from the server's library index (`/api/index`): music,
  movies, TV, podcasts, live channels; an app shows only what the library has.
- **LIB-2** The index is kept on the device and refreshed at start, on returning to the
  foreground, on sign-in and from Home (Reload).
- **LIB-3** Recommendation sets the server offers are shown as lists (the TV gives each a tab).

## Music

- **LIB-4** Home: Recently Added and New Releases as cover grids.
- **LIB-5** Artists A–Z, by artist type where the server has types.
- **LIB-6** An artist: Shuffle and Radio mixes, releases, singles, popular tracks (a
  few at first, Show More for the rest, on the phone and Mac/iOS), similar artists; favorite the
  artist. No Popular mix button: the popular tracks below play from their list. The artist's
  actions are one row, in this order: Shuffle, Radio, Setlists, Want List; those that don't fit
  go in a ⋯ menu at its end, so the row never wraps and more can be added. Where it's a row of
  buttons (the phone, Mac/iOS): more buttons beat icons, so when dropping their icons lets more
  fit (a 360 dp phone: Shuffle, Radio and Setlists rather than two), they show text only; and
  the buttons shown share out the room left, filling the row edge to edge (the ⋯ menu keeps its
  icons). ♥ (favorite) sits in
  the header beside the name. Headed by the artist's background image full width (else their photo; on Mac/iOS, else
  an album cover blurred), the name over its foot, shown once: on a phone the bar's title fades in
  only once the header has scrolled away. A header's picture is **never cropped**: the whole image,
  fitted to the header, over a blurred, dimmed copy of itself filling the rest (its sides faded
  into it). A fixed crop (top or centre) cut off heads whenever the window and the picture were
  different shapes, or the faces sat low in it. This is for the desktop apps and the web UI, whose
  windows take any shape; a phone's and the TV's headers
  are the picture's own shape (16:9), so they show it whole as they are.
- **LIB-16** An artist's **Want List** (`/api/artists/{id}/wantlist`): the official studio albums
  the library doesn't have (the server's choice: an ASIN and a release country it's set for),
  each with links to look for it: Amazon and CamelCamelCamel (when there's an ASIN),
  MusicBrainz, a web search. Reached from the artist page's action row (LIB-6; in its ⋯ menu where
  it doesn't fit, as on a phone), in tofm with the artist's other actions.
- **LIB-17** An artist's **Setlists**, concerts from setlist.fm matched to the library, when the
  index has `HasSetlists` and the artist a MusicBrainz id (reached like the Want List, before it
  in the action row; on the iPhone, in its ⋯ menu):
  - the artist's shows, newest first (`/api/artists/{id}/setlists`, 20 a page): each one's date,
    venue, city · state · country, tour, and how many of its songs are in the library ("No songs
    yet" for a show to come). A search by city, venue and year (on a phone, its fields hidden until
    a search button shows them, a search done showing as a chip to change or clear) (tofm: one line, "Tampa
    2024" or "venue:Red Rocks"). More pages load only when asked for: setlist.fm has a daily limit;
  - a show (`/api/setlists/{id}`): its songs in order, numbered as setlist.fm does, each encore
    under its heading, a cover's original artist, setlist.fm's notes. A song in the library is
    a row per track (a medley has several) that plays the show from there; tape and songs not
    in the library are shown greyed and don't play. Play plays them all
    (`/api/setlists/{id}/playlist`);
  - the **Tour Setlist** (`/api/artists/{id}/tour`, from the shows list): what the current tour
    usually plays (songs at half or more of its recent shows, with how many played each), and
    Play (`/api/artists/{id}/tour/playlist`); "No recent shows with setlists" on a 404;
  - a show's and the Tour Setlist's page show no artist picture (no header image, no photo):
    the page is the show, and the title, its lines and the songs start at the top;
  - setlist.fm credited with a link to the source (the show, else the artist's setlists, else
    the site); a 502 says setlist.fm is unavailable, a 400 to check the search.
- **LIB-7** A release: tracks by disc, play and shuffle, download, similar releases. A
  release of more than one disc heads each disc "Disc N", with the disc's own name where it
  has one ("Disc 2: Tyr"), as the web UI does: a compilation's discs are often the
  original albums. The name is the track's `MediaTitle`.
- **LIB-18** A compilation's **albums**, as the web UI shows them (server 0.34: the release
  view's `Albums`, the discs sync matched to the artist's albums; design:
  [compilation-albums.md](../design/compilation-albums.md)):
  - an **Albums** row after the header: each album's cover (its own, else the
    compilation's), name and year; selecting one opens **the album's page** (below; until an
    app has it, selecting one plays the album). The matched release usually isn't in the library, so the
    page is made from the compilation's discs, not the release;
  - **the album's page** (every app with the Albums row): its cover, name and year, the artist, "From *Anno Domini:
    1989–1995*", **Play**, **Shuffle**, **Add to queue** and **Download** (not on the TV, which has no downloads), and its tracks
    ("Disc 1 of 2" headings when it spans several discs). Its download is a group of its own
    on the Downloads page, named and covered as the album. The card's menu (right-click, long
    press) plays, shuffles or queues the album without opening it;
  - under the disc heading of an album's first disc, its name and year (and "disc 1 of 2"
    when it spans several); under its later discs which disc of it they are. No buttons there:
    the album's card opens it and its menu plays, shuffles or queues it. A disc whose title is the album's (ignoring case,
    a trailing "(…)" or "[…]" and a trailing disc number, "CD1"), or that has no title, says it once, in the heading:
    "Disc 2: Desperado · 1973", "Disc 2: Tyr (2024 remaster) · 1990", "Disc 4: Long Road Out of
    Eden · disc 2 of 2"; a differently titled disc keeps the album's line under it;
  - **Play disc** only on a disc that isn't part of an album (it has no card); an album's
    discs play from its card and page;
  - a track plays on to the end of its album, or of its disc when that isn't one, not into
    the next;
  - a release without `Albums` (any other release, or an older server) is as LIB-7 says.
- **LIB-8** Favorites: tracks (♥ on any track), artists, and favorite artists' tracks as a
  queue.

## Movies and TV

- **LIB-9** Movies and TV shows as poster grids (recently added, new releases, by genre);
  Continue Watching, where a screen for movies lists only movies and one for TV shows only
  episodes.
- **LIB-10** A title: facts, its whole description (where it's cut short, selecting it shows
  the rest), cast and crew (directors first), Play / Resume / Start over, "N min left",
  related titles; a series' seasons and episodes.
- **LIB-11** A person: their photo (TMDB `profile_path`; a person icon when there is none),
  life and biography, then what they starred in, directed and wrote.

## Search, playlists, activity

- **LIB-12** Search across artists, releases, tracks, stations, movies, series and episodes,
  with the server's query syntax (`artist:name`, `guitar:person`).
- **LIB-13** Playlists: list and play; create, add a track, remove a track, delete (asking
  first). Shown as covers: Favorite Tracks first, then each playlist as a mosaic of its first
  four albums' covers; a playlist's page has an album's header (the mosaic, name, track count,
  Play / Shuffle / Download).
- **LIB-14** Activity: the server's play stats by period (recent, this and last week and
  month, …) for artists, releases and tracks. A track shows its own artist (on a compilation,
  not "Various Artists"), and the server counts a compilation's plays for each track's artist.
  Such an artist may not be in the library: it shows by name and opens nothing.

## Offline

- **LIB-15** Without the server, what was browsed before shows from the device (the last
  response kept for each page); recent library responses are reused for a while (an hour;
  podcast episode lists 15 minutes) until Reload or an edit. Progress, activity, favorites,
  playlists and search always ask the server.

## Status

| Rule | Phone | TV | Watch | Mac/iOS | Linux | tofm | Samsung TV |
|---|---|---|---|---|---|---|---|
| LIB-1/2 index | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| LIB-3 recommendation lists | ✅ | ✅ tabs | — | ✅ rows on Watch (not yet seen: this server has none) | ✅ rows on Watch (not yet seen: the same) | ✅ a Recommended section (the same) | ✅ sections |
| LIB-4–7 music browsing | ✅ | ✅ | ⚠️ albums, artists, playlists only | ✅ | ✅ | ✅ | ✅ |
| LIB-7 disc names on multi-disc releases | ✅ | ✅ | — (no disc headings) | ✅ (seen on the iPhone simulator: Legacy) | ✅ | ✅ | ✅ |
| LIB-18 a compilation's albums | ✅ (seen: Anno Domini; an album plays its own tracks with its own cover) | ✅ Play disc on a disc outside an album (seen on the Chromecast) | — (no disc headings) | ✅ (seen on the iPhone simulator: Anno Domini, Legacy; the quieter headings in Legacy: no buttons on its albums' discs, Long Road Out of Eden's two included; the same on the Mac) | ✅ (seen) | ✅ Albums rows (Enter opens, `a` adds), Play disc on a disc outside an album (seen) | ✅ Albums row, headings (seen on the Frame: Anno Domini, Legacy); Play disc on a disc outside an album not yet seen (none on takeout.fm) |
| LIB-18 the album's page, its download | ✅ (the emulator: Desperado, Long Road Out of Eden's two discs, the card's long-press menu; Download on the phone) | ✅ no Download; Play and Artist, as its other albums (seen on the Chromecast) | — | ✅ (the iPhone simulator: Tyr and Long Road Out of Eden's two discs, Tyr downloaded as its own group; the Mac: Desperado from Legacy's card, "From Legacy" under its year) | ✅ (seen) | ✅ Enter opens it, `a` adds it (seen) | ✅ no Download; the card's long press plays, shuffles or queues it (seen: Tyr) |
| LIB-6 favorite artist | ✅ | ✅ | ❌ | ✅ | ✅ | ✅ | ✅ |
| LIB-6 one action row, ⋯ for the rest; ♥ in the header; no Popular mix | ✅ | — | — | ✅ | ✅ (the toolbar's actions, ♥ on the header) | ✅ (rows: ♥, then the actions in order) | — |
| LIB-6 action row: text only when that fits more; buttons fill the row | ✅ | — | — | ✅ (the iPhone 17 Pro: all four, text only; the Mac: icons, filling the row) | — (Kirigami's toolbar) | — | — |
| LIB-6 artist header never cropped | ✅ 16:9, the picture's shape | ✅ | — | ✅ | ✅ (`HeroImage`) | — | ✅ |
| LIB-8 favorite tracks | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| LIB-8 favorite artists list | ✅ (the Artists tab's Favorites view) | ✅ | ❌ | ✅ | ✅ | ✅ | ✅ |
| LIB-16 Want List | ✅ (the artist's action row) | — (not needed on the TV) | — | ✅ (the artist's action row) | ✅ (the artist's actions) | ✅ (Enter opens a link, → lists them) | — |
| LIB-17 setlists | ✅ | — (not needed on the TV) | — | ✅ (seen on the Mac and iPhone) | ✅ | ✅ | — |
| LIB-17 setlist pages without an artist picture | ✅ | — | — | ✅ | ✅ | — | — |
| LIB-9–11 movies and TV | ✅ | ✅ | — no video | ✅ | ✅ | ⚠️ no person pages | ✅ |
| LIB-12 search | ✅ | ✅ (movies and shows first, then music) | — deferred (not useful on a watch) | ✅ | ✅ | ✅ | ✅ (video first, then music) |
| LIB-13 playlists: create, add | ✅ | ✅ (a track's long press) | — deferred (not useful on a watch) | ✅ | ✅ | ✅ (+ on a track) | — deferred |
| LIB-13 playlists: remove, delete | ✅ | ✅ | — deferred (not useful on a watch) | ✅ | ✅ | ✅ (D on a track) | — deferred |
| LIB-13 playlists as covers | ✅ | ✅ | — deferred (not useful on a watch) | ✅ | ✅ | — text | ✅ (read only) |
| LIB-14 activity | ✅ | ✅ (a music tab) | — deferred (not useful on a watch) | ✅ | ✅ | ✅ | — deferred |
| LIB-14 artists not in the library open nothing | ✅ | ✅ | — | ✅ (seen on the Mac and iPhone; artists without a picture get the placeholder) | ✅ | ✅ | — deferred |
| LIB-15 offline browsing | ✅ | — streams, online only | ✅ | ✅ | ✅ | ✅ | — streams, online only |

Not done anywhere: the artist page's Tracks Like This.
