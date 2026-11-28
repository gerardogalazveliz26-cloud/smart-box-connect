// Películas y series: categorías y grilla de pósters.

import { h, Router, VList, img, toast } from "../ui.js";
import { KEYS } from "../platform.js";
import { Store } from "../store.js";
import { categories, itemsOf, allItems, sortItems, SORTS } from "../data.js";
import { VodDetailScreen, SeriesDetailScreen } from "./detail.js";

export function posterCell(item, el) {
  el.appendChild(h("div", { class: "poster" }, [
    img(item.image, "poster-img", "img/brand_icon.png"),
    item.rating ? h("div", { class: "poster-rating" }, "★ " + (Math.round(item.rating * 10) / 10)) : null,
    Store.isFav(item.kind, item.id) ? h("div", { class: "poster-fav" }, "♥") : null,
  ]));
  el.appendChild(h("div", { class: "poster-name" }, item.name));
}

export function openItem(item) {
  if (item.kind === "series") Router.push(SeriesDetailScreen(item));
  else Router.push(VodDetailScreen(item));
}

export function BrowseScreen(kind) {
  const label = kind === "vod" ? "Películas" : "Series";
  let col = 0, cats = [], items = [], sort = Store.get("sort_" + kind, 0), token = 0, catTimer = 0;
  const header = h("div", { class: "grid-head" });
  const status = h("div", { class: "grid-status" });

  const catList = new VList({
    rows: 12, cls: "col cats tall",
    render(c, i, el) { el.appendChild(h("div", { class: "cat-name" }, c.name)); },
    onFocus() { clearTimeout(catTimer); catTimer = setTimeout(showCategory, 250); },
  });
  const grid = new VList({
    rows: 2, cols: 6, cls: "grid",
    render(item, i, el) { posterCell(item, el); },
    onFocus(item, i) { status.textContent = (i + 1) + " / " + items.length; },
  });

  const el = h("div", { class: "screen browse" }, [
    h("div", { class: "topbar" }, [h("div", { class: "live-title" }, label), h("div", { class: "spacer" }), header]),
    catList.el,
    grid.el,
    status,
    h("div", { class: "hint" }, "OK: abrir  ·  Verde: ordenar  ·  CH+/CH−: avanzar página"),
  ]);

  function setCol(c) { col = c; catList.setActive(c === 0); grid.setActive(c === 1); }
  function drawHeader() { header.textContent = "Orden: " + SORTS[sort]; }

  async function load() {
    drawHeader();
    status.textContent = "Cargando categorías…";
    try {
      const cs = await categories(kind);
      cats = [{ id: "sort", name: "⇅ Ordenar: " + SORTS[sort] }, { id: "fav", name: "♥ Favoritos" }, { id: "all", name: "Todas" }].concat(cs);
      catList.setItems(cats, cs.length ? 3 : 2);
      setCol(0);
      showCategory();
    } catch (e) {
      status.textContent = e.message || "No se pudo cargar";
    }
  }

  async function showCategory() {
    const c = catList.current;
    if (!c || c.id === "sort") return;
    const my = ++token;
    status.textContent = "Cargando…";
    grid.setItems([], 0, "");
    try {
      let list;
      if (c.id === "fav") {
        const ids = Store.favs(kind);
        const all = await allItems(kind);
        list = ids.map((id) => all.find((x) => String(x.id) === id)).filter(Boolean);
      } else if (c.id === "all") list = await allItems(kind);
      else list = await itemsOf(kind, c.id);
      if (my !== token) return;
      items = c.id === "fav" ? list : sortItems(list, sort);
      grid.setItems(items, 0, c.id === "fav" ? "Aún no tienes favoritos. Ábrelos y marca ♥ Favorito." : "Esta categoría está vacía");
      status.textContent = items.length ? "1 / " + items.length : "";
    } catch (e) {
      if (my === token) status.textContent = e.message || "No se pudo cargar";
    }
  }

  function cycleSort() {
    sort = (sort + 1) % SORTS.length;
    Store.set("sort_" + kind, sort);
    cats[0] = { id: "sort", name: "⇅ Ordenar: " + SORTS[sort] };
    catList.refresh();
    drawHeader();
    toast("Orden: " + SORTS[sort]);
    const c = catList.current;
    if (c && c.id !== "fav" && c.id !== "sort") { items = sortItems(items, sort); grid.setItems(items, 0); }
  }

  return {
    el,
    name: "browse",
    onShow(first) { if (first) load(); else grid.refresh(); },
    onKey(k) {
      if (k === KEYS.GREEN) { cycleSort(); return true; }
      if (k === KEYS.BACK) { if (col === 1) { setCol(0); return true; } Router.pop(); return true; }
      if (col === 0) {
        if (k === KEYS.ENTER && catList.current && catList.current.id === "sort") { cycleSort(); return true; }
        if (k === KEYS.RIGHT || k === KEYS.ENTER) { if (catList.current && catList.current.id === "sort") return true; if (items.length) setCol(1); return true; }
        catList.key(k);
        return true;
      }
      if (k === KEYS.ENTER) { if (grid.current) openItem(grid.current); return true; }
      if (k === KEYS.LEFT && grid.index % grid.cols === 0) { setCol(0); return true; }
      if (k === KEYS.UP && grid.index < grid.cols) return true;
      grid.key(k);
      return true;
    },
  };
}
