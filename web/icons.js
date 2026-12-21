// Iconos de ~/Desktop sobre la escena (ver desktop.go). Doble clic o Enter
// abre, arrastrar mueve, Supr o el clic derecho (menu.js) tira a la papelera. Los huecos se llenan por columnas desde los bordes
// hacia dentro, para dejar libre la mesa. Los widgets (widgets.js) comparten
// la rejilla: ocupan dos huecos y empiezan por la derecha. Un clic en ellos abre
// su ventana.
import { buildWidget, opener, wanted } from './widgets.js';

const POLL_MS = 3000;
const EDGE = '#483025';

/** `active()` dice si se puede consultar ahora (no con un panel abierto). */
export function createDeskIcons({ parent, api, px, active, widgets: ctx }) {
  const root = document.createElement('div');
  root.id = 'desk-icons';
  root.style.setProperty('--icon', `${Math.max(48, 24 * px)}px`);
  parent.appendChild(root);

  let list = [];       // { id, slot, x, y, w, el }
  let cols = 1, rows = 1, cw = 1, ch = 1;
  const widgets = new Map();   // id → elemento; se conservan al recargar la lista
  let etag = '', busy = false;

  const at = (x, y) => list.find((i) => i.x >= 0 && x >= i.x && x < i.x + i.w && i.y === y);
  /** ¿Cabe `i` en (x, y) sin pisar a nadie? */
  const fits = (i, x, y) => x >= 0 && y >= 0 && x + i.w <= cols && y < rows
    && Array.from({ length: i.w }, (_, k) => at(x + k, y)).every((o) => !o || o === i);

  function place() {
    const cs = getComputedStyle(root);
    cw = parseFloat(cs.getPropertyValue('--icon')) + 40;
    ch = parseFloat(cs.getPropertyValue('--icon')) + 44;
    cols = Math.max(1, Math.floor(root.clientWidth / cw));
    rows = Math.max(1, Math.floor(root.clientHeight / ch));
    for (const i of list) { i.x = -1; i.y = -1; }
    for (const i of list) {
      const [x, y] = i.slot || [-1, -1];
      if (fits(i, x, y)) { i.x = x; i.y = y; }
    }
    // Iconos: columna 0, última, 1, penúltima… Widgets: de derecha a izquierda.
    const edges = Array.from({ length: cols }, (_, k) => (k % 2 ? cols - 1 - (k >> 1) : k >> 1));
    for (const i of [...list].sort((a, b) => b.w - a.w)) {
      const order = i.w > 1 ? edges.map((_, k) => cols - i.w - k) : edges;
      for (let k = 0; k < cols * rows && i.x < 0; k++) {
        const x = order[Math.floor(k / rows)], y = k % rows;
        if (fits(i, x, y)) { i.x = x; i.y = y; }
      }
      show(i);
    }
  }

  // La rejilla se ajusta a los dos bordes: la última columna acaba en el derecho.
  const left = (x) => Math.round(cols > 1 ? (x * (root.clientWidth - cw)) / (cols - 1) : 0);
  function show(i) {
    i.el.hidden = i.x < 0;       // no caben más
    i.el.style.left = `${left(i.x)}px`;
    i.el.style.top = `${i.y * ch}px`;
  }

  /** Dibujo a un píxel por celda, con su contorno; el tamaño lo pone el CSS. */
  function paint({ grid, rgba }) {
    const c = document.createElement('canvas');
    c.width = c.height = grid;
    const g = c.getContext('2d');
    const img = g.createImageData(grid, grid);
    const raw = atob(rgba);
    for (let k = 0; k < raw.length; k++) img.data[k] = raw.charCodeAt(k);
    g.putImageData(img, 0, 0);
    const full = (x, y) => x >= 0 && y >= 0 && x < grid && y < grid && img.data[(y * grid + x) * 4 + 3] > 0;
    if (grid <= 16) return c;            // los del tema PixelDesk ya traen su contorno
    g.fillStyle = EDGE;
    for (let y = 0; y < grid; y++) for (let x = 0; x < grid; x++) {
      if (!full(x, y) && (full(x - 1, y) || full(x + 1, y) || full(x, y - 1) || full(x, y + 1))) g.fillRect(x, y, 1, 1);
    }
    return c;
  }

  async function open(i) {
    i.el.classList.add('busy');
    setTimeout(() => i.el.classList.remove('busy'), 1000);
    try {
      const r = await api(`/api/desktop/open?id=${encodeURIComponent(i.id)}`, { method: 'POST' });
      if (!r.ok) throw new Error(await r.text());
    } catch (err) { console.error('icono', i.id, err); }
  }

  async function trash(i) {
    try {
      const r = await api(`/api/desktop/trash?id=${encodeURIComponent(i.id)}`, { method: 'POST' });
      if (!r.ok) throw new Error(await r.text());
    } catch (err) { console.error('papelera', i.id, err); }
  }

  /** Olvida los sitios de los iconos (no los de los widgets) y los recoloca. */
  function sort() {
    for (const i of list) if (i.w === 1) i.slot = null;
    place();
    save();
  }

  function save() {
    for (const i of list) if (i.x >= 0) i.slot = [i.x, i.y];
    const slots = Object.fromEntries(list.filter((i) => i.slot).map((i) => [i.id, i.slot]));
    api('/api/desktop/slots', { method: 'POST', body: JSON.stringify(slots) })
      .catch((err) => console.warn('iconos: huecos sin guardar', err));
  }

  function drag(i, ev) {
    if (ev.button !== 0 || ev.target.closest('[data-cmd]')) return;     // los botones del widget no arrastran
    const { el } = i;
    const x0 = ev.clientX, y0 = ev.clientY;
    let moved = false;
    el.setPointerCapture(ev.pointerId);
    const move = (e) => {
      const dx = e.clientX - x0, dy = e.clientY - y0;
      if (!moved && Math.hypot(dx, dy) < 8) return;
      moved = true;
      el.classList.add('drag');
      el.style.left = `${left(i.x) + dx}px`;
      el.style.top = `${i.y * ch + dy}px`;
    };
    const end = (e) => {
      el.removeEventListener('pointermove', move);
      el.removeEventListener('pointerup', end);
      el.removeEventListener('pointercancel', end);
      el.classList.remove('drag');
      if (!moved) { if (e.type === 'pointerup') i.tap?.(); return; }
      if (e.type === 'pointerup') {
        const clamp = (v, max) => Math.min(max, Math.max(0, Math.round(v)));
        const pitch = cols > 1 ? left(1) : cw;
        const x = clamp((left(i.x) + e.clientX - x0) / pitch, cols - i.w);
        const y = clamp(i.y + (e.clientY - y0) / ch, rows - 1);
        const other = at(x, y);
        if (fits(i, x, y)) { i.x = x; i.y = y; }
        else if (other && other.w === i.w && other.x === x) {      // ocupado: se cambian
          [other.x, other.y, i.x, i.y] = [i.x, i.y, x, y];
          show(other);
        }                                                          // un widget y un icono, no: vuelve
        save();
      }
      show(i);
    };
    el.addEventListener('pointermove', move);
    el.addEventListener('pointerup', end);
    el.addEventListener('pointercancel', end);
  }

  function build(data) {
    const focus = list.find((i) => i.el === document.activeElement);
    root.replaceChildren();
    const pinned = data.widgets.filter((d) => wanted(d.id, ctx)).map((d) => {
      const kept = widgets.get(d.id) || buildWidget(d.id, ctx);
      widgets.set(d.id, kept);
      const i = { id: d.id, slot: d.slot, x: -1, y: -1, w: 2, el: kept, tap: opener(d.id, ctx) };
      kept.onpointerdown = (ev) => drag(i, ev);
      root.appendChild(kept);
      return i;
    });
    list = pinned.concat(data.icons.map((d) => {
      const el = document.createElement('button');
      el.className = 'icon';
      const name = document.createElement('span');
      name.textContent = d.name;
      el.title = d.name;
      el.append(paint(d), name);
      const i = { id: d.id, slot: d.slot, x: -1, y: -1, w: 1, el };
      el.addEventListener('pointerdown', (ev) => drag(i, ev));
      el.addEventListener('dblclick', () => open(i));
      el.addEventListener('keydown', (ev) => {
        if (ev.key === 'Escape') { el.blur(); return; }
        if (ev.key === 'Delete') { ev.stopPropagation(); if (!ev.repeat) trash(i); return; }
        if (ev.key !== 'Enter' && ev.key !== ' ') return;
        ev.preventDefault();
        ev.stopPropagation();          // Enter abriría también el objeto de la escena
        if (!ev.repeat) open(i);
      });
      root.appendChild(el);
      return i;
    }));
    place();
    if (focus) list.find((i) => i.id === focus.id)?.el.focus();
  }

  async function poll() {
    if (busy || !active() || root.querySelector('.drag')) return;
    busy = true;
    try {
      const r = await api('/api/desktop', { headers: etag ? { 'If-None-Match': etag } : {} });
      if (r.status === 200) { etag = r.headers.get('ETag') || ''; build(await r.json()); }
    } catch (err) { console.warn('iconos', err); } finally { busy = false; }
  }

  // El lienzo cancela el mousedown para no robar el foco; aquí se suelta a mano.
  addEventListener('pointerdown', (ev) => {
    if (root.contains(document.activeElement) && !root.contains(ev.target)) document.activeElement.blur();
  });
  addEventListener('resize', place);
  poll();
  setInterval(poll, POLL_MS);
  return { open, trash, sort, at: (target) => list.find((i) => i.w === 1 && i.el.contains(target)) };
}
