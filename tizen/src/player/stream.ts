import { core } from "../core";

/**
 * Where the engine can play [videoUri] from: AVPlay can't send our token, so the app asks for
 * two bytes with it and takes the address the server's redirect ends at, the storage's
 * presigned URL (docs/design/tizen.md, phase 0; about 15 minutes, after which the player
 * resolves it again). A URL on another host plays as it is.
 */
export async function streamUrl(videoUri: string): Promise<string> {
  const auth = await core.call<string | null>("mediaAuthorization", { url: videoUri });
  if (!auth) return videoUri;
  const response = await fetch(videoUri, { headers: { Authorization: auth, Range: "bytes=0-1" } });
  if (!response.ok) throw new Error(`the server answered ${response.status}`);
  return response.url;
}
