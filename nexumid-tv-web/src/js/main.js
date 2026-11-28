// Arranque de NexumID IPTV para televisores Samsung (Tizen).

import { Router, fitStage, toast, layer, h } from "./ui.js";
import { KEYS, registerKeys, normalizeKey, isTizen } from "./platform.js";
import { Store } from "./store.js";
import { fetchActivation, applyActivation, revoke, isExpired, code } from "./activation.js";
import { resetData } from "./data.js";
import { player } from "./player.js";
import { ActivationScreen, HomeScreen } from "./screens/start.js";

function showError(msg) {
  try {
    let e = document.getElementById("fatal");
    if (!e) { e = h("div", { id: "fatal" }); layer.appendChild(e); }
    e.textContent = "Error: " + msg;
    setTimeout(() => { e.textContent = ""; }, 8000);
  } catch (x) { /* nada */ }
}
window.addEventListener("error", (e) => showError(e.message || "desconocido"));
window.addEventListener("unhandledrejection", (e) => { if (e && e.reason) console.warn(e.reason); });

const IME_DONE = 65376, IME_CANCEL = 65385;

document.addEventListener("keydown", (e) => {
  const inInput = document.activeElement && document.activeElement.tagName === "INPUT";
  let k = normalizeKey(e);
  if (k === IME_DONE) k = KEYS.ENTER;
  if (k === IME_CANCEL) { if (inInput) document.activeElement.blur(); e.preventDefault(); return; }
  // mientras se escribe, solo se interceptan las teclas de navegación
  if (inInput && [KEYS.UP, KEYS.DOWN, KEYS.ENTER, KEYS.BACK].indexOf(k) < 0) return;
  const top = Router.top;
  let used = false;
  try { used = top && top.onKey ? top.onKey(k) : false; } catch (err) { showError(err.message); used = true; }
  if (used || [KEYS.UP, KEYS.DOWN, KEYS.LEFT, KEYS.RIGHT, KEYS.BACK, KEYS.ENTER].indexOf(k) >= 0) e.preventDefault();
});

window.addEventListener("resize", () => { fitStage(); });

// ---------------------------------------------------------------- vigilancia de la activación

let lastCheck = 0;
function goExpired() {
  revoke();
  resetData();
  player().stop();
  Router.replace(ActivationScreen({ expired: true }));
}

async function guard(force) {
  if (!Store.activated) return;
  if (!force && Date.now() - lastCheck < 3 * 60000) return;
  lastCheck = Date.now();
  const r = await fetchActivation();
  if (r.status === "notfound") {
    revoke();
    resetData();
    if (!Store.current) {
      player().stop();
      toast("Este equipo fue desactivado por tu proveedor", 6000);
      Router.replace(ActivationScreen());
    }
  } else if (r.status === "found") {
    if (isExpired(r.payload.expires)) goExpired();
    else if (r.payload.updated !== Store.activationStamp) {
      applyActivation(r.payload);
      resetData();
      toast("Tu proveedor actualizó tu lista", 5000);
      const t = Router.top;
      if (t && t.name === "home" && t.refresh) t.refresh();
    }
  } else if (isExpired(Store.activationExpires)) goExpired();
}

function loadConfig() {
  fetch("https://raw.githubusercontent.com/gerardogalazveliz26-cloud/smart-box-connect/main/updates/nexumid-config.json?t=" + Date.now(), { cache: "no-store" })
    .then((r) => (r.ok ? r.json() : null))
    .then((o) => { if (o && typeof o === "object") Store.cfg = o; })
    .catch(() => {});
}

function start() {
  fitStage();
  registerKeys();
  player();
  code();
  loadConfig();
  document.body.classList.toggle("tizen", isTizen);
  if (Store.activated && isExpired(Store.activationExpires)) Router.replace(ActivationScreen({ expired: true }));
  else if (Store.profiles.length) Router.replace(HomeScreen());
  else Router.replace(ActivationScreen());
  const splash = document.getElementById("splash");
  if (splash) setTimeout(() => { splash.style.opacity = "0"; setTimeout(() => splash.parentNode && splash.parentNode.removeChild(splash), 600); }, 900);
  setTimeout(() => guard(true), 4000);
  setInterval(() => guard(false), 60000);
  document.addEventListener("visibilitychange", () => { if (!document.hidden) guard(false); });
}

if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start);
else start();
