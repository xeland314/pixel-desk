// Post-proceso a la resolución de la escena (sin suavizado):
//  - Tramado ordenado Bayer 4×4, solo donde hay degradado de luz (las caras
//    planas conservan el color exacto del token).
//  - Contorno de 1 px de escena alrededor del objeto seleccionado, a partir de
//    una máscara (profundidad compartida: lo tapado por otros no se contornea).
// Solo se ejecuta cuando la escena está sucia; no hay render continuo.
import * as THREE from '../vendor/three.module.js';
import { LAYER_FX, LAYER_MASK } from './lighting.js';

const vert = `
varying vec2 vUv;
void main() { vUv = uv; gl_Position = vec4(position.xy, 0.0, 1.0); }
`;

const frag = `
precision highp float;
uniform sampler2D tColor;
uniform sampler2D tMask;
uniform vec2 texel;
uniform vec3 outline;
uniform float useOutline;
uniform float levels;
varying vec2 vUv;

float bayer4(vec2 p) {
  vec2 q = mod(floor(p), 4.0);
  float i = q.x + q.y * 4.0;
  // Matriz de Bayer 4×4 (valores 0..15).
  float m = 0.0;
  if (i < 0.5) m = 0.0; else if (i < 1.5) m = 8.0; else if (i < 2.5) m = 2.0; else if (i < 3.5) m = 10.0;
  else if (i < 4.5) m = 12.0; else if (i < 5.5) m = 4.0; else if (i < 6.5) m = 14.0; else if (i < 7.5) m = 6.0;
  else if (i < 8.5) m = 3.0; else if (i < 9.5) m = 11.0; else if (i < 10.5) m = 1.0; else if (i < 11.5) m = 9.0;
  else if (i < 12.5) m = 15.0; else if (i < 13.5) m = 7.0; else if (i < 14.5) m = 13.0; else m = 5.0;
  return (m + 0.5) / 16.0;
}
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

void main() {
  vec3 c = texture2D(tColor, vUv).rgb;
  vec3 cl = texture2D(tColor, vUv - vec2(texel.x, 0.0)).rgb;
  vec3 cr = texture2D(tColor, vUv + vec2(texel.x, 0.0)).rgb;
  vec3 cu = texture2D(tColor, vUv + vec2(0.0, texel.y)).rgb;
  vec3 cd = texture2D(tColor, vUv - vec2(0.0, texel.y)).rgb;
  // Trabajamos en espacio perceptual aproximado (gamma 2.2); ida y vuelta exacta.
  vec3 s = pow(c, vec3(1.0 / 2.2));
  float l = lum(s);
  float d = max(max(abs(lum(pow(cl, vec3(1.0/2.2))) - l), abs(lum(pow(cr, vec3(1.0/2.2))) - l)),
                max(abs(lum(pow(cu, vec3(1.0/2.2))) - l), abs(lum(pow(cd, vec3(1.0/2.2))) - l)));
  // Degradado suave (diferencia pequeña pero no nula con algún vecino): se tramea.
  float soft = step(0.0015, d) * (1.0 - step(0.02, d));
  if (soft > 0.5 && l > 0.001) {
    float q = floor(l * levels + bayer4(gl_FragCoord.xy)) / levels;
    s *= q / l;
  }
  vec3 col = pow(s, vec3(2.2));

  if (useOutline > 0.5) {
    float m = texture2D(tMask, vUv).r;
    float n = max(max(texture2D(tMask, vUv - vec2(texel.x, 0.0)).r, texture2D(tMask, vUv + vec2(texel.x, 0.0)).r),
                  max(texture2D(tMask, vUv + vec2(0.0, texel.y)).r, texture2D(tMask, vUv - vec2(0.0, texel.y)).r));
    if (m < 0.5 && n > 0.5) col = outline;
  }
  gl_FragColor = vec4(col, 1.0);
  #include <colorspace_fragment>
}
`;

export function createPostFx({ renderer, scene, camera, outlineColor, levels = 24 }) {
  const opts = { minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter, depthBuffer: true, type: THREE.HalfFloatType };
  const rtColor = new THREE.WebGLRenderTarget(1, 1, opts);
  const rtMask = new THREE.WebGLRenderTarget(1, 1, { ...opts, type: THREE.UnsignedByteType });

  const mat = new THREE.ShaderMaterial({
    vertexShader: vert,
    fragmentShader: frag,
    depthTest: false,
    depthWrite: false,
    uniforms: {
      tColor: { value: rtColor.texture },
      tMask: { value: rtMask.texture },
      texel: { value: new THREE.Vector2(1, 1) },
      outline: { value: new THREE.Color(outlineColor) },   // en lineal: el shader convierte a sRGB al final
      useOutline: { value: 0 },
      levels: { value: levels },
    },
  });
  const quad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), mat);
  quad.frustumCulled = false;
  const post = new THREE.Scene();
  post.add(quad);
  const postCam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);

  const black = new THREE.MeshBasicMaterial({ color: 0x000000 });
  const white = new THREE.MeshBasicMaterial({ color: 0xffffff });
  const savedClear = new THREE.Color();

  /** Grupo seleccionado (o null): sus mallas pasan a la capa 1 de la máscara. */
  let target = null;
  function setTarget(group) {
    // Los planos translúcidos (capa LAYER_FX: «Z», notas, rayos…) no cuentan.
    const mark = (on) => (o) => { if (o.layers.isEnabled(LAYER_MASK)) o.material.uniforms.on.value = on ? 1 : 0; else if (!o.layers.isEnabled(LAYER_FX)) { if (on) o.layers.enable(1); else o.layers.disable(1); } };
    if (target) target.traverse(mark(false));
    target = group;
    if (target) target.traverse(mark(true));
  }

  function setSize(w, h) {
    rtColor.setSize(w, h);
    rtMask.setSize(w, h);
    mat.uniforms.texel.value.set(1 / w, 1 / h);
  }

  function render() {
    // 1) escena con color
    renderer.setRenderTarget(rtColor);
    renderer.render(scene, camera);
    // 2) máscara: todo negro (con profundidad), el seleccionado en blanco
    const outline = !!target;
    mat.uniforms.useOutline.value = outline ? 1 : 0;
    if (outline) {
      const bg = scene.background;
      const layers = camera.layers.mask;
      scene.background = null;
      renderer.getClearColor(savedClear);
      renderer.setClearColor(0x000000, 1);
      renderer.setRenderTarget(rtMask);
      renderer.clear();
      renderer.autoClear = false;
      scene.overrideMaterial = black;
      camera.layers.set(0);
      renderer.render(scene, camera);
      scene.overrideMaterial = white;
      camera.layers.set(1);
      renderer.render(scene, camera);
      scene.overrideMaterial = null;
      camera.layers.set(LAYER_MASK);
      renderer.render(scene, camera);
      renderer.autoClear = true;
      camera.layers.mask = layers;
      scene.background = bg;
      renderer.setClearColor(savedClear, 1);
    }
    // 3) a pantalla
    renderer.setRenderTarget(null);
    renderer.render(post, postCam);
  }

  return { setSize, setTarget, render };
}
