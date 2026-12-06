// Proxy de NexumID Web para Node 18 o superior (VPS, PC, Termux).
// Úsalo si tu servidor Xtream es una IP o usa un puerto que Cloudflare Workers no alcanza.
//
//   node server.mjs                  → escucha en el puerto 8787
//   PORT=9000 ALLOWED_ORIGINS=https://tu-usuario.github.io PUBLIC_URL=https://proxy.tu-dominio.com node server.mjs
//
// La app web se abre por https, así que el proxy también debe estar en https.
// La forma más simple: cloudflared tunnel --url http://localhost:8787
import http from "node:http";
import { Readable } from "node:stream";
import { handle } from "./worker.js";

const PORT = Number(process.env.PORT || 8787);
const env = {
  ALLOWED_ORIGINS: process.env.ALLOWED_ORIGINS || "",
  USER_AGENT: process.env.USER_AGENT || "",
  // Dirección pública https del proxy (por ejemplo la del túnel). Se usa para reescribir las listas .m3u8.
  PUBLIC_URL: process.env.PUBLIC_URL || "",
};

http.createServer(async (req, res) => {
  try {
    const proto = req.headers["x-forwarded-proto"] || "http";
    const host = req.headers["x-forwarded-host"] || req.headers.host || `localhost:${PORT}`;
    const request = new Request(`${proto}://${host}${req.url}`, { method: req.method, headers: req.headers });
    const response = await handle(request, env);
    res.writeHead(response.status, Object.fromEntries(response.headers));
    if (!response.body) return res.end();
    const body = Readable.fromWeb(response.body);
    req.on("close", () => body.destroy());
    body.on("error", () => res.destroy());
    body.pipe(res);
  } catch (e) {
    res.writeHead(500, { "Content-Type": "text/plain; charset=utf-8" });
    res.end("Error del proxy");
  }
}).listen(PORT, () => console.log(`Proxy NexumID en http://localhost:${PORT}`));
