// Compila la app y arma el paquete .wgt para Samsung (sin firmar: se firma al instalar).
import { build } from "esbuild";
import { execSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";

const pkg = JSON.parse(fs.readFileSync("package.json", "utf8"));
const version = pkg.version;
const out = "dist/www";
fs.rmSync("dist", { recursive: true, force: true });
fs.mkdirSync(out + "/img", { recursive: true });

await build({
  entryPoints: ["src/js/main.js"],
  bundle: true,
  minify: true,
  format: "iife",
  // Tizen 3.0 (2017) usa Chromium 47: let/const/clases funcionan en modo estricto;
  // async/await, desestructuración y parámetros por defecto se convierten.
  target: ["es2015"],
  supported: { "default-argument": false, "rest-argument": false, "object-rest-spread": false, "optional-chain": false, "nullish-coalescing": false },
  banner: { js: '"use strict";' },
  define: { __VERSION__: JSON.stringify(version) },
  outfile: out + "/app.js",
  logLevel: "warning",
});
fs.copyFileSync("src/index.html", out + "/index.html");
fs.copyFileSync("src/style.css", out + "/style.css");
for (const f of fs.readdirSync("src/img")) fs.copyFileSync(path.join("src/img", f), path.join(out, "img", f));
fs.copyFileSync("tizen/icon.png", out + "/icon.png");
fs.writeFileSync(out + "/config.xml", fs.readFileSync("tizen/config.xml", "utf8").replace("@VERSION@", version));

const wgt = `dist/NexumID-IPTV-Samsung-${version}.wgt`;
execSync(`cd ${out} && zip -qr -X ../${path.basename(wgt)} config.xml index.html style.css app.js icon.png img`);
console.log("Listo:", wgt, (fs.statSync(wgt).size / 1024).toFixed(0) + " KB");
