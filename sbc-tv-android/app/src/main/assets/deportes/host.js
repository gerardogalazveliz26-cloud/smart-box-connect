// El plugin incluido usa la API de Kino. Las respuestas remotas se tratan como datos.
var globalThis = window;
const pendientes = new Map();
const memoria = new Map();
let secuencia = 0;
window.respuestaSbc = function(id, status, body) {
  const terminar = pendientes.get(id);
  if (!terminar) return;
  pendientes.delete(id);
  terminar({status, ok: status >= 200 && status < 300, text: () => body, json: () => JSON.parse(body)});
};
const kino = {
  lang: "es", config: {get: () => String(-new Date().getTimezoneOffset()/60)},
  storage: memoria, log: () => {}, sleep: ms => new Promise(resolve => setTimeout(resolve, ms)),
  error: (code, msg, detail) => Object.assign(new Error(detail && detail.userMessage || msg), {code}),
  fetch: (url, options = {}) => new Promise(resolve => {
    const id = ++secuencia;
    pendientes.set(id, resolve);
    Deportes.leer(id, url, JSON.stringify(options.headers || {}), options.timeoutMs || 8000);
  })
};
