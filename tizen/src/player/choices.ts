// The viewer's track picks, kept on the TV by language only (TRACKS-7 to TRACKS-10), for the
// video player now and the live player later (shared, TRACKS-10).

import { languageCode } from "./languages";

const audioKey = "audioLanguage";
const subtitleKey = "subtitleLanguage";

/** The audio language picked by hand last, else the TV's language. */
export function preferredAudioLanguage(): string {
  return localStorage.getItem(audioKey) || navigator.language || "en";
}

/** A pick by hand; one with no language changes nothing (TRACKS-8). */
export function pickAudio(language: string) {
  const code = languageCode(language);
  if (code) localStorage.setItem(audioKey, code);
}

/** null: never picked (the title's own default); "off"; or a language code. */
export function subtitlePick(): string | null {
  return localStorage.getItem(subtitleKey);
}

/** A pick by hand: a track's language, or null for Off. */
export function pickSubtitles(language: string | null) {
  if (language === null) localStorage.setItem(subtitleKey, "off");
  else {
    const code = languageCode(language);
    if (code) localStorage.setItem(subtitleKey, code);
  }
}
