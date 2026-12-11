// Guarda la app para que abra rápido y sin internet. Las listas siempre se piden en línea (no se guardan aquí).
const CACHE = "sbc-tv-web-2";
const APP = ["./", "index.html", "css/app.css", "js/app.js", "js/panel.js", "js/clave.js", "lib/hls.min.js",
  "manifest.webmanifest", "img/icon-192.png", "img/apple-touch-icon.png", "img/favicon.png", "img/logo-canal.webp"];

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(APP)).then(() => self.skipWaiting()));
});
self.addEventListener("activate", (e) => {
  e.waitUntil(caches.keys().then((ks) => Promise.all(ks.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener("fetch", (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== "GET" || url.origin !== location.origin || !url.pathname.includes("/sbc-tv-web/")) return;
  // Primero la red (así cada cambio publicado llega solo); sin internet, la copia guardada.
  e.respondWith(fetch(e.request).then((r) => {
    if (r.ok) { const copia = r.clone(); caches.open(CACHE).then((c) => c.put(e.request, copia)); }
    return r;
  }).catch(() => caches.match(e.request).then((r) => r || caches.match("index.html"))));
});
