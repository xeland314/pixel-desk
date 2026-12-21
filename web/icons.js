// Iconos de ~/Desktop sobre la escena (ver desktop.go). Doble clic o Enter
// abre, arrastrar mueve. Los huecos se llenan por columnas desde los bordes
// hacia dentro, para dejar libre la mesa.
const POLL_MS = 3000;
const EDGE = '#483025';

/** `active()` dice si el cuarto 1 está a la vista; solo entonces se consulta. */
export function createDeskIcons({ parent, api, px, active }) {
  const root = document.createElement('div');
  root.id = 'desk-icons';
  root.style.setProperty('--icon', `${Math.max(48, 24 * px)}px`);
  parent.appendChild(root);

  let list = [];       // { id, name, slot, x, y, el }
  let cols = 1, rows = 1, cw = 1, ch = 1;
  let etag = '', busy = false;

  const at = (x, y) => list.find((i) => i.x === x && i.y === y);

  function place() {
    const cs = getComputedStyle(root);
    cw = parseFloat(cs.getPropertyValue('--icon')) + 40;
    ch = parseFloat(cs.getPropertyValue('--icon')) + 44;
    cols = Math.max(1, Math.floor(root.clientWidth / cw));
    rows = Math.max(1, Math.floor(root.clientHeight / ch));
    for (const i of list) { i.x = -1; i.y = -1; }
    for (const i of list) {
      const [x, y] = i.slot || [-1, -1];
      if (x >= 0 && x < cols && y >= 0 && y < rows && !at(x, y)) { i.x = x; i.y = y; }
    }
    // 0, última, 1, penúltima…
    const order = Array.from({ length: cols }, (_, k) => (k % 2 ? cols - 1 - (k >> 1) : k >> 1));
    const free = order.flatMap((x) => Array.from({ length: rows }, (_, y) => [x, y])).filter(([x, y]) => !at(x, y));
    for (const i of list) {
      if (i.x < 0 && free.length) [i.x, i.y] = free.shift();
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

  function save() {
    for (const i of list) if (i.x >= 0) i.slot = [i.x, i.y];
    const slots = Object.fromEntries(list.filter((i) => i.slot).map((i) => [i.id, i.slot]));
    api('/api/desktop/slots', { method: 'POST', body: JSON.stringify(slots) })
      .catch((err) => console.warn('iconos: huecos sin guardar', err));
  }

  function drag(i, ev) {
    if (ev.button !== 0) return;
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
      if (!moved) return;
      if (e.type === 'pointerup') {
        const clamp = (v, max) => Math.min(max, Math.max(0, Math.round(v)));
        const pitch = cols > 1 ? left(1) : cw;
        const x = clamp((left(i.x) + e.clientX - x0) / pitch, cols - 1);
        const y = clamp(i.y + (e.clientY - y0) / ch, rows - 1);
        const other = at(x, y);
        if (other && other !== i) { other.x = i.x; other.y = i.y; show(other); }   // ocupado: se cambian
        i.x = x; i.y = y;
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
    list = data.map((d) => {
      const el = document.createElement('button');
      const name = document.createElement('span');
      name.textContent = d.name;
      el.title = d.name;
      el.append(paint(d), name);
      const i = { id: d.id, slot: d.slot, x: -1, y: -1, el };
      el.addEventListener('pointerdown', (ev) => drag(i, ev));
      el.addEventListener('dblclick', () => open(i));
      el.addEventListener('keydown', (ev) => {
        if (ev.key === 'Escape') { el.blur(); return; }
        if (ev.key !== 'Enter' && ev.key !== ' ') return;
        ev.preventDefault();
        ev.stopPropagation();          // Enter abriría también el objeto de la escena
        if (!ev.repeat) open(i);
      });
      root.appendChild(el);
      return i;
    });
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
}
