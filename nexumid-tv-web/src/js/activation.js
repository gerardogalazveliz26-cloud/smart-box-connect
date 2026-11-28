// Activación remota con el mismo panel de la app Android (activaciones/<id>.json cifrado).

import { Store } from "./store.js";
import { sha256, sha256Hex, utf8, decryptActivation } from "./crypto.js";
import { deviceId } from "./platform.js";
import { normalizeServer, parseM3uLink } from "./xtream.js";

const OWNER = "gerardogalazveliz26-cloud";
const REPO = "smart-box-connect";
const BRANCH = "main";
const ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
const CODE_LEN = 10;

// Para pruebas: ?act=http://localhost:9000 lee las activaciones de otro lugar.
const override = (/[?&]act=([^&]+)/.exec(location.search) || [])[1];
const ACT_BASE = override ? decodeURIComponent(override) : null;

let serverOffset = 0;
export function now() { return Date.now() + serverOffset; }
export function isExpired(expires) { return expires > 0 && now() > expires; }

function syncClock(r) {
  try {
    const d = r.headers.get("Date");
    if (d) { const t = Date.parse(d); if (!isNaN(t)) serverOffset = t - Date.now(); }
  } catch (e) { /* sin cabecera */ }
}

function generate() {
  const id = deviceId();
  let h;
  if (id) h = sha256(utf8("nexumid-equipo:" + id));
  else {
    h = new Uint8Array(CODE_LEN);
    if (window.crypto && window.crypto.getRandomValues) window.crypto.getRandomValues(h);
    else for (let i = 0; i < CODE_LEN; i++) h[i] = Math.floor(Math.random() * 256);
  }
  let c = "";
  for (let i = 0; i < CODE_LEN; i++) c += ALPHABET[h[i] % ALPHABET.length];
  return c;
}

export function code() {
  let c = Store.deviceCode;
  if (!c || c.length !== CODE_LEN) { c = generate(); Store.deviceCode = c; }
  return c;
}

export function display(c) {
  c = c || code();
  return "NX-" + c.slice(0, 5) + "-" + c.slice(5);
}

let fileIdCache = null;
async function fileId() {
  const c = code();
  if (!fileIdCache || fileIdCache.c !== c) fileIdCache = { c, id: (await sha256Hex("nexumid-activacion:" + c)).slice(0, 32) };
  return fileIdCache.id;
}

let lastBody = null, lastPayload = null;

/** Resultado: { status: "found", payload } | { status: "notfound" } | { status: "error", reason } */
export async function fetchActivation() {
  const path = "activaciones/" + (await fileId()) + ".json";
  let text = null;
  if (ACT_BASE) {
    try {
      const r = await fetch(ACT_BASE + "/" + path + "?t=" + Date.now(), { cache: "no-store" });
      syncClock(r);
      if (r.status === 404) return { status: "notfound" };
      if (!r.ok) return { status: "error", reason: "HTTP " + r.status };
      text = await r.text();
    } catch (e) {
      return { status: "error", reason: "sin conexión" };
    }
  } else {
    try {
      const r = await fetch("https://api.github.com/repos/" + OWNER + "/" + REPO + "/contents/" + path + "?ref=" + BRANCH, {
        headers: { Accept: "application/vnd.github.raw+json" },
        cache: "no-store",
      });
      syncClock(r);
      if (r.status === 404) return { status: "notfound" };
      if (r.ok) text = await r.text();
    } catch (e) { /* se prueba el CDN */ }
    if (text == null) {
      try {
        const r = await fetch("https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/" + BRANCH + "/" + path + "?t=" + Date.now(), { cache: "no-store" });
        syncClock(r);
        if (r.status === 404) return { status: "notfound" };
        if (!r.ok) return { status: "error", reason: "HTTP " + r.status };
        text = await r.text();
      } catch (e) {
        return { status: "error", reason: "sin conexión" };
      }
    }
  }
  if (!text || !text.trim()) return { status: "error", reason: "respuesta vacía" };
  if (text === lastBody && lastPayload) return { status: "found", payload: lastPayload };
  try {
    const plain = await decryptActivation(JSON.parse(text), code());
    const lists = (plain.lists || []).map((l) => ({
      name: String(l.name || ""), server: String(l.server || ""), user: String(l.user || ""), pass: String(l.pass || ""),
    }));
    const payload = { lists, updated: Number(plain.updated) || 0, message: plain.message ? String(plain.message) : "", expires: Number(plain.expires) || 0 };
    lastBody = text;
    lastPayload = payload;
    return { status: "found", payload };
  } catch (e) {
    return { status: "error", reason: "no se pudo leer la activación" };
  }
}

/** Guarda las listas recibidas. Devuelve true si hay al menos una lista válida. */
export function applyActivation(p) {
  const profiles = [];
  p.lists.forEach((l) => {
    let server = l.server, user = l.user, pass = l.pass;
    if (!user) { const m = parseM3uLink(server); if (m) { server = m.server; user = m.user; pass = m.pass; } }
    const base = normalizeServer(server);
    if (!base || !user || !pass) return;
    profiles.push({ name: l.name || user, server: base, user, pass, remote: true });
  });
  if (!profiles.length) return false;
  Store.replaceRemote(profiles);
  Store.activated = true;
  Store.activationStamp = p.updated;
  Store.activationExpires = p.expires;
  Store.activationMessage = p.message || "";
  return true;
}

/** El proveedor dio de baja el equipo: se quitan las listas del panel. */
export function revoke() {
  Store.replaceRemote([]);
  Store.activated = false;
  Store.activationStamp = 0;
}
