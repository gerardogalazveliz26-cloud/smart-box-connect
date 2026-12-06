import * as store from "./store.js";
import * as act from "./activation.js";
import { config, loadConfig, syncClock, now, hasProxy } from "./net.js";
import { Xtream, normalizeServer, parseM3uLink } from "./xtream.js";
import { Player } from "./player.js";

const VERSION = "1.0.0";
const CHECK_EVERY = 3 * 60_000; // igual que la app Android
const POLL_ACTIVATE = 15_000;
const PAGE = 150;

const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

const state = {
  profile: null,
  xt: null,
  account: null,
  cats: [],
  streams: [],
  byId: new Map(),
  catNames: new Map(),
  cat: "all",
  query: "",
  view: [],
  shown: 0,
  playing: null,
  lastCheck: 0,
  pollTimer: null,
  epgTimer: null,
  loadToken: 0,
};

// ------------------------------------------------------------ utilidades

function show(id) {
  for (const s of document.querySelectorAll(".screen")) s.hidden = s.id !== id;
  if (id !== "activate") stopPolling();
  if (id !== "main") player.stop();
}

let toastTimer;
function toast(msg) {
  const t = $("toast");
  t.textContent = msg;
  t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.hidden = true; }, 2600);
}

function status(el, msg, kind = "") {
  el.textContent = msg || "";
  el.className = "status" + (kind ? " " + kind : "");
}

const fmtDate = (ms) => new Date(ms).toLocaleDateString("es-CL", { day: "numeric", month: "long", year: "numeric" });
const fmtTime = (ms) => new Date(ms).toLocaleTimeString("es-CL", { hour: "2-digit", minute: "2-digit" });

function waLink(text) {
  return config.whatsapp ? `https://wa.me/${config.whatsapp}?text=${encodeURIComponent(text)}` : null;
}

function setWa(a, text) {
  const url = waLink(text);
  a.hidden = !url;
  if (url) a.href = url;
}

const isIos = () => /iP(hone|ad|od)/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
const isStandalone = () => navigator.standalone === true || matchMedia("(display-mode: standalone)").matches;

// ------------------------------------------------------------ activación

function isExpired() {
  const a = store.get("activation");
  return !!(a && a.expires > 0 && now() > a.expires);
}

/** Consulta el panel y actualiza las listas. Devuelve "changed", "same", "revoked", "expired", "none" o "error". */
async function checkActivation() {
  state.lastCheck = Date.now();
  const before = store.get("activation");
  const r = await act.fetchActivation();
  if (r.status === "found") {
    if (r.payload.expires > 0 && now() > r.payload.expires) {
      act.revoke();
      store.set("expired", true);
      return "expired";
    }
    store.set("expired", false);
    if (before && before.updated === r.payload.updated && store.profiles().some((p) => p.remote)) return "same";
    return act.apply(r.payload) ? "changed" : "none";
  }
  if (r.status === "none") {
    const had = store.profiles().some((p) => p.remote) || !!before;
    if (had) act.revoke();
    store.set("expired", false);
    return had ? "revoked" : "none";
  }
  if (isExpired()) {
    act.revoke();
    store.set("expired", true);
    return "expired";
  }
  return "error";
}

function renderActivate() {
  const code = act.display();
  $("codeBox").textContent = code;
  setWa($("waCode"), `Hola, quiero activar NexumID IPTV. Mi código es ${code}`);
  const hint = $("installHint");
  if (isIos() && !isStandalone()) {
    hint.hidden = false;
    hint.textContent = "Para usarla como app en el iPhone: toca Compartir y luego «Agregar a inicio». Hazlo antes de activar: la app de la pantalla de inicio tiene su propio código.";
  } else {
    hint.hidden = true;
  }
}

function showActivate(msg) {
  show("activate");
  renderActivate();
  status($("actStatus"), msg || "Esperando la activación…");
  startPolling();
}

function startPolling() {
  stopPolling();
  state.pollTimer = setInterval(async () => {
    if (document.hidden) return;
    const r = await checkActivation();
    if (r === "changed") enterApp();
    else if (r === "expired") showExpired();
  }, POLL_ACTIVATE);
}

function stopPolling() {
  clearInterval(state.pollTimer);
  state.pollTimer = null;
}

async function manualCheck(statusEl) {
  status(statusEl, "Buscando tu activación…");
  const r = await checkActivation();
  if (r === "changed" || r === "same") return enterApp();
  if (r === "expired") return showExpired();
  if (r === "error") status(statusEl, "No pudimos comprobar. Revisa tu conexión e inténtalo otra vez.", "error");
  else status(statusEl, "Todavía no está activado. Envía tu código a tu proveedor.", "");
}

function showExpired() {
  show("expired");
  const code = act.display();
  $("codeExpired").textContent = code;
  setWa($("waExpired"), `Hola, quiero renovar NexumID IPTV. Mi código es ${code}`);
}

// ------------------------------------------------------------ inicio de sesión manual

let loginBack = "activate";

function showLogin(back) {
  loginBack = back;
  $("loginForm").reset();
  status($("loginStatus"), "");
  show("login");
}

async function onLogin(e) {
  e.preventDefault();
  const f = new FormData(e.target);
  let server = String(f.get("server") || "").trim();
  let user = String(f.get("user") || "").trim();
  let pass = String(f.get("pass") || "").trim();
  const m = parseM3uLink(server);
  if (m) ({ server, user, pass } = m);
  const base = normalizeServer(server);
  const st = $("loginStatus");
  if (!base) return status(st, "Escribe la dirección del servidor", "error");
  if (!user || !pass) return status(st, "Faltan el usuario o la contraseña", "error");
  const btn = e.target.querySelector("[type=submit]");
  btn.disabled = true;
  status(st, "Conectando…");
  const profile = { name: String(f.get("name") || "").trim() || user, server: base, user, pass };
  try {
    await new Xtream(profile).login();
    store.addManualProfile(profile);
    enterApp();
  } catch (err) {
    status(st, err.message, "error");
  } finally {
    btn.disabled = false;
  }
}

// ------------------------------------------------------------ app principal

function enterApp() {
  if (store.get("expired")) return showExpired();
  const p = store.currentProfile();
  if (!p) return showActivate();
  show("main");
  renderBanner();
  loadProfile(p);
}

function renderBanner() {
  const parts = [];
  const a = store.get("activation");
  if (a && a.message) parts.push(a.message);
  if (a && a.expires > 0) {
    const days = Math.ceil((a.expires - now()) / 86_400_000);
    if (days <= 5) parts.push(`Tu servicio vence ${days <= 1 ? "pronto" : `en ${days} días`} (${fmtDate(a.expires)}).`);
  }
  if (!hasProxy()) parts.push("Falta configurar el proxy: es posible que los canales no carguen.");
  const b = $("banner");
  b.textContent = parts.join(" · ");
  b.hidden = !parts.length;
}

async function loadProfile(p) {
  const token = ++state.loadToken;
  player.stop();
  state.profile = p;
  state.playing = null;
  state.streams = [];
  state.byId = new Map();
  $("playerPanel").classList.add("idle");
  $("profileBtn").textContent = p.name;
  $("profileBtn").hidden = store.profiles().length < 2;
  $("cats").innerHTML = "";
  $("list").innerHTML = "";
  resetNow();
  status($("listStatus"), "Cargando canales…");
  try {
    state.xt = new Xtream(p);
    state.account = await state.xt.login();
    if (token !== state.loadToken) return;
    const [cats, streams] = await Promise.all([state.xt.liveCategories(), state.xt.liveStreams()]);
    if (token !== state.loadToken) return;
    state.cats = cats;
    state.streams = streams;
    state.byId = new Map(streams.map((s) => [s.id, s]));
    state.catNames = new Map(cats.map((c) => [c.id, c.name]));
    if (state.account.status && state.account.status !== "Active") {
      const b = $("banner");
      b.textContent = `Tu cuenta figura como «${state.account.status}». Contacta a tu proveedor.`;
      b.hidden = false;
    }
    const saved = store.get("cat:" + store.profileId(p));
    const fav = store.favorites(p);
    state.cat = saved && (saved === "all" || saved === "fav" || saved === "rec" || state.catNames.has(saved)) ? saved : (fav.size ? "fav" : "all");
    state.query = "";
    $("search").value = "";
    renderCats();
    renderList();
  } catch (e) {
    if (token !== state.loadToken) return;
    const st = $("listStatus");
    st.innerHTML = "";
    st.className = "status error center-text";
    st.append(document.createTextNode(e.message + " "));
    const retry = document.createElement("button");
    retry.className = "link";
    retry.textContent = "Reintentar";
    retry.onclick = () => loadProfile(p);
    st.append(retry);
  }
}

function renderCats() {
  const nav = $("cats");
  const fav = store.favorites(state.profile);
  const items = [
    ["all", `Todos (${state.streams.length})`],
    ["fav", `★ Favoritos${fav.size ? ` (${fav.size})` : ""}`],
    ["rec", "Recientes"],
  ];
  const counts = new Map();
  for (const s of state.streams) counts.set(s.cat, (counts.get(s.cat) || 0) + 1);
  for (const c of state.cats) if (counts.get(c.id)) items.push([c.id, c.name]);
  nav.innerHTML = items.map(([id, name]) =>
    `<button type="button" class="chip${id === state.cat ? " active" : ""}" data-cat="${esc(id)}">${esc(name)}</button>`).join("");
  const active = nav.querySelector(".active");
  if (active) active.scrollIntoView({ block: "nearest", inline: "center" });
}

function computeView() {
  const p = state.profile;
  let list;
  if (state.cat === "fav") {
    const fav = store.favorites(p);
    list = state.streams.filter((s) => fav.has(s.id));
  } else if (state.cat === "rec") {
    list = store.recents(p).map((id) => state.byId.get(id)).filter(Boolean);
  } else if (state.cat === "all") {
    list = state.streams;
  } else {
    list = state.streams.filter((s) => s.cat === state.cat);
  }
  const q = state.query.trim().toLowerCase();
  if (q) {
    const pool = state.cat === "all" ? state.streams : list;
    list = pool.filter((s) => s.name.toLowerCase().includes(q) || String(s.num) === q);
  }
  return list;
}

let moreObserver = null;

function renderList() {
  state.view = computeView();
  state.shown = 0;
  const ul = $("list");
  ul.innerHTML = "";
  ul.scrollTop = 0;
  if (!state.view.length) {
    const empty = state.cat === "fav" ? "Aún no tienes favoritos. Toca ★ en un canal para agregarlo."
      : state.cat === "rec" ? "Aquí aparecen los últimos canales que viste."
      : state.query ? "No hay canales con ese nombre." : "Esta categoría no tiene canales.";
    status($("listStatus"), empty);
    return;
  }
  status($("listStatus"), "");
  renderMore();
}

function renderMore() {
  const ul = $("list");
  const old = ul.querySelector(".more");
  if (old) old.remove();
  const fav = store.favorites(state.profile);
  const end = Math.min(state.view.length, state.shown + PAGE);
  const html = [];
  for (let i = state.shown; i < end; i++) {
    const s = state.view[i];
    html.push(`<li class="ch${s.id === state.playing ? " playing" : ""}" data-id="${s.id}" tabindex="0">` +
      `<span class="num">${s.num}</span>` +
      `<span class="logo-box">${s.logo ? `<img loading="lazy" referrerpolicy="no-referrer" alt="" src="${esc(s.logo)}" onerror="this.remove()">` : ""}</span>` +
      `<span class="name">${esc(s.name)}</span>` +
      `${fav.has(s.id) ? '<span class="fav">★</span>' : ""}</li>`);
  }
  ul.insertAdjacentHTML("beforeend", html.join(""));
  state.shown = end;
  if (state.shown < state.view.length) {
    const more = document.createElement("li");
    more.className = "more";
    ul.append(more);
    if (!moreObserver) {
      moreObserver = new IntersectionObserver((entries) => {
        if (entries.some((e) => e.isIntersecting)) renderMore();
      }, { root: ul, rootMargin: "600px" });
    }
    moreObserver.disconnect();
    moreObserver.observe(more);
  }
}

// ------------------------------------------------------------ reproducción

const player = new Player($("video"), { onState: onPlayerState });

function onPlayerState(st, detail) {
  const box = $("videoState");
  box.classList.remove("tap");
  box.onclick = null;
  switch (st) {
    case "loading": box.hidden = false; box.textContent = "Conectando…"; break;
    case "buffering": box.hidden = false; box.textContent = "Cargando…"; break;
    case "reconnecting": box.hidden = false; box.textContent = detail; break;
    case "tap":
      box.hidden = false;
      box.textContent = "▶ Toca para ver";
      box.classList.add("tap");
      box.onclick = () => { $("video").play(); box.hidden = true; };
      break;
    case "error":
      box.hidden = false;
      box.classList.add("tap");
      box.textContent = `${detail}. Toca para reintentar.`;
      box.onclick = () => state.playing && play(state.playing);
      break;
    default: box.hidden = true;
  }
}

function resetNow() {
  $("nowName").textContent = "Elige un canal";
  $("nowCat").textContent = "";
  $("nowLogo").removeAttribute("src");
  $("epg").innerHTML = "";
  $("favBtn").hidden = true;
  clearInterval(state.epgTimer);
}

function play(id) {
  const s = state.byId.get(id);
  if (!s) return;
  state.playing = id;
  $("playerPanel").classList.remove("idle");
  for (const li of $("list").querySelectorAll(".ch.playing")) li.classList.remove("playing");
  const li = $("list").querySelector(`.ch[data-id="${id}"]`);
  if (li) li.classList.add("playing");
  $("nowName").textContent = `${s.num}. ${s.name}`;
  $("nowCat").textContent = state.catNames.get(s.cat) || "";
  if (s.logo) $("nowLogo").src = s.logo; else $("nowLogo").removeAttribute("src");
  updateFavBtn();
  store.pushRecent(state.profile, id);
  store.set("last:" + store.profileId(state.profile), id);
  player.play({ xtream: state.xt, id, formats: state.account && state.account.formats });
  loadEpg(s);
  clearInterval(state.epgTimer);
  state.epgTimer = setInterval(() => state.playing === id && loadEpg(s), 60_000);
}

async function loadEpg(s) {
  const box = $("epg");
  try {
    const list = (await state.xt.shortEpg(s.id, 4)).filter((e) => e.end > now());
    if (state.playing !== s.id) return;
    if (!list.length) { box.innerHTML = '<span class="dim">Sin guía de programación</span>'; return; }
    const [cur, next] = list;
    const pct = Math.max(0, Math.min(100, ((now() - cur.start) / (cur.end - cur.start)) * 100));
    box.innerHTML =
      `<div class="prog"><time>${fmtTime(cur.start)}</time><span><strong>${esc(cur.title)}</strong></span></div>` +
      `<div class="bar"><i style="width:${pct.toFixed(1)}%"></i></div>` +
      (next ? `<div class="prog dim"><time>${fmtTime(next.start)}</time><span>${esc(next.title)}</span></div>` : "");
  } catch (e) {
    if (state.playing === s.id) box.innerHTML = "";
  }
}

function zap(step) {
  const view = state.view.length ? state.view : state.streams;
  if (!view.length) return;
  let i = view.findIndex((s) => s.id === state.playing);
  i = i < 0 ? 0 : (i + step + view.length) % view.length;
  play(view[i].id);
}

function updateFavBtn() {
  const b = $("favBtn");
  const on = state.playing != null && store.favorites(state.profile).has(state.playing);
  b.hidden = state.playing == null;
  b.classList.toggle("on", on);
  b.setAttribute("aria-pressed", String(on));
}

// ------------------------------------------------------------ ajustes y listas

function renderProfiles(ul, onPick, withRemove) {
  const cur = state.profile && store.profileId(state.profile);
  ul.innerHTML = "";
  for (const p of store.profiles()) {
    const li = document.createElement("li");
    const b = document.createElement("button");
    b.type = "button";
    b.className = "btn pick" + (store.profileId(p) === cur ? " active" : "");
    b.innerHTML = `${esc(p.name)}<span class="tag">${p.remote ? "del proveedor" : "propia"}</span>`;
    b.onclick = () => onPick(p);
    li.append(b);
    if (withRemove && !p.remote) {
      const x = document.createElement("button");
      x.type = "button";
      x.className = "icon-btn";
      x.setAttribute("aria-label", "Quitar lista");
      x.textContent = "✕";
      x.onclick = () => {
        if (!confirm(`¿Quitar la lista «${p.name}»?`)) return;
        store.removeProfile(p);
        if (store.profileId(p) === cur) {
          $("settings").close();
          enterApp();
        } else {
          renderProfiles(ul, onPick, withRemove);
        }
      };
      li.append(x);
    }
    ul.append(li);
  }
}

function pickProfile(p) {
  store.setCurrent(p);
  $("settings").close();
  $("profilePicker").close();
  enterApp();
}

function openSettings() {
  $("setCode").textContent = act.display();
  const a = state.account;
  $("setAccount").textContent = a ? `${a.username}${a.isTrial ? " (prueba)" : ""}` : "—";
  const actInfo = store.get("activation");
  const exp = actInfo && actInfo.expires > 0 ? actInfo.expires : a && a.expDate;
  $("setExpires").textContent = exp ? fmtDate(exp) : "Sin vencimiento";
  $("setCons").textContent = a && a.maxCons ? `${a.activeCons} de ${a.maxCons} en uso` : "—";
  $("proxyInput").value = store.get("proxyOverride") || "";
  $("version").textContent = VERSION;
  renderProfiles($("setProfiles"), pickProfile, true);
  $("settings").showModal();
}

// ------------------------------------------------------------ eventos

function bind() {
  $("codeBox").onclick = async () => {
    try {
      await navigator.clipboard.writeText(act.display());
      toast("Código copiado");
    } catch (e) {
      toast(act.display());
    }
  };
  $("checkNow").onclick = () => manualCheck($("actStatus"));
  $("checkExpired").onclick = async () => {
    const r = await checkActivation();
    if (r === "changed" || r === "same") enterApp();
    else toast(r === "error" ? "Sin conexión. Inténtalo otra vez." : "Todavía no se renueva.");
  };
  $("haveCode").onclick = () => {
    $("codeForm").hidden = !$("codeForm").hidden;
    if (!$("codeForm").hidden) $("codeForm").querySelector("input").focus();
  };
  $("codeForm").onsubmit = (e) => {
    e.preventDefault();
    const input = e.target.querySelector("input");
    if (!act.setCode(input.value)) return toast("Ese código no es válido");
    input.value = "";
    e.target.hidden = true;
    renderActivate();
    manualCheck($("actStatus"));
  };
  for (const b of document.querySelectorAll("[data-go]")) {
    b.addEventListener("click", () => {
      if (b.dataset.go === "login") showLogin("activate");
      else if (loginBack === "main" && store.currentProfile()) enterApp();
      else showActivate();
    });
  }
  $("loginForm").onsubmit = onLogin;

  $("cats").onclick = (e) => {
    const b = e.target.closest("[data-cat]");
    if (!b) return;
    state.cat = b.dataset.cat;
    store.set("cat:" + store.profileId(state.profile), state.cat);
    for (const c of $("cats").querySelectorAll(".chip")) c.classList.toggle("active", c === b);
    renderList();
  };
  let searchTimer;
  $("search").oninput = (e) => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => { state.query = e.target.value; renderList(); }, 180);
  };
  $("list").onclick = (e) => {
    const li = e.target.closest(".ch");
    if (li) play(Number(li.dataset.id));
  };
  $("list").onkeydown = (e) => {
    const li = e.target.closest(".ch");
    if (!li) return;
    if (e.key === "Enter" || e.key === " ") { e.preventDefault(); play(Number(li.dataset.id)); }
    else if (e.key === "ArrowDown" && li.nextElementSibling) { e.preventDefault(); li.nextElementSibling.focus(); }
    else if (e.key === "ArrowUp" && li.previousElementSibling) { e.preventDefault(); li.previousElementSibling.focus(); }
  };
  $("nowLogo").onerror = () => $("nowLogo").removeAttribute("src");

  $("prevBtn").onclick = () => zap(-1);
  $("nextBtn").onclick = () => zap(1);
  $("favBtn").onclick = () => {
    if (state.playing == null) return;
    const on = store.toggleFavorite(state.profile, state.playing);
    toast(on ? "Agregado a favoritos" : "Quitado de favoritos");
    updateFavBtn();
    renderCats();
    if (state.cat === "fav") renderList();
    else {
      const li = $("list").querySelector(`.ch[data-id="${state.playing}"]`);
      if (li) {
        const star = li.querySelector(".fav");
        if (on && !star) li.insertAdjacentHTML("beforeend", '<span class="fav">★</span>');
        if (!on && star) star.remove();
      }
    }
  };
  document.addEventListener("keydown", (e) => {
    if ($("main").hidden || /INPUT|TEXTAREA/.test(e.target.tagName) || document.querySelector("dialog[open]")) return;
    if (e.key === "PageUp" || e.key === "ChannelUp" || e.key === "+") { e.preventDefault(); zap(1); }
    if (e.key === "PageDown" || e.key === "ChannelDown" || e.key === "-") { e.preventDefault(); zap(-1); }
  });

  $("settingsBtn").onclick = openSettings;
  $("profileBtn").onclick = () => {
    renderProfiles($("pickList"), pickProfile, false);
    $("profilePicker").showModal();
  };
  $("addList").onclick = () => { $("settings").close(); showLogin("main"); };
  $("reloadBtn").onclick = () => { $("settings").close(); state.profile && loadProfile(state.profile); };
  $("checkActivation").onclick = async () => {
    $("settings").close();
    toast("Buscando cambios…");
    await periodicCheck(true);
    if (!$("main").hidden) toast("Listo");
  };
  $("saveProxy").onclick = () => {
    const v = $("proxyInput").value.trim();
    if (v && !/^https:\/\//i.test(v)) return toast("El proxy debe empezar con https://");
    store.set("proxyOverride", v || null);
    location.reload();
  };

  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) periodicCheck(false);
  });
  setInterval(() => periodicCheck(false), 60_000);
}

/** Revisión periódica mientras se usa la app (baja, cambios o vencimiento). */
async function periodicCheck(force) {
  if ($("main").hidden) return;
  if (!force && Date.now() - state.lastCheck < CHECK_EVERY) return;
  if (!store.get("activation") && !store.profiles().some((p) => p.remote)) {
    if (force) await checkActivation();
    if (store.profiles().some((p) => p.remote)) enterApp();
    return;
  }
  const r = await checkActivation();
  if (r === "expired") return showExpired();
  if (r === "revoked") {
    toast("Este equipo fue desactivado por tu proveedor");
    return store.currentProfile() ? enterApp() : showActivate();
  }
  if (r === "changed") {
    const cur = store.currentProfile();
    renderBanner();
    if (!cur || !state.profile || store.profileId(cur) !== store.profileId(state.profile)) enterApp();
  }
}

// ------------------------------------------------------------ arranque

async function boot() {
  store.persist();
  bind();
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
  await loadConfig();
  await syncClock();
  act.code(); // genera el código del equipo la primera vez
  const r = await checkActivation();
  if (r === "expired" || store.get("expired")) return showExpired();
  if (store.currentProfile()) return enterApp();
  showActivate(r === "revoked" ? "Este equipo fue desactivado por tu proveedor." : null);
}

boot();
