// Activación con código, inicio de sesión manual e inicio.

import qrcode from "qrcode-generator";
import { h, btn, Router, setFocus, simpleKeys, toast, loading, confirm, img, clock, fmtDate, VList } from "../ui.js";
import { KEYS, exitApp, appVersion } from "../platform.js";
import { Store } from "../store.js";
import { Xtream, parseM3uLink, normalizeServer } from "../xtream.js";
import { display, fetchActivation, applyActivation, isExpired } from "../activation.js";
import { account, resetData } from "../data.js";
import { LiveScreen } from "./live.js";
import { BrowseScreen } from "./browse.js";
import { SearchScreen } from "./search.js";
import { SettingsScreen } from "./settings.js";
import { openProgressItem } from "./detail.js";

export function whatsapp() { return String(Store.cfg.whatsapp || "56926097948").replace(/\D/g, ""); }

function qrSvg(text, size) {
  const q = qrcode(0, "M");
  q.addData(text);
  q.make();
  const n = q.getModuleCount();
  const cell = Math.max(2, Math.floor(size / (n + 4)));
  return q.createSvgTag({ cellSize: cell, margin: cell * 2, scalable: true });
}

// ---------------------------------------------------------------- activación

export function ActivationScreen(opts) {
  opts = opts || {};
  const code = display();
  const status = h("div", { class: "act-status" }, opts.expired ? "Tu servicio venció. Escríbenos para renovarlo." : "Esperando la activación…");
  const waText = "Hola, este es el código de mi equipo para NexumID IPTV: " + code;
  const qr = h("div", { class: "qr", html: qrSvg("https://wa.me/" + whatsapp() + "?text=" + encodeURIComponent(waText), 300) });
  const buttons = h("div", { class: "row" }, [
    btn("Ingresar con usuario y contraseña", () => Router.push(LoginScreen({ fromActivation: true })), "primary"),
    Store.profiles.length ? btn("Volver al inicio", () => Router.replace(HomeScreen())) : null,
  ]);
  const el = h("div", { class: "screen activation bgimg" }, [
    h("div", { class: "act-left" }, [img("img/brand_logo_full.png", "act-logo")]),
    h("div", { class: "act-right" }, [
      h("div", { class: "eyebrow" }, "ACTIVA TU EQUIPO"),
      h("div", { class: "act-title" }, "Envía este código a tu proveedor"),
      h("div", { class: "act-code" }, code),
      h("div", { class: "act-steps" }, [
        h("div", {}, "1. Escanea el código QR con tu celular para enviarlo por WhatsApp."),
        h("div", {}, "2. Tu proveedor carga tu lista desde su panel."),
        h("div", {}, "3. Esta pantalla se actualiza sola en unos segundos."),
      ]),
      h("div", { class: "act-qrrow" }, [qr, h("div", { class: "act-wait" }, [h("div", { class: "spinner small" }), status])]),
      buttons,
    ]),
  ]);

  let timer = 0, alive = false;
  const started = Date.now();
  async function poll() {
    if (!alive) return;
    const r = await fetchActivation();
    if (!alive) return;
    if (r.status === "found") {
      if (isExpired(r.payload.expires)) status.textContent = "Tu servicio venció. Escríbenos para renovarlo.";
      else if (applyActivation(r.payload)) {
        status.textContent = "¡Equipo activado!";
        toast("¡Listo! Tu lista fue cargada");
        resetData();
        alive = false;
        setTimeout(() => Router.replace(HomeScreen()), 800);
        return;
      } else status.textContent = "La activación no tiene una lista válida. Avísale a tu proveedor.";
    } else if (r.status === "notfound") status.textContent = "Esperando la activación…";
    else status.textContent = "Sin conexión, reintentando…";
    timer = setTimeout(poll, Date.now() - started < 10 * 60000 ? 15000 : 60000);
  }

  return {
    el,
    name: "activation",
    onShow() {
      setFocus(buttons.querySelector(".f"));
      if (!alive) { alive = true; poll(); }
    },
    onHide() { alive = false; clearTimeout(timer); },
    onKey(k) {
      if (k === KEYS.BACK) {
        if (Router.depth > 1) { Router.pop(); return true; }
        if (Store.profiles.length) { Router.replace(HomeScreen()); return true; }
        return false;
      }
      return simpleKeys(el, k);
    },
  };
}

// ---------------------------------------------------------------- inicio de sesión

export function LoginScreen(opts) {
  opts = opts || {};
  const field = (label, ph, type, val) => {
    const i = h("input", { class: "input f", type: type || "text", placeholder: ph, value: val || "", autocomplete: "off", autocapitalize: "off", spellcheck: "false" });
    return { wrap: h("div", { class: "field" }, [h("label", {}, label), i]), input: i };
  };
  const fServer = field("Servidor (o enlace M3U completo)", "http://servidor.com:8080");
  const fUser = field("Usuario", "usuario");
  const fPass = field("Contraseña", "contraseña", "password");
  const fName = field("Nombre de la lista (opcional)", "Mi lista");
  const msg = h("div", { class: "msg" });
  const connect = btn("Conectar", submit, "primary");
  const el = h("div", { class: "screen login bgimg" }, [
    h("div", { class: "login-box" }, [
      img("img/brand_wordmark.png", "login-logo"),
      h("div", { class: "login-title" }, "Ingresa los datos de tu lista"),
      fServer.wrap, fUser.wrap, fPass.wrap, fName.wrap,
      msg,
      h("div", { class: "row" }, [
        connect,
        btn("Activar con código de equipo", () => { if (opts.fromActivation) Router.pop(); else Router.push(ActivationScreen()); }),
      ]),
    ]),
  ]);

  async function submit() {
    let server = fServer.input.value.trim(), user = fUser.input.value.trim(), pass = fPass.input.value.trim();
    const m = parseM3uLink(server);
    if (m) { server = m.server; if (!user) user = m.user; if (!pass) pass = m.pass; }
    if (!normalizeServer(server)) { msg.textContent = "Escribe la dirección del servidor"; return; }
    if (!user || !pass) { msg.textContent = "Escribe el usuario y la contraseña"; return; }
    msg.textContent = "";
    loading(true, "Conectando…");
    try {
      const api = new Xtream(server, user, pass);
      await api.login();
      Store.addProfile({ name: fName.input.value.trim() || user, server: api.base, user, pass, remote: false });
      resetData();
      loading(false);
      toast("¡Conectado!");
      Router.replace(HomeScreen());
    } catch (e) {
      loading(false);
      msg.textContent = e.message || "No se pudo conectar";
    }
  }

  return {
    el,
    name: "login",
    onShow() { setFocus(fServer.input); },
    onKey(k) {
      if (k === KEYS.BACK) {
        if (document.activeElement && document.activeElement.tagName === "INPUT") { document.activeElement.blur(); return true; }
        if (Router.depth > 1) { Router.pop(); return true; }
        Router.replace(ActivationScreen());
        return true;
      }
      return simpleKeys(el, k);
    },
  };
}

// ---------------------------------------------------------------- inicio

export function HomeScreen() {
  const p = Store.current;
  const clockEl = h("div", { class: "clock" }, clock(Date.now()));
  const acc = h("div", { class: "acc" }, p ? p.name : "");
  const tile = (cls, title, sub, image, action) => {
    const t = h("div", { class: "tile f " + cls }, [
      img(image, "tile-img"),
      h("div", { class: "tile-shade" }),
      h("div", { class: "tile-text" }, [h("div", { class: "tile-title" }, title), h("div", { class: "tile-sub" }, sub)]),
    ]);
    t._action = action;
    return t;
  };
  const small = (icon, label, action) => {
    const t = h("div", { class: "stile f" }, [h("div", { class: "sicon" }, icon), h("div", { class: "slabel" }, label)]);
    t._action = action;
    return t;
  };
  const tiles = h("div", { class: "tiles" }, [
    tile("big", "TV en vivo", "Canales y guía", "img/hero_live.jpg", () => Router.push(LiveScreen())),
    tile("mid", "Películas", "Estrenos y clásicos", "img/hero_movies.jpg", () => Router.push(BrowseScreen("vod"))),
    tile("mid", "Series", "Temporadas completas", "img/hero_series.jpg", () => Router.push(BrowseScreen("series"))),
  ]);
  const smalls = h("div", { class: "stiles" }, [
    small("⌕", "Buscar", () => Router.push(SearchScreen())),
    small("★", "Favoritos", () => Router.push(LiveScreen({ cat: "fav" }))),
    small("☰", "Listas", () => Router.push(SettingsScreen({ section: "lists" }))),
    small("⚙", "Ajustes", () => Router.push(SettingsScreen())),
  ]);

  const cwTitle = h("div", { class: "section-title" }, "Seguir viendo");
  const cw = new VList({
    rows: 1, cols: 7, cls: "cw-row",
    render(item, i, c) {
      c.appendChild(h("div", { class: "cw-card" }, [
        img(item.image, "cw-img", "img/brand_icon.png"),
        h("div", { class: "cw-bar" }, [h("div", { style: { width: Math.round(100 * item.pos / (item.dur || item.pos * 2)) + "%" } })]),
        h("div", { class: "cw-name" }, item.name || ""),
      ]));
    },
  });
  const cwWrap = h("div", { class: "cw" }, [cwTitle, cw.el]);
  const info = h("div", { class: "home-info" });

  const el = h("div", { class: "screen home bgimg" }, [
    h("div", { class: "topbar" }, [img("img/brand_wordmark.png", "wordmark"), h("div", { class: "spacer" }), acc, clockEl]),
    tiles, smalls, cwWrap, info,
  ]);

  let inCw = false, lastFocus = null;
  let tick = 0;
  function loadCw() {
    const seen = {};
    const items = Store.continueWatching().filter((x) => {
      const k = x.seriesId ? "s" + x.seriesId : x.id;
      if (seen[k]) return false;
      seen[k] = true;
      return true;
    }).slice(0, 20);
    cw.setItems(items);
    cwWrap.style.display = items.length ? "" : "none";
    if (!items.length && inCw) { inCw = false; cw.setActive(false); setFocus(tiles.children[0]); }
  }
  function loadAccount() {
    if (!Store.current) return;
    account().then((a) => {
      const parts = [];
      parts.push(a.status === "Active" ? "Cuenta activa" : "Estado: " + a.status);
      if (a.expDate) parts.push("Vence el " + fmtDate(a.expDate));
      else parts.push("Sin vencimiento");
      if (a.maxCons) parts.push("Conexiones " + a.activeCons + "/" + a.maxCons);
      if (Store.activated && Store.activationExpires) parts.push("Servicio hasta el " + fmtDate(Store.activationExpires));
      parts.push("v" + appVersion());
      info.textContent = parts.join("   ·   ");
    }).catch((e) => { info.textContent = e.message || "No se pudo conectar con el servidor"; });
  }

  return {
    el,
    name: "home",
    onShow(first) {
      acc.textContent = Store.current ? Store.current.name : "";
      loadCw();
      loadAccount();
      if (first) setFocus(tiles.children[0]);
      else if (inCw && cw.items.length) cw.setActive(true);
      else { inCw = false; setFocus(lastFocus && lastFocus.parentNode ? lastFocus : tiles.children[0]); }
      clearInterval(tick);
      tick = setInterval(() => { clockEl.textContent = clock(Date.now()); }, 15000);
      if (Store.activationMessage && first) toast(Store.activationMessage, 6000);
    },
    onHide() { clearInterval(tick); lastFocus = el.querySelector(".f.focused"); },
    refresh() { loadAccount(); },
    onKey(k) {
      if (inCw) {
        if (k === KEYS.UP) { inCw = false; cw.setActive(false); setFocus(smalls.children[0]); return true; }
        if (k === KEYS.ENTER) { const it = cw.current; if (it) openProgressItem(it); return true; }
        if (k === KEYS.BACK) { inCw = false; cw.setActive(false); setFocus(tiles.children[0]); return true; }
        cw.key(k);
        return true;
      }
      if (k === KEYS.DOWN && cw.items.length) {
        const cur = el.querySelector(".f.focused");
        if (cur && cur.classList.contains("stile")) { setFocus(null); cur.classList.remove("focused"); inCw = true; cw.setActive(true); return true; }
      }
      if (k === KEYS.BACK) {
        confirm("¿Salir de NexumID?", "", "Salir", exitApp);
        return true;
      }
      return simpleKeys(el, k);
    },
  };
}

export function expiredCheck() {
  return Store.activated && isExpired(Store.activationExpires);
}
