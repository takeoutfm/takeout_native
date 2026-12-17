import { useEffect, useRef, useState } from "preact/hooks";
import { core, useWatch } from "./core";
import { current, focusFirst, topScope } from "./focus";
import { onBack, onEdge, onKey } from "./keys";
import { exitApp } from "./platform";
import { usePages, type Page as PageInfo } from "./nav";
import { Details } from "./screens/Details";
import { Home } from "./screens/Home";
import { AlbumPage, ArtistPage, CompilationAlbumPage, MusicSection, PlaylistPage } from "./screens/Music";
import { StationPage } from "./screens/Station";
import { NowPlaying } from "./screens/NowPlaying";
import { Live } from "./screens/Live";
import { LivePlayer } from "./screens/LivePlayer";
import { EpisodePage, PodcastPage, PodcastsSection } from "./screens/Podcasts";
import { music } from "./player/music";
import { MiniPlayer, musicKey } from "./ui/MiniPlayer";
import { Favorites, GenrePage, Movies, Recommendation, Search, Shows } from "./screens/Library";
import { Person } from "./screens/Person";
import { Player } from "./screens/Player";
import { Profile } from "./screens/Profile";
import { SignIn } from "./screens/SignIn";
import type { LibraryIndex, SessionInfo } from "./types";
import { Page } from "./ui/Page";
import { SideMenu, type Section } from "./ui/SideMenu";

const profile: Section = { id: "profile", label: "Profile", icon: "profile" };

/**
 * The menu's sections, by what the library has (as the Android TV app's tabs: tv.md, "Library
 * index"): Movies only with movies, Shows only with shows, one per recommendation set.
 */
function sectionsOf(library: LibraryIndex | null | undefined): Section[] {
  const s: Section[] = [
    { id: "search", label: "Search", icon: "search" },
    { id: "home", label: "Home", icon: "home" },
  ];
  if (library?.hasMovies) s.push({ id: "movies", label: "Movies", icon: "movies" });
  if (library?.hasShows) s.push({ id: "shows", label: "Shows", icon: "shows" });
  if (library?.hasMovies || library?.hasShows) s.push({ id: "favorites", label: "Favorites", icon: "favorite" });
  if (library?.hasMusic) s.push({ id: "music", label: "Music", icon: "music" });
  if (library?.hasPodcasts) s.push({ id: "podcasts", label: "Podcasts", icon: "podcasts" });
  if (library?.hasGuide) s.push({ id: "live", label: "Live", icon: "live" });
  library?.recommendations.forEach((r, i) => s.push({ id: `recommend-${i}`, label: r.Name, icon: "star" }));
  return s;
}

export function App() {
  const session = useWatch<SessionInfo>("session");
  const signedOut = session?.signedIn === false;
  useEffect(() => {
    if (signedOut) music.stop(); // signing out stops the music
  }, [signedOut]);
  if (!session) return <div class="starting" />;
  if (!session.signedIn) return <SignIn />;
  return <Shell session={session} />;
}

function Shell({ session }: { session: SessionInfo }) {
  const library = useWatch<LibraryIndex | null>("library");
  const [section, setSection] = useState("home");
  const [menuOpen, setMenuOpen] = useState(false);
  const sections = sectionsOf(library);
  const pages = usePages();

  // The library: saved, so the menu is right at once, then refreshed (tv.md: on launch, and on
  // coming back if older than 30 s).
  useEffect(() => {
    void core.call("refreshLibrary", { maxAgeMs: 0 }).catch(() => {});
    const seen = () => {
      if (document.hidden) core.flush();
      else void core.call("refreshLibrary", { maxAgeMs: 30_000 }).catch(() => {});
    };
    document.addEventListener("visibilitychange", seen);
    return () => document.removeEventListener("visibilitychange", seen);
  }, []);

  // A section the library no longer has: back to Home.
  useEffect(() => {
    if (library && section !== "profile" && !sections.some((s) => s.id === section)) setSection("home");
  }, [library]);

  // Left from the page's first column opens the menu; Back opens it, and from the menu goes
  // Home, then leaves the app. Registered once, so a dialog's Back (newer) comes first; the
  // state is read through a ref.
  const state = useRef({ menuOpen, section });
  state.current = { menuOpen, section };
  useEffect(() => {
    onEdge((direction) => {
      const open = state.current.menuOpen;
      // At a dialog's edge nothing happens; the menu's own scope is the nav.
      const top = topScope();
      if (top && !top.classList.contains("menu")) return;
      // Left at the edge, or any arrow on a page with nothing to focus.
      if (!open && (direction === "left" || !current())) setMenuOpen(true);
      else if (open && direction === "right") setMenuOpen(false);
    });
    onKey(musicKey);
    return onBack(() => {
      if (!state.current.menuOpen) setMenuOpen(true);
      else if (state.current.section !== "home") pick("home");
      else exitApp();
      return true;
    });
  }, []);

  // A section's first focusable once there is one (rows arrive after the page draws), and
  // again whenever what had focus goes (a row redrawn), while the section is what's in front.
  useEffect(() => {
    const page = document.getElementById("content");
    if (menuOpen || !page) return;
    const refocus = () => {
      if (!topScope() && !current()) focusFirst(page);
    };
    refocus();
    const watcher = new MutationObserver(refocus);
    watcher.observe(page, { childList: true, subtree: true });
    return () => watcher.disconnect();
  }, [section, menuOpen]);

  function pick(id: string) {
    setSection(id);
    setMenuOpen(false);
  }

  return (
    <>
      <div class={`shell${menuOpen ? " menu-open" : ""}${pages.length > 0 ? " covered" : ""}`}>
        <SideMenu sections={sections} profile={profile} current={section} open={menuOpen} onPick={pick} />
        <main id="content" key={section} data-remember>
          {page(section, session, library)}
          <MiniPlayer />
        </main>
      </div>
      {pages.map((p, i) => (
        <Page key={i} top={i === pages.length - 1} class={p.kind}>
          {opened(p)}
        </Page>
      ))}
    </>
  );
}

function page(section: string, session: SessionInfo, library: LibraryIndex | null | undefined) {
  if (section === "profile") return <Profile session={session} />;
  if (section === "home") {
    if (!library) return <div class="screen" />;
    return <Home library={library} />;
  }
  if (section === "music") return <MusicSection hasPlaylists={!!library?.hasPlaylists} />;
  if (section === "podcasts") return <PodcastsSection />;
  if (section === "live") return <Live />;
  if (section === "search") return <Search />;
  if (section === "movies") return <Movies />;
  if (section === "shows") return <Shows />;
  if (section === "favorites") return <Favorites />;
  if (section.startsWith("recommend-")) {
    const i = Number(section.slice("recommend-".length));
    return <Recommendation index={i} name={library?.recommendations[i]?.Name ?? ""} />;
  }
  return <div class="screen" />;
}

function opened(p: PageInfo) {
  switch (p.kind) {
    case "details":
      return <Details key={p.id} id={p.id} />;
    case "person":
      return <Person key={p.id} id={p.id} />;
    case "genre":
      return <GenrePage id={p.id} name={p.name} />;
    case "player":
      return <Player key={p.id} id={p.id} startOver={p.startOver} />;
    case "artist":
      return <ArtistPage key={p.id} id={p.id} />;
    case "album":
      return <AlbumPage key={p.id} id={p.id} />;
    case "compilationAlbum":
      return <CompilationAlbumPage key={`${p.id}-${p.disc}`} id={p.id} disc={p.disc} />;
    case "station":
      return <StationPage key={p.id} id={p.id} />;
    case "playlist":
      return <PlaylistPage key={p.id} id={p.id} name={p.name} />;
    case "podcast":
      return <PodcastPage key={p.id} id={p.id} />;
    case "episode":
      return <EpisodePage key={p.episodeId} seriesId={p.seriesId} episodeId={p.episodeId} />;
    case "nowPlaying":
      return <NowPlaying />;
    case "live":
      return <LivePlayer key={p.channel} channel={p.channel} />;
  }
}
