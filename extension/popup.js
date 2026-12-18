(function () {
  var $ = function (id) { return document.getElementById(id); };
  function ver(id, si) { $(id).classList.toggle("oculto", !si); }
  function msg(t, tipo) { $("msg").textContent = t || ""; $("msg").className = "msg " + (tipo || ""); }

  var info = null;          // datos del video actual
  var modo = "mp4";         // mp4 | mp3
  var elegida = null;       // opción seleccionada {calidad, etiqueta}
  var buscando = "";        // url que se está consultando
  var motorListo = false;

  // ---------- estado del motor ----------
  function revisarMotor() {
    return api("/api/estado").then(function (s) {
      var p = s.preparacion || { listo: true };
      if (p.error) { mostrarAviso("Error del motor", p.error, null, true); return false; }
      if (!p.listo) {
        mostrarAviso("Preparando el motor…", p.paso + " (solo la primera vez)", p.porcentaje);
        setTimeout(function () { revisarMotor().then(function (ok) { if (ok) cargarInfo(true); }); }, 700);
        return false;
      }
      ver("aviso", false); motorListo = true;
      return true;
    }).catch(function (e) {
      motorListo = false;
      if (e.sinPuente) {
        mostrarAviso("Falta activar el motor (solo una vez)",
          "Abre con doble clic el archivo Extension\\motor\\DescargadorVideos.exe y luego presiona Reintentar.", null, true);
      } else {
        mostrarAviso("No se pudo encender el motor", e.message === "motor-apagado" ? "Intenta de nuevo en unos segundos." : e.message, null, true);
      }
      return false;
    });
  }
  function mostrarAviso(t, texto, pct, boton) {
    ver("tarjeta", false); ver("aviso", true);
    $("avisoTitulo").textContent = t; $("avisoTexto").textContent = texto;
    ver("avisoBarra", pct != null); if (pct != null) $("avisoBarra").firstChild.style.width = pct + "%";
    ver("reintentar", !!boton);
  }
  $("reintentar").onclick = function () { revisarMotor().then(function (ok) { if (ok) cargarInfo(true); }); };

  // ---------- consulta del video ----------
  var tituloTab = "", urlTab = "";
  function idYoutube(u) {
    if (plataforma(u) !== "YouTube") return "";
    var m = /(?:[?&]v=|youtu\.be\/|shorts\/|live\/|embed\/)([A-Za-z0-9_-]{11})/.exec(u);
    return m ? m[1] : "";
  }
  // Vista previa al instante (título de la pestaña y miniatura de YouTube) mientras el motor busca las calidades
  function previa(url) {
    var id = idYoutube(url), plat = plataforma(url);
    var t = url === urlTab && tituloTab ? tituloTab.replace(/^\(\d+\)\s*/, "").replace(/ [-–] YouTube$/, "") : "";
    return { titulo: t || (plat ? "Video de " + plat : "Video"), miniatura: id ? "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg" : "",
      autor: "", duracion: 0, calidades: null, previa: true };
  }
  function mostrarInfo(i) {
    $("titulo").textContent = i.titulo;
    $("autor").textContent = [i.autor, tiempo(i.duracion)].filter(Boolean).join(" · ");
    if (i.miniatura) { if ($("mini").getAttribute("src") !== i.miniatura) $("mini").src = i.miniatura; ver("mini", true); } else ver("mini", false);
    ver("cargando", false); ver("cargandoTexto", false); ver("detalle", true);
    pintarOpciones();
  }
  var reloj;
  function cargarInfo(forzar) {
    var url = $("url").value.trim();
    var plat = plataforma(url);
    $("plataforma").textContent = plat; ver("plataforma", !!plat);
    if (!/^https?:\/\//.test(url)) { ver("tarjeta", false); return; }
    if (!motorListo) return;
    if (url === buscando && !forzar) return;
    buscando = url;
    ver("tarjeta", true); ver("errorInfo", false); $("descargar").disabled = false;
    info = previa(url);
    mostrarInfo(info);
    var inicio = Date.now();
    clearInterval(reloj);
    var estado = function () {
      var s = Math.round((Date.now() - inicio) / 1000);
      $("estadoCal").textContent = "Detectando calidades… " + s + " s" + (s >= 6 ? " · ya puedes descargar" : "");
    };
    estado(); ver("estadoCal", true); reloj = setInterval(estado, 1000);
    chrome.storage.local.get({ cookies: "" }, function (o) {
      api("/api/info", { url: url, cookies: o.cookies }).then(function (i) {
        if (buscando !== url) return;
        clearInterval(reloj); ver("estadoCal", false);
        info = i;
        if (!plat && i.sitio) { $("plataforma").textContent = i.sitio; ver("plataforma", true); }
        mostrarInfo(i);
      }).catch(function (e) {
        if (buscando !== url) return;
        clearInterval(reloj); ver("estadoCal", false);
        if (e.apagado) { revisarMotor(); return; }
        $("errorInfo").textContent = e.message; ver("errorInfo", true);
        $("descargar").disabled = true;
      });
    });
  }

  // ---------- opciones de calidad ----------
  function opcionesMp4() {
    if (info && info.previa) {
      return [1080, 720, 480, 360, 240, 144].map(function (h) { return { calidad: String(h), etiqueta: h + "p", sub: "", hd: h >= 720 }; });
    }
    var c = (info && info.calidades) || [];
    if (!c.length) return [{ calidad: "mejor", etiqueta: "Mejor", sub: "calidad", hd: false }];
    return c.map(function (q) {
      return { calidad: String(q.alto), etiqueta: q.alto + "p", sub: q.tamano ? "~" + mb(q.tamano) : "", hd: q.hd };
    });
  }
  function opcionesMp3() {
    var d = (info && info.duracion) || 0;
    return [320, 192, 128].map(function (k) {
      return { calidad: "mp3-" + k, etiqueta: k + " kbps", sub: d ? "~" + mb(d * k * 125) : "", hd: k === 320 };
    });
  }
  function pintarOpciones() {
    var ops = modo === "mp4" ? opcionesMp4() : opcionesMp3();
    $("tabMp4").classList.toggle("activa", modo === "mp4");
    $("tabMp3").classList.toggle("activa", modo === "mp3");
    // por defecto: 1080p o la mejor por debajo; en MP3, 192 kbps
    var def = ops[0];
    if (modo === "mp4") {
      for (var k = 0; k < ops.length; k++) if (parseInt(ops[k].calidad, 10) <= 1080) { def = ops[k]; break; }
    } else def = ops[1];
    if (!elegida || !ops.some(function (o) { return o.calidad === elegida.calidad; })) elegida = def;
    var cont = $("opciones"); cont.innerHTML = "";
    ops.forEach(function (o) {
      var b = document.createElement("button");
      b.className = "op" + (o.calidad === elegida.calidad ? " sel" : "");
      var t = document.createElement("b"); t.textContent = o.etiqueta; b.appendChild(t);
      var s = document.createElement("small"); s.textContent = o.sub || " "; b.appendChild(s);
      if (o.hd) { var h = document.createElement("span"); h.className = "hd"; h.textContent = modo === "mp4" ? "HD" : "HQ"; b.appendChild(h); }
      b.onclick = function () { elegida = o; pintarOpciones(); };
      cont.appendChild(b);
    });
    $("textoBoton").textContent = "Descargar " + (modo === "mp4" ? "MP4" : "MP3") + " · " + elegida.etiqueta;
  }
  $("tabMp4").onclick = function () { if (modo !== "mp4") { modo = "mp4"; elegida = null; pintarOpciones(); } };
  $("tabMp3").onclick = function () { if (modo !== "mp3") { modo = "mp3"; elegida = null; pintarOpciones(); } };

  $("descargar").onclick = function () {
    if (!info || !elegida) return;
    var b = this; b.disabled = true; msg("Enviando…");
    chrome.storage.local.get({ cookies: "" }, function (o) {
      chrome.runtime.sendMessage({
        tipo: "descargar", url: buscando, titulo: info.titulo, calidad: elegida.calidad,
        formato: modo === "mp4" ? "MP4" : "MP3", etiqueta: elegida.etiqueta, cookies: o.cookies
      }, function (r) {
        b.disabled = false;
        if (!r) { msg("No se pudo comunicar con la extensión.", "error"); return; }
        if (r.ok) msg("Descargando… puedes cerrar esta ventana.", "ok");
        else if (r.apagado) revisarMotor();
        else msg(r.error, "error");
      });
    });
  };

  // ---------- enlace: pestaña actual, pegar, escribir ----------
  var espera;
  $("url").addEventListener("input", function () { clearTimeout(espera); espera = setTimeout(cargarInfo, 500); });
  $("pegar").onclick = function () {
    navigator.clipboard.readText().then(function (t) {
      $("url").value = (t || "").trim(); cargarInfo();
    }).catch(function () { $("url").focus(); document.execCommand("paste"); setTimeout(cargarInfo, 50); });
  };

  // ---------- historial ----------
  function pintarLista(h) {
    var ul = $("lista"); ul.innerHTML = "";
    if (!h.length) {
      var v = document.createElement("li"); v.className = "vacio"; v.textContent = "Aún no hay descargas"; ul.appendChild(v);
      return;
    }
    h.forEach(function (x) {
      var li = document.createElement("li");
      var f = document.createElement("span"); f.className = "formato" + (x.formato === "MP3" ? " mp3" : ""); f.textContent = x.formato;
      var inf = document.createElement("div"); inf.className = "info";
      var n = document.createElement("div"); n.className = "nombre"; n.textContent = x.titulo; n.title = x.titulo;
      var e = document.createElement("div"); e.className = "estado";
      inf.appendChild(n); inf.appendChild(e);
      li.appendChild(f); li.appendChild(inf);
      if (x.estado === "listo") {
        e.textContent = ["Listo", x.etiqueta, mb(x.tamano)].filter(Boolean).join(" · ");
        if (x.descarga) {
          var ir = document.createElement("button"); ir.className = "ir"; ir.title = "Mostrar en la carpeta";
          ir.innerHTML = '<svg viewBox="0 0 24 24" width="17" height="17"><path fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" d="M3 6a1 1 0 0 1 1-1h5l2 2h9a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z"/></svg>';
          ir.onclick = function () { chrome.downloads.show(x.descarga); };
          li.appendChild(ir);
        }
      } else if (x.estado === "error") {
        e.className = "estado error"; e.textContent = "Error · " + (x.error || ""); e.title = x.error || "";
      } else {
        var p = x.porcentaje || 0;
        e.textContent = x.estado === "procesando" ? "Uniendo audio y video…" :
          x.estado === "entregando" ? "Guardando en Descargas…" :
          x.estado === "descargando" ? (p + "%" + (x.velocidad ? " · " + mb(x.velocidad) + "/s" : "") + (x.eta ? " · " + tiempo(x.eta) : "")) :
          "Iniciando…";
        var bar = document.createElement("div"); bar.className = "barra";
        var r = document.createElement("div"); r.style.width = p + "%"; bar.appendChild(r); inf.appendChild(bar);
      }
      ul.appendChild(li);
    });
  }
  leerHistorial().then(pintarLista);
  chrome.storage.onChanged.addListener(function (c) { if (c.historial) pintarLista(c.historial.newValue || []); });
  $("limpiar").onclick = function () {
    leerHistorial().then(function (h) {
      return guardarHistorial(h.filter(function (x) { return x.estado !== "listo" && x.estado !== "error"; }));
    });
  };
  $("carpeta").onclick = function () { chrome.downloads.showDefaultFolder(); };

  // ---------- paletas de colores ----------
  function aplicarTema(p) {
    var v = derivarTema(p);
    for (var k in v) document.documentElement.style.setProperty(k, v[k]);
    var c = $("vistaIcono"); dibujarIcono(c.getContext("2d"), 48, p); dibujarIcono($("logo").getContext("2d"), 44, p);
    $("cFondo").value = p.fondo; $("cTarjeta").value = p.tarjeta; $("cAcento").value = p.acento; $("cPrincipal").value = p.principal;
  }
  function pintarPaletas(actual) {
    var cont = $("paletas"); cont.innerHTML = "";
    PALETAS.forEach(function (p) {
      var b = document.createElement("button");
      b.className = "paleta" + (actual === p.id ? " sel" : "");
      var m = document.createElement("span"); m.className = "muestra"; m.style.background = p.fondo;
      [[p.tarjeta, "0", "0"], [p.acento, "50%", "0"], [p.principal, "50%", "50%"]].forEach(function (x) {
        var i = document.createElement("i"); i.style.background = x[0]; i.style.left = x[1]; i.style.top = x[2]; m.appendChild(i);
      });
      b.appendChild(m); b.appendChild(document.createTextNode(p.nombre));
      b.onclick = function () { chrome.storage.local.set({ tema: p.id }); aplicarTema(p); pintarPaletas(p.id); };
      cont.appendChild(b);
    });
  }
  function guardarPropio() {
    var p = { id: "propio", nombre: "Personalizada", fondo: $("cFondo").value, tarjeta: $("cTarjeta").value,
      acento: $("cAcento").value, principal: $("cPrincipal").value };
    chrome.storage.local.set({ tema: "propio", temaPropio: p }); aplicarTema(p); pintarPaletas("propio");
  }
  ["cFondo", "cTarjeta", "cAcento", "cPrincipal"].forEach(function (id) { $(id).addEventListener("input", guardarPropio); });
  $("abrirTema").onclick = function () {
    chrome.storage.local.get({ tema: "gx" }, function (o) { pintarPaletas(o.tema); ver("panelTema", true); });
  };
  $("cerrarTema").onclick = function () { ver("panelTema", false); };
  temaGuardado().then(aplicarTema);

  // ---------- inicio ----------
  mostrarAviso("Encendiendo el motor…", "Un momento.", null, false);
  chrome.tabs.query({ active: true, currentWindow: true }, function (tabs) {
    var t = tabs && tabs[0];
    if (t && t.url && /^https?:/.test(t.url)) { $("url").value = t.url; urlTab = t.url; tituloTab = t.title || ""; }
    revisarMotor().then(function (ok) { if (ok) cargarInfo(); else cargarPlataforma(); });
  });
  function cargarPlataforma() {
    var p = plataforma($("url").value); $("plataforma").textContent = p; ver("plataforma", !!p);
  }
})();
