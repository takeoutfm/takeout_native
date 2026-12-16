import { useEffect, useRef, useState } from "preact/hooks";
import { core, useWatch } from "./core";
import { current, focusFirst, topScope } from "./focus";
import { onBack, onEdge } from "./keys";
import { exitApp } from "./platform";
import { Home } from "./screens/Home";
import { Later } from "./screens/Later";
import { Profile } from "./screens/Profile";
import { SignIn } from "./screens/SignIn";
import type { LibraryIndex, SessionInfo } from "./types";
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
  if (library?.hasMusic) s.push({ id: "music", label: "Music", icon: "music" });
  if (library?.hasPodcasts) s.push({ id: "podcasts", label: "Podcasts", icon: "podcasts" });
  if (library?.hasGuide) s.push({ id: "live", label: "Live", icon: "live" });
  library?.recommendations.forEach((r, i) => s.push({ id: `recommend-${i}`, label: r.Name, icon: "star" }));
  return s;
}

export function App() {
  const session = useWatch<SessionInfo>("session");
  if (!session) return <div class="starting" />;
  if (!session.signedIn) return <SignIn />;
  return <Shell session={session} />;
}

function Shell({ session }: { session: SessionInfo }) {
  const library = useWatch<LibraryIndex | null>("library");
  const [section, setSection] = useState("home");
  const [menuOpen, setMenuOpen] = useState(false);
  const sections = sectionsOf(library);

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
    return onBack(() => {
      if (!state.current.menuOpen) setMenuOpen(true);
      else if (state.current.section !== "home") pick("home");
      else exitApp();
      return true;
    });
  }, []);

  // A new section: its first focusable, once there is one (rows arrive after the page draws).
  useEffect(() => {
    const page = document.getElementById("content");
    if (menuOpen || !page || current() || focusFirst(page)) return;
    const watcher = new MutationObserver(() => {
      if (current() || focusFirst(page)) watcher.disconnect();
    });
    watcher.observe(page, { childList: true, subtree: true });
    return () => watcher.disconnect();
  }, [section, menuOpen]);

  function pick(id: string) {
    setSection(id);
    setMenuOpen(false);
  }

  return (
    <div class={menuOpen ? "shell menu-open" : "shell"}>
      <SideMenu sections={sections} profile={profile} current={section} open={menuOpen} onPick={pick} />
      <main id="content" key={section} data-remember>
        {page(section, session, library, sections)}
      </main>
    </div>
  );
}

function page(section: string, session: SessionInfo, library: LibraryIndex | null | undefined, sections: Section[]) {
  if (section === "profile") return <Profile session={session} />;
  if (section === "home") return library ? <Home library={library} /> : <div class="screen" />;
  const s = sections.find((x) => x.id === section);
  const phase = section === "music" || section === "podcasts" ? 4 : section === "live" ? 5 : 3;
  return <Later title={s?.label ?? ""} phase={phase} />;
}
