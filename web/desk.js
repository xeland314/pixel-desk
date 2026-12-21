// pixel-desk — escena 2.5D en pixel-art.
//
// Idea: geometría 3D real (cajas) en proyección oblicua, renderizada a baja
// resolución (1 px de escena = 6 px de pantalla) y sin suavizado. Las caras
// frontales quedan 1:1 con la rejilla de píxeles; solo la profundidad se
// inclina. El movimiento va cuantizado a 8 fps, como `steps()` en los videos.
import * as THREE from './vendor/three.module.js';
import { createRooms } from './rooms.js';
import board from './rooms/board.js';
import monitor from './rooms/monitor.js';
import calendar from './rooms/calendar.js';
import rack from './rooms/rack.js';
import { createPanels } from './panels.js';
import { createDeskIcons } from './icons.js';
import { WEATHER_CATS, POLL_MS, isAnimated, drawClouds, drawWeather, nextFlash, createGodRays } from './scene/weather.js';
import { buildCat } from './cat.js';
import { createLighting, LAYER_FX } from './scene/lighting.js';
import { createPostFx } from './scene/postfx.js';
import snippetsPanel from './panels/snippets.js';
import logPanel from './panels/log.js';

const FPS = 8;         // pasos de animación por segundo
const VIEW_W = 320;    // la escena está compuesta para 320×200 (1920×1200 / 6)
const VIEW_H = 200;

const params = new URLSearchParams(location.search);
const TOKEN = params.get('t') || '';
// Tamaño en pantalla de un píxel de escena. 6 = pixel-art grueso (320×200 en
// 1920×1200); 3 = el doble de fino. La composición no cambia, solo el grano.
const PX = Math.min(12, Math.max(1, parseInt(params.get('px'), 10) || 3));
// Tema: ?theme=light|dark (por defecto oscuro). Se fija antes de leer tokens.
const THEME = params.get('theme') === 'light' ? 'light' : 'dark';
document.documentElement.dataset.theme = THEME;
if (params.get('desktop')) document.body.classList.add('desktop');

// ── Tokens de marca (única fuente: assets/styles/tokens.css) ────────────────
const css = getComputedStyle(document.documentElement);
const tok = (name) => css.getPropertyValue(name).trim();
const C = {
  cream: '--cat-cream', sand: '--cat-sand', orange: '--cat-orange', rust: '--cat-rust',
  brown: '--cat-brown', charcoal: '--cat-charcoal', gray: '--cat-gray', sage: '--cat-sage',
  ground: '--ground', panel: '--panel', panel2: '--panel-2', line: '--line',
  screen: '--screen', screen2: '--screen-2',
  ok: '--sem-ok', alt: '--sem-alt', magic: '--sem-magic', bad: '--sem-bad',
  kw: '--tok-kw', str: '--tok-str', fn: '--tok-fn', num: '--tok-num',
};
for (const k in C) C[k] = tok(C[k]);

// ── Render ──────────────────────────────────────────────────────────────────
const canvas = document.getElementById('scene');
const renderer = new THREE.WebGLRenderer({ canvas, antialias: false, alpha: false });
renderer.setPixelRatio(1);

const scene = new THREE.Scene();
scene.background = new THREE.Color(C.ground);

// Cámara de frente, sin inclinación: el volumen lo pone el cizallado de
// `world` (cada unidad de fondo desplaza KX px a la derecha y KY px arriba).
const camera = new THREE.OrthographicCamera(-160, 160, 100, -100, 1, 2000);
camera.position.set(0, 12, 600);
camera.lookAt(0, 12, 0);
camera.updateMatrixWorld();

const world = new THREE.Group();
world.matrixAutoUpdate = false;
scene.add(world);
const BASE_KX = 0.3;
const KY = 0.4;
let kx = BASE_KX;

function setShear() {
  world.matrix.set(
    1, 0, -kx, 0,
    0, 1, -KY, 0,
    0, 0, 1, 0,
    0, 0, 0, 1,
  );
  world.matrixWorldNeedsUpdate = true;
  scene.updateMatrixWorld(true);
}

// Luz fija: cada cara de una caja queda de un solo tono (arriba claro,
// frente medio, lado oscuro), que es lo que da el aspecto de sprite.
const ambient = new THREE.AmbientLight(0xffffff, Math.PI * 0.5);
scene.add(ambient);
const sun = new THREE.DirectionalLight(0xffffff, Math.PI * 0.75);
sun.position.set(-0.3, 0.85, 0.45);
scene.add(sun);

// ── Utilidades de construcción ──────────────────────────────────────────────
/** Caja apoyada en y (no centrada): x,z son el centro, y es la base. */
function box(parent, w, h, d, color, x = 0, y = 0, z = 0) {
  const m = new THREE.Mesh(
    new THREE.BoxGeometry(w, h, d),
    new THREE.MeshLambertMaterial({ color }),
  );
  m.position.set(x, y + h / 2, z);
  parent.add(m);
  return m;
}

/** Textura dibujada a mano sobre un canvas diminuto, sin filtrado. */
function pixelTexture(w, h, draw) {
  const c = document.createElement('canvas');
  c.width = w;
  c.height = h;
  const g = c.getContext('2d');
  const t = new THREE.CanvasTexture(c);
  t.magFilter = THREE.NearestFilter;
  t.minFilter = THREE.NearestFilter;
  t.generateMipmaps = false;
  t.colorSpace = THREE.SRGBColorSpace;
  const redraw = () => { g.clearRect(0, 0, w, h); draw(g, w, h); t.needsUpdate = true; };
  redraw();
  return { t, redraw };
}

/** Plano con una textura pixel, sin iluminación (colores exactos del token). */
function screen(parent, w, h, tex, x, y, z) {
  const m = new THREE.Mesh(new THREE.PlaneGeometry(w, h), new THREE.MeshBasicMaterial({ map: tex }));
  m.position.set(x, y, z);
  parent.add(m);
  return m;
}

// Colores que cambian con el tema y no son tokens de marca: el cielo de la
// ventana y la luz ambiente (en claro la habitación está más iluminada).
const MOOD = THEME === 'light'
  ? { night: '#1d293d', ambient: 0.62, sun: 0.62 }
  : { night: '#10102a', ambient: 0.5, sun: 0.75 };

ambient.intensity = Math.PI * MOOD.ambient;
sun.intensity = Math.PI * MOOD.sun;
camera.layers.enable(LAYER_FX);   // planos de luz translúcidos (fuera de la máscara de contorno)

// Fuente 3×5 para lo que se escribe dentro de la escena.
const GLYPH = {
  0: '111101101101111', 1: '010110010010111', 2: '111001111100111', 3: '111001111001111',
  4: '101101111001001', 5: '111100111001111', 6: '111100111101111', 7: '111001001001001',
  8: '111101111101111', 9: '111101111001111', ':': '000010000010000', '$': '011110010011110',
  '>': '100010001010100', '_': '000000000000111',
};
function text35(g, str, x, y, color) {
  g.fillStyle = color;
  for (const ch of str) {
    const bits = GLYPH[ch];
    if (bits) for (let i = 0; i < 15; i++) if (bits[i] === '1') g.fillRect(x + (i % 3), y + ((i / 3) | 0), 1, 1);
    x += 4;
  }
}
const pad = (n) => String(n).padStart(2, '0');

// ── Habitación ──────────────────────────────────────────────────────────────
function gridTexture(fill, line) {
  const { t } = pixelTexture(8, 8, (g) => {
    g.fillStyle = fill; g.fillRect(0, 0, 8, 8);
    g.fillStyle = line; g.fillRect(0, 0, 8, 1); g.fillRect(0, 0, 1, 8);
  });
  t.wrapS = t.wrapT = THREE.RepeatWrapping;
  return t;
}
{
  const wallTex = gridTexture(C.panel, C.panel2);
  wallTex.repeat.set(480 / 8, 240 / 8);
  const wall = new THREE.Mesh(new THREE.PlaneGeometry(480, 240), new THREE.MeshBasicMaterial({ map: wallTex }));
  wall.position.set(0, 58, -46);
  wall.userData.backdrop = true;
  world.add(wall);

  const floorTex = gridTexture(C.panel2, C.line);
  floorTex.repeat.set(480 / 8, 240 / 8);
  const floor = new THREE.Mesh(new THREE.PlaneGeometry(480, 240), new THREE.MeshBasicMaterial({ map: floorTex }));
  floor.rotation.x = -Math.PI / 2;
  floor.position.set(0, -62, 74);
  floor.userData.backdrop = true;
  world.add(floor);

  // Zócalo naranja: la línea de acento de la marca.
  box(world, 480, 3, 2, C.orange, 0, -62, -45);

  // Mesa
  box(world, 264, 6, 78, C.rust, 0, -6, 0);            // tablero
  box(world, 252, 12, 3, C.brown, 0, -18, 34);         // faldón frontal
  for (const [x, z] of [[-122, 30], [122, 30], [-122, -30], [122, -30]]) box(world, 8, 56, 8, C.brown, x, -62, z);
  box(world, 62, 34, 62, C.brown, 88, -40, 2);         // cajonera

  // Repisa de pared
  box(world, 100, 4, 22, C.brown, -84, 52, -34);
  box(world, 4, 10, 16, C.charcoal, -124, 42, -36);
  box(world, 4, 10, 16, C.charcoal, -44, 42, -36);
}

// ── Objetos lanzables ───────────────────────────────────────────────────────
const items = [];      // { id, group, baseY, baseZ, tick?, slide? }
const tickers = [];    // funciones (step, date) llamadas en cada paso

function item(id, x, y, z, build) {
  const group = new THREE.Group();
  group.position.set(x, y, z);
  group.userData.id = id;
  const extra = build(group) || {};
  world.add(group);
  items.push({ id, group, baseY: y, baseZ: z, ...extra });
}

// Archivos: carpetas de pie en la repisa.
item('files', -84, 56, -34, (g) => {
  const cols = [C.sand, C.orange, C.sand, C.sage, C.rust, C.sand];
  cols.forEach((c, i) => {
    const f = box(g, 8, 24 + (i % 3) * 2, 16, c, -30 + i * 10, 0, 0);
    box(g, 4, 3, 1, C.cream, -30 + i * 10, 14, 8.5);   // etiqueta del lomo
    if (i === cols.length - 1) { f.rotation.z = -0.22; f.position.x += 4; }
  });
});

// Terminal: monitor CRT con reloj.
let termRedraw = null, mugSetHot = () => {};
let rackAlert = '';      // '' | 'warn' | 'bad' (resumen del rack, ver rack_summary.go)
item('terminal', -92, 0, -4, (g) => {
  box(g, 24, 4, 22, C.gray, 0, 0, 0);
  box(g, 42, 32, 30, C.charcoal, 0, 4, 0);
  box(g, 36, 26, 1, C.brown, 0, 7, 15.2);            // marco
  const term = pixelTexture(30, 20, (c, w, h) => {
    const now = new Date();
    c.fillStyle = C.screen; c.fillRect(0, 0, w, h);
    text35(c, '$', 2, 2, C.ok);
    c.fillStyle = C.sage; c.fillRect(7, 3, 12, 1); c.fillRect(7, 5, 7, 1);
    text35(c, `${pad(now.getHours())}:${pad(now.getMinutes())}`, 6, 9, C.ok);
    if (now.getSeconds() % 2 === 0) text35(c, '_', 25, 13, C.orange);
    // Alerta del rack: "!" parpadeante a 1 Hz (rojo si hay caídos, naranja si solo avisos).
    if (rackAlert && now.getSeconds() % 2 === 0) {
      c.fillStyle = rackAlert === 'bad' ? C.bad : C.orange;
      c.fillRect(26, 1, 2, 3); c.fillRect(26, 5, 2, 1);
    }
    c.fillStyle = C.screen2; c.fillRect(0, 16, w, 1);
    text35(c, '>', 2, 16, C.alt);
  });
  screen(g, 30, 20, term.t, 0, 20, 15.9);
  box(g, 2, 2, 1, C.ok, 16, 6, 15.4);                 // led
  let lastSec = -1;
  tickers.push((step, now) => {
    if (now.getSeconds() !== lastSec) { lastSec = now.getSeconds(); term.redraw(); return true; }
    return false;
  });
  termRedraw = term.redraw;
});

// Taza de café (decorativa, no es lanzador): vapor si la CPU anda caliente.
{
  const mug = new THREE.Group();
  mug.position.set(84, 0, 26);
  box(mug, 7, 8, 7, C.cream, 0, 0, 0);
  box(mug, 7.2, 2, 7.2, C.rust, 0, 3, 0);              // franja
  box(mug, 5, 0.4, 5, C.brown, 0, 8, 0);               // café
  box(mug, 2, 5, 1.5, C.cream, 4.5, 1.5, 0);           // asa
  const wisps = [];
  for (let i = 0; i < 3; i++) wisps.push(box(mug, 1.6, 1.6, 1.6, C.cream, 0, 0, 0));
  const FR = [[[-1.5, 10], [1, 13], [-1, 16]], [[1, 11], [-1.5, 14], [1, 17]], [[0, 10.5], [1.5, 13.5], [-0.5, 16.5]]];
  const setFrame = (f) => wisps.forEach((w, i) => { w.visible = f >= 0; if (f >= 0) w.position.set(FR[f][i][0], FR[f][i][1] + 0.8, 0.5); });
  setFrame(-1);
  world.add(mug);
  let hot = false, cur = -2;
  tickers.push((step) => {
    const f = hot ? ((step >> 1) % 3) : -1;
    if (f === cur) return false;
    cur = f; setFrame(f);
    return true;
  });
  mugSetHot = (v) => { hot = v; };
}

// Código: pila de libros con los colores del resaltado de sintaxis.
item('code', -42, 0, 4, (g) => {
  const a = box(g, 36, 7, 26, C.kw, 0, 0, 0);
  box(g, 34, 5, 1, C.cream, 1, 1, 13.2);              // páginas
  const b = box(g, 32, 7, 24, C.fn, 1, 7, 0);
  b.rotation.y = 0.16;
  const c = box(g, 28, 6, 20, C.num, -1, 14, 0);
  c.rotation.y = -0.12;
  box(g, 6, 2, 12, C.str, -1, 20, 0);                 // marcapáginas
  a.rotation.y = -0.04;
});

// Lanzador: la mascota, hecha con cajas y la paleta del sprite original.
// Junto a su portátil: teclea de vez en cuando, duerme siestas, se estira…
item('launcher', 2, 0, 20, (g) => {
  const rug = new THREE.Mesh(new THREE.CylinderGeometry(17, 17, 0.6, 24), new THREE.MeshLambertMaterial({ color: C.sand }));
  rug.scale.x = 1.7;
  rug.position.set(0, 0.3, 0);
  g.add(rug);

  // Portátil, a la izquierda del gato
  box(g, 16, 2, 11, C.charcoal, -19, 0.6, 4);
  box(g, 14, 0.4, 6, C.gray, -19, 2.6, 5.5);          // teclado
  box(g, 16, 12, 1.5, C.charcoal, -19, 2.6, -1.5);    // tapa
  const lap = pixelTexture(14, 10, (c, w, h) => {
    c.fillStyle = C.screen; c.fillRect(0, 0, w, h);
    c.fillStyle = C.ok; c.fillRect(1, 1, 5, 1);
    c.fillStyle = C.sage; c.fillRect(1, 3, 10, 1); c.fillRect(1, 5, 7, 1);
    c.fillStyle = C.orange; c.fillRect(1, 7, 3, 1);
  });
  screen(g, 14, 10, lap.t, -19, 8.6, -0.6);

  // El gato (poses y rutinas en cat.js).
  return { tick: buildCat(g, C) };
});

// Música: tocadiscos; el disco gira a pasos, el brazo baja sobre el disco y
// suben notas mientras suena; la carátula se apoya detrás.
const turntable = { setArt: () => {} };
item('music', 46, 0, 0, (g) => {
  box(g, 42, 8, 34, C.charcoal, 0, 0, 0);
  box(g, 42, 2, 34, C.gray, 0, 8, 0);
  const disc = new THREE.Group();
  disc.position.set(-4, 10, 0);
  const platter = new THREE.Mesh(new THREE.CylinderGeometry(13, 13, 2, 16), new THREE.MeshLambertMaterial({ color: C.screen2 }));
  platter.position.y = 1;
  disc.add(platter);
  const lab = new THREE.Mesh(new THREE.CylinderGeometry(5, 5, 2.6, 8), new THREE.MeshLambertMaterial({ color: C.orange }));
  lab.position.y = 1.3;
  disc.add(lab);
  box(disc, 2, 0.6, 7, C.cream, 0, 2.1, 8);           // brillo: deja ver el giro
  g.add(disc);
  // Brazo: pivota sobre su base; reposo fuera del disco, puesto sobre el surco.
  const arm = new THREE.Group();
  arm.position.set(16, 11, -12);
  box(arm, 2, 2, 20, C.sage, 0, 0, 0).position.z = 10;
  box(arm, 3, 1, 4, C.cream, 0, -0.6, 0).position.z = 21;   // cabezal
  g.add(arm);
  box(g, 4, 5, 4, C.sand, 16, 10, -12);
  box(g, 2, 2, 1, C.ok, -16, 3, 17.2);
  const ARM = [0.35, 0.05, -0.25, -0.5];             // pasos de reposo a puesto
  let armK = 0;
  arm.rotation.y = ARM[0];

  // Notas: sprites 1 bit (♪ ♫) que suben unos píxeles y desaparecen.
  const NOTE = [
    ['00110', '00101', '00100', '00100', '11100', '11100', '00000'],
    ['01111', '01111', '01001', '01001', '11011', '11011', '00000'],
  ];
  const noteTex = NOTE.map((rows, i) => pixelTexture(5, 7, (c) => {
    c.fillStyle = i ? C.orange : C.cream;
    rows.forEach((r, y) => [...r].forEach((v, x) => { if (v === '1') c.fillRect(x, y, 1, 1); }));
  }).t);
  const notes = [0, 1, 2].map(() => {
    const m = screen(g, 5, 7, noteTex[0], 0, 0, 18);
    m.material.transparent = true;
    m.layers.set(LAYER_FX);           // fuera de la máscara del contorno
    m.visible = false;
    return { m, age: -1, x: 0 };
  });
  let nextNote = 0;

  // Carátula 24×24 apoyada contra la parte trasera del tocadiscos.
  const sleeve = new THREE.Group();
  sleeve.position.set(-6, 0, -21);
  sleeve.rotation.x = 0.12;
  box(sleeve, 26, 26, 1.2, C.cream, 0, 0, 0);
  const art = pixelTexture(24, 24, () => {});
  screen(sleeve, 24, 24, art.t, 0, 13, 0.62);
  sleeve.visible = false;
  g.add(sleeve);
  turntable.setArt = (img) => {
    const c = art.t.image.getContext('2d');
    c.imageSmoothingEnabled = false;
    c.clearRect(0, 0, 24, 24);
    c.drawImage(img, 0, 0, 24, 24);
    art.t.needsUpdate = true;
  };

  return {
    tick: (step) => {
      const playing = !!music && music.status === 'Playing';
      // El disco gira mientras suena (o si no se sabe: aún no se ha consultado).
      if (!music || playing) disc.rotation.y = -(step % 16) * (Math.PI / 8);
      armK += playing ? (armK < 3 ? 1 : 0) : (armK > 0 ? -1 : 0);
      arm.rotation.y = ARM[armK];
      sleeve.visible = !!(music && music.art);
      if (playing && armK === 3 && step >= nextNote) {
        const n = notes.find((q) => q.age < 0);
        if (n) {
          n.age = 0;
          n.x = 8 + Math.floor(Math.random() * 14);   // a la derecha de la carátula
          n.m.material.map = noteTex[Math.floor(Math.random() * 2)];
          n.m.material.needsUpdate = true;
        }
        nextNote = step + 8 + Math.floor(Math.random() * 9);
      }
      for (const n of notes) {
        if (n.age < 0) { n.m.visible = false; continue; }
        n.m.visible = n.age < 10 && (n.age < 7 || n.age % 2 === 0);  // parpadea al irse
        n.m.position.set(n.x + (n.age % 4 < 2 ? 0 : 1), 16 + n.age * 2, 18);
        if (++n.age > 10) n.age = -1;
      }
    },
  };
});

// Slides: caballete con una diapositiva (lanza slides.c).
item('slides', 98, 0, -8, (g) => {
  const l1 = box(g, 2, 44, 2, C.brown, -14, 0, 2);
  const l2 = box(g, 2, 44, 2, C.brown, 14, 0, 2);
  const l3 = box(g, 2, 42, 2, C.brown, 0, 0, -10);
  l1.rotation.x = l2.rotation.x = -0.14;
  l3.rotation.x = 0.2;
  const board = new THREE.Group();
  board.position.set(0, 27, 4);
  box(board, 44, 30, 2, C.charcoal, 0, -15, 0);
  const slide = pixelTexture(40, 26, (c, w, h) => {
    c.fillStyle = C.cream; c.fillRect(0, 0, w, h);
    c.fillStyle = C.orange; c.fillRect(3, 3, 22, 4);
    c.fillStyle = C.charcoal;
    c.fillRect(3, 10, 3, 2); c.fillRect(8, 10, 24, 2);
    c.fillRect(3, 14, 3, 2); c.fillRect(8, 14, 18, 2);
    c.fillRect(3, 18, 3, 2); c.fillRect(8, 18, 21, 2);
    c.fillStyle = C.rust; c.fillRect(30, 20, 7, 3);
  });
  screen(board, 40, 26, slide.t, 0, 0, 1.2);
  g.add(board);
  box(g, 34, 2, 4, C.brown, 0, 9, 5);                 // repisa del caballete
});

// Cajones: al seleccionarlos se abren hacia el frente en vez de saltar.
function drawer(g, fill) {
  box(g, 54, 12, 2, C.rust, 0, 0, 0);                 // frente
  box(g, 8, 2, 2, C.orange, 0, 5, 2);                 // tirador
  box(g, 50, 9, 2, C.brown, 0, 1, -29);               // fondo
  for (const x of [-24, 24]) box(g, 2, 9, 28, C.brown, x, 1, -15);
  box(g, 46, 1, 28, C.panel2, 0, 1, -15);             // base interior
  fill(g);
}
item('settings', 88, -22, 34, (g) => {
  drawer(g, (d) => {                                  // herramientas
    box(d, 3, 2, 16, C.sage, -14, 2, -14);
    box(d, 3, 3, 5, C.orange, -14, 2, -5);
    box(d, 8, 2, 8, C.gray, 0, 2, -14);
    box(d, 4, 3, 4, C.panel, 0, 2, -14);
    box(d, 3, 2, 14, C.alt, 13, 2, -15);
  });
  return { slide: 14 };
});
item('leave', 88, -37, 34, (g) => {
  drawer(g, (d) => {                                  // la llave y el botón rojo
    box(d, 5, 2, 5, C.num, -12, 2, -17);
    box(d, 2, 2, 10, C.num, -12, 2, -9);
    box(d, 3, 2, 2, C.num, -10, 2, -6);
    box(d, 10, 3, 10, C.charcoal, 8, 2, -13);
    box(d, 6, 2, 6, C.bad, 8, 5, -13);
  });
  return { slide: 14 };
});

// Web: ventana de navegador colgada en la pared; el cielo sigue la hora.
item('browser', 30, 40, -44, (g) => {
  box(g, 58, 42, 3, C.gray, 0, 0, 0);
  // Clima real: /api/weather cada 15 min (solo se pide; se redibuja si cambia).
  // Depuración: ?weather=rain|fog|storm|cloudy|clear|snow fuerza la categoría.
  const forced = WEATHER_CATS.includes(params.get('weather')) ? params.get('weather') : '';
  let cat = forced || 'clear';
  let wstep = 0;
  let flash = 0;
  const sky = pixelTexture(52, 36, (c, w, h) => {
    const hr = new Date().getHours();
    const night = hr < 6 || hr >= 19;
    const dusk = hr === 6 || hr === 18;
    const clear = cat === 'clear';
    c.fillStyle = night ? MOOD.night : dusk ? C.rust : C.alt;
    c.fillRect(0, 0, w, h);
    if (night && clear) {
      c.fillStyle = C.cream;
      for (const [x, y] of [[6, 12], [15, 20], [24, 10], [44, 24], [31, 26], [10, 28], [47, 12]]) c.fillRect(x, y, 1, 1);
      c.fillRect(36, 12, 6, 6); c.fillStyle = MOOD.night; c.fillRect(39, 11, 5, 5);   // luna
    } else if (clear) {
      c.fillStyle = dusk ? C.orange : C.num; c.fillRect(36, 12, 7, 7);                // sol
    }
    drawClouds(c, cat, night ? C.gray : C.cream, C.gray);                             // nubes
    c.fillStyle = C.str; c.fillRect(0, 30, w, 6);                                     // colinas
    c.fillRect(4, 28, 16, 2); c.fillRect(30, 27, 18, 3);
    drawWeather(c, w, h, cat, wstep, {
      fog: night ? C.gray : C.cream, rain: night ? C.alt : C.cream, glint: C.cream,
      snow: C.cream, bolt: C.num,
    }, flash > 0);
    c.fillStyle = C.panel2; c.fillRect(0, 0, w, 7);                                   // barra
    c.fillStyle = C.bad; c.fillRect(2, 2, 3, 3);
    c.fillStyle = C.num; c.fillRect(7, 2, 3, 3);
    c.fillStyle = C.ok; c.fillRect(12, 2, 3, 3);
    c.fillStyle = C.line; c.fillRect(18, 2, 30, 3);
  });
  screen(g, 52, 36, sky.t, 0, 21, 1.7);
  const rays = createGodRays(THREE, g, C.cream);
  const setCat = (next) => {
    if (next === cat) return;
    cat = next;
    flash = 0;
    sky.redraw();
    syncRays();
    dirty = true;
  };
  const syncRays = () => {
    const hr = new Date().getHours();
    rays.visible = cat === 'clear' && hr >= 7 && hr < 18;
  };
  syncRays();
  const poll = async () => {
    if (forced) return;
    try {
      const r = await fetch('/api/weather', { headers: { 'X-Desk-Token': TOKEN } });
      const d = await r.json();
      if (d.ok && WEATHER_CATS.includes(d.cat)) setCat(d.cat);
    } catch { /* sin red: se queda el cielo actual */ }
  };
  poll();
  setInterval(poll, POLL_MS);
  let lastHour = -1;
  tickers.push((step, now) => {
    let changed = false;
    if (now.getHours() !== lastHour) { lastHour = now.getHours(); syncRays(); changed = true; }
    if (isAnimated(cat)) {
      wstep = step;
      flash = nextFlash(cat, flash);
      changed = true;
    }
    if (changed) sky.redraw();
    return changed;
  });
});

// Luz según la hora (día/atardecer/noche) y flexo; ver scene/lighting.js.
createLighting({ scene, world, box, ambient, sun, light: THEME === 'light', tickers });

// Post-proceso: tramado Bayer en degradados y contorno de 1 px al seleccionado.
const post = createPostFx({ renderer, scene, camera, outlineColor: C.orange });

// ── Selección ───────────────────────────────────────────────────────────────
const labelEl = document.getElementById('label');
const titleEl = labelEl.querySelector('.label-title');
const hintEl = labelEl.querySelector('.label-hint');
const HOP = [0, 1, 2, 1];                     // saltito del objeto seleccionado
const glow = new THREE.Color(C.orange).multiplyScalar(0.16);
const black = new THREE.Color(0x000000);

let meta = {};          // id → { label, hint }
let order = [];         // items ordenados de izquierda a derecha en pantalla
let selected = null;
let busyUntil = 0;
let dirty = true;
let step = 0;
let selStep = 0;        // paso en que empezó la selección actual

function setSelected(it) {
  if (selected === it) return;
  for (const prev of items) {
    const on = prev === it;
    prev.group.position.y = prev.baseY;
    prev.group.position.z = prev.baseZ;
    prev.group.traverse((o) => { if (o.material && o.material.emissive) o.material.emissive.copy(on ? glow : black); });
  }
  selected = it;
  post.setTarget(it ? it.group : null);
  selStep = step;
  labelEl.className = '';
  delete labelEl.dataset.pop;           // reinicia la entrada del globo (2 cuadros)
  void labelEl.offsetWidth;
  if (it) labelEl.dataset.pop = '1';
  dirty = true;
}

const wp = new THREE.Vector3();
const worldPos = (obj) => obj.getWorldPosition(wp);
function toScreen(v) {
  const p = v.clone().project(camera);
  return {
    x: (p.x * 0.5 + 0.5) * canvas.clientWidth,
    y: (-p.y * 0.5 + 0.5) * canvas.clientHeight,
  };
}

const bounds = new THREE.Box3();
const top = new THREE.Vector3();
function updateOverlay() {
  if (!selected) { labelEl.hidden = true; return; }
  bounds.setFromObject(selected.group);
  bounds.getCenter(top);
  top.y = bounds.max.y;
  const at = toScreen(top);
  const m = meta[selected.id] || { label: selected.id.toUpperCase(), hint: '' };
  const n = order.indexOf(selected) + 1;
  titleEl.textContent = n > 0 && n < 10 ? `[${n}] ${m.label}` : m.label;
  if (performance.now() > busyUntil) {
    labelEl.className = '';
    hintEl.textContent = selected.id === 'music' && music && music.title
      ? `${music.status === 'Playing' ? '>' : '||'} ${music.title}${music.artist ? ` · ${music.artist}` : ''}`
      : m.hint;
  }
  labelEl.style.left = `${Math.round(at.x / 3) * 3}px`;
  labelEl.style.top = `${Math.round(at.y / 3) * 3}px`;
  labelEl.hidden = false;
}

async function launch(it) {
  if (!it) return;
  setSelected(it);
  const panel = meta[it.id] && meta[it.id].panel;
  if (panel) { panels.open(panel); return; }
  busyUntil = performance.now() + 1400;
  labelEl.className = 'busy';
  hintEl.textContent = 'abriendo...';
  try {
    const r = await fetch(`/api/launch?id=${encodeURIComponent(it.id)}`, { method: 'POST', headers: { 'X-Desk-Token': TOKEN } });
    if (!r.ok) throw new Error(await r.text());
  } catch (err) {
    labelEl.className = 'fail';
    hintEl.textContent = 'no se pudo abrir';
    console.error('launch', it.id, err);
  }
  dirty = true;
}

// ── Entrada ─────────────────────────────────────────────────────────────────
const raycaster = new THREE.Raycaster();
const pointer = new THREE.Vector2();
function pick(ev) {
  const r = canvas.getBoundingClientRect();
  pointer.set(((ev.clientX - r.left) / r.width) * 2 - 1, -((ev.clientY - r.top) / r.height) * 2 + 1);
  raycaster.setFromCamera(pointer, camera);
  const hit = raycaster.intersectObjects(items.map((i) => i.group), true)[0];
  if (!hit) return null;
  let o = hit.object;
  while (o && !o.userData.id) o = o.parent;
  return o ? items.find((i) => i.group === o) : null;
}

// El hover selecciona solo mientras el puntero está encima: al salir del
// objeto (o de la ventana) se quita. La selección del teclado se queda.
let hoverSel = false;
function clearHover() {
  if (hoverSel) { hoverSel = false; setSelected(null); }
  document.body.style.cursor = 'default';
}
addEventListener('pointermove', (ev) => {
  if (!rooms.onDesk() || panels.isOpen()) return;
  const it = ev.target === canvas ? pick(ev) : null;
  if (it) { if (it !== selected || hoverSel) { setSelected(it); hoverSel = true; } }
  else clearHover();
  document.body.style.cursor = it ? 'pointer' : 'default';
  // Paralaje a pasos: delata que hay volumen sin dejar de ser pixel-art.
  const next = BASE_KX + Math.round((ev.clientX / innerWidth - 0.5) * 6) * 0.03;
  if (next !== kx) { kx = next; setShear(); dirty = true; }
});
addEventListener('pointerdown', (ev) => { if (ev.button === 0 && rooms.onDesk() && !panels.isOpen() && ev.target === canvas) launch(pick(ev)); });
addEventListener('contextmenu', (ev) => ev.preventDefault());
document.documentElement.addEventListener('mouseleave', clearHover);   // el puntero sale de la ventana
// El lienzo nunca necesita foco: sin esto, el clic que abre un panel se lleva
// el foco justo después de que el panel lo pone en su campo de texto.
canvas.addEventListener('mousedown', (ev) => ev.preventDefault());

addEventListener('keydown', (ev) => {
  if (panels.isOpen()) { panels.key(ev); return; }   // un modal abierto se queda con el teclado
  if (rooms.handleKey(ev)) return;     // cambio de cuarto, texto en edición o tecla del cuarto
  if (ev.ctrlKey && ev.key.toLowerCase() === 'q') {
    fetch('/api/quit', { method: 'POST', headers: { 'X-Desk-Token': TOKEN } });
    return;
  }
  if (ev.key.toLowerCase() === 't' && !ev.ctrlKey) {
    const mode = THEME === 'light' ? 'dark' : 'light';
    const next = new URLSearchParams(location.search);
    next.set('theme', mode);
    next.set('room', String(rooms.index + 1));
    // El backend lo recuerda y cambia también el tema del sistema (theme.go).
    fetch(`/api/theme?mode=${mode}`, { method: 'POST', headers: { 'X-Desk-Token': TOKEN } })
      .catch(() => {})
      .finally(() => { location.search = next.toString(); });
    return;
  }
  if (!rooms.onDesk()) return;
  if (selected && selected.id === 'music' && [' ', ',', '.'].includes(ev.key)) {
    musicCmd({ ' ': 'playpause', ',': 'previous', '.': 'next' }[ev.key]);
    ev.preventDefault();
    return;
  }
  const i = order.indexOf(selected);
  const kb = (it) => { hoverSel = false; setSelected(it); };   // el teclado fija la selección
  if (ev.key === 'ArrowRight') kb(order[(i + 1) % order.length]);
  else if (ev.key === 'ArrowLeft') kb(order[i < 0 ? order.length - 1 : (i - 1 + order.length) % order.length]);
  else if (ev.key === 'Enter' || ev.key === ' ') launch(selected);
  else if (/^[1-9]$/.test(ev.key) && order[ev.key - 1]) launch(order[ev.key - 1]);
  else return;
  ev.preventDefault();
});

// ── Tamaño ──────────────────────────────────────────────────────────────────
function resize() {
  const w = Math.max(1, Math.ceil(innerWidth / PX));
  const h = Math.max(1, Math.ceil(innerHeight / PX));
  renderer.setSize(w, h, false);
  post.setSize(w, h);
  canvas.style.width = `${w * PX}px`;
  canvas.style.height = `${h * PX}px`;
  camera.left = -w / 2; camera.right = w / 2; camera.top = h / 2; camera.bottom = -h / 2;
  camera.zoom = Math.min(w / VIEW_W, h / VIEW_H);   // la composición siempre cabe entera
  camera.updateProjectionMatrix();
  setShear();
  const sx = new Map(items.map((i) => [i, toScreen(worldPos(i.group)).x]));
  order = [...items].sort((a, b) => sx.get(a) - sx.get(b));
  const direct = document.getElementById('hint-direct');
  if (direct) direct.textContent = `1-${order.length}`;
  dirty = true;
}
addEventListener('resize', resize);

// ── Tocadiscos ↔ reproductor (MPRIS, ver mpris.go) ──────────────────────────
// Solo se consulta con el cuarto 1 visible: cada 5 s (40 pasos), o cada 2 s
// (16 pasos) con el tocadiscos seleccionado.
let music = null;        // { player, status, title, artist, art }
let artId = '';
let art = null;          // carátula 24×24 de artId, cuando llega
let tellMusic = () => {};
async function loadArt() {
  const id = artId;
  try {
    const r = await fetch('/api/music/art', { headers: { 'X-Desk-Token': TOKEN } });
    if (r.ok && id === artId) { art = await createImageBitmap(await r.blob()); turntable.setArt(art); tellMusic(); dirty = true; }
  } catch (err) {
    console.warn('music art', err);
  }
}
function applyMusic() {
  const cat = items.find((i) => i.id === 'launcher');
  if (cat && cat.tick && cat.tick.setMusic) cat.tick.setMusic(!!music && music.status === 'Playing');
  const id = (music && music.art) || '';
  if (id !== artId) { artId = id; art = null; if (id) loadArt(); }
  tellMusic();
}
let musicAt = -99;
let musicBusy = false;
async function pollMusic() {
  if (musicBusy) return;
  musicBusy = true;
  try {
    const r = await fetch('/api/music', { headers: { 'X-Desk-Token': TOKEN } });
    if (r.ok) { music = await r.json(); if (!music.player) music = null; applyMusic(); dirty = true; }
  } catch (err) {
    console.warn('music', err);
  } finally {
    musicBusy = false;
  }
}
async function musicCmd(cmd) {
  try {
    await fetch(`/api/music?cmd=${cmd}`, { method: 'POST', headers: { 'X-Desk-Token': TOKEN } });
  } catch (err) {
    console.warn('music', cmd, err);
  }
  setTimeout(pollMusic, 300);
}
function musicStep(s) {
  if (rooms.onDesk() && s - musicAt >= (selected && selected.id === 'music' ? 16 : 40)) {
    musicAt = s;
    pollMusic();
  }
}

// ── Cuartos ─────────────────────────────────────────────────────────────────
// ?rooms=board,rack (de layout.json, ver layout.go) elige cuáles y en qué
// orden; sin el parámetro, todos. El escritorio va siempre el primero.
const ALL_ROOMS = [board, monitor, calendar, rack];
const ROOM_IDS = params.has('rooms') ? params.get('rooms').split(',').filter(Boolean) : null;
const MODULES = ROOM_IDS
  ? ROOM_IDS.map((id) => ALL_ROOMS.find((r) => r.id === id)).filter(Boolean)
  : ALL_ROOMS;
const rackOn = MODULES.includes(rack);
const rooms = createRooms({
  desk: {
    id: 'desk',
    label: 'ESCRITORIO',
    hints: [['← →', 'MOVER'], ['ENTER', 'ABRIR'], ['1-9', 'DIRECTO', 'hint-direct'], ['ESPACIO , .', 'MÚSICA']],
  },
  modules: MODULES,
  ctxBase: {
    C,
    theme: THEME,
    api: (path, init = {}) => fetch(path, { ...init, headers: { ...(init.headers || {}), 'X-Desk-Token': TOKEN } }),
  },
  onChange: () => { dirty = true; document.body.style.cursor = 'default'; },
});

// ── Paneles de los objetos (cajón, caballete…) ──────────────────────────────
const panels = createPanels({
  modules: [snippetsPanel, logPanel],
  ctxBase: {
    C,
    theme: THEME,
    api: (path, init = {}) => fetch(path, { ...init, headers: { ...(init.headers || {}), 'X-Desk-Token': TOKEN } }),
  },
});

createDeskIcons({
  parent: document.getElementById('room-desk'),
  px: PX,
  active: () => rooms.deskVisible() && !panels.isOpen(),
  widgets: {
    active: () => rooms.deskVisible(),
    api: (path) => fetch(path, { headers: { 'X-Desk-Token': TOKEN } }),
    musicCmd,
    onMusic: (fn) => { tellMusic = () => fn(music, art); tellMusic(); },
  },
  api: (path, init = {}) => fetch(path, { ...init, headers: { ...(init.headers || {}), 'X-Desk-Token': TOKEN } }),
});

// ── HUD ─────────────────────────────────────────────────────────────────────
const dateEl = document.getElementById('date');
// ── Alerta del rack en el CRT y vapor de la taza ────────────────────────────
// Con el cuarto 1 visible: rack cada 30 s, CPU/temperatura cada 10 s.
let deskPollAt = -999, sysPollAt = -999;
async function getJSON(url) {
  try {
    const r = await fetch(url, { headers: { 'X-Desk-Token': TOKEN } });
    return r.ok ? await r.json() : null;
  } catch (err) { console.warn(url, err); return null; }
}
async function pollRack() {
  const j = await getJSON('/api/rack/summary');
  if (!j) return;
  const a = j.bad > 0 ? 'bad' : j.warn > 0 ? 'warn' : '';
  if (a !== rackAlert) { rackAlert = a; if (termRedraw) termRedraw(); dirty = true; }
}
async function pollSys() {
  const j = await getJSON('/api/sys');
  if (!j) return;
  mugSetHot(j.temp != null ? j.temp >= 70 : j.cpu >= 70);
}
function deskPollStep(s) {
  if (!rooms.onDesk()) return;
  if (rackOn && s - deskPollAt >= 30 * FPS) { deskPollAt = s; pollRack(); }   // sin cuarto rack, sin alerta en el CRT
  if (s - sysPollAt >= 10 * FPS) { sysPollAt = s; pollSys(); }
}
const DAYS = ['DOM', 'LUN', 'MAR', 'MIE', 'JUE', 'VIE', 'SAB'];
const MONTHS = ['ENE', 'FEB', 'MAR', 'ABR', 'MAY', 'JUN', 'JUL', 'AGO', 'SEP', 'OCT', 'NOV', 'DIC'];
function updateDate(now) {
  const s = `${DAYS[now.getDay()]} ${pad(now.getDate())} ${MONTHS[now.getMonth()]} · ${pad(now.getHours())}:${pad(now.getMinutes())}`;
  if (dateEl.textContent !== s) dateEl.textContent = s;
}

// ── Bucle: solo se redibuja cuando cambia un paso o hay entrada ─────────────
function frame(ts) {
  const s = Math.floor((ts / 1000) * FPS);
  if (s !== step) {
    step = s;
    const now = new Date();
    for (const t of tickers) if (t(step, now)) dirty = true;
    for (const it of items) if (it.tick) { it.tick(step); dirty = true; }
    if (selected && selected.slide) {
      const z = selected.baseZ + Math.min(selected.slide, (step - selStep + 1) * 5);
      if (z !== selected.group.position.z) { selected.group.position.z = z; dirty = true; }
    } else if (selected) {
      selected.group.position.y = selected.baseY + HOP[step % HOP.length];
      dirty = true;
    }
    updateDate(now);
    rooms.step(step, now);
    musicStep(step);
    deskPollStep(step);
  }
  if (dirty && rooms.deskVisible()) {
    dirty = false;
    post.render();
    updateOverlay();
  }
  requestAnimationFrame(frame);
}

async function start() {
  try {
    const r = await fetch('/api/apps', { headers: { 'X-Desk-Token': TOKEN } });
    if (r.ok) for (const a of await r.json()) meta[a.id] = a;
  } catch (err) {
    console.warn('sin backend: las etiquetas usan el id', err);
  }
  resize();
  setSelected(order.find((i) => i.id === 'terminal') || order[0]);
  rooms.start((parseInt(params.get('room'), 10) || 1) - 1);
  requestAnimationFrame(frame);
}
start();
