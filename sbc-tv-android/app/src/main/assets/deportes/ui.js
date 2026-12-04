const estado = document.querySelector("#estado");
const lista = document.querySelector("main");
const tabs = Array.from(document.querySelectorAll("[data-tab]"));
let revision = 0;
function nodo(tag, clase, texto) {
  const el = document.createElement(tag);
  el.className = clase;
  if (texto) el.textContent = texto;
  return el;
}
function marca(nombre, logo) {
  const clave = nombre.normalize("NFD").replace(/[\u0300-\u036f]/g,"").toLowerCase().replace(/[^a-z0-9]/g,"");
  const bloque = nodo("span","marca");
  const iniciales = () => {
    bloque.classList.add("inicial");
    bloque.textContent = nombre.split(/\s+/).slice(0,2).map(p => p.charAt(0)).join("").toUpperCase();
  };
  bloque.setAttribute("aria-hidden","true");
  const id = Object.prototype.hasOwnProperty.call(marcas,clave) && marcas[clave];
  if (id || (logo && /^https:\/\//i.test(logo))) {
    const img = document.createElement("img");
    img.alt = "";
    img.loading = "lazy";
    img.onerror = iniciales;
    img.src = id ? "imagenes/" + id + ".webp" : "arte?url=" + encodeURIComponent(logo);
    bloque.appendChild(img);
  } else iniciales();
  return bloque;
}
function tarjeta(item, tab) {
  const b = nodo("button","tarjeta");
  if (tab !== "hoy") {
    b.classList.add("canal");
    b.appendChild(marca(item.title, item.logo || item.poster));
    b.appendChild(nodo("strong","cuerpo",item.title));
    b.appendChild(nodo("span","play","▸"));
    return b;
  }
  const cuerpo = nodo("span","cuerpo");
  const detalles = (item.overview || "").split(" · ");
  const hora = detalles.length && /\d{1,2}:\d{2}/.test(detalles[detalles.length-1]) ? detalles.pop() : "";
  if (detalles.join("")) cuerpo.appendChild(nodo("span","liga",detalles.join(" · ")));
  for (const nombre of item.title.split(/\s+(?:vs\.?|versus|v\.)\s+/i)) {
    const equipo = nodo("span","equipo");
    equipo.appendChild(marca(nombre));
    equipo.appendChild(nodo("span","nombre",nombre));
    cuerpo.appendChild(equipo);
  }
  b.appendChild(cuerpo);
  const tiempo = nodo("span","hora",hora);
  if ((item.badges || []).includes("EN VIVO")) tiempo.appendChild(nodo("span","vivo","● EN VIVO"));
  if (tiempo.textContent) b.appendChild(tiempo);
  return b;
}
async function cargar(tab) {
  const turno = ++revision;
  lista.textContent = "";
  document.querySelector("#grupo").textContent = tab === "hoy" ? "Partidos" : "Canales";
  document.querySelector("#total").textContent = "";
  estado.textContent = "Cargando…";
  tabs.forEach(b => b.setAttribute("aria-pressed", String(b.dataset.tab === tab)));
  try {
    const {items} = tab === "hoy" ? await browse("hoy") : await liveChannels({categoryId: tab});
    if (revision !== turno) return;
    estado.textContent = "";
    if (!items.length) estado.textContent = tab === "mas"
      ? "El directorio de canales extra no está disponible. Selecciona Canales extra para reintentar."
      : "Sin eventos disponibles por ahora. Selecciona Agenda para reintentar.";
    document.querySelector("#total").textContent = items.length ? items.length + (tab === "hoy" ? " eventos" : " canales") : "";
    for (const item of items) {
      const b = tarjeta(item, tab);
      b.onclick = async () => {
        const intento = ++revision;
        estado.textContent = "Buscando señal para " + item.title + "…";
        try {
          const stream = await resolve(item.ref);
          if (intento === revision) { estado.textContent = ""; Deportes.reproducir(item.title, stream.url); }
        } catch (e) { if (intento === revision) estado.textContent = e.message; }
      };
      lista.appendChild(b);
    }
  } catch (e) { if (turno === revision) estado.textContent = "No se pudo cargar. Selecciona la pestaña para reintentar."; }
}
tabs.forEach(b => b.onclick = () => cargar(b.dataset.tab));
document.querySelector("#volver").onclick = () => Deportes.cerrar();
tabs[0].focus();
if (typeof browse === "function") cargar("hoy");
else estado.textContent = "Actualiza Android System WebView para abrir esta sección.";

// TV Box con WebView sin navegación espacial por defecto.
document.addEventListener("keydown", e => {
  const actual = document.activeElement;
  const fila = Array.from(document.querySelectorAll("nav button"));
  const enBarra = fila.indexOf(actual);
  let destino;
  const volver = document.querySelector("#volver");
  if (actual === volver && e.key === "ArrowDown") destino = tabs.find(b => b.getAttribute("aria-pressed") === "true");
  if (enBarra >= 0) {
    if (e.key === "ArrowUp") destino = volver;
    if (e.key === "ArrowRight") destino = fila[enBarra + 1];
    if (e.key === "ArrowLeft") destino = fila[enBarra - 1];
    if (e.key === "ArrowDown") destino = lista.firstElementChild;
  } else if (actual.parentElement === lista) {
    const columnas = window.matchMedia("(min-width:760px)").matches ? 2 : 1;
    const elementos = Array.from(lista.children);
    const i = elementos.indexOf(actual);
    if (e.key === "ArrowDown" && i + columnas < elementos.length) destino = elementos[i + columnas];
    if (e.key === "ArrowUp") destino = elementos[i - columnas] || tabs.find(b => b.getAttribute("aria-pressed") === "true");
    if (e.key === "ArrowRight" && columnas === 2 && i % 2 === 0) destino = elementos[i+1];
    if (e.key === "ArrowLeft" && columnas === 2 && i % 2 === 1) destino = elementos[i-1];
  }
  if (destino) { e.preventDefault(); destino.focus(); }
});
