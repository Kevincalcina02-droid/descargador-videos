// Fondo de la extensión: menú del clic derecho, seguimiento de descargas y entrega
// del archivo al gestor de descargas del navegador.
if (typeof MOTOR === "undefined" && typeof importScripts === "function") {
  importScripts("temas.js", "comun.js");
}

// El ícono de la barra usa los colores de la paleta elegida
function actualizarIcono() { temaGuardado().then(aplicarIconoBarra); }
chrome.storage.onChanged.addListener(function (c) { if (c.tema || c.temaPropio) actualizarIcono(); });

function crearMenus() {
  chrome.contextMenus.removeAll(function () {
    chrome.contextMenus.create({ id: "dv-mp4", title: "Descargar video (MP4)", contexts: ["page", "video", "frame", "image"] });
    chrome.contextMenus.create({ id: "dv-mp3", title: "Descargar audio (MP3)", contexts: ["page", "video", "audio", "frame", "image"] });
    chrome.contextMenus.create({ id: "dv-enlace", title: "Descargar video de este enlace (MP4)", contexts: ["link"] });
  });
}
chrome.runtime.onInstalled.addListener(function () { crearMenus(); actualizarIcono(); });
if (chrome.runtime.onStartup) chrome.runtime.onStartup.addListener(function () { crearMenus(); actualizarIcono(); });

function avisar(titulo, texto) {
  chrome.notifications.create("", {
    type: "basic", iconUrl: chrome.runtime.getURL("iconos/icono128.png"), title: titulo, message: texto
  });
}

function insignia(n) {
  chrome.action.setBadgeBackgroundColor({ color: "#f5a524" });
  chrome.action.setBadgeText({ text: n ? String(n) : "" });
}

// Cola para no pisar el historial con escrituras simultáneas
var cola = Promise.resolve();
function modificarHistorial(fn) {
  cola = cola.then(function () {
    return leerHistorial().then(function (h) { var r = fn(h); return guardarHistorial(h).then(function () { return r; }); });
  });
  return cola;
}

var revisando = false;
function revisar() {
  if (revisando) return;
  revisando = true;
  leerHistorial().then(function (h) {
    var activos = h.filter(function (x) { return x.estado !== "listo" && x.estado !== "error"; });
    if (!activos.length) { insignia(0); revisando = false; return; }
    return api("/api/trabajos").then(function (trabajos) {
      var porId = {};
      trabajos.forEach(function (t) { porId[t.id] = t; });
      var entregar = [];
      return modificarHistorial(function (h2) {
        var n = 0;
        h2.forEach(function (x) {
          if (x.estado === "listo" || x.estado === "error" || x.estado === "entregando") return;
          var t = porId[x.id];
          if (!t) { x.estado = "error"; x.error = "El motor se cerró durante la descarga."; return; }
          x.porcentaje = t.porcentaje; x.velocidad = t.velocidad; x.eta = t.eta;
          if (t.estado === "listo") {
            x.estado = "entregando"; x.tamano = t.tamano; x.nombre = t.nombre;
            entregar.push(x.id);
          } else if (t.estado === "error") {
            x.estado = "error"; x.error = t.error;
            avisar("No se pudo descargar", (x.titulo ? x.titulo + "\n" : "") + t.error);
          } else { x.estado = t.estado; n++; }
        });
        insignia(n + entregar.length);
        return n;
      }).then(function (n) {
        entregar.forEach(entregarArchivo);
        revisando = false;
        if (n) setTimeout(revisar, 1000);
      });
    });
  }).catch(function () { revisando = false; setTimeout(revisar, 4000); });
}

// Cuando el navegador terminó de guardar el archivo, el motor borra su copia temporal
// (así el video no ocupa espacio dos veces). No enciende el motor si está apagado.
var porDescarga = {};
function liberar(jobId) {
  fetch(MOTOR + "/api/liberar", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ id: jobId }) })
    .catch(function () {});
}
chrome.downloads.onChanged.addListener(function (d) {
  if (d.state && d.state.current === "complete" && porDescarga[d.id]) {
    liberar(porDescarga[d.id]);
    delete porDescarga[d.id];
  }
});

// Pasa el archivo terminado al gestor de descargas del navegador (carpeta Descargas)
function entregarArchivo(id) {
  chrome.downloads.download({ url: MOTOR + "/api/archivo/" + id, conflictAction: "uniquify" }, function (did) {
    var err = chrome.runtime.lastError;
    if (did) {
      porDescarga[did] = id;
      // por si terminó antes de que llegara este aviso (archivos chicos)
      chrome.downloads.search({ id: did }, function (r) {
        if (r && r[0] && r[0].state === "complete") { liberar(id); delete porDescarga[did]; }
      });
    }
    modificarHistorial(function (h) {
      h.forEach(function (x) {
        if (x.id !== id) return;
        if (err || !did) { x.estado = "error"; x.error = "El navegador no aceptó la descarga."; }
        else { x.estado = "listo"; x.descarga = did; }
      });
    }).then(function () { revisar(); });
  });
}

chrome.alarms.create("dv-revisar", { periodInMinutes: 0.5 });
chrome.alarms.onAlarm.addListener(function (a) { if (a.name === "dv-revisar") revisar(); });

// Inicia una descarga en el motor y la agrega al historial
function iniciar(m) {
  return api("/api/descargar", {
    url: m.url, titulo: m.titulo || "", calidad: m.calidad || "mejor", cookies: m.cookies || "", destino: "navegador"
  }).then(function (r) {
    return modificarHistorial(function (h) {
      h.unshift({
        id: r.id, titulo: m.titulo || m.url, formato: m.formato || "MP4", etiqueta: m.etiqueta || "",
        estado: "iniciando", porcentaje: 0, fecha: Date.now()
      });
    }).then(function () { revisar(); return r; });
  });
}

chrome.contextMenus.onClicked.addListener(function (info, tab) {
  var enlace = info.menuItemId === "dv-enlace";
  var url = enlace ? info.linkUrl : (info.pageUrl || (tab && tab.url));
  if (!url || !/^https?:/.test(url)) { avisar("Descargador", "Esta página no tiene un enlace válido."); return; }
  var mp3 = info.menuItemId === "dv-mp3";
  chrome.storage.local.get({ cookies: "" }, function (o) {
    iniciar({
      url: url, titulo: enlace ? (info.selectionText || url) : ((tab && tab.title) || url),
      calidad: mp3 ? "mp3-192" : "1080", formato: mp3 ? "MP3" : "MP4", etiqueta: mp3 ? "192 kbps" : "hasta 1080p",
      cookies: o.cookies
    }).catch(function (e) {
      avisar(e.sinPuente ? "Falta activar el motor" : "No se pudo descargar",
        e.sinPuente ? "Abre una vez Extension\\motor\\DescargadorVideos.exe con doble clic." : e.message);
    });
  });
});

chrome.runtime.onMessage.addListener(function (m, remitente, responder) {
  if (m && m.tipo === "descargar") {
    iniciar(m).then(function (r) { responder({ ok: true, id: r.id }); },
      function (e) { responder({ ok: false, apagado: !!e.apagado, error: e.message }); });
    return true;
  }
});

revisar();
actualizarIcono();
