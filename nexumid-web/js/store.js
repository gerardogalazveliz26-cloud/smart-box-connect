// Datos guardados en este navegador. En iPhone, la app instalada en la pantalla de inicio
// tiene su propio almacenamiento, distinto del de Safari.

const PREFIX = "nexumid.";

export function get(key, def = null) {
  try {
    const v = localStorage.getItem(PREFIX + key);
    return v == null ? def : JSON.parse(v);
  } catch (e) {
    return def;
  }
}

export function set(key, value) {
  try {
    if (value == null) localStorage.removeItem(PREFIX + key);
    else localStorage.setItem(PREFIX + key, JSON.stringify(value));
  } catch (e) { /* almacenamiento lleno o bloqueado */ }
}

/** Pide al navegador que no borre los datos por falta de espacio. */
export function persist() {
  try { navigator.storage && navigator.storage.persist && navigator.storage.persist(); } catch (e) { /* sin soporte */ }
}

// ---------------- listas (perfiles)

export const profileId = (p) => `${p.server}|${p.user}`;

export function profiles() { return get("profiles", []); }

export function currentProfile() {
  const list = profiles();
  const id = get("current");
  return list.find((p) => profileId(p) === id) || list[0] || null;
}

export function setCurrent(p) { set("current", p ? profileId(p) : null); }

export function addManualProfile(p) {
  const list = profiles().filter((x) => profileId(x) !== profileId(p));
  list.push({ ...p, remote: false });
  set("profiles", list);
  setCurrent(p);
}

export function removeProfile(p) {
  set("profiles", profiles().filter((x) => profileId(x) !== profileId(p)));
  if (get("current") === profileId(p)) setCurrent(currentProfile());
}

/** Reemplaza las listas que vienen del panel y conserva las que el cliente cargó a mano. */
export function replaceRemoteProfiles(remote) {
  const manual = profiles().filter((p) => !p.remote);
  const ids = new Set(remote.map(profileId));
  set("profiles", [...remote.map((p) => ({ ...p, remote: true })), ...manual.filter((p) => !ids.has(profileId(p)))]);
  const cur = currentProfile();
  if (!cur || !profiles().some((p) => profileId(p) === profileId(cur))) setCurrent(profiles()[0] || null);
}

// ---------------- favoritos y recientes (por lista)

function keyFor(kind, p) { return `${kind}:${profileId(p)}`; }

export function favorites(p) { return new Set(get(keyFor("fav", p), [])); }

export function toggleFavorite(p, id) {
  const f = favorites(p);
  if (f.has(id)) f.delete(id); else f.add(id);
  set(keyFor("fav", p), [...f]);
  return f.has(id);
}

export function recents(p) { return get(keyFor("rec", p), []); }

export function pushRecent(p, id) {
  set(keyFor("rec", p), [id, ...recents(p).filter((x) => x !== id)].slice(0, 30));
}
