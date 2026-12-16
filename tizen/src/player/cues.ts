/**
 * A subtitle cue as AVPlay hands it (phase 0): ASS or SRT text with a trailing `\r`, `<br>`
 * between lines, and the format's own markup ({\i1}, <i>, \N), cleaned to plain lines.
 */
export function cleanCue(text: string): string {
  return text
    .replace(/\{\\[^}]*\}/g, "")
    .replace(/\\[Nn]/g, "\n")
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(/<[^>]+>/g, "")
    .replace(/\r/g, "")
    .split("\n")
    .map((line) => line.trim())
    .filter((line) => line.length > 0)
    .join("\n");
}
