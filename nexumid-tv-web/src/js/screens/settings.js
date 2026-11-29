// Ajustes: listas, código del equipo, formato, control parental.

import { h, Router, btn, setFocus, simpleKeys, toast, choose, confirm, askPin, askText, dialog } from "../ui.js";
import { KEYS, appVersion, deviceModel, platformVersion } from "../platform.js";
import { Store, DEFAULT_UA } from "../store.js";
import { display } from "../activation.js";
import { resetData } from "../data.js";
import { player, RECT_NAMES } from "../player.js";

export function SettingsScreen(opts) {
  opts = opts || {};
  const list = h("div", { class: "settings scroll" });
  const el = h("div", { class: "screen settings-screen bgimg" }, [
    h("div", { class: "topbar" }, [h("div", { class: "live-title" }, "Ajustes")]),
    list,
  ]);

  function row(label, value, action) {
    const r = h("div", { class: "srow f" }, [h("div", { class: "slabel2" }, label), h("div", { class: "svalue" }, value || "")]);
    r._action = action;
    return r;
  }
  function section(t) { return h("div", { class: "ssection" }, t); }

  function draw(focusIndex) {
    list.innerHTML = "";
    const profiles = Store.profiles;
    list.appendChild(section("Listas"));
    profiles.forEach((p, i) => {
      list.appendChild(row((i === Store.currentIndex ? "● " : "○ ") + p.name, (p.remote ? "Cargada por tu proveedor · " : "") + p.user + " @ " + p.server.replace(/^https?:\/\//, ""), () => profileMenu(i)));
    });
    list.appendChild(row("＋ Agregar una lista", "Con usuario y contraseña o enlace M3U", () => {
      // import tardío para evitar ciclos
      import("./start.js").then((m) => Router.push(m.LoginScreen()));
    }));
    list.appendChild(section("Equipo"));
    list.appendChild(row("Código del equipo", display(), () => import("./start.js").then((m) => Router.push(m.ActivationScreen()))));
    list.appendChild(row("Estado de activación", Store.activated ? "Activado por tu proveedor" : "Sin activar", () => import("./start.js").then((m) => Router.push(m.ActivationScreen()))));
    list.appendChild(section("Reproducción"));
    list.appendChild(row("Formato de TV en vivo", Store.liveFormat === "m3u8" ? "HLS (.m3u8)" : "MPEG-TS (.ts)", () => {
      choose("Formato de TV en vivo", ["MPEG-TS (.ts) — recomendado", "HLS (.m3u8)"], Store.liveFormat === "m3u8" ? 1 : 0, (i) => { Store.liveFormat = i === 1 ? "m3u8" : "ts"; draw(idx()); });
    }));
    list.appendChild(row("Vista previa en TV en vivo", Store.livePreview ? "Activada" : "Desactivada (OK abre en pantalla completa)", () => {
      Store.livePreview = !Store.livePreview;
      toast(Store.livePreview ? "Vista previa activada" : "OK abrirá los canales en pantalla completa");
      draw(idx());
    }));
    list.appendChild(row("Ajuste de imagen de la vista previa", RECT_NAMES[Store.rectMode % RECT_NAMES.length] + " · cámbialo si se escucha pero no se ve", () => {
      toast(player().cycleRectMode());
      draw(idx());
    }));
    list.appendChild(row("Formato de imagen", ["Original", "Pantalla completa", "Ajustar"][Store.aspect % 3], () => { toast(player().cycleAspect()); draw(idx()); }));
    list.appendChild(row("User-Agent", Store.userAgent === DEFAULT_UA ? "Predeterminado" : Store.userAgent, () => {
      askText("User-Agent (vacío = predeterminado)", Store.userAgent === DEFAULT_UA ? "" : Store.userAgent, (v) => { Store.userAgent = v.trim(); draw(idx()); });
    }));
    list.appendChild(section("Control parental"));
    list.appendChild(row("Ocultar contenido adulto", Store.hideAdult ? "Activado" : "Desactivado", toggleParental));
    list.appendChild(row("Cambiar PIN", "PIN actual requerido (por defecto 0000)", () => {
      askPin("PIN actual", (p) => {
        if (p !== Store.pin) { toast("PIN incorrecto"); return; }
        askPin("PIN nuevo", (n) => { Store.pin = n; toast("PIN cambiado"); });
      });
    }));
    list.appendChild(section("Otros"));
    list.appendChild(row("Recargar listas", "Vuelve a descargar canales, películas y series", () => { resetData(); toast("Se recargarán al abrir cada sección"); }));
    list.appendChild(row("Acerca de y diagnóstico", "Versión " + appVersion() + " · " + deviceModel() + " · " + platformVersion(), () => {
      dialog({
        title: "NexumID IPTV", wide: true,
        text: "by Smart Box Connect\nVersión " + appVersion() + " · " + platformVersion() + "\nEquipo: " + deviceModel() + "\nCódigo: " + display() + "\n" + player().diagnostics().join("\n"),
        buttons: [{ label: "Cerrar" }],
      });
    }));
    const rows = list.querySelectorAll(".f");
    setFocus(rows[Math.min(focusIndex || 0, rows.length - 1)]);
  }

  function idx() {
    const rows = Array.prototype.slice.call(list.querySelectorAll(".f"));
    return Math.max(0, rows.indexOf(list.querySelector(".f.focused")));
  }

  function toggleParental() {
    askPin("Ingresa el PIN", (p) => {
      if (p !== Store.pin) { toast("PIN incorrecto"); return; }
      Store.hideAdult = !Store.hideAdult;
      resetData();
      toast(Store.hideAdult ? "Contenido adulto oculto" : "Contenido adulto visible");
      draw(idx());
    });
  }

  function profileMenu(i) {
    const p = Store.profiles[i];
    const buttons = [];
    if (i !== Store.currentIndex) buttons.push({ label: "Usar esta lista", cls: "primary", action: () => { Store.currentIndex = i; resetData(); toast("Lista cambiada: " + p.name); draw(idx()); } });
    buttons.push({ label: "Cambiar nombre", action: () => askText("Nombre de la lista", p.name, (v) => { const all = Store.profiles; all[i].name = v.trim() || p.user; Store.profiles = all; draw(idx()); }) });
    if (!p.remote) buttons.push({ label: "Eliminar", action: () => confirm("¿Eliminar la lista?", p.name, "Eliminar", () => { Store.removeProfile(i); resetData(); if (!Store.profiles.length) import("./start.js").then((m) => Router.replace(m.ActivationScreen())); else draw(0); }) });
    buttons.push({ label: "Cancelar" });
    dialog({ title: p.name, text: p.remote ? "Esta lista la administra tu proveedor desde su panel." : "", vertical: true, buttons });
  }

  return {
    el,
    name: "settings",
    onShow(first) { draw(first ? (opts.section === "lists" ? 0 : 0) : idx()); },
    onKey(k) {
      if (k === KEYS.BACK) { Router.pop(); return true; }
      return simpleKeys(list, k);
    },
  };
}
