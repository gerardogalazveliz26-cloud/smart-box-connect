// Ficha de película y de serie (temporadas y episodios).

import { h, Router, VList, img, toast, btn, setFocus, simpleKeys, fmtTime } from "../ui.js";
import { KEYS } from "../platform.js";
import { Store } from "../store.js";
import { api } from "../data.js";
import { PlayerScreen } from "./player.js";

function meta(parts) { return parts.filter(Boolean).join("   ·   "); }
function mins(sec) { if (!sec) return null; const m = Math.round(sec / 60); return m >= 60 ? Math.floor(m / 60) + " h " + (m % 60) + " min" : m + " min"; }

// ---------------------------------------------------------------- película

export function VodDetailScreen(item) {
  const back = h("div", { class: "detail-bg" });
  const poster = img(item.image, "detail-poster", "img/brand_icon.png");
  const title = h("div", { class: "detail-title" }, item.name);
  const metaEl = h("div", { class: "detail-meta" });
  const plot = h("div", { class: "detail-plot" }, "Cargando información…");
  const extra = h("div", { class: "detail-extra" });
  const buttons = h("div", { class: "row detail-buttons" });
  const el = h("div", { class: "screen detail" }, [back, h("div", { class: "detail-shade" }),
    h("div", { class: "detail-body" }, [poster, h("div", { class: "detail-info" }, [title, metaEl, plot, extra, buttons])])]);
  let info = null;
  const key = "vod:" + item.id;

  function playFrom(pos) {
    const a = api();
    const ext = (info && info.ext) || item.ext;
    Router.push(PlayerScreen({
      title: item.name, url: a.vodUrl(item.id, ext), progressKey: key, startAt: pos * 1000,
      meta: { kind: "vod", vodId: item.id, name: item.name, image: item.image, ext },
    }));
  }

  function drawButtons() {
    buttons.innerHTML = "";
    const p = Store.progress()[key];
    if (p && p.pos > 30 && !p.done) {
      buttons.appendChild(btn("▶ Continuar desde " + fmtTime(p.pos * 1000), () => playFrom(p.pos), "primary"));
      buttons.appendChild(btn("Desde el inicio", () => playFrom(0)));
    } else buttons.appendChild(btn("▶ Reproducir", () => playFrom(0), "primary"));
    buttons.appendChild(btn(Store.isFav("vod", item.id) ? "♥ En favoritos" : "♡ Favorito", () => {
      toast(Store.toggleFav("vod", item.id) ? "Agregada a favoritos" : "Quitada de favoritos");
      drawButtons();
      setFocus(buttons.lastChild);
    }));
    setFocus(buttons.firstChild);
  }

  async function load() {
    try {
      info = await api().vodInfo(item.id);
      if (info.name) title.textContent = info.name;
      metaEl.textContent = meta([info.year, info.genre, mins(info.duration), info.rating ? "★ " + info.rating : null]);
      plot.textContent = info.plot || "Sin sinopsis.";
      extra.innerHTML = "";
      if (info.director) extra.appendChild(h("div", {}, [h("b", {}, "Director: "), info.director]));
      if (info.cast) extra.appendChild(h("div", {}, [h("b", {}, "Reparto: "), info.cast]));
      if (info.cover && !item.image) poster.src = info.cover;
      const bg = info.backdrop || info.cover || item.image;
      if (bg) back.style.backgroundImage = "url(\"" + bg.replace(/"/g, "%22") + "\")";
    } catch (e) {
      plot.textContent = "No se pudo cargar la información. Igual puedes reproducirla.";
    }
  }

  return {
    el,
    name: "vod-detail",
    onShow(first) { drawButtons(); if (first) load(); },
    onKey(k) {
      if (k === KEYS.BACK) { Router.pop(); return true; }
      return simpleKeys(el, k);
    },
  };
}

// ---------------------------------------------------------------- serie

export function SeriesDetailScreen(item, opts) {
  opts = opts || {};
  const back = h("div", { class: "detail-bg" });
  const poster = img(item.image, "detail-poster small", "img/brand_icon.png");
  const title = h("div", { class: "detail-title" }, item.name);
  const metaEl = h("div", { class: "detail-meta" });
  const plot = h("div", { class: "detail-plot short" }, "Cargando temporadas…");
  const topButtons = h("div", { class: "row detail-buttons" });
  const seasonsRow = h("div", { class: "seasons" });
  let info = null, seasons = [], season = 0, zone = 0; // zone 0: botones, 1: temporadas, 2: episodios
  const eps = new VList({
    rows: 4, cls: "episodes",
    render(e, i, c) {
      const p = Store.progress()["ep:" + e.id];
      c.appendChild(img(e.image || item.image, "ep-img", "img/brand_icon.png"));
      c.appendChild(h("div", { class: "ep-text" }, [
        h("div", { class: "ep-title" }, e.num + ". " + e.title),
        h("div", { class: "ep-plot" }, e.plot || ""),
        e.duration ? h("div", { class: "ep-dur" }, mins(e.duration)) : null,
      ]));
      if (p) c.appendChild(h("div", { class: "bar ep-bar" }, [h("div", { style: { width: (p.done ? 100 : Math.round(100 * p.pos / (p.dur || p.pos * 2))) + "%" } })]));
    },
  });
  const el = h("div", { class: "screen detail series" }, [back, h("div", { class: "detail-shade" }),
    h("div", { class: "detail-body" }, [poster, h("div", { class: "detail-info" }, [title, metaEl, plot, topButtons])]),
    seasonsRow, eps.el]);

  function episodeOpts(e) {
    const a = api();
    const list = info.episodes;
    const idx = list.indexOf(e);
    const p = Store.progress()["ep:" + e.id];
    return {
      title: item.name, subtitle: "T" + e.season + " · E" + e.num + " · " + e.title,
      url: a.episodeUrl(e.id, e.ext), progressKey: "ep:" + e.id,
      startAt: p && !p.done && p.pos > 30 ? p.pos * 1000 : 0,
      meta: { kind: "episode", seriesId: item.id, episodeId: e.id, name: item.name + " · T" + e.season + "E" + e.num, image: item.image, seriesName: item.name },
      next: () => (idx >= 0 && idx + 1 < list.length ? Object.assign(episodeOpts(list[idx + 1]), { startAt: 0 }) : null),
    };
  }

  function lastWatched() {
    if (!info) return null;
    const prog = Store.progress();
    let best = null, bt = 0;
    info.episodes.forEach((e) => { const p = prog["ep:" + e.id]; if (p && p.t > bt) { bt = p.t; best = e; } });
    if (best && prog["ep:" + best.id].done) {
      const i = info.episodes.indexOf(best);
      return info.episodes[i + 1] || null;
    }
    return best;
  }

  function drawTop() {
    topButtons.innerHTML = "";
    const lw = lastWatched();
    if (lw) topButtons.appendChild(btn("▶ Continuar T" + lw.season + " E" + lw.num, () => Router.push(PlayerScreen(episodeOpts(lw))), "primary"));
    else if (info && info.episodes.length) topButtons.appendChild(btn("▶ Ver desde el episodio 1", () => Router.push(PlayerScreen(episodeOpts(info.episodes[0]))), "primary"));
    topButtons.appendChild(btn(Store.isFav("series", item.id) ? "♥ En favoritos" : "♡ Favorito", () => {
      toast(Store.toggleFav("series", item.id) ? "Agregada a favoritos" : "Quitada de favoritos");
      drawTop();
      setFocus(topButtons.lastChild);
    }));
    if (zone === 0) setFocus(topButtons.firstChild);
  }

  function drawSeasons() {
    seasonsRow.innerHTML = "";
    seasons.forEach((s, i) => {
      const c = h("div", { class: "chip f" + (i === season ? " sel" : "") }, "Temporada " + s);
      seasonsRow.appendChild(c);
    });
  }

  function showSeason(i, epIndex) {
    season = i;
    drawSeasons();
    const list = info.episodes.filter((e) => e.season === seasons[i]);
    eps.setItems(list, epIndex || 0, "Sin episodios");
  }

  function setZone(z) {
    zone = z;
    eps.setActive(z === 2);
    if (z === 0) setFocus(topButtons.firstChild);
    if (z === 1) setFocus(seasonsRow.children[season]);
  }

  async function load() {
    try {
      info = await api().seriesInfo(item.id);
      if (info.name) title.textContent = info.name;
      metaEl.textContent = meta([info.year, info.genre, info.rating ? "★ " + info.rating : null]);
      plot.textContent = info.plot || "";
      const bg = info.backdrop || info.cover || item.image;
      if (bg) back.style.backgroundImage = "url(\"" + bg.replace(/"/g, "%22") + "\")";
      const s = {};
      info.episodes.forEach((e) => { s[e.season] = true; });
      seasons = Object.keys(s).map(Number).sort((a, b) => a - b);
      const lw = lastWatched();
      let si = 0, ei = 0;
      if (lw) { si = seasons.indexOf(lw.season); ei = info.episodes.filter((e) => e.season === lw.season).indexOf(lw); }
      if (!seasons.length) plot.textContent = "Esta serie aún no tiene episodios.";
      else showSeason(Math.max(0, si), Math.max(0, ei));
      drawTop();
    } catch (e) {
      plot.textContent = e.message || "No se pudo cargar la serie";
    }
  }

  return {
    el,
    name: "series-detail",
    onShow(first) { if (first) { drawTop(); load(); } else { drawTop(); eps.refresh(); if (zone === 2) eps.setActive(true); } },
    onKey(k) {
      if (k === KEYS.BACK) { Router.pop(); return true; }
      if (zone === 0) {
        if (k === KEYS.DOWN) { if (seasons.length) setZone(1); return true; }
        return simpleKeys(topButtons, k);
      }
      if (zone === 1) {
        if (k === KEYS.UP) { setZone(0); return true; }
        if (k === KEYS.DOWN) { setZone(2); return true; }
        if (k === KEYS.LEFT && season > 0) { showSeason(season - 1); setFocus(seasonsRow.children[season]); return true; }
        if (k === KEYS.RIGHT && season < seasons.length - 1) { showSeason(season + 1); setFocus(seasonsRow.children[season]); return true; }
        if (k === KEYS.ENTER) { setZone(2); return true; }
        return true;
      }
      if (k === KEYS.ENTER) { if (eps.current) Router.push(PlayerScreen(episodeOpts(eps.current))); return true; }
      if (k === KEYS.UP && eps.index === 0) { setZone(1); return true; }
      eps.key(k);
      return true;
    },
  };
}

/** Abre un elemento de "Seguir viendo". */
export function openProgressItem(p) {
  if (p.kind === "episode" && p.seriesId) {
    Router.push(SeriesDetailScreen({ id: p.seriesId, name: p.seriesName || p.name, image: p.image, kind: "series" }));
    return;
  }
  if (p.kind === "vod" && p.vodId) {
    Router.push(PlayerScreen({
      title: p.name, url: api().vodUrl(p.vodId, p.ext), progressKey: "vod:" + p.vodId, startAt: p.pos * 1000,
      meta: { kind: "vod", vodId: p.vodId, name: p.name, image: p.image, ext: p.ext },
    }));
  }
}
