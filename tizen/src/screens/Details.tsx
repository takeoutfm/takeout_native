import { Fragment } from "preact";
import { useEffect, useState } from "preact/hooks";
import { core, useCall } from "../core";
import { open } from "../nav";
import { episodeLabel, type CastCredit, type Offset, type VideoCard, type VideoDetails } from "../types";
import { Row } from "../ui/Row";
import { Icon } from "../ui/icons";

/**
 * A movie, a series or an episode (tv.md, Details): the backdrop and facts, Resume ("N min
 * left") and Start over, or Play; Favorite; a series' seasons and episodes; the cast, each
 * opening their page; More Like This.
 */
export function Details({ id }: { id: string }) {
  const [version, setVersion] = useState(0);
  const details = useCall<VideoDetails>("videoDetails", { id }, [id, version]);
  const d = details.value;
  const [offset, setOffset] = useState<Offset | null>(null);
  const [season, setSeason] = useState(0);

  // Where it was left: again when the page comes back from the player (it's drawn again then).
  useEffect(() => {
    if (!d?.etag) return setOffset(null);
    let live = true;
    core.call<Offset | null>("resumeOffset", { etag: d.etag }).then((o) => live && setOffset(o), () => {});
    return () => {
      live = false;
    };
  }, [d, version]);

  // The season Play is in, else the first.
  useEffect(() => {
    if (!d || d.seasons.length === 0) return;
    const target = /^S(\d+)E/.exec(d.playTarget ?? "");
    setSeason(target ? Number(target[1]) : d.seasons[0].number);
  }, [d]);

  // Back from the player: progress and favorites may have changed.
  useEffect(() => {
    const seen = () => setVersion((v) => v + 1);
    window.addEventListener("takeout:page-shown", seen);
    return () => window.removeEventListener("takeout:page-shown", seen);
  }, []);

  if (details.error && !d) {
    return (
      <div class="screen">
        <p class="error">Can't load this title: {details.error.message || details.error.kind}.</p>
      </div>
    );
  }
  if (!d) return <div class="screen" />;

  const target = d.playTarget ? ` ${d.playTarget}` : "";
  const play = (startOver: boolean) => open({ kind: "player", id: d.playEpisodeId ?? d.id, startOver });
  const left = offset ? Math.max(1, Math.floor((offset.Duration - offset.Offset) / 60)) : 0;
  const shown = d.seasons.find((s) => s.number === season) ?? d.seasons[0];
  const episodes: VideoCard[] = (shown?.episodes ?? []).map((e) => ({
    id: e.id,
    title: `${e.episode}. ${e.name}`,
    description: e.description,
    posterUri: e.stillUri,
    backdropUri: e.stillUri,
    progress: null,
    seriesPosterUri: null,
    etag: "",
  }));
  const people: VideoCard[] = d.cast.map((c: CastCredit) => ({
    id: c.personId,
    title: c.role ? `${c.name} · ${c.role}` : c.name,
    description: "",
    posterUri: c.avatarUri,
    backdropUri: c.avatarUri,
    progress: null,
    seriesPosterUri: null,
    etag: "",
  }));
  const facts = [
    d.episode ? `${episodeLabel(d.episode)} · ${d.episode.seriesTitle}` : "",
    d.year,
    d.rating,
    d.kind === "Series" && d.seasonCount > 0 ? `${d.seasonCount} season${d.seasonCount === 1 ? "" : "s"}` : runtime(d.runtimeMinutes),
    d.voteAverage != null ? <><Icon name="star" size={26} filled />{d.voteAverage.toFixed(1)}</> : "",
    d.genres.slice(0, 3).join(", "),
  ].filter((x) => x);

  return (
    <div class="screen details">
      {d.backdropUri && <img class="backdrop" src={d.backdropUri} alt="" />}
      <div class="details-scroll">
        <div class="details-head">
          <h1>{d.episode ? d.episode.name : d.title}</h1>
          <p class="facts-line">{facts.map((f, i) => <Fragment key={i}>{i > 0 && "  ·  "}{f}</Fragment>)}</p>
          {d.tagline && <p class="tagline">{d.tagline}</p>}
          <p class="description">{d.description}</p>
          <div class="buttons" data-group>
            {d.videoUri === "" && <p class="error">The server has no playable file for this title.</p>}
            {d.videoUri !== "" && (
              // One button, Play or Resume: the offset arrives after the page draws, under focus.
              <button key="play" class="button primary with-icon focusable" tabIndex={-1} onClick={() => play(false)}>
                <Icon name="play" />
                {offset ? `Resume${target} · ${left} min left` : `Play${target}`}
              </button>
            )}
            {d.videoUri !== "" && offset && (
              <button key="over" class="button with-icon focusable" tabIndex={-1} onClick={() => play(true)}><Icon name="startOver" />Start over</button>
            )}
            {d.episode && (
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => open({ kind: "details", id: d.episode!.seriesId })}>
                <Icon name="shows" />{d.episode.seriesTitle}
              </button>
            )}
            {d.favoritePath && (
              <button
                class="button with-icon focusable"
                tabIndex={-1}
                onClick={() =>
                  void core
                    .call("setVideoFavorite", { path: d.favoritePath, favorite: !d.isFavorite })
                    .then(() => setVersion((v) => v + 1), () => {})
                }
              >
                <Icon name="favorite" filled={d.isFavorite} />{d.isFavorite ? "Unfavorite" : "Favorite"}
              </button>
            )}
          </div>
        </div>
        {d.seasons.length > 1 && (
          <div class="seasons" data-group>
            {d.seasons.map((s) => (
              <button
                key={s.number}
                class={`chip focusable${s.number === shown?.number ? " chosen" : ""}`}
                tabIndex={-1}
                onFocus={() => setSeason(s.number)}
              >
                Season {s.number}
              </button>
            ))}
          </div>
        )}
        {episodes.length > 0 && (
          <Row title={d.seasons.length > 1 ? "Episodes" : `Season ${shown.number}`} cards={episodes} wide onOpen={(c) => open({ kind: "details", id: c.id })} />
        )}
        {people.length > 0 && <Row title="Cast & Crew" cards={people} onOpen={(c) => open({ kind: "person", id: c.id })} />}
        {d.similar.length > 0 && <Row title="More Like This" cards={d.similar} onOpen={(c) => open({ kind: "details", id: c.id })} />}
      </div>
    </div>
  );
}

function runtime(minutes: number): string {
  if (minutes > 59) return `${Math.floor(minutes / 60)}h ${String(minutes % 60).padStart(2, "0")}m`;
  return minutes > 0 ? `${minutes} min` : "";
}
