// Iluminación interior según la hora local: día, atardecer y noche.
// De noche encienden el flexo, el brillo verde del CRT y el LED del tocadiscos.
// Se recalcula como mucho una vez por minuto y solo pide redibujar si cambia.
import * as THREE from '../vendor/three.module.js';

const col = (h) => new THREE.Color(h);

// Puntos clave por hora (decimal). Entre ellos se interpola, cuantizado a 1/8
// para que el cambio sea por escalones y no un degradado continuo.
function keys(light) {
  const day = { amb: col('#ffffff'), ambK: light ? 0.62 : 0.5, sun: col('#ffffff'), sunK: light ? 0.62 : 0.75, dir: [-0.3, 0.85, 0.45], dark: 0 };
  const dusk = { amb: col('#ffd2c0'), ambK: light ? 0.5 : 0.36, sun: col('#ff8a3c'), sunK: light ? 0.6 : 0.7, dir: [-0.85, 0.3, 0.45], dark: 0.3 };
  const night = light
    ? { amb: col('#a9b8ee'), ambK: 0.42, sun: col('#7f86d8'), sunK: 0.3, dir: [-0.5, 0.6, 0.5], dark: 0.3 }
    : { amb: col('#7468d8'), ambK: 0.58, sun: col('#5a68d8'), sunK: 0.4, dir: [-0.5, 0.6, 0.5], dark: 0.42 };
  return [[5.5, night], [6.5, dusk], [7.5, day], [17.5, day], [18.5, dusk], [19.5, night]];
}

/** Capa de los planos translúcidos (cono, mancha): quedan fuera de la máscara. */
export const LAYER_FX = 2;
/** Siluetas con transparencia para la máscara de contorno: { material.uniforms.on }. */
export const LAYER_MASK = 3;

export function createLighting({ scene, world, box, ambient, sun, light, tickers, hourOverride }) {
  const K = keys(light);
  const baseBg = scene.background.clone();
  const backdrop = [];   // pared y suelo: materiales sin luz, se oscurecen a mano
  world.traverse((o) => { if (o.userData.backdrop && o.material) backdrop.push([o.material, o.material.color.clone()]); });

  // ── Flexo: base, brazo articulado y pantalla, todo de cajas ───────────────
  const lamp = new THREE.Group();
  lamp.position.set(-69, 0, 14);    // en la esquina: el cono no pisa el CRT
  world.add(lamp);
  box(lamp, 12, 2, 10, '#5a5a6a', 0, 0, 0);               // base
  box(lamp, 2, 22, 2, '#8a8a9a', -3, 2, 0);               // brazo inferior
  const up = box(lamp, 2, 12, 2, '#8a8a9a', -3, 24, 0);
  up.rotation.z = -0.5;                                    // brazo superior inclinado
  box(lamp, 12, 4, 8, '#f08030', 3, 31, 0);               // pantalla
  const bulb = box(lamp, 8, 1, 5, '#ffd27a', 3, 30, 0);   // bombilla
  bulb.material = new THREE.MeshBasicMaterial({ color: '#7a6a50' });

  // Cono de luz escalonado (sin degradados) y mancha sobre la mesa.
  const fx = [];
  const plane = (w, h, d, y, opacity) => {
    const m = new THREE.MeshBasicMaterial({ color: '#ffc864', transparent: true, opacity, depthWrite: false });
    const p = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), m);
    p.position.set(3, y, 0);
    p.layers.set(LAYER_FX);
    lamp.add(p);
    fx.push(p);
  };
  for (let i = 0; i < 4; i++) plane(8 + i * 2, 7.5, 7 + i * 3, 26.25 - i * 7.5, 0.07);
  for (let i = 0; i < 3; i++) plane(18 - i * 5, 0.4, 20 - i * 6, 0.3 + i * 0.1, 0.1);

  const lampLight = new THREE.PointLight('#ffb55a', 0, 260, 1);
  lampLight.position.set(-48, 34, 62);   // desde delante: el gato se lee también de noche
  const crtLight = new THREE.PointLight('#4dff7a', 0, 90, 1.6);
  crtLight.position.set(-38, 18, 10);
  const ledLight = new THREE.PointLight('#5cff6a', 0, 26, 1.6);
  ledLight.position.set(26, 6, 4);
  world.add(lampLight, crtLight, ledLight);

  const lerpKey = (a, b, t) => ({
    amb: a.amb.clone().lerp(b.amb, t), ambK: a.ambK + (b.ambK - a.ambK) * t,
    sun: a.sun.clone().lerp(b.sun, t), sunK: a.sunK + (b.sunK - a.sunK) * t,
    dir: a.dir.map((v, i) => v + (b.dir[i] - v) * t), dark: a.dark + (b.dark - a.dark) * t,
  });
  function at(h) {
    if (h <= K[0][0]) return K[0][1];
    for (let i = 1; i < K.length; i++) {
      if (h <= K[i][0]) {
        const [h0, a] = K[i - 1], [h1, b] = K[i];
        return lerpKey(a, b, Math.round(((h - h0) / (h1 - h0)) * 8) / 8);
      }
    }
    return K[K.length - 1][1];
  }

  let last = '';
  function apply(now) {
    const h = hourOverride != null ? hourOverride : now.getHours() + now.getMinutes() / 60;
    const k = at(h);
    const night = h < 6.5 || h >= 18.5;
    const key = `${k.ambK.toFixed(3)}${k.amb.getHexString()}${k.sunK.toFixed(3)}${k.sun.getHexString()}${k.dir.join()}${k.dark.toFixed(3)}${night}`;
    if (key === last) return false;
    last = key;
    ambient.color.copy(k.amb); ambient.intensity = Math.PI * k.ambK;
    sun.color.copy(k.sun); sun.intensity = Math.PI * k.sunK;
    sun.position.set(...k.dir);
    const f = 1 - k.dark;
    const tint = col('#3a3a8a');
    for (const [m, c0] of backdrop) m.color.copy(c0).multiplyScalar(f).lerp(tint.clone().multiplyScalar(0.3), 0.2 * k.dark);
    scene.background.copy(baseBg).multiplyScalar(f);
    lampLight.intensity = night ? 180 * Math.min(1, k.dark / 0.3) : 0;
    crtLight.intensity = night ? Math.PI * 0.55 : 0;
    ledLight.intensity = night ? Math.PI * 0.35 : 0;
    for (const p of fx) p.visible = night;
    bulb.material.color.set(night ? '#ffd27a' : '#7a6a50');
    return true;
  }

  let lastMinute = -1;
  tickers.push((step, now) => {
    if (now.getMinutes() === lastMinute) return false;
    lastMinute = now.getMinutes();
    return apply(now);
  });
  apply(new Date());
}
