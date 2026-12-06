// Activación remota, compatible con el panel (panel/index.html) y con la app Android:
// activaciones/<sha256("nexumid-activacion:" + código)[0..32]>.json cifrado con AES-256-GCM,
// clave PBKDF2-SHA256 derivada del código de 10 caracteres.
import * as store from "./store.js";
import { normalizeServer, parseM3uLink } from "./xtream.js";

const OWNER = "gerardogalazveliz26-cloud";
const REPO = "smart-box-connect";
const BRANCH = "main";
const ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
const CODE_LEN = 10;
const enc = new TextEncoder();
const dec = new TextDecoder();

export function normalizeCode(s) {
  let c = String(s || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
  if (c.length === 12 && c.startsWith("NX")) c = c.slice(2);
  if (c.length !== CODE_LEN || [...c].some((ch) => !ALPHABET.includes(ch))) return null;
  return c;
}

function generate() {
  const bytes = crypto.getRandomValues(new Uint8Array(CODE_LEN));
  return [...bytes].map((b) => ALPHABET[b % ALPHABET.length]).join("");
}

/** Código de este navegador (se genera una sola vez). */
export function code() {
  let c = normalizeCode(store.get("deviceCode"));
  if (!c) {
    c = generate();
    store.set("deviceCode", c);
  }
  return c;
}

/** Usa un código que el cliente ya tenía (por ejemplo, si borró los datos o instaló la app de nuevo). */
export function setCode(input) {
  const c = normalizeCode(input);
  if (!c) return false;
  store.set("deviceCode", c);
  return true;
}

export const display = (c = code()) => `NX-${c.slice(0, 5)}-${c.slice(5)}`;

export async function fileId(c = code()) {
  const h = new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode("nexumid-activacion:" + c)));
  return [...h].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 32);
}

const unb64 = (s) => Uint8Array.from(atob(String(s).replace(/\s/g, "")), (ch) => ch.charCodeAt(0));

export async function decrypt(file, c) {
  const base = await crypto.subtle.importKey("raw", enc.encode(c), "PBKDF2", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "PBKDF2", salt: unb64(file.salt), iterations: file.iter || 60000, hash: "SHA-256" },
    base, { name: "AES-GCM", length: 256 }, false, ["decrypt"],
  );
  const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(file.iv) }, key, unb64(file.data));
  const o = JSON.parse(dec.decode(pt));
  return {
    lists: Array.isArray(o.lists) ? o.lists : [],
    updated: Number(o.updated) || 0,
    message: (o.message || "").trim() || null,
    expires: Number(o.expires) || 0,
  };
}

/**
 * Busca la activación. Primero la API de GitHub (al instante); si se agota su límite
 * (60 consultas por hora por IP), el CDN raw.githubusercontent.com.
 * Devuelve { status: "found", payload } | { status: "none" } | { status: "error", reason }.
 */
export async function fetchActivation() {
  const c = code();
  const path = `activaciones/${await fileId(c)}.json`;
  const api = `https://api.github.com/repos/${OWNER}/${REPO}/contents/${path}?ref=${BRANCH}`;
  const raw = `https://raw.githubusercontent.com/${OWNER}/${REPO}/${BRANCH}/${path}?t=${Date.now()}`;
  let text = null;
  try {
    const r = await fetch(api, { headers: { Accept: "application/vnd.github.raw+json" }, cache: "no-store" });
    if (r.status === 404) return { status: "none" };
    if (r.ok) text = await r.text();
  } catch (e) { /* se prueba el CDN */ }
  if (text == null) {
    try {
      const r = await fetch(raw, { cache: "no-store" });
      if (r.status === 404) return { status: "none" };
      if (!r.ok) return { status: "error", reason: `HTTP ${r.status}` };
      text = await r.text();
    } catch (e) {
      return { status: "error", reason: "sin conexión" };
    }
  }
  try {
    return { status: "found", payload: await decrypt(JSON.parse(text), c) };
  } catch (e) {
    return { status: "error", reason: "no se pudo leer la activación" };
  }
}

/** Convierte las listas del panel en perfiles y las guarda. Devuelve cuántas quedaron. */
export function apply(payload) {
  const profiles = [];
  for (const l of payload.lists) {
    let server = l.server || "", user = l.user || "", pass = l.pass || "";
    if (!user) {
      const m = parseM3uLink(server);
      if (m) ({ server, user, pass } = m);
    }
    const base = normalizeServer(server);
    if (!base || !user || !pass) continue;
    profiles.push({ name: (l.name || "").trim() || user, server: base, user, pass });
  }
  if (!profiles.length) return 0;
  store.replaceRemoteProfiles(profiles);
  store.set("activation", { updated: payload.updated, expires: payload.expires, message: payload.message });
  return profiles.length;
}

/** El proveedor dio de baja el equipo: se quitan las listas del panel. */
export function revoke() {
  store.replaceRemoteProfiles([]);
  store.set("activation", null);
}
