// Reproductor de películas y episodios a pantalla completa.

import { h, Router, toast, fmtTime, dialog, choose } from "../ui.js";
import { KEYS } from "../platform.js";
import { Store } from "../store.js";
import { player } from "../player.js";

/** Menú de audio y subtítulos de lo que se está reproduciendo. */
export function trackMenu() {
  const pl = player();
  const t = pl.tracks();
  const audio = t.filter((x) => x.type === "AUDIO"), subs = t.filter((x) => x.type === "TEXT");
  const buttons = [];
  if (audio.length > 1) buttons.push({ label: "Audio (" + audio.length + " pistas)", action: () => choose("Audio", audio.map((a) => a.label), -1, (i) => { pl.selectTrack("AUDIO", audio[i].index); toast("Audio: " + audio[i].label); }) });
  if (subs.length) buttons.push({ label: "Subtítulos (" + subs.length + ")", action: () => choose("Subtítulos", ["Desactivados"].concat(subs.map((a) => a.label)), -1, (i) => { pl.selectTrack("TEXT", i === 0 ? -1 : subs[i - 1].index); toast(i === 0 ? "Subtítulos desactivados" : "Subtítulos: " + subs[i - 1].label); }) });
  if (!buttons.length) { toast("Este contenido no tiene otras pistas de audio ni subtítulos"); return; }
  dialog({ title: "Audio y subtítulos", vertical: true, buttons });
}

/**
 * opts: { title, subtitle, url, progressKey, meta (datos para "Seguir viendo"), startAt, next() -> opts | null }
 */
export function PlayerScreen(opts) {
  const pl = player();
  const titleEl = h("div", { class: "osd-title" }, opts.title);
  const subEl = h("div", { class: "osd-sub" }, opts.subtitle || "");
  const cur = h("div", { class: "pt-cur" }, "0:00");
  const dur = h("div", { class: "pt-dur" }, "");
  const fill = h("div", { class: "pfill" });
  const knob = h("div", { class: "pknob" });
  const stateIcon = h("div", { class: "pstate" });
  const spinner = h("div", { class: "spinner big" });
  const subtitle = h("div", { class: "subtitles" });
  const nextBox = h("div", { class: "nextbox" });
  const osd = h("div", { class: "osd vod-osd" }, [
    h("div", { class: "osd-top" }, [titleEl, subEl]),
    h("div", { class: "osd-bottom" }, [
      h("div", { class: "prow" }, [stateIcon, cur, h("div", { class: "pbar" }, [fill, knob]), dur]),
      h("div", { class: "osd-hint" }, "OK: pausa  ·  ◀ ▶ adelantar o retroceder  ·  ▲ audio y subtítulos  ·  VOLVER: salir"),
    ]),
  ]);
  const el = h("div", { class: "screen player-screen" }, [spinner, subtitle, osd, nextBox]);

  let osdTimer = 0, saveTimer = 0, seekTarget = -1, seekTimer = 0, lastSeekKey = 0, seekStreak = 0, nextTimer = 0, subTimer = 0;
  let current = opts;
  let lastTime = 0;

  function showOsd(stay) {
    osd.style.opacity = "1";
    clearTimeout(osdTimer);
    if (!stay && pl.state === "playing") osdTimer = setTimeout(() => { osd.style.opacity = "0"; }, 4000);
  }

  function updateBar(t) {
    const d = pl.duration();
    const show = seekTarget >= 0 ? seekTarget : t;
    cur.textContent = fmtTime(show);
    dur.textContent = d ? fmtTime(d) : "";
    const pct = d ? Math.min(100, 100 * show / d) : 0;
    fill.style.width = pct + "%";
    knob.style.left = pct + "%";
  }

  function save() {
    if (!current.progressKey) return;
    const t = pl.time() || lastTime, d = pl.duration();
    if (t < 5000) return;
    if (d && t > d * 0.95) { Store.saveProgress(current.progressKey, Object.assign({}, current.meta, { pos: 0, dur: d / 1000, t: Date.now(), done: true })); return; }
    Store.saveProgress(current.progressKey, Object.assign({}, current.meta, { pos: t / 1000, dur: d / 1000, t: Date.now() }));
  }

  function start(o) {
    current = o;
    titleEl.textContent = o.title;
    subEl.textContent = o.subtitle || "";
    nextBox.style.display = "none";
    subtitle.textContent = "";
    lastTime = 0;
    pl.open(o.url, {
      startAt: o.startAt || 0,
      onState(s) {
        spinner.style.display = s === "loading" ? "" : "none";
        stateIcon.textContent = s === "paused" ? "❚❚" : "▶";
        if (s === "paused") showOsd(true); else if (s === "playing") showOsd();
      },
      onTime(t) { lastTime = t; if (seekTarget < 0) updateBar(t); },
      onEnd() { save(); ended(); },
      onError(m) {
        spinner.style.display = "none";
        dialog({ title: "No se pudo reproducir", text: "El servidor no entregó este contenido o el formato no es compatible con este televisor. (" + m + ")", buttons: [{ label: "Reintentar", cls: "primary", action: () => start(Object.assign({}, current, { startAt: lastTime })) }, { label: "Salir", action: () => Router.pop() }] });
      },
      onSubtitle(text, d) {
        subtitle.innerHTML = "";
        String(text || "").replace(/<[^>]+>/g, "").split(/\n|\\N/).forEach((line) => subtitle.appendChild(h("div", {}, line)));
        clearTimeout(subTimer);
        subTimer = setTimeout(() => { subtitle.textContent = ""; }, Math.max(1000, d || 3000));
      },
    });
    pl.fullscreen();
    showOsd();
  }

  function ended() {
    const n = current.next ? current.next() : null;
    if (!n) { Router.pop(); return; }
    let s = 8;
    nextBox.style.display = "block";
    const draw = () => { nextBox.innerHTML = ""; nextBox.appendChild(h("div", { class: "nb-title" }, "Siguiente: " + n.title)); nextBox.appendChild(h("div", { class: "nb-sub" }, "Comienza en " + s + " s  ·  OK: ahora  ·  VOLVER: salir")); };
    draw();
    clearInterval(nextTimer);
    nextTimer = setInterval(() => {
      s--;
      if (s <= 0) { clearInterval(nextTimer); start(n); } else draw();
    }, 1000);
    nextBox._next = n;
  }

  function seekBy(sec, key) {
    const now = Date.now();
    if (key === lastSeekKey && now - seekTimer < 700) seekStreak++; else seekStreak = 0;
    lastSeekKey = key;
    const step = seekStreak > 12 ? 300 : seekStreak > 6 ? 60 : seekStreak > 2 ? 30 : 10;
    const base = seekTarget >= 0 ? seekTarget : (pl.time() || lastTime);
    const d = pl.duration();
    seekTarget = Math.max(0, base + Math.sign(sec) * step * 1000);
    if (d) seekTarget = Math.min(seekTarget, d - 3000);
    updateBar(seekTarget);
    showOsd();
    seekTimer = now;
    clearTimeout(el._seekApply);
    el._seekApply = setTimeout(() => { pl.seek(seekTarget); lastTime = seekTarget; seekTarget = -1; }, 800);
  }

  return {
    el,
    name: "player",
    onShow(first) {
      if (first) start(opts); else pl.fullscreen();
      clearInterval(saveTimer);
      saveTimer = setInterval(save, 10000);
    },
    onHide() { clearInterval(saveTimer); },
    destroy() { save(); clearTimeout(osdTimer); clearInterval(nextTimer); clearTimeout(subTimer); clearTimeout(el._seekApply); pl.stop(); },
    onKey(k) {
      if (nextBox.style.display !== "none" && nextBox._next) {
        if (k === KEYS.ENTER) { clearInterval(nextTimer); start(nextBox._next); return true; }
        if (k === KEYS.BACK) { clearInterval(nextTimer); Router.pop(); return true; }
        return true;
      }
      switch (k) {
        case KEYS.BACK: case KEYS.STOP: Router.pop(); return true;
        case KEYS.ENTER: case KEYS.PLAY_PAUSE: pl.toggle(); showOsd(pl.state === "paused"); return true;
        case KEYS.PLAY: pl.resume(); return true;
        case KEYS.PAUSE: pl.pause(); return true;
        case KEYS.LEFT: case KEYS.REW: seekBy(-1, k); return true;
        case KEYS.RIGHT: case KEYS.FF: seekBy(1, k); return true;
        case KEYS.UP: case KEYS.CAPTION: case KEYS.TOOLS: case KEYS.MENU: trackMenu(); return true;
        case KEYS.DOWN: case KEYS.INFO: showOsd(); return true;
        case KEYS.NEXT: if (current.next) { const n = current.next(); if (n) { save(); start(n); } } return true;
        default: showOsd(); return false;
      }
    },
  };
}
