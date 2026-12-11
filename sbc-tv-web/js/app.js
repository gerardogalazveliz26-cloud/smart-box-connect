// SBC TV Web: las mismas listas del panel que la app Android, para iPhone (Safari) y navegadores.
import { listasDelPanel, configuracion, archivo } from "./panel.js";

const $ = (id) => document.getElementById(id);
const CLAVE_ADULTOS = "1234"; // la misma del apartado +18 de la app Android
const ADULTO = /\b(adult\w*|xxx|porn\w*|erotic\w*|erotik\w*|playboy|venus|brazzers|hustler|penthouse|dorcel|redlight|sextreme|sexy|sex|hot ?xxx|18 ?plus)\b/;

let PROXY = "";
let canales = [];
let filtro = { cat: "Todos", texto: "" };
let actual = null;
let hls = null;
let adultosAbierto = false;

const store = {
  get(k, d) { try { const v = JSON.parse(localStorage.getItem("sbc_" + k)); return v ?? d; } catch { return d; } },
  set(k, v) { try { localStorage.setItem("sbc_" + k, JSON.stringify(v)); } catch {} },
};
let favoritos = new Set(store.get("favs", []));
let recientes = store.get("recientes", []);

/* ---------- utilidades ---------- */

const normal = (s) => (s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().replace(/[^a-z0-9+]+/g, " ").trim();
const claveNombre = (n) => (n || "").replace(/[Ⓐ-ⓩ]/g, "").normalize("NFD").replace(/[^A-Za-z0-9]/g, "").toLowerCase();
const esAdulto = (nombre, grupo) => ADULTO.test(normal(nombre)) || ADULTO.test(normal(grupo)) || /\+18|18\+/.test(grupo || "");
const conProxy = (u) => `${PROXY}/p?u=${encodeURIComponent(u)}`;

function toast(msg) {
  const t = $("toast");
  t.textContent = msg; t.hidden = false;
  clearTimeout(toast.t); toast.t = setTimeout(() => (t.hidden = true), 3200);
}

/** Dirección que el navegador puede reproducir, o null. */
function reproducible(url) {
  let u;
  try { u = new URL(url); } catch { return null; }
  if (/youtube\.com|youtu\.be/i.test(u.hostname)) return null;
  // Canal de cuenta Xtream (…/usuario/clave/123.ts o sin extensión): se pide en HLS.
  const xt = u.pathname.match(/^(.*\/(?:live\/)?[^/]+\/[^/]+\/\d+)(\.ts)?$/);
  if (xt && (xt[2] || !/\.\w{2,4}$/.test(u.pathname))) { u.pathname = xt[1] + ".m3u8"; url = u.href; }
  else if (/\.ts$/i.test(u.pathname)) return null; // el iPhone no reproduce .ts sueltos
  if (u.protocol === "https:") return url;
  if (u.protocol === "http:" && PROXY) return conProxy(url);
  return null; // http sin proxy: Safari lo bloquea
}

/* ---------- logos (igual que Logos.kt de la app Android) ---------- */

let indiceLogos = {};
const LOGO_SBC = "img/logo-canal.webp";

async function cargarIndiceLogos() {
  try { indiceLogos = await fetch("../sbc-tv-android/app/src/main/assets/logos.json").then((r) => r.json()); } catch {}
}

/** «CL | Canal 13 HD» → «canal13», igual que la app. */
function claveLogo(nombre) {
  let s = (nombre || "").replace(/[\u24B6-\u24E9]/g, "").replace(/\s+/g, " ").trim().toLowerCase();
  s = s.replace(/^\s*[\[(]?[a-z]{2,3}[\])]?\s*[:|\-]\s*/, "");
  s = s.replace(/\(.*?\)|\[.*?\]/g, "");
  s = s.replace(/\b(hd|fhd|uhd|sd|4k|hevc|h265|h264|1080p?|720p?|480p?|backup|alt|latino|latam)\b/g, "");
  return s.normalize("NFD").replace(/[^a-z0-9]/g, "");
}

function logoPorNombre(nombre) {
  const k = claveLogo(nombre);
  if (k.length < 2) return null;
  const sin = (t, suf) => (t.endsWith(suf) ? t.slice(0, -suf.length) : t);
  const variantes = [k, sin(k, "channel"), sin(k, "tv"), sin(k, "television"), k + "tv", k + "channel",
    k.startsWith("canal") ? k.slice(5) : k, "canal" + k, k.replace(/\d+$/, "")];
  for (const v of variantes) if (v.length >= 2 && indiceLogos[v]) return indiceLogos[v];
  return null;
}

/** La misma imagen puesta a 25 o más canales distintos es «de relleno»: se busca la correcta por nombre. */
function sinRelleno(lista) {
  const nombres = new Map();
  for (const c of lista) if (c.logo) { if (!nombres.has(c.logo)) nombres.set(c.logo, new Set()); nombres.get(c.logo).add(claveLogo(c.nombre)); }
  const relleno = new Set([...nombres].filter(([, n]) => n.size >= 25).map(([l]) => l));
  for (const c of lista) if (relleno.has(c.logo)) c.logo = "";
}

/** Direcciones a probar: por el proxy de imágenes wsrv.nl (sirve también logos http) y luego directo. */
function candidatosLogo(c) {
  const urls = [c.logo, logoPorNombre(c.nombre)].filter(Boolean);
  const out = [];
  for (const u of [...new Set(urls)]) {
    out.push(`https://wsrv.nl/?url=${encodeURIComponent(u)}&w=104&h=80&fit=contain&output=webp`);
    if (/^https:/i.test(u)) out.push(u);
  }
  return out;
}

/* ---------- listas ---------- */

function parsearM3U(texto, lista, adultaPorNombre) {
  const out = [];
  let info = null;
  for (const linea of texto.split(/\r?\n/)) {
    const l = linea.trim();
    if (!l) continue;
    if (l.startsWith("#EXTINF")) {
      const attr = (n) => (l.match(new RegExp(n + '="([^"]*)"', "i")) || [])[1] || "";
      const nombre = l.slice(l.lastIndexOf(",") + 1).replace(/[Ⓐ-ⓩ]/g, "").trim();
      info = { nombre, logo: attr("tvg-logo"), grupo: attr("group-title") };
    } else if (!l.startsWith("#")) {
      if (info && info.nombre) {
        const url = reproducible(l);
        if (url) {
          const adulto = adultaPorNombre || esAdulto(info.nombre, info.grupo);
          out.push({ nombre: info.nombre, logo: /^https?:/i.test(info.logo) ? info.logo.trim().replace(/ /g, "%20") : "", grupo: adulto ? "Adultos +18" : (info.grupo || "Variados").trim(), url, lista });
        }
      }
      info = null;
    }
  }
  return out;
}

async function textoDeLista(url) {
  if (/^archivo:/i.test(url)) return archivo(url.slice(8));
  let u = url;
  // Cuenta Xtream completa (get.php): pedimos la lista en HLS.
  if (/get\.php/i.test(u)) u = u.replace(/([?&]output=)[^&]*/i, "$1m3u8") + (/[?&]output=/i.test(u) ? "" : "&output=m3u8");
  if (/^http:/i.test(u)) {
    if (!PROXY) throw new Error("necesita proxy");
    u = conProxy(u);
  }
  const r = await fetch(u);
  if (!r.ok) throw new Error("HTTP " + r.status);
  return r.text();
}

async function cargar() {
  $("estado").textContent = "Cargando tus listas…";
  try {
    const cfg = await fetch("config.json", { cache: "no-store" }).then((r) => r.json()).catch(() => ({}));
    PROXY = String(store.get("proxy", "") || cfg.proxy || "").replace(/\/+$/, "");
    const [listas, panelCfg] = await Promise.all([listasDelPanel(), configuracion(), cargarIndiceLogos()]);
    const excluir = new Set((panelCfg.excluir || []).map(claveNombre));
    const resultados = await Promise.allSettled(listas.map(async (l) =>
      parsearM3U(await textoDeLista(l.url), l.nombre, /xxx|adult|\+18/i.test(l.nombre))));
    const vistos = new Set();
    const sinCargar = [];
    canales = [];
    resultados.forEach((r, i) => {
      if (r.status !== "fulfilled") { sinCargar.push(listas[i].nombre); return; }
      for (const c of r.value) {
        if (vistos.has(c.url) || excluir.has(claveNombre(c.nombre))) continue;
        vistos.add(c.url); canales.push(c);
      }
    });
    sinRelleno(canales);
    const col = new Intl.Collator("es", { sensitivity: "base" });
    canales.sort((a, b) => col.compare(a.nombre, b.nombre));
    canales.forEach((c, i) => (c.numero = i + 1));
    $("estado").textContent = "";
    if (sinCargar.length) console.warn("Listas sin cargar:", sinCargar.join(", "));
    if (!canales.length) $("estado").textContent = "No hay canales disponibles por ahora.";
    pintarCategorias(); pintar();
  } catch (e) {
    $("estado").textContent = "No se pudieron cargar las listas. Revisa tu conexión y vuelve a abrir la app.";
  }
}

/* ---------- interfaz ---------- */

function categorias() {
  const cont = new Map();
  for (const c of canales) cont.set(c.grupo, (cont.get(c.grupo) || 0) + 1);
  const grupos = [...cont.keys()].filter((g) => g !== "Adultos +18").sort((a, b) => a.localeCompare(b, "es"));
  const fijas = ["Todos", "Favoritos", "Recientes"];
  return [...fijas, ...grupos, ...(cont.has("Adultos +18") ? ["Adultos +18"] : [])];
}

function pintarCategorias() {
  const box = $("categorias");
  box.replaceChildren(...categorias().map((cat) => {
    const b = document.createElement("button");
    b.type = "button"; b.className = "chip" + (cat === filtro.cat ? " activa" : "");
    b.textContent = cat === "Adultos +18" ? "🔒 +18" : cat;
    b.onclick = () => elegirCategoria(cat);
    return b;
  }));
}

function elegirCategoria(cat) {
  if (cat === "Adultos +18" && !adultosAbierto) {
    const pin = prompt("Clave del apartado +18");
    if (pin !== CLAVE_ADULTOS) { if (pin !== null) toast("Clave incorrecta"); return; }
    adultosAbierto = true;
  }
  if (cat !== "Adultos +18") adultosAbierto = false;
  filtro.cat = cat; pintarCategorias(); pintar();
}

function visibles() {
  const t = normal(filtro.texto);
  let lista;
  const sinAdultos = (c) => c && c.grupo !== "Adultos +18";
  if (filtro.cat === "Favoritos") lista = canales.filter((c) => favoritos.has(c.url) && sinAdultos(c));
  else if (filtro.cat === "Recientes") lista = recientes.map((u) => canales.find((c) => c.url === u)).filter(sinAdultos);
  else if (filtro.cat === "Adultos +18") lista = canales.filter((c) => c.grupo === "Adultos +18");
  else lista = canales.filter((c) => c.grupo !== "Adultos +18" && (filtro.cat === "Todos" || c.grupo === filtro.cat));
  return t ? lista.filter((c) => normal(c.nombre).includes(t)) : lista;
}

function pintar() {
  const lista = visibles();
  const box = $("canales");
  const frag = document.createDocumentFragment();
  for (const c of lista.slice(0, 600)) {
    const b = document.createElement("button");
    b.type = "button"; b.className = "canal";
    const logo = document.createElement("span"); logo.className = "logo";
    const img = new Image(); img.loading = "lazy"; img.decoding = "async"; img.alt = "";
    const intentos = candidatosLogo(c);
    const siguiente = () => { const u = intentos.shift(); if (u) img.src = u; else { img.onerror = null; img.src = LOGO_SBC; img.className = "propio"; } };
    img.onerror = siguiente; siguiente();
    logo.append(img);
    const txt = document.createElement("span"); txt.className = "txt";
    txt.innerHTML = `<b></b><small></small>`;
    txt.firstChild.textContent = c.nombre;
    txt.lastChild.textContent = `${c.numero} · ${c.grupo}`;
    b.append(logo, txt);
    if (favoritos.has(c.url)) { const s = document.createElement("span"); s.className = "fav"; s.textContent = "★"; b.append(s); }
    b.onclick = () => abrir(c);
    frag.append(b);
  }
  box.replaceChildren(frag);
  $("vacio").hidden = lista.length > 0 || !canales.length;
  $("contador").textContent = canales.length ? `${lista.length} canales` : "";
}

/* ---------- reproductor ---------- */

function abrir(c) {
  actual = c;
  recientes = [c.url, ...recientes.filter((u) => u !== c.url)].slice(0, 30);
  store.set("recientes", recientes);
  $("pTitulo").textContent = c.nombre;
  $("pInfo").textContent = `${c.numero} · ${c.grupo}`;
  $("pFav").textContent = favoritos.has(c.url) ? "★" : "☆";
  $("pError").hidden = true;
  $("reproductor").hidden = false;
  document.body.classList.add("viendo");
  reproducir(c.url);
}

function reproducir(url) {
  const v = $("video");
  if (hls) { hls.destroy(); hls = null; }
  if (v.canPlayType("application/vnd.apple.mpegurl")) {
    v.src = url; // iPhone, iPad y Safari: HLS nativo (con AirPlay)
  } else if (window.Hls && Hls.isSupported()) {
    hls = new Hls({ enableWorker: true, lowLatencyMode: false });
    hls.on(Hls.Events.ERROR, (_, d) => { if (d.fatal) mostrarError(); });
    hls.loadSource(url); hls.attachMedia(v);
  } else {
    v.src = url;
  }
  v.play().catch(() => {});
}

function mostrarError() {
  $("pError").hidden = false;
}

function cerrar() {
  const v = $("video");
  if (hls) { hls.destroy(); hls = null; }
  v.pause(); v.removeAttribute("src"); v.load();
  $("reproductor").hidden = true;
  document.body.classList.remove("viendo");
  actual = null; pintar();
}

function cambiar(paso) {
  const lista = visibles();
  if (!actual || !lista.length) return;
  const i = lista.findIndex((c) => c.url === actual.url);
  abrir(lista[(i + paso + lista.length) % lista.length]);
}

/* ---------- inicio ---------- */

function sugerirInstalar() {
  const ios = /iphone|ipad|ipod/i.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
  const instalada = navigator.standalone || matchMedia("(display-mode: standalone)").matches;
  if (ios && !instalada && !store.get("sinAviso", false)) $("instalar").hidden = false;
}

$("buscar").addEventListener("input", (e) => { filtro.texto = e.target.value; pintar(); });
$("pCerrar").onclick = cerrar;
$("pAnt").onclick = () => cambiar(-1);
$("pSig").onclick = () => cambiar(1);
$("pReintentar").onclick = () => { if (actual) { $("pError").hidden = true; reproducir(actual.url); } };
$("pFav").onclick = () => {
  if (!actual) return;
  favoritos.has(actual.url) ? favoritos.delete(actual.url) : favoritos.add(actual.url);
  store.set("favs", [...favoritos]);
  $("pFav").textContent = favoritos.has(actual.url) ? "★" : "☆";
};
$("video").addEventListener("error", mostrarError);
$("cerrarInstalar").onclick = () => { $("instalar").hidden = true; store.set("sinAviso", true); };
$("recargar").onclick = cargar;
document.addEventListener("keydown", (e) => {
  if ($("reproductor").hidden) return;
  if (e.key === "Escape" || e.key === "Backspace") { e.preventDefault(); cerrar(); }
  if (e.key === "ArrowLeft" || e.key === "PageDown") cambiar(-1);
  if (e.key === "ArrowRight" || e.key === "PageUp") cambiar(1);
});

if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js").catch(() => {});
sugerirInstalar();
cargar();
