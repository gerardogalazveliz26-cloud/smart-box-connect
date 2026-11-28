// Reproductor: AVPlay en televisores Samsung (TS, HLS, MKV...) y <video> en un navegador (pruebas).

import { Store } from "./store.js";

const W = 1920, H = 1080;

function avplay() {
  try { return window.webapis && window.webapis.avplay ? window.webapis.avplay : null; } catch (e) { return null; }
}

const ASPECTS = [
  { id: "PLAYER_DISPLAY_MODE_LETTER_BOX", css: "contain", name: "Original" },
  { id: "PLAYER_DISPLAY_MODE_FULL_SCREEN", css: "fill", name: "Pantalla completa" },
  { id: "PLAYER_DISPLAY_MODE_AUTO_ASPECT_RATIO", css: "cover", name: "Ajustar" },
];

class Player {
  constructor() {
    this.av = avplay();
    this.url = null;
    this.opts = {};
    this.rect = { x: 0, y: 0, w: W, h: H };
    this.state = "idle"; // idle | loading | playing | paused | error | ended
    this.token = 0;
    this.retries = 0;
    this.timer = 0;
    if (!this.av) {
      this.video = document.createElement("video");
      this.video.id = "html5video";
      this.video.setAttribute("playsinline", "");
      document.body.insertBefore(this.video, document.body.firstChild);
      const v = this.video;
      v.addEventListener("playing", () => this._state("playing"));
      v.addEventListener("pause", () => { if (this.state === "playing") this._state("paused"); });
      v.addEventListener("waiting", () => this._state("loading"));
      v.addEventListener("ended", () => this._ended());
      v.addEventListener("error", () => this._error("No se pudo reproducir"));
      v.addEventListener("timeupdate", () => this._tick(v.currentTime * 1000));
    } else {
      const o = document.createElement("object");
      o.id = "avplayer";
      o.setAttribute("type", "application/avplayer");
      document.body.insertBefore(o, document.body.firstChild);
      document.addEventListener("visibilitychange", () => {
        try {
          if (document.hidden) { if (this.url) this.av.suspend(); } else if (this.url) this.av.restore();
        } catch (e) { /* nada */ }
      });
    }
    this.applyAspect();
  }

  /** Abre una dirección. opts: { live, startAt(ms), onState, onTime, onEnd, onError, onSubtitle } */
  open(url, opts) {
    this.stop();
    this.url = url;
    this.opts = opts || {};
    this.retries = 0;
    this._start();
  }

  _start() {
    const token = ++this.token;
    this._state("loading");
    this.lastT = -1;
    this.lastMove = Date.now();
    this.progress = 0; // cuántas veces avanzó el tiempo (para saber si el vigilante puede confiar en él)
    this._watch();
    const url = this.url;
    if (!this.av) {
      const v = this.video;
      v.src = url;
      if (this.opts.startAt) {
        const s = this.opts.startAt / 1000;
        const f = () => { v.removeEventListener("loadedmetadata", f); try { v.currentTime = s; } catch (e) { /* nada */ } };
        v.addEventListener("loadedmetadata", f);
      }
      const p = v.play();
      if (p && p.catch) p.catch(() => { /* lo informa el evento error */ });
      return;
    }
    const av = this.av;
    try {
      av.open(url);
      av.setListener({
        onbufferingstart: () => { if (token === this.token) this._state("loading"); },
        onbufferingcomplete: () => {
          if (token !== this.token) return;
          this._applyRect();
          if (this.state === "loading") this._state("playing");
        },
        oncurrentplaytime: (t) => { if (token === this.token) this._tick(t); },
        onstreamcompleted: () => { if (token === this.token) this._ended(); },
        onerror: (e) => { if (token === this.token) this._error(String(e)); },
        onevent: () => {},
        onsubtitlechange: (dur, text) => { if (token === this.token && this.opts.onSubtitle) this.opts.onSubtitle(text, dur); },
      });
      try { av.setStreamingProperty("USER_AGENT", Store.userAgent); } catch (e) { /* no soportado */ }
      if (this.opts.live) {
        try { av.setTimeoutForBuffering(15); } catch (e) { /* nada */ }
        // un poco más de colchón en TV en vivo: menos congelamientos cuando el servidor se atrasa
        try { av.setBufferingParam("PLAYER_BUFFER_FOR_PLAY", "PLAYER_BUFFER_SIZE_IN_SECOND", 5); } catch (e) { /* nada */ }
        try { av.setBufferingParam("PLAYER_BUFFER_FOR_RESUME", "PLAYER_BUFFER_SIZE_IN_SECOND", 10); } catch (e) { /* nada */ }
      }
      this._applyRect();
      av.prepareAsync(() => {
        if (token !== this.token) return;
        // algunos modelos ignoran la posición si se fija antes de preparar: se vuelve a aplicar aquí
        this._applyRect();
        const go = () => {
          if (token !== this.token) return;
          try {
            av.play();
            this._state("playing");
            this._applyRect();
            setTimeout(() => { if (token === this.token) this._applyRect(); }, 800);
          } catch (e) { this._error(e.message || "play"); }
        };
        if (this.opts.startAt && !this.opts.live) {
          try { av.seekTo(this.opts.startAt, go, go); return; } catch (e) { /* sin salto */ }
        }
        go();
      }, (e) => { if (token === this.token) this._error(String(e && e.name || e)); });
    } catch (e) {
      this._error(e && e.message || "No se pudo abrir");
    }
  }

  _tick(t) {
    if (t !== this.lastT) {
      if (this.lastT >= 0 && t > this.lastT) this.progress++;
      this.lastT = t;
      this.lastMove = Date.now();
    }
    if (this.opts.onTime) this.opts.onTime(t);
  }

  /** Vigilante: si el video se congela o no termina de cargar, se reconecta solo. */
  _watch() {
    clearInterval(this.watchdog);
    this.loadSince = Date.now();
    this.watchdog = setInterval(() => {
      if (!this.url || document.hidden) { this.lastMove = Date.now(); return; }
      const now = Date.now();
      if (this.state === "playing" && this.progress >= 2 && now - this.lastMove > 10000) this._stall();
      else if (this.state === "loading" && now - this.loadSince > 25000) this._stall();
    }, 2000);
  }

  _stall() {
    if (this.opts.live) { this._error("congelado"); return; }
    // película o episodio: se vuelve a abrir donde iba
    if (this.lastT > 0) this.opts.startAt = this.lastT;
    this._error("congelado");
  }

  _state(s) {
    if (s === "playing") this.retries = 0;
    if (s === "loading" && this.state !== "loading") this.loadSince = Date.now();
    this.state = s;
    if (this.opts.onState) this.opts.onState(s);
  }

  _ended() {
    if (this.opts.live) { this._error("fin de la transmisión"); return; }
    this._state("ended");
    if (this.opts.onEnd) this.opts.onEnd();
  }

  _error(msg) {
    // TV en vivo (y películas congeladas): reconexión automática
    if (this.url && ((this.opts.live && this.retries < 6) || (msg === "congelado" && this.retries < 3))) {
      this.retries++;
      this._state("loading");
      clearTimeout(this.timer);
      const url = this.url;
      this.timer = setTimeout(() => {
        if (this.url !== url) return;
        this._close();
        this._start();
      }, msg === "congelado" ? 300 : 1500 * this.retries);
      return;
    }
    this._state("error");
    if (this.opts.onError) this.opts.onError(msg);
  }

  _close() {
    if (this.av) {
      try { this.av.stop(); } catch (e) { /* nada */ }
      try { this.av.close(); } catch (e) { /* nada */ }
    } else {
      try { this.video.pause(); this.video.removeAttribute("src"); this.video.load(); } catch (e) { /* nada */ }
    }
  }

  stop() {
    this.token++;
    clearTimeout(this.timer);
    clearInterval(this.watchdog);
    if (this.url) this._close();
    this.url = null;
    this.state = "idle";
    this.opts = {};
  }

  /** Posición del video en coordenadas de la pantalla de diseño (1920x1080). */
  setRect(x, y, w, h) {
    this.rect = { x, y, w, h };
    this._applyRect();
  }

  fullscreen() { this.setRect(0, 0, W, H); }

  _applyRect() {
    const r = this.rect;
    if (this.av) {
      // AVPlay siempre usa coordenadas de 1920x1080, sea cual sea la resolución de la app
      // (en televisores HD la app corre a 1280x720 y no hay que convertir).
      try {
        this.av.setDisplayRect(Math.round(r.x), Math.round(r.y), Math.round(r.w), Math.round(r.h));
        this.av.setDisplayMethod(ASPECTS[Store.aspect % ASPECTS.length].id);
      } catch (e) { /* aún no abierto */ }
    } else {
      const sx = (window.innerWidth || W) / W, sy = (window.innerHeight || H) / H;
      const s = this.video.style;
      s.left = r.x * sx + "px"; s.top = r.y * sy + "px"; s.width = r.w * sx + "px"; s.height = r.h * sy + "px";
    }
  }

  toggle() {
    if (this.state === "playing") this.pause(); else if (this.state === "paused") this.resume();
  }

  pause() {
    try { if (this.av) this.av.pause(); else this.video.pause(); this._state("paused"); } catch (e) { /* nada */ }
  }

  resume() {
    try { if (this.av) this.av.play(); else this.video.play(); this._state("playing"); } catch (e) { /* nada */ }
  }

  time() {
    try { return this.av ? this.av.getCurrentTime() : this.video.currentTime * 1000; } catch (e) { return 0; }
  }

  duration() {
    try {
      const d = this.av ? this.av.getDuration() : this.video.duration * 1000;
      return isFinite(d) && d > 0 ? d : 0;
    } catch (e) { return 0; }
  }

  seek(ms) {
    const d = this.duration();
    ms = Math.max(0, d ? Math.min(ms, d - 3000) : ms);
    try {
      if (this.av) this.av.seekTo(Math.round(ms), () => {}, () => {});
      else this.video.currentTime = ms / 1000;
    } catch (e) { /* nada */ }
  }

  /** Pistas de audio y subtítulos: [{ type: "AUDIO"|"TEXT", index, label }] */
  tracks() {
    const out = [];
    if (this.av) {
      try {
        const all = this.av.getTotalTrackInfo() || [];
        for (let i = 0; i < all.length; i++) {
          const t = all[i];
          if (t.type !== "AUDIO" && t.type !== "TEXT") continue;
          let label = "";
          try {
            const ex = JSON.parse(t.extra_info || "{}");
            label = ex.language || ex.track_lang || ex.lang || "";
          } catch (e) { /* nada */ }
          out.push({ type: t.type, index: t.index, label: langName(label) || (t.type === "AUDIO" ? "Audio " : "Subtítulo ") + (out.filter((x) => x.type === t.type).length + 1) });
        }
      } catch (e) { /* nada */ }
    } else {
      const at = this.video.audioTracks;
      if (at) for (let i = 0; i < at.length; i++) out.push({ type: "AUDIO", index: i, label: langName(at[i].language) || at[i].label || "Audio " + (i + 1) });
      const tt = this.video.textTracks;
      if (tt) for (let i = 0; i < tt.length; i++) out.push({ type: "TEXT", index: i, label: langName(tt[i].language) || tt[i].label || "Subtítulo " + (i + 1) });
    }
    return out;
  }

  selectTrack(type, index) {
    if (this.av) {
      try {
        if (type === "TEXT" && index < 0) { this.av.setSilentSubtitle(true); return; }
        this.av.setSelectTrack(type, index);
        if (type === "TEXT") this.av.setSilentSubtitle(false);
      } catch (e) { /* nada */ }
    } else if (type === "AUDIO" && this.video.audioTracks) {
      for (let i = 0; i < this.video.audioTracks.length; i++) this.video.audioTracks[i].enabled = i === index;
    } else if (type === "TEXT" && this.video.textTracks) {
      for (let i = 0; i < this.video.textTracks.length; i++) this.video.textTracks[i].mode = i === index ? "showing" : "disabled";
    }
  }

  cycleAspect() {
    Store.aspect = (Store.aspect + 1) % ASPECTS.length;
    this.applyAspect();
    return ASPECTS[Store.aspect].name;
  }

  applyAspect() {
    const a = ASPECTS[Store.aspect % ASPECTS.length];
    if (this.av) { try { this.av.setDisplayMethod(a.id); } catch (e) { /* nada */ } } else this.video.style.objectFit = a.css;
  }
}

const LANGS = { spa: "Español", es: "Español", eng: "Inglés", en: "Inglés", por: "Portugués", pt: "Portugués", fre: "Francés", fra: "Francés", fr: "Francés", ita: "Italiano", it: "Italiano", ger: "Alemán", deu: "Alemán", de: "Alemán", jpn: "Japonés", ja: "Japonés", kor: "Coreano", ko: "Coreano", lat: "Latino", und: "" };
function langName(code) {
  if (!code) return "";
  const k = String(code).toLowerCase();
  return LANGS[k] != null ? LANGS[k] : String(code).toUpperCase();
}

let instance = null;
export function player() {
  if (!instance) instance = new Player();
  return instance;
}
