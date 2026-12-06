// Guarda la app para que abra rápido y sin conexión. Siempre intenta primero la red,
// así cada cambio que subas al repositorio llega a los clientes sin reinstalar nada.
// Los canales, la API y las activaciones nunca se guardan.
const CACHE = "nexumid-web-v1";
const SHELL = [
  "./", "index.html", "css/app.css", "js/app.js", "js/store.js", "js/net.js", "js/xtream.js",
  "js/activation.js", "js/player.js", "manifest.webmanifest", "img/wordmark.webp", "img/bg.jpg",
  "img/icon-192.png", "img/apple-touch-icon.png", "img/favicon.png",
];

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", (e) => {
  e.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener("fetch", (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== "GET" || url.origin !== location.origin) return;
  const scope = new URL(self.registration.scope);
  if (!url.pathname.startsWith(scope.pathname) || url.pathname.endsWith("config.json")) return;
  e.respondWith(
    fetch(e.request)
      .then((r) => {
        if (r.ok) {
          const copy = r.clone();
          caches.open(CACHE).then((c) => c.put(e.request, copy));
        }
        return r;
      })
      .catch(() => caches.match(e.request, { ignoreSearch: true })),
  );
});
