// Cliente de la API player_api.php de Xtream Codes (igual que XtreamApi.kt de la app Android).
import { getJson, NetError } from "./net.js";

/** Acepta "dominio:puerto", "http://dominio:puerto/login.php", etc. y deja solo esquema, host y puerto. */
export function normalizeServer(input) {
  let s = String(input || "").trim();
  if (!s) return null;
  if (!/^https?:\/\//i.test(s)) s = "http://" + s;
  try {
    const u = new URL(s);
    return `${u.protocol}//${u.host}`;
  } catch (e) {
    return null;
  }
}

/** Si es un enlace M3U (get.php?username=..&password=..) devuelve servidor, usuario y contraseña. */
export function parseM3uLink(input) {
  let s = String(input || "").trim();
  if (!/username=/i.test(s)) return null;
  if (!/^https?:\/\//i.test(s)) s = "http://" + s;
  try {
    const u = new URL(s);
    const user = u.searchParams.get("username"), pass = u.searchParams.get("password");
    if (!user || !pass) return null;
    return { server: `${u.protocol}//${u.host}`, user, pass };
  } catch (e) {
    return null;
  }
}

const str = (v) => (v == null ? "" : String(v).trim());
const num = (v) => {
  const n = Number(String(v ?? "").replace(",", "."));
  return Number.isFinite(n) ? n : 0;
};

function b64text(s) {
  const t = str(s);
  if (!t) return "";
  try {
    const bin = atob(t);
    return new TextDecoder().decode(Uint8Array.from(bin, (c) => c.charCodeAt(0)));
  } catch (e) {
    return t;
  }
}

const asArray = (v) => (Array.isArray(v) ? v : v && typeof v === "object" ? Object.values(v) : []);
const encPart = (s) => encodeURIComponent(s);

export class Xtream {
  constructor(profile) {
    this.base = normalizeServer(profile.server);
    if (!this.base) throw new NetError("La dirección del servidor no es válida");
    this.user = profile.user;
    this.pass = profile.pass;
  }

  api(action, params = {}) {
    const u = new URL(this.base + "/player_api.php");
    u.searchParams.set("username", this.user);
    u.searchParams.set("password", this.pass);
    if (action) u.searchParams.set("action", action);
    for (const [k, v] of Object.entries(params)) u.searchParams.set(k, v);
    return u.toString();
  }

  async call(action, params) {
    try {
      return await getJson(this.api(action, params));
    } catch (e) {
      if (e.status === 401 || e.status === 403) throw new NetError("Usuario o contraseña incorrectos", e.status);
      if (e.status === 404) {
        throw new NetError("Ese servidor no tiene la API de Xtream (error 404). Usa los datos de una LÍNEA (los del enlace M3U), no los del panel de revendedor.", 404);
      }
      throw e;
    }
  }

  async login() {
    const o = await this.call(null);
    const u = o && o.user_info;
    if (!u || num(u.auth) !== 1) throw new NetError("Usuario o contraseña incorrectos");
    const formats = asArray(u.allowed_output_formats).map(str);
    return {
      username: str(u.username) || this.user,
      status: str(u.status) || "Active",
      expDate: num(u.exp_date) > 0 ? num(u.exp_date) * 1000 : null,
      activeCons: num(u.active_cons),
      maxCons: num(u.max_connections),
      isTrial: str(u.is_trial) === "1",
      formats,
    };
  }

  async liveCategories() {
    return asArray(await this.call("get_live_categories")).map((c) => ({
      id: str(c.category_id),
      name: str(c.category_name) || "Sin nombre",
    }));
  }

  async liveStreams() {
    return asArray(await this.call("get_live_streams"))
      .map((s, i) => ({
        id: num(s.stream_id),
        num: num(s.num) || i + 1,
        name: str(s.name) || "Canal",
        logo: str(s.stream_icon),
        cat: str(s.category_id),
        epgId: str(s.epg_channel_id),
        archive: num(s.tv_archive) === 1,
      }))
      .filter((s) => s.id > 0);
  }

  /** Programa actual y siguiente. */
  async shortEpg(streamId, limit = 2) {
    const o = await this.call("get_short_epg", { stream_id: String(streamId), limit: String(limit) });
    return asArray(o && o.epg_listings).map((e) => ({
      title: b64text(e.title) || "Sin título",
      desc: b64text(e.description),
      start: num(e.start_timestamp) * 1000,
      end: num(e.stop_timestamp) * 1000,
    })).filter((e) => e.start > 0).sort((a, b) => a.start - b.start);
  }

  liveUrl(id, format = "m3u8") {
    return `${this.base}/live/${encPart(this.user)}/${encPart(this.pass)}/${id}.${format}`;
  }
}
