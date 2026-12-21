// OverrideMusic web: a small server between the web app and YouTube Music.
// Browsers can't call YouTube Music directly (CORS, and stream links are tied
// to the IP that asked for them), so the web app calls this function instead.
// No accounts, no storage, no logs: every request is answered and forgotten.
//
// Deploy:  npx supabase functions deploy overridemusic --no-verify-jwt --project-ref <ref>
//
// Sign-in: Google's sign-in for TVs (code at google.com/device; needs the secrets
// GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET from one OAuth client of type "TVs and
// Limited Input devices"), or linked from the Android app: Settings > Link web app shows a code,
// the web app sends that code here and gets the same YouTube Music session.
// The session is encrypted with a key only this function knows and kept on the
// user's device (x-yt-auth header). A pending code lives for 10 minutes in a
// private Storage bucket and is deleted as soon as it's used.

const CORS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "content-type, range, authorization, apikey, x-client-info, x-yt-auth",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Expose-Headers": "content-range, content-length, accept-ranges, x-quality, x-yt-auth",
};

const json = (data: unknown, status = 200, extra: Record<string, string> = {}) =>
  new Response(JSON.stringify(data), { status, headers: { ...CORS, "content-type": "application/json", ...extra } });

class HttpError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

// ═══════════════════════════════ YouTube Music ═══════════════════════════════

const YTM = "https://music.youtube.com/youtubei/v1";
const WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const WEB_VERSION = "1.20241211.07.00";
let visitorData: string | null = null;

// A signed-in caller passes the YouTube Music cookies of their session.
async function sapisidHash(cookie: string) {
  const get = (k: string) => cookie.match(new RegExp(`(?:^|;\\s*)${k}=([^;]+)`))?.[1];
  const main = get("SAPISID") ?? get("__Secure-3PAPISID");
  if (!main) return null;
  const ts = Math.floor(Date.now() / 1000);
  const h = async (v: string) => [...new Uint8Array(await crypto.subtle.digest("SHA-1", new TextEncoder().encode(`${ts} ${v} https://music.youtube.com`)))].map((b) => b.toString(16).padStart(2, "0")).join("");
  let out = `SAPISIDHASH ${ts}_${await h(main)}`;
  const p1 = get("__Secure-1PAPISID"), p3 = get("__Secure-3PAPISID");
  if (p1) out += ` SAPISID1PHASH ${ts}_${await h(p1)}`;
  if (p3) out += ` SAPISID3PHASH ${ts}_${await h(p3)}`;
  return out;
}
function loggedOut(j: any) {
  for (const sp of j?.responseContext?.serviceTrackingParams ?? []) for (const p of sp.params ?? []) if (p.key === "logged_in") return p.value === "0";
  return false;
}
const EXPIRED = "Your YouTube Music sign-in expired. Sign in again in Settings.";
// [cred] is either the session cookies ("SAPISID=...") or "Bearer <token>" from Google sign-in.
async function ytCall(endpoint: string, body: Record<string, unknown>, cred?: string) {
  const bearer = cred?.startsWith("Bearer ") ? cred : undefined;
  const cookie = bearer ? undefined : cred;
  const signed = !!cred;
  const ctx = {
    client: { clientName: "WEB_REMIX", clientVersion: WEB_VERSION, hl: "en", gl: "US", ...(visitorData && !signed ? { visitorData } : {}) },
  };
  const auth = cookie ? await sapisidHash(cookie) : null;
  const r = await fetch(`${YTM}/${endpoint}?prettyPrint=false`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      "user-agent": WEB_UA,
      origin: "https://music.youtube.com",
      "x-origin": "https://music.youtube.com",
      referer: "https://music.youtube.com/",
      "x-youtube-client-name": "67",
      "x-youtube-client-version": WEB_VERSION,
      ...(visitorData && !signed ? { "x-goog-visitor-id": visitorData } : {}),
      ...(bearer ? { authorization: bearer, "x-goog-request-time": String(Math.floor(Date.now() / 1000)) } : {}),
      ...(cookie ? { cookie, "x-goog-authuser": "0", ...(auth ? { authorization: auth } : {}) } : {}),
    },
    body: JSON.stringify({ context: ctx, ...body }),
  });
  if (signed && (r.status === 401 || r.status === 403)) throw new HttpError(401, EXPIRED);
  if (!r.ok) throw new HttpError(502, `YouTube Music HTTP ${r.status}`);
  const j = await r.json();
  if (signed && loggedOut(j)) throw new HttpError(401, EXPIRED);
  if (!visitorData && !signed && j?.responseContext?.visitorData) visitorData = j.responseContext.visitorData;
  return j;
}

/** Every object stored under [key] anywhere inside [node]. */
function all(node: any, key: string, out: any[] = []): any[] {
  if (!node || typeof node !== "object") return out;
  if (Array.isArray(node)) {
    for (const x of node) all(x, key, out);
    return out;
  }
  for (const [k, v] of Object.entries(node)) {
    if (k === key && v && typeof v === "object") out.push(v);
    else all(v, key, out);
  }
  return out;
}
const first = (node: any, key: string) => all(node, key)[0];
const text = (o: any): string => (o?.runs ?? []).map((r: any) => r.text).join("") || o?.simpleText || "";
const thumb = (o: any): string | null => {
  const list = all(o, "thumbnails")[0];
  const u: string | undefined = list?.[list.length - 1]?.url;
  if (!u) return null;
  return u.replace(/=w\d+-h\d+[^&?/]*$/, "=w544-h544-l90-rj").replace(/^\/\//, "https://");
};
const dur = (s: string) => {
  const m = s.match(/^(\d+):(\d{2})(?::(\d{2}))?$/);
  if (!m) return 0;
  return m[3] ? +m[1] * 3600 + +m[2] * 60 + +m[3] : +m[1] * 60 + +m[2];
};

function navId(o: any) {
  const nav = o?.navigationEndpoint ?? o?.title?.runs?.[0]?.navigationEndpoint ??
    first(o?.flexColumns, "navigationEndpoint") ?? first(o?.overlay, "navigationEndpoint");
  return {
    videoId: nav?.watchEndpoint?.videoId ?? first(o, "watchEndpoint")?.videoId ?? o?.playlistItemData?.videoId ?? "",
    browseId: nav?.browseEndpoint?.browseId ?? "",
  };
}

/** One row (search result, album track, playlist item) as a song, album, artist or playlist. */
function ytRow(r: any, fallbackArt: string | null = null, fallbackArtist = "", fallbackAlbum = "") {
  const cols = (r.flexColumns ?? []).map((c: any) => c.musicResponsiveListItemFlexColumnRenderer?.text);
  const title = text(cols[0]);
  const runs: any[] = cols[1]?.runs ?? [];
  const { videoId, browseId } = navId(r);
  const art = thumb(r.thumbnail) ?? fallbackArt;
  if (videoId) {
    const artists = runs.filter((x) => x.navigationEndpoint?.browseEndpoint?.browseId?.startsWith("UC"));
    const albumRun = runs.find((x) => x.navigationEndpoint?.browseEndpoint?.browseId?.startsWith("MPREb"));
    const fixed = (r.fixedColumns ?? []).map((c: any) => text(c.musicResponsiveListItemFixedColumnRenderer?.text));
    const durText = fixed.find((x: string) => /^\d+:\d{2}/.test(x)) ?? runs.map((x) => x.text).find((x: string) => /^\d+:\d{2}(:\d{2})?$/.test(x)) ?? "";
    const plain = runs.map((x) => x.text).filter((x: string) => x !== " • " && x !== " & " && x !== ", ");
    const artist = artists.length ? artists.map((x) => x.text).join(", ") : (fallbackArtist || (plain[0] === "Song" || plain[0] === "Video" ? plain[1] : plain[0]) || "");
    return {
      entry: r.playlistItemData?.playlistSetVideoId ?? undefined,
      kind: "track", src: "yt", id: `yt_${videoId}`, vid: videoId, title, artist,
      artistId: artists[0]?.navigationEndpoint?.browseEndpoint?.browseId ?? "",
      album: albumRun?.text ?? fallbackAlbum, albumId: albumRun?.navigationEndpoint?.browseEndpoint?.browseId ?? "",
      duration: dur(durText), art,
    };
  }
  if (!browseId) return null;
  const sub = runs.map((x) => x.text).join("");
  if (browseId.startsWith("MPREb")) return { kind: "album", src: "yt", id: browseId, title, sub, art };
  if (browseId.startsWith("UC")) return { kind: "artist", src: "yt", id: browseId, title, sub: "Artist", art };
  if (browseId.startsWith("VL")) return { kind: "playlist", src: "yt", id: browseId.slice(2), title, sub, art };
  return null;
}

/** A card in a carousel (home, artist page). */
function ytCard(t: any) {
  const { videoId, browseId } = navId(t);
  const title = text(t.title);
  const sub = text(t.subtitle);
  const art = thumb(t.thumbnailRenderer);
  if (browseId.startsWith("MPREb")) return { kind: "album", src: "yt", id: browseId, title, sub, art };
  if (browseId.startsWith("UC")) return { kind: "artist", src: "yt", id: browseId, title, sub: sub || "Artist", art };
  if (browseId.startsWith("VL")) return { kind: "playlist", src: "yt", id: browseId.slice(2), title, sub, art };
  if (browseId.startsWith("RD") || browseId.startsWith("PL")) return { kind: "playlist", src: "yt", id: browseId, title, sub, art };
  if (videoId) {
    const runs = t.subtitle?.runs ?? [];
    const artists = runs.filter((x: any) => x.navigationEndpoint?.browseEndpoint?.browseId?.startsWith("UC"));
    return { kind: "track", src: "yt", id: `yt_${videoId}`, vid: videoId, title, artist: artists.map((x: any) => x.text).join(", ") || sub, artistId: artists[0]?.navigationEndpoint?.browseEndpoint?.browseId ?? "", album: "", duration: 0, art };
  }
  return null;
}

function ytShelves(r: any) {
  const shelves: any[] = [];
  for (const c of all(r, "musicCarouselShelfRenderer")) {
    const head = first(c, "musicCarouselShelfBasicHeaderRenderer");
    const title = text(head?.title);
    const items = [
      ...all(c.contents, "musicTwoRowItemRenderer").map(ytCard),
      ...all(c.contents, "musicResponsiveListItemRenderer").map((x) => ytRow(x)),
    ].filter(Boolean);
    if (items.length) shelves.push({ title, items });
  }
  return shelves;
}

const SEARCH_PARAMS: Record<string, string> = {
  songs: "EgWKAQIIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
  videos: "EgWKAQIQAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
  albums: "EgWKAQIYAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
  artists: "EgWKAQIgAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
  playlists: "EgeKAQQoAEABahAQAxAEEAkQChAFEBEQEBAV",
};

// Clients that return plain (not signature-protected) audio URLs.
const PLAYER_CLIENTS = [
  {
    name: "ANDROID_VR", id: "28", version: "1.65.10",
    ua: "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
    extra: { deviceMake: "Oculus", deviceModel: "Quest 3", androidSdkVersion: 32, osName: "Android", osVersion: "12L" },
  },
  {
    name: "IOS", id: "5", version: "20.10.4",
    ua: "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
    extra: { deviceMake: "Apple", deviceModel: "iPhone16,2", osName: "iPhone", osVersion: "18.3.2.22D82" },
  },
];

// Data-center IPs often get a "confirm you're human" page from www.youtube.com;
// the API host that the phone apps use usually still answers.
const PLAYER_HOSTS = ["https://youtubei.googleapis.com", "https://music.youtube.com", "https://www.youtube.com"];

const audioCache = new Map<string, { url: string; ua: string; mime: string; len: number; until: number; label: string }>();

/** Same ranking as the Android app: Best, Balanced (~128 kbps), Light (~64 kbps), Saver (lowest). */
function rank(formats: any[], quality: string) {
  const kbps = (f: any) => Math.round((f.averageBitrate ?? f.bitrate ?? 0) / 1000);
  const target = quality === "Balanced" ? 128 : quality === "Light" ? 64 : null;
  return [...formats].sort((a, b) => {
    const score = (f: any) => {
      const r = kbps(f);
      if (r <= 0) return Number.MAX_SAFE_INTEGER;
      if (target != null) return Math.abs(r - target);
      return quality === "Saver" ? r : -r;
    };
    return score(a) - score(b) || kbps(a) - kbps(b);
  });
}

async function ytAudio(videoId: string, quality = "Best") {
  const key = `${videoId}:${quality}`;
  const hit = audioCache.get(key);
  if (hit && hit.until > Date.now()) return hit;
  if (!visitorData) await ytCall("browse", { browseId: "FEmusic_home" }).catch(() => {});
  const reasons: string[] = [];
  for (const host of PLAYER_HOSTS) for (const c of PLAYER_CLIENTS) {
    try {
      const r = await fetch(`${host}/youtubei/v1/player?prettyPrint=false`, {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "user-agent": c.ua,
          "x-youtube-client-name": c.id,
          "x-youtube-client-version": c.version,
          ...(host.includes("youtube.com") ? { origin: host, referer: `${host}/` } : {}),
          ...(visitorData ? { "x-goog-visitor-id": visitorData } : {}),
        },
        body: JSON.stringify({
          videoId,
          contentCheckOk: true,
          racyCheckOk: true,
          context: { client: { clientName: c.name, clientVersion: c.version, hl: "en", gl: "US", ...c.extra, ...(visitorData ? { visitorData } : {}) } },
        }),
      });
      const raw = await r.text();
      let j: any;
      try { j = JSON.parse(raw); } catch {
        const title = raw.match(/<title>([^<]*)/i)?.[1]?.trim();
        throw new Error(`${new URL(host).host} sent a web page (${r.status}${title ? `: ${title}` : ""})`);
      }
      const st = j?.playabilityStatus?.status;
      if (st !== "OK") throw new Error(j?.playabilityStatus?.reason ?? st ?? `HTTP ${r.status}`);
      const formats = (j.streamingData?.adaptiveFormats ?? []).filter((f: any) => f.url && String(f.mimeType).startsWith("audio/"));
      // iPhone Safari plays AAC (M4A) everywhere; prefer it, ranked by the chosen quality.
      const mp4 = formats.filter((f: any) => String(f.mimeType).startsWith("audio/mp4"));
      const f = rank(mp4.length ? mp4 : formats, quality)[0];
      if (!f) throw new Error("No audio stream");
      const mime = String(f.mimeType).split(";")[0];
      const kb = Math.round((f.averageBitrate ?? f.bitrate ?? 0) / 1000);
      const label = `${mime === "audio/mp4" ? "M4A" : mime.split("/")[1].toUpperCase()}${kb ? ` · ${kb} kbps` : ""}`;
      const res = { url: f.url, ua: c.ua, mime, len: Number(f.contentLength ?? 0), until: Date.now() + 4 * 3600_000, label };
      audioCache.set(key, res);
      return res;
    } catch (e) {
      reasons.push(`${c.name}: ${(e as Error).message}`);
    }
  }
  throw new HttpError(502, `YouTube wouldn't play this here (${reasons.join("; ")})`);
}

async function yt(req: Request, action: string, p: URLSearchParams, tok?: string): Promise<Response> {
  switch (action) {
    case "home": {
      const r = await ytCall("browse", { browseId: "FEmusic_home" }, tok);
      return json({ shelves: ytShelves(r) });
    }
    case "find": {
      // One category at a time, like the app's chips.
      const q = p.get("q") ?? "";
      const kind = p.get("kind") ?? "songs";
      const r = await ytCall("search", { query: q, params: SEARCH_PARAMS[kind] ?? SEARCH_PARAMS.songs });
      const want = { songs: "track", videos: "track", albums: "album", artists: "artist", playlists: "playlist" }[kind] ?? "track";
      return json({ items: all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter((x: any) => x?.kind === want).slice(0, 40) });
    }
    case "radio": {
      // Songs like this one (used to keep Daily Spin fresh).
      const r = await ytCall("next", { videoId: p.get("id"), playlistId: `RDAMVM${p.get("id")}`, isAudioOnly: true });
      const tracks = all(r, "playlistPanelVideoRenderer").map((v: any) => {
        const runs = v.longBylineText?.runs ?? [];
        const artists = runs.filter((x: any) => x.navigationEndpoint?.browseEndpoint?.browseId?.startsWith("UC"));
        return { kind: "track", src: "yt", id: `yt_${v.videoId}`, vid: v.videoId, title: text(v.title), artist: artists.map((x: any) => x.text).join(", ") || runs[0]?.text || "", artistId: artists[0]?.navigationEndpoint?.browseEndpoint?.browseId ?? "", album: "", duration: dur(text(v.lengthText)), art: thumb(v.thumbnail) };
      }).filter((t: any) => t.vid);
      return json({ tracks });
    }
    case "search": {
      const q = p.get("q") ?? "";
      const [songs, albums, artists, playlists] = await Promise.all(
        ["songs", "albums", "artists", "playlists"].map((k) =>
          ytCall("search", { query: q, params: SEARCH_PARAMS[k] })
            .then((r) => all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter(Boolean))
            .catch(() => [])
        ),
      );
      return json({
        tracks: songs.filter((x: any) => x.kind === "track").slice(0, 25),
        albums: albums.filter((x: any) => x.kind === "album").slice(0, 20),
        artists: artists.filter((x: any) => x.kind === "artist").slice(0, 12),
        playlists: playlists.filter((x: any) => x.kind === "playlist").slice(0, 20),
      });
    }
    case "album": {
      const id = p.get("id")!;
      const r = await ytCall("browse", { browseId: id });
      const head = first(r, "musicResponsiveHeaderRenderer") ?? first(r, "musicDetailHeaderRenderer") ?? {};
      const title = text(head.title);
      const art = thumb(head.thumbnail);
      const strap = text(head.straplineTextOne) || (head.subtitle?.runs ?? []).filter((x: any) => x.navigationEndpoint).map((x: any) => x.text).join(", ");
      const sub = text(head.subtitle);
      const artistId = first(head.straplineTextOne, "browseEndpoint")?.browseId ?? "";
      const tracks = all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x, art, strap, title)).filter((x: any) => x?.kind === "track")
        .map((t: any) => ({ ...t, artist: t.artist || strap, artistId: t.artistId || artistId, album: title, albumId: id }));
      return json({ kind: "album", src: "yt", id, title, sub: strap || sub, info: sub, art, artistId, tracks });
    }
    case "playlist": {
      let id = p.get("id")!;
      if (id.startsWith("OLAK5uy")) {
        // Album saved as a playlist: open the real album.
        const r0 = await ytCall("browse", { browseId: `VL${id}` });
        const mp = JSON.stringify(r0).match(/"(MPREb_[A-Za-z0-9_-]+)"/);
        if (mp) return await yt(req, "album", new URLSearchParams({ id: mp[1] }));
      }
      if (id.startsWith("RD")) {
        const r = await ytCall("next", { playlistId: id, isAudioOnly: true });
        const tracks = all(r, "playlistPanelVideoRenderer").map((v: any) => {
          const runs = v.longBylineText?.runs ?? [];
          const artists = runs.filter((x: any) => x.navigationEndpoint?.browseEndpoint?.browseId?.startsWith("UC"));
          return { kind: "track", src: "yt", id: `yt_${v.videoId}`, vid: v.videoId, title: text(v.title), artist: artists.map((x: any) => x.text).join(", ") || runs[0]?.text || "", artistId: artists[0]?.navigationEndpoint?.browseEndpoint?.browseId ?? "", album: "", duration: dur(text(v.lengthText)), art: thumb(v.thumbnail) };
        });
        return json({ kind: "playlist", src: "yt", id, title: p.get("title") ?? "Mix", sub: "YouTube Music", art: tracks[0]?.art ?? null, tracks });
      }
      const r = await ytCall("browse", { browseId: id.startsWith("VL") ? id : `VL${id}` }, tok);
      const owned = !!first(r, "musicEditablePlaylistDetailHeaderRenderer");
      const head = first(r, "musicResponsiveHeaderRenderer") ?? first(r, "musicDetailHeaderRenderer") ?? first(r, "musicEditablePlaylistDetailHeaderRenderer") ?? {};
      const art = thumb(head.thumbnail);
      let tracks = all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter((x: any) => x?.kind === "track");
      let cont = first(r, "continuationCommand")?.token ?? first(r, "nextContinuationData")?.continuation;
      for (let i = 0; cont && i < 4; i++) {
        const c = await ytCall("browse", { continuation: cont }, tok).catch(() => null);
        if (!c) break;
        tracks = tracks.concat(all(c, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter((x: any) => x?.kind === "track"));
        cont = first(c, "continuationCommand")?.token ?? first(c, "nextContinuationData")?.continuation;
      }
      return json({ kind: "playlist", src: "yt", id, owned, title: text(head.title), sub: text(head.straplineTextOne) || text(head.subtitle), info: text(head.secondSubtitle), art: art ?? tracks[0]?.art ?? null, tracks });
    }
    case "artist": {
      const id = p.get("id")!;
      const r = await ytCall("browse", { browseId: id });
      const head = first(r, "musicImmersiveHeaderRenderer") ?? first(r, "musicVisualHeaderRenderer") ?? first(r, "musicResponsiveHeaderRenderer") ?? {};
      const name = text(head.title);
      const art = thumb(head.thumbnail);
      const songShelf = first(r, "musicShelfRenderer");
      const tracks = songShelf ? all(songShelf, "musicResponsiveListItemRenderer").map((x) => ytRow(x, null, name)).filter((x: any) => x?.kind === "track") : [];
      const shelves = ytShelves(r);
      const pick = (re: RegExp) => shelves.find((s) => re.test(s.title))?.items.filter((x: any) => x.kind === "album") ?? [];
      return json({
        kind: "artist", src: "yt", id, title: name, art,
        sub: text(head.monthlyListenerCount) || text(first(head, "subscribeButtonRenderer")?.subscriberCountText),
        tracks,
        albums: pick(/album/i),
        singles: pick(/single|ep/i),
        shelves: shelves.filter((s) => !/album|single|\bep/i.test(s.title)),
      });
    }
    case "format": {
      const vid = p.get("id") ?? "";
      const a = await ytAudio(vid, p.get("q") ?? "Best");
      return json({ label: a.label });
    }
    case "audio": {
      // Streams the audio through here: YouTube ties stream URLs to the IP that asked for them.
      const vid = p.get("id") ?? "";
      if (!/^[A-Za-z0-9_-]{11}$/.test(vid)) throw new HttpError(400, "Bad video id");
      const q = ["Best", "Balanced", "Light", "Saver"].includes(p.get("q") ?? "") ? p.get("q")! : "Best";
      let a = await ytAudio(vid, q);
      const range = req.headers.get("range") ?? "bytes=0-";
      let r = await fetch(a.url, { headers: { range, "user-agent": a.ua } });
      if (r.status === 403 || r.status === 410) {
        audioCache.delete(`${vid}:${q}`);
        a = await ytAudio(vid, q);
        r = await fetch(a.url, { headers: { range, "user-agent": a.ua } });
      }
      if (!r.ok && r.status !== 206) throw new HttpError(502, `YouTube audio HTTP ${r.status}`);
      const h: Record<string, string> = { ...CORS, "content-type": a.mime || "audio/mp4", "accept-ranges": "bytes", "cache-control": "private, max-age=3600", "x-quality": a.label };
      for (const k of ["content-range", "content-length"]) {
        const v = r.headers.get(k);
        if (v) h[k] = v;
      }
      return new Response(r.body, { status: r.status, headers: h });
    }
  }
  throw new HttpError(404, "Unknown YouTube Music action");
}


// ═══════════════════════════════ Account (linked from the Android app) ═══════════════════════════════

type YtAuth = { cookie?: string; access?: string; refresh?: string; expires?: number; name?: string; photo?: string | null };
const SCOPE = "https://www.googleapis.com/auth/youtube";
const clientId = () => (Deno.env.get("GOOGLE_CLIENT_ID") ?? "").trim();
const clientSecret = () => (Deno.env.get("GOOGLE_CLIENT_SECRET") ?? "").trim();
async function google(path: string, params: Record<string, string>) {
  const r = await fetch(`https://oauth2.googleapis.com/${path}`, {
    method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" }, body: new URLSearchParams(params),
  });
  let j: any = {};
  try { j = await r.json(); } catch { /* */ }
  return { status: r.status, j };
}
async function fresh(a: YtAuth): Promise<[YtAuth, boolean]> {
  if (!a.access || (a.expires && Date.now() < a.expires - 60_000) || !a.refresh) return [a, false];
  const { status, j } = await google("token", { client_id: clientId(), client_secret: clientSecret(), refresh_token: a.refresh, grant_type: "refresh_token" });
  if (status !== 200) throw new HttpError(401, EXPIRED);
  return [{ ...a, access: j.access_token, expires: Date.now() + (j.expires_in ?? 3600) * 1000 }, true];
}
// ── Official YouTube Data API (used with Google sign-in; YouTube Music's own API rejects those tokens)
async function gapi(tok: string, path: string, init: { method?: string; body?: unknown } = {}) {
  const r = await fetch(`https://www.googleapis.com/youtube/v3/${path}`, {
    method: init.method ?? "GET",
    headers: { authorization: `Bearer ${tok}`, ...(init.body ? { "content-type": "application/json" } : {}) },
    body: init.body ? JSON.stringify(init.body) : undefined,
  });
  if (r.status === 204) return {};
  const j = await r.json().catch(() => ({}));
  if (r.status === 401) throw new HttpError(401, EXPIRED);
  if (!r.ok) {
    const why = j?.error?.errors?.[0]?.reason ?? j?.error?.message ?? `HTTP ${r.status}`;
    throw new HttpError(502, why === "quotaExceeded" ? "YouTube's daily limit for this app is used up. It resets at midnight Pacific time." : `YouTube said: ${why}`);
  }
  return j;
}
const bestThumb = (t: any) => (t?.maxres ?? t?.standard ?? t?.high ?? t?.medium ?? t?.default)?.url ?? null;
const isoDur = (s?: string) => { const m = s?.match(/PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?/); return m ? (+(m[1] ?? 0)) * 3600 + (+(m[2] ?? 0)) * 60 + (+(m[3] ?? 0)) : 0; };
const cleanArtist = (s?: string) => (s ?? "").replace(/ - Topic$/, "").replace(/VEVO$/, "");
async function gapiAll(tok: string, path: string, maxPages = 10) {
  let items: any[] = [], token = "";
  for (let i = 0; i < maxPages; i++) {
    const j = await gapi(tok, `${path}&maxResults=50${token ? `&pageToken=${token}` : ""}`);
    items = items.concat(j.items ?? []);
    if (!j.nextPageToken) break;
    token = j.nextPageToken;
  }
  return items;
}
/** Playlist items as tracks; [entry] is the playlist item id (needed to remove or move it). */
async function gapiTracks(tok: string, playlistId: string, maxPages = 10, musicOnly = false) {
  const items = (await gapiAll(tok, `playlistItems?part=snippet,contentDetails&playlistId=${encodeURIComponent(playlistId)}`, maxPages))
    .filter((x) => x.snippet?.resourceId?.videoId && x.snippet?.title !== "Deleted video" && x.snippet?.title !== "Private video");
  const durs = new Map<string, number>();
  const music = new Set<string>();
  for (let i = 0; i < items.length; i += 50) {
    const ids = items.slice(i, i + 50).map((x) => x.snippet.resourceId.videoId).join(",");
    const v = await gapi(tok, `videos?part=contentDetails,snippet&id=${ids}`).catch(() => ({ items: [] }));
    for (const x of v.items ?? []) {
      durs.set(x.id, isoDur(x.contentDetails?.duration));
      // Music category, or an auto-generated "Artist - Topic" song.
      if (x.snippet?.categoryId === "10" || / - Topic$/.test(x.snippet?.channelTitle ?? "")) music.add(x.id);
    }
  }
  return items.filter((x) => !musicOnly || music.has(x.snippet.resourceId.videoId)).map((x) => {
    const vid = x.snippet.resourceId.videoId;
    return { kind: "track", src: "yt", id: `yt_${vid}`, vid, title: x.snippet.title, artist: cleanArtist(x.snippet.videoOwnerChannelTitle), artistId: x.snippet.videoOwnerChannelId ?? "", album: "", duration: durs.get(vid) ?? 0, art: bestThumb(x.snippet.thumbnails), entry: x.id, pos: x.snippet.position };
  });
}
async function gapiMe(tok: string) {
  const j = await gapi(tok, "channels?part=snippet&mine=true").catch(() => null);
  const c = j?.items?.[0];
  return { id: c?.id ?? "", name: c?.snippet?.title || "YouTube Music", photo: bestThumb(c?.snippet?.thumbnails) };
}
async function apiAccount(a: YtAuth, action: string, p: URLSearchParams, body: any, out: (d: unknown) => Response, send: (r: Response) => Response, req: Request): Promise<Response> {
  const tok = a.access!;
  switch (action) {
    case "me": return out({ name: a.name, photo: a.photo });
    case "home": return send(await yt(req, "home", p));
    case "likes": return out({ tracks: await gapiTracks(tok, "LL", 20, true) });
    case "library": {
      const [lists, subs] = await Promise.all([
        gapiAll(tok, "playlists?part=snippet,contentDetails&mine=true", 6).catch(() => []),
        gapiAll(tok, "subscriptions?part=snippet&mine=true&order=alphabetical", 6).catch(() => []),
      ]);
      return out({
        playlists: lists.map((x) => ({ kind: "playlist", src: "yt", id: x.id, title: x.snippet.title, sub: `${x.contentDetails?.itemCount ?? 0} songs`, art: bestThumb(x.snippet.thumbnails) })),
        albums: [],
        artists: subs.map((x) => ({ kind: "artist", src: "yt", id: x.snippet.resourceId.channelId, title: cleanArtist(x.snippet.title), sub: "Artist", art: bestThumb(x.snippet.thumbnails) })),
      });
    }
    case "playlist": {
      const id = String(p.get("id") ?? "").replace(/^VL/, "");
      const [meta, me] = await Promise.all([gapi(tok, `playlists?part=snippet,contentDetails&id=${encodeURIComponent(id)}`), gapiMe(tok)]);
      const pl = meta.items?.[0];
      // Not one of yours (or an auto playlist): show YouTube Music's normal page.
      if (!pl) return send(await yt(req, "playlist", p));
      const tracks = await gapiTracks(tok, id, 10);
      return out({ kind: "playlist", src: "yt", id, title: pl.snippet.title, sub: `${pl.snippet.channelTitle} · ${tracks.length} songs`, art: bestThumb(pl.snippet.thumbnails) ?? tracks[0]?.art ?? null, tracks, owned: !!me.id && pl.snippet.channelId === me.id });
    }
    case "like": {
      if (body?.playlistId) throw new HttpError(400, "Saving other people's playlists isn't available with Google sign-in yet.");
      await gapi(tok, `videos/rate?id=${encodeURIComponent(String(body?.videoId ?? ""))}&rating=${body?.on === false ? "none" : "like"}`, { method: "POST" });
      return out({ ok: true });
    }
    case "create": {
      const pl = await gapi(tok, "playlists?part=snippet,status", { method: "POST", body: { snippet: { title: String(body?.title ?? "New playlist").slice(0, 150) }, status: { privacyStatus: "private" } } });
      for (const v of (body?.videoIds ?? []).slice(0, 50)) await gapi(tok, "playlistItems?part=snippet", { method: "POST", body: { snippet: { playlistId: pl.id, resourceId: { kind: "youtube#video", videoId: v } } } });
      return out({ id: pl.id });
    }
    case "edit": {
      const id = String(body?.playlistId ?? "").replace(/^VL/, "");
      if (body?.add) await gapi(tok, "playlistItems?part=snippet", { method: "POST", body: { snippet: { playlistId: id, resourceId: { kind: "youtube#video", videoId: body.add } } } });
      if (body?.remove) await gapi(tok, `playlistItems?id=${encodeURIComponent(body.remove.entry)}`, { method: "DELETE" });
      if (body?.rename) await gapi(tok, "playlists?part=snippet", { method: "PUT", body: { id, snippet: { title: String(body.rename).slice(0, 150) } } });
      if (body?.move) {
        const list = await gapiTracks(tok, id, 10);
        const from = list.findIndex((t) => t.entry === body.move.entry);
        if (from < 0) throw new HttpError(404, "That song isn't in the playlist anymore.");
        let to = body.move.before ? list.findIndex((t) => t.entry === body.move.before) : list.length;
        if (to < 0) to = list.length;
        if (to > from) to -= 1;
        await gapi(tok, "playlistItems?part=snippet", { method: "PUT", body: { id: body.move.entry, snippet: { playlistId: id, resourceId: { kind: "youtube#video", videoId: list[from].vid }, position: to } } });
      }
      return out({ ok: true });
    }
  }
  throw new HttpError(404, "Unknown account action");
}

const credOf = (a: YtAuth) => (a.access ? `Bearer ${a.access}` : a.cookie!);
const SB = () => Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE = () => Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const BUCKET = "overridemusic-link";
let keyP: Promise<CryptoKey> | null = null;
const key = () => (keyP ??= crypto.subtle.digest("SHA-256", new TextEncoder().encode(`overridemusic-web|${SERVICE()}`))
  .then((raw) => crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt", "decrypt"])));
const b64 = (u: Uint8Array) => btoa(Array.from(u, (c) => String.fromCharCode(c)).join("")).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const unb64 = (s: string) => Uint8Array.from(atob(s.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
async function seal(data: unknown) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, await key(), new TextEncoder().encode(JSON.stringify(data))));
  return `${b64(iv)}.${b64(ct)}`;
}
async function unseal(s: string): Promise<any> {
  try {
    const [iv, ct] = s.split(".").map(unb64);
    return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv }, await key(), ct)));
  } catch { return null; }
}
async function readAuth(req: Request): Promise<YtAuth | null> {
  const h = req.headers.get("x-yt-auth");
  const a = h ? await unseal(h) : null;
  return a?.cookie || a?.access ? a : null;
}
function store(method: string, path: string, body?: string) {
  return fetch(`${SB()}/storage/v1/${path}`, {
    method, body,
    headers: { authorization: `Bearer ${SERVICE()}`, apikey: SERVICE(), ...(body ? { "content-type": "application/json" } : {}), ...(method === "POST" ? { "x-upsert": "true" } : {}) },
  });
}
async function profile(cred: string) {
  const r = await ytCall("account/account_menu", {}, cred).catch(() => null);
  const h = first(r, "activeAccountHeaderRenderer");
  return { name: text(h?.accountName) || "YouTube Music", photo: thumb(h?.accountPhoto) };
}
// No 0/O/1/I so the code is easy to read off a phone.
const ABC = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const newCode = () => Array.from(crypto.getRandomValues(new Uint8Array(8)), (b) => ABC[b % ABC.length]).join("");
const clean = (c: unknown) => String(c ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");

async function pages(tok: string, browseId: string, pick: (r: any) => any[], max = 6) {
  let r = await ytCall("browse", { browseId }, tok);
  let out = pick(r);
  let cont = first(r, "continuationCommand")?.token ?? first(r, "nextContinuationData")?.continuation;
  for (let i = 0; cont && i < max; i++) {
    r = await ytCall("browse", { continuation: cont }, tok).catch(() => null);
    if (!r) break;
    out = out.concat(pick(r));
    cont = first(r, "continuationCommand")?.token ?? first(r, "nextContinuationData")?.continuation;
  }
  return out;
}
async function account(req: Request, action: string, p: URLSearchParams, body: any): Promise<Response> {
  // Normal Google sign-in: the app opens web-go, Google sends the user back to
  // callback, and the app picks up the session with web-poll (same random state).
  const redirect = `${SB()}/functions/v1/overridemusic/account/callback`;
  const okState = (v: unknown) => /^[A-Za-z0-9_-]{24,64}$/.test(String(v ?? ""));
  if (action === "web-go") {
    const state = p.get("state");
    if (!okState(state)) throw new HttpError(400, "Bad sign-in request.");
    if (!clientId()) throw new HttpError(503, "Sign-in isn't set up on the server yet (missing GOOGLE_CLIENT_ID).");
    const q = new URLSearchParams({ client_id: clientId(), redirect_uri: redirect, response_type: "code", scope: SCOPE, access_type: "offline", prompt: "consent select_account", state: state! });
    return new Response(null, { status: 302, headers: { ...CORS, location: `https://accounts.google.com/o/oauth2/v2/auth?${q}` } });
  }
  if (action === "callback") {
    const app = (Deno.env.get("OVERRIDE_WEB") ?? "https://cashhwocky.github.io/OverrideMusic/app/") + "signed-in.html";
    const back = (r: string) => new Response(null, { status: 302, headers: { location: `${app}?r=${r}` } });
    const state = p.get("state"), code = p.get("code");
    if (!okState(state) || !code) return back(p.get("error") === "access_denied" ? "cancelled" : "failed");
    const { status, j } = await google("token", { client_id: clientId(), client_secret: clientSecret(), code, redirect_uri: redirect, grant_type: "authorization_code" });
    if (status !== 200) return back("failed");
    const { name, photo } = await gapiMe(j.access_token);
    const a: YtAuth = { access: j.access_token, refresh: j.refresh_token, expires: Date.now() + (j.expires_in ?? 3600) * 1000, name, photo };
    await store("POST", "bucket", JSON.stringify({ id: BUCKET, name: BUCKET, public: false })).catch(() => null);
    const r = await store("POST", `object/${BUCKET}/s-${state}.json`, JSON.stringify({ at: Date.now(), s: await seal(a) }));
    return back(r.ok ? "ok" : "failed");
  }
  if (action === "web-poll") {
    const state = String(body?.state ?? "");
    if (!okState(state)) throw new HttpError(400, "Bad sign-in request.");
    const r = await store("GET", `object/authenticated/${BUCKET}/s-${state}.json`);
    if (!r.ok) return json({ pending: true });
    const d = await r.json().catch(() => null);
    await store("DELETE", `object/${BUCKET}/s-${state}.json`).catch(() => null);
    const a = d && Date.now() - d.at < 600_000 ? await unseal(d.s) : null;
    if (!a?.access) throw new HttpError(410, "Sign-in took too long. Try again.");
    return json({ ok: true, name: a.name, photo: a.photo }, 200, { "x-yt-auth": d.s });
  }
  // Google's sign-in for TVs: the user enters a code at google.com/device.
  if (action === "login-start") {
    if (!clientId()) throw new HttpError(503, "Sign-in isn't set up on the server yet (missing GOOGLE_CLIENT_ID).");
    const { status, j } = await google("device/code", { client_id: clientId(), scope: SCOPE });
    if (status !== 200) throw new HttpError(502, j.error === "invalid_client" ? "Google doesn't recognize the server's GOOGLE_CLIENT_ID. Check it in Google Cloud > Credentials." : j.error_description ?? j.error ?? `Google HTTP ${status}`);
    return json({ deviceCode: j.device_code, userCode: j.user_code, url: j.verification_url ?? "https://www.google.com/device", interval: j.interval ?? 5, expiresIn: j.expires_in ?? 1800 });
  }
  if (action === "login-poll") {
    const { status, j } = await google("token", {
      client_id: clientId(), client_secret: clientSecret(), device_code: String(body?.deviceCode ?? ""),
      grant_type: "urn:ietf:params:oauth:grant-type:device_code",
    });
    if (status !== 200) {
      if (j.error === "authorization_pending" || j.error === "slow_down") return json({ pending: true });
      throw new HttpError(400, j.error === "access_denied" ? "Sign-in was cancelled." : j.error_description ?? j.error ?? "Sign-in failed");
    }
    const me = await gapiMe(j.access_token);
    const a: YtAuth = { access: j.access_token, refresh: j.refresh_token, expires: Date.now() + (j.expires_in ?? 3600) * 1000, name: me.name, photo: me.photo };
    return json({ ok: true, ...me }, 200, { "x-yt-auth": await seal(a) });
  }
  // Android app: "Link web app" sends its session and gets a short code.
  if (action === "link-create") {
    const cookie = String(body?.cookie ?? "");
    if (!/SAPISID=/.test(cookie)) throw new HttpError(400, "Sign in to YouTube Music in the app first.");
    if (!SERVICE()) throw new HttpError(503, "The server can't store link codes.");
    await store("POST", "bucket", JSON.stringify({ id: BUCKET, name: BUCKET, public: false })).catch(() => null);
    const code = newCode();
    const r = await store("POST", `object/${BUCKET}/${code}.json`, JSON.stringify({ at: Date.now(), s: await seal({ cookie }) }));
    if (!r.ok) throw new HttpError(502, `Couldn't save the link code (${r.status}).`);
    return json({ code: `${code.slice(0, 4)}-${code.slice(4)}`, expiresIn: 600 });
  }
  // Web app: trade the code for the session.
  if (action === "link-claim") {
    const code = clean(body?.code);
    if (code.length !== 8) throw new HttpError(400, "Enter the 8-character code from the Android app.");
    const r = await store("GET", `object/authenticated/${BUCKET}/${code}.json`);
    if (!r.ok) throw new HttpError(404, "That code didn't work. Check it, or make a new one in the Android app.");
    const d = await r.json().catch(() => null);
    await store("DELETE", `object/${BUCKET}/${code}.json`).catch(() => null);
    const a = d && Date.now() - d.at < 600_000 ? await unseal(d.s) : null;
    if (!a?.cookie) throw new HttpError(410, "That code expired. Make a new one in the Android app.");
    const me = await profile(a.cookie);
    return json({ ok: true, ...me }, 200, { "x-yt-auth": await seal({ cookie: a.cookie, ...me }) });
  }
  const saved = await readAuth(req);
  if (!saved) throw new HttpError(401, "Sign in to YouTube Music first.");
  const [a, changed] = await fresh(saved);
  const tok = credOf(a);
  const sealed = changed ? await seal(a) : null;
  const out = (data: unknown) => json(data, 200, sealed ? { "x-yt-auth": sealed } : {});
  const send = (res: Response) => {
    if (!sealed) return res;
    const h = new Headers(res.headers); h.set("x-yt-auth", sealed);
    return new Response(res.body, { status: res.status, headers: h });
  };
  if (a.access) return await apiAccount(a, action, p, body, out, send, req);
  switch (action) {
    case "me": return out({ name: a.name, photo: a.photo });
    case "home": case "playlist": return send(await yt(req, action, p, tok));
    case "likes": {
      const tracks = await pages(tok, "FEmusic_liked_videos", (r) => all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter((x: any) => x?.kind === "track"), 20);
      return out({ tracks });
    }
    case "library": {
      const cards = (r: any) => all(r, "musicTwoRowItemRenderer").map(ytCard).filter(Boolean);
      const rows = (r: any) => all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter(Boolean);
      const [playlists, albums, artists] = await Promise.all([
        pages(tok, "FEmusic_liked_playlists", cards, 3).catch(() => []),
        pages(tok, "FEmusic_liked_albums", cards, 3).catch(() => []),
        pages(tok, "FEmusic_library_corpus_track_artists", (r) => [...rows(r), ...cards(r)], 3).catch(() => []),
      ]);
      return out({
        playlists: playlists.filter((x: any) => x.kind === "playlist" && x.id !== "LM" && x.id !== "SE"),
        albums: albums.filter((x: any) => x.kind === "album"),
        artists: artists.filter((x: any) => x.kind === "artist"),
      });
    }
    case "like": {
      const on = body?.on !== false;
      const target = body?.playlistId ? { playlistId: body.playlistId } : { videoId: String(body?.videoId ?? "") };
      await ytCall(on ? "like/like" : "like/removelike", { target }, tok);
      return out({ ok: true });
    }
    case "create": {
      const r = await ytCall("playlist/create", { title: String(body?.title ?? "New playlist").slice(0, 150), privacyStatus: "PRIVATE", videoIds: body?.videoIds ?? [] }, tok);
      return out({ id: r.playlistId });
    }
    case "edit": {
      const id = String(body?.playlistId ?? "").replace(/^VL/, "");
      const actions: any[] = [];
      if (body?.add) actions.push({ action: "ACTION_ADD_VIDEO", addedVideoId: body.add, dedupeOption: "DEDUPE_OPTION_SKIP" });
      if (body?.remove) actions.push({ action: "ACTION_REMOVE_VIDEO", setVideoId: body.remove.entry, removedVideoId: body.remove.videoId });
      if (body?.rename) actions.push({ action: "ACTION_SET_PLAYLIST_NAME", playlistName: String(body.rename).slice(0, 150) });
      if (body?.move) actions.push({ action: "ACTION_MOVE_VIDEO_BEFORE", setVideoId: body.move.entry, ...(body.move.before ? { movedSetVideoIdSuccessor: body.move.before } : {}) });
      if (!actions.length) throw new HttpError(400, "Nothing to change");
      const r = await ytCall("browse/edit_playlist", { playlistId: id, actions }, tok);
      if (r.status && r.status !== "STATUS_SUCCEEDED") throw new HttpError(502, "YouTube Music didn't accept that change.");
      return out({ ok: true });
    }
  }
  throw new HttpError(404, "Unknown account action");
}

// ═══════════════════════════════ Router ═══════════════════════════════

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { headers: CORS });
  const url = new URL(req.url);
  // Path looks like /overridemusic/<action> (or /functions/v1/overridemusic/...).
  const parts = url.pathname.split("/").filter(Boolean);
  const at = parts.indexOf("overridemusic");
  const [action, sub] = parts.slice(at + 1);
  let body: any = null;
  if (req.method === "POST") { try { body = await req.json(); } catch { /* */ } }
  try {
    if (!action) return json({ ok: true, app: "OverrideMusic web", version: 4, signIn: !!clientId(), link: true });
    if (action === "account") return await account(req, sub ?? "", url.searchParams, body);
    return await yt(req, action, url.searchParams);
  } catch (e) {
    const status = e instanceof HttpError ? e.status : 500;
    return json({ error: (e as Error).message || "Something went wrong" }, status);
  }
});
