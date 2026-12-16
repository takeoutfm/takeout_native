// A radio stream's song titles (RADIO rules): <audio> doesn't expose ICY metadata, but a
// second request with `Icy-MetaData: 1` gets the stream with its title blocks, found by
// scanning for `StreamTitle='…';` (phase 0: SomaFM's first in 384 ms). Only the titles are
// read; the audio bytes are dropped. Desktop Chrome refuses the cross-origin stream (CORS):
// no titles there.

const marker = "StreamTitle='";

/** Follows [url]'s titles until the returned function is called. */
export function followIcy(url: string, onTitle: (title: string) => void): () => void {
  let stopped = false;
  let reader: ReadableStreamDefaultReader<Uint8Array> | null = null;
  void (async () => {
    try {
      const response = await fetch(url, { headers: { "Icy-MetaData": "1" } });
      if (!response.body || stopped) return;
      reader = response.body.getReader();
      let tail = "";
      while (!stopped) {
        const { value, done } = await reader.read();
        if (done || !value) break;
        // Latin-1 keeps one character per byte, so a title cut between chunks is found whole.
        const text = tail + bytesToChars(value);
        let at = text.indexOf(marker);
        let consumed = 0;
        while (at >= 0) {
          const end = text.indexOf("';", at + marker.length);
          if (end < 0) break;
          const raw = text.slice(at + marker.length, end);
          onTitle(utf8(raw).trim());
          consumed = end + 2;
          at = text.indexOf(marker, consumed);
        }
        // Keep enough to finish a title cut off at the end (a block is at most 4080 bytes).
        tail = text.slice(Math.max(consumed, text.length - 4096));
      }
    } catch {
      // No titles: the stream still plays.
    }
  })();
  return () => {
    stopped = true;
    void reader?.cancel().catch(() => {});
  };
}

/** One character per byte (TextDecoder's "latin1" is windows-1252, which remaps 0x80–0x9F). */
function bytesToChars(bytes: Uint8Array): string {
  let out = "";
  for (let i = 0; i < bytes.length; i += 8192) {
    out += String.fromCharCode.apply(null, Array.prototype.slice.call(bytes, i, i + 8192));
  }
  return out;
}

/** The title's bytes (read as Latin-1) as UTF-8, which stations mostly send. */
function utf8(latin1: string): string {
  const bytes = new Uint8Array(latin1.length);
  for (let i = 0; i < latin1.length; i++) bytes[i] = latin1.charCodeAt(i);
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    return latin1;
  }
}

/** An ICY title as {artist, title}, when it has the form "Artist - Title" (the shared rule). */
export function splitStreamTitle(icy: string): { artist: string; title: string } | null {
  const i = icy.indexOf(" - ");
  if (i <= 0) return null;
  const artist = icy.slice(0, i).trim();
  const title = icy.slice(i + 3).trim();
  return artist && title ? { artist, title } : null;
}
