// Prueba de punta a punta en Chromium: activación con el panel simulado, navegación y reproducción.
// Uso: node test/mock-server.mjs & node test/e2e.mjs [avplay]
import fs from "node:fs";
import { createRequire } from "node:module";
import { execSync } from "node:child_process";

// Playwright viene instalado globalmente en el entorno de pruebas.
const require = createRequire(import.meta.url);
let pw;
try { pw = require("playwright"); } catch (e) { pw = require(execSync("npm root -g").toString().trim() + "/playwright"); }
const { chromium } = pw;

const BASE = "http://localhost:8765";
const CODE = "ABCDE23456";
const SHOTS = process.env.SHOTS || "/tmp/claude-0/nxtest/shots";
const AVPLAY = process.argv[2] === "avplay";
fs.mkdirSync(SHOTS, { recursive: true });

const errors = [];
const browser = await chromium.launch();
// VIEWPORT=1280x720 simula un televisor HD (la app corre a 1280x720)
const vp = (process.env.VIEWPORT || "1920x1080").split("x").map(Number);
const page = await browser.newPage({ viewport: { width: vp[0], height: vp[1] } });
page.on("pageerror", (e) => errors.push("pageerror: " + e.message));
page.on("console", (m) => { if (m.type() === "error" && !/webapis\.js|favicon|404/.test(m.text())) errors.push("console: " + m.text()); });

await page.addInitScript(([code, avplay]) => {
  if (!localStorage.getItem("nx_code")) localStorage.setItem("nx_code", JSON.stringify(code));
  if (avplay) {
    // AVPlay simulado: registra las llamadas y reproduce con un <video> oculto para el tiempo.
    window.__av = [];
    let listener = {}, state = "NONE", t = 0, timer = 0;
    window.webapis = {
      productinfo: { getDuid: () => "TEST-DUID-0001", getRealModel: () => "QN55TEST", getModel: () => "QN55TEST" },
      avplay: {
        open(u) { window.__av.push("open " + u); state = "IDLE"; t = 0; },
        setListener(l) { listener = l; window.__av.push("setListener"); },
        setDisplayRect(x, y, w, h) { window.__av.push("rect " + [x, y, w, h].join(",")); },
        setDisplayMethod(m) { window.__av.push("method " + m); },
        setStreamingProperty(k) { window.__av.push("prop " + k); },
        setTimeoutForBuffering() {},
        prepareAsync(ok) { window.__av.push("prepareAsync"); state = "READY"; setTimeout(() => { listener.onbufferingstart && listener.onbufferingstart(); listener.onbufferingcomplete && listener.onbufferingcomplete(); ok(); }, 200); },
        play() { window.__av.push("play"); state = "PLAYING"; clearInterval(timer); timer = setInterval(() => { if (!window.__freeze) t += 500; listener.oncurrentplaytime && listener.oncurrentplaytime(t); }, 500); },
        pause() { window.__av.push("pause"); state = "PAUSED"; clearInterval(timer); },
        stop() { window.__av.push("stop"); clearInterval(timer); state = "IDLE"; },
        close() { window.__av.push("close"); state = "NONE"; },
        seekTo(ms, ok) { window.__av.push("seekTo " + ms); t = ms; ok && setTimeout(ok, 50); },
        getCurrentTime() { return t; }, getDuration() { return 3600000; }, getState() { return state; },
        getTotalTrackInfo() { return [{ index: 0, type: "VIDEO", extra_info: "{}" }, { index: 1, type: "AUDIO", extra_info: '{"language":"spa"}' }, { index: 2, type: "AUDIO", extra_info: '{"language":"eng"}' }, { index: 3, type: "TEXT", extra_info: '{"track_lang":"spa"}' }]; },
        setSelectTrack(type, i) { window.__av.push("track " + type + " " + i); },
        setSilentSubtitle(v) { window.__av.push("silent " + v); },
        suspend() {}, restore() {},
      },
    };
  }
}, [CODE, AVPLAY]);

let n = 0;
const shot = async (name) => { await page.waitForTimeout(500); await page.screenshot({ path: `${SHOTS}/${String(++n).padStart(2, "0")}-${name}.png` }); };
const key = async (k, times = 1) => { for (let i = 0; i < times; i++) { await page.keyboard.press(k); await page.waitForTimeout(160); } };
const text = (sel) => page.locator(sel).first().innerText();
const check = (cond, msg) => { if (!cond) { errors.push("FALLÓ: " + msg); console.log("✘", msg); } else console.log("✔", msg); };

await fetch(`${BASE}/__revoke?code=${CODE}`);
await page.goto(`${BASE}/index.html?act=${encodeURIComponent(BASE + "/act")}`);
await page.waitForTimeout(1800);
check((await text(".act-code")) === "NX-ABCDE-23456", "muestra el código del equipo");
await shot("activacion");

// el proveedor activa desde el panel (mismo cifrado que panel/index.html)
await fetch(`${BASE}/__activate?code=${CODE}&msg=${encodeURIComponent("Bienvenido a NexumID")}`);
await page.waitForSelector(".screen.home", { timeout: 25000 });
check(true, "se activa solo y entra al inicio");
await page.waitForTimeout(1200);
await shot("inicio");

// TV en vivo
await key("Enter");
await page.waitForSelector(".chans .vcell", { timeout: 10000 });
await page.waitForTimeout(800);
check(!(await page.locator(".cats").innerText()).includes("XXX"), "control parental oculta la categoría adulta");
await key("Enter");
await page.waitForTimeout(1500);
await shot("tv-en-vivo");
if (AVPLAY) {
  const log = await page.evaluate(() => window.__av);
  const p = log.lastIndexOf("play");
  check(p >= 0 && log.indexOf("rect 1130,150,740,416", p) > p, "la posición de la vista previa se vuelve a aplicar después de play");
  // canal congelado: el vigilante debe reconectar solo
  const opens = log.filter((x) => x.startsWith("open")).length;
  await page.evaluate(() => { window.__freeze = true; });
  await page.waitForTimeout(15000);
  await page.evaluate(() => { window.__freeze = false; });
  const opens2 = (await page.evaluate(() => window.__av)).filter((x) => x.startsWith("open")).length;
  check(opens2 > opens, "canal congelado se reconecta solo");
  await page.waitForTimeout(1500);
  // botón azul: cambia la escala de la vista previa (modos 2 y 3) y luego al reproductor web (modo 4)
  await key("b"); await page.waitForTimeout(300);
  check((await page.evaluate(() => window.__av)).includes("rect 753,100,493,277"), "modo 2 aplica la vista previa en escala HD");
  await key("b"); await page.waitForTimeout(300);
  check((await page.evaluate(() => window.__av)).includes("rect 565,75,370,208"), "modo 3 aplica la escala de modelos antiguos");
  await key("b"); await page.waitForTimeout(800);
  const web = await page.evaluate(() => { const v = document.getElementById("html5video"); return v ? { src: v.src, disp: v.style.display } : null; });
  check(web && /\.m3u8$/.test(web.src) && web.disp === "block", "modo 4 usa el reproductor web con HLS");
  await shot("tv-modo-web");
  await key("b"); await page.waitForTimeout(800);
  const back = await page.evaluate(() => ({ disp: document.getElementById("html5video").style.display, last: window.__av.filter((x) => x.startsWith("open")).pop() }));
  check(back.disp === "none" && /\.ts$/.test(back.last), "vuelve a AVPlay (modo 1) y oculta el reproductor web");
}
await key("Enter");
await page.waitForTimeout(1000);
check(await page.locator(".live.full").count() === 1, "segundo OK abre pantalla completa");
await key("ArrowRight");
await shot("tv-pantalla-completa");
await key("ArrowUp");
await page.waitForTimeout(700);
await key("Enter");
await page.waitForTimeout(400);
await shot("tv-opciones");
await key("Escape");
await key("Escape");
await page.waitForTimeout(300);
check(await page.locator(".live.full").count() === 0, "VOLVER sale de pantalla completa");
await key("r");
await key("Escape");
await key("Escape");
await page.waitForSelector(".screen.home");

// Películas
await key("ArrowRight");
await key("Enter");
await page.waitForSelector(".grid .vcell", { timeout: 10000 });
await page.waitForTimeout(800);
await key("ArrowRight");
await key("ArrowRight");
await shot("peliculas");
await key("Enter");
await page.waitForSelector(".detail-title");
await page.waitForTimeout(800);
await shot("ficha-pelicula");
await key("Enter");
await page.waitForTimeout(AVPLAY ? 2500 : 4000);
await shot("reproductor");
await key("ArrowRight", 3);
await page.waitForTimeout(1200);
await key("ArrowUp");
await page.waitForTimeout(300);
await shot("audio-subtitulos");
if (await page.locator(".dialog").count()) await key("Escape");
await key("Escape");
await page.waitForTimeout(600);
check((await page.locator(".detail-buttons").innerText()).includes("Continuar"), "guarda el progreso y ofrece continuar");
await key("Escape");
await key("Escape");
await key("Escape");
await page.waitForSelector(".screen.home");

// Series
await key("ArrowRight", 2);
await key("Enter");
await page.waitForSelector(".grid .vcell", { timeout: 10000 });
await page.waitForTimeout(600);
await key("ArrowRight");
await key("Enter");
await page.waitForSelector(".episodes .vcell", { timeout: 10000 });
await key("ArrowDown", 2);
await key("ArrowDown");
await shot("ficha-serie");
await key("Escape");
await key("Escape");
await key("Escape");

// Búsqueda
await page.waitForSelector(".screen.home");
await page.waitForTimeout(400);
check(await page.locator(".cw .vcell").count() > 0, "aparece en Seguir viendo");
await shot("inicio-seguir-viendo");
await key("ArrowLeft", 3);
await key("ArrowDown");
await key("Enter");
await page.waitForSelector(".search-input");
await key("Enter");
await page.keyboard.type("pel");
await page.waitForTimeout(1500);
await key("Enter");
await page.waitForTimeout(800);
await key("ArrowRight");
await key("Enter");
await page.waitForTimeout(500);
await shot("busqueda");
check((await page.locator(".tabs").innerText()).includes("Películas (40)"), "búsqueda encuentra películas");
await key("Escape");

// Ajustes
await page.waitForSelector(".screen.home");
await key("ArrowRight", 3);
await key("Enter");
await page.waitForSelector(".settings .srow");
await shot("ajustes");
await key("Escape");

if (AVPLAY) {
  const log = await page.evaluate(() => window.__av);
  console.log("AVPlay:", log.filter((x) => !/^rect/.test(x)).slice(0, 30).join(" | "));
  check(log.some((x) => /open http.*\/live\/demo\/1234\/\d+\.ts/.test(x)), "AVPlay abre la URL .ts del canal");
  check(log.some((x) => x.startsWith("seekTo")), "AVPlay recibe saltos");
  check(log.indexOf("prepareAsync") > log.indexOf("setListener"), "orden open → setListener → prepareAsync");
  check(log.indexOf("rect 1130,150,740,416") >= 0 && log.indexOf("rect 1130,150,740,416") < log.indexOf("prepareAsync"), "vista previa en coordenadas 1920x1080 antes de preparar");
  check(log.indexOf("rect 0,0,1920,1080") >= 0, "pantalla completa en 1920x1080");
}

// Baja desde el panel: al reiniciar la app vuelve a la pantalla de activación
await fetch(`${BASE}/__revoke?code=${CODE}`);
await page.reload();
await page.waitForSelector(".act-code", { timeout: 15000 });
check(true, "al dar de baja vuelve a la activación");

// Vencimiento
await fetch(`${BASE}/__activate?code=${CODE}&expires=${Date.now() - 1000}`);
await page.waitForTimeout(16500);
check((await text(".act-status")).includes("venció"), "servicio vencido se informa");
await shot("vencido");

console.log(errors.length ? "\nERRORES:\n" + errors.join("\n") : "\nSin errores");
await browser.close();
process.exit(errors.length ? 1 : 0);
