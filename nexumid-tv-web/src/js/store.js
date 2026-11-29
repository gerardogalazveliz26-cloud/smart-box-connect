// Datos guardados en el televisor (localStorage).

const P = "nx_";

function get(k, def) {
  try {
    const v = localStorage.getItem(P + k);
    return v == null ? def : JSON.parse(v);
  } catch (e) {
    return def;
  }
}

function set(k, v) {
  try {
    if (v === undefined || v === null) localStorage.removeItem(P + k);
    else localStorage.setItem(P + k, JSON.stringify(v));
  } catch (e) {
    // memoria llena: se ignora
  }
}

export const DEFAULT_UA = "Mozilla/5.0 (SMART-TV; Linux; Tizen) AppleWebKit/537.36 (KHTML, like Gecko) NexumIDIPTV/1.0";

export const Store = {
  get, set,

  // ---- listas (perfiles)
  get profiles() { return get("profiles", []); },
  set profiles(v) { set("profiles", v); },
  get currentIndex() { return get("current", 0); },
  set currentIndex(v) { set("current", v); },
  get current() {
    const p = this.profiles;
    if (!p.length) return null;
    return p[Math.min(Math.max(0, this.currentIndex), p.length - 1)];
  },
  addProfile(p) {
    const list = this.profiles.filter((x) => !(x.server === p.server && x.user === p.user));
    list.push(p);
    this.profiles = list;
    this.currentIndex = list.length - 1;
  },
  removeProfile(i) {
    const list = this.profiles;
    list.splice(i, 1);
    this.profiles = list;
    if (this.currentIndex >= list.length) this.currentIndex = Math.max(0, list.length - 1);
  },
  /** Reemplaza las listas que vienen del panel y conserva las que el cliente cargó a mano. */
  replaceRemote(remote) {
    const cur = this.current;
    const local = this.profiles.filter((p) => !p.remote);
    const list = remote.concat(local);
    this.profiles = list;
    let idx = cur ? list.findIndex((p) => p.server === cur.server && p.user === cur.user) : -1;
    if (idx < 0) idx = 0;
    this.currentIndex = idx;
  },

  // ---- equipo y activación
  get deviceCode() { return get("code", null); },
  set deviceCode(v) { set("code", v); },
  get activated() { return get("activated", false); },
  set activated(v) { set("activated", v); },
  get activationStamp() { return get("act_stamp", 0); },
  set activationStamp(v) { set("act_stamp", v); },
  get activationExpires() { return get("act_exp", 0); },
  set activationExpires(v) { set("act_exp", v); },
  get activationMessage() { return get("act_msg", ""); },
  set activationMessage(v) { set("act_msg", v); },

  // ---- ajustes
  get liveFormat() { return get("live_fmt", "ts"); },
  set liveFormat(v) { set("live_fmt", v); },
  get hideAdult() { return get("hide_adult", true); },
  set hideAdult(v) { set("hide_adult", v); },
  get pin() { return get("pin", "0000"); },
  set pin(v) { set("pin", v); },
  get userAgent() { return get("ua", "") || DEFAULT_UA; },
  set userAgent(v) { set("ua", v); },
  /** Escala de la posición del video para AVPlay: 0 = 1920x1080, 1 = 1280x720, 2 = 960x540 (modelos antiguos). */
  get rectMode() { return get("rect_mode", 0); },
  set rectMode(v) { set("rect_mode", v); },
  get livePreview() { return get("live_preview", true); },
  set livePreview(v) { set("live_preview", v); },
  get aspect() { return get("aspect", 0); },
  set aspect(v) { set("aspect", v); },
  get cfg() { return get("cfg", {}); },
  set cfg(v) { set("cfg", v); },

  // ---- datos por lista (favoritos, recientes, progreso)
  key() {
    const c = this.current;
    return c ? (c.server + "|" + c.user).replace(/[^a-zA-Z0-9]/g, "").slice(-40) : "none";
  },
  favs(type) { return get("fav_" + type + "_" + this.key(), []); },
  isFav(type, id) { return this.favs(type).indexOf(String(id)) >= 0; },
  toggleFav(type, id) {
    id = String(id);
    const f = this.favs(type);
    const i = f.indexOf(id);
    if (i >= 0) f.splice(i, 1); else f.unshift(id);
    set("fav_" + type + "_" + this.key(), f.slice(0, 500));
    return i < 0;
  },
  recents() { return get("recent_" + this.key(), []); },
  pushRecent(id) {
    id = String(id);
    const r = this.recents().filter((x) => x !== id);
    r.unshift(id);
    set("recent_" + this.key(), r.slice(0, 40));
  },
  get lastChannel() { return get("lastch_" + this.key(), null); },
  set lastChannel(v) { set("lastch_" + this.key(), v); },

  /** Progreso: { "vod:12": {pos,dur,t,name,image,ext,kind,seriesId,season,num} } */
  progress() { return get("prog_" + this.key(), {}); },
  saveProgress(id, data) {
    const all = this.progress();
    if (!data) delete all[id];
    else all[id] = data;
    // máximo 60 elementos
    const keys = Object.keys(all).sort((a, b) => all[b].t - all[a].t);
    keys.slice(60).forEach((k) => delete all[k]);
    set("prog_" + this.key(), all);
  },
  continueWatching() {
    const all = this.progress();
    return Object.keys(all).map((k) => Object.assign({ id: k }, all[k]))
      .filter((x) => x.pos > 30 && (!x.dur || x.pos < x.dur * 0.95))
      .sort((a, b) => b.t - a.t);
  },
};
