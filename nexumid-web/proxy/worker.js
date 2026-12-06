/**
 * Proxy de NexumID Web.
 *
 * El navegador no puede llamar directo a un servidor Xtream: el servidor no envía
 * cabeceras CORS y, si usa http://, una página https:// bloquea la conexión.
 * Este proxy recibe  /p?u=<url del servidor>  y devuelve la respuesta con CORS.
 *
 * - Solo deja pasar rutas de Xtream (player_api.php, /live/, /movie/, /series/, HLS).
 * - Reescribe las listas .m3u8 para que los segmentos también pasen por aquí.
 * - Respeta Range (adelantar/retroceder en películas).
 * - /time devuelve la hora del proxy (la app la usa para el vencimiento, no la del teléfono).
 *
 * Funciona como Cloudflare Worker (export default) y con Node (ver server.mjs).
 */

const UA = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) NexumIDIPTV/1.0";

const ALLOWED_PATH = [
  /\/player_api\.php$/i,
  /\/xmltv\.php$/i,
  /^\/(live|movie|series|timeshift)\//i,
  /^\/(hls|hlsr)\//i,
  /\.(m3u8|ts|m4s|aac|mp4|mkv|key)$/i,
];

const PASS_REQ_HEADERS = ["range", "if-range", "if-none-match", "if-modified-since"];
const PASS_RES_HEADERS = [
  "content-type", "content-length", "content-range", "accept-ranges",
  "etag", "last-modified", "cache-control",
];

function allowedOrigins(env) {
  return String((env && env.ALLOWED_ORIGINS) || "")
    .split(",").map((s) => s.trim()).filter(Boolean);
}

function cors(req, env, extra = {}) {
  const origin = req.headers.get("Origin");
  const list = allowedOrigins(env);
  const allow = !origin ? "*" : (list.length === 0 || list.includes(origin) ? origin : "null");
  return {
    "Access-Control-Allow-Origin": allow,
    "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
    "Access-Control-Allow-Headers": "Range, If-Range, Content-Type",
    "Access-Control-Expose-Headers": "Date, Content-Length, Content-Range, Accept-Ranges, X-Final-Url, X-Server-Time",
    "Access-Control-Max-Age": "86400",
    "Vary": "Origin",
    "X-Server-Time": String(Date.now()),
    ...extra,
  };
}

function text(req, env, status, msg) {
  return new Response(msg, { status, headers: cors(req, env, { "Content-Type": "text/plain; charset=utf-8" }) });
}

/** Bloquea localhost y redes privadas escritas como IP (evita usar el proxy para entrar a la red local). */
function isPrivateHost(host) {
  const h = host.replace(/^\[|\]$/g, "").toLowerCase();
  if (h === "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal")) return true;
  const m = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (m) {
    const [a, b] = [Number(m[1]), Number(m[2])];
    return a === 0 || a === 10 || a === 127 || (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 100 && b >= 64 && b <= 127) || a >= 224;
  }
  if (h.includes(":")) return h === "::" || h === "::1" || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80") || h.startsWith("::ffff:");
  return false;
}

function isPlaylist(url, ctype) {
  return /\.m3u8?$/i.test(url.pathname) || /mpegurl/i.test(ctype || "");
}

/** Reescribe cada URL de una lista HLS para que pase por el proxy. */
export function rewritePlaylist(body, baseUrl, proxyBase) {
  const wrap = (u) => {
    try { return `${proxyBase}?u=${encodeURIComponent(new URL(u, baseUrl).toString())}`; } catch (e) { return u; }
  };
  return body.split(/\r?\n/).map((line) => {
    const t = line.trim();
    if (!t) return line;
    if (t.startsWith("#")) return line.replace(/URI="([^"]+)"/g, (_, u) => `URI="${wrap(u)}"`);
    return wrap(t);
  }).join("\n");
}

export async function handle(req, env = {}) {
  const url = new URL(req.url);

  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: cors(req, env) });
  if (req.method !== "GET" && req.method !== "HEAD") return text(req, env, 405, "Método no permitido");

  const origin = req.headers.get("Origin");
  const list = allowedOrigins(env);
  if (origin && list.length && !list.includes(origin)) return text(req, env, 403, "Origen no permitido");

  if (url.pathname === "/time" || url.pathname === "/") {
    return new Response(JSON.stringify({ ok: true, time: Date.now() }), {
      headers: cors(req, env, { "Content-Type": "application/json", "Cache-Control": "no-store" }),
    });
  }
  if (url.pathname !== "/p") return text(req, env, 404, "No encontrado");

  let target;
  try { target = new URL(url.searchParams.get("u") || ""); } catch (e) { return text(req, env, 400, "Falta la dirección"); }
  if (target.protocol !== "http:" && target.protocol !== "https:") return text(req, env, 400, "Dirección no válida");
  if (isPrivateHost(target.hostname)) return text(req, env, 403, "Dirección no permitida");
  if (!ALLOWED_PATH.some((re) => re.test(target.pathname))) return text(req, env, 403, "Ruta no permitida");

  const headers = new Headers({ "User-Agent": (env && env.USER_AGENT) || UA, "Accept": "*/*" });
  for (const h of PASS_REQ_HEADERS) {
    const v = req.headers.get(h);
    if (v) headers.set(h, v);
  }

  let upstream;
  try {
    upstream = await fetch(target.toString(), { method: req.method, headers, redirect: "follow" });
  } catch (e) {
    return text(req, env, 502, "No se pudo conectar con el servidor: " + (e && e.message ? e.message : "error"));
  }

  const finalUrl = new URL(upstream.url || target.toString());
  const out = cors(req, env, { "X-Final-Url": finalUrl.origin });
  for (const h of PASS_RES_HEADERS) {
    const v = upstream.headers.get(h);
    if (v) out[h] = v;
  }

  if (req.method === "GET" && upstream.ok && isPlaylist(finalUrl, upstream.headers.get("content-type"))) {
    const body = await upstream.text();
    const proxyBase = `${(env && env.PUBLIC_URL ? String(env.PUBLIC_URL).replace(/\/+$/, "") : url.origin)}/p`;
    delete out["content-length"];
    out["content-type"] = "application/vnd.apple.mpegurl";
    out["cache-control"] = "no-store";
    return new Response(rewritePlaylist(body, finalUrl, proxyBase), { status: upstream.status, headers: out });
  }

  return new Response(req.method === "HEAD" ? null : upstream.body, { status: upstream.status, headers: out });
}

export default {
  fetch: (req, env) => handle(req, env),
};
