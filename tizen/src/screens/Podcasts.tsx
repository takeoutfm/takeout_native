import { useEffect, useState } from "preact/hooks";
import { core, useCall, useWatch } from "../core";
import { open } from "../nav";
import { music, useMusic, type MusicQueue } from "../player/music";
import { tile, type EpisodeProgress, type PodcastDetails, type PodcastEpisode, type PodcastSeries } from "../types";
import { Grid } from "../ui/Grid";
import { TrackList, type TrackRow } from "../ui/TrackList";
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
 * A podcast (tv.md, Podcast page): cover, author, description, Play (the newest episode) and
 * Subscribe, then the episodes with date and progress; OK plays from one (a started one
 * resumes: the shared episodesQueue); a long press adds Mark as Played or Unplayed (POD-7).
 */
export function PodcastPage({ id }: { id: string }) {
  const [version, setVersion] = useState(0);
  const details = useCall<PodcastDetails>("podcastDetails", { seriesId: id }, [id, version]);
  // Progress as the core has it now (decision 017): playing and saving show without a reload.
  const progress = useWatch<Record<string, EpisodeProgress>>("episodeProgress");
  const subscriptions = useWatch<PodcastSeries[] | null>("podcastSubscriptions");
  const playing = useMusic().current?.etag ?? null;
  useEffect(() => {
    const seen = () => setVersion((v) => v + 1);
    window.addEventListener("takeout:page-shown", seen);
    return () => window.removeEventListener("takeout:page-shown", seen);
  }, []);
  const d = details.value;
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this podcast: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  const subscribed = subscriptions ? subscriptions.some((s) => s.id === d.series.id) : d.subscribed;
  const episodes = d.episodes.map((e) => ({ ...e, progress: progress?.[e.eid] ?? (progress ? { type: "NotStarted" as const } : e.progress) }));
  const play = (index: number) => {
    void core
      .call<MusicQueue>("episodesQueue", { title: d.series.title, imageUri: d.series.imageUri, episodes, startIndex: index })
      .then((q) => {
        music.play(q);
        open({ kind: "nowPlaying" });
      }, () => {});
  };
  const rows: TrackRow[] = episodes.map((e) => ({
    key: e.id,
    number: e.progress.type === "Complete" ? <Icon name="check" size={32} /> : "",
    title: e.title,
    detail: [date(e.date), progressText(e)].filter((x) => x).join(" · "),
    etag: e.eid,
    item: () => core.call<MusicQueue>("episodesQueue", { title: d.series.title, imageUri: d.series.imageUri, episodes: [e], startIndex: 0 }).then((q) => q.items[0] ?? null, () => null),
    // POD-7: the core saves it as progress, and episodeProgress shows it.
    extra: e.progress.type === "Complete"
      ? { label: "Mark as Unplayed", run: () => void core.call("markPlayed", { eid: e.eid, played: false }).catch(() => {}) }
      : { label: "Mark as Played", run: () => void core.call("markPlayed", { eid: e.eid, played: true }).catch(() => {}) },
  }));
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
                <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => play(0)}><Icon name="play" />Play Newest</button>
              )}
              <button
                class="button with-icon focusable"
                tabIndex={-1}
                onClick={() => void core.call("setSubscribed", { seriesId: d.series.id, subscribed: !subscribed }).then(() => setVersion((v) => v + 1), () => {})}
              >
                {subscribed ? <><Icon name="check" />Subscribed</> : <><Icon name="add" />Subscribe</>}
              </button>
            </div>
          </div>
        </div>
        <TrackList rows={rows} playingKey={playing} onPlay={play} />
      </div>
    </div>
  );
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
  const sameYear = d.getFullYear() === new Date().getFullYear();
  return `${months[d.getMonth()]} ${d.getDate()}${sameYear ? "" : `, ${d.getFullYear()}`}`;
}

/** A description's HTML as plain text (DOMParser: nothing in it runs or loads). */
function plain(html: string): string {
  return (new DOMParser().parseFromString(html, "text/html").body.textContent ?? "").trim();
}
