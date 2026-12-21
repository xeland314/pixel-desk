// Menú de clic derecho: sobre un icono, abrirlo o tirarlo; en la pared, ordenar,
// cambiar de gato y de tema.
const el = (tag, cls, text) => {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text) e.textContent = text;
  return e;
};

/** ctx: { api, icons, cat: {cat, cats, sprite}, theme, setTheme(), reload(), active() } */
export function createMenu({ api, icons, cat, theme, setTheme, reload, active }) {
  const root = el('div', 'desk-menu px-panel accent');
  root.hidden = true;
  root.setAttribute('role', 'menu');
  document.body.append(root);

  const post = (path) => api(path, { method: 'POST' });
  const close = () => { root.hidden = true; };
  const item = (text, run, cls = '') => {
    const b = el('button', cls, text);
    b.type = 'button';
    b.setAttribute('role', 'menuitem');
    b.addEventListener('click', () => { close(); Promise.resolve(run()).catch((err) => console.error('menú', text, err)); });
    return b;
  };

  // Tras elegir, la escena se rehace con el gato nuevo.
  const adopt = async (path) => {
    const r = await post(path);
    if (r.status === 204) reload();
    else if (!r.ok) { root.replaceChildren(el('p', 'bad', (await r.text()).trim())); root.hidden = false; }
  };
  /** La cara del gato con su paleta: orejas, rayas, ojos, nariz y hocico. */
  function face(p) {
    const c = el('canvas');
    c.width = 12; c.height = 10;
    const g = c.getContext('2d');
    const px = (i, x, y, w, h) => { g.fillStyle = p[i]; g.fillRect(x, y, w, h); };
    px(0, 0, 2, 12, 8); px(0, 0, 0, 3, 2); px(0, 9, 0, 3, 2);
    px(3, 1, 1, 1, 1); px(3, 10, 1, 1, 1);
    px(1, 3, 2, 1, 2); px(1, 5, 2, 2, 2); px(1, 8, 2, 1, 2);
    px(4, 2, 5, 2, 2); px(4, 8, 5, 2, 2);
    px(2, 4, 7, 4, 3); px(5, 5, 7, 2, 1);
    return c;
  }
  function cats() {
    const box = el('div', 'cats');
    const now = cat.cat;
    const same = (c) => !cat.sprite && c.palette.join() === now.palette.join();
    const list = cat.cats.some(same) ? cat.cats : [{ ...now, mine: true }, ...cat.cats];
    for (const c of list) {
      const b = item('', () => (c.mine ? null : adopt(`/api/cat?id=${encodeURIComponent(c.id)}`)), c.mine || same(c) ? 'on' : '');
      b.append(face(c.palette), el('span', '', c.name || 'Mi gato'));
      box.append(b);
    }
    return box;
  }

  function open(ev, icon) {
    const list = icon
      ? [
        item('Abrir', () => icons.open(icon)),
        item('Mover a la papelera…', () => icons.trash(icon)),
      ]
      : [
        item('Ordenar iconos', icons.sort),
        item('Abrir la carpeta del escritorio', () => post('/api/desktop/folder')),
        el('hr'),
        el('h3', '', 'GATO'),
        cats(),
        item('Traer uno del creador…', () => adopt('/api/cat/pick')),
        item('Diseñar uno en la web', () => post('/api/cat/web')),
        el('hr'),
        item(theme === 'light' ? 'Tema oscuro' : 'Tema claro', setTheme),
        item('Salir de pixel-desk', () => post('/api/quit')),
      ];
    root.replaceChildren(...list);
    root.hidden = false;
    root.style.left = `${Math.max(6, Math.min(ev.clientX, innerWidth - root.offsetWidth - 6))}px`;
    root.style.top = `${Math.max(6, Math.min(ev.clientY, innerHeight - root.offsetHeight - 6))}px`;
  }

  addEventListener('contextmenu', (ev) => {
    ev.preventDefault();
    if (root.contains(ev.target)) return;
    close();
    if (active() && !ev.target.closest('.room-win, .modal-backdrop')) open(ev, icons.at(ev.target));
  });
  // En captura: el clic que cierra el menú no debe tocar la escena.
  addEventListener('pointerdown', (ev) => {
    if (root.hidden || root.contains(ev.target)) return;
    close();
    if (ev.button === 0) { ev.stopPropagation(); ev.preventDefault(); }
  }, true);
  addEventListener('keydown', (ev) => {
    if (root.hidden) return;
    ev.stopPropagation();
    ev.preventDefault();
    if (ev.key === 'Escape') { close(); return; }
    const all = [...root.querySelectorAll('button')];
    const i = all.indexOf(document.activeElement);
    if (ev.key === 'ArrowDown') all[(i + 1) % all.length].focus();
    else if (ev.key === 'ArrowUp') all[(i <= 0 ? all.length : i) - 1].focus();
    else if ((ev.key === 'Enter' || ev.key === ' ') && i >= 0) all[i].click();
  }, true);
  addEventListener('blur', close);
}
