import * as store from "./store.js";

export const config = {
  proxy: "",
  whatsapp: "",
  trialMessage: "Hola, quiero solicitar una prueba de NexumID IPTV",
};

/** Lee config.json (proxy) y updates/nexumid-config.json (WhatsApp), los mismos datos que usa la app Android. */
export async function loadConfig() {
  const read = async (url) => {
    try {
      const r = await fetch(url + "?t=" + Date.now(), { cache: "no-store" });
      return r.ok ? await r.json() : {};
    } catch (e) {
      return {};
    }
  };
  const [local, shared] = await Promise.all([read("config.json"), read("../updates/nexumid-config.json")]);
  if (local.proxy) config.proxy = String(local.proxy);
  const wa = shared.whatsapp || local.whatsapp;
  if (wa) config.whatsapp = String(wa).replace(/\D/g, "");
  if (shared.trialMessage) config.trialMessage = shared.trialMessage;
  const own = store.get("proxyOverride");
  if (own) config.proxy = own;
  config.proxy = config.proxy.replace(/\/+$/, "");
}

export const hasProxy = () => !!config.proxy;

export function proxied(url) {
  return config.proxy ? `${config.proxy}/p?u=${encodeURIComponent(url)}` : url;
}

// ---------------- hora confiable (para el vencimiento)

let offset = store.get("timeOffset", 0);

export const now = () => Date.now() + offset;

function syncFrom(r) {
  const t = Number(r.headers.get("X-Server-Time"));
  if (t > 0) {
    offset = t - Date.now();
    store.set("timeOffset", offset);
  }
}

export async function syncClock() {
  if (!config.proxy) return;
  try {
    const r = await fetch(`${config.proxy}/time`, { cache: "no-store" });
    syncFrom(r);
  } catch (e) { /* sin conexión: se usa la última diferencia conocida */ }
}

export class NetError extends Error {
  constructor(msg, status = 0) { super(msg); this.status = status; }
}

/** GET a través del proxy (si está configurado), con límite de tiempo. */
export async function getJson(url, { timeout = 25000 } = {}) {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeout);
  let r;
  try {
    r = await fetch(proxied(url), { signal: ctrl.signal, cache: "no-store" });
  } catch (e) {
    if (e.name === "AbortError") throw new NetError("El servidor tardó demasiado en responder");
    if (!config.proxy) throw new NetError("El navegador bloqueó la conexión con el servidor. Falta configurar el proxy (ver README).");
    throw new NetError("Sin conexión con el proxy o con el servidor");
  } finally {
    clearTimeout(timer);
  }
  syncFrom(r);
  const body = await r.text();
  if (!r.ok) {
    const e = new NetError(body && body.length < 200 ? body : `El servidor respondió con error ${r.status}`, r.status);
    throw e;
  }
  try {
    return JSON.parse(body);
  } catch (e) {
    throw new NetError("El servidor no respondió como un panel Xtream Codes");
  }
}
