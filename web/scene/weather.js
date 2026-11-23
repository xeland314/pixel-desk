// Clima de la ventana de la pared: capas de píxeles sobre la textura 52×36 del
// cielo (lluvia, niebla, nubes, relámpagos, nieve) y rayos de luz en 3D.
// Todo a pasos de 8 fps: nada de degradados ni alfas suaves, solo píxeles
// duros y tramados en damero. La categoría viene de /api/weather
// (clear | cloudy | fog | rain | storm | snow).

import { LAYER_FX } from './lighting.js';

export const WEATHER_CATS = ['clear', 'cloudy', 'fog', 'rain', 'storm', 'snow'];
export const POLL_MS = 15 * 60 * 1000;
export const TOP = 7;               // la barra del navegador ocupa las filas 0..6

/** Categorías que animan cada paso (el resto se dibuja una sola vez). */
export const isAnimated = (cat) => cat === 'rain' || cat === 'storm' || cat === 'snow';

const mod = (a, n) => ((a % n) + n) % n;

/** Nube de píxeles: cuerpo ancho y una joroba encima. */
function cloud(c, x, y, wd, color) {
  c.fillStyle = color;
  c.fillRect(x, y + 2, wd, 3);
  c.fillRect(x + 3, y, wd - 7, 2);
}

/** Nubes del cielo: una por defecto, más y más grandes si está nublado. */
export function drawClouds(c, cat, color, shade) {
  if (cat === 'clear') {
    c.fillStyle = color; c.fillRect(6, 15, 12, 3); c.fillRect(9, 13, 6, 2);
    return;
  }
  const heavy = cat !== 'cloudy';
  const col = heavy ? shade : color;
  cloud(c, 2, 10, 20, col);
  cloud(c, 26, 8, 24, col);
  cloud(c, 12, 17, 18, col);
  cloud(c, 34, 18, 16, col);
  if (!heavy) cloud(c, -4, 22, 16, col);
}

/** Capa de tiempo sobre el cielo y las colinas. */
export function drawWeather(c, w, h, cat, step, col, flash) {
  if (cat === 'fog') {
    // bandas horizontales tramadas en damero; se desplazan 1 px cada 4 pasos
    const drift = (step >> 2) & 1;
    c.fillStyle = col.fog;
    for (const [y0, hh] of [[11, 3], [19, 4], [27, 3], [33, 3]]) {
      for (let y = y0; y < y0 + hh; y++) {
        for (let x = 0; x < w; x++) if (((x + y + drift) & 1) === 0) c.fillRect(x, y, 1, 1);
      }
      c.fillRect(0, y0 + 1, w, 1);      // núcleo sólido de la banda
    }
    return;
  }
  if (cat === 'rain' || cat === 'storm') {
    c.fillStyle = col.rain;
    for (let i = 0; i < 26; i++) {
      const x = mod(i * 17 - step * 2, w);
      const y = TOP + mod(i * 11 + step * 4, h - TOP);
      c.fillRect(x, y, 1, 1);
      if (y - 1 >= TOP) c.fillRect(mod(x + 1, w), y - 1, 1, 1);     // cola diagonal
    }
    // dos reflejos fijos en el vidrio
    c.fillStyle = col.glint;
    c.fillRect(8, 12, 1, 4); c.fillRect(9, 16, 1, 2);
    c.fillRect(40, 20, 1, 5); c.fillRect(41, 25, 1, 2);
    if (cat === 'storm' && flash) {
      // destello: trama dispersa solo en el cielo (no tapa toda la ventana)
      for (let y = TOP; y < 28; y += 2) for (let x = (y >> 1) & 3; x < w; x += 4) c.fillRect(x, y, 1, 1);
      // rayo en zigzag
      c.fillStyle = col.bolt;
      for (const [x, y, ww, hh] of [[30, 7, 2, 4], [28, 11, 2, 4], [30, 15, 2, 4], [27, 19, 2, 4]]) c.fillRect(x, y, ww, hh);
    }
    return;
  }
  if (cat === 'snow') {
    c.fillStyle = col.snow;
    for (let i = 0; i < 22; i++) {
      const x = mod(i * 19 + ((step >> 1) % 3) - 1 + (i & 1 ? step >> 2 : 0), w);
      const y = TOP + mod(i * 7 + step * 2, h - TOP);
      c.fillRect(x, y, 1, 1);
    }
  }
}

/** Relámpago: devuelve un contador de pasos de destello (0 = sin destello). */
export function nextFlash(cat, flash, rnd = Math.random) {
  if (cat !== 'storm') return 0;
  if (flash > 0) return flash - 1;
  return rnd() < 0.03 ? 2 : 0;
}

/**
 * Rayos de luz que entran por la ventana (solo día despejado): 3 planos
 * diagonales translúcidos, de color plano y opacidad baja. `g` es el grupo de
 * la ventana (origen en su centro de pared).
 */
export function createGodRays(THREE, g, color) {
  const grp = new THREE.Group();
  const defs = [[8, 0.07], [-2, 0.055], [-12, 0.045]];   // x en la ventana, opacidad
  for (const [a, op] of defs) {
    const geo = new THREE.BufferGeometry();
    const v = new Float32Array([
      a, 36, 2.2,  a + 7, 36, 2.2,
      a - 24, -36, 36,  a - 15, -36, 36,
    ]);
    geo.setAttribute('position', new THREE.BufferAttribute(v, 3));
    geo.setIndex([0, 2, 1, 1, 2, 3]);
    const m = new THREE.Mesh(geo, new THREE.MeshBasicMaterial({
      color, transparent: true, opacity: op, depthWrite: false, side: THREE.DoubleSide,
    }));
    m.renderOrder = 5;
    m.layers.set(LAYER_FX);           // fuera de la máscara del contorno
    grp.add(m);
  }
  grp.visible = false;
  g.add(grp);
  return grp;
}
