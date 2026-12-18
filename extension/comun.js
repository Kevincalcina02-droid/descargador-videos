// Funciones compartidas entre el botón (popup) y el fondo (background).
var MOTOR = "http://127.0.0.1:8765";

var HOST = "com.kevin.descargador";

// Enciende el motor (incluido en la carpeta de la extensión) por Native Messaging.
var encendiendo = null;
function encenderMotor() {
  if (encendiendo) return encendiendo;
  encendiendo = new Promise(function (ok, mal) {
    try {
      chrome.runtime.sendNativeMessage(HOST, { accion: "iniciar" }, function (r) {
        var e = chrome.runtime.lastError;
        if (e || !r || !r.ok) {
          var err = new Error(e ? e.message : ((r && r.error) || "sin respuesta del motor"));
          err.apagado = true;
          err.sinPuente = !!e && /not found|no se encontr|specified native|not allowed|forbidden|no such|manifest/i.test(e.message);
          mal(err);
        } else ok();
      });
    } catch (x) { x.apagado = true; x.sinPuente = true; mal(x); }
  });
  encendiendo.then(fin, fin);
  function fin() { setTimeout(function () { encendiendo = null; }, 3000); }
  return encendiendo;
}

function api(ruta, cuerpo, reintento) {
  var op = cuerpo === undefined ? {} : {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(cuerpo)
  };
  return fetch(MOTOR + ruta, op).then(function (r) {
    return r.json().catch(function () { return {}; }).then(function (j) {
      if (!r.ok) throw new Error(j.error || ("Error " + r.status));
      return j;
    });
  }, function () {
    if (reintento) { var e = new Error("motor-apagado"); e.apagado = true; throw e; }
    // el motor está apagado: encenderlo y volver a intentar
    return encenderMotor().then(function () { return api(ruta, cuerpo, true); });
  });
}

function mb(b) {
  if (!b) return "";
  return b >= 1073741824 ? (b / 1073741824).toFixed(2) + " GB" : (b / 1048576).toFixed(1) + " MB";
}

function tiempo(s) {
  if (!s && s !== 0) return "";
  s = Math.round(s);
  var h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), x = s % 60;
  return (h ? h + ":" + (m < 10 ? "0" : "") : "") + m + ":" + (x < 10 ? "0" : "") + x;
}

var PLATAFORMAS = [
  [/(^|\.)(youtube\.com|youtu\.be)$/, "YouTube"], [/(^|\.)instagram\.com$/, "Instagram"],
  [/(^|\.)(x\.com|twitter\.com)$/, "X"], [/(^|\.)tiktok\.com$/, "TikTok"],
  [/(^|\.)(facebook\.com|fb\.watch)$/, "Facebook"], [/(^|\.)twitch\.tv$/, "Twitch"],
  [/(^|\.)kick\.com$/, "Kick"], [/(^|\.)vimeo\.com$/, "Vimeo"], [/(^|\.)reddit\.com$/, "Reddit"],
  [/(^|\.)soundcloud\.com$/, "SoundCloud"], [/(^|\.)dailymotion\.com$/, "Dailymotion"],
  [/(^|\.)threads\.net$/, "Threads"], [/(^|\.)pinterest\.[a-z.]+$/, "Pinterest"]
];
function plataforma(url) {
  try {
    var h = new URL(url).hostname.replace(/^www\.|^m\./, "");
    for (var i = 0; i < PLATAFORMAS.length; i++) if (PLATAFORMAS[i][0].test(h)) return PLATAFORMAS[i][1];
  } catch (e) {}
  return "";
}

// Historial de descargas guardado en la extensión
function leerHistorial() {
  return new Promise(function (ok) { chrome.storage.local.get({ historial: [] }, function (o) { ok(o.historial); }); });
}
function guardarHistorial(h) {
  return new Promise(function (ok) { chrome.storage.local.set({ historial: h.slice(0, 30) }, ok); });
}
