// Listas del panel: mismo formato y misma clave que la app Android (PanelRemoto.kt).
import { CLAVE_OFUSCADA } from "./clave.js";

const BASE = new URL("../updates/", location.href).href; // GitHub Pages sirve el repo completo
const enc = new TextEncoder();
const dec = new TextDecoder();

function clave() {
  const k = enc.encode("SBC-TV-2026");
  const d = Uint8Array.from(atob(CLAVE_OFUSCADA), (c) => c.charCodeAt(0));
  return dec.decode(d.map((b, i) => b ^ k[i % k.length]));
}

const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

async function descifrar(file) {
  const base = await crypto.subtle.importKey("raw", enc.encode(clave()), "PBKDF2", false, ["deriveKey"]);
  const key = await crypto.subtle.deriveKey(
    { name: "PBKDF2", salt: unb64(file.salt), iterations: file.iter || 60000, hash: "SHA-256" },
    base, { name: "AES-GCM", length: 256 }, false, ["decrypt"]);
  const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(file.iv) }, key, unb64(file.data));
  return JSON.parse(dec.decode(pt));
}

async function json(url) {
  const r = await fetch(url + (url.includes("?") ? "&" : "?") + "t=" + Math.floor(Date.now() / 60000), { cache: "no-store" });
  if (!r.ok) throw new Error("HTTP " + r.status);
  return r.json();
}

function guardar(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch {} }
function leer(k) { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } }

/** Listas activas del panel [{nombre,url}]. Sin internet usa la última copia. */
export async function listasDelPanel() {
  let file;
  try { file = await json(BASE + "sbc-tv-listas.json"); guardar("sbc_panel", file); }
  catch { file = leer("sbc_panel"); if (!file) throw new Error("Sin conexión con el panel"); }
  const p = await descifrar(file);
  return (p.listas || []).filter((l) => l && l.activa !== false && l.url).map((l) => ({ nombre: l.nombre || "Lista", url: String(l.url).trim() }));
}

/** Canales excluidos (mismo sbc-tv-config.json que la app). */
export async function configuracion() {
  try { const c = await json(BASE + "sbc-tv-config.json"); guardar("sbc_cfg", c); return c; }
  catch { return leer("sbc_cfg") || {}; }
}

/** Lista subida al panel como archivo («archivo:<id>»): devuelve el texto M3U. */
export async function archivo(id) {
  const limpio = id.replace(/[^A-Za-z0-9]/g, "");
  const k = "sbc_arch_" + limpio;
  let file;
  try { file = await json(BASE + "sbc-tv-archivos/" + limpio + ".json"); guardar(k, file); }
  catch { file = leer(k); if (!file) throw new Error("Sin conexión"); }
  return (await descifrar(file)).m3u || "";
}
