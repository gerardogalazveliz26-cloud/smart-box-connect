// Cliente de la API player_api.php de Xtream Codes.

function qs(o) {
  return Object.keys(o).filter((k) => o[k] != null).map((k) => encodeURIComponent(k) + "=" + encodeURIComponent(o[k])).join("&");
}

/** Acepta "dominio:puerto", "http://dominio:puerto/login.php", etc. y deja esquema, host y puerto. */
export function normalizeServer(input) {
  let s = String(input || "").trim();
  if (!s) return null;
  if (!/^https?:\/\//i.test(s)) s = "http://" + s;
  const m = /^(https?):\/\/([^/?#]+)/i.exec(s);
  if (!m || !/^[a-z0-9.\-[\]:]+$/i.test(m[2])) return null;
  return m[1].toLowerCase() + "://" + m[2];
}

/** Si es un enlace M3U (get.php?username=..&password=..) devuelve servidor, usuario y contraseña. */
export function parseM3uLink(input) {
  const s = String(input || "").trim();
  if (!/username=/i.test(s)) return null;
  const server = normalizeServer(s);
  const u = /[?&]username=([^&#]+)/i.exec(s), p = /[?&]password=([^&#]+)/i.exec(s);
  if (!server || !u || !p) return null;
  const dec = (x) => { try { return decodeURIComponent(x.replace(/\+/g, " ")); } catch (e) { return x; } };
  return { server, user: dec(u[1]), pass: dec(p[1]) };
}

function str(v) {
  if (v == null || typeof v === "object") return null;
  const s = String(v).trim();
  return s && s !== "null" ? s : null;
}
function num(v, def) { const n = parseFloat(String(v == null ? "" : v).replace(",", ".")); return isNaN(n) ? (def || 0) : n; }

function b64decode(s) {
  if (!s) return "";
  if (!/^[A-Za-z0-9+/=\s]+$/.test(s) || s.length % 4 !== 0) return s;
  try { return decodeURIComponent(escape(atob(s))).trim(); } catch (e) { return s; }
}

function duration(s) {
  if (!s) return 0;
  const p = String(s).split(":").map((x) => parseInt(x, 10));
  if (p.some(isNaN)) return 0;
  if (p.length === 3) return p[0] * 3600 + p[1] * 60 + p[2];
  if (p.length === 2) return p[0] * 60 + p[1];
  return 0;
}

function firstImage(v) {
  if (Array.isArray(v)) { for (let i = 0; i < v.length; i++) if (/^https?:/.test(v[i])) return v[i]; return null; }
  return typeof v === "string" && /^https?:/.test(v) ? v : null;
}

function toArray(j) {
  if (Array.isArray(j)) return j;
  if (j && typeof j === "object") return Object.keys(j).map((k) => j[k]).filter((x) => x && typeof x === "object");
  return [];
}

export class XtreamError extends Error {}

export class Xtream {
  constructor(server, user, pass) {
    this.base = normalizeServer(server);
    if (!this.base) throw new XtreamError("La dirección del servidor no es válida");
    this.user = user;
    this.pass = pass;
  }

  url(action, params) {
    const o = { username: this.user, password: this.pass };
    if (action) o.action = action;
    if (params) Object.keys(params).forEach((k) => { o[k] = params[k]; });
    return this.base + "/player_api.php?" + qs(o);
  }

  async call(action, params, timeout) {
    let r;
    const ctl = typeof AbortController !== "undefined" ? new AbortController() : null;
    const timer = ctl ? setTimeout(() => ctl.abort(), timeout || 45000) : 0;
    try {
      r = await fetch(this.url(action, params), { signal: ctl ? ctl.signal : undefined, cache: "no-store" });
    } catch (e) {
      throw new XtreamError("No se pudo conectar con el servidor. Revisa la dirección y tu internet.");
    } finally {
      clearTimeout(timer);
    }
    if (r.status === 401 || r.status === 403) throw new XtreamError("Usuario o contraseña incorrectos");
    if (r.status === 404) throw new XtreamError("Ese servidor no tiene la API de Xtream (error 404). Usa el DNS y los datos de una LÍNEA (los del enlace M3U).");
    if (!r.ok) throw new XtreamError("El servidor respondió con error " + r.status);
    const t = (await r.text()).trim();
    if (!t) return null;
    try { return JSON.parse(t); } catch (e) {
      if (!action) throw new XtreamError("El servidor no respondió como un panel Xtream Codes");
      return null;
    }
  }

  async login() {
    const o = await this.call(null, null, 20000);
    if (!o || typeof o !== "object") throw new XtreamError("El servidor no respondió como un panel Xtream Codes");
    const u = o.user_info;
    if (!u || num(u.auth) !== 1) throw new XtreamError("Usuario o contraseña incorrectos");
    const exp = num(u.exp_date);
    return {
      username: str(u.username) || this.user,
      status: str(u.status) || "Active",
      expDate: exp > 0 ? exp * 1000 : null,
      activeCons: num(u.active_cons),
      maxCons: num(u.max_connections),
      isTrial: str(u.is_trial) === "1",
    };
  }

  async categories(kind) {
    const a = { live: "get_live_categories", vod: "get_vod_categories", series: "get_series_categories" }[kind];
    return toArray(await this.call(a)).map((o) => {
      const id = str(o.category_id);
      return id ? { id, name: str(o.category_name) || "Sin nombre" } : null;
    }).filter(Boolean);
  }

  async live(categoryId) {
    return toArray(await this.call("get_live_streams", categoryId ? { category_id: categoryId } : null)).map((o) => {
      const id = num(o.stream_id, -1);
      if (id < 0) return null;
      return { id, num: num(o.num), name: str(o.name) || "Canal " + id, icon: str(o.stream_icon), cat: str(o.category_id), archive: num(o.tv_archive) === 1 };
    }).filter(Boolean);
  }

  async vod(categoryId) {
    return toArray(await this.call("get_vod_streams", categoryId ? { category_id: categoryId } : null)).map((o) => {
      const id = num(o.stream_id, -1);
      if (id < 0) return null;
      return { id, name: str(o.name) || "Película " + id, image: str(o.stream_icon), cat: str(o.category_id), rating: num(o.rating), added: num(o.added), ext: str(o.container_extension) || "mp4", kind: "vod" };
    }).filter(Boolean);
  }

  async series(categoryId) {
    return toArray(await this.call("get_series", categoryId ? { category_id: categoryId } : null)).map((o) => {
      const id = num(o.series_id, -1);
      if (id < 0) return null;
      return { id, name: str(o.name) || "Serie " + id, image: str(o.cover), cat: str(o.category_id), rating: num(o.rating), added: num(o.last_modified), kind: "series" };
    }).filter(Boolean);
  }

  async vodInfo(id) {
    const o = (await this.call("get_vod_info", { vod_id: id })) || {};
    const info = (o.info && typeof o.info === "object" && !Array.isArray(o.info)) ? o.info : {};
    const md = o.movie_data || {};
    return {
      id,
      name: str(md.name) || str(info.name) || "",
      cover: str(info.movie_image) || str(info.cover_big),
      backdrop: firstImage(info.backdrop_path),
      plot: str(info.plot) || str(info.description),
      cast: str(info.cast) || str(info.actors),
      director: str(info.director),
      genre: str(info.genre),
      year: (str(info.releasedate) || str(info.release_date) || str(info.year) || "").slice(0, 4),
      duration: num(info.duration_secs) || duration(str(info.duration)),
      rating: num(info.rating),
      ext: str(md.container_extension) || "mp4",
    };
  }

  async seriesInfo(id) {
    const o = (await this.call("get_series_info", { series_id: id })) || {};
    const info = (o.info && typeof o.info === "object" && !Array.isArray(o.info)) ? o.info : {};
    const eps = [];
    const add = (e, hint) => {
      if (!e || typeof e !== "object") return;
      const eid = str(e.id);
      if (!eid) return;
      const inf = e.info && typeof e.info === "object" ? e.info : {};
      const season = Math.floor(num(e.season)) || hint || 1;
      const n = Math.floor(num(e.episode_num));
      eps.push({
        id: eid, season, num: n, title: str(e.title) || "Episodio " + n, ext: str(e.container_extension) || "mp4",
        plot: str(inf.plot), image: str(inf.movie_image), duration: num(inf.duration_secs) || duration(str(inf.duration)),
      });
    };
    const e = o.episodes;
    if (Array.isArray(e)) e.forEach((x) => { if (Array.isArray(x)) x.forEach((y) => add(y, 0)); else add(x, 0); });
    else if (e && typeof e === "object") Object.keys(e).forEach((k) => { if (Array.isArray(e[k])) e[k].forEach((y) => add(y, parseInt(k, 10) || 0)); });
    eps.sort((a, b) => a.season - b.season || a.num - b.num);
    return {
      id,
      name: str(info.name) || "",
      cover: str(info.cover),
      backdrop: firstImage(info.backdrop_path),
      plot: str(info.plot),
      cast: str(info.cast),
      director: str(info.director),
      genre: str(info.genre),
      year: (str(info.releaseDate) || str(info.release_date) || str(info.year) || "").slice(0, 4),
      rating: num(info.rating),
      episodes: eps,
    };
  }

  async shortEpg(streamId, limit) {
    const o = await this.call("get_short_epg", { stream_id: streamId, limit: limit || 4 }, 15000);
    const arr = (o && o.epg_listings) || [];
    return arr.map((x) => {
      const s = num(x.start_timestamp), e = num(x.stop_timestamp);
      if (s <= 0 || e <= s) return null;
      return { title: b64decode(str(x.title)), desc: b64decode(str(x.description)), start: s * 1000, end: e * 1000 };
    }).filter(Boolean).sort((a, b) => a.start - b.start);
  }

  enc(s) { return encodeURIComponent(s); }
  liveUrl(id, fmt) { return this.base + "/live/" + this.enc(this.user) + "/" + this.enc(this.pass) + "/" + id + "." + (fmt || "ts"); }
  vodUrl(id, ext) { return this.base + "/movie/" + this.enc(this.user) + "/" + this.enc(this.pass) + "/" + id + "." + (ext || "mp4"); }
  episodeUrl(id, ext) { return this.base + "/series/" + this.enc(this.user) + "/" + this.enc(this.pass) + "/" + id + "." + (ext || "mp4"); }
}

const ADULT = /(xxx|adult|adulto|\+18|18\+|porn|erotic|er[oó]tico)/i;
export function isAdult(name) { return ADULT.test(name || ""); }
