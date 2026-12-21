// La habitación de pixel-desk recompuesta en vertical (180 px de ancho) y
// horneada a sprites. Misma geometría, proyección oblicua, luces y paleta que
// web/desk.js; aquí 1 unidad de escena = 1 píxel.
//
// Todas las coordenadas que salen a scene.json están en píxeles de escena,
// relativas al centro del tablero de la mesa (x a la derecha, y hacia abajo).
import * as THREE from '/desk/vendor/three.module.js';
import { createLighting, LAYER_FX } from '/desk/scene/lighting.js';

const KX = 0.3, KY = 0.4;
const W = 320, H = 480;            // lienzo de horneado
const OX = W / 2, OY = 320;        // píxel del lienzo donde cae el origen
const CAT_AT = [4, 0, 21];
const FLOOR = -62;                 // y del suelo

const theme = new URLSearchParams(location.search).get('theme') === 'light' ? 'light' : 'dark';

// Reloj y azar controlados: cat.js los usa para decidir rutinas y parpadeos.
const RealDate = Date;
let clock = new RealDate(2026, 0, 1, 12, 0).getTime();
window.Date = class extends RealDate {
  constructor(...a) { if (a.length) super(...a); else super(clock); }
  static now() { return clock; }
};
let dice = 0;
Math.random = () => dice;

// Horas representativas de cada luz (minutos distintos: lighting.js solo
// recalcula cuando cambia el minuto).
const LIGHTS = { day: [12, 1], dusk: [18, 30], night: [23, 5] };

export async function main() {
  document.documentElement.dataset.theme = theme;
  const css = getComputedStyle(document.documentElement);
  const C = {};
  for (const [k, v] of Object.entries({
    cream: '--cat-cream', sand: '--cat-sand', orange: '--cat-orange', rust: '--cat-rust', brown: '--cat-brown',
    charcoal: '--cat-charcoal', gray: '--cat-gray', sage: '--cat-sage', ground: '--ground', panel: '--panel',
    panel2: '--panel-2', line: '--line', screen: '--screen', screen2: '--screen-2', ok: '--sem-ok', alt: '--sem-alt',
    bad: '--sem-bad', kw: '--tok-kw', str: '--tok-str', fn: '--tok-fn', num: '--tok-num',
  })) {
    C[k] = css.getPropertyValue(v).trim();
    if (!C[k]) throw new Error(`falta el token ${v}`);
  }

  const renderer = new THREE.WebGLRenderer({ antialias: false, alpha: true, preserveDrawingBuffer: true });
  renderer.setPixelRatio(1);
  renderer.setSize(W, H, false);
  const gl = renderer.getContext();

  const scene = new THREE.Scene();
  scene.background = new THREE.Color(C.ground);      // lo lee createLighting
  const camera = new THREE.OrthographicCamera(-OX, W - OX, OY, OY - H, 1, 2000);
  camera.position.set(0, 0, 600);
  camera.layers.enable(LAYER_FX);
  const world = new THREE.Group();
  world.matrixAutoUpdate = false;
  world.matrix.set(1, 0, -KX, 0, 0, 1, -KY, 0, 0, 0, 1, 0, 0, 0, 0, 1);
  scene.add(world);
  const ambient = new THREE.AmbientLight(0xffffff);
  const sun = new THREE.DirectionalLight(0xffffff);
  scene.add(ambient, sun);

  // ── Construcción ──
  const box = (parent, w, h, d, color, x = 0, y = 0, z = 0) => {
    const m = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), new THREE.MeshLambertMaterial({ color }));
    m.position.set(x, y + h / 2, z);
    parent.add(m);
    return m;
  };
  const group = (parent, x = 0, y = 0, z = 0) => {
    const g = new THREE.Group();
    g.position.set(x, y, z);
    parent.add(g);
    return g;
  };
  const pixelTexture = (w, h, draw) => {
    const c = document.createElement('canvas');
    c.width = w; c.height = h;
    draw(c.getContext('2d'), w, h);
    const t = new THREE.CanvasTexture(c);
    t.magFilter = t.minFilter = THREE.NearestFilter;
    t.generateMipmaps = false;
    t.colorSpace = THREE.SRGBColorSpace;
    return t;
  };
  const screen = (parent, w, h, tex, x, y, z) => {
    const m = new THREE.Mesh(new THREE.PlaneGeometry(w, h), new THREE.MeshBasicMaterial({ map: tex }));
    m.position.set(x, y, z);
    parent.add(m);
    return m;
  };
  /** Pantalla que dibuja la app: en el sprite queda como un hueco. */
  const hole = (parent, w, h, x, y, z) => {
    const m = screen(parent, w, h, null, x, y, z);
    m.material.colorWrite = false;
    m.renderOrder = -1;                // antes que nada: solo deja profundidad
    return m;
  };

  // Pared, zócalo y suelo: periódicos cada 8 px, se exporta una sola columna.
  const room = group(world);
  const grid = (fill, line) => {
    const t = pixelTexture(8, 8, (g) => {
      g.fillStyle = fill; g.fillRect(0, 0, 8, 8);
      g.fillStyle = line; g.fillRect(0, 0, 8, 1); g.fillRect(0, 0, 1, 8);
    });
    t.wrapS = t.wrapT = THREE.RepeatWrapping;
    t.repeat.set(100, 100);
    return t;
  };
  const backdrop = (fill, line) => {
    const m = new THREE.Mesh(new THREE.PlaneGeometry(800, 800), new THREE.MeshBasicMaterial({ map: grid(fill, line) }));
    m.userData.backdrop = true;
    room.add(m);
    return m;
  };
  backdrop(C.panel, C.panel2).position.set(0, FLOOR + 400, -46);
  const floor = backdrop(C.panel2, C.line);
  floor.rotation.x = -Math.PI / 2;
  floor.position.set(0, FLOOR, 354);
  box(room, 800, 3, 2, C.orange, 0, FLOOR, -45);

  // ── Pared: ventana y repisas ──
  const wall = group(world);
  const win = group(wall, 24, 158, -44);
  box(win, 58, 42, 3, C.gray);
  const skyHole = hole(win, 52, 36, 0, 21, 1.7);

  // Calendario de pared: la hoja la dibuja la app (fecha y próximo evento).
  const page = group(wall, -55, 158, -44);
  box(page, 72, 42, 3, C.brown);
  const pageHole = hole(page, 66, 36, 0, 21, 1.7);

  const shelf = group(wall, -34, 100, -34);
  box(shelf, 92, 4, 22, C.brown, 0, -4, 0);
  for (const x of [-38, 38]) box(shelf, 4, 10, 16, C.charcoal, x, -14, -2);
  [C.sand, C.orange, C.sand, C.sage, C.rust, C.sand].forEach((c, i, all) => {
    const f = box(shelf, 8, 24 + (i % 3) * 2, 16, c, -38 + i * 10, 0, 0);
    box(shelf, 4, 3, 1, C.cream, -38 + i * 10, 14, 8.5);
    if (i === all.length - 1) { f.rotation.z = -0.22; f.position.x += 4; }
  });
  // Los libros de código, tumbados en el extremo de la repisa.
  box(shelf, 18, 5, 16, C.kw, 34, 0, 0);
  box(shelf, 16, 3, 1, C.cream, 35, 1, 8);
  box(shelf, 16, 5, 14, C.fn, 34, 5, 0).rotation.y = 0.12;
  box(shelf, 14, 4, 12, C.num, 33, 10, 0).rotation.y = -0.1;

  // ── Mesa ──
  const desk = group(world);
  box(desk, 156, 6, 78, C.rust, 0, -6, 0);
  box(desk, 146, 12, 3, C.brown, 0, -18, 34);
  for (const [x, z] of [[-70, 30], [70, 30], [-70, -30], [70, -30]]) box(desk, 8, 56, 8, C.brown, x, FLOOR, z);
  box(desk, 62, 34, 62, C.brown, 35, -40, 2);
  const drawers = group(desk, 35, 0, 34);
  for (const y of [-22, -37]) {
    box(drawers, 54, 12, 2, C.rust, 0, y, 0);
    box(drawers, 8, 2, 2, C.orange, 0, y + 5, 2);
  }

  const crt = group(desk, -38, 0, -18);
  box(crt, 24, 4, 22, C.gray);
  box(crt, 42, 32, 30, C.charcoal, 0, 4, 0);
  box(crt, 36, 26, 1, C.brown, 0, 7, 15.2);
  const crtHole = hole(crt, 30, 20, 0, 20, 15.9);
  box(crt, 2, 2, 1, C.ok, 16, 5, 15.4);

  const deck = group(desk, 42, 0, -18);
  box(deck, 42, 8, 34, C.charcoal);
  box(deck, 42, 2, 34, C.gray, 0, 8, 0);
  const disc = group(deck, -4, 10, 0);
  const cyl = (r, h, seg, color, y) => {
    const m = new THREE.Mesh(new THREE.CylinderGeometry(r, r, h, seg), new THREE.MeshLambertMaterial({ color }));
    m.position.y = y;
    disc.add(m);
  };
  cyl(13, 2, 16, C.screen2, 1);
  cyl(5, 2.6, 8, C.orange, 1.3);
  box(disc, 2, 0.6, 7, C.cream, 0, 2.1, 8);      // brillo: deja ver el giro
  const ARM = [0.35, 0.05, -0.25, -0.5];         // de reposo a puesto, como en desk.js
  const arm = group(deck, 16, 11, -12);
  arm.rotation.y = ARM[0];
  box(arm, 2, 2, 20, C.sage, 0, 0, 10);
  box(arm, 3, 1, 4, C.cream, 0, -0.6, 21);
  box(deck, 4, 5, 4, C.sand, 16, 10, -12);
  box(deck, 2, 2, 1, C.ok, -16, 3, 17.2);

  // Algo mayor que la original: a 1 px por unidad se perdía la forma.
  const mug = group(desk, 58, 0, 28);
  box(mug, 10, 10, 8, C.cream);
  box(mug, 10.2, 2, 8.2, C.rust, 0, 4, 0);
  box(mug, 8, 0.4, 6, C.brown, 0, 10, 0);
  for (const y of [2, 7]) box(mug, 3, 1, 2, C.cream, 6.5, y, 3);
  box(mug, 1, 6, 2, C.cream, 7.5, 2, 3);

  const nest = group(desk, ...CAT_AT);
  const rug = new THREE.Mesh(new THREE.CylinderGeometry(17, 17, 0.6, 24), new THREE.MeshLambertMaterial({ color: C.sand }));
  rug.scale.x = 1.7;
  rug.position.y = 0.3;
  nest.add(rug);
  box(nest, 16, 2, 11, C.charcoal, -19, 0.6, 4);
  box(nest, 14, 0.4, 6, C.gray, -19, 2.6, 5.5);
  box(nest, 16, 12, 1.5, C.charcoal, -19, 2.6, -1.5);
  screen(nest, 14, 10, pixelTexture(14, 10, (c, w, h) => {
    c.fillStyle = C.screen; c.fillRect(0, 0, w, h);
    c.fillStyle = C.ok; c.fillRect(1, 1, 5, 1);
    c.fillStyle = C.sage; c.fillRect(1, 3, 10, 1); c.fillRect(1, 5, 7, 1);
    c.fillStyle = C.orange; c.fillRect(1, 7, 3, 1);
  }), -19, 8.6, -0.6);

  // ── Luz: la de pixel-desk, con el flexo y los brillos en su sitio nuevo ──
  const tickers = [];
  const before = new Set(world.children);
  createLighting({ scene, world, box, ambient, sun, light: theme === 'light', tickers });
  const [lamp, lampLight, crtLight, ledLight] = world.children.filter((o) => !before.has(o));
  if (!lamp?.isGroup || !ledLight?.isPointLight) throw new Error('lighting.js cambió: revisar el flexo y sus luces');
  desk.add(lamp);
  lamp.position.set(-69, 0, 14);
  // En el móvil el gato tiene que leerse también de noche: el flexo alumbra
  // desde delante y cae más despacio que en el escritorio.
  lampLight.position.set(-48, 34, 62);
  lampLight.decay = 1;
  lampLight.distance = 260;
  const LAMP = { day: 0, dusk: 35, night: 180 };
  crtLight.position.set(-38, 18, 10);
  ledLight.position.set(26, 6, 4);
  const bg = scene.background;         // lighting.js lo tiñe; los sprites van sin fondo
  const setLight = (name) => {
    scene.background = bg;
    for (const t of tickers) t(0, new Date(2026, 0, 1, ...LIGHTS[name]));
    scene.background = null;
    lampLight.intensity = LAMP[name];
  };
  setLight('day');

  // ── Horneado ──
  const raw = (bg) => {
    renderer.setClearColor(bg, 1);
    renderer.render(scene, camera);
    const b = new Uint8Array(W * H * 4);
    gl.readPixels(0, 0, W, H, gl.RGBA, gl.UNSIGNED_BYTE, b);
    return b;
  };
  /** Render con alfa exacto: la diferencia entre fondo negro y blanco. */
  const bake = () => dither(bakeRaw());
  function bakeRaw() {
    const k = raw(0x000000), w = raw(0xffffff);
    const img = new ImageData(W, H);
    for (let y = 0; y < H; y++) {
      for (let x = 0; x < W; x++) {
        const s = ((H - 1 - y) * W + x) * 4, d = (y * W + x) * 4;
        const a = 255 - Math.max(w[s] - k[s], w[s + 1] - k[s + 1], w[s + 2] - k[s + 2]);
        if (a <= 2) continue;
        for (let i = 0; i < 3; i++) img.data[d + i] = Math.min(255, Math.round((k[s + i] * 255) / a));
        img.data[d + 3] = a;
      }
    }
    return img;
  }
  function show(...groups) {
    for (const g of [room, wall, desk]) g.visible = groups.includes(g);
  }
  /** Recuadro en píxeles de una pantalla (hueco). */
  function rectOf(mesh) {
    const hidden = [];
    scene.traverse((o) => { if (o.isMesh && o !== mesh && o.visible) { o.visible = false; hidden.push(o); } });
    mesh.material.colorWrite = true;
    const r = bounds(bake());
    mesh.material.colorWrite = false;
    for (const o of hidden) o.visible = true;
    return { x: r.x - OX, y: r.y - OY, w: r.w, h: r.h };
  }

  const { buildCat } = await import('/desk/cat.js');
  const out = { room: null, wall: null, desk: null };

  show(wall); out.sky = rectOf(skyHole); out.page = rectOf(pageHole);
  show(desk); out.crt = rectOf(crtHole);

  // Recuadro de cada objeto que se puede tocar en el inicio.
  out.objects = {};
  for (const [id, g] of Object.entries({ window: win, page, shelf, crt, deck, cat: nest, drawers })) {
    const root = g.parent;
    show(root);
    const off = root.children.filter((o) => o !== g && o.visible);
    for (const o of off) o.visible = false;
    const r = bounds(bake());
    for (const o of off) o.visible = true;
    out.objects[id] = { x: r.x - OX, y: r.y - OY, w: r.w, h: r.h, wall: root === wall };
  }

  deck.visible = false;              // va aparte, animado
  for (const name in LIGHTS) {
    setLight(name);
    // La columna va sin las luces puntuales, que romperían el periodo.
    const pts = [lampLight, crtLight, ledLight].map((l) => [l, l.intensity]);
    for (const [l] of pts) l.intensity = 0;
    show(room);
    out.room = { y: -OY };
    await save(`assets/${theme}/${name}/room.png`, crop(bake(), { x: OX, y: 0, w: 8, h: H }));
    for (const [l, v] of pts) l.intensity = v;
    for (const [id, g] of [['wall', wall], ['desk', desk]]) {
      show(g);
      const img = bake();
      // Mismo recorte en las tres luces: el de noche incluye el cono.
      const r = { x: 40, y: id === 'wall' ? 60 : 240, w: 240, h: id === 'wall' ? 200 : 180 };
      const b = bounds(img);
      if (b.x < r.x || b.y < r.y || b.x + b.w > r.x + r.w || b.y + b.h > r.y + r.h) throw new Error(`${id} no cabe: ${JSON.stringify(b)}`);
      out[id] = { x: r.x - OX, y: r.y - OY };
      await save(`assets/${theme}/${name}/${id}.png`, crop(img, r));
    }
  }

  // ── Lo animado: se graba paso a paso ──
  deck.visible = true;
  show(desk);
  /** El resto de la mesa solo tapa: escribe profundidad pero no color. */
  function maskAll(except) {
    const keep = new Set();
    except?.traverse((o) => keep.add(o));
    desk.traverse((o) => {
      if (!o.isMesh || keep.has(o)) return;
      if (o.layers.isEnabled(LAYER_FX)) o.layers.disableAll();
      else { o.material.colorWrite = false; o.renderOrder = -1; }
    });
  }
  /** Graba cuadros sin repetir los iguales. */
  function reel(roles) {
    const frames = [], seen = new Map();
    const shoot = () => {
      const imgs = {};
      let key = '';
      for (const name in LIGHTS) { setLight(name); imgs[name] = bake(); key += hash(imgs[name].data); }
      if (!seen.has(key)) {
        seen.set(key, frames.length);
        const r = bounds(imgs.day);
        if (roles) imgs.roles = roles();
        frames.push({ r, imgs: Object.fromEntries(Object.entries(imgs).map(([n, i]) => [n, crop(i, r)])) });
      }
      return seen.get(key);
    };
    /** Guarda el atlas (por filas, de más alto a más bajo) y devuelve su índice. */
    const save_ = async (file) => {
      const AW = 512;
      let x = 0, y = 0, row = 0;
      for (const f of [...frames].sort((a, b) => b.r.h - a.r.h)) {
        if (x + f.r.w > AW) { x = 0; y += row; row = 0; }
        f.ax = x; f.ay = y;
        x += f.r.w; row = Math.max(row, f.r.h);
      }
      for (const name in LIGHTS) {
        const sheet = new ImageData(AW, y + row);
        for (const f of frames) blit(sheet, f.imgs[name], f.ax, f.ay);
        await save(`assets/${theme}/${name}/${file}.png`, sheet);
      }
      // Cada cuadro: x, y en el atlas, ancho, alto, y posición en la escena.
      return frames.map((f) => [f.ax, f.ay, f.r.w, f.r.h, f.r.x - OX, f.r.y - OY]);
    };
    /** Mismo atlas, con la zona del gato en vez del color: 1 cuerpo … 6 nariz (ver ROLES). */
    const saveRoles = async (file) => {
      const h = Math.max(...frames.map((f) => f.ay + f.r.h)), sheet = new ImageData(512, h);
      for (const f of frames) blit(sheet, f.imgs.roles, f.ax, f.ay);
      await save(file, sheet);
    };
    return { frames, shoot, save: save_, saveRoles };
  }

  // Tocadiscos: el brazo de reposo a puesto y una vuelta de disco.
  maskAll(deck);
  const deckReel = reel();
  const anim = {};
  anim.arm = [0, 1, 2].map((k) => { arm.rotation.y = ARM[k]; return deckReel.shoot(); });
  arm.rotation.y = ARM[3];
  anim.spin = Array.from({ length: 16 }, (_, i) => { disc.rotation.y = -i * Math.PI / 8; return deckReel.shoot(); });
  arm.rotation.y = ARM[0];
  disc.rotation.y = 0;
  out.deckFrames = await deckReel.save('deck');

  // El gato: cada rutina de cat.js.
  maskAll();
  // Las zonas que se pueden recolorear, en el orden de la paleta de un gato
  // (cats.json). La nariz, del color de las rayas, se reconoce por su nombre.
  const ROLES = [C.orange, C.rust, C.cream, C.sand, C.brown];
  const roleOf = new Map(ROLES.map((c, i) => [new THREE.Color(c).getHex(), i]));
  let catRoot = null;
  const { frames, shoot, save: saveCat, saveRoles } = reel(() => {
    const back = [];
    catRoot.traverse((o) => {
      if (!o.isMesh || !o.material.isMeshLambertMaterial) return;
      const role = o.name === 'nose' ? ROLES.length : roleOf.get(o.material.color.getHex());
      if (role === undefined) throw new Error(`color sin zona: ${o.material.color.getHexString()}`);
      back.push([o, o.material]);
      o.material = new THREE.MeshBasicMaterial({ color: new THREE.Color(`rgb(${(role + 1) * 40},0,0)`) });
    });
    const img = bakeRaw();
    for (const [o, m] of back) o.material = m;
    for (let i = 0; i < img.data.length; i += 4) {
      const v = img.data[i + 3] ? Math.round(img.data[i] / 40) : 0;
      img.data[i] = img.data[i + 1] = img.data[i + 2] = v;
      img.data[i + 3] = 255;
    }
    return img;
  });
  function cat(mode) {
    history.replaceState(null, '', `?theme=${theme}&cat=${mode}`);
    const g = group(desk, ...CAT_AT);
    const tick = buildCat(g, C);
    catRoot = g;
    const zs = g.children.filter((o) => o.isMesh);    // las «Z» las dibuja la app
    if (zs.length !== 2) throw new Error('cat.js cambió: se esperaban dos «Z»');
    for (const z of zs) z.layers.disableAll();
    let step = 0;
    return {
      zs,
      step: () => { tick(step++); return shoot(); },
      skip: () => tick(step++),
      music: tick.setMusic,
      end: () => desk.remove(g),
    };
  }
  const times = (n, f) => Array.from({ length: n }, f);
  const LOOP = 16;      // periodo de la cola

  dice = 0.999;         // que no cambie de rutina mientras graba
  let c = cat('');
  c.skip();
  times(LOOP - 1, c.skip);
  anim.sit = times(LOOP, c.step);
  anim.blink = times(LOOP, () => { clock += 10_000; return c.step(); });
  c.music(true);        // cabecea al compás
  anim.nod = times(LOOP, c.step);
  c.end();
  const sitting = new Set([...anim.sit, ...anim.blink]);
  /** Graba hasta volver a estar sentado. */
  const untilSit = (k) => {
    const f = times(140, k.step);
    let n = f.length;
    while (n && sitting.has(f[n - 1])) n--;
    if (n === f.length) throw new Error('la rutina no termina sentado');
    return f.slice(0, n);
  };

  c = cat('nap');
  anim.napIn = [];
  while (!c.zs[0].visible) { anim.napIn.push(c.step()); if (anim.napIn.length > 200) throw new Error('no se duerme'); }
  // Posición de las «Z» en el paso 0 de su ciclo.
  out.z = c.zs.map((m, i) => {
    const t = ((anim.napIn.length - 1) + i * 12) % 24;
    const p = m.position.clone().add(new THREE.Vector3(...CAT_AT));
    return { x: Math.round(p.x - (t >> 3) - KX * p.z), y: Math.round(-(p.y - (t >> 1) - KY * p.z)) };
  });
  while ((anim.napIn.length) % 32) { anim.napIn.push(c.step()); }
  anim.sleep = times(32, c.step);
  clock += 9 * 60_000;
  anim.napOut = untilSit(c);
  c.end();

  c = cat('night');
  times(128, c.skip);
  clock += 130_000;
  anim.peek = times(32, c.step);
  c.end();

  dice = 0;             // 60 pasos panza arriba
  c = cat('belly');
  const belly = untilSit(c);
  c.end();
  // Entrada: 7 + 8 pasos. Se corta en 16 para que el bucle empiece en fase.
  anim.bellyIn = belly.slice(0, 16);
  anim.bellyLoop = belly.slice(16, 16 + LOOP);
  anim.bellyOut = belly.slice(16 + LOOP * 3);
  if (anim.bellyLoop.some((f, i) => f !== belly[16 + LOOP + i])) throw new Error('el bucle de la panza no es periódico');

  out.frames = await saveCat('cat');
  if (theme === 'dark') await saveRoles('assets/cat-roles.png');
  // La alfombra y, encima, el gato sentado.
  const o = out.objects.cat, f = frames[anim.sit[0]].r;
  const top = Math.min(o.y, f.y - OY);
  o.h += o.y - top; o.y = top;
  out.anim = anim;
  out.colors = Object.fromEntries(['cream', 'orange', 'rust', 'sage', 'screen', 'screen2', 'ok', 'alt', 'bad', 'num', 'str', 'gray', 'panel2', 'line', 'charcoal'].map((k) => [k, C[k]]));
  out.colors.night = theme === 'light' ? '#1d293d' : '#10102a';   // MOOD de desk.js

  // Icono adaptable: el gato sentado, a píxel entero y dentro de la zona segura.
  if (theme === 'dark') {
    const cat = frames[anim.sit[0]].imgs.day, k = 5, icon = new ImageData(432, 432);
    const x0 = (432 - cat.width * k) >> 1, y0 = (432 - cat.height * k) >> 1;
    for (let y = 0; y < cat.height * k; y++) {
      for (let x = 0; x < cat.width * k; x++) {
        const s = (((y / k) | 0) * cat.width + ((x / k) | 0)) * 4;
        icon.data.set(cat.data.subarray(s, s + 4), ((y + y0) * 432 + x + x0) * 4);
      }
    }
    await save('res/drawable-nodpi/ic_cat.png', icon);
  }
  await post(`assets/${theme}/scene.json`, JSON.stringify(out));
}

// ── Imagen ──────────────────────────────────────────────────────────────────
const BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5];

/** El tramado de postfx.js, en CPU: solo donde la luz hace un degradado suave. */
function dither(img, levels = 24) {
  const { width: w, height: h, data } = img;
  const src = new Uint8ClampedArray(data);
  const lum = (i) => (0.299 * src[i] + 0.587 * src[i + 1] + 0.114 * src[i + 2]) / 255;
  for (let y = 1; y < h - 1; y++) {
    for (let x = 1; x < w - 1; x++) {
      const i = (y * w + x) * 4;
      if (src[i + 3] !== 255) continue;
      const l = lum(i);
      let d = 0;
      for (const j of [i - 4, i + 4, i - w * 4, i + w * 4]) d = Math.max(d, src[j + 3] === 255 ? Math.abs(lum(j) - l) : 0);
      if (d < 0.0015 || d >= 0.02 || l <= 0.001) continue;
      const q = Math.floor(l * levels + (BAYER[(x & 3) + (y & 3) * 4] + 0.5) / 16) / levels;
      for (let c = 0; c < 3; c++) data[i + c] = Math.round((src[i + c] * q) / l);
    }
  }
  return img;
}

function bounds({ width: w, height: h, data }) {
  let x0 = w, y0 = h, x1 = -1, y1 = -1;
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      if (!data[(y * w + x) * 4 + 3]) continue;
      x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
    }
  }
  if (x1 < 0) throw new Error('imagen vacía');
  return { x: x0, y: y0, w: x1 - x0 + 1, h: y1 - y0 + 1 };
}

function crop(img, r) {
  const o = new ImageData(r.w, r.h);
  for (let y = 0; y < r.h; y++) {
    const s = ((y + r.y) * img.width + r.x) * 4;
    o.data.set(img.data.subarray(s, s + r.w * 4), y * r.w * 4);
  }
  return o;
}

function blit(dst, src, x, y) {
  for (let r = 0; r < src.height; r++) dst.data.set(src.data.subarray(r * src.width * 4, (r + 1) * src.width * 4), ((y + r) * dst.width + x) * 4);
}

function hash(d) {
  let a = 0x811c9dc5, b = 5381;
  for (let i = 0; i < d.length; i++) { a = Math.imul(a ^ d[i], 0x01000193); b = (Math.imul(b, 33) + d[i]) | 0; }
  return `${a},${b};`;
}

async function post(name, body) {
  const r = await fetch(`/out/${name}`, { method: 'POST', body });
  if (!r.ok) throw new Error(`no se pudo guardar ${name}`);
}

async function save(name, img) {
  const c = new OffscreenCanvas(img.width, img.height);
  c.getContext('2d').putImageData(img, 0, 0);
  await post(name, await c.convertToBlob({ type: 'image/png' }));
}
