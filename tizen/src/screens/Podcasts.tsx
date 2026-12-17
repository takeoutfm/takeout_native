import { useEffect, useRef, useState } from "preact/hooks";
import { core, useCall, useWatch } from "../core";
import { open } from "../nav";
import { music, useMusic, type MusicQueue } from "../player/music";
import { tile, type EpisodeProgress, type PodcastDetails, type PodcastEpisode, type PodcastSeries } from "../types";
import { Grid } from "../ui/Grid";
import { TrackMenu, type TrackRow } from "../ui/TrackList";
import { Icon } from "../ui/icons";

/**
 * Podcasts (tv.md, Podcasts tab): covers under a Subscribed / All podcasts choice, starting on
 * Subscribed when there are any.
 */
export function PodcastsSection() {
  const subscribed = useWatch<PodcastSeries[] | null>("podcastSubscriptions");
  const [all, setAll] = useState<boolean | null>(null);
  const showAll = all ?? (subscribed != null && subscribed.length === 0);
  const series = useCall<PodcastSeries[]>("podcasts", { subscribedOnly: !showAll }, [showAll]);
  return (
    <div class="screen grid-screen">
      <div class="details-scroll">
        <h1 class="screen-title pad">Podcasts</h1>
        <div class="chips" data-group>
          <button class={`chip focusable${!showAll ? " chosen" : ""}`} tabIndex={-1} onClick={() => setAll(false)}>Subscribed</button>
          <button class={`chip focusable${showAll ? " chosen" : ""}`} tabIndex={-1} onClick={() => setAll(true)}>All Podcasts</button>
        </div>
        {series.error && !series.value && <p class="error pad">Can't load podcasts: {series.error.message || series.error.kind}.</p>}
        {series.value && series.value.length === 0 && <p class="muted pad">{showAll ? "No podcasts." : "No subscriptions yet."}</p>}
        {series.value && series.value.length > 0 && (
          <Grid square cards={series.value.map((p) => tile(p.id, p.title, p.author, p.imageUri))} onOpen={(c) => open({ kind: "podcast", id: c.id })} />
        )}
      </div>
    </div>
  );
}

/**
 * A podcast's details as the core has them now (decision 017): progress and subscriptions show
 * without a reload; loaded again when the page is seen again.
 */
function usePodcast(id: string) {
  const [version, setVersion] = useState(0);
  const details = useCall<PodcastDetails>("podcastDetails", { seriesId: id }, [id, version]);
  const progress = useWatch<Record<string, EpisodeProgress>>("episodeProgress");
  const subscriptions = useWatch<PodcastSeries[] | null>("podcastSubscriptions");
  useEffect(() => {
    const seen = () => setVersion((v) => v + 1);
    window.addEventListener("takeout:page-shown", seen);
    return () => window.removeEventListener("takeout:page-shown", seen);
  }, []);
  const d = details.value;
  const episodes = d ? d.episodes.map((e) => ({ ...e, progress: progress?.[e.eid] ?? (progress ? { type: "NotStarted" as const } : e.progress) })) : [];
  const subscribed = d ? (subscriptions ? subscriptions.some((s) => s.id === d.series.id) : d.subscribed) : false;
  return { details, episodes, subscribed, reload: () => setVersion((v) => v + 1) };
}

/** Plays the podcast's episodes from [index] (POD-3; a started one resumes, unless [fromStart]). */
function playEpisodes(d: PodcastDetails, episodes: PodcastEpisode[], index: number, fromStart = false) {
  void core
    .call<MusicQueue>("episodesQueue", { title: d.series.title, imageUri: d.series.imageUri, episodes, startIndex: index })
    .then((q) => {
      music.play(fromStart ? { ...q, startPositionMs: 0 } : q);
      open({ kind: "nowPlaying" });
    }, () => {});
}

/** POD-7: the core saves it as progress, and episodeProgress shows it. */
function markPlayed(e: PodcastEpisode, played: boolean) {
  void core.call("markPlayed", { eid: e.eid, played }).catch(() => {});
}

/**
 * A podcast (tv.md, Podcast page), as on the Android TV: cover, author, description, Play Newest
 * and Subscribe, then the episodes: the title, then the date, progress and a summary on one line,
 * a bar for a started one and a check for a played one. OK opens the episode's page; a long press
 * offers Play Next, Add to Queue and Mark as Played or Unplayed (POD-7).
 */
export function PodcastPage({ id }: { id: string }) {
  const { details, episodes, subscribed, reload } = usePodcast(id);
  const [menu, setMenu] = useState<TrackRow | null>(null);
  const playing = useMusic().current?.etag ?? null;
  const d = details.value;
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this podcast: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  const menuRow = (e: PodcastEpisode): TrackRow => ({
    key: e.id,
    title: e.title,
    detail: [date(e.date), progressText(e)].filter((x) => x).join(" · "),
    item: () => core.call<MusicQueue>("episodesQueue", { title: d.series.title, imageUri: d.series.imageUri, episodes: [e], startIndex: 0 }).then((q) => q.items[0] ?? null, () => null),
    extra: e.progress.type === "Complete"
      ? { label: "Mark as Unplayed", run: () => markPlayed(e, false) }
      : { label: "Mark as Played", run: () => markPlayed(e, true) },
  });
  return (
    <div class="screen details music-page">
      <div class="details-scroll">
        <div class="album-head">
          {d.series.imageUri && <img class="cover" src={d.series.imageUri} alt="" />}
          <div>
            <h1>{d.series.title}</h1>
            <p class="facts-line">{d.series.author}</p>
            <p class="description">{plain(d.series.description)}</p>
            <div class="buttons" data-group>
              {episodes.length > 0 && (
                <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => playEpisodes(d, episodes, 0)}><Icon name="play" />Play Newest</button>
              )}
              <button
                class="button with-icon focusable"
                tabIndex={-1}
                onClick={() => void core.call("setSubscribed", { seriesId: d.series.id, subscribed: !subscribed }).then(reload, () => {})}
              >
                {subscribed ? <><Icon name="check" />Subscribed</> : <><Icon name="add" />Subscribe</>}
              </button>
            </div>
          </div>
        </div>
        <div class="episodes" data-group>
          {episodes.map((e) => (
            <EpisodeRow
              key={e.id}
              episode={e}
              playing={e.eid === playing}
              onOpen={() => open({ kind: "episode", seriesId: d.series.id, episodeId: e.id })}
              onMenu={() => setMenu(menuRow(e))}
            />
          ))}
        </div>
      </div>
      {menu && <TrackMenu row={menu} onClose={() => setMenu(null)} />}
    </div>
  );
}

function EpisodeRow({ episode: e, playing, onOpen, onMenu }: { episode: PodcastEpisode; playing: boolean; onOpen: () => void; onMenu: () => void }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = ref.current!;
    const menu = (ev: Event) => {
      ev.preventDefault();
      onMenu();
    };
    el.addEventListener("longpress", menu);
    return () => el.removeEventListener("longpress", menu);
  }, [e, onMenu]);
  const line = [date(e.date), progressText(e), plain(e.description)].filter((x) => x).join(" · ");
  return (
    <div ref={ref} class={`episode focusable${playing ? " playing" : ""}`} tabIndex={-1} onClick={onOpen}>
      <div class="episode-text">
        <div class="episode-title">{e.title}</div>
        <div class="episode-line">{line}</div>
        {e.progress.type === "Started" && e.progress.fraction > 0 && <ProgressBar fraction={e.progress.fraction} />}
      </div>
      {/* A fixed slot, so titles line up whether or not an episode is played. */}
      <span class="episode-mark">{e.progress.type === "Complete" && <Icon name="played" size={36} filled />}</span>
    </div>
  );
}

/** How far into an episode: a short bar in the row's colour. */
function ProgressBar({ fraction }: { fraction: number }) {
  return (
    <div class="episode-progress">
      <div style={{ width: `${Math.min(Math.max(fraction, 0), 1) * 100}%` }} />
    </div>
  );
}

/**
 * An episode's page (tv.md), as on the Android TV: its art (else the podcast's), title, podcast,
 * date and progress; Play or Resume, Start over (when started), Mark as Played or Unplayed; then
 * the show notes, a paragraph at a time, each focusable so the remote scrolls through them.
 */
export function EpisodePage({ seriesId, episodeId }: { seriesId: string; episodeId: string }) {
  const { details, episodes } = usePodcast(seriesId);
  const d = details.value;
  const index = episodes.findIndex((e) => e.id === episodeId);
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this episode: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  if (index < 0) return <div class="screen"><p class="error">This episode is no longer in the podcast.</p></div>;
  const e = episodes[index];
  const started = e.progress.type === "Started" ? e.progress : null;
  const played = e.progress.type === "Complete";
  const art = e.imageUri || d.series.imageUri;
  return (
    <div class="screen details music-page">
      <div class="details-scroll">
        <div class="album-head episode-head">
          {art && <img class="cover" src={art} alt="" />}
          <div>
            <h1 class="episode-heading">{e.title}</h1>
            <p class="facts-line episode-series">{d.series.title}</p>
            <p class="facts-line">{[date(e.date), progressText(e)].filter((x) => x).join(" · ")}</p>
            {started && started.fraction > 0 && <ProgressBar fraction={started.fraction} />}
            <div class="buttons" data-group>
              <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => playEpisodes(d, episodes, index)}>
                <Icon name="play" />{started ? "Resume" : "Play"}
              </button>
              {started && (
                <button class="button with-icon focusable" tabIndex={-1} onClick={() => playEpisodes(d, episodes, index, true)}>
                  <Icon name="startOver" />Start over
                </button>
              )}
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => markPlayed(e, !played)}>
                <Icon name={played ? "unplayed" : "played"} filled={!played} />{played ? "Mark as Unplayed" : "Mark as Played"}
              </button>
            </div>
          </div>
        </div>
        <div class="show-notes" data-group>
          {paragraphs(e.description).map((text, i) => (
            <p key={i} class="note focusable" tabIndex={-1}>{text}</p>
          ))}
        </div>
      </div>
    </div>
  );
}

/** The show notes as plain-text paragraphs (the feed's HTML, links as their text). */
function paragraphs(html: string): string[] {
  const source = html.includes("<") ? html : html.replace(/\n/g, "<br>");
  const body = new DOMParser().parseFromString(source, "text/html").body;
  body.querySelectorAll("br").forEach((br) => br.replaceWith("\n"));
  body.querySelectorAll("p, div, li, h1, h2, h3, h4, h5, h6, blockquote, ul, ol").forEach((el) => el.append("\n\n"));
  return (body.textContent ?? "")
    .split(/\n\s*\n/)
    .map((p) => p.replace(/\s+/g, " ").trim())
    .filter((p) => p);
}

function progressText(e: PodcastEpisode): string {
  if (e.progress.type === "Complete") return "Played";
  if (e.progress.type === "Started") return `${Math.max(1, e.progress.minutesLeft)} min left`;
  return "";
}

function date(iso: string): string {
  const d = new Date(iso);
  if (isNaN(d.getTime())) return "";
  const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
  return `${months[d.getMonth()]} ${d.getDate()}, ${d.getFullYear()}`;
}

/** A description's HTML as plain text on one line (DOMParser: nothing in it runs or loads). */
function plain(html: string): string {
  return (new DOMParser().parseFromString(html, "text/html").body.textContent ?? "").replace(/\s+/g, " ").trim();
}
