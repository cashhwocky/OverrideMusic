// OverrideMusic web: a small server between the web app and YouTube Music.
// Browsers can't call YouTube Music directly (CORS, and stream links are tied
// to the IP that asked for them), so the web app calls this function instead.
// No accounts, no storage, no logs: every request is answered and forgotten.
//
// Deploy:  npx supabase functions deploy overridemusic --no-verify-jwt --project-ref <ref>

const CORS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "content-type, range, authorization, apikey, x-client-info",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Expose-Headers": "content-range, content-length, accept-ranges, x-quality",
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

async function ytCall(endpoint: string, body: Record<string, unknown>) {
  const ctx = {
    client: { clientName: "WEB_REMIX", clientVersion: WEB_VERSION, hl: "en", gl: "US", ...(visitorData ? { visitorData } : {}) },
  };
  const r = await fetch(`${YTM}/${endpoint}?prettyPrint=false`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      "user-agent": WEB_UA,
      origin: "https://music.youtube.com",
      referer: "https://music.youtube.com/",
      "x-youtube-client-name": "67",
      "x-youtube-client-version": WEB_VERSION,
      ...(visitorData ? { "x-goog-visitor-id": visitorData } : {}),
    },
    body: JSON.stringify({ context: ctx, ...body }),
  });
  if (!r.ok) throw new HttpError(502, `YouTube Music HTTP ${r.status}`);
  const j = await r.json();
  if (!visitorData && j?.responseContext?.visitorData) visitorData = j.responseContext.visitorData;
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
  for (const c of PLAYER_CLIENTS) {
    try {
      const r = await fetch(`https://www.youtube.com/youtubei/v1/player?prettyPrint=false`, {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "user-agent": c.ua,
          "x-youtube-client-name": c.id,
          "x-youtube-client-version": c.version,
          ...(visitorData ? { "x-goog-visitor-id": visitorData } : {}),
        },
        body: JSON.stringify({
          videoId,
          contentCheckOk: true,
          racyCheckOk: true,
          context: { client: { clientName: c.name, clientVersion: c.version, hl: "en", gl: "US", ...c.extra, ...(visitorData ? { visitorData } : {}) } },
        }),
      });
      const j = await r.json();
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

async function yt(req: Request, action: string, p: URLSearchParams): Promise<Response> {
  switch (action) {
    case "home": {
      const r = await ytCall("browse", { browseId: "FEmusic_home" });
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
      const r = await ytCall("browse", { browseId: id.startsWith("VL") ? id : `VL${id}` });
      const head = first(r, "musicResponsiveHeaderRenderer") ?? first(r, "musicDetailHeaderRenderer") ?? first(r, "musicEditablePlaylistDetailHeaderRenderer") ?? {};
      const art = thumb(head.thumbnail);
      let tracks = all(r, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter((x: any) => x?.kind === "track");
      let cont = first(r, "continuationCommand")?.token ?? first(r, "nextContinuationData")?.continuation;
      for (let i = 0; cont && i < 4; i++) {
        const c = await ytCall("browse", { continuation: cont }).catch(() => null);
        if (!c) break;
        tracks = tracks.concat(all(c, "musicResponsiveListItemRenderer").map((x) => ytRow(x)).filter((x: any) => x?.kind === "track"));
        cont = first(c, "continuationCommand")?.token ?? first(c, "nextContinuationData")?.continuation;
      }
      return json({ kind: "playlist", src: "yt", id, title: text(head.title), sub: text(head.straplineTextOne) || text(head.subtitle), info: text(head.secondSubtitle), art: art ?? tracks[0]?.art ?? null, tracks });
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

// ═══════════════════════════════ Router ═══════════════════════════════

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { headers: CORS });
  const url = new URL(req.url);
  // Path looks like /overridemusic/<action> (or /functions/v1/overridemusic/...).
  const parts = url.pathname.split("/").filter(Boolean);
  const at = parts.indexOf("overridemusic");
  const [action] = parts.slice(at + 1);
  try {
    if (!action) return json({ ok: true, app: "OverrideMusic web", version: 1 });
    return await yt(req, action, url.searchParams);
  } catch (e) {
    const status = e instanceof HttpError ? e.status : 500;
    return json({ error: (e as Error).message || "Something went wrong" }, status);
  }
});
