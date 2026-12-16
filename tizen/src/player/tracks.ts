// The first audio and subtitle tracks for a new title, shared by the video and live players
// (TRACKS rules; docs/requirements/video-tracks.md): the best audio track in the language
// chosen last, and the first subtitle track in the language picked last.

import { core } from "../core";
import { preferredAudioLanguage, subtitlePick } from "./choices";
import type { Engine, EngineAudioTrack, EngineTextTrack } from "./engine";
import { languageCode, languageName } from "./languages";

/** The shared labels for an audio track (TRACKS-2). */
export interface AudioLabel {
  title: string;
  detail: string;
}

export interface FirstTracks {
  audio: EngineAudioTrack[];
  labels: AudioLabel[];
  audioIndex: number | null;
  texts: EngineTextTrack[];
  subtitleIndex: number | null;
  subtitlesOn: boolean;
}

/**
 * Chooses and selects [e]'s tracks for a new title. [current] says the engine still plays that
 * title (an answer for one left behind changes nothing).
 */
export async function chooseFirstTracks(e: Engine, current: () => boolean): Promise<FirstTracks> {
  const audio = e.audioTracks();
  const texts = e.textTracks();
  const result: FirstTracks = { audio, labels: [], audioIndex: e.selectedAudio(), texts, subtitleIndex: null, subtitlesOn: true };
  // TRACKS-6: the first subtitle track in the language picked last; never picked (or none in
  // it), the title's own. AVPlay says nothing of forced or bitmap tracks, so the first is it.
  const pick = subtitlePick();
  result.subtitlesOn = pick !== "off";
  if (pick && pick !== "off" && texts.length > 0) {
    const index = await core
      .call<number | null>("subtitleTrack", {
        tracks: texts.map((t) => ({ id: t.index, language: languageCode(t.language) })),
        language: pick,
      })
      .catch(() => null);
    if (index != null && current()) {
      e.selectText(index);
      result.subtitleIndex = index;
    }
  }
  if (audio.length === 0) return result;
  // TRACKS-2, TRACKS-5: the shared labels and the best track.
  const ranked = await core
    .call<{ labels: AudioLabel[]; best: number }>("audioTracks", {
      tracks: audio.map((t) => ({ codec: t.codec, channels: t.channels, language: t.language, languageName: languageName(t.language) })),
      preferredLanguage: preferredAudioLanguage(),
    })
    .catch(() => null);
  if (!ranked || !current()) return result;
  result.labels = ranked.labels;
  if (audio.length > 1 && ranked.best >= 0) {
    e.selectAudio(audio[ranked.best].index);
    result.audioIndex = audio[ranked.best].index;
  }
  return result;
}

/**
 * The subtitle menu's labels: the language, numbered when a language has several tracks
 * ("English 1", "English 2"): AVPlay gives nothing else to tell them apart.
 */
export function subtitleLabels(tracks: EngineTextTrack[]): string[] {
  const names = tracks.map((t, i) => languageName(t.language) ?? `Track ${i + 1}`);
  const seen: Record<string, number> = {};
  return names.map((name) => {
    if (names.filter((n) => n === name).length < 2) return name;
    seen[name] = (seen[name] ?? 0) + 1;
    return `${name} ${seen[name]}`;
  });
}
