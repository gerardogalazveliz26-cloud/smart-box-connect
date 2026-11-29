// TV en vivo: categorías, canales, vista previa, guía y pantalla completa.

import { h, Router, VList, toast, img, clock, choose, dialog } from "../ui.js";
import { KEYS } from "../platform.js";
import { Store } from "../store.js";
import { categories, allItems, api } from "../data.js";
import { player, WEB_MODE } from "../player.js";
import { trackMenu } from "./player.js";

const PREVIEW = { x: 1130, y: 150, w: 740, h: 416 };

export function LiveScreen(opts) {
  opts = opts || {};
  const pl = player();
  let cats = [], channels = [], all = [], byCat = {};
  let col = 0, full = false, playing = null, playingList = [], prevChannel = null;
  let epgTimer = 0, osdTimer = 0, numTimer = 0, numBuf = "", catTimer = 0;

  // Fondo opaco alrededor de la vista previa: el video de AVPlay se ve solo donde la página es transparente.
  const hole = h("div", { class: "live-bg" }, [h("div", { class: "lb-top" }), h("div", { class: "lb-bottom" }), h("div", { class: "lb-left" }), h("div", { class: "lb-right" })]);
  const clockEl = h("div", { class: "clock" }, clock(Date.now()));
  const title = h("div", { class: "live-title" }, "TV en vivo");
  const state = h("div", { class: "live-state" });
  const epgNow = h("div", { class: "epg" });
  const numBox = h("div", { class: "numbox" });
  const osd = h("div", { class: "osd live-osd" });

  const catList = new VList({
    rows: 11, cls: "col cats",
    render(c, i, el) {
      el.appendChild(h("div", { class: "cat-name" }, c.name));
      if (c.count != null) el.appendChild(h("div", { class: "cat-count" }, String(c.count)));
    },
    onFocus() { clearTimeout(catTimer); catTimer = setTimeout(showCategory, 180); },
  });
  const chList = new VList({
    rows: 11, cls: "col chans",
    render(ch, i, el) {
      el.appendChild(h("div", { class: "ch-num" }, String(ch.num || i + 1)));
      el.appendChild(img(ch.icon, "ch-logo"));
      el.appendChild(h("div", { class: "ch-name" }, ch.name));
      if (Store.isFav("live", ch.id)) el.appendChild(h("div", { class: "ch-fav" }, "★"));
    },
    onFocus(ch) { clearTimeout(epgTimer); epgTimer = setTimeout(() => loadEpg(ch), 500); },
    cellClass(ch) { return playing && playing.id === ch.id ? " playing" : ""; },
  });

  const hint = h("div", { class: "hint" }, Store.livePreview ? "OK: ver  ·  OK dos veces: pantalla completa  ·  Rojo: favorito  ·  Azul: ajustar imagen de la vista previa" : "OK: ver en pantalla completa  ·  Rojo: favorito  ·  Números: ir al canal");
  const el = h("div", { class: "screen live" }, [
    hole,
    h("div", { class: "topbar" }, [title, h("div", { class: "spacer" }), clockEl]),
    catList.el, chList.el,
    h("div", { class: "preview-frame" }, [state]),
    epgNow, hint, numBox, osd,
  ]);

  function setCol(c) {
    col = c;
    catList.setActive(c === 0);
    chList.setActive(c === 1);
  }

  async function load() {
    state.textContent = "Cargando canales…";
    try {
      const res = await Promise.all([categories("live"), allItems("live")]);
      const cs = res[0], list = res[1];
      all = list;
      byCat = {};
      all.forEach((ch) => { (byCat[ch.cat] || (byCat[ch.cat] = [])).push(ch); });
      cats = [{ id: "fav", name: "★ Favoritos" }, { id: "recent", name: "Recientes" }, { id: "all", name: "Todos los canales", count: all.length }]
        .concat(cs.map((c) => ({ id: c.id, name: c.name, count: (byCat[c.id] || []).length })).filter((c) => c.count > 0));
      state.textContent = "";
      let ci = 2;
      if (opts.cat === "fav") ci = 0;
      const last = Store.lastChannel;
      const lastCh = last ? all.find((c) => String(c.id) === String(last.id)) : null;
      if (!opts.cat && lastCh) { const k = cats.findIndex((c) => c.id === last.cat); if (k >= 0) ci = k; }
      catList.setItems(cats, ci);
      showCategory();
      if (lastCh && !opts.cat) {
        const idx = channels.findIndex((c) => c.id === lastCh.id);
        if (idx >= 0) chList.go(idx);
        if (Store.livePreview) play(lastCh, false);
      }
      setCol(channels.length ? 1 : 0);
    } catch (e) {
      state.textContent = e.message || "No se pudieron cargar los canales";
      setCol(0);
    }
  }

  function listFor(c) {
    if (!c) return [];
    if (c.id === "fav") { const f = Store.favs("live"); return f.map((id) => all.find((x) => String(x.id) === id)).filter(Boolean); }
    if (c.id === "recent") return Store.recents().map((id) => all.find((x) => String(x.id) === id)).filter(Boolean);
    if (c.id === "all") return all;
    return byCat[c.id] || [];
  }

  function showCategory() {
    const c = catList.current;
    channels = listFor(c);
    const empty = c && c.id === "fav" ? "Aún no tienes favoritos. Marca un canal con el botón rojo o desde el menú (OK en pantalla completa)." :
      c && c.id === "recent" ? "Aquí aparecen los últimos canales que viste" : "Sin canales";
    const idx = playing ? channels.findIndex((x) => x.id === playing.id) : 0;
    chList.setItems(channels, Math.max(0, idx), empty);
  }

  let openTimer = 0;
  /** Marca el canal que suena sin volver a dibujar la lista (más liviano en televisores lentos). */
  function markPlaying() {
    chList.render(); // solo cambia clases: las celdas visibles no se vuelven a crear
  }
  /** delay: al cambiar de canal rápido (▲▼ / CH±) solo se abre el último. */
  function play(ch, goFull, delay) {
    if (!ch) return;
    if (playing && playing.id !== ch.id) prevChannel = playing;
    playing = ch;
    playingList = channels.slice();
    if (!playingList.some((x) => x.id === ch.id)) playingList = all;
    const c = catList.current;
    Store.lastChannel = { id: ch.id, cat: c ? c.id : "all" };
    Store.pushRecent(ch.id);
    markPlaying();
    state.className = "live-state";
    state.textContent = "Conectando…";
    if (goFull) setFull(true);
    if (full) showOsd();
    clearTimeout(openTimer);
    const open = () => {
      if (playing !== ch) return;
      // primero la posición, después abrir: así el video nunca aparece en el lugar equivocado
      if (full) pl.fullscreen(); else pl.setRect(PREVIEW.x, PREVIEW.y, PREVIEW.w, PREVIEW.h);
      const web = Store.rectMode === WEB_MODE; // reproductor web del televisor: solo HLS
      pl.open(api().liveUrl(ch.id, web ? "m3u8" : Store.liveFormat), {
        live: true,
        web,
        onState(s) {
          state.textContent = s === "loading" ? "Conectando…" : s === "error" ? "Este canal no está disponible ahora" : "";
          state.className = "live-state" + (s === "error" ? " err" : "");
        },
        onError() { state.textContent = "Este canal no está disponible ahora"; if (full) showOsd(); },
      });
    };
    if (delay) { pl.stop(); openTimer = setTimeout(open, delay); } else open();
    clearTimeout(epgTimer);
    epgTimer = setTimeout(() => loadEpg(ch), delay ? delay + 200 : 0);
  }

  function zap(d) {
    if (!playing || !playingList.length) return;
    let i = playingList.findIndex((x) => x.id === playing.id);
    i = (i + d + playingList.length) % playingList.length;
    play(playingList[i], false, 450);
    const j = channels.findIndex((x) => x.id === playing.id);
    if (j >= 0) chList.go(j);
  }

  function setFull(f) {
    full = f;
    el.classList.toggle("full", f);
    if (f) { pl.fullscreen(); showOsd(); } else {
      if (!Store.livePreview) { clearTimeout(openTimer); pl.stop(); state.textContent = ""; }
      else pl.setRect(PREVIEW.x, PREVIEW.y, PREVIEW.w, PREVIEW.h);
      osd.style.display = "none";
      const j = playing ? channels.findIndex((x) => x.id === playing.id) : -1;
      if (j >= 0) chList.go(j);
      setCol(1);
    }
  }

  let epgCache = {};
  async function loadEpg(ch) {
    if (!ch) return;
    const draw = (list) => {
      const now = Date.now();
      const cur = list.find((e) => e.start <= now && e.end > now);
      const next = list.find((e) => e.start > now);
      epgNow.innerHTML = "";
      epgNow.appendChild(h("div", { class: "epg-ch" }, [img(ch.icon, "epg-logo"), h("div", {}, [h("div", { class: "epg-chname" }, ch.name), h("div", { class: "epg-num" }, "Canal " + (ch.num || ""))])]));
      if (cur) {
        const pct = Math.round(100 * (now - cur.start) / (cur.end - cur.start));
        epgNow.appendChild(h("div", { class: "epg-row now" }, [h("span", { class: "epg-time" }, clock(cur.start) + " - " + clock(cur.end)), h("span", { class: "epg-t" }, cur.title)]));
        epgNow.appendChild(h("div", { class: "bar" }, [h("div", { style: { width: pct + "%" } })]));
        if (cur.desc) epgNow.appendChild(h("div", { class: "epg-desc" }, cur.desc));
      } else epgNow.appendChild(h("div", { class: "epg-row dim" }, "Sin guía para este canal"));
      if (next) epgNow.appendChild(h("div", { class: "epg-row next" }, [h("span", { class: "epg-time" }, "Después " + clock(next.start)), h("span", { class: "epg-t" }, next.title)]));
      if (full) fillOsd(cur, next);
    };
    const c = epgCache[ch.id];
    if (c && Date.now() - c.t < 5 * 60000) { draw(c.list); return; }
    draw([]);
    try {
      const list = await api().shortEpg(ch.id, 4);
      epgCache[ch.id] = { t: Date.now(), list };
      const focused = full ? playing : chList.current;
      if (focused && focused.id === ch.id) draw(list);
    } catch (e) { /* sin guía */ }
  }

  function fillOsd(cur, next) {
    if (!playing) return;
    const ch = playing;
    osd.innerHTML = "";
    const now = Date.now();
    osd.appendChild(h("div", { class: "osd-row" }, [
      img(ch.icon, "osd-logo"),
      h("div", { class: "osd-main" }, [
        h("div", { class: "osd-title" }, [h("span", { class: "osd-num" }, String(ch.num || "")), ch.name, Store.isFav("live", ch.id) ? h("span", { class: "gold" }, "  ★") : null]),
        cur ? h("div", { class: "osd-epg" }, clock(cur.start) + " - " + clock(cur.end) + "   " + cur.title) : h("div", { class: "osd-epg dim" }, "Sin guía"),
        cur ? h("div", { class: "bar" }, [h("div", { style: { width: Math.round(100 * (now - cur.start) / (cur.end - cur.start)) + "%" } })]) : null,
        next ? h("div", { class: "osd-epg dim" }, "Después " + clock(next.start) + "   " + next.title) : null,
      ]),
      h("div", { class: "osd-clock" }, clock(now)),
    ]));
    osd.appendChild(h("div", { class: "osd-hint" }, "▲▼ cambiar canal  ·  OK: opciones  ·  ◀ o VOLVER: lista de canales"));
  }

  function showOsd() {
    if (!full || !playing) return;
    const c = epgCache[playing.id];
    const now = Date.now();
    const list = c ? c.list : [];
    fillOsd(list.find((e) => e.start <= now && e.end > now), list.find((e) => e.start > now));
    osd.style.display = "block";
    clearTimeout(osdTimer);
    osdTimer = setTimeout(() => { osd.style.display = "none"; }, 5000);
  }

  function toggleFav(ch) {
    if (!ch) return;
    const on = Store.toggleFav("live", ch.id);
    toast(on ? "Agregado a favoritos" : "Quitado de favoritos");
    chList.refresh();
    if (catList.current && catList.current.id === "fav") showCategory();
    if (full) showOsd();
  }

  function digit(n) {
    numBuf = (numBuf + n).slice(0, 5);
    numBox.textContent = numBuf;
    numBox.style.display = "block";
    clearTimeout(numTimer);
    numTimer = setTimeout(() => {
      const target = parseInt(numBuf, 10);
      numBuf = "";
      numBox.style.display = "none";
      const ch = all.find((c) => c.num === target) || all[target - 1];
      if (!ch) { toast("No existe el canal " + target); return; }
      const j = channels.findIndex((x) => x.id === ch.id);
      if (j < 0) { const k = cats.findIndex((c) => c.id === "all"); catList.go(k); channels = all; chList.setItems(all, all.indexOf(ch)); } else chList.go(j);
      play(ch, full);
    }, 1400);
  }

  function options() {
    const ch = playing;
    if (!ch) return;
    const opts2 = [
      { label: Store.isFav("live", ch.id) ? "Quitar de favoritos" : "Agregar a favoritos", action: () => toggleFav(ch) },
      { label: "Audio y subtítulos", action: () => trackMenu() },
      { label: "Formato de imagen", action: () => toast(pl.cycleAspect()) },
      { label: "Formato de transmisión: " + (Store.liveFormat === "m3u8" ? "HLS" : "MPEG-TS"), action: () => {
        choose("Formato de transmisión", ["MPEG-TS (.ts) — recomendado", "HLS (.m3u8)"], Store.liveFormat === "m3u8" ? 1 : 0, (i) => {
          Store.liveFormat = i === 1 ? "m3u8" : "ts";
          play(ch, true);
        });
      } },
      { label: "Lista de canales", action: () => setFull(false) },
    ];
    dialog({ title: ch.name, vertical: true, buttons: opts2 });
  }

  return {
    el,
    name: "live",
    onShow(first) {
      if (first) { setCol(0); load(); } else if (playing && !pl.url) play(playing, full);
      else if (full) pl.fullscreen(); else pl.setRect(PREVIEW.x, PREVIEW.y, PREVIEW.w, PREVIEW.h);
      this._tick = setInterval(() => { clockEl.textContent = clock(Date.now()); }, 15000);
    },
    onHide() { clearInterval(this._tick); },
    destroy() { clearTimeout(openTimer); clearTimeout(epgTimer); clearTimeout(osdTimer); clearTimeout(numTimer); pl.stop(); },
    onKey(k) {
      if (k >= 48 && k <= 57) { digit(k - 48); return true; }
      if (k === KEYS.CH_UP) { if (playing) zap(1); return true; }
      if (k === KEYS.CH_DOWN) { if (playing) zap(-1); return true; }
      if (k === KEYS.PREV_CH) { if (prevChannel) play(prevChannel, full); return true; }
      if (k === KEYS.BLUE) {
        const before = Store.rectMode;
        const name = pl.cycleRectMode();
        // al entrar o salir del modo web hay que abrir el canal con el otro reproductor
        if (playing && (before === WEB_MODE || Store.rectMode === WEB_MODE)) play(playing, full);
        toast(name + " · si no ves la imagen, presiona Azul otra vez", 5000);
        return true;
      }
      if (k === KEYS.RED) { toggleFav(full ? playing : (col === 1 ? chList.current : null)); return true; }
      if (full) {
        if (k === KEYS.UP) { zap(1); return true; }
        if (k === KEYS.DOWN) { zap(-1); return true; }
        if (k === KEYS.LEFT || k === KEYS.BACK || k === KEYS.CH_LIST) { setFull(false); return true; }
        if (k === KEYS.RIGHT || k === KEYS.INFO) { showOsd(); return true; }
        if (k === KEYS.ENTER || k === KEYS.TOOLS || k === KEYS.MENU) { options(); return true; }
        if (k === KEYS.PLAY_PAUSE || k === KEYS.PAUSE || k === KEYS.PLAY) { pl.toggle(); return true; }
        return false;
      }
      if (k === KEYS.BACK) {
        if (col === 1 && cats.length) { setCol(0); return true; }
        Router.pop();
        return true;
      }
      if (col === 0) {
        if (k === KEYS.RIGHT || k === KEYS.ENTER) { clearTimeout(catTimer); showCategory(); if (channels.length) setCol(1); return true; }
        catList.key(k);
        return true;
      }
      if (k === KEYS.LEFT) { setCol(0); return true; }
      if (k === KEYS.ENTER) {
        const ch = chList.current;
        if (!ch) return true;
        if (!Store.livePreview) play(ch, true);
        else if (playing && playing.id === ch.id && pl.url) setFull(true); else play(ch, false);
        return true;
      }
      if (k === KEYS.RIGHT) { if (playing) setFull(true); return true; }
      chList.key(k);
      return true;
    },
  };
}
