/* SBC TV - reproductor de canales para Samsung Tizen, Android TV, celular y PC.
 * Escrito en ES5 para funcionar en televisores Samsung antiguos. */
(function () {
  "use strict";

  var CFG = window.SBC_CONFIG || {};
  var TODAS = "Todos";

  // Teclas del control remoto (Tizen) y del teclado.
  var K = {
    IZQ: 37, ARR: 38, DER: 39, ABA: 40, OK: 13,
    ATRAS: 10009, ESC: 27, RETROCESO: 8,
    CH_MAS: 427, CH_MENOS: 428, PAG_ARR: 33, PAG_ABA: 34,
    INFO: 457
  };

  var $ = function (id) { return document.getElementById(id); };
  var video = $("video");

  var canales = [];        // todos los canales
  var visibles = [];       // canales de la categoría actual
  var categorias = [];
  var catActual = 0;
  var foco = 0;            // índice en "visibles" del canal con foco
  var sonando = null;      // canal reproduciéndose
  var hls = null;
  var tInfo = null, tMarcado = null, tReintento = null;
  var marcado = "";

  /* ---------- Utilidades ---------- */

  function guardar(k, v) { try { localStorage.setItem("sbctv_" + k, v); } catch (e) {} }
  function leer(k) { try { return localStorage.getItem("sbctv_" + k); } catch (e) { return null; } }

  function iniciales(nombre) {
    var p = String(nombre).replace(/[^\w\sáéíóúñ]/gi, "").split(/\s+/);
    return ((p[0] || "").charAt(0) + (p[1] || "").charAt(0)).toUpperCase();
  }

  function estado(txt) {
    var e = $("estado");
    if (txt) { e.textContent = txt; e.classList.remove("oculto"); }
    else e.classList.add("oculto");
  }

  function pedir(url, ok, error) {
    var x = new XMLHttpRequest();
    x.open("GET", url, true);
    x.onreadystatechange = function () {
      if (x.readyState !== 4) return;
      // status 0 = archivo local dentro del paquete .wgt
      if (x.status === 200 || (x.status === 0 && x.responseText)) ok(x.responseText);
      else error("No se pudo cargar la lista (" + x.status + ")");
    };
    x.send();
  }

  /* ---------- Carga de canales ---------- */

  function leerM3U(txt) {
    var lineas = txt.split(/\r?\n/), lista = [], actual = null, n = 1;
    for (var i = 0; i < lineas.length; i++) {
      var l = lineas[i].trim();
      if (!l) continue;
      if (l.indexOf("#EXTINF") === 0) {
        var attr = function (nombre) {
          var m = l.match(new RegExp(nombre + '="([^"]*)"', "i"));
          return m ? m[1] : "";
        };
        var coma = l.lastIndexOf(",");
        actual = {
          nombre: coma >= 0 ? l.substring(coma + 1).trim() : "Canal",
          logo: attr("tvg-logo"),
          categoria: attr("group-title") || "General",
          numero: parseInt(attr("tvg-chno"), 10) || null
        };
      } else if (l.charAt(0) !== "#") {
        actual = actual || { nombre: "Canal " + n, logo: "", categoria: "General" };
        actual.url = l;
        lista.push(actual);
        actual = null;
        n++;
      }
    }
    return lista;
  }

  function leerFuente(txt) {
    if (/^\s*#EXTM3U/.test(txt)) return leerM3U(txt);
    var d = JSON.parse(txt);
    return d.canales || d;
  }

  function preparar(lista) {
    var usados = {}, siguiente = 1, cats = {};
    canales = [];
    for (var i = 0; i < lista.length; i++) {
      var c = lista[i];
      if (!c || !c.url) continue;
      var num = parseInt(c.numero, 10);
      if (!num || usados[num]) { while (usados[siguiente]) siguiente++; num = siguiente; }
      usados[num] = true;
      var cat = c.categoria || "General";
      cats[cat] = true;
      canales.push({ numero: num, nombre: c.nombre || ("Canal " + num), categoria: cat, logo: c.logo || "", url: c.url });
    }
    canales.sort(function (a, b) { return a.numero - b.numero; });
    categorias = [TODAS].concat(Object.keys(cats));
  }

  /* ---------- Interfaz ---------- */

  function pintarCategorias() {
    var nav = $("categorias");
    nav.innerHTML = "";
    for (var i = 0; i < categorias.length; i++) {
      var b = document.createElement("div");
      b.className = "cat" + (i === catActual ? " activa" : "");
      b.textContent = categorias[i];
      b.setAttribute("data-i", i);
      b.onclick = function () { cambiarCategoria(parseInt(this.getAttribute("data-i"), 10)); };
      nav.appendChild(b);
    }
    var act = nav.children[catActual];
    if (act && act.scrollIntoView) act.scrollIntoView({ block: "nearest", inline: "nearest" });
  }

  function pintarLista() {
    var cat = categorias[catActual];
    visibles = cat === TODAS ? canales.slice() : canales.filter(function (c) { return c.categoria === cat; });
    var ul = $("lista");
    ul.innerHTML = "";
    if (!visibles.length) {
      ul.innerHTML = '<li class="vacio">No hay canales. Agrega tus canales en <b>canales.json</b> o cambia la FUENTE en <b>config.js</b>.</li>';
      return;
    }
    for (var i = 0; i < visibles.length; i++) {
      var c = visibles[i];
      var li = document.createElement("li");
      li.className = "canal" + (sonando === c ? " sonando" : "");
      li.setAttribute("data-i", i);
      var logo = c.logo
        ? '<span class="logo" style="background-image:url(\'' + c.logo.replace(/'/g, "%27") + '\')"></span>'
        : '<span class="logo">' + iniciales(c.nombre) + "</span>";
      li.innerHTML = '<span class="num"></span>' + logo + '<span class="nom"></span>';
      li.querySelector(".num").textContent = c.numero;
      li.querySelector(".nom").textContent = c.nombre;
      li.onclick = function () {
        var idx = parseInt(this.getAttribute("data-i"), 10);
        if (idx === foco && sonando === visibles[idx]) pantallaCompleta(true);
        else { ponerFoco(idx); reproducir(visibles[idx]); }
      };
      ul.appendChild(li);
    }
    if (foco >= visibles.length) foco = visibles.length - 1;
    ponerFoco(Math.max(foco, 0));
  }

  function ponerFoco(i) {
    var items = $("lista").children;
    if (!visibles.length) return;
    if (items[foco]) items[foco].classList.remove("foco");
    foco = (i + visibles.length) % visibles.length;
    var li = items[foco];
    if (li) {
      li.classList.add("foco");
      if (li.scrollIntoView) li.scrollIntoView({ block: "nearest" });
    }
  }

  function marcarSonando() {
    var items = $("lista").children;
    for (var i = 0; i < items.length; i++) {
      items[i].classList.toggle("sonando", visibles[i] === sonando);
    }
  }

  function cambiarCategoria(i) {
    catActual = (i + categorias.length) % categorias.length;
    foco = 0;
    pintarCategorias();
    pintarLista();
    guardar("cat", categorias[catActual]);
  }

  function mostrarInfo(c) {
    $("info-num").textContent = c.numero;
    $("info-nombre").textContent = c.nombre;
    $("info-logo").setAttribute("src", c.logo || "");
    $("info").classList.remove("oculto");
    clearTimeout(tInfo);
    tInfo = setTimeout(function () { $("info").classList.add("oculto"); }, 4000);
  }

  function pantallaCompleta(si) {
    document.body.classList.toggle("completa", !!si);
    if (si && sonando) mostrarInfo(sonando);
  }

  function reloj() {
    var d = new Date(), m = d.getMinutes();
    $("reloj").textContent = d.getHours() + ":" + (m < 10 ? "0" : "") + m;
  }

  /* ---------- Reproductor ---------- */

  function detener() {
    clearTimeout(tReintento);
    if (hls) { hls.destroy(); hls = null; }
    video.removeAttribute("src");
    try { video.load(); } catch (e) {}
  }

  function programarReintento() {
    clearTimeout(tReintento);
    var c = sonando;
    tReintento = setTimeout(function () {
      if (sonando === c) { estado("Reconectando…"); reproducir(c, true); }
    }, (CFG.REINTENTO_SEG || 8) * 1000);
  }

  function reproducir(c, esReintento) {
    if (!c) return;
    detener();
    sonando = c;
    marcarSonando();
    if (!esReintento) mostrarInfo(c);
    estado("Cargando " + c.nombre + "…");
    guardar("canal", c.numero);

    var esHLS = /\.m3u8(\?|$)/i.test(c.url) || /m3u8/i.test(c.url);
    var nativo = video.canPlayType("application/vnd.apple.mpegurl");

    if (esHLS && window.Hls && Hls.isSupported() && !nativo) {
      hls = new Hls({ enableWorker: true, lowLatencyMode: false, maxBufferLength: 30 });
      hls.on(Hls.Events.ERROR, function (ev, data) {
        if (!data.fatal) return;
        if (data.type === Hls.ErrorTypes.MEDIA_ERROR) { hls.recoverMediaError(); return; }
        estado("Sin señal. Reintentando…");
        programarReintento();
      });
      hls.loadSource(c.url);
      hls.attachMedia(video);
      hls.on(Hls.Events.MANIFEST_PARSED, function () { intentarPlay(); });
    } else {
      // Samsung Tizen y Safari reproducen HLS de forma nativa; MP4 en todos.
      video.src = c.url;
      intentarPlay();
    }
    programarReintento();
  }

  function intentarPlay() {
    var p = video.play();
    if (p && p.catch) p.catch(function (err) {
      if (!err || err.name !== "NotAllowedError") return;
      // El navegador bloqueó la reproducción con sonido: probar en silencio.
      video.muted = true;
      var p2 = video.play();
      if (p2 && p2.catch) p2.catch(function () {});
      estado("Toca la pantalla para activar el sonido");
    });
  }

  video.addEventListener("playing", function () { clearTimeout(tReintento); estado(""); });
  video.addEventListener("waiting", function () { estado("Cargando…"); programarReintento(); });
  video.addEventListener("error", function () { estado("Sin señal. Reintentando…"); programarReintento(); });
  video.addEventListener("ended", function () { programarReintento(); });
  $("pantalla").addEventListener("click", function () {
    if (video.muted) { video.muted = false; estado(""); return; }
    pantallaCompleta(!document.body.classList.contains("completa"));
  });

  function zapping(paso) {
    if (!canales.length) return;
    var i = sonando ? canales.indexOf(sonando) : -1;
    var c = canales[(i + paso + canales.length) % canales.length];
    reproducir(c);
    var j = visibles.indexOf(c);
    if (j >= 0) ponerFoco(j);
  }

  function marcarNumero(d) {
    marcado = (marcado + d).slice(-4);
    var m = $("marcado");
    m.textContent = marcado;
    m.classList.remove("oculto");
    clearTimeout(tMarcado);
    tMarcado = setTimeout(function () {
      var n = parseInt(marcado, 10);
      marcado = "";
      m.classList.add("oculto");
      for (var i = 0; i < canales.length; i++) {
        if (canales[i].numero === n) {
          reproducir(canales[i]);
          var j = visibles.indexOf(canales[i]);
          if (j >= 0) ponerFoco(j);
          return;
        }
      }
      estado("No existe el canal " + n);
      setTimeout(function () { if (!video.paused) estado(""); }, 1500);
    }, 1500);
  }

  /* ---------- Control remoto / teclado ---------- */

  function salir() {
    try { if (window.tizen) { tizen.application.getCurrentApplication().exit(); return; } } catch (e) {}
  }

  document.addEventListener("keydown", function (e) {
    var k = e.keyCode;
    var completa = document.body.classList.contains("completa");

    if (k >= 48 && k <= 57) { marcarNumero(k - 48); e.preventDefault(); return; }
    if (k >= 96 && k <= 105) { marcarNumero(k - 96); e.preventDefault(); return; }

    switch (k) {
      case K.CH_MAS: case K.PAG_ARR: zapping(1); break;
      case K.CH_MENOS: case K.PAG_ABA: zapping(-1); break;
      case K.INFO: if (sonando) mostrarInfo(sonando); break;
      case K.ARR:
        if (completa) zapping(1); else ponerFoco(foco - 1);
        break;
      case K.ABA:
        if (completa) zapping(-1); else ponerFoco(foco + 1);
        break;
      case K.IZQ: if (!completa) cambiarCategoria(catActual - 1); break;
      case K.DER: if (!completa) cambiarCategoria(catActual + 1); break;
      case K.OK:
        if (completa) { if (sonando) mostrarInfo(sonando); break; }
        if (visibles[foco] && sonando === visibles[foco]) pantallaCompleta(true);
        else reproducir(visibles[foco]);
        break;
      case K.ATRAS: case K.ESC: case K.RETROCESO:
        if (completa) pantallaCompleta(false); else salir();
        break;
      default: return;
    }
    e.preventDefault();
  });

  function registrarTeclasTizen() {
    try {
      if (!window.tizen || !tizen.tvinputdevice) return;
      var teclas = ["ChannelUp", "ChannelDown", "Info",
        "0", "1", "2", "3", "4", "5", "6", "7", "8", "9"];
      for (var i = 0; i < teclas.length; i++) {
        try { tizen.tvinputdevice.registerKey(teclas[i]); } catch (e) {}
      }
    } catch (e) {}
  }

  /* ---------- Inicio ---------- */

  function iniciar() {
    registrarTeclasTizen();
    reloj();
    setInterval(reloj, 15000);
    estado("Cargando canales…");

    pedir(CFG.FUENTE || "canales.json", function (txt) {
      try { preparar(leerFuente(txt)); }
      catch (e) { estado("La lista de canales tiene un error de formato"); return; }

      var catGuardada = leer("cat");
      var ci = categorias.indexOf(catGuardada);
      catActual = ci > 0 ? ci : 0;
      pintarCategorias();
      pintarLista();
      estado(canales.length ? "Elige un canal" : "No hay canales cargados");

      if (CFG.RECORDAR_CANAL !== false) {
        var n = parseInt(leer("canal"), 10);
        for (var i = 0; i < canales.length; i++) {
          if (canales[i].numero === n) {
            var j = visibles.indexOf(canales[i]);
            if (j >= 0) ponerFoco(j);
            reproducir(canales[i]);
            break;
          }
        }
      }
    }, function (msg) { estado(msg); });
  }

  iniciar();
})();
