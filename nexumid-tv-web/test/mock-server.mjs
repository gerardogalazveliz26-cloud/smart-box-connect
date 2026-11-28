// Servidor de prueba: sirve la app compilada, imita un panel Xtream y guarda activaciones
// cifradas exactamente como lo hace panel/index.html (WebCrypto PBKDF2 + AES-GCM).
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { webcrypto as wc } from "node:crypto";

const ROOT = path.resolve(process.argv[2] || "dist/www");
const MEDIA = process.argv[3] || "/tmp/claude-0/nxtest";
const PORT = Number(process.env.PORT || 8765);
const ACT_DIR = path.join(MEDIA, "act", "activaciones");
fs.mkdirSync(ACT_DIR, { recursive: true });

const enc = new TextEncoder();
const b64 = (u) => Buffer.from(u).toString("base64");
export async function fileId(code) {
  const h = new Uint8Array(await wc.subtle.digest("SHA-256", enc.encode("nexumid-activacion:" + code)));
  return [...h].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 32);
}
export async function encryptPayload(obj, code) {
  const salt = wc.getRandomValues(new Uint8Array(16)), iv = wc.getRandomValues(new Uint8Array(12));
  const base = await wc.subtle.importKey("raw", enc.encode(code), "PBKDF2", false, ["deriveKey"]);
  const key = await wc.subtle.deriveKey({ name: "PBKDF2", salt, iterations: 60000, hash: "SHA-256" }, base, { name: "AES-GCM", length: 256 }, false, ["encrypt"]);
  const ct = new Uint8Array(await wc.subtle.encrypt({ name: "AES-GCM", iv }, key, enc.encode(JSON.stringify(obj))));
  return { v: 1, iter: 60000, salt: b64(salt), iv: b64(iv), data: b64(ct) };
}

const cats = { live: [["1", "Noticias"], ["2", "Deportes"], ["3", "Películas 24/7"], ["9", "XXX Adultos"]], vod: [["10", "Estrenos"], ["11", "Acción"], ["12", "Comedia"]], series: [["20", "Drama"], ["21", "Animadas"]] };
const names = ["Canal 13 HD", "TVN", "Mega", "CNN Chile", "ESPN", "TNT Sports", "Fox Sports", "HBO", "Warner", "Discovery", "Cartoon Network", "Disney", "History", "Nat Geo", "AXN"];
const live = Array.from({ length: 45 }, (_, i) => ({ num: i + 1, name: names[i % names.length] + (i >= names.length ? " " + (Math.floor(i / names.length) + 1) : ""), stream_id: 100 + i, stream_icon: "/media/poster.jpg", category_id: String((i % 3) + 1), tv_archive: 0 }));
live.push({ num: 99, name: "Adulto 1", stream_id: 999, stream_icon: "", category_id: "9" });
const vod = Array.from({ length: 40 }, (_, i) => ({ stream_id: 500 + i, name: "Película de prueba " + (i + 1), stream_icon: "/media/poster.jpg", category_id: String(10 + (i % 3)), rating: (i % 10) / 1.2, added: String(1700000000 + i * 1000), container_extension: "webm" }));
const series = Array.from({ length: 14 }, (_, i) => ({ series_id: 800 + i, name: "Serie " + (i + 1), cover: "/media/poster.jpg", category_id: String(20 + (i % 2)), rating: "7.5", last_modified: String(1700000000 + i) }));

function json(res, o) { res.writeHead(200, { "Content-Type": "application/json", "Access-Control-Allow-Origin": "*" }); res.end(JSON.stringify(o)); }

function api(q, res) {
  if (q.get("username") !== "demo" || q.get("password") !== "1234") { json(res, { user_info: { auth: 0 } }); return; }
  const a = q.get("action"), cat = q.get("category_id");
  const by = (list) => (cat ? list.filter((x) => x.category_id === cat) : list);
  switch (a) {
    case null: return json(res, { user_info: { auth: 1, username: "demo", status: "Active", exp_date: String(Math.floor(Date.now() / 1000) + 86400 * 30), active_cons: "0", max_connections: "2", is_trial: "0" }, server_info: {} });
    case "get_live_categories": return json(res, cats.live.map(([id, n]) => ({ category_id: id, category_name: n })));
    case "get_vod_categories": return json(res, cats.vod.map(([id, n]) => ({ category_id: id, category_name: n })));
    case "get_series_categories": return json(res, cats.series.map(([id, n]) => ({ category_id: id, category_name: n })));
    case "get_live_streams": return json(res, by(live));
    case "get_vod_streams": return json(res, by(vod));
    case "get_series": return json(res, by(series));
    case "get_vod_info": return json(res, { info: { plot: "Una historia de prueba para comprobar la ficha de la película en el televisor Samsung.", cast: "Actor Uno, Actriz Dos", director: "Directora Tres", genre: "Acción", releasedate: "2024-05-01", duration_secs: 5400, rating: "8.1", backdrop_path: ["/media/poster.jpg"] }, movie_data: { name: "Película de prueba", container_extension: "webm" } });
    case "get_series_info": return json(res, { info: { name: "Serie de prueba", plot: "Serie con dos temporadas para probar episodios.", genre: "Drama", releaseDate: "2023", rating: "7.5", cover: "/media/poster.jpg" }, episodes: { 1: [1, 2, 3, 4, 5].map((n) => ({ id: String(9000 + n), episode_num: n, title: "Capítulo " + n, container_extension: "webm", season: 1, info: { plot: "Episodio " + n + " de la temporada 1", duration_secs: 2400 } })), 2: [1, 2].map((n) => ({ id: String(9100 + n), episode_num: n, title: "Regreso " + n, container_extension: "webm", season: 2, info: {} })) } });
    case "get_short_epg": {
      const now = Math.floor(Date.now() / 1000);
      return json(res, { epg_listings: [
        { title: Buffer.from("Noticiero central").toString("base64"), description: Buffer.from("Las noticias más importantes del día.").toString("base64"), start_timestamp: String(now - 1200), stop_timestamp: String(now + 2400) },
        { title: Buffer.from("Película de la tarde").toString("base64"), description: "", start_timestamp: String(now + 2400), stop_timestamp: String(now + 9600) },
      ] });
    }
    default: return json(res, []);
  }
}

function sendFile(res, file, req) {
  if (!fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404, { "Access-Control-Allow-Origin": "*" }); res.end("no"); return; }
  const ext = path.extname(file);
  const type = { ".html": "text/html; charset=utf-8", ".js": "text/javascript", ".css": "text/css", ".png": "image/png", ".jpg": "image/jpeg", ".webm": "video/webm", ".json": "application/json", ".xml": "text/xml" }[ext] || "application/octet-stream";
  const size = fs.statSync(file).size;
  const range = req.headers.range;
  if (range && ext === ".webm") {
    const m = /bytes=(\d+)-(\d*)/.exec(range);
    const s = Number(m[1]), e = m[2] ? Number(m[2]) : size - 1;
    res.writeHead(206, { "Content-Type": type, "Content-Range": `bytes ${s}-${e}/${size}`, "Accept-Ranges": "bytes", "Content-Length": e - s + 1 });
    fs.createReadStream(file, { start: s, end: e }).pipe(res);
    return;
  }
  res.writeHead(200, { "Content-Type": type, "Content-Length": size, "Access-Control-Allow-Origin": "*", "Accept-Ranges": "bytes", "Cache-Control": "no-store" });
  fs.createReadStream(file).pipe(res);
}

http.createServer(async (req, res) => {
  const u = new URL(req.url, "http://x");
  const p = decodeURIComponent(u.pathname);
  if (p === "/player_api.php") return api(u.searchParams, res);
  if (/^\/(live|movie|series)\//.test(p)) return sendFile(res, path.join(MEDIA, "clip.webm"), req);
  if (p.startsWith("/media/")) return sendFile(res, path.join(MEDIA, path.basename(p)), req);
  if (p.startsWith("/act/")) return sendFile(res, path.join(MEDIA, p), req);
  if (p === "/__activate" || p === "/__revoke") {
    const code = u.searchParams.get("code");
    const f = path.join(ACT_DIR, (await fileId(code)) + ".json");
    if (p === "/__revoke") { fs.rmSync(f, { force: true }); return json(res, { ok: true }); }
    const expires = Number(u.searchParams.get("expires") || 0);
    const payload = { lists: [{ name: "Lista del panel", server: "http://localhost:" + PORT, user: "demo", pass: "1234" }], updated: Date.now(), message: u.searchParams.get("msg") || "", expires };
    fs.writeFileSync(f, JSON.stringify(await encryptPayload(payload, code), null, 1));
    return json(res, { ok: true, file: path.basename(f) });
  }
  return sendFile(res, path.join(ROOT, p === "/" ? "index.html" : p), req);
}).listen(PORT, () => console.log("mock on", PORT));
