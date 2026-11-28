// Utilidades de interfaz: elementos, pantallas, foco con el control remoto, listas largas y diálogos.

import { KEYS } from "./platform.js";

export function h(tag, attrs, children) {
  const el = document.createElement(tag);
  if (attrs) {
    Object.keys(attrs).forEach((k) => {
      const v = attrs[k];
      if (v == null || v === false) return;
      if (k === "class") el.className = v;
      else if (k === "text") el.textContent = v;
      else if (k === "html") el.innerHTML = v;
      else if (k === "style" && typeof v === "object") Object.keys(v).forEach((s) => { el.style[s] = v[s]; });
      else if (k.slice(0, 2) === "on") el.addEventListener(k.slice(2), v);
      else el.setAttribute(k, v === true ? "" : v);
    });
  }
  if (children != null) (Array.isArray(children) ? children : [children]).forEach((c) => {
    if (c == null || c === false) return;
    el.appendChild(typeof c === "string" || typeof c === "number" ? document.createTextNode(String(c)) : c);
  });
  return el;
}

export function esc(s) {
  return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

export function img(src, cls, fallback) {
  const i = h("img", { class: cls || "", alt: "" });
  if (src) {
    i.onerror = () => { i.onerror = null; if (fallback) i.src = fallback; else i.style.visibility = "hidden"; };
    i.src = src;
  } else if (fallback) i.src = fallback;
  else i.style.visibility = "hidden";
  return i;
}

export function pad2(n) { return (n < 10 ? "0" : "") + n; }
export function clock(t) { const d = new Date(t); return pad2(d.getHours()) + ":" + pad2(d.getMinutes()); }
export function fmtTime(ms) {
  const s = Math.max(0, Math.floor(ms / 1000));
  const hh = Math.floor(s / 3600), mm = Math.floor((s % 3600) / 60), ss = s % 60;
  return (hh ? hh + ":" + pad2(mm) : mm) + ":" + pad2(ss);
}
export function fmtDate(t) {
  const d = new Date(t);
  return pad2(d.getDate()) + "/" + pad2(d.getMonth() + 1) + "/" + d.getFullYear();
}

// ---------------------------------------------------------------- escenario 1920x1080 escalado

export const stage = document.getElementById("stage");
export const layer = document.getElementById("overlay");

export function fitStage() {
  const s = Math.min(window.innerWidth / 1920, window.innerHeight / 1080) || 1;
  const t = "scale(" + s + ")";
  [stage, layer].forEach((el) => { el.style.transform = t; el.style.webkitTransform = t; });
}

// ---------------------------------------------------------------- pantallas

const stack = [];

export const Router = {
  get top() { return stack[stack.length - 1]; },
  push(screen) {
    const prev = this.top;
    if (prev) { if (prev.onHide) prev.onHide(); prev.el.style.display = "none"; }
    stack.push(screen);
    stage.appendChild(screen.el);
    if (screen.onShow) screen.onShow(true);
  },
  pop() {
    const s = stack.pop();
    if (!s) return;
    if (s.onHide) s.onHide();
    if (s.destroy) s.destroy();
    if (s.el.parentNode) s.el.parentNode.removeChild(s.el);
    const t = this.top;
    if (t) { t.el.style.display = ""; if (t.onShow) t.onShow(false); }
  },
  replace(screen) {
    while (stack.length) {
      const s = stack.pop();
      if (s.onHide) s.onHide();
      if (s.destroy) s.destroy();
      if (s.el.parentNode) s.el.parentNode.removeChild(s.el);
    }
    this.push(screen);
  },
  popTo(predicate) {
    while (stack.length > 1 && !predicate(this.top)) this.pop();
  },
  get depth() { return stack.length; },
};

// ---------------------------------------------------------------- foco espacial (pantallas con pocos elementos)

export function setFocus(el) {
  if (!el) return;
  const prev = document.querySelectorAll(".focused");
  for (let i = 0; i < prev.length; i++) if (prev[i] !== el) prev[i].classList.remove("focused");
  el.classList.add("focused");
  if (el.tagName === "INPUT") { /* el teclado se abre con OK */ } else if (document.activeElement && document.activeElement.tagName === "INPUT") document.activeElement.blur();
  scrollIntoView(el);
}

function scrollIntoView(el) {
  const sc = el.closest ? el.closest(".scroll") : null;
  if (!sc) return;
  const top = el.offsetTop - sc.offsetTop;
  if (top < sc.scrollTop + 20) sc.scrollTop = Math.max(0, top - 40);
  else if (top + el.offsetHeight > sc.scrollTop + sc.clientHeight - 20) sc.scrollTop = top + el.offsetHeight - sc.clientHeight + 40;
}

function rectOf(el) {
  const r = el.getBoundingClientRect();
  return { l: r.left, t: r.top, r: r.right, b: r.bottom, cx: (r.left + r.right) / 2, cy: (r.top + r.bottom) / 2, w: r.width, h: r.height };
}

/** Mueve el foco al elemento .f más cercano dentro de root en la dirección indicada. */
export function moveFocus(root, key) {
  const cur = root.querySelector(".f.focused");
  const all = Array.prototype.slice.call(root.querySelectorAll(".f")).filter((e) => e.offsetParent !== null && !e.disabled);
  if (!cur) { if (all[0]) setFocus(all[0]); return !!all[0]; }
  const a = rectOf(cur);
  let best = null, bestScore = Infinity;
  all.forEach((e) => {
    if (e === cur) return;
    const b = rectOf(e);
    let main, cross;
    const vo = overlap(a.t, a.b, b.t, b.b), ho = overlap(a.l, a.r, b.l, b.r);
    if (key === KEYS.RIGHT) { if (!(b.l >= a.r - 4 || (vo && b.cx > a.cx))) return; main = b.l - a.r; cross = vo ? 0 : Math.abs(b.cy - a.cy); }
    else if (key === KEYS.LEFT) { if (!(b.r <= a.l + 4 || (vo && b.cx < a.cx))) return; main = a.l - b.r; cross = vo ? 0 : Math.abs(b.cy - a.cy); }
    else if (key === KEYS.DOWN) { if (!(b.t >= a.b - 4 || (ho && b.cy > a.cy))) return; main = b.t - a.b; cross = ho ? Math.abs(b.l - a.l) * 0.1 : Math.abs(b.cx - a.cx); }
    else if (key === KEYS.UP) { if (!(b.b <= a.t + 4 || (ho && b.cy < a.cy))) return; main = a.t - b.b; cross = ho ? Math.abs(b.l - a.l) * 0.1 : Math.abs(b.cx - a.cx); }
    else return;
    const score = Math.max(0, main) + cross * 2.5;
    if (score < bestScore) { bestScore = score; best = e; }
  });
  if (best) { setFocus(best); return true; }
  return false;
}
function overlap(a1, a2, b1, b2) { return Math.min(a2, b2) - Math.max(a1, b1) > 4; }

/** Manejo estándar de teclas para pantallas simples (botones .f con data-action). */
export function simpleKeys(root, key, onEnter) {
  if (key === KEYS.UP || key === KEYS.DOWN || key === KEYS.LEFT || key === KEYS.RIGHT) {
    const cur = root.querySelector(".f.focused");
    if (cur && cur.tagName === "INPUT" && document.activeElement === cur && (key === KEYS.LEFT || key === KEYS.RIGHT)) return true;
    moveFocus(root, key);
    return true;
  }
  if (key === KEYS.ENTER) {
    const cur = root.querySelector(".f.focused");
    if (!cur) return false;
    if (cur.tagName === "INPUT") {
      if (document.activeElement === cur) { cur.blur(); moveFocus(root, KEYS.DOWN); } else cur.focus();
      return true;
    }
    if (onEnter) onEnter(cur);
    else if (cur._action) cur._action();
    return true;
  }
  return false;
}

export function btn(label, action, cls) {
  const b = h("div", { class: "btn f " + (cls || "") }, label);
  b._action = action;
  return b;
}

// ---------------------------------------------------------------- lista virtual (miles de elementos)

export class VList {
  /** opts: { rowH, rows, cols, render(item, i, el), onFocus(item, i), cls } */
  constructor(opts) {
    this.o = opts;
    this.cols = opts.cols || 1;
    this.items = [];
    this.index = 0;
    this.first = 0; // primera fila visible
    this.active = false;
    this.el = h("div", { class: "vlist " + (opts.cls || "") });
    this.inner = h("div", { class: "vinner" });
    this.empty = h("div", { class: "vempty" });
    this.el.appendChild(this.inner);
    this.el.appendChild(this.empty);
    this.cells = [];
  }

  setItems(items, index, emptyText) {
    this.items = items || [];
    this.index = Math.max(0, Math.min(index || 0, this.items.length - 1));
    this.first = 0;
    this.empty.textContent = this.items.length ? "" : (emptyText || "Sin elementos");
    this.empty.style.display = this.items.length ? "none" : "";
    this._ensure();
    this.render();
    if (this.items.length && this.o.onFocus && this.active) this.o.onFocus(this.items[this.index], this.index);
  }

  setActive(a) {
    this.active = a;
    if (a) {
      const prev = document.querySelectorAll(".focused");
      for (let i = 0; i < prev.length; i++) if (!this.el.contains(prev[i])) prev[i].classList.remove("focused");
    }
    this.el.classList.toggle("active", a);
    this.render();
    if (a && this.items.length && this.o.onFocus) this.o.onFocus(this.items[this.index], this.index);
  }

  get current() { return this.items[this.index]; }

  _ensure() {
    const vis = this.o.rows;
    const row = Math.floor(this.index / this.cols);
    if (row < this.first) this.first = row;
    if (row >= this.first + vis) this.first = row - vis + 1;
    const totalRows = Math.ceil(this.items.length / this.cols);
    this.first = Math.max(0, Math.min(this.first, Math.max(0, totalRows - vis)));
  }

  render() {
    const n = this.o.rows * this.cols;
    while (this.cells.length < n) {
      const c = h("div", { class: "vcell" });
      this.inner.appendChild(c);
      this.cells.push(c);
    }
    for (let k = 0; k < n; k++) {
      const i = this.first * this.cols + k;
      const c = this.cells[k];
      const item = this.items[i];
      if (!item) { c.style.display = "none"; c._i = -1; continue; }
      c.style.display = "";
      const foc = i === this.index;
      c.className = "vcell" + (foc ? " sel" : "") + (foc && this.active ? " focused" : "") + (this.o.cellClass ? this.o.cellClass(item) : "");
      if (c._i !== i || c._item !== item || c._dirty) {
        c._i = i; c._item = item; c._dirty = false;
        c.innerHTML = "";
        this.o.render(item, i, c);
      }
    }
    if (this.o.onScroll) this.o.onScroll(this.first, Math.ceil(this.items.length / this.cols));
  }

  refresh() { this.cells.forEach((c) => { c._dirty = true; }); this.render(); }

  move(d) {
    if (!this.items.length) return false;
    const ni = this.index + d;
    if (ni < 0 || ni >= this.items.length) {
      // en grilla: bajar a la última fila incompleta
      if (d === this.cols && Math.floor(this.index / this.cols) < Math.floor((this.items.length - 1) / this.cols)) { this.go(this.items.length - 1); return true; }
      return false;
    }
    this.go(ni);
    return true;
  }

  go(i) {
    this.index = Math.max(0, Math.min(i, this.items.length - 1));
    this._ensure();
    // con la tecla apretada llegan muchos movimientos seguidos: se dibuja una sola vez por cuadro
    if (!this._raf) {
      const raf = window.requestAnimationFrame || ((f) => setTimeout(f, 16));
      this._raf = raf(() => { this._raf = 0; this.render(); });
    }
    if (this.o.onFocus) this.o.onFocus(this.items[this.index], this.index);
  }

  /** Devuelve true si la tecla fue usada. */
  key(k) {
    const c = this.cols;
    if (k === KEYS.UP) return this.move(-c);
    if (k === KEYS.DOWN) return this.move(c);
    if (k === KEYS.LEFT) { if (c > 1 && this.index % c > 0) return this.move(-1); return false; }
    if (k === KEYS.RIGHT) { if (c > 1 && this.index % c < c - 1 && this.index + 1 < this.items.length) return this.move(1); return false; }
    if (k === KEYS.CH_UP) { this.go(this.index - this.o.rows * c); return true; }
    if (k === KEYS.CH_DOWN) { this.go(this.index + this.o.rows * c); return true; }
    return false;
  }
}

// ---------------------------------------------------------------- avisos y diálogos

let toastTimer = 0;
export function toast(text, ms) {
  let t = document.getElementById("toast");
  if (!t) { t = h("div", { id: "toast" }); layer.appendChild(t); }
  t.textContent = text;
  t.className = "show";
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.className = ""; }, ms || 3000);
}

let loadingCount = 0;
export function loading(on, text) {
  let l = document.getElementById("loading");
  if (!l) { l = h("div", { id: "loading" }, [h("div", { class: "spinner" }), h("div", { class: "ltext" })]); layer.appendChild(l); }
  loadingCount = Math.max(0, loadingCount + (on ? 1 : -1));
  l.querySelector(".ltext").textContent = text || "Cargando…";
  l.style.display = loadingCount > 0 ? "flex" : "none";
}

/** Diálogo modal como pantalla: se maneja con el mismo Router. */
export function dialog(opts) {
  const root = h("div", { class: "screen dialog-screen" });
  const box = h("div", { class: "dialog" + (opts.wide ? " wide" : "") });
  if (opts.title) box.appendChild(h("div", { class: "dtitle" }, opts.title));
  if (opts.text) box.appendChild(h("div", { class: "dtext" }, opts.text));
  if (opts.body) box.appendChild(opts.body);
  const list = h("div", { class: "dbuttons" + (opts.vertical ? " vertical scroll" : "") });
  (opts.buttons || []).forEach((b, i) => {
    const el = btn(b.label, () => { Router.pop(); if (b.action) b.action(); }, (b.cls || "") + (i === (opts.selected || 0) ? " focused" : ""));
    list.appendChild(el);
  });
  box.appendChild(list);
  root.appendChild(box);
  const screen = {
    el: root,
    dialog: true,
    onShow() {
      const f = root.querySelector(".f.focused") || root.querySelector(".f");
      setTimeout(() => setFocus(f), 0);
    },
    onKey(k) {
      if (opts.onKey && opts.onKey(k)) return true;
      if (k === KEYS.BACK) { Router.pop(); if (opts.onCancel) opts.onCancel(); return true; }
      return simpleKeys(root, k);
    },
  };
  // el diálogo se muestra encima de la pantalla anterior (no la oculta)
  const prev = Router.top;
  Router.push(screen);
  if (prev) prev.el.style.display = "";
  return screen;
}

export function confirm(title, text, yesLabel, onYes) {
  dialog({ title, text, buttons: [{ label: yesLabel || "Aceptar", action: onYes, cls: "primary" }, { label: "Cancelar" }] });
}

export function choose(title, options, selected, onPick) {
  dialog({
    title, vertical: true, selected,
    buttons: options.map((o, i) => ({ label: (i === selected ? "● " : "") + o, action: () => onPick(i) })),
  });
}

/** Pide un PIN de 4 dígitos con los números del control (o las flechas). */
export function askPin(title, onOk) {
  let value = "";
  const dots = h("div", { class: "pin" });
  const draw = () => { dots.innerHTML = ""; for (let i = 0; i < 4; i++) dots.appendChild(h("span", { class: i < value.length ? "on" : "" }, i < value.length ? "●" : "")); };
  draw();
  const pad = h("div", { class: "numpad" });
  [1, 2, 3, 4, 5, 6, 7, 8, 9, "⌫", 0, "OK"].forEach((n) => {
    const b = btn(String(n), () => press(n), "num");
    pad.appendChild(b);
  });
  const body = h("div", {}, [dots, pad]);
  let screen;
  function press(n) {
    if (n === "⌫") value = value.slice(0, -1);
    else if (n === "OK") { if (value.length === 4) { Router.pop(); onOk(value); } return; }
    else if (value.length < 4) value += n;
    draw();
    if (value.length === 4) setTimeout(() => { if (Router.top === screen) { Router.pop(); onOk(value); } }, 150);
  }
  screen = dialog({
    title, body, buttons: [{ label: "Cancelar" }],
    onKey(k) {
      if (k >= 48 && k <= 57) { press(k - 48); return true; }
      if (k === KEYS.ENTER) {
        const cur = body.querySelector(".f.focused");
        if (cur && cur._action) { cur._action(); return true; }
      }
      return false;
    },
  });
  setTimeout(() => setFocus(pad.children[0]), 10);
}

/** Pide un texto (abre el teclado del televisor). */
export function askText(title, value, onOk, placeholder) {
  const input = h("input", { class: "input f", type: "text", value: value || "", placeholder: placeholder || "" });
  const body = h("div", { class: "field" }, [input]);
  dialog({
    title, body,
    buttons: [{ label: "Guardar", cls: "primary", action: () => onOk(input.value) }, { label: "Cancelar" }],
  });
  setTimeout(() => { setFocus(input); input.focus(); }, 30);
}
