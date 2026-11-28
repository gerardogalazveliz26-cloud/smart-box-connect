// Búsqueda global de canales, películas y series.

import { h, Router, VList, img, setFocus } from "../ui.js";
import { KEYS } from "../platform.js";
import { allItems } from "../data.js";
import { posterCell, openItem } from "./browse.js";
import { LiveScreen } from "./live.js";
import { Store } from "../store.js";

function norm(s) {
  return String(s || "").toLowerCase().replace(/[áàä]/g, "a").replace(/[éèë]/g, "e").replace(/[íìï]/g, "i").replace(/[óòö]/g, "o").replace(/[úùü]/g, "u");
}

export function SearchScreen() {
  const input = h("input", { class: "input f search-input", type: "text", placeholder: "Escribe el nombre de un canal, película o serie", autocomplete: "off", spellcheck: "false" });
  const status = h("div", { class: "grid-status" }, "Presiona OK para escribir");
  const tabs = h("div", { class: "row tabs" });
  let kind = 0; // 0 canales, 1 películas, 2 series
  const KINDS = [["live", "Canales"], ["vod", "Películas"], ["series", "Series"]];
  let results = [[], [], []], zone = 0, timer = 0, token = 0;
  const grid = new VList({
    rows: 2, cols: 6, cls: "grid search-grid",
    render(item, i, el) {
      if (item.kind === "live") {
        el.appendChild(h("div", { class: "poster live-card" }, [img(item.icon, "live-card-img", "img/brand_icon.png")]));
        el.appendChild(h("div", { class: "poster-name" }, item.name));
      } else posterCell(item, el);
    },
  });
  const el = h("div", { class: "screen search" }, [
    h("div", { class: "topbar" }, [h("div", { class: "live-title" }, "Buscar")]),
    h("div", { class: "search-bar" }, [input]),
    tabs, grid.el, status,
  ]);

  function drawTabs() {
    tabs.innerHTML = "";
    KINDS.forEach((k, i) => tabs.appendChild(h("div", { class: "chip f" + (i === kind ? " sel" : "") }, k[1] + " (" + results[i].length + ")")));
  }

  async function run() {
    const q = norm(input.value.trim());
    const my = ++token;
    if (q.length < 2) { results = [[], [], []]; drawTabs(); grid.setItems([], 0, ""); status.textContent = "Escribe al menos 2 letras"; return; }
    status.textContent = "Buscando…";
    const out = [];
    for (let i = 0; i < 3; i++) {
      try {
        const list = await allItems(KINDS[i][0]);
        if (my !== token) return;
        const r = [];
        for (let j = 0; j < list.length && r.length < 300; j++) if (norm(list[j].name).indexOf(q) >= 0) r.push(list[j]);
        out.push(r.map((x) => (KINDS[i][0] === "live" ? Object.assign({ kind: "live" }, x) : x)));
      } catch (e) { out.push([]); }
    }
    results = out;
    if (!results[kind].length) { const k = results.findIndex((r) => r.length); if (k >= 0) kind = k; }
    drawTabs();
    grid.setItems(results[kind], 0, "Sin resultados");
    status.textContent = results[0].length + results[1].length + results[2].length ? "" : "Sin resultados para \"" + input.value.trim() + "\"";
  }

  input.addEventListener("input", () => { clearTimeout(timer); timer = setTimeout(run, 500); });

  function setZone(z) {
    zone = z;
    grid.setActive(z === 2);
    if (z === 0) setFocus(input);
    if (z === 1) setFocus(tabs.children[kind]);
  }

  function open(item) {
    if (item.kind === "live") {
      Store.lastChannel = { id: item.id, cat: "all" };
      Router.push(LiveScreen());
    } else openItem(item);
  }

  return {
    el,
    name: "search",
    onShow(first) { if (first) { drawTabs(); setZone(0); } else if (zone === 2) grid.setActive(true); else setZone(zone); },
    onKey(k) {
      if (k === KEYS.BACK) {
        if (document.activeElement === input) { input.blur(); return true; }
        Router.pop();
        return true;
      }
      if (zone === 0) {
        if (k === KEYS.ENTER) { if (document.activeElement === input) { input.blur(); clearTimeout(timer); run(); setZone(1); } else input.focus(); return true; }
        if (k === KEYS.DOWN) { input.blur(); setZone(1); return true; }
        return document.activeElement !== input;
      }
      if (zone === 1) {
        if (k === KEYS.UP) { setZone(0); return true; }
        if (k === KEYS.DOWN || k === KEYS.ENTER) { if (results[kind].length) setZone(2); return true; }
        if (k === KEYS.LEFT && kind > 0) { kind--; drawTabs(); grid.setItems(results[kind], 0, "Sin resultados"); setFocus(tabs.children[kind]); return true; }
        if (k === KEYS.RIGHT && kind < 2) { kind++; drawTabs(); grid.setItems(results[kind], 0, "Sin resultados"); setFocus(tabs.children[kind]); return true; }
        return true;
      }
      if (k === KEYS.ENTER) { if (grid.current) open(grid.current); return true; }
      if (k === KEYS.UP && grid.index < grid.cols) { setZone(1); return true; }
      grid.key(k);
      return true;
    },
  };
}
