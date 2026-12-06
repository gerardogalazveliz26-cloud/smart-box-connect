// Reproductor: HLS nativo en Safari/iPhone, hls.js en el resto y mpegts.js como respaldo
// cuando el servidor no entrega .m3u8. Reconecta solo si el canal se corta.
import { config, proxied } from "./net.js";

const HLS_JS = "lib/hls.min.js"; // hls.js 1.5.20, misma copia que usa sbc-tv
const MPEGTS_JS = "https://cdn.jsdelivr.net/npm/mpegts.js@1/dist/mpegts.js";

const loaded = {};
function loadScript(src) {
  if (!loaded[src]) {
    loaded[src] = new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = src;
      s.onload = resolve;
      s.onerror = () => { delete loaded[src]; reject(new Error("No se pudo cargar el reproductor")); };
      document.head.appendChild(s);
    });
  }
  return loaded[src];
}

export const nativeHls = () => !!document.createElement("video").canPlayType("application/vnd.apple.mpegurl");

export class Player {
  /**
   * @param {HTMLVideoElement} video
   * @param {{onState?: (state: string, detail?: string) => void}} opts
   */
  constructor(video, opts = {}) {
    this.video = video;
    this.onState = opts.onState || (() => {});
    this.hls = null;
    this.ts = null;
    this.retries = 0;
    this.source = null;
    this.stallTimer = null;

    video.addEventListener("playing", () => { this.retries = 0; this.onState("playing"); });
    video.addEventListener("waiting", () => this.onState("buffering"));
    video.addEventListener("error", () => this.fail("El canal no respondió"));
    video.addEventListener("stalled", () => this.watchStall());
  }

  /**
   * @param {{xtream: import("./xtream.js").Xtream, id: number, formats: string[]}} src
   */
  async play(src) {
    this.stop();
    this.source = src;
    this.retries = 0;
    await this.start();
  }

  async start() {
    const { xtream, id, formats } = this.source;
    const canM3u8 = !formats || !formats.length || formats.includes("m3u8");
    const canTs = !formats || !formats.length || formats.includes("ts");
    this.onState("loading");

    if (canM3u8) {
      const target = xtream.liveUrl(id, "m3u8");
      if (nativeHls()) {
        // Safari reproduce HLS directo. Con servidor https no hace falta pasar el video por el proxy.
        this.video.src = target.startsWith("https:") || !config.proxy ? target : proxied(target);
        return this.autoplay();
      }
      try {
        await loadScript(HLS_JS);
      } catch (e) {
        return this.fail(e.message);
      }
      if (window.Hls && window.Hls.isSupported()) {
        const hls = new window.Hls({ enableWorker: true, lowLatencyMode: false, backBufferLength: 30, maxBufferLength: 30 });
        this.hls = hls;
        hls.on(window.Hls.Events.ERROR, (_, data) => {
          if (!data.fatal) return;
          if (data.type === window.Hls.ErrorTypes.MEDIA_ERROR) hls.recoverMediaError();
          else if (data.response && (data.response.code === 404 || data.response.code === 403) && canTs) this.fallbackTs();
          else this.fail("Se cortó la señal");
        });
        hls.loadSource(proxied(target));
        hls.attachMedia(this.video);
        return this.autoplay();
      }
    }
    if (canTs && !nativeHls()) return this.fallbackTs();
    this.fail(canM3u8
      ? "Este navegador no puede reproducir el canal"
      : "Tu servidor no entrega HLS (.m3u8). El iPhone necesita ese formato: pide al proveedor que lo active.");
  }

  async fallbackTs() {
    this.destroyEngines();
    try {
      await loadScript(MPEGTS_JS);
    } catch (e) {
      return this.fail(e.message);
    }
    const m = window.mpegts;
    if (!m || !m.isSupported()) return this.fail("Este navegador no puede reproducir el canal");
    const { xtream, id } = this.source;
    const p = m.createPlayer({ type: "mpegts", isLive: true, url: proxied(xtream.liveUrl(id, "ts")) },
      { enableStashBuffer: true, liveBufferLatencyChasing: true });
    this.ts = p;
    p.on(m.Events.ERROR, () => this.fail("Se cortó la señal"));
    p.attachMediaElement(this.video);
    p.load();
    this.autoplay();
  }

  autoplay() {
    const r = this.video.play();
    if (r && r.catch) {
      r.catch((e) => {
        if (e && e.name === "NotAllowedError") this.onState("tap");
      });
    }
  }

  watchStall() {
    clearTimeout(this.stallTimer);
    this.stallTimer = setTimeout(() => {
      if (this.source && this.video.readyState < 3 && !this.video.paused) this.fail("Se cortó la señal");
    }, 12000);
  }

  /** Reintenta hasta 3 veces antes de mostrar el error. */
  fail(msg) {
    if (!this.source) return;
    if (this.retries < 3) {
      this.retries++;
      this.onState("reconnecting", `Reconectando (${this.retries}/3)…`);
      const src = this.source;
      setTimeout(() => {
        if (this.source !== src) return;
        this.destroyEngines();
        this.start();
      }, 1500 * this.retries);
      return;
    }
    this.onState("error", msg);
  }

  destroyEngines() {
    clearTimeout(this.stallTimer);
    if (this.hls) { try { this.hls.destroy(); } catch (e) { /* ya cerrado */ } this.hls = null; }
    if (this.ts) { try { this.ts.destroy(); } catch (e) { /* ya cerrado */ } this.ts = null; }
    this.video.removeAttribute("src");
    try { this.video.load(); } catch (e) { /* sin fuente */ }
  }

  stop() {
    this.source = null;
    this.destroyEngines();
    this.onState("idle");
  }
}
