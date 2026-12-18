// Paletas de colores: las mismas que usa la app del celular.
var PALETAS = [
  { id: "gx",      nombre: "Morado GX",  fondo: "#1c1838", tarjeta: "#27224d", acento: "#8b7cf6", principal: "#f5a524" },
  { id: "gamer",   nombre: "Rojo gamer", fondo: "#150c10", tarjeta: "#25141b", acento: "#ff4d6d", principal: "#fa1e4e" },
  { id: "oceano",  nombre: "Océano",     fondo: "#0b1622", tarjeta: "#13263a", acento: "#38bdf8", principal: "#22d3ee" },
  { id: "bosque",  nombre: "Bosque",     fondo: "#0e1912", tarjeta: "#17291e", acento: "#4ade80", principal: "#22c55e" },
  { id: "atardecer", nombre: "Atardecer", fondo: "#1d1210", tarjeta: "#2d1c18", acento: "#fb923c", principal: "#f97316" },
  { id: "rosa",    nombre: "Rosa",       fondo: "#1d1020", tarjeta: "#2c1832", acento: "#f472b6", principal: "#ec4899" },
  { id: "noche",   nombre: "Negro",      fondo: "#0a0a0b", tarjeta: "#18181b", acento: "#a1a1aa", principal: "#fafafa" },
  { id: "claro",   nombre: "Claro",      fondo: "#f4f3fa", tarjeta: "#ffffff", acento: "#6d5dfc", principal: "#f59e0b" }
];

function hexRgb(h) {
  h = h.replace("#", "");
  if (h.length === 3) h = h.replace(/./g, "$&$&");
  var n = parseInt(h, 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}
function rgbHex(c) {
  return "#" + c.map(function (v) { v = Math.max(0, Math.min(255, Math.round(v))); return (v < 16 ? "0" : "") + v.toString(16); }).join("");
}
function mezclar(a, b, t) {
  var x = hexRgb(a), y = hexRgb(b);
  return rgbHex([0, 1, 2].map(function (i) { return x[i] + (y[i] - x[i]) * t; }));
}
function luminancia(h) {
  var c = hexRgb(h).map(function (v) { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); });
  return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
}

// A partir de 4 colores base calcula todos los tonos de la interfaz
function derivarTema(p) {
  var claro = luminancia(p.fondo) > 0.5;
  var texto = claro ? "#1c1838" : "#f1efff";
  return {
    "--fondo": p.fondo,
    "--tarjeta": p.tarjeta,
    "--tarjeta2": mezclar(p.tarjeta, p.acento, 0.14),
    "--hondo": mezclar(p.fondo, claro ? "#ffffff" : "#000000", 0.25),
    "--borde": mezclar(p.tarjeta, p.acento, 0.28),
    "--texto": texto,
    "--sub": mezclar(texto, p.fondo, 0.38),
    "--acento": p.acento,
    "--naranja": p.principal,
    "--sobre-principal": luminancia(p.principal) > 0.35 ? "#16131f" : "#ffffff",
    "--chip": mezclar(p.tarjeta, p.acento, 0.3),
    "--sobre-acento": luminancia(p.acento) > 0.4 ? "#16131f" : "#ffffff"
  };
}

function temaGuardado() {
  return new Promise(function (ok) {
    chrome.storage.local.get({ tema: "gx", temaPropio: null }, function (o) {
      var p = PALETAS[0];
      if (o.tema === "propio" && o.temaPropio) p = o.temaPropio;
      else PALETAS.forEach(function (x) { if (x.id === o.tema) p = x; });
      ok(p);
    });
  });
}

// Dibuja el ícono (fondo redondeado + flecha de descarga) con la paleta
function dibujarIcono(ctx, n, p) {
  var r = n * 0.24;
  ctx.clearRect(0, 0, n, n);
  ctx.fillStyle = luminancia(p.fondo) > 0.5 ? p.acento : mezclar(p.tarjeta, p.acento, 0.18);
  ctx.beginPath();
  ctx.moveTo(r, 0); ctx.arcTo(n, 0, n, n, r); ctx.arcTo(n, n, 0, n, r); ctx.arcTo(0, n, 0, 0, r); ctx.arcTo(0, 0, n, 0, r);
  ctx.fill();
  ctx.fillStyle = luminancia(p.fondo) > 0.5 ? "#ffffff" : p.principal;
  var cx = n / 2, w = n * 0.15;
  ctx.fillRect(cx - w / 2, n * 0.16, w, n * 0.34);
  ctx.beginPath(); ctx.moveTo(cx - n * 0.27, n * 0.43); ctx.lineTo(cx + n * 0.27, n * 0.43); ctx.lineTo(cx, n * 0.72); ctx.fill();
  ctx.fillRect(n * 0.2, n * 0.78, n * 0.6, n * 0.09);
}

function aplicarIconoBarra(p) {
  if (typeof OffscreenCanvas === "undefined") return;
  var datos = {};
  [16, 32, 48].forEach(function (n) {
    var c = new OffscreenCanvas(n, n), ctx = c.getContext("2d");
    dibujarIcono(ctx, n, p);
    datos[n] = ctx.getImageData(0, 0, n, n);
  });
  chrome.action.setIcon({ imageData: datos });
}
