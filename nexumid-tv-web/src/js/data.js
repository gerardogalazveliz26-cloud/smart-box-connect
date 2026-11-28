// Datos de la lista activa en memoria (se descargan una vez por sesión).

import { Store } from "./store.js";
import { Xtream, isAdult } from "./xtream.js";

let cache = null;

function fresh() {
  const p = Store.current;
  return {
    key: Store.key() + "|" + (p ? p.pass : ""),
    api: p ? new Xtream(p.server, p.user, p.pass) : null,
    cats: {},
    lists: {},
    all: {},
    account: null,
  };
}

export function data() {
  const p = Store.current;
  const key = Store.key() + "|" + (p ? p.pass : "");
  if (!cache || cache.key !== key) cache = fresh();
  return cache;
}

export function resetData() { cache = null; }

export function api() { return data().api; }

function once(store, k, fn) {
  if (!store[k]) {
    store[k] = fn().catch((e) => { delete store[k]; throw e; });
  }
  return store[k];
}

/** Categorías visibles (sin adultos si el control parental está activado). */
export async function categories(kind) {
  const d = data();
  const list = await once(d.cats, kind, () => d.api.categories(kind));
  return Store.hideAdult ? list.filter((c) => !isAdult(c.name)) : list;
}

async function adultIds(kind) {
  const d = data();
  const list = await once(d.cats, kind, () => d.api.categories(kind));
  const s = {};
  list.forEach((c) => { if (isAdult(c.name)) s[c.id] = true; });
  return s;
}

/** Todos los elementos (canales, películas o series) de la lista. */
export async function allItems(kind) {
  const d = data();
  const fn = { live: () => d.api.live(), vod: () => d.api.vod(), series: () => d.api.series() }[kind];
  const list = await once(d.all, kind, fn);
  if (!Store.hideAdult) return list;
  const bad = await adultIds(kind);
  return list.filter((x) => !bad[x.cat] && !isAdult(x.name));
}

/** Elementos de una categoría; usa la lista completa si ya está cargada. */
export async function itemsOf(kind, catId) {
  const d = data();
  if (d.all[kind]) {
    const all = await allItems(kind);
    return all.filter((x) => x.cat === catId);
  }
  const fn = { live: () => d.api.live(catId), vod: () => d.api.vod(catId), series: () => d.api.series(catId) }[kind];
  return once(d.lists, kind + ":" + catId, fn);
}

export async function account() {
  const d = data();
  if (!d.account) d.account = d.api.login().catch((e) => { d.account = null; throw e; });
  return d.account;
}

export function sortItems(list, mode) {
  const a = list.slice();
  if (mode === 1) a.sort((x, y) => x.name.localeCompare(y.name));
  else if (mode === 2) a.sort((x, y) => y.rating - x.rating);
  else a.sort((x, y) => y.added - x.added);
  return a;
}

export const SORTS = ["Recientes", "A-Z", "Puntuación"];
