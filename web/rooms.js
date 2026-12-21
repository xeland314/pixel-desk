// Ventanas de pixel-desk.
//
// El escritorio (la escena con el gato, desk.js) está siempre a la vista. Los
// demás cuartos son módulos en web/rooms/<id>.js que se abren en una ventana
// por encima, desde su widget o con Tab, y dejan ver al gato debajo. Contrato:
//
//   export default {
//     id: 'board',                      // nombre corto, sin espacios
//     label: 'TABLERO',                 // título de la ventana
//     hints: [['N', 'NUEVA'], ...],     // atajos que se muestran en el pie
//     mount(root, ctx) {                // se llama una vez, al arrancar
//       // root: <div class="room-body"> vacío, dentro de la ventana
//       return {
//         enter() {},                   // la ventana se abre
//         leave() {},                   // la ventana se cierra
//         key(ev) { return false },     // true = tecla consumida
//         step(n, now) {},              // cada paso de animación (8 por s)
//         peek() {},                    // resumen para su widget (widgets.js)
//       };                              // (todas opcionales)
//     },
//   };
//
//   ctx = {
//     C,            // colores resueltos de los tokens (C.accent, C.panel, C.ok…)
//     theme,        // 'dark' | 'light'
//     api(path, init) → Promise<Response>   // fetch con el token puesto
//     isActive()    // true si su ventana está abierta
//   }
//
// Estilos: usar var(--panel), var(--ink), var(--accent)… (cambian solos con
// el tema) y las clases .px-panel / .px-title de desk.css.

const editing = (el) => el && (el.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(el.tagName));

const NOOP = { enter() {}, leave() {}, key: () => false, step() {}, peek: () => null };

export function createRooms({ modules, ctxBase, onChange }) {
  let index = 0;                       // 0 = ninguna abierta; n = modules[n - 1]
  const rooms = modules.map((mod, i) => {
    const win = document.createElement('section');
    win.className = 'room-win px-panel accent';
    win.id = `room-${mod.id}`;
    win.hidden = true;
    const bar = document.createElement('div');
    bar.className = 'modal-bar';
    const title = document.createElement('span');
    title.className = 'px-title';
    title.textContent = mod.label;
    const closeBtn = document.createElement('button');
    closeBtn.type = 'button';
    closeBtn.className = 'modal-close';
    closeBtn.textContent = '✕';
    closeBtn.title = 'Cerrar';
    closeBtn.tabIndex = -1;            // Tab es nuestro: el foco no debe saltar a los botones
    closeBtn.addEventListener('click', () => go(0));
    bar.append(title, closeBtn);
    const body = document.createElement('div');
    body.className = 'room-body';
    const foot = document.createElement('div');
    foot.className = 'modal-foot';
    foot.append(...[...mod.hints, ['TAB', 'SIGUIENTE'], ['T', 'TEMA'], ['ESC', 'CERRAR']].map(([k, text]) => {
      const span = document.createElement('span');
      const b = document.createElement('b');
      b.textContent = k;
      span.append(b, ` ${text}`);
      return span;
    }));
    win.append(bar, body, foot);
    document.body.append(win);
    const ctx = { ...ctxBase, isActive: () => index === i + 1 };
    let api;
    try {
      api = { ...NOOP, ...(mod.mount(body, ctx) || {}) };
    } catch (err) {
      console.error('cuarto', mod.id, err);
      body.textContent = `error al cargar ${mod.id}`;
      api = NOOP;
    }
    return { id: mod.id, win, api };
  });

  function go(next) {
    next = (next + rooms.length + 1) % (rooms.length + 1);
    if (next === index) return;
    const from = rooms[index - 1], to = rooms[next - 1];
    if (from) {
      from.api.leave();
      if (from.win.contains(document.activeElement)) document.activeElement.blur();
      from.win.hidden = true;
    }
    index = next;
    if (to) {
      to.win.hidden = false;
      to.api.enter();
    }
    onChange(index);
  }

  return {
    get index() { return index; },
    onDesk: () => index === 0,
    has: (id) => rooms.some((r) => r.id === id),
    open: (id) => go(rooms.findIndex((r) => r.id === id) + 1),
    close: () => go(0),
    peek: (id) => rooms.find((r) => r.id === id)?.api.peek(),
    /** true = la tecla ya se procesó y desk.js no debe tocarla. */
    handleKey(ev) {
      const room = rooms[index - 1];
      if (editing(ev.target)) {
        if (ev.key === 'Escape' && room) room.api.key(ev);   // el cuarto decide cómo cancelar
        return true;
      }
      // WebKitGTK puede reportar Shift+Tab como ISO_Left_Tab: se mira también ev.code.
      if ((ev.key === 'Tab' || ev.code === 'Tab' || ev.key === 'ISO_Left_Tab') && !ev.ctrlKey && !ev.altKey) {
        ev.preventDefault();
        go(index + (ev.shiftKey ? -1 : 1));
        return true;
      }
      if (!room) return false;
      if (room.api.key(ev)) return true;
      if (ev.key === 'Escape') { go(0); return true; }
      return false;
    },
    /** Clic en la escena: cierra la ventana, salvo que haya un texto a medias. */
    clickOutside() { if (index && !editing(document.activeElement)) go(0); },
    step(n, now) { for (const r of rooms) r.api.step(n, now); },
  };
}
