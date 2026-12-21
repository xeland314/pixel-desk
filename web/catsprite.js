// El gato dibujado con los sprites horneados (los de mini/ y android/) en vez
// de con cajas. Solo se usa con los retocados píxel a píxel en el creador: esos
// retoques no existen en 3D. Rutinas y luces, como en mini/main.c.
import * as THREE from './vendor/three.module.js';
import { LAYER_FX, LAYER_MASK } from './scene/lighting.js';

const NEXT = { napIn: 'sleep', napOut: 'sit', bellyIn: 'bellyLoop', bellyLoop: 'bellyOut', bellyOut: 'sit' };
const NAP_S = 8 * 60;
const HEAD = 26;            // sitio encima para las «Z»
const LIGHTS = [[5.5, 'night'], [6.5, 'dusk'], [7.5, 'day'], [17.5, 'day'], [18.5, 'dusk'], [19.5, 'night']];
const rnd = (a, b) => a + Math.random() * (b - a);
const isNight = () => { const h = new Date().getHours(); return h >= 22 || h < 7; };

/** Luz de partida, de llegada y cuánto (0..1, a octavos). */
function lightAt(h) {
  for (let i = 1; i < LIGHTS.length; i++) {
    const [h0, from] = LIGHTS[i - 1], [h1, to] = LIGHTS[i];
    if (h > h0 && h <= h1) return [from, to, Math.round(((h - h0) / (h1 - h0)) * 8) / 8];
  }
  return ['night', 'night', 0];
}

/** Dentro de `parent`, que está en `at` = [x, z] de la mesa. Devuelve tick(step), como buildCat. */
export function buildCatSprite(parent, C, { api, theme, at }) {
  const cv = document.createElement('canvas');
  const g = cv.getContext('2d');
  const tex = new THREE.CanvasTexture(cv);
  tex.magFilter = tex.minFilter = THREE.NearestFilter;
  tex.generateMipmaps = false;
  tex.colorSpace = THREE.SRGBColorSpace;
  let spec = null, box = null;
  const sheets = {};

  const load = async () => {
    const get = async (path) => {
      const r = await api(path);
      if (!r.ok) throw new Error(`${path}: ${r.status}`);
      return r;
    };
    const s = await (await get('/api/cat/spec')).json();
    await Promise.all(['day', 'dusk', 'night'].map(async (l) => {
      sheets[l] = await createImageBitmap(await (await get(`/api/cat/sheet?theme=${theme}&light=${l}`)).blob());
    }));
    const x0 = Math.min(...s.frames.map((f) => f[4])), y0 = Math.min(...s.frames.map((f) => f[5])) - HEAD;
    box = { x: x0, y: y0, w: Math.max(...s.frames.map((f) => f[4] + f[2])) - x0 + 8, h: Math.max(...s.frames.map((f) => f[5] + f[3])) - y0 };
    cv.width = box.w;
    cv.height = box.h;
    // Los cuadros ya llevan la proyección oblicua y lo que los tapa: el plano
    // la deshace (KX, KY de desk.js) y se pinta sin mirar la profundidad.
    const m = new THREE.Mesh(new THREE.PlaneGeometry(box.w, box.h), new THREE.MeshBasicMaterial({ map: tex, transparent: true, alphaTest: 0.5, depthTest: false }));
    m.position.set(box.x + box.w / 2 - at[0] + 0.3 * at[1], -(box.y + box.h / 2) + 0.4 * at[1], 0);
    m.renderOrder = 5;
    m.layers.set(LAYER_FX);
    // Su silueta, para que el contorno rodee al gato y no lo cruce.
    const sil = new THREE.Mesh(m.geometry, new THREE.ShaderMaterial({
      uniforms: { map: { value: tex }, on: { value: 0 } },
      vertexShader: 'varying vec2 vUv; void main() { vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
      fragmentShader: 'uniform sampler2D map; uniform float on; varying vec2 vUv; void main() { if (texture2D(map, vUv).a < 0.5) discard; gl_FragColor = vec4(vec3(on), 1.0); }',
      depthTest: false,
    }));
    sil.position.copy(m.position);
    sil.layers.set(LAYER_MASK);
    parent.add(m, sil);
    spec = s;
  };
  load().catch((err) => console.error('gato con sprites', err));

  let mode = '', k = 0, loops = 0, until = 0, blinkAt = 0, peek = -1, peekAt = 0, musicOn = false, shown = '';
  function enter(next, now) {
    mode = next; k = 0; peek = -1;
    if (mode === 'sit') { until = now + (isNight() ? rnd(20, 60) : rnd(90, 240)); blinkAt = now + rnd(3, 7); }
    if (mode === 'sleep') { until = now + NAP_S; peekAt = now + rnd(40, 120); }
    loops = mode === 'bellyLoop' ? 4 + Math.floor(rnd(0, 4)) : 1;
  }

  function zed(x, y) {
    g.fillStyle = C.cream;
    g.fillRect(x - 2, y - 2, 5, 1);
    for (let j = 1; j <= 3; j++) g.fillRect(x + 2 - j, y - 2 + j, 1, 1);
    g.fillRect(x - 2, y + 2, 5, 1);
  }

  const tick = () => {
    if (!spec) return;
    const now = performance.now() / 1000, night = isNight(), A = spec.anim;
    if (!mode) enter(night ? 'sleep' : 'sit', now);
    else if (mode === 'sit') { if (now >= until) enter(night || Math.random() < 0.45 ? 'napIn' : 'bellyIn', now); }
    else if (mode === 'sleep') { if (now >= until && !night) enter('napOut', now); }
    else if (k >= A[mode].length * loops) enter(NEXT[mode], now);
    let a = A[mode], i = k++, z = -1;
    if (mode === 'sit' && musicOn) a = A.nod;
    if (mode === 'sit' && now >= blinkAt) { a = A.blink; blinkAt = now + rnd(3, 7); }
    if (mode === 'sleep') {
      if (night && peek < 0 && now >= peekAt) peek = 0;
      if (peek < 8 || peek > 23) z = i % 24;
      if (peek >= 0) {
        a = A.peek; i = peek;
        if (++peek >= A.peek.length) { peek = -1; peekAt = now + rnd(40, 120); }
      }
    }
    const n = a[i % a.length], d = new Date(), [from, to, mix] = lightAt(d.getHours() + d.getMinutes() / 60);
    const key = [n, z, from, to, mix].join();
    if (key === shown) return;
    shown = key;
    const [sx, sy, w, h, x, y] = spec.frames[n];
    g.clearRect(0, 0, box.w, box.h);
    for (const [l, alpha] of [[from, 1], [to, mix]]) {
      if (!alpha) continue;
      g.globalAlpha = alpha;
      g.drawImage(sheets[l], sx, sy, w, h, x - box.x, y - box.y, w, h);
    }
    g.globalAlpha = 1;
    if (z >= 0) spec.z.forEach((p, j) => { const t = (z + j * 12) % 24; zed(p.x + (t >> 3) - box.x, p.y - (t >> 1) - box.y); });
    tex.needsUpdate = true;
  };
  tick.setMusic = (on) => { musicOn = !!on; };
  return tick;
}
