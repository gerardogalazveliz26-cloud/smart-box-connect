// Funciones propias del televisor Samsung (Tizen), con respaldo para probar en un navegador.

export const isTizen = typeof window.tizen !== "undefined";

export const KEYS = {
  LEFT: 37, UP: 38, RIGHT: 39, DOWN: 40, ENTER: 13,
  BACK: 10009, EXIT: 10182,
  CH_UP: 427, CH_DOWN: 428, CH_LIST: 10073, PREV_CH: 10190,
  PLAY_PAUSE: 10252, PLAY: 415, PAUSE: 19, STOP: 413, REW: 412, FF: 417, PREV: 10232, NEXT: 10233,
  RED: 403, GREEN: 404, YELLOW: 405, BLUE: 406, INFO: 457, CAPTION: 10221, MENU: 18, TOOLS: 10135,
};

const TIZEN_KEYS = [
  "ChannelUp", "ChannelDown", "ChannelList", "PreviousChannel",
  "MediaPlayPause", "MediaPlay", "MediaPause", "MediaStop", "MediaRewind", "MediaFastForward",
  "MediaTrackPrevious", "MediaTrackNext",
  "ColorF0Red", "ColorF1Green", "ColorF2Yellow", "ColorF3Blue", "Info", "Caption", "Tools",
  "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
];

export function registerKeys() {
  if (!isTizen) return;
  TIZEN_KEYS.forEach((k) => {
    try { window.tizen.tvinputdevice.registerKey(k); } catch (e) { /* tecla no disponible */ }
  });
}

/** Convierte teclas del teclado del PC a las del control remoto (para pruebas). */
export function normalizeKey(e) {
  const c = e.keyCode;
  if (isTizen) return c;
  switch (e.key) {
    case "Escape": case "Backspace": return e.target && e.target.tagName === "INPUT" && e.key === "Backspace" ? c : KEYS.BACK;
    case "PageUp": return KEYS.CH_UP;
    case "PageDown": return KEYS.CH_DOWN;
    case " ": return e.target && e.target.tagName === "INPUT" ? c : KEYS.PLAY_PAUSE;
    case "F1": case "r": return e.target && e.target.tagName === "INPUT" && e.key === "r" ? c : KEYS.RED;
    case "F2": case "g": return e.target && e.target.tagName === "INPUT" && e.key === "g" ? c : KEYS.GREEN;
    case "F3": case "y": return e.target && e.target.tagName === "INPUT" && e.key === "y" ? c : KEYS.YELLOW;
    case "F4": case "b": return e.target && e.target.tagName === "INPUT" && e.key === "b" ? c : KEYS.BLUE;
    case "i": return e.target && e.target.tagName === "INPUT" ? c : KEYS.INFO;
    default: return c;
  }
}

/** Identificador del televisor (DUID). No cambia al reinstalar la app. */
export function deviceId() {
  try {
    if (window.webapis && window.webapis.productinfo) {
      const d = window.webapis.productinfo.getDuid();
      if (d && String(d).replace(/[0\s-]/g, "")) return String(d);
    }
  } catch (e) { /* sin permiso */ }
  return null;
}

export function deviceModel() {
  try {
    if (window.webapis && window.webapis.productinfo) return window.webapis.productinfo.getRealModel() || window.webapis.productinfo.getModel();
  } catch (e) { /* nada */ }
  return isTizen ? "Samsung Tizen" : "Navegador";
}

export function appVersion() {
  try {
    if (isTizen) return window.tizen.application.getCurrentApplication().appInfo.version;
  } catch (e) { /* nada */ }
  return typeof __VERSION__ !== "undefined" ? __VERSION__ : "dev";
}

export function exitApp() {
  try {
    if (isTizen) { window.tizen.application.getCurrentApplication().exit(); return; }
  } catch (e) { /* nada */ }
  window.close();
}

export function hideApp() {
  try {
    if (isTizen) { window.tizen.application.getCurrentApplication().hide(); return; }
  } catch (e) { /* nada */ }
}

export function platformVersion() {
  try {
    if (isTizen) return "Tizen " + window.tizen.systeminfo.getCapability("http://tizen.org/feature/platform.version");
  } catch (e) { /* nada */ }
  return isTizen ? "Tizen" : "Navegador";
}
