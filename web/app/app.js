/* OverrideMusic — web app.
 * Mirrors the Android app: same palette, Outfit type, setup, Daily spin,
 * turntable player, groove seek bar and sheets. Vanilla JS, no build step.
 * One <audio> element plays everything so iPhone keeps playing in the
 * background and shows lock screen controls (Media Session). */
"use strict";

// ═══════════════════════════════ Basics ═══════════════════════════════
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
const clock = (sec) => { sec = Math.max(0, Math.floor(sec || 0)); return `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, "0")}`; };

const SHADES = [
  ["Tangerine", "#FF916A"], ["Lemon", "#E2F77D"], ["Mint", "#6FE6C0"],
  ["Glacier", "#83BBFF"], ["Override purple", "#D3B6FF"], ["Guava", "#FF87BA"],
];
const INK = "#111017", S1 = "#1C1927", S2 = "#2C293C", WHITE = "#EEEAF8";
const BRAND_LIGHT = "#FFE1FC", BRAND_MID = "#BC9AFF", BRAND_DEEP = "#7451FF";
const QUALITY = [
  ["Best", "Best available", "Highest bitrate the service offers"],
  ["Balanced", "Balanced", "Closest to 128 kbps"],
  ["Light", "Light", "Closest to 64 kbps"],
  ["Saver", "Data saver", "Lowest available bitrate"],
];
const POOLS = [["Blend", "All picks"], ["Likes", "Liked songs"], ["Recent", "Recent"], ["Explore", "Discover"]];
const KINDS = [["songs", "Songs"], ["artists", "Artists"], ["albums", "Albums"], ["playlists", "Playlists"], ["videos", "Videos"]];

const DEF = {
  intro: false, accent: 4, quality: "Best", speed: 1, vinyl: false, lyricSize: 24,
  likes: [], recent: [], queries: [], playlists: [], saved: [],
  queue: [], idx: -1, shuffle: false, repeat: "off", pos: 0,
  pool: "Blend", minutes: 30, remix: 0, kind: "songs", libMode: 0,
  yt: null, ytName: "", ytPhoto: "", ytLikes: [],
};
const S = Object.assign({}, DEF, (() => { try { return JSON.parse(localStorage.getItem("override") || "{}"); } catch { return {}; } })());
let saveT = 0;
const save = () => { clearTimeout(saveT); saveT = setTimeout(() => { try { localStorage.setItem("override", JSON.stringify(S)); } catch {} }, 150); };
const SERVER = () => (S.server || window.OVERRIDE_SERVER).replace(/\/$/, "");
const signedIn = () => !!S.yt;
const tone = () => SHADES[S.accent]?.[1] || SHADES[4][1];
function applyAccent() {
  document.documentElement.style.setProperty("--accent", tone());
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", INK);
}
applyAccent();

function snack(msg, ms = 2600) {
  const t = $("#snack");
  t.textContent = msg;
  t.classList.add("show");
  clearTimeout(snack.t);
  snack.t = setTimeout(() => t.classList.remove("show"), ms);
}
// Haptics: vibrate on Android browsers; on iPhone (iOS 18+) toggling a switch input taps the Taptic Engine.
const hapticLabel = (() => {
  const l = document.createElement("label");
  l.setAttribute("aria-hidden", "true");
  l.style.cssText = "position:fixed;left:-99px;top:-99px;width:1px;height:1px;overflow:hidden;opacity:0;pointer-events:none";
  l.innerHTML = '<input type="checkbox" switch tabindex="-1">';
  document.body.appendChild(l);
  return l;
})();
const buzz = () => {
  try { if (navigator.vibrate) { navigator.vibrate(8); return; } } catch {}
  try { hapticLabel.click(); } catch {}
};

// ═══════════════════════════════ Icons ═══════════════════════════════
const F = (d) => `<path fill="currentColor" stroke="none" d="${d}"/>`;
const P = {
  home: F("M10.2 3.6a2.8 2.8 0 0 1 3.6 0l6.2 5.2c.6.5 1 1.3 1 2.1V19a2 2 0 0 1-2 2h-3.6a1 1 0 0 1-1-1v-4.6a1 1 0 0 0-1-1h-2.8a1 1 0 0 0-1 1V20a1 1 0 0 1-1 1H5a2 2 0 0 1-2-2v-8.1c0-.8.4-1.6 1-2.1z"),
  search: '<circle cx="10.5" cy="10.5" r="6.5" stroke-width="2.4"/><path d="m15.5 15.5 5 5" stroke-width="2.6"/>',
  lib: F("M8 2h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zm7 3v6.6A2.5 2.5 0 1 0 16.5 14V8H19V5zM2 7a1 1 0 0 1 2 0v13a1 1 0 0 0 1 1h13a1 1 0 0 1 0 2H5a3 3 0 0 1-3-3z"),
  play: F("M8 5.6v12.8a1.2 1.2 0 0 0 1.8 1l10-6.4a1.2 1.2 0 0 0 0-2l-10-6.4A1.2 1.2 0 0 0 8 5.6z"),
  pause: F("M7 4.5h3a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-13a1 1 0 0 1 1-1zm7 0h3a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1v-13a1 1 0 0 1 1-1z"),
  next: F("M5.5 6.9v10.2a1.2 1.2 0 0 0 1.9 1l7-5.1a1.2 1.2 0 0 0 0-2l-7-5.1a1.2 1.2 0 0 0-1.9 1zM17 6h1.6a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H17a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1z"),
  prev: F("M18.5 6.9v10.2a1.2 1.2 0 0 1-1.9 1l-7-5.1a1.2 1.2 0 0 1 0-2l7-5.1a1.2 1.2 0 0 1 1.9 1zM7 6H5.4a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1H7a1 1 0 0 0 1-1V7a1 1 0 0 0-1-1z"),
  shuffle: '<path d="M16 4h4v4M4 20 20 4M20 16v4h-4M15 15l5 5M4 4l5 5"/>',
  repeat: '<path d="m17 2 4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3"/>',
  repeat1: '<path d="m17 2 4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3"/><path d="M11 10.2h1.3v4.6"/>',
  refresh: '<path d="M20 12a8 8 0 1 1-2.6-5.9M20 4v5h-5"/>',
  tune: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
  more: F("M5 10a2 2 0 1 1 0 4 2 2 0 0 1 0-4zm7 0a2 2 0 1 1 0 4 2 2 0 0 1 0-4zm7 0a2 2 0 1 1 0 4 2 2 0 0 1 0-4z"),
  chev: '<path d="m9 6 6 6-6 6"/>',
  back: '<path d="M20 12H5M11 5l-7 7 7 7"/>',
  down: '<path d="m6 9 6 6 6-6"/>',
  album: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="2.6"/>',
  square: '<rect x="5" y="5" width="14" height="14" rx="1.5"/>',
  eq: '<path d="M4 10v4M8 6v12M12 3v18M16 7v10M20 10v4"/>',
  expand: '<path d="m7 10 5 5 5-5"/>',
  addc: '<circle cx="12" cy="12" r="9"/><path d="M12 8v8M8 12h8"/>',
  checkc: F("M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm4.3 6.3-5.6 5.6-2.4-2.4a1 1 0 1 0-1.4 1.4l3.1 3.1a1 1 0 0 0 1.4 0l6.3-6.3a1 1 0 0 0-1.4-1.4z"),
  quote: F("M4 7.5A2.5 2.5 0 0 1 6.5 5h2A2.5 2.5 0 0 1 11 7.5v3.2c0 3.1-1.7 5.5-4.4 6.8a.9.9 0 0 1-1-1.5c1-1 1.5-2 1.6-3H6.5A2.5 2.5 0 0 1 4 10.5zm9 0A2.5 2.5 0 0 1 15.5 5h2A2.5 2.5 0 0 1 20 7.5v3.2c0 3.1-1.7 5.5-4.4 6.8a.9.9 0 0 1-1-1.5c1-1 1.5-2 1.6-3h-.7a2.5 2.5 0 0 1-2.5-2.5z"),
  moon: F("M12.3 2.1a.8.8 0 0 1 .8 1.2 7.5 7.5 0 0 0 9.5 10.4.8.8 0 0 1 1 1.1A10.5 10.5 0 1 1 12.3 2.1z"),
  queue: '<path d="M4 6h13M4 11h13M4 16h8"/>' + F("M16 13.4v6.2a.6.6 0 0 0 .9.5l4.6-3.1a.6.6 0 0 0 0-1l-4.6-3.1a.6.6 0 0 0-.9.5z"),
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  cancel: F("M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm-3.3 5.3a1 1 0 0 0-1.4 1.4L10.6 12l-3.3 3.3a1 1 0 1 0 1.4 1.4l3.3-3.3 3.3 3.3a1 1 0 0 0 1.4-1.4L13.4 12l3.3-3.3a1 1 0 0 0-1.4-1.4L12 10.6z"),
  history: '<path d="M3.5 12a8.5 8.5 0 1 0 2.5-6M3 4v4h4"/><path d="M12 8v4.5l3 1.8"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  bookmark: F("M6 3h12a1 1 0 0 1 1 1v16.2a.8.8 0 0 1-1.3.6L12 16.7l-5.7 4.1a.8.8 0 0 1-1.3-.6V4a1 1 0 0 1 1-1z"),
  bookmarko: '<path d="M6 3h12v17.5l-6-4.3-6 4.3z"/>',
  swap: '<path d="M8 4v15M4 8l4-4 4 4M16 20V5M20 16l-4 4-4-4"/>',
  edit: '<path d="M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16z"/>',
  note: F("M18 3.2v11.3a3.5 3.5 0 1 1-2-3.2V7.4l-7 1.6v7.5a3.5 3.5 0 1 1-2-3.2V6.4a1 1 0 0 1 .8-1l9-2a1 1 0 0 1 1.2 1z"),
  qmusic: '<path d="M3 6h12M3 11h12M3 16h7"/>' + F("M19 6.5v8.3a2.6 2.6 0 1 1-1.6-2.4V5.8a.8.8 0 0 1 1-.8l2.4.6a.8.8 0 0 1-.4 1.6z"),
  person: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0 1 16 0"/>',
  heart: F("M12 21s-8.5-5.3-8.5-11.6A4.8 4.8 0 0 1 12 6.6a4.8 4.8 0 0 1 8.5 2.8C20.5 15.7 12 21 12 21z"),
  link: '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
  share: '<circle cx="18" cy="5" r="2.5"/><circle cx="6" cy="12" r="2.5"/><circle cx="18" cy="19" r="2.5"/><path d="m8.2 10.8 7.6-4.4M8.2 13.2l7.6 4.4"/>',
  speed: '<path d="M12 13l4-4M4.6 18a9 9 0 1 1 14.8 0"/>',
  up: '<path d="M12 19V5M5 12l7-7 7 7"/>',
  dn: '<path d="M12 5v14M5 12l7 7 7-7"/>',
  remc: '<circle cx="12" cy="12" r="9"/><path d="M8 12h8"/>',
  pladd: '<path d="M3 6h12M3 11h12M3 16h7M17 13v8M13 17h8"/>',
  plplay: '<path d="M3 6h12M3 11h12M3 16h7"/>' + F("M15 14v6.4a.6.6 0 0 0 .9.5l5-3.2a.6.6 0 0 0 0-1l-5-3.2a.6.6 0 0 0-.9.5z"),
  tminus: '<path d="M3 18 8 6l5 12M4.6 14h6.8M15 12h6"/>',
  tplus: '<path d="M3 18 8 6l5 12M4.6 14h6.8M15 12h6M18 9v6"/>',
  dl: '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>',
  check: '<path d="m5 12.5 4.5 4.5L19 7"/>',
  arrow: '<path d="M4 12h15M13 5l7 7-7 7"/>',
};
const ic = (n, s = 24, extra = "") =>
  `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" ${extra}>${P[n] ?? ""}</svg>`;
const MARK = (s = 38) => `<svg width="${s}" height="${s}" viewBox="0 0 108 108"><defs><linearGradient id="om${s}" x1="28" y1="30" x2="73" y2="80" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#FFE1FC"/><stop offset=".5" stop-color="#BC9AFF"/><stop offset="1" stop-color="#7451FF"/></linearGradient></defs><path fill="url(#om${s})" d="M42,32 C37,32 34.8,35 33.1,40 L24,65 Q21.9,72 28.8,72 Q34,72 36.3,65 L46.2,39 Q48.6,32 42,32 Z M58.7,26 Q53.8,26 51.5,32 L35.5,75 Q33.1,82 40.5,82 Q45.7,82 47.7,76 L63.7,33 Q66.3,26 58.7,26 Z M72.4,36 Q67,33 64.5,40 L52.7,71 Q50.4,78 57.6,75 L85.7,58 Q91.8,54 86,49 Z"/></svg>`;
const brand = () => `<div class="brand">${MARK(38)}<b>Override</b><span>Music</span></div>`;

// ═══════════════════════════════ Server ═══════════════════════════════
const mem = new Map();
async function api(path, cache = 0, body = null) {
  const key = (signedIn() ? "u:" : "g:") + path;
  const hit = cache && !body && mem.get(key);
  if (hit && hit.until > Date.now()) return hit.data;
  const headers = {};
  if (S.yt) headers["x-yt-auth"] = S.yt;
  if (body) headers["content-type"] = "application/json";
  let r;
  try { r = await fetch(`${SERVER()}/${path}`, { method: body ? "POST" : "GET", headers, body: body ? JSON.stringify(body) : undefined }); }
  catch { throw new Error("No connection. Check your internet and try again."); }
  const nt = r.headers.get("x-yt-auth");
  if (nt) { S.yt = nt; save(); }
  let data = {};
  try { data = await r.json(); } catch {}
  if (!r.ok) {
    if (r.status === 401 && path.startsWith("account/") && S.yt && !path.startsWith("account/link") && !path.startsWith("account/login")) { signOut(true); snack("Your YouTube Music sign-in expired. Sign in again in Settings."); }
    throw new Error(data.error || `YouTube Music didn't answer (${r.status}).`);
  }
  if (cache) mem.set(key, { data, until: Date.now() + cache * 1000 });
  return data;
}
// Signed in, some calls go through the account (personal home, your playlists).
const acct = (path) => (signedIn() ? `account/${path}` : path);

// ═══════════════════════════════ Canvas art (ported from the app) ═══════════════════════════════
function mix(a, b, t) {
  const p = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
  const A = p(a), B = p(b);
  return `rgb(${A.map((v, i) => Math.round(v + (B[i] - v) * t)).join(",")})`;
}
function alpha(hex, a) { const n = parseInt(hex.slice(1), 16); return `rgba(${n >> 16},${(n >> 8) & 255},${n & 255},${a})`; }
const rad = (d) => (d * Math.PI) / 180;
function star(x, px, py, r) {
  x.save(); x.translate(px, py); x.beginPath();
  x.moveTo(0, -r); x.quadraticCurveTo(.08 * r, -.08 * r, r, 0); x.quadraticCurveTo(.08 * r, .08 * r, 0, r);
  x.quadraticCurveTo(-.08 * r, .08 * r, -r, 0); x.quadraticCurveTo(-.08 * r, -.08 * r, 0, -r);
  x.fillStyle = WHITE; x.fill(); x.restore();
}
/** The record: static grooves, turning label and highlights. */
function vinyl(x, cx, cy, r, turn, t) {
  const dark = "#0B0912";
  let g = x.createLinearGradient(cx - r, cy - r, cx + r, cy + r);
  [BRAND_LIGHT, t, BRAND_MID, BRAND_DEEP].forEach((c, i) => g.addColorStop(i / 3, c));
  x.fillStyle = g; x.beginPath(); x.arc(cx, cy, r, 0, 7); x.fill();
  x.fillStyle = dark; x.beginPath(); x.arc(cx, cy, r * .987, 0, 7); x.fill();
  if (x.createConicGradient) {
    const cg = x.createConicGradient(rad(turn * .15), cx, cy);
    ["#0B0912", "#30273F", "#8678A7", "#393045", "#0B0912", "#0B0912", "#302640", "#64578C", "#30283C", "#0B0912", "#0B0912"]
      .forEach((c, i, a) => cg.addColorStop(i / (a.length - 1), c));
    x.fillStyle = cg; x.beginPath(); x.arc(cx, cy, r * .966, 0, 7); x.fill();
  }
  x.strokeStyle = "rgba(0,0,0,.57)";
  for (let i = 0; i < 63; i++) { x.lineWidth = ((i % 13 === 0) ? 2.1 : .8) * r / 240; x.beginPath(); x.arc(cx, cy, r * (.385 + i * .0092), 0, 7); x.stroke(); }
  x.fillStyle = "#000"; x.beginPath(); x.arc(cx, cy, r * .37, 0, 7); x.fill();
  x.save(); x.translate(cx, cy); x.rotate(rad(turn));
  const L = r * .342;
  g = x.createLinearGradient(-L, -L * .6, L, L);
  [BRAND_LIGHT, t, BRAND_MID].forEach((c, i) => g.addColorStop(i / 2, c));
  x.fillStyle = g; x.beginPath(); x.arc(0, 0, L, 0, 7); x.fill();
  x.strokeStyle = alpha(INK, .35); x.lineWidth = Math.max(.5, r * .003); x.beginPath(); x.arc(0, 0, L * .88, 0, 7); x.stroke();
  x.strokeStyle = INK; x.lineWidth = r * .008;
  for (let i = 0; i <= 46; i++) { x.save(); x.rotate(rad(i * 7.66)); x.beginPath(); x.moveTo(0, -L * .79); x.lineTo(0, -L * (i % 4 === 0 ? .66 : .74)); x.stroke(); x.restore(); }
  x.lineCap = "round"; x.lineWidth = L * .097;
  for (let i = -1; i <= 1; i++) { const dx = i * L * .19; x.beginPath(); x.moveTo(dx - L * .056, -L * .23); x.lineTo(dx + L * .056, -L * .52); x.stroke(); }
  x.lineWidth = L * .12; x.beginPath(); x.arc(0, 0, L * .46, rad(48), rad(132)); x.stroke();
  x.fillStyle = WHITE; x.beginPath(); x.arc(0, 0, r * .049, 0, 7); x.fill();
  x.fillStyle = INK; x.beginPath(); x.arc(0, 0, r * .033, 0, 7); x.fill();
  x.restore();
}
function heart(x, cx, cy, s, fill) {
  x.save(); x.translate(cx, cy); x.scale(s, s); x.beginPath();
  x.moveTo(0, .9); x.bezierCurveTo(-.3, .6, -1, .21, -1, -.33); x.bezierCurveTo(-1, -.94, -.3, -1.13, 0, -.59);
  x.bezierCurveTo(.3, -1.13, 1, -.94, 1, -.33); x.bezierCurveTo(1, .21, .3, .6, 0, .9);
  x.fillStyle = fill; x.fill(); x.restore();
}
function roundRect(x, px, py, w, h, r) { x.beginPath(); x.roundRect ? x.roundRect(px, py, w, h, r) : x.rect(px, py, w, h); }

// Animated canvases: one loop for all of them, paused when the app is hidden.
const live = new Set();
const motionOK = !matchMedia("(prefers-reduced-motion: reduce)").matches;
function paint(canvas, draw, animated = true) {
  const fit = () => {
    const dpr = Math.min(2, devicePixelRatio || 1);
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (!w || !h) return null;
    if (canvas.width !== Math.round(w * dpr)) { canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr); }
    const x = canvas.getContext("2d");
    x.setTransform(dpr, 0, 0, dpr, 0, 0);
    x.clearRect(0, 0, w, h);
    return [x, w, h];
  };
  const job = { canvas, draw: (turn, now) => { const f = fit(); if (f) draw(f[0], f[1], f[2], turn, now); } };
  job.draw(0, performance.now());
  if (animated && motionOK) live.add(job);
}
let t0 = performance.now();
function loop(now) {
  if (document.visibilityState === "visible") {
    const turn = (((now - t0) / 22000) * 360) % 360;
    for (const j of live) { if (!j.canvas.isConnected) { live.delete(j); continue; } if (j.canvas.offsetParent !== null || j.canvas.closest("#player.open,#setup:not(.hidden),#sheet.open")) j.draw(turn, now); }
  }
  requestAnimationFrame(loop);
}
requestAnimationFrame(loop);

function spinArt(x, w, h, turn, compact = false) {
  const t = tone();
  const g = x.createLinearGradient(0, 0, w, h);
  g.addColorStop(0, S1); g.addColorStop(.5, mix(INK, t, .11)); g.addColorStop(1, mix(t, BRAND_DEEP, .58));
  x.fillStyle = g; x.fillRect(0, 0, w, h);
  const r = Math.min(w * .345, h * .565), cx = w * .83, cy = h * .43;
  const rg = x.createRadialGradient(cx, cy, 0, cx, cy, r * 1.5);
  rg.addColorStop(0, t); rg.addColorStop(.5, alpha(t, .74)); rg.addColorStop(1, alpha(t, 0));
  x.fillStyle = rg; x.fillRect(0, 0, w, h);
  x.strokeStyle = alpha(WHITE, .32); x.lineWidth = .6;
  for (let i = 1; i <= 4; i++) { x.beginPath(); x.arc(cx, cy, r * (1 + .082 * i), 0, 7); x.stroke(); }
  vinyl(x, cx, cy, r, turn, t);
  x.save(); x.translate(cx, cy); x.rotate(rad(-32));
  const ag = x.createLinearGradient(-r * 1.42, 0, r * 1.42, 0);
  ag.addColorStop(0, BRAND_MID); ag.addColorStop(.5, t); ag.addColorStop(1, WHITE);
  x.strokeStyle = ag; x.lineWidth = 1.2; x.beginPath(); x.ellipse(0, 0, r * 1.42, r * .38, 0, 0, rad(190)); x.stroke();
  x.restore();
  star(x, cx - r * .86, cy - r * .51, r * .124);
  star(x, cx - r * .62, cy + r * .91, r * .084);
  const lg = x.createLinearGradient(0, 0, w, 0);
  lg.addColorStop(0, alpha(INK, .38)); lg.addColorStop(1, alpha(INK, 0));
  x.fillStyle = lg; x.fillRect(0, 0, w, h);
  void compact;
}
function sleeveArt(x, w, h, turn) {
  const t = tone();
  const r = h * .486;
  vinyl(x, w - r, h / 2, r, turn, t);
  const side = h;
  x.save(); x.translate(side / 2, h / 2); x.rotate(rad(-9)); x.translate(-side / 2, -h / 2);
  x.shadowColor = "rgba(0,0,0,.45)"; x.shadowBlur = 10; x.shadowOffsetY = 3;
  const g = x.createLinearGradient(0, 0, side, side);
  [BRAND_LIGHT, t, BRAND_MID, BRAND_DEEP].forEach((c, i) => g.addColorStop(i / 3, c));
  x.fillStyle = g; roundRect(x, 0, 0, side, side, side * .157); x.fill();
  x.shadowColor = "transparent";
  x.save(); roundRect(x, 0, 0, side, side, side * .157); x.clip();
  x.strokeStyle = alpha(INK, .85); x.lineWidth = side * .024;
  for (let i = 0; i < 14; i++) { x.beginPath(); x.arc(side, side, side * (.26 + i * .054), 0, 7); x.stroke(); }
  x.restore();
  heart(x, side / 2, side / 2, side * .2, INK);
  x.restore();
}
function genreArt(x, w, h, i, c) {
  const g = x.createLinearGradient(0, 0, w, h);
  g.addColorStop(0, mix(INK, c, .45)); g.addColorStop(1, mix(INK, c, .13));
  x.fillStyle = g; x.fillRect(0, 0, w, h);
  const r = h * .47, cx = w - r * .6, cy = h / 2 + r * .3;
  x.lineWidth = 1.7;
  switch (i % 5) {
    case 0: vinyl(x, cx, cy, r * 1.13, 28, c); break;
    case 1: x.strokeStyle = alpha(c, .74); x.lineWidth = 1;
      for (let k = 0; k < 25; k++) { x.save(); x.translate(cx, cy); x.rotate(rad(7.2 * k)); roundRect(x, -r * .9, -r * .26, r * 1.8, r * .52, r * .24); x.stroke(); x.restore(); } break;
    case 2: for (let k = 0; k < 18; k++) { x.strokeStyle = k % 3 === 0 ? alpha(WHITE, .52) : alpha(c, .85); x.beginPath(); x.arc(cx, cy, r * (.05 + k * .074), 0, 7); x.stroke(); } break;
    case 3: for (let k = 0; k < 14; k++) { const y = h / 2 + .125 * r * k - r; x.strokeStyle = k % 4 === 0 ? alpha(WHITE, .56) : c; x.beginPath(); x.moveTo(cx - r * 1.43, y + r * .44); x.bezierCurveTo(cx - .6 * r, y + 1.2 * r, cx - .48 * r, y - .95 * r, cx + 1.2 * r, y); x.stroke(); } break;
    default: x.lineCap = "round"; x.lineWidth = r * .083;
      for (let k = 0; k < 18; k++) { x.strokeStyle = k % 3 === 0 ? WHITE : c; x.save(); x.translate(cx, cy); x.rotate(rad(20 * k)); x.beginPath(); x.moveTo(r * .32, 0); x.lineTo(r * 1.13, 0); x.stroke(); x.restore(); }
  }
  star(x, cx - .75 * r, cy - .83 * r, r * .108);
  const sh = x.createLinearGradient(0, 0, w, 0); sh.addColorStop(0, alpha(INK, .26)); sh.addColorStop(1, alpha(INK, 0));
  x.fillStyle = sh; x.fillRect(0, 0, w, h);
}

// ═══════════════════════════════ Pieces ═══════════════════════════════
let REG = new Map(), regN = 0;
const reg = (o) => { const k = `k${++regN}`; REG.set(k, o); return k; };
const isTrack = (o) => o && (o.kind === "track" || !!o.vid);
function art(o, cls = "") {
  const round = o?.kind === "artist";
  const img = o?.art ? `<img loading="lazy" decoding="async" alt="" src="${esc(o.art)}" onload="this.classList.add('ok')" onerror="this.remove()">` : "";
  return `<div class="art ${round ? "round" : ""} ${cls}">${ic(o?.kind === "playlist" || o?.kind === "local" ? "qmusic" : "note")}${img}</div>`;
}
const glyph = (icon, act, { size = 24, cls = "", label = "", data = "" } = {}) =>
  `<button class="g ${cls}" data-act="${act}" ${data} aria-label="${esc(label)}">${ic(icon, size)}</button>`;
const action = (text, act, { icon = "", cls = "", data = "" } = {}) =>
  `<button class="act ${cls}" data-act="${act}" ${data}>${icon ? ic(icon, 23) : ""}${esc(text)}</button>`;
const likes = () => (signedIn() ? S.ytLikes : S.likes);
const liked = (t) => !!t && likes().some((x) => x.vid === t.vid);
const subOf = (o) => (isTrack(o) ? o.artist : o.sub) || ({ playlist: "Playlist", album: "Album", artist: "Artist", local: "Playlist" }[o.kind] ?? "YouTube Music");
function row(o, i, list, { suffix = null, act = null, data = "" } = {}) {
  const now = isTrack(o) && cur()?.vid === o.vid;
  const open = act ?? (isTrack(o) ? "playat" : "open");
  const k = isTrack(o) ? reg({ list, i }) : reg(o);
  const right = suffix ?? (isTrack(o) ? glyph("more", "options", { label: `Options for ${o.title}`, data: `data-k="${reg(o)}"`, cls: "soft" }) : `<span style="padding:10px;color:var(--soft)">${ic("chev")}</span>`);
  return `<div class="mrow rise ${now ? "now" : ""}" style="--i:${Math.min(i, 12)}" data-act="${open}" data-k="${k}" ${data}>${art(o)}<div class="t"><b>${esc(o.title)}</b><small>${isTrack(o) && liked(o) ? ic("checkc", 14) : ""}<span>${esc(subOf(o))}</span>${o.duration ? `<span style="flex:none">&nbsp;·&nbsp;${clock(o.duration)}</span>` : ""}</small></div>${right}</div>`;
}
const header = (title, { back = false, refresh = "" } = {}) =>
  `<div class="header ${back ? "back" : ""}">${back ? glyph("back", "back", { label: "Back" }) : ""}<h1>${esc(title)}${back ? "" : "<i>.</i>"}</h1>${refresh ? glyph("refresh", refresh, { label: "Refresh", cls: "soft" }) : ""}${glyph("tune", "settings", { size: 23, cls: "s1", label: "Settings" })}</div>`;
const section = (title, act = "", data = "") => `<div class="section"><h2>${esc(title)}</h2>${act ? glyph("chev", act, { size: 26, cls: "soft", label: `See all ${title}`, data }) : ""}</div>`;
const notice = (title, detail = "", retry = "") => `<div class="notice"><b>${esc(title)}</b>${detail ? `<p>${esc(detail)}</p>` : ""}${retry ? `<button data-act="${retry}">Try again</button>` : ""}</div>`;
const loading = () => `<div class="loading"><i></i></div>`;
const menu = (icon, title, act, { detail = "", accent = false, data = "" } = {}) =>
  `<button class="menu ${accent ? "accent" : ""}" data-act="${act}" ${data}>${ic(icon, 25)}<span class="t"><b>${esc(title)}</b>${detail ? `<small>${esc(detail)}</small>` : ""}</span><span class="soft">${ic("chev", 20)}</span></button>`;
const rail = (title, items) => items?.length ? section(title) + `<div class="rail">${items.map((o, i) => `<button class="card rise" style="--i:${Math.min(i, 10)}" data-act="${isTrack(o) ? "playat" : "open"}" data-k="${isTrack(o) ? reg({ list: items.filter(isTrack), i: items.filter(isTrack).indexOf(o) }) : reg(o)}">${art(o)}<b>${esc(o.title)}</b>${subOf(o) ? `<small>${esc(subOf(o))}</small>` : ""}</button>`).join("")}</div>` : "";
const chips = (opts, on, act) => `<div class="chips">${opts.map((o, i) => `<button class="chip ${i === on ? "on" : ""}" data-act="${act}" data-i="${i}">${esc(o)}</button>`).join("")}</div>`;
function swatches() {
  return `<div class="swatches">${SHADES.map(([n, c], i) => `<button class="sw ${i === S.accent ? "on" : ""}" style="border-color:${i === S.accent ? c : "transparent"}" data-act="accent" data-i="${i}" aria-label="${esc(n)}"><i style="background:${c}">${i === S.accent ? ic("check", 21, 'stroke-width="2.6"') : ""}</i></button>`).join("")}</div>`;
}

// ═══════════════════════════════ Data ═══════════════════════════════
const Home = { shelves: null, loading: false, error: "" };
async function loadHome(force = false) {
  if (Home.loading) return;
  Home.loading = true; Home.error = "";
  if (route() === "home") render();
  try { Home.shelves = (await api(acct("home"), force ? 0 : 900)).shelves || []; }
  catch (e) { Home.error = e.message; }
  Home.loading = false;
  if (route() === "home") render();
}
const discovery = () => {
  const s = Home.shelves || [];
  const songs = (s.find((x) => x.items.filter(isTrack).length >= 4)?.items || []).filter(isTrack);
  return songs;
};
// Daily spin: blend sources, one copy per song, avoid the same artist twice in a row.
function rng(seed) { return () => { seed |= 0; seed = (seed + 0x6D2B79F5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; }; }
function buildMix() {
  const src = { Likes: [likes()], Recent: [S.recent], Explore: [discovery()], Blend: [likes(), discovery(), S.recent] }[S.pool];
  const r = rng(Math.floor(Date.now() / 864e5) + S.remix);
  const secs = (t) => (t.duration > 0 ? t.duration : 210);
  const lists = src.map((l) => { const seen = new Set(); const a = l.filter((t) => isTrack(t) && secs(t) <= 720 && !seen.has(t.vid) && seen.add(t.vid)); for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(r() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return a; }).filter((l) => l.length);
  const artist = (t) => (t.artist || "").split(",")[0].trim().toLowerCase();
  const used = new Set(), out = [];
  let left = S.minutes * 60;
  while (left > 0 && lists.length && out.length < 60) {
    const last = out.length ? artist(out[out.length - 1]) : null;
    let pick = null, fallback = null;
    for (let i = 0; i < lists.length && !pick; i++) {
      const l = lists[(out.length + i) % lists.length];
      pick = l.find((t) => { if (used.has(t.vid) || secs(t) > left + 60) return false; fallback ??= t; return last === null || artist(t) !== last; }) || null;
    }
    const n = pick || fallback;
    if (!n) break;
    used.add(n.vid); out.push(n); left -= secs(n);
  }
  return out;
}

// ═══════════════════════════════ Account ═══════════════════════════════
const Acct = { lib: null, loading: false, likesLoading: false, error: "" };
async function sync() {
  if (!signedIn()) return;
  Acct.loading = Acct.likesLoading = true; Acct.error = "";
  rerenderLib();
  await Promise.all([
    api("account/library").then((d) => { Acct.lib = d; }).catch((e) => { Acct.error = e.message; }),
    api("account/likes").then((d) => { S.ytLikes = d.tracks || []; save(); }).catch((e) => { Acct.error ||= e.message; }),
  ]);
  Acct.loading = Acct.likesLoading = false;
  rerenderLib(); drawAll();
}
function rerenderLib() { if (["library", "l"].includes(route())) render(); }
let pollT = 0;
async function signIn() {
  clearInterval(pollT);
  openSheet(`${section("Sign in to YouTube Music")}<div id="login" style="padding:0 21px 10px">${loading()}</div>`);
  try {
    const d = await api("account/login-start", 0, {});
    const box = $("#login"); if (!box) return;
    box.innerHTML = `<p class="soft" style="margin:0 0 6px;font:400 16px/1.4 Outfit,system-ui">1. Tap <b style="color:var(--white)">Open Google</b> and sign in with your YouTube Music account.<br>2. Enter this code:</p>
      <div style="font:700 38px Outfit,system-ui;letter-spacing:5px;text-align:center;margin:18px 0">${esc(d.userCode)}</div>
      <div style="display:flex;gap:10px">${action("Open Google", "openurl", { icon: "link", cls: "grow", data: `data-url="${esc(d.url)}"` })}${action("Copy code", "copycode", { cls: "sec", data: `data-v="${esc(d.userCode)}"` })}</div>
      <p class="soft" style="text-align:center;margin:16px 0 4px;font:400 14px Outfit,system-ui">Come back here when Google says you're done. If it says the app isn't verified, tap Advanced, then Continue.</p>
      <button class="guest" data-act="linksheet">Have the Android app? Use a link code</button>`;
    const until = Date.now() + (d.expiresIn || 1800) * 1000;
    pollT = setInterval(async () => {
      if (!sheet.classList.contains("open") || !$("#login") || Date.now() > until) { clearInterval(pollT); return; }
      try {
        const r = await api("account/login-poll", 0, { deviceCode: d.deviceCode });
        if (r.ok) { clearInterval(pollT); signedInAs(r); }
      } catch (e) { clearInterval(pollT); const b = $("#login"); if (b) b.innerHTML = notice("Sign-in didn't finish", e.message, "signin"); }
    }, Math.max(5, d.interval || 5) * 1000);
  } catch (e) {
    const b = $("#login");
    if (b) b.innerHTML = notice("Couldn't start sign-in", e.message, "signin") + `<button class="guest" data-act="linksheet">Have the Android app? Use a link code</button>`;
  }
}
function signedInAs(r) {
  S.ytName = r.name || "YouTube Music"; S.ytPhoto = r.photo || ""; save();
  mem.clear(); Home.shelves = null;
  closeSheet(); buzz(); snack(`Signed in as ${S.ytName}`);
  if (!S.intro) finishSetup(); else render();
  loadHome(true); sync();
}
function linkSheet() {
  openSheet(`${section("Link from the Android app")}<div id="login" style="padding:0 21px 10px">
    <p class="soft" style="margin:0 0 14px;font:400 16px/1.4 Outfit,system-ui">On your Android phone, open <b style="color:var(--white)">OverrideMusic</b>, go to <b style="color:var(--white)">Settings</b> and tap <b style="color:var(--white)">Link web app</b>. Type the code it shows:</p>
    <input id="lcode" class="codein" maxlength="9" autocomplete="one-time-code" autocapitalize="characters" spellcheck="false" placeholder="ABCD-2345" inputmode="text">
    <p id="lerr" class="soft" style="min-height:20px;margin:10px 2px;font:400 14px Outfit,system-ui"></p>
    <div style="display:flex;gap:10px">${action("Link", "linkclaim", { cls: "grow" })}</div>
    <button class="guest" data-act="signin" style="margin-top:8px">Sign in with Google instead</button></div>`);
  const inp = $("#lcode");
  inp.addEventListener("input", () => {
    const v = inp.value.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 8);
    inp.value = v.length > 4 ? `${v.slice(0, 4)}-${v.slice(4)}` : v;
    if (v.length === 8) linkClaim();
  });
  inp.addEventListener("keydown", (e) => { if (e.key === "Enter") linkClaim(); });
  setTimeout(() => inp.focus(), 250);
}
let claiming = false;
async function linkClaim() {
  const inp = $("#lcode"), err = $("#lerr");
  if (!inp || claiming) return;
  const code = inp.value.replace(/[^A-Z0-9]/gi, "");
  if (code.length !== 8) { err.textContent = "The code has 8 letters and numbers."; return; }
  claiming = true; err.textContent = "Linking…";
  try {
    signedInAs(await api("account/link-claim", 0, { code }));
  } catch (e) { if ($("#lerr")) $("#lerr").textContent = e.message; }
  claiming = false;
}
function signOut(quiet = false) {
  S.yt = null; S.ytName = ""; S.ytPhoto = ""; S.ytLikes = [];
  Acct.lib = null; mem.clear(); Home.shelves = null;
  if (!quiet) { A.pause(); S.recent = []; S.queue = []; S.idx = -1; A.removeAttribute("src"); drawMini(); }
  save(); render(); loadHome(true);
}
function finishSetup() { S.intro = true; save(); setupEl.classList.add("hidden"); setupEl.innerHTML = ""; render(); loadHome(); }

// ═══════════════════════════════ Router ═══════════════════════════════
const view = $("#view");
const route = () => (location.hash.slice(2) || "home").split("/")[0];
let tab = "home", token = 0;
const scrolls = {};
function go(h) { if (location.hash === h) render(); else location.hash = h; }
window.addEventListener("hashchange", () => render());

async function render() {
  const h = location.hash || "#/home";
  if (render.last) scrolls[render.last] = view.scrollTop;
  const same = render.last === h;
  render.last = h;
  const parts = h.slice(2).split("/").map(decodeURIComponent);
  const my = ++token;
  REG = new Map();
  if (["home", "search", "library"].includes(parts[0])) tab = parts[0];
  drawTabs();
  let html;
  try {
    switch (parts[0]) {
      case "search": html = pageSearch(); break;
      case "library": html = pageLibrary(); break;
      case "settings": html = pageSettings(); break;
      case "d": html = await pageDetail(parts[1], parts[2], my); break;
      case "l": html = pageLocal(parts[1]); break;
      default: html = pageHome();
    }
  } catch (e) { html = `<div class="dtop">${glyph("back", "back")}</div>${notice("Couldn't open this", e.message, "reload")}`; }
  if (my !== token) return;
  view.innerHTML = `<div class="page" ${same ? 'style="animation:none"' : ""}>${html}</div>`;
  view.scrollTop = same ? scrolls[h] ?? 0 : scrolls[h] ?? 0;
  after();
}
function after() {
  $$("canvas[data-paint]", view).forEach((c) => {
    const k = c.dataset.paint;
    if (k === "spin") paint(c, (x, w, h, t) => spinArt(x, w, h, t));
    else if (k === "sleeve") paint(c, (x, w, h, t) => sleeveArt(x, w, h, t));
    else if (k.startsWith("genre")) { const [, i, col] = k.split(":"); paint(c, (x, w, h) => genreArt(x, w, h, +i, col), false); }
  });
  const si = $("#q");
  if (si) {
    si.addEventListener("input", () => { Search.q = si.value; clearTimeout(si.t); si.t = setTimeout(runSearch, 420); $("#qx").classList.toggle("hidden", !si.value); });
    si.addEventListener("keydown", (e) => { if (e.key === "Enter") { si.blur(); rememberQuery(); runSearch(); } });
  }
  const f = $("#filter");
  if (f) f.addEventListener("input", () => { const q = f.value.toLowerCase(); $$(".mrow", view).forEach((r) => { r.style.display = r.textContent.toLowerCase().includes(q) ? "" : "none"; }); });
}

// ═══════════════════════════════ Tabs + bottom bar ═══════════════════════════════
const tabsEl = $("#tabs");
function drawTabs() {
  const st = route() === "settings";
  tabsEl.innerHTML = [["home", "home", "Home"], ["search", "search", "Search"], ["library", "lib", "Library"]]
    .map(([t, i, l]) => `<button class="${tab === t && !st ? "on" : ""}" data-act="tab" data-t="${t}">${ic(i, 27)}<span>${l}</span></button>`).join("");
  barHeight();
}
function barHeight() { requestAnimationFrame(() => document.documentElement.style.setProperty("--barh", `${$("#bar").offsetHeight}px`)); }

// ═══════════════════════════════ Pages ═══════════════════════════════
function spinCard(controls = true) {
  const m = buildMix();
  const mins = Math.round((m.reduce((a, t) => a + (t.duration || 210), 0) + 30) / 60);
  const pool = POOLS.find((p) => p[0] === S.pool)[1];
  return `<div class="spin rise"><canvas data-paint="spin"></canvas><div class="c">
    <div class="pool">${ic("eq", 17)}${esc(pool)}</div>
    <h3>Daily<i>spin.</i></h3>
    <p>${m.length ? `${m.length} songs  ·  ${mins} min` : Home.loading ? "Finding songs…" : "Make a mix"}</p>
    <div class="btns">${action(controls ? "Play mix" : "Play", "playmix", { icon: "play" })}${controls ? glyph("tune", "mixes", { size: 23, cls: "b52", label: "Tune mix" }) : glyph("shuffle", "remix", { size: 23, cls: "b52", label: "Remix" })}</div>
  </div></div>`;
}
function pageHome() {
  if (!Home.shelves && !Home.loading && !Home.error) setTimeout(() => loadHome(), 0);
  const songs = discovery();
  let o = `<div class="hrow">${brand()}<span class="sp"></span>${glyph("refresh", "homereload", { size: 22, cls: "soft", label: "Refresh home" })}${glyph("tune", "settings", { size: 22, cls: "s1", label: "Settings" })}</div>`;
  if (Home.loading) o += `<div class="bar2"><i></i></div>`;
  if (Home.error) o += notice(Home.error, "You can still search or open your library.", "homereload");
  o += spinCard();
  if (S.recent.length) o += rail("Play it again", S.recent.slice(0, 12));
  if (songs.length > 1) {
    o += section("Quick picks", "openquick");
    o += songs.slice(0, 4).map((t, i) => row(t, i, songs)).join("");
  }
  for (const s of Home.shelves || []) {
    if (songs.length > 1 && s.items.every(isTrack) && s.items.every((t) => songs.some((x) => x.vid === t.vid))) continue;
    o += rail(s.title, s.items);
  }
  if (Home.loading && !Home.shelves) o += loading();
  return o;
}

const Search = { q: "", results: null, busy: false, error: "" };
const GENRES = [["Hip-hop", 0], ["R&B", 4], ["Pop", 2], ["Alternative", 3], ["Dance", 5], ["Rock", 1], ["Indie", 4], ["Electronic", 0], ["Latin", 3], ["Jazz", 5], ["Country", 1], ["Soul", 2]];
function pageSearch() {
  const ki = KINDS.findIndex((k) => k[0] === S.kind);
  let o = header("Search");
  o += `<div class="sbox">${ic("search")}<input id="q" type="search" enterkeyhint="search" autocomplete="off" placeholder="Songs, artists or albums" value="${esc(Search.q)}"><button id="qx" class="g ${Search.q ? "" : "hidden"}" data-act="clearq" aria-label="Clear">${ic("cancel", 22)}</button></div>`;
  o += chips(KINDS.map((k) => k[1]), ki, "kind");
  o += `<div id="results">${results()}</div>`;
  return o;
}
function results() {
  if (!Search.q.trim()) {
    let o = "";
    if (S.queries.length) o += section("Recent searches") + S.queries.map((q) => menu("history", q, "searchfor", { data: `data-q="${esc(q)}"` })).join("");
    o += section("Explore sounds") + `<div class="genres">${GENRES.map(([n, s], i) => `<button class="genre rise" style="--i:${i}" data-act="genre" data-q="${esc(n)}"><canvas data-paint="genre:${i}:${SHADES[s][1]}"></canvas><b>${esc(n)}</b></button>`).join("")}</div>`;
    return o;
  }
  if (Search.busy && !Search.results) return loading();
  if (Search.error) return notice(Search.error, "", "searchnow");
  if (!Search.results?.length) return Search.results ? notice("No results", "Try a different spelling or search category.") : "";
  const list = Search.results;
  return list.map((t, i) => row(t, i, list.filter(isTrack))).join("");
}
async function runSearch() {
  const q = Search.q.trim();
  const box = () => $("#results");
  if (!q) { Search.results = null; if (box()) { box().innerHTML = results(); after(); } return; }
  Search.busy = true; Search.error = "";
  if (!Search.results && box()) box().innerHTML = results();
  const kind = S.kind;
  try {
    const r = await api(`find?kind=${kind}&q=${encodeURIComponent(q)}`, 300);
    if (Search.q.trim() !== q || S.kind !== kind) return;
    Search.results = r.items;
  } catch (e) { Search.error = e.message; Search.results = null; }
  Search.busy = false;
  if (box()) { REG = new Map(); box().innerHTML = results(); }
}
function rememberQuery() {
  const q = Search.q.trim();
  if (!q) return;
  S.queries = [q, ...S.queries.filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 8);
  save();
}

function pageLibrary() {
  let o = header("Library", { refresh: signedIn() ? "sync" : "" });
  const source = signedIn() ? (Acct.likesLoading ? "Syncing…" : Acct.error ? "Sync incomplete" : "YouTube Music") : "On this device";
  o += `<div class="liked rise" role="button" data-act="go" data-to="#/l/liked"><canvas data-paint="sleeve"></canvas><div class="t"><b>Liked songs</b><small>${likes().length}  ·  ${source}</small></div>${likes().length ? glyph("play", "playliked", { size: 29, cls: "acc-bg b45", label: "Play liked songs" }) : ic("chev", 25)}</div>`;
  o += menu("eq", "Daily spin", "mixes", { detail: "Mix your library and discoveries", accent: true });
  if (S.recent.length) o += menu("history", "Recently played", "go", { data: 'data-to="#/l/history"' });
  if (Acct.error) o += notice(Acct.error, "", "sync");
  if (!signedIn()) {
    o += notice("Bring your playlists", "Sign in to create and edit playlists, sync liked songs and see your saved albums.");
    o += `<div style="padding:0 19px">${action("Sign in to YouTube Music", "signin", { cls: "grow", data: 'style="width:100%"' })}</div>`;
  }
  o += chips(["Playlists", "Albums", "Artists"], S.libMode, "libmode");
  let items;
  const lib = Acct.lib || { playlists: [], albums: [], artists: [] };
  if (S.libMode === 0) {
    o += menu("plus", "New playlist", "newlist", { accent: true });
    items = signedIn() ? lib.playlists : [...S.playlists.map((p) => ({ kind: "local", id: p.id, title: p.name, sub: `${p.tracks.length} songs`, art: p.tracks[0]?.art })), ...S.saved.filter((x) => x.kind === "playlist")];
  } else items = signedIn() ? (S.libMode === 1 ? lib.albums : lib.artists) : S.saved.filter((x) => x.kind === (S.libMode === 1 ? "album" : "artist"));
  if (signedIn() && Acct.loading && !Acct.lib) o += loading();
  else if (!items.length) o += notice("Nothing saved here yet", S.libMode === 0 || signedIn() ? "" : "Tap the bookmark on an album or artist to keep it here.");
  o += items.map((x, i) => x.kind === "local" ? row(x, i, null, { act: "go", data: `data-to="#/l/pl:${x.id}"` }) : row(x, i)).join("");
  return o;
}

const isSaved = (o) => S.saved.some((x) => x.kind === o.kind && x.id === o.id);
let Page = null;
async function pageDetail(kind, id, my) {
  const d = await api(kind === "playlist" ? acct(`playlist?id=${encodeURIComponent(id)}`) : `${kind}?id=${encodeURIComponent(id)}`, signedIn() && kind === "playlist" ? 60 : 600);
  Page = { kind, id, owned: !!d.owned && signedIn(), d };
  if (my !== token) return "";
  const tracks = d.tracks || [];
  const item = { kind, id, title: d.title || "", sub: d.sub || "", art: d.art || tracks[0]?.art };
  const meta = [item.sub, tracks.length ? `${tracks.length} songs` : ""].filter(Boolean).join("  ·  ");
  const saved = signedIn() && kind === "playlist" ? (Acct.lib?.playlists || []).some((x) => x.id === id) : isSaved(item);
  const owned = Page.owned;
  let o = `<div class="dtop">${glyph("back", "back", { label: "Back" })}<span class="sp"></span>${owned ? glyph("edit", "renameremote", { label: "Rename playlist" }) : ""}${glyph("refresh", "reloaddetail", { label: "Refresh" })}</div>`;
  o += `<div class="dart rise">${art(item)}</div><div class="dinfo rise" style="--i:1"><h1>${esc(item.title)}</h1>${meta ? `<p>${esc(meta)}</p>` : ""}
    <div class="dbtn">${tracks.length ? action("Play", "playall", { icon: "play", cls: "grow", data: `data-k="${reg(tracks)}"` }) + glyph("shuffle", "shuffleall", { cls: "s2 b54", label: "Shuffle", data: `data-k="${reg(tracks)}"` }) : ""}
    ${owned ? glyph("plus", "addsongremote", { cls: "s2 b54", label: "Add songs" }) : kind === "artist" && signedIn() ? "" : glyph(saved ? "bookmark" : "bookmarko", "savelist", { cls: `s2 b54 ${saved ? "acc" : ""}`, label: saved ? "Remove from library" : "Save to library", data: `data-k="${reg(item)}" data-on="${saved ? 1 : 0}"` })}</div></div>`;
  if (tracks.length > 7) o += `<div class="sbox">${ic("search")}<input id="filter" type="search" autocomplete="off" placeholder="Find a song"></div>`;
  o += tracks.length ? tracks.map((t, i) => row(t, i, tracks, owned && t.entry ? { suffix: glyph("more", "options", { label: `Edit ${t.title}`, data: `data-k="${reg({ ...t, _remote: id, _row: i })}"` }) } : {})).join("") : (d.shelves?.length ? "" : notice("No songs here yet"));
  for (const s of [...(d.albums?.length ? [{ title: "Albums", items: d.albums }] : []), ...(d.singles?.length ? [{ title: "Singles", items: d.singles }] : []), ...(d.shelves || [])]) o += rail(s.title, s.items);
  return o;
}
function pageLocal(id) {
  let tracks, title, sub = "", own = null;
  if (id === "liked") { tracks = likes(); title = "Liked songs"; sub = "On this device"; }
  else if (id === "history") { tracks = S.recent; title = "Recently played"; }
  else if (id === "quick") { tracks = discovery(); title = "Quick picks"; }
  else if (id.startsWith("pl:")) { own = S.playlists.find((p) => p.id === id.slice(3)); if (!own) return `<div class="dtop">${glyph("back", "back")}</div>${notice("Playlist not found")}`; tracks = own.tracks; title = own.name; sub = "Private playlist"; }
  const meta = [sub, tracks.length ? `${tracks.length} songs` : ""].filter(Boolean).join("  ·  ");
  let o = `<div class="dtop">${glyph("back", "back", { label: "Back" })}<span class="sp"></span>${own ? glyph(Reorder.on ? "check" : "swap", "reorder", { label: "Reorder songs", cls: Reorder.on ? "acc" : "" }) + glyph("edit", "rename", { label: "Rename playlist", data: `data-id="${own.id}"` }) : ""}</div>`;
  o += id === "liked" ? `<div class="dart rise" style="height:194px"><canvas data-paint="sleeve" style="width:218px;height:172px"></canvas></div>` : own ? `<div class="dart rise">${art({ kind: "local", art: tracks[0]?.art })}</div>` : "";
  o += `<div class="dinfo rise" style="--i:1"><h1>${esc(title)}</h1>${meta ? `<p>${esc(meta)}</p>` : ""}<div class="dbtn">${tracks.length ? action("Play", "playall", { icon: "play", cls: "grow", data: `data-k="${reg(tracks)}"` }) + glyph("shuffle", "shuffleall", { cls: "s2 b54", label: "Shuffle", data: `data-k="${reg(tracks)}"` }) : ""}${own ? glyph("plus", "addsong", { cls: "s2 b54", label: "Add songs", data: `data-id="${own.id}"` }) : ""}</div></div>`;
  if (tracks.length > 7 && !Reorder.on) o += `<div class="sbox">${ic("search")}<input id="filter" type="search" autocomplete="off" placeholder="Find a song"></div>`;
  if (!tracks.length) o += notice("No songs here yet", id === "liked" ? "Tap the plus beside a song in the player to like it." : "");
  o += tracks.map((t, i) => row(t, i, tracks, {
    suffix: Reorder.on && own ? `<span class="g soft" data-drag="${i}">${ic("swap", 22)}</span>`
      : id === "liked" ? glyph("checkc", "unlike", { cls: "acc", label: `Unlike ${t.title}`, data: `data-k="${reg(t)}"` }) + glyph("more", "options", { data: `data-k="${reg(t)}"` })
      : glyph("more", "options", { data: `data-k="${reg({ ...t, _pl: own?.id, _row: i })}"` }),
  })).join("");
  if (Reorder.on && own) setTimeout(() => bindReorder(own), 0);
  return o;
}
const Reorder = { on: false };
function bindReorder(pl) {
  $$("[data-drag]", view).forEach((h) => {
    h.style.touchAction = "none";
    h.addEventListener("pointerdown", (e) => {
      e.preventDefault(); e.stopPropagation();
      const rowEl = h.closest(".mrow"), rows = $$(".mrow", view), from = rows.indexOf(rowEl), ht = rowEl.offsetHeight, y0 = e.clientY;
      let to = from; h.setPointerCapture(e.pointerId); buzz();
      rowEl.style.cssText += ";position:relative;z-index:2;background:var(--s2);border-radius:14px";
      const mv = (ev) => { const dy = ev.clientY - y0; rowEl.style.transform = `translateY(${dy}px)`; to = Math.max(0, Math.min(rows.length - 1, from + Math.round(dy / ht))); rows.forEach((r, k) => { if (r === rowEl) return; let s = 0; if (from < to && k > from && k <= to) s = -ht; if (from > to && k < from && k >= to) s = ht; r.style.transition = "transform .2s"; r.style.transform = s ? `translateY(${s}px)` : ""; }); };
      const up = () => { h.removeEventListener("pointermove", mv); h.removeEventListener("pointerup", up); h.removeEventListener("pointercancel", up); if (to !== from) { const [m] = pl.tracks.splice(from, 1); pl.tracks.splice(to, 0, m); save(); buzz(); } render(); };
      h.addEventListener("pointermove", mv); h.addEventListener("pointerup", up); h.addEventListener("pointercancel", up);
    });
  });
}

function pageSettings() {
  let o = header("Settings", { back: true }).replace(glyph("tune", "settings", { size: 23, cls: "s1", label: "Settings" }), "");
  o += signedIn()
    ? `<div class="pcard rise"><b>${esc(S.ytName || "YouTube Music")}</b><p>Likes and playlist changes sync to your account.</p>${action("Sign out", "signout", { icon: "back", cls: "sec" })}</div>`
    : `<div class="pcard rise"><b>Listening as guest</b><p>Sign in to bring your YouTube Music library here.</p>${action("Sign in to YouTube Music", "signin")}</div>`;
  o += section("Accent color") + swatches();
  o += section("Playback");
  o += menu("eq", "Audio quality", "quality", { detail: QUALITY.find((q) => q[0] === S.quality)[1] });
  o += menu("speed", "Playback speed", "speed", { detail: speedLabel(S.speed) });
  o += menu("album", "Player artwork", "artwork", { detail: S.vinyl ? "Vinyl and sleeve" : "Full cover" });
  o += section("On this device");
  o += menu("history", "Clear recent activity", "clearrecent", { detail: "Searches and play history on this device" });
  o += `<div class="about rise"><div class="r">${MARK(43)}<b>OverrideMusic</b><span>${esc(window.OVERRIDE_VERSION || "")} web</span></div>
    <p style="margin-top:18px;font:600 17px Outfit,system-ui,sans-serif">Made entirely by ChatGPT 6.3 Astra Max</p>
    <p class="acc" style="margin-top:5px;font:500 16px Outfit,system-ui,sans-serif">Maintained by @cashhwocky</p>
    <p class="soft" style="margin-top:12px;font:400 14px Outfit,system-ui">Independent client with YouTube Music integration adapted from AlexLMP Revived.</p></div>`;
  return o;
}
const speedLabel = (s) => `${String(+s.toFixed(2))}×`;

// ═══════════════════════════════ Playback ═══════════════════════════════
const A = $("#audio");
const cur = () => S.queue[S.idx] || null;
let order = [];
// iPhone only lets audio start from a tap. The first tap anywhere plays a tiny
// silent clip; after that the same element can start any song, even with the screen locked.
const SILENT = (() => {
  const n = 800, b = new Uint8Array(44 + n), v = new DataView(b.buffer);
  const w = (o, s) => [...s].forEach((c, i) => (b[o + i] = c.charCodeAt(0)));
  w(0, "RIFF"); v.setUint32(4, 36 + n, true); w(8, "WAVEfmt "); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, 1, true);
  v.setUint32(24, 8000, true); v.setUint32(28, 8000, true); v.setUint16(32, 1, true); v.setUint16(34, 8, true); w(36, "data"); v.setUint32(40, n, true);
  b.fill(128, 44);
  return URL.createObjectURL(new Blob([b], { type: "audio/wav" }));
})();
let unlocked = false;
const silent = () => !A.src || A.src === SILENT;
function unlock() {
  if (unlocked) return;
  unlocked = true;
  if (silent()) { A.src = SILENT; A.play().then(() => { if (A.src === SILENT) A.pause(); }).catch(() => { unlocked = false; }); }
}
document.addEventListener("pointerdown", unlock, true);
document.addEventListener("touchend", unlock, true);

function rebuildOrder() {
  order = [...S.queue.keys()];
  if (S.shuffle) {
    for (let i = order.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [order[i], order[j]] = [order[j], order[i]]; }
    if (S.idx >= 0) { order.splice(order.indexOf(S.idx), 1); order.unshift(S.idx); }
  }
}
function start(list, at = 0, mixed = false) {
  list = (list || []).filter(isTrack);
  if (!list.length) return;
  S.queue = list.slice(0, 500);
  S.shuffle = mixed;
  S.idx = Math.max(0, Math.min(at, list.length - 1));
  rebuildOrder();
  load(true);
}
const streamURL = (t) => `${SERVER()}/audio?id=${t.vid}&q=${S.quality}`;
let failed = false, waiting = false, quality = "";
function load(autoplay) {
  const t = cur();
  if (!t) return;
  failed = false; quality = "";
  // Set the source and play in the same tick the last song ended, before any
  // drawing: iPhone keeps a locked web app alive only if audio never stops.
  A.src = streamURL(t);
  if (autoplay) A.play().catch(() => {});
  if (!autoplay && S.pos) { const p = S.pos; A.addEventListener("loadedmetadata", () => { A.currentTime = p; }, { once: true }); S.pos = 0; }
  setMeta(t);
  S.recent = [t, ...S.recent.filter((x) => x.vid !== t.vid)].slice(0, 40);
  save();
  drawAll();
  api(`format?id=${t.vid}&q=${S.quality}`, 3600).then((d) => { if (cur()?.vid === t.vid) { quality = d.label || ""; drawQuality(); } }).catch(() => {});
}
function nextIndex(dir) {
  const n = S.queue.length; if (!n) return -1;
  let p = order.indexOf(S.idx) + dir;
  if (p >= n) { if (S.repeat === "all") p = 0; else return -1; }
  if (p < 0) p = S.repeat === "all" ? n - 1 : 0;
  return order[p];
}
let swipeDir = 1;
function skip(forward, auto = false) {
  if (auto && S.repeat === "one") { A.currentTime = 0; A.play(); return; }
  if (!forward && A.currentTime > 4) { A.currentTime = 0; return; }
  const i = nextIndex(forward ? 1 : -1);
  if (i < 0) { if (forward) { if (!auto) snack("End of queue"); else { A.pause(); drawAll(); } } else A.currentTime = 0; return; }
  swipeDir = forward ? 1 : -1;
  S.idx = i; load(true);
}
function toggle() {
  if (!cur()) return;
  if (silent() || failed) { load(true); return; }
  if (A.paused) A.play().catch((e) => snack(e.message)); else A.pause();
}
A.addEventListener("ended", () => {
  if (silent()) return;
  if (Sleep.atEnd) { Sleep.cancel(); A.pause(); snack("Sleep timer: paused"); return; }
  skip(true, true);
});
A.addEventListener("loadedmetadata", () => { A.playbackRate = S.speed || 1; A.preservesPitch = true; });
A.addEventListener("waiting", () => { waiting = true; drawPlayState(); });
A.addEventListener("playing", () => { waiting = false; drawPlayState(); });
A.addEventListener("play", () => { if (!silent()) { drawPlayState(); try { navigator.mediaSession.playbackState = "playing"; } catch {} } });
A.addEventListener("pause", () => { if (!silent()) { drawPlayState(); save(); try { navigator.mediaSession.playbackState = "paused"; } catch {} } });
A.addEventListener("error", () => {
  if (silent()) return;
  failed = true; waiting = false;
  drawAll();
  snack(`Couldn't play “${cur()?.title}”. Skipping.`);
  const at = S.idx;
  setTimeout(() => { if (S.idx === at && failed) skip(true, true); }, 1800);
});
let lastSave = 0;
A.addEventListener("timeupdate", () => {
  drawProgress();
  if (Date.now() - lastSave > 5000) { lastSave = Date.now(); S.pos = A.currentTime; save(); }
  if (A.duration && "setPositionState" in (navigator.mediaSession || {})) {
    try { navigator.mediaSession.setPositionState({ duration: A.duration, playbackRate: A.playbackRate, position: Math.min(A.currentTime, A.duration) }); } catch {}
  }
  syncLyrics();
});
function setMeta(t) {
  if (!("mediaSession" in navigator)) return;
  navigator.mediaSession.metadata = new MediaMetadata({ title: t.title, artist: t.artist, album: t.album || "OverrideMusic",
    artwork: t.art ? [{ src: t.art, sizes: "544x544", type: "image/jpeg" }] : [] });
}
if ("mediaSession" in navigator) {
  const h = (a, f) => { try { navigator.mediaSession.setActionHandler(a, f); } catch {} };
  h("play", () => A.play()); h("pause", () => A.pause());
  h("previoustrack", () => skip(false)); h("nexttrack", () => skip(true));
  h("seekto", (d) => { if (d.seekTime != null) A.currentTime = d.seekTime; });
  h("seekbackward", (d) => { A.currentTime = Math.max(0, A.currentTime - (d.seekOffset || 10)); });
  h("seekforward", (d) => { A.currentTime = Math.min(A.duration || 0, A.currentTime + (d.seekOffset || 10)); });
}
const Sleep = {
  until: 0, atEnd: false, t: 0,
  get enabled() { return this.until > Date.now() || this.atEnd; },
  arm(min) { this.cancel(); if (!min) { this.atEnd = true; return; } this.until = Date.now() + min * 60000; this.t = setTimeout(() => { A.pause(); this.cancel(); }, min * 60000); },
  cancel() { clearTimeout(this.t); this.until = 0; this.atEnd = false; drawPlayState(); },
};
function setLikes(l) { if (signedIn()) S.ytLikes = l; else S.likes = l; }
function save_(t) {
  // Same as the app: + likes the song; tapping the check again opens "Add to playlist".
  if (liked(t)) { panelPlaylists(t); return; }
  buzz();
  like(t);
}
function like(t) {
  const on = !liked(t);
  setLikes(on ? [t, ...likes().filter((x) => x.vid !== t.vid)] : likes().filter((x) => x.vid !== t.vid));
  save(); drawAll();
  if (signedIn()) api("account/like", 0, { videoId: t.vid, on }).catch((e) => {
    // Put it back if YouTube Music said no.
    setLikes(!on ? [t, ...likes().filter((x) => x.vid !== t.vid)] : likes().filter((x) => x.vid !== t.vid));
    save(); drawAll(); snack(e.message);
  });
}

// ═══════════════════════════════ Mini player ═══════════════════════════════
const mini = $("#mini");
let miniId = "";
function drawMini() {
  const t = cur();
  mini.classList.toggle("hidden", !t);
  barHeight();
  if (!t) return;
  const sub = failed ? "Unavailable · Tap to retry" : t.artist;
  if (miniId !== t.vid) {
    miniId = t.vid;
    mini.innerHTML = `<div class="r"><span class="swap">${art(t)}</span><div class="t swap"><b>${esc(t.title)}</b><small id="msub">${esc(sub)}</small></div>
      <button class="g" data-act="save" id="msave"></button><button class="g" data-act="toggle" id="mplay" aria-label="Play or pause"></button>${glyph("next", "next", { size: 27, label: "Next" })}</div><div class="pr"><i></i></div>`;
  }
  $("#msub").textContent = sub;
  const sb = $("#msave");
  sb.innerHTML = ic(liked(t) ? "checkc" : "addc", 24);
  sb.classList.toggle("acc", liked(t));
  sb.setAttribute("aria-label", liked(t) ? "Manage saved song" : "Save");
  drawPlayState();
}
(() => {
  let s = null;
  mini.addEventListener("pointerdown", (e) => { if (!e.target.closest("button")) s = { x: e.clientX, y: e.clientY, h: null }; });
  mini.addEventListener("pointermove", (e) => {
    if (!s) return;
    const dx = e.clientX - s.x, dy = e.clientY - s.y;
    if (s.h === null && Math.hypot(dx, dy) > 8) s.h = Math.abs(dx) > Math.abs(dy);
    if (s.h === true) { mini.style.transition = "none"; mini.style.transform = `translateX(${dx * .24}px)`; mini.style.opacity = String(1 - Math.min(.28, Math.abs(dx) / 600)); }
    if (s.h === false && dy < 0) { mini.style.transition = "none"; mini.style.transform = `translateY(${dy * .22}px)`; }
  });
  const end = (e) => {
    if (!s) return;
    const dx = e.clientX - s.x, dy = e.clientY - s.y, h = s.h; s = null;
    mini.style.transition = ""; mini.style.transform = ""; mini.style.opacity = "";
    if (h === true && Math.abs(dx) >= 60) { buzz(); skip(dx < 0); }
    else if (h === false && -dy >= 34) openPlayer();
    else if (h === null) openPlayer();
  };
  mini.addEventListener("pointerup", end);
  mini.addEventListener("pointercancel", () => { s = null; mini.style.transform = ""; mini.style.opacity = ""; });
})();

// ═══════════════════════════════ Player ═══════════════════════════════
const player = $("#player");
let playerId = "";
function openPlayer() {
  if (!cur()) return;
  drawPlayer(true);
  player.classList.add("open");
  player.setAttribute("aria-hidden", "false");
  pushLayer("player");
  buzz();
}
function closePlayer(fromPop = false) {
  if (!player.classList.contains("open")) return;
  player.classList.remove("open");
  player.setAttribute("aria-hidden", "true");
  if (!fromPop) popLayer("player");
}
function drawPlayer(full = false) {
  const t = cur();
  if (!t) return;
  if (full || !$(".pw", player)) {
    player.innerHTML = `<div class="bg"></div><div class="amb"></div><div class="shade"></div><div class="pw" id="pw">
      <div class="ptop">${glyph("down", "closeplayer", { size: 32, label: "Minimize" })}<b id="pmode"></b><div class="r"><button class="g" data-act="artwork" id="pview" aria-label="Switch artwork view"></button>${glyph("more", "options", { size: 27, label: "Track options", data: 'id="pmore"' })}</div></div>
      <div class="deck" id="deck"><canvas></canvas><div class="cov" data-act="artwork"></div></div>
      <div class="pmeta"><div class="t"><b id="ptitle"></b><small id="partist" data-act="findartist"></small></div><button class="g" data-act="save" id="psave" style="width:52px;height:52px"></button></div>
      <div><div class="groove" id="groove"><canvas></canvas></div>
        <div class="ptime"><span id="tnow">0:00</span><button class="qchip" data-act="quality" id="qchip">${ic("eq", 16)}<span id="qlabel"></span>${ic("expand", 16)}</button><span id="tend">–:––</span></div></div>
      <div class="ctl"><button class="g" data-act="shuffle" id="pshuf" aria-label="Shuffle">${ic("shuffle", 24)}</button>${glyph("prev", "prev", { size: 38, cls: "b52", label: "Previous" })}
        <button class="play" data-act="toggle" id="pplay" aria-label="Play or pause"></button>${glyph("next", "next", { size: 38, cls: "b52", label: "Next" })}<button class="g" data-act="repeat" id="prep" aria-label="Repeat"></button></div>
      <div class="pbtm">${action("Lyrics", "lyrics", { icon: "quote", cls: "sec" })}<button class="g b54 s2" data-act="timer" id="psleep" aria-label="Sleep timer">${ic("moon", 23)}</button>${action("Queue", "queue", { icon: "qmusic", cls: "sec" })}</div>
    </div>`;
    sizeDeck();
    const dc = $("#deck canvas");
    paint(dc, (x, w, h, turn) => deckArt(x, w, h, turn));
    paint($("#groove canvas"), (x, w, h) => groove(x, w, h), true);
    bindGroove($("#groove"));
    bindPlayerGestures();
    playerId = "";
  }
  if (playerId !== t.vid) {
    const first = !playerId; playerId = t.vid;
    const cov = $("#deck .cov");
    cov.innerHTML = art(t);
    cov.classList.remove("in-l", "in-r");
    if (!first) { void cov.offsetWidth; cov.classList.add(swipeDir > 0 ? "in-r" : "in-l"); }
    $(".bg", player).style.backgroundImage = t.art ? `url("${t.art}")` : "none";
    $("#ptitle").textContent = t.title;
    $("#partist").textContent = t.artist;
    bars = barsFor(t.vid);
  }
  $("#pmode").textContent = S.vinyl ? "On vinyl" : "Now playing";
  $("#pview").innerHTML = ic(S.vinyl ? "square" : "album", 24);
  $("#deck").classList.toggle("vinyl", S.vinyl);
  const ps = $("#psave"); ps.innerHTML = ic(liked(t) ? "checkc" : "addc", 36); ps.classList.toggle("acc", liked(t));
  $("#pshuf").classList.toggle("acc", S.shuffle); $("#pshuf").classList.toggle("soft", !S.shuffle);
  const rp = $("#prep"); rp.innerHTML = ic(S.repeat === "one" ? "repeat1" : "repeat", 25); rp.classList.toggle("acc", S.repeat !== "off"); rp.classList.toggle("soft", S.repeat === "off");
  drawQuality(); drawPlayState(); drawProgress();
}
function sizeDeck() {
  const pw = $("#pw"); if (!pw) return;
  const W = pw.clientWidth, H = player.clientHeight;
  const compact = H < 680;
  const m = compact ? 20 : 26;
  pw.style.setProperty("--m", `${m}px`);
  pw.classList.toggle("compact", compact);
  const size = Math.min(W - m * 2, Math.max(208, H - 368 - parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--top") || 0)), 465);
  const d = $("#deck"); d.style.width = d.style.height = `${size}px`;
}
window.addEventListener("resize", () => { if (player.classList.contains("open")) sizeDeck(); barHeight(); });
let lift = 0, spinAt = 0, lastNow = 0;
function deckArt(x, w, h, turn, now = performance.now()) {
  const playing = !A.paused && !silent();
  lift += ((playing ? 1 : 0) - lift) * .06;
  if (playing && S.vinyl) spinAt += (now - lastNow) / 18000 * 360;
  lastNow = now;
  if (!S.vinyl) return;
  const t = tone(), u = Math.min(w, h), r = u * .367;
  const cx = w / 2 + u * (.051 + .077 * lift), cy = h / 2 - u * .035;
  const g = x.createRadialGradient(cx, cy, 0, cx, cy, u * .61);
  g.addColorStop(0, alpha(t, .59)); g.addColorStop(1, alpha(t, 0));
  x.fillStyle = g; x.beginPath(); x.arc(cx, cy, u * .61, 0, 7); x.fill();
  x.strokeStyle = alpha(WHITE, .16); x.lineWidth = .6;
  for (let i = 0; i < 3; i++) { x.beginPath(); x.arc(cx, cy, r * (1.06 + .069 * i), 0, 7); x.stroke(); }
  vinyl(x, cx, cy, r, spinAt % 360, t);
  star(x, cx + .225 * u, cy - .315 * u, u * .043);
  star(x, cx + .235 * u, cy + .30 * u, u * .025);
  star(x, w / 2 - u * .38, h / 2 - u * .424, u * .018);
  void turn;
}
// Groove seek bar: a fixed pattern per song.
let bars = [], scrub = null;
function barsFor(id) {
  let s = 0; for (const c of id) s = (s * 31 + c.charCodeAt(0)) | 0;
  const r = rng(s);
  return Array.from({ length: 64 }, (_, i) => .18 + (.33 + r() * .48) * (.5 + .5 * Math.abs(Math.sin(i * .32 + 1.1))));
}
function progress() { const d = A.duration || cur()?.duration || 0; return scrub ?? (d ? Math.min(1, A.currentTime / d) : 0); }
function groove(x, w, h) {
  if (!bars.length) return;
  const p = progress(), bw = w / bars.length, cy = h / 2, t = tone();
  x.lineCap = "round"; x.lineWidth = bw * .58;
  bars.forEach((b, i) => { const px = bw * (i + .5), hh = cy * b; x.strokeStyle = px <= p * w ? t : alpha(WHITE, .39); x.beginPath(); x.moveTo(px, cy - hh); x.lineTo(px, cy + hh); x.stroke(); });
  if (A.duration || cur()?.duration) { x.strokeStyle = WHITE; x.lineWidth = 2.5; x.beginPath(); x.moveTo(p * w, 1); x.lineTo(p * w, h - 1); x.stroke(); }
}
function bindGroove(el) {
  const at = (e) => { const r = el.getBoundingClientRect(); return Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)); };
  el.addEventListener("pointerdown", (e) => { e.stopPropagation(); el.setPointerCapture(e.pointerId); scrub = at(e); buzz(); drawProgress(); });
  el.addEventListener("pointermove", (e) => { if (scrub !== null) { scrub = at(e); drawProgress(); } });
  const end = () => { if (scrub === null) return; const d = A.duration || 0; if (d) A.currentTime = Math.min(d - .5, scrub * d); scrub = null; drawProgress(); };
  el.addEventListener("pointerup", end); el.addEventListener("pointercancel", () => { scrub = null; });
}
function drawProgress() {
  const d = A.duration || cur()?.duration || 0;
  const bar = $("#mini .pr i"); if (bar) bar.style.width = `${(d ? A.currentTime / d : 0) * 100}%`;
  if (!player.classList.contains("open")) return;
  const tn = $("#tnow"); if (tn) tn.textContent = clock(progress() * d);
  const te = $("#tend"); if (te) te.textContent = A.duration ? clock(A.duration) : "–:––";
}
function drawQuality() {
  const q = $("#qlabel"); if (!q) return;
  q.textContent = failed ? "Unavailable" : waiting ? "Buffering…" : quality || QUALITY.find((x) => x[0] === S.quality)[1];
}
function drawPlayState() {
  const playing = !A.paused && !silent();
  const mp = $("#mplay"); if (mp) mp.innerHTML = ic(failed ? "refresh" : playing ? "pause" : "play", 32);
  const pp = $("#pplay");
  if (pp) {
    const k = failed ? "refresh" : playing ? "pause" : "play";
    if (pp.dataset.k !== k) { pp.dataset.k = k; pp.innerHTML = ic(k, 43); }
    pp.classList.toggle("wait", waiting && playing);
  }
  const sl = $("#psleep"); if (sl) { sl.style.background = Sleep.enabled ? "var(--accent)" : ""; sl.style.color = Sleep.enabled ? "var(--ink)" : ""; }
  $("#deck")?.classList.toggle("paused", !playing);
  drawQuality();
  if (Q.open) drawQueue();
}
function drawAll() {
  drawMini();
  if (player.classList.contains("open")) drawPlayer();
  const id = cur()?.vid;
  $$(".mrow[data-act=playat]", view).forEach((r) => { const o = REG.get(r.dataset.k); r.classList.toggle("now", !!o && o.list[o.i]?.vid === id); });
  if (Q.open) drawQueue();
}
function bindPlayerGestures() {
  // Swipe sideways on the cover to skip; pull down from the top to minimize.
  const pw = $("#pw");
  let s = null;
  pw.addEventListener("pointerdown", (e) => { if (e.target.closest("#groove,button")) return; s = { x: e.clientX, y: e.clientY, h: null }; });
  pw.addEventListener("pointermove", (e) => {
    if (!s) return;
    const dx = e.clientX - s.x, dy = e.clientY - s.y;
    if (s.h === null && Math.hypot(dx, dy) > 10) { s.h = Math.abs(dx) > Math.abs(dy); if (!s.h && (dy <= 0 || pw.scrollTop > 0)) { s = null; return; } }
    if (s.h === true) { pw.style.transition = "none"; pw.style.transform = `translateX(${dx * .24}px)`; pw.style.opacity = String(1 - Math.min(.28, Math.abs(dx) / 500)); }
    if (s.h === false) { player.style.transition = "none"; player.style.transform = `translateY(${dy * .52}px)`; }
  });
  const end = (e) => {
    if (!s) return;
    const dx = e.clientX - s.x, dy = e.clientY - s.y, h = s.h; s = null;
    pw.style.transition = "transform .35s var(--spring), opacity .3s"; pw.style.transform = ""; pw.style.opacity = "";
    player.style.transition = ""; player.style.transform = "";
    if (h === true && Math.abs(dx) >= 60) { buzz(); skip(dx < 0); }
    if (h === false && dy >= 68) closePlayer();
  };
  pw.addEventListener("pointerup", end);
  pw.addEventListener("pointercancel", () => { s = null; pw.style.transform = ""; player.style.transform = ""; });
}

// ═══════════════════════════════ Layers (back button) ═══════════════════════════════
const layers = [];
let ignorePop = 0;
function pushLayer(name) { layers.push(name); history.pushState({ layer: name }, ""); }
function popLayer(name) { const i = layers.lastIndexOf(name); if (i >= 0) { layers.splice(i, 1); ignorePop++; history.back(); } }
window.addEventListener("popstate", () => {
  if (ignorePop > 0) { ignorePop--; return; }
  const top = layers.pop();
  if (top === "sheet") closeSheet(true);
  else if (top === "player") closePlayer(true);
});

// ═══════════════════════════════ Sheets (panels) ═══════════════════════════════
const sheet = $("#sheet");
function openSheet(html) {
  const wasOpen = sheet.classList.contains("open");
  $(".panel", sheet).innerHTML = `<div class="grab"></div>${html}`;
  $(".panel", sheet).scrollTop = 0;
  sheet.classList.add("open"); sheet.setAttribute("aria-hidden", "false");
  if (!wasOpen) pushLayer("sheet");
  $$("canvas[data-paint]", sheet).forEach((c) => { if (c.dataset.paint === "spin") paint(c, (x, w, h, t) => spinArt(x, w, h, t)); });
}
function closeSheet(fromPop = false) {
  if (!sheet.classList.contains("open")) return;
  sheet.classList.remove("open"); sheet.setAttribute("aria-hidden", "true");
  Q.open = false; L.el = null;
  if (!fromPop) popLayer("sheet");
}
$(".scrim", sheet).addEventListener("click", () => closeSheet());
(() => { // drag the sheet down to close
  const p = $(".panel", sheet); let y0 = null;
  p.addEventListener("touchstart", (e) => { if (p.scrollTop <= 0) y0 = e.touches[0].clientY; }, { passive: true });
  p.addEventListener("touchmove", (e) => { if (y0 === null) return; const dy = e.touches[0].clientY - y0; if (dy > 0) { p.style.transition = "none"; p.style.transform = `translateY(${dy}px)`; } }, { passive: true });
  p.addEventListener("touchend", (e) => { if (y0 === null) return; const dy = e.changedTouches[0].clientY - y0; y0 = null; p.style.transition = ""; p.style.transform = ""; if (dy > 110) closeSheet(); });
})();
function panelOptions(t) {
  const k = reg(t);
  const pl = t._pl ? S.playlists.find((p) => p.id === t._pl) : null;
  let o = `${row(t, 0, [t], { suffix: "" })}<div class="divider"></div>`;
  if (t._remote && Page?.owned) {
    const tr = Page.d.tracks;
    if (t._row > 0 && tr[t._row - 1]?.entry) o += menu("up", "Move up", "moveremote", { data: `data-k="${k}" data-d="-1"` });
    if (t._row < tr.length - 1) o += menu("dn", "Move down", "moveremote", { data: `data-k="${k}" data-d="1"` });
    o += menu("remc", "Remove from playlist", "removeremote", { accent: true, data: `data-k="${k}"` });
  }
  if (pl) {
    if (t._row > 0) o += menu("up", "Move up", "moverow", { data: `data-id="${pl.id}" data-i="${t._row}" data-d="-1"` });
    if (t._row < pl.tracks.length - 1) o += menu("dn", "Move down", "moverow", { data: `data-id="${pl.id}" data-i="${t._row}" data-d="1"` });
    o += menu("remc", "Remove from playlist", "removerow", { accent: true, data: `data-id="${pl.id}" data-i="${t._row}"` });
  }
  o += menu(liked(t) ? "checkc" : "addc", liked(t) ? "Remove from liked songs" : "Save to liked songs", "liketoggle", { data: `data-k="${k}"` });
  o += menu("pladd", "Add to playlist", "toplaylists", { data: `data-k="${k}"` });
  o += menu("plplay", "Play next", "playnext", { data: `data-k="${k}"` });
  o += menu("qmusic", "Add to queue", "addqueue", { data: `data-k="${k}"` });
  if (t.artist) o += menu("person", "Find artist", "findartist", { data: `data-k="${k}"` });
  if (t.vid === cur()?.vid) {
    o += menu("speed", "Playback speed", "speed", { detail: speedLabel(S.speed) });
    const pos = Math.floor(A.currentTime);
    if (pos > 0) o += menu("link", `Share from ${clock(pos)}`, "shareat", { data: `data-k="${k}" data-s="${pos}"` });
  }
  o += menu("share", "Share song", "share", { data: `data-k="${k}"` });
  openSheet(o);
}
function panelPlaylists(t) {
  const k = reg(t);
  let o = section("Add to playlist");
  if (liked(t)) o += menu("remc", "Unlike", "unlikeclose", { detail: "Remove from liked songs", data: `data-k="${k}"` }) + `<div class="divider" style="margin:0 21px"></div>`;
  o += menu("plus", "New private playlist", "newlist", { accent: true, data: `data-k="${k}"` });
  if (signedIn()) {
    if (!Acct.lib) { o += loading(); sync().then(() => { if (sheet.classList.contains("open") && $("#pladd")) panelPlaylists(t); }); }
    o += `<span id="pladd"></span>` + (Acct.lib?.playlists || []).map((p, i) => row(p, i, null, { act: "addremote", data: `data-id="${esc(p.id)}" data-tk="${k}"` })).join("");
    openSheet(o); return;
  }
  o += S.playlists.map((p, i) => row({ kind: "local", id: p.id, title: p.name, sub: `${p.tracks.length} songs${p.tracks.some((x) => x.vid === t.vid) ? "  ·  Added" : ""}`, art: p.tracks[0]?.art }, i, null, { act: "addto", data: `data-id="${p.id}" data-tk="${k}"` })).join("");
  openSheet(o);
}
function panelName(title, value, act, data = "") {
  openSheet(`${section(title)}<input class="field" id="nm" maxlength="120" placeholder="Playlist name" value="${esc(value)}"><div class="sheet-btns"><button data-act="closesheet">Cancel</button><button data-act="${act}" ${data}>${act === "rename2" ? "Save" : "Create"}</button></div>`);
  setTimeout(() => $("#nm")?.focus(), 350);
}
function panelChoice(title, opts, on, act) {
  openSheet(section(title) + opts.map(([v, l, d]) => `<button class="menu" data-act="${act}" data-v="${v}">${ic(v === on ? "checkc" : "addc", 25, v === on ? 'style="color:var(--accent)"' : 'style="opacity:.35"')}<span class="t"><b>${esc(l)}</b>${d ? `<small>${esc(d)}</small>` : ""}</span></button>`).join(""));
}
function panelTimer() {
  let o = section("Sleep timer");
  if (Sleep.enabled) o += menu("close", "Cancel timer", "sleepcancel", { accent: true, detail: Sleep.atEnd ? "Pausing after this song" : `Pausing in ${clock((Sleep.until - Date.now()) / 1000)}` });
  for (const m of [0, 15, 30, 45, 60, 90]) o += menu(m ? "moon" : "note", m ? `${m} minutes` : "End of this song", "sleep", { data: `data-m="${m}"` });
  openSheet(o);
}
function panelMixes() {
  const list = buildMix();
  let o = spinCard(false) + chips(POOLS.map((p) => p[1]), POOLS.findIndex((p) => p[0] === S.pool), "pool") + chips(["15 min", "30 min", "45 min", "60 min"], [15, 30, 45, 60].indexOf(S.minutes), "minutes");
  if (!list.length) o += Home.loading ? loading() : notice("No songs in this mix yet", "Try another source or like a few songs first.");
  else o += section("In this mix") + list.map((t, i) => row(t, i, list)).join("");
  openSheet(o);
}
const Q = { open: false };
function drawQueue() {
  const p = $(".panel", sheet);
  if (!Q.open || !p) return;
  const pos = order.indexOf(S.idx);
  const rest = order.slice(pos + 1).reduce((a, i) => a + (S.queue[i]?.duration || 0), 0);
  const left = Math.round((rest + Math.max(0, (A.duration || 0) - A.currentTime)) / (S.speed || 1) / 60);
  const keep = p.scrollTop;
  p.innerHTML = `<div class="grab"></div><div class="section" style="padding-top:8px"><div style="flex:1"><h2>Queue  ·  ${S.queue.length}</h2>${left > 0 && !S.shuffle ? `<small class="soft" style="font:400 14px Outfit,system-ui">About ${left} min left</small>` : ""}</div><button class="acc" style="padding:10px;font:600 15px Outfit,system-ui,sans-serif" data-act="tonow">Now playing</button></div>`
    + order.map((qi, k) => { const t = S.queue[qi]; const now = qi === S.idx;
      return row(t, k, null, { act: "jump", data: `data-qi="${qi}"`, suffix: now ? `<span class="acc" style="padding:12px">${ic("eq")}</span>` : `${k > 0 ? glyph("up", "qmove", { size: 21, data: `data-p="${k}" data-d="-1"` }) : ""}${k < order.length - 1 ? glyph("dn", "qmove", { size: 21, data: `data-p="${k}" data-d="1"` }) : ""}${glyph("close", "qremove", { size: 21, cls: "soft", data: `data-qi="${qi}"` })}` }); }).join("");
  p.scrollTop = keep;
  $$(".mrow", p).forEach((r) => r.classList.remove("rise"));
}
function panelQueue() { openSheet(""); Q.open = true; drawQueue(); setTimeout(() => scrollToNow(), 60); }
function scrollToNow() { const p = $(".panel", sheet); const r = $(".mrow.now", p) || $$(".mrow", p)[order.indexOf(S.idx)]; if (r) p.scrollTo({ top: r.offsetTop - 80, behavior: "smooth" }); }

// Lyrics (LRCLIB, like the app's lyric sheet; lines light up when timing is known)
const L = { el: null, id: "", lines: null, at: -1 };
async function panelLyrics() {
  const t = cur(); if (!t) return;
  openSheet(`<div class="section" style="padding-top:8px;align-items:center"><div style="flex:1;min-width:0"><h2>Lyrics</h2><small class="acc" style="font:500 15px Outfit,system-ui,sans-serif;display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(t.title)}</small></div>${glyph("tminus", "lyricsize", { data: 'data-d="-2"', label: "Smaller lyrics" })}${glyph("tplus", "lyricsize", { data: 'data-d="2"', label: "Larger lyrics" })}</div><div id="lyr">${loading()}</div>`);
  L.el = $("#lyr"); L.id = t.vid; L.lines = null; L.at = -1;
  try { await navigator.wakeLock?.request("screen"); } catch {}
  try {
    const clean = t.title.replace(/\s*[([].*?[)\]]/g, "");
    const q = new URLSearchParams({ track_name: clean, artist_name: (t.artist || "").split(",")[0], ...(t.duration ? { duration: String(t.duration) } : {}) });
    let r = await fetch(`https://lrclib.net/api/get?${q}`);
    let d = r.ok ? await r.json() : null;
    if (!d || (!d.syncedLyrics && !d.plainLyrics)) {
      r = await fetch(`https://lrclib.net/api/search?${new URLSearchParams({ q: `${(t.artist || "").split(",")[0]} ${clean}` })}`);
      const l = r.ok ? await r.json() : [];
      d = l.find((x) => x.syncedLyrics) || l.find((x) => x.plainLyrics) || null;
    }
    if (!L.el || L.id !== t.vid) return;
    if (d?.syncedLyrics) {
      L.lines = d.syncedLyrics.split("\n").map((ln) => { const m = ln.match(/^\[(\d+):(\d+(?:\.\d+)?)\]\s*(.*)$/); return m ? [+m[1] * 60 + +m[2], m[3] || "♪"] : null; }).filter(Boolean);
      L.el.innerHTML = `<div class="lyr synced" style="font-size:${S.lyricSize}px">${L.lines.map(([s, x]) => `<p data-act="lyrseek" data-s="${s}">${esc(x)}</p>`).join("")}<small>Lyrics from LRCLIB</small></div>`;
      syncLyrics(true);
    } else if (d?.plainLyrics) L.el.innerHTML = `<div class="lyr" style="font-size:${S.lyricSize}px">${d.plainLyrics.split("\n").map((x) => `<p>${esc(x) || "&nbsp;"}</p>`).join("")}<small>Lyrics from LRCLIB</small></div>`;
    else L.el.innerHTML = notice("No lyrics available for this song.");
  } catch { if (L.el) L.el.innerHTML = notice("Couldn’t load lyrics.", "", "lyrics"); }
}
function syncLyrics(jump = false) {
  if (!L.el || !L.lines || cur()?.vid !== L.id) return;
  const now = A.currentTime + .25;
  let i = -1;
  for (let k = 0; k < L.lines.length; k++) { if (L.lines[k][0] <= now) i = k; else break; }
  if (i === L.at) return;
  L.at = i;
  const ps = $$(".lyr p", L.el);
  ps.forEach((p, k) => p.classList.toggle("on", k === i));
  const p = ps[Math.max(0, i)], panel = $(".panel", sheet);
  if (p && panel) panel.scrollTo({ top: L.el.offsetTop + p.offsetTop - panel.clientHeight * .35, behavior: jump ? "auto" : "smooth" });
}
function addSongPanel(pl) {
  openSheet(`${section(`Add to ${pl.name}`)}<div class="sbox">${ic("search")}<input id="as" type="search" autocomplete="off" placeholder="Find a song"></div><div id="asr"></div>`);
  const box = $("#asr"), inp = $("#as");
  const show = (list, title) => { box.innerHTML = (title ? section(title) : "") + list.map((t, i) => row(t, i, list, { act: "addsong2", data: `data-id="${pl.id}" data-tk="${reg(t)}" ${pl.remote ? 'data-remote="1"' : ""}`, suffix: `<span class="acc" style="padding:12px">${ic("plus")}</span>` })).join(""); };
  const seen = new Set(); show([...likes(), ...S.recent].filter((t) => !seen.has(t.vid) && seen.add(t.vid)), "Liked and recent");
  inp.addEventListener("input", () => {
    clearTimeout(inp.t);
    inp.t = setTimeout(async () => {
      const q = inp.value.trim();
      if (!q) { const s2 = new Set(); show([...likes(), ...S.recent].filter((t) => !s2.has(t.vid) && s2.add(t.vid)), "Liked and recent"); return; }
      box.innerHTML = loading();
      try { const r = await api(`find?kind=songs&q=${encodeURIComponent(q)}`, 300); if (inp.value.trim() === q) show(r.items); }
      catch { box.innerHTML = notice("Search failed. Try again."); }
    }, 420);
  });
}
async function share(t, at = 0) {
  const url = isTrack(t) ? `https://music.youtube.com/watch?v=${t.vid}${at ? `&t=${at}s` : ""}` : t.kind === "playlist" ? `https://music.youtube.com/playlist?list=${t.id}` : `https://music.youtube.com/browse/${t.id}`;
  try { if (navigator.share) { await navigator.share({ title: t.title, url }); return; } } catch { return; }
  try { await navigator.clipboard.writeText(url); snack("Link copied"); } catch { snack(url); }
}

// ═══════════════════════════════ Setup ═══════════════════════════════
const setupEl = $("#setup");
let stage = 0;
function showSetup() {
  setupEl.classList.remove("hidden");
  setupEl.innerHTML = `<div class="glow"></div><div class="top">${brand()}<div class="dots">${[0, 1, 2].map((i) => `<i class="${i === stage ? "on" : ""}"></i>`).join("")}</div></div>
    <div class="pages" id="pages">${[0, 1, 2].map((i) => `<div class="pg"><div class="art-area">${i === 1 ? demoPlayer() : `<canvas data-scene="${i}"></canvas>`}</div><div class="words">
      <h1>${["Your music.", "Pick your", "Bring your"][i]}<i>${["In motion.", "color.", "library."][i]}</i></h1>
      ${i === 1 ? swatches() : `<p>${i === 0 ? "Search YouTube Music, find a new favorite and keep listening with the screen off." : "Sign in to YouTube Music to sync liked songs and edit your playlists. Guest likes stay on this device."}</p>`}
    </div></div>`).join("")}</div>
    <div class="setup-btns">${stage > 0 ? glyph("back", "setupback", { cls: "s2 b54", label: "Back" }) : ""}${action(["Get started", "Continue", "Sign in to YouTube Music"][stage], stage < 2 ? "setupnext" : "signin", { icon: stage < 2 ? "arrow" : "", cls: "grow" })}</div>
    ${stage === 2 ? `<button class="guest" data-act="setupnext">Continue as guest</button>` : ""}`;
  const pages = $("#pages");
  pages.style.transform = `translateX(${-stage * 100}vw)`;
  $$("canvas[data-scene]", setupEl).forEach((c) => paint(c, (x, w, h, t) => scene(x, w, h, t, +c.dataset.scene)));
  const wave = $("#demowave"); if (wave) paint(wave, (x, w, h, t) => demoWave(x, w, h, t));
  // swipe between steps
  let x0 = null;
  pages.addEventListener("touchstart", (e) => { x0 = e.touches[0].clientX; }, { passive: true });
  pages.addEventListener("touchend", (e) => { if (x0 === null) return; const dx = e.changedTouches[0].clientX - x0; x0 = null; if (dx < -60 && stage < 2) { stage++; showSetup(); } else if (dx > 60 && stage > 0) { stage--; showSetup(); } });
}
const demoPlayer = () => `<div style="position:absolute;inset:0;display:grid;place-items:center"><div style="width:min(360px,calc(100% - 64px));transform:rotate(-5deg);border-radius:32px;padding:22px;border:1px solid rgba(238,234,248,.16);box-shadow:0 24px 50px rgba(0,0,0,.5);background:linear-gradient(135deg,color-mix(in srgb,var(--ink),var(--accent) 35%),var(--s1),var(--ink))">
  <div style="display:flex;align-items:center;gap:16px"><span style="width:66px;height:66px;border-radius:15px;flex:none;background:radial-gradient(circle at 63% 80%,transparent 8%,rgba(17,16,23,.9) 9%,transparent 11%,rgba(17,16,23,.9) 15%,transparent 17%,rgba(17,16,23,.9) 21%,transparent 23%,rgba(17,16,23,.9) 27%,transparent 29%,rgba(17,16,23,.9) 33%,transparent 35%,rgba(17,16,23,.9) 39%,transparent 41%),linear-gradient(135deg,#FFE1FC,var(--accent),#BC9AFF)"></span>
  <div style="flex:1"><b style="font:700 23px Outfit,system-ui,sans-serif;display:block">Overture</b><small class="soft" style="font:400 14px Outfit,system-ui">OverrideMusic</small></div><span class="acc">${ic("checkc", 27)}</span></div>
  <canvas id="demowave" style="width:100%;height:34px;margin:24px 0"></canvas>
  <div style="display:flex;justify-content:space-evenly;align-items:center">${ic("prev", 32)}<span style="width:54px;height:54px;border-radius:50%;background:var(--accent);color:var(--ink);display:grid;place-items:center">${ic("pause", 30)}</span>${ic("next", 32)}</div></div></div>`;
function demoWave(x, w, h, turn) {
  const bw = w / 46, cy = h / 2; x.lineCap = "round"; x.lineWidth = bw * .54;
  for (let i = 0; i < 46; i++) { const hh = (.15 + .82 * Math.abs(Math.sin(i * .63 + turn / 17) * Math.cos(i * .21))) * cy; const px = (i + .5) * bw; x.strokeStyle = i < 29 ? tone() : alpha(WHITE, .36); x.beginPath(); x.moveTo(px, cy - hh); x.lineTo(px, cy + hh); x.stroke(); }
}
function scene(x, w, h, turn, page) {
  const t = tone(), u = Math.min(w, h), tt = rad(turn);
  const cx = w / 2, cy = h / 2 + Math.sin(tt * 3) * u * .018, r = u * .405;
  if (page === 0) {
    x.strokeStyle = alpha(WHITE, .14); x.lineWidth = .55;
    for (let i = 0; i < 2; i++) { x.beginPath(); x.arc(cx, cy, r * (1.1 + i * .1), 0, 7); x.stroke(); }
    const orbit = (back) => {
      x.save(); x.translate(cx, cy); x.rotate(rad(-24));
      const g = x.createLinearGradient(-u * .686, 0, u * .686, 0); g.addColorStop(0, BRAND_MID); g.addColorStop(.5, t); g.addColorStop(1, BRAND_LIGHT);
      x.strokeStyle = g; x.lineWidth = back ? 1 : 1.6; x.beginPath(); x.ellipse(0, 0, u * .686, u * .155, 0, back ? 0 : 0, back ? 7 : Math.PI); x.stroke();
      if (!back) { const a = 1.7 + Math.sin(tt * 2) * 1.28; x.fillStyle = BRAND_LIGHT; x.beginPath(); x.arc(Math.cos(a) * u * .686, Math.sin(a) * u * .155, u * .017, 0, 7); x.fill(); x.fillStyle = WHITE; x.beginPath(); x.arc(Math.cos(a) * u * .686, Math.sin(a) * u * .155, u * .009, 0, 7); x.fill(); }
      x.restore();
    };
    orbit(true); vinyl(x, cx, cy, r, turn, t); orbit(false);
    star(x, cx + .378 * u, cy - .327 * u, u * (.055 + .012 * Math.sin(tt * 5)));
    star(x, cx - .39 * u, cy + .27 * u, .033 * u); star(x, cx - .36 * u, cy - .34 * u, .016 * u);
  } else {
    const side = u * .62;
    vinyl(x, cx + u * .164, cy - u * .073, u * .32, turn, t);
    x.save(); x.translate(cx, cy); x.rotate(rad(-12)); x.translate(-cx, -cy);
    const px = cx - u * .437, py = cy - u * .265;
    const g = x.createLinearGradient(px, py, px + side, py + side);
    [BRAND_LIGHT, t, BRAND_MID, BRAND_DEEP].forEach((c, i) => g.addColorStop(i / 3, c));
    x.fillStyle = g; roundRect(x, px, py, side, side, u * .054); x.fill();
    x.save(); roundRect(x, px, py, side, side, u * .054); x.clip();
    x.strokeStyle = alpha(INK, .75); x.lineWidth = side * .012;
    for (let i = 0; i < 25; i++) { x.beginPath(); x.arc(px + side, py + side, side * (.215 + i * .029), 0, 7); x.stroke(); }
    x.restore();
    heart(x, px + side / 2 - side * .19, py + side / 2 - side * .18, side * .18, INK);
    x.restore();
    star(x, cx + .37 * u, cy + .27 * u, u * .049); star(x, cx - .3 * u, cy - .36 * u, u * .026);
  }
}

// ═══════════════════════════════ Actions ═══════════════════════════════
document.addEventListener("click", async (e) => {
  const el = e.target.closest("[data-act]");
  if (!el) return;
  const act = el.dataset.act;
  const o = el.dataset.k ? REG.get(el.dataset.k) : null;
  const tk = el.dataset.tk ? REG.get(el.dataset.tk) : null;
  switch (act) {
    case "tab": { buzz(); const t = el.dataset.t; if (tab === t && location.hash === `#/${t}`) view.scrollTo({ top: 0, behavior: "smooth" }); else { tab = t; go(`#/${t}`); } break; }
    case "go": go(el.dataset.to); break;
    case "back": history.back(); break;
    case "reload": render(); break;
    case "settings": go("#/settings"); break;
    case "open": openItem(o); break;
    case "playat": closeSheetIfQueue(); start(o.list, o.i); break;
    case "playall": if (o?.length) { start(o, 0); openPlayer(); } break;
    case "shuffleall": if (o?.length) { start(o, Math.floor(Math.random() * o.length), true); openPlayer(); } break;
    case "playliked": e.stopPropagation(); start(likes(), 0); openPlayer(); break;
    case "options": e.stopPropagation(); panelOptions(o); break;
    case "toggle": toggle(); break;
    case "next": skip(true); break;
    case "prev": skip(false); break;
    case "save": e.stopPropagation(); if (cur()) save_(cur()); break;
    case "shuffle": S.shuffle = !S.shuffle; rebuildOrder(); save(); buzz(); drawPlayer(); break;
    case "repeat": S.repeat = { off: "all", all: "one", one: "off" }[S.repeat]; save(); buzz(); drawPlayer(); break;
    case "artwork": S.vinyl = !S.vinyl; save(); buzz(); if (player.classList.contains("open")) drawPlayer(); if (route() === "settings") render(); break;
    case "closeplayer": closePlayer(); break;
    case "lyrics": panelLyrics(); break;
    case "queue": panelQueue(); break;
    case "timer": panelTimer(); break;
    case "sleep": Sleep.arm(+el.dataset.m); closeSheet(); snack(+el.dataset.m ? `Pausing in ${el.dataset.m} minutes` : "Pausing after this song"); drawPlayState(); break;
    case "sleepcancel": Sleep.cancel(); closeSheet(); break;
    case "quality": panelChoice("Audio quality", QUALITY, S.quality, "setquality"); break;
    case "setquality": {
      S.quality = el.dataset.v; save(); closeSheet();
      if (cur() && !silent()) { const at = A.currentTime, playing = !A.paused; A.src = streamURL(cur()); A.addEventListener("loadedmetadata", () => { A.currentTime = at; }, { once: true }); if (playing) A.play().catch(() => {}); quality = ""; api(`format?id=${cur().vid}&q=${S.quality}`, 3600).then((d) => { quality = d.label || ""; drawQuality(); }).catch(() => {}); }
      if (route() === "settings") render(); drawQuality(); break;
    }
    case "speed": panelChoice("Playback speed", [.5, .75, 1, 1.25, 1.5, 1.75, 2].map((s) => [String(s), speedLabel(s), s === 1 ? "Normal" : ""]), String(S.speed), "setspeed"); break;
    case "setspeed": S.speed = +el.dataset.v; A.playbackRate = S.speed; save(); closeSheet(); if (route() === "settings") render(); break;
    case "accent": S.accent = +el.dataset.i; save(); applyAccent(); buzz();
      if (!setupEl.classList.contains("hidden")) showSetup(); else render();
      if (player.classList.contains("open")) drawPlayer(); break;
    case "findartist": closeSheet(); closePlayer(); S.kind = "artists"; Search.q = (o || cur())?.artist?.split(",")[0] || ""; save(); tab = "search"; go("#/search"); setTimeout(() => { rememberQuery(); runSearch(); }, 30); break;
    case "homereload": mem.clear(); Home.shelves = null; loadHome(true); break;
    case "openquick": go("#/l/quick"); break;
    case "playmix": { const m = buildMix(); if (!m.length) { panelMixes(); break; } closeSheet(); start(m, 0); openPlayer(); break; }
    case "mixes": panelMixes(); break;
    case "remix": S.remix++; save(); panelMixes(); break;
    case "pool": S.pool = POOLS[+el.dataset.i][0]; save(); panelMixes(); if (route() === "home") render(); break;
    case "minutes": S.minutes = [15, 30, 45, 60][+el.dataset.i]; save(); panelMixes(); if (route() === "home") render(); break;
    case "kind": S.kind = KINDS[+el.dataset.i][0]; save(); Search.results = null; $$(".chips .chip", view).forEach((c, i) => c.classList.toggle("on", i === +el.dataset.i)); runSearch(); break;
    case "searchfor": case "genre": Search.q = el.dataset.q; if (act === "genre") S.kind = "playlists"; save(); rememberQuery(); render().then(runSearch); break;
    case "searchnow": runSearch(); break;
    case "clearq": Search.q = ""; Search.results = null; render(); setTimeout(() => $("#q")?.focus(), 50); break;
    case "libmode": S.libMode = +el.dataset.i; save(); render(); break;
    case "savelist": {
      if (signedIn() && o.kind === "playlist") {
        const was = el.dataset.on === "1";
        el.dataset.on = was ? "0" : "1"; el.innerHTML = ic(was ? "bookmarko" : "bookmark"); el.classList.toggle("acc", !was); buzz();
        api("account/like", 0, { playlistId: o.id, on: !was }).then(() => { snack(was ? "Removed from your library" : "Saved to your library"); sync(); }).catch((er) => snack(er.message));
        break;
      }
      const on = isSaved(o);
      S.saved = S.saved.filter((x) => !(x.kind === o.kind && x.id === o.id));
      if (!on) S.saved.unshift({ kind: o.kind, id: o.id, title: o.title, sub: o.sub, art: o.art });
      save(); buzz(); el.innerHTML = ic(on ? "bookmarko" : "bookmark"); el.classList.toggle("acc", !on);
      snack(on ? "Removed from your library" : "Saved to your library"); break;
    }
    case "reloaddetail": mem.clear(); render(); break;
    case "unlike": e.stopPropagation(); like(o); render(); break;
    case "unlikeclose": closeSheet(); like(o); if (route() === "l") render(); break;
    case "liketoggle": closeSheet(); like(o); if (route() === "l") render(); break;
    case "toplaylists": panelPlaylists(o); break;
    case "newlist": panelName("New private playlist", "", "create", o ? `data-tk="${el.dataset.k}"` : ""); break;
    case "create": {
      const name = $("#nm").value.trim(); if (!name) break;
      if (signedIn()) {
        closeSheet();
        api("account/create", 0, { title: name, videoIds: tk ? [tk.vid] : [] }).then(() => { snack(tk ? `Added to ${name}` : `Created ${name}`); sync(); }).catch((er) => snack(er.message));
        break;
      }
      const p = { id: Math.random().toString(36).slice(2, 9), name, tracks: tk ? [tk] : [] };
      S.playlists.unshift(p); save(); closeSheet(); snack(tk ? `Added to ${name}` : `Created ${name}`);
      if (route() === "library") render(); break;
    }
    case "rename": { const p = S.playlists.find((x) => x.id === el.dataset.id); if (p) panelName("Rename playlist", p.name, "rename2", `data-id="${p.id}"`); break; }
    case "rename2": { const p = S.playlists.find((x) => x.id === el.dataset.id); const n = $("#nm").value.trim(); if (p && n) { p.name = n; save(); } closeSheet(); render(); break; }
    case "addto": {
      const p = S.playlists.find((x) => x.id === el.dataset.id);
      if (p && tk) { if (p.tracks.some((x) => x.vid === tk.vid)) snack(`Already in ${p.name}`); else { p.tracks.push(tk); save(); snack(`Added to ${p.name}`); } }
      closeSheet(); break;
    }
    case "addsong": { const p = S.playlists.find((x) => x.id === el.dataset.id); if (p) addSongPanel(p); break; }
    case "addsong2": if (el.dataset.remote) { remoteEdit({ add: tk.vid }, "Added"); break; } { const p = S.playlists.find((x) => x.id === el.dataset.id); if (p && tk && !p.tracks.some((x) => x.vid === tk.vid)) { p.tracks.push(tk); save(); snack(`Added to ${p.name}`); buzz(); render(); } else if (p) snack(`Already in ${p.name}`); break; }
    case "moverow": { const p = S.playlists.find((x) => x.id === el.dataset.id); const i = +el.dataset.i, j = i + +el.dataset.d; if (p && p.tracks[j]) { [p.tracks[i], p.tracks[j]] = [p.tracks[j], p.tracks[i]]; save(); } closeSheet(); render(); break; }
    case "removerow": { const p = S.playlists.find((x) => x.id === el.dataset.id); if (p) { p.tracks.splice(+el.dataset.i, 1); save(); } closeSheet(); render(); break; }
    case "reorder": Reorder.on = !Reorder.on; render(); break;
    case "playnext": {
      closeSheet();
      if (!S.queue.length) { start([o]); break; }
      S.queue.push(o); const qi = S.queue.length - 1;
      if (S.shuffle) { S.shuffle = false; rebuildOrder(); }
      order.splice(order.indexOf(S.idx) + 1, 0, qi);
      order = order.filter((v, i, a) => a.indexOf(v) === i);
      snack("Playing next"); break;
    }
    case "addqueue": closeSheet(); if (!S.queue.length) { start([o]); break; } S.queue.push(o); order.push(S.queue.length - 1); snack("Added to queue"); break;
    case "share": closeSheet(); share(o); break;
    case "shareat": closeSheet(); share(o, +el.dataset.s); break;
    case "jump": S.idx = +el.dataset.qi; load(true); closeSheet(); break;
    case "qmove": { const p = +el.dataset.p, q = p + +el.dataset.d; if (order[q] !== undefined) { [order[p], order[q]] = [order[q], order[p]]; buzz(); drawQueue(); } break; }
    case "qremove": { const qi = +el.dataset.qi; order = order.filter((x) => x !== qi); drawQueue(); break; }
    case "tonow": scrollToNow(); break;
    case "lyricsize": S.lyricSize = Math.max(16, Math.min(40, S.lyricSize + +el.dataset.d)); save(); $$(".lyr", sheet).forEach((l) => (l.style.fontSize = `${S.lyricSize}px`)); break;
    case "lyrseek": A.currentTime = +el.dataset.s; break;
    case "clearrecent": S.recent = []; S.queries = []; save(); snack("History cleared"); render(); break;
    case "android": window.open(window.OVERRIDE_ANDROID, "_blank"); break;
    case "closesheet": closeSheet(); break;
    case "setupback": stage = Math.max(0, stage - 1); showSetup(); break;
    case "setupnext": if (stage < 2) { stage++; showSetup(); } else finishSetup(); break;
    case "signin": signIn(); break;
    case "linkclaim": linkClaim(); break;
    case "linksheet": clearInterval(pollT); linkSheet(); break;
    case "signout": openSheet(`${section("Sign out?")}<p class="soft" style="margin:0 21px 18px;font:400 16px Outfit,system-ui">Playback will stop and this device’s recent history will be cleared.</p><div class="sheet-btns"><button data-act="closesheet">Cancel</button><button data-act="signout2">Sign out</button></div>`); break;
    case "signout2": closeSheet(); signOut(); snack("Signed out"); break;
    case "sync": mem.clear(); sync(); break;
    case "openurl": window.open(el.dataset.url, "_blank"); break;
    case "copycode": try { await navigator.clipboard.writeText(el.dataset.v); snack("Code copied"); } catch { snack(el.dataset.v); } break;
    case "renameremote": panelName("Rename playlist", Page?.d?.title || "", "renameremote2"); break;
    case "renameremote2": { const n = $("#nm").value.trim(); closeSheet(); if (n) remoteEdit({ rename: n }, "Renamed"); break; }
    case "addsongremote": addSongPanel({ id: Page.id, name: Page.d.title, remote: true }); break;
    case "addremote": closeSheet(); api("account/edit", 0, { playlistId: el.dataset.id, add: tk.vid }).then(() => { snack("Added to playlist"); mem.clear(); }).catch((er) => snack(er.message)); break;
    case "removeremote": closeSheet(); remoteEdit({ remove: { entry: o.entry, videoId: o.vid } }, "Removed from playlist"); break;
    case "moveremote": {
      closeSheet();
      const tr = Page.d.tracks, i = o._row, d = +el.dataset.d;
      // "Move before X": up = before the previous song; down = before the song after next.
      const before = d < 0 ? tr[i - 1]?.entry : tr[i + 2]?.entry;
      remoteEdit({ move: { entry: o.entry, before: before || null } }, d < 0 ? "Moved up" : "Moved down");
      break;
    }
  }
});
function remoteEdit(change, done) {
  if (!Page) return;
  api("account/edit", 0, { playlistId: Page.id, ...change })
    .then(() => { snack(done); buzz(); mem.clear(); if (route() === "d") render(); })
    .catch((e) => snack(e.message));
}
function closeSheetIfQueue() { if (sheet.classList.contains("open")) closeSheet(); }
function openItem(o) {
  if (!o) return;
  buzz();
  if (isTrack(o)) { start([o]); return; }
  if (o.kind === "local") { go(`#/l/pl:${o.id}`); return; }
  if (!o.id) { snack("This isn't available"); return; }
  closeSheet();
  go(`#/d/${o.kind}/${encodeURIComponent(o.id)}`);
}

// Swipe from the left edge to go back, like an iPhone app.
(() => {
  let s = null;
  document.addEventListener("touchstart", (e) => {
    const t = e.touches[0];
    if (t.clientX > 22 || sheet.classList.contains("open") || player.classList.contains("open") || !setupEl.classList.contains("hidden")) return;
    if (["home", "search", "library"].includes(route())) return;
    s = { x: t.clientX, y: t.clientY, moved: false };
  }, { passive: true });
  document.addEventListener("touchmove", (e) => {
    if (!s) return;
    const t = e.touches[0], dx = t.clientX - s.x, dy = Math.abs(t.clientY - s.y);
    if (!s.moved && dy > dx) { s = null; return; }
    if (dx > 6) s.moved = true;
    if (!s.moved) return;
    s.dx = Math.max(0, dx);
    view.style.transition = "none"; view.style.transform = `translateX(${s.dx}px)`; view.style.boxShadow = "-20px 0 40px rgba(0,0,0,.45)";
  }, { passive: true });
  document.addEventListener("touchend", () => {
    if (!s) return;
    const { dx = 0, moved } = s; s = null;
    if (!moved) return;
    const back = dx > innerWidth * .33;
    view.style.transition = "transform .26s var(--ease)";
    view.style.transform = back ? `translateX(${innerWidth}px)` : "";
    setTimeout(() => { view.style.transition = ""; view.style.transform = ""; view.style.boxShadow = ""; if (back) { buzz(); history.back(); } }, 260);
  });
})();

// ═══════════════════════════════ Start ═══════════════════════════════
if (!location.hash) history.replaceState(null, "", "#/home");
if (S.queue.length && S.idx >= 0) {
  rebuildOrder(); drawMini(); setMeta(cur());
  // Bring back the last song (paused) at the first tap.
  const resume = () => { document.removeEventListener("pointerdown", resume, true); setTimeout(() => { if (silent()) load(false); }, 60); };
  document.addEventListener("pointerdown", resume, true);
}
drawTabs();
if (!S.intro) showSetup();
render();
if (S.intro) loadHome();
if (signedIn()) sync();
if ("serviceWorker" in navigator && location.protocol === "https:") navigator.serviceWorker.register("sw.js").catch(() => {});
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") drawAll(); });
