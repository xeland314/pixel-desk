// Cuarto 4: calendario pixel-art (vista de mes + agenda del día).
// Eventos locales en /api/calendar (calendar.go); suscripciones ICS de solo
// lectura en /api/calendar/feeds. Las repeticiones se expanden al mostrar.

const SAVE_MS = 400;
const FEEDS_TTL = 15 * 60 * 1000;
const DOW = ['LUN', 'MAR', 'MIE', 'JUE', 'VIE', 'SAB', 'DOM'];
const DOW_FULL = ['LUNES', 'MARTES', 'MIÉRCOLES', 'JUEVES', 'VIERNES', 'SÁBADO', 'DOMINGO'];
const MONTHS = ['ENERO', 'FEBRERO', 'MARZO', 'ABRIL', 'MAYO', 'JUNIO', 'JULIO', 'AGOSTO', 'SEPTIEMBRE', 'OCTUBRE', 'NOVIEMBRE', 'DICIEMBRE'];
const COLORS = ['orange', 'cyan', 'green', 'magic', 'red', 'sage'];
const REPEATS = [['none', 'NO'], ['daily', 'DÍA'], ['weekly', 'SEMANA'], ['monthly', 'MES'], ['yearly', 'AÑO'], ['dates', 'FECHAS']];
const UNITS = { daily: ['DÍA', 'DÍAS'], weekly: ['SEMANA', 'SEMANAS'], monthly: ['MES', 'MESES'], yearly: ['AÑO', 'AÑOS'] };
const WEEK_DAYS = [1, 2, 3, 4, 5, 6, 0];   // orden de los botones LUN…DOM, como Date.getDay() (0 = domingo)
const MAX_DATES = 366;
const COUNT_SCAN = 40000;                  // días máximos que se recorren buscando la última aparición
const MAX_CHIPS = 3;

// Enlaza la hoja de estilos una sola vez.
if (!document.querySelector('link[data-calendar-css]')) {
  const link = document.createElement('link');
  link.rel = 'stylesheet';
  link.href = new URL('./calendar.css', import.meta.url).href;
  link.dataset.calendarCss = '1';
  document.head.appendChild(link);
}

// ── Fechas (siempre como 'YYYY-MM-DD' en hora local) ─────────────────────────
const pad = (n) => String(n).padStart(2, '0');
const fmt = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const parseDate = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
const addDays = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n);
const daysIn = (y, m) => new Date(y, m + 1, 0).getDate();
const dow = (d) => (d.getDay() + 6) % 7;   // 0 = lunes
const DAY_MS = 864e5;

function validDate(s) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(s)) return false;
  const d = parseDate(s);
  return fmt(d) === s;
}
const validTime = (s) => /^([01]\d|2[0-3]):[0-5]\d$/.test(s);

function isoWeek(d) {
  const t = new Date(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()));
  t.setUTCDate(t.getUTCDate() + 4 - (t.getUTCDay() || 7));
  const y0 = Date.UTC(t.getUTCFullYear(), 0, 1);
  return Math.ceil(((t - y0) / DAY_MS + 1) / 7);
}

// ¿Cae la regla de repetición (sin límites ni días saltados) en el día d?
function ruleHits(ev, ds, d) {
  if (ds === ev.date) return true;
  const s = parseDate(ev.date);
  const every = Math.max(1, ev.every || 1);
  switch (ev.repeat) {
    case 'daily':
      return Math.round((d - s) / DAY_MS) % every === 0;
    case 'weekly': {
      // las semanas (lunes a domingo) se cuentan desde la semana de la fecha
      const weeks = Math.round((addDays(d, -dow(d)) - addDays(s, -dow(s))) / (7 * DAY_MS));
      if (weeks % every !== 0) return false;
      return ev.days && ev.days.length ? ev.days.includes(d.getDay()) : d.getDay() === s.getDay();
    }
    case 'monthly': {
      const months = (d.getFullYear() - s.getFullYear()) * 12 + d.getMonth() - s.getMonth();
      return months % every === 0 && d.getDate() === Math.min(s.getDate(), daysIn(d.getFullYear(), d.getMonth()));
    }
    case 'yearly': {
      const years = d.getFullYear() - s.getFullYear();
      return years % every === 0 && d.getMonth() === s.getMonth() && d.getDate() === Math.min(s.getDate(), daysIn(d.getFullYear(), d.getMonth()));
    }
    case 'dates':
      return !!ev.dates && ev.dates.includes(ds);
    default:
      return false;
  }
}

// Fecha de la última aparición según `count` ('' = sin tope). Las saltadas
// cuentan (como EXDATE con COUNT en RFC 5545). Se cachea por evento: editar
// crea un objeto nuevo y además se comprueba la firma de los campos que cuentan.
const countEnds = new WeakMap();
function countEnd(ev) {
  if (!ev.count || !UNITS[ev.repeat]) return '';
  const sig = [ev.repeat, ev.every, ev.days, ev.date, ev.count].join('|');
  const c = countEnds.get(ev);
  if (c && c.sig === sig) return c.last;
  let last = '', n = 1, d = parseDate(ev.date);
  if (ev.count <= 1) last = ev.date;
  for (let i = 0; !last && i < COUNT_SCAN; i++) {
    d = addDays(d, 1);
    const ds = fmt(d);
    if (ruleHits(ev, ds, d) && ++n >= ev.count) last = ds;
  }
  countEnds.set(ev, { sig, last });
  return last;
}

// Estado del evento en el día ds: 'on' (ocurre), 'skipped' (le tocaba pero se
// quitó ese día) o null (no le toca).
function occurrence(ev, ds, d) {
  if (ds < ev.date) return null;
  if (ev.repeat !== 'dates') {
    if (ev.until && ds > ev.until) return null;
    const last = countEnd(ev);
    if (last && ds > last) return null;
  }
  if (!ruleHits(ev, ds, d)) return null;
  return ev.skip && ev.skip.includes(ds) ? 'skipped' : 'on';
}
const occursOn = (ev, ds, d) => occurrence(ev, ds, d) === 'on';
const repeats = (ev) => !!ev.repeat && ev.repeat !== 'none';

// Etiqueta de repetición para la agenda: 'CADA DÍA', 'LUN MIE VIE', '12 FECHAS'…
function repeatLabel(ev) {
  if (!repeats(ev)) return '';
  if (ev.repeat === 'dates') return `${1 + (ev.dates || []).filter((x) => x !== ev.date).length} FECHAS`;
  const n = ev.every > 1 ? ev.every : 1;
  const [one, many] = UNITS[ev.repeat] || ['', ''];
  const tags = [];
  const days = ev.repeat === 'weekly' && ev.days && ev.days.length ? WEEK_DAYS.filter((x) => ev.days.includes(x)).map((x) => DOW[(x + 6) % 7]) : [];
  if (n > 1) tags.push(`CADA ${n} ${many}`);
  else if (ev.repeat === 'daily') tags.push('CADA DÍA');
  else if (!days.length) tags.push(`CADA ${one}`);
  if (days.length) tags.push(days.join(' '));
  if (ev.count) tags.push(`${ev.count} ${ev.count > 1 ? 'VECES' : 'VEZ'}`);
  if (ev.until) tags.push(`HASTA ${ev.until}`);
  return tags.join(' · ');
}
const byTime = (a, b) => (a.time || '').localeCompare(b.time || '') || (a.title || '').localeCompare(b.title || '');

// ── Fase lunar (aproximación: mes sinódico desde la luna nueva del 6-ene-2000) ──
const SYNODIC = 29.530588853;
function moonPhase(d) {
  const noon = Date.UTC(d.getFullYear(), d.getMonth(), d.getDate(), 12);
  const days = (noon - Date.UTC(2000, 0, 6, 18, 14)) / DAY_MS;
  const p = ((days % SYNODIC) + SYNODIC) % SYNODIC / SYNODIC;   // 0 nueva, .5 llena
  const names = ['LUNA NUEVA', 'LUNA CRECIENTE', 'CUARTO CRECIENTE', 'GIBOSA CRECIENTE', 'LUNA LLENA', 'GIBOSA MENGUANTE', 'CUARTO MENGUANTE', 'LUNA MENGUANTE'];
  return { p, name: names[Math.floor(p * 8 + 0.5) % 8], lit: Math.round((1 - Math.cos(2 * Math.PI * p)) / 2 * 100) };
}

// ── Sprites ──────────────────────────────────────────────────────────────────
const CAT = [
  'bb........bb',
  'bsb......bsb',
  'bsobbbbbbosb',
  'boooooooooob',
  'boeooooooeob',
  'boeooooooeob',
  'bocccnnccoob',
  'boccccccccob',
  'bboooooooobb',
  '.bbbbbbbbbb.',
];
const CAT_BLINK = 4;   // filas con ojos

function cssVar(name, fb) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fb;
}

function drawCat(cv, blink) {
  const px = 6;
  const pal = {
    b: cssVar('--cat-brown', '#483025'), o: cssVar('--cat-orange', '#f1a449'), s: cssVar('--cat-sand', '#edc699'),
    c: cssVar('--cat-cream', '#f9e6c6'), n: cssVar('--cat-rust', '#c66624'), e: cssVar('--cat-charcoal', '#49433e'),
  };
  cv.width = CAT[0].length * px;
  cv.height = CAT.length * px;
  const g = cv.getContext('2d');
  g.clearRect(0, 0, cv.width, cv.height);
  CAT.forEach((row, y) => [...row].forEach((ch, x) => {
    if (ch === '.') return;
    let c = pal[ch];
    if (ch === 'e' && blink) c = y === CAT_BLINK + 1 ? pal.b : pal.o;
    g.fillStyle = c;
    g.fillRect(x * px, y * px, px, px);
  }));
}

function drawMoon(cv, p) {
  const N = 13, H = 1, M = N + 2 * H, px = 4;   // H: celdas de halo alrededor del disco
  cv.width = cv.height = M * px;
  const g = cv.getContext('2d');
  const lit = cssVar('--cat-cream', '#f9e6c6');
  const dark = cssVar('--cat-charcoal', '#49433e');
  const edge = cssVar('--cat-brown', '#483025');
  const halo = cssVar('--muted', '#8a9a7b');
  const k = Math.cos(2 * Math.PI * p);
  const r = N / 2;
  for (let y = 0; y < M; y++) {
    for (let x = 0; x < M; x++) {
      const ox = x - H + 0.5 - r, oy = y - H + 0.5 - r;   // desde el centro del disco, en celdas
      const dc = Math.hypot(ox, oy);
      if (dc > r && dc < r + 1) {                         // aro duro de una celda, sin degradado
        g.fillStyle = halo;
        g.fillRect(x * px, y * px, px, px);
        continue;
      }
      const nx = ox / r, ny = oy / r;
      const d2 = nx * nx + ny * ny;
      if (d2 > 1) continue;
      const w = Math.sqrt(1 - ny * ny);
      const on = p < 0.5 ? nx > k * w : nx < -k * w;
      g.fillStyle = d2 > 0.78 ? edge : (on ? lit : dark);
      g.fillRect(x * px, y * px, px, px);
    }
  }
}

// Aro rojo de "hoy": píxeles de 1 u (13x8), trazo algo torcido como a rotulador
const RING = [
  '...########..',
  '..#.......#..',
  '.#.........#.',
  '#...........#',
  '#...........#',
  '#...........#',
  '.#.........#.',
  '..#########..',
];
function todayRing() {
  const NS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(NS, 'svg');
  svg.setAttribute('class', 'ring');
  svg.setAttribute('viewBox', `0 0 ${RING[0].length} ${RING.length}`);
  svg.setAttribute('aria-hidden', 'true');
  const d = [];
  RING.forEach((row, y) => [...row].forEach((ch, x) => { if (ch === '#') d.push(`M${x} ${y}h1v1h-1z`); }));
  const path = document.createElementNS(NS, 'path');
  path.setAttribute('d', d.join(''));
  svg.appendChild(path);
  return svg;
}

const uid = () => `e${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
const el = (tag, cls, text) => {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text !== undefined) e.textContent = text;
  return e;
};

export default {
  id: 'calendar',
  label: 'CALENDARIO',
  hints: [['←↑↓→', 'DÍA'], ['[ ]', 'MES'], ['N', 'NUEVO'], ['ENTER', 'EDITAR'], ['Q', 'QUITAR'], ['SUPR', 'BORRAR'], ['ALT+↵', 'MARCAR']],   // además: H/Inicio = hoy, , . = elegir evento; ALT+↵ (con ALT+←↑↓→ y ALT+[ ]) elige fechas en el formulario del modo FECHAS

  mount(root, ctx) {
    root.innerHTML = `
      <div class="cal">
        <div class="cal-main">
          <div class="cal-bar">
            <button type="button" class="cal-btn" data-act="prev" title="Mes anterior">&lt;</button>
            <h2 class="cal-title"></h2>
            <button type="button" class="cal-btn" data-act="next" title="Mes siguiente">&gt;</button>
            <button type="button" class="cal-btn wide" data-act="today">HOY</button>
            <span class="cal-spacer"></span>
            <span class="cal-feeds" hidden></span>
            <span class="cal-status">CARGANDO…</span>
            <canvas class="cal-cat" title="Miau"></canvas>
          </div>
          <div class="cal-grid"></div>
        </div>
        <aside class="cal-side px-panel">
          <div class="side-head">
            <canvas class="side-moon"></canvas>
            <div class="side-date">
              <div class="side-dow"></div>
              <div class="side-day"></div>
              <div class="side-moon-name"></div>
            </div>
          </div>
          <button type="button" class="cal-btn add" data-act="new">+ NUEVO EVENTO</button>
          <div class="side-list"></div>
          <h3 class="side-sub">PRÓXIMOS</h3>
          <div class="side-next"></div>
        </aside>
      </div>`;
    const $ = (s) => root.querySelector(s);
    const gridEl = $('.cal-grid');
    const titleEl = $('.cal-title');
    const statusEl = $('.cal-status');
    const feedsEl = $('.cal-feeds');
    const catEl = $('.cal-cat');
    const moonEl = $('.side-moon');
    const listEl = $('.side-list');
    const nextEl = $('.side-next');

    const todayStr = () => fmt(new Date());
    let today = todayStr();
    let sel = today;                // día seleccionado 'YYYY-MM-DD'
    let data = { version: 1, events: [] };
    let feedEvents = [];
    let feedInfo = [];
    let feedsAt = 0;
    let loaded = false;
    let form = null;                // { ev, isNew } mientras hay formulario abierto
    let pick = 0;                   // índice del evento "activo" del día (Enter / Supr)
    let armed = null;               // id del evento pendiente de confirmar el borrado
    let armTimer = 0;

    // ── Guardado con debounce ────────────────────────────────────────────
    let saveTimer = 0;
    let chain = Promise.resolve();
    let version = 0;
    function setStatus(kind) {
      statusEl.className = `cal-status ${kind}`;
      statusEl.textContent = { ok: 'GUARDADO', saving: 'GUARDANDO…', error: 'ERROR AL GUARDAR' }[kind];
    }
    function putNow(keepalive) {
      const mine = version;
      const body = JSON.stringify(data);
      chain = chain
        .then(() => ctx.api('/api/calendar', { method: 'PUT', body, keepalive: !!keepalive && body.length < 60000, headers: { 'Content-Type': 'application/json' } }))
        .then((r) => { if (!r.ok) throw new Error(r.status); if (mine === version) setStatus('ok'); })
        .catch((e) => { console.error('calendar save', e); setStatus('error'); });
    }
    function changed() {
      if (!loaded) return;
      version++;
      setStatus('saving');
      clearTimeout(saveTimer);
      saveTimer = setTimeout(() => { saveTimer = 0; putNow(false); }, SAVE_MS);
    }
    addEventListener('pagehide', () => {
      if (saveTimer) { clearTimeout(saveTimer); saveTimer = 0; putNow(true); }
    });

    // ── Eventos del día ──────────────────────────────────────────────────
    const allEvents = () => (feedEvents.length ? data.events.concat(feedEvents) : data.events);
    function eventsOn(ds, d = parseDate(ds)) {
      return allEvents().filter((e) => occursOn(e, ds, d)).sort(byTime);
    }
    // Agenda del día: lo que ocurre más los eventos propios cuya aparición se quitó ese día
    function agendaOn(ds) {
      const d = parseDate(ds);
      return allEvents().filter((e) => { const o = occurrence(e, ds, d); return o === 'on' || (o === 'skipped' && !e.feed); }).sort(byTime);
    }
    const isSkipped = (ev, ds) => !ev.feed && !!ev.skip && ev.skip.includes(ds);
    const editable = (ds) => agendaOn(ds).filter((e) => !e.feed);
    // El formulario en modo FECHAS usa la cuadrícula para marcar días
    const datesMode = () => !!form && form.ev.repeat === 'dates';

    // ── Cuadrícula del mes ───────────────────────────────────────────────
    function chipEl(ev) {
      const c = el('div', `chip c-${COLORS.includes(ev.color) ? ev.color : 'orange'}${ev.feed ? ' ro' : ''}`);
      c.textContent = (ev.time ? `${ev.time} ` : '') + (ev.title || '(sin título)');
      c.title = ev.title || '';
      return c;
    }

    function renderGrid() {
      const s = parseDate(sel);
      const y = s.getFullYear(), m = s.getMonth();
      titleEl.textContent = `${MONTHS[m]} ${y}`;
      const first = new Date(y, m, 1);
      const start = addDays(first, -dow(first));
      const cells = [];
      const corner = el('div', 'cell head wk', 'SEM');
      cells.push(corner);
      DOW.forEach((n, i) => cells.push(el('div', `cell head${i >= 5 ? ' we' : ''}`, n)));
      // los eventos se expanden una sola vez por día visible
      const evs = allEvents();
      const marks = datesMode() ? new Set(form.ev.dates) : null;
      for (let w = 0; w < 6; w++) {
        const wd = addDays(start, w * 7);
        cells.push(el('div', 'cell wk', pad(isoWeek(addDays(wd, 3)))));
        for (let i = 0; i < 7; i++) {
          const d = addDays(wd, i);
          const ds = fmt(d);
          const cell = el('div', 'cell day');
          cell.dataset.date = ds;
          if (i >= 5) cell.classList.add('we');
          if (d.getMonth() !== m) cell.classList.add('out');
          if (ds === today) cell.classList.add('today');
          if (ds === sel) cell.classList.add('sel');
          if (marks) {
            if (ds === form.ev.date) cell.classList.add('mark0');
            else if (marks.has(ds)) cell.classList.add('mark');
          }
          const num = el('div', 'num', d.getDate());
          if (ds === today) num.appendChild(todayRing());
          const top = el('div', 'cell-top');
          top.appendChild(num);
          if (ds === today) top.appendChild(el('i', 'blink'));
          cell.appendChild(top);
          const list = evs.filter((e) => occursOn(e, ds, d)).sort(byTime);
          const chips = el('div', 'chips');
          list.slice(0, MAX_CHIPS).forEach((ev) => {
            const c = chipEl(ev);
            c.addEventListener('click', (e) => {
              e.stopPropagation();
              if (datesMode()) { toggleDate(ds); return; }
              select(ds);
              if (!ev.feed) openForm(ev);
            });
            c.addEventListener('dblclick', (e) => e.stopPropagation());
            chips.appendChild(c);
          });
          if (list.length > MAX_CHIPS) chips.appendChild(el('div', 'more', `+${list.length - MAX_CHIPS}`));
          cell.appendChild(chips);
          cell.addEventListener('click', () => (datesMode() ? toggleDate(ds) : select(ds)));
          cell.addEventListener('dblclick', () => { if (!datesMode()) { select(ds); openForm(null); } });
          cells.push(cell);
        }
      }
      gridEl.replaceChildren(...cells);
    }

    // ── Panel lateral ────────────────────────────────────────────────────
    function disarm() { armed = null; clearTimeout(armTimer); }
    function arm(id) {
      armed = id;
      clearTimeout(armTimer);
      armTimer = setTimeout(() => { armed = null; if (!form) renderList(); }, 3000);
    }

    function renderHead() {
      const d = parseDate(sel);
      $('.side-dow').textContent = DOW_FULL[dow(d)] + (sel === today ? ' · HOY' : '');
      $('.side-day').textContent = `${d.getDate()} ${MONTHS[d.getMonth()]} ${d.getFullYear()}`;
      const mp = moonPhase(d);
      $('.side-moon-name').textContent = `${mp.name} ${mp.lit}%`;
      drawMoon(moonEl, mp.p);
    }

    function agendaItem(ev, idx) {
      const gone = isSkipped(ev, sel);   // aparición quitada: se ve tachada y se puede recuperar
      const it = el('div', `ag c-${COLORS.includes(ev.color) ? ev.color : 'orange'}${ev.feed ? ' ro' : ''}${gone ? ' gone' : ''}`);
      if (!ev.feed && idx === pick) it.classList.add('pick');
      if (armed === ev.id) it.classList.add('armed');
      const time = el('div', 'ag-time', ev.time ? (ev.end ? `${ev.time}-${ev.end}` : ev.time) : 'TODO EL DÍA');
      const body = el('div', 'ag-body');
      body.appendChild(el('div', 'ag-title', ev.title || '(sin título)'));
      if (ev.note) body.appendChild(el('div', 'ag-note', ev.note));
      const tags = [];
      const rl = repeatLabel(ev);
      if (rl) tags.push(rl);
      if (gone) tags.push('DÍA QUITADO');
      else if (!ev.feed && ev.skip && ev.skip.length) tags.push(`${ev.skip.length} QUITAD${ev.skip.length > 1 ? 'OS' : 'O'}`);
      if (ev.feed) tags.push(`ICS · ${(feedInfo.find((f) => f.id === ev.feed)?.title || ev.feed).toUpperCase()}`);
      if (tags.length) body.appendChild(el('div', 'ag-tags', tags.join(' · ')));
      it.append(time, body);
      if (!ev.feed) {
        const warn = el('div', 'ag-warn', '¿BORRAR? PULSA OTRA VEZ');
        const del = el('button', 'ag-del', '✕');
        del.type = 'button';
        del.title = 'Borrar';
        del.addEventListener('click', (e) => { e.stopPropagation(); pick = idx; requestDelete(ev); });
        body.appendChild(warn);
        if (repeats(ev)) {
          const sk = el('button', 'ag-skip', gone ? 'RECUPERAR' : 'QUITAR ESTE DÍA');
          sk.type = 'button';
          sk.title = gone ? 'Volver a mostrar este día (Q)' : 'Quitar solo este día de la serie (Q)';
          sk.addEventListener('click', (e) => { e.stopPropagation(); pick = idx; toggleSkip(ev, sel); });
          body.appendChild(sk);
        }
        it.appendChild(del);
        it.addEventListener('click', () => { pick = idx; openForm(ev); });
      }
      return it;
    }

    function renderList() {
      const list = agendaOn(sel);
      const local = list.filter((e) => !e.feed);
      pick = Math.max(0, Math.min(pick, local.length - 1));
      const kids = [];
      if (form && form.isNew) kids.push(formEl());
      let li = 0;
      list.forEach((ev) => {
        if (form && !form.isNew && form.src === ev) { kids.push(formEl()); li++; return; }
        kids.push(agendaItem(ev, ev.feed ? -1 : li));
        if (!ev.feed) li++;
      });
      if (!list.length && !form) kids.push(el('div', 'side-empty', '- sin eventos -'));
      listEl.replaceChildren(...kids);
      root.querySelector('.cal-side').classList.toggle('editing', !!form);   // con formulario, PRÓXIMOS se oculta para dar altura
      if (form) queueMicrotask(() => { const t = listEl.querySelector('.f-title'); if (t && document.activeElement !== t) t.focus(); });
    }

    function renderNext() {
      const s = parseDate(sel);
      const rows = [];
      for (let i = 1; i <= 7; i++) {
        const d = addDays(s, i);
        const ds = fmt(d);
        eventsOn(ds, d).forEach((ev) => {
          const r = el('div', `nx c-${COLORS.includes(ev.color) ? ev.color : 'orange'}`);
          r.append(
            el('span', 'nx-day', `${DOW[dow(d)]} ${pad(d.getDate())}`),
            el('i', 'nx-dot'),
            el('span', 'nx-time', ev.time || '--:--'),
            el('span', 'nx-title', ev.title || '(sin título)'),
          );
          r.addEventListener('click', () => select(ds));
          rows.push(r);
        });
      }
      if (!rows.length) rows.push(el('div', 'side-empty', '- nada en 7 días -'));
      nextEl.replaceChildren(...rows);
    }

    function renderSide() { renderHead(); renderList(); renderNext(); }
    function renderAll() { renderGrid(); renderSide(); }

    // ── Formulario en línea ──────────────────────────────────────────────
    function field(label, input, cls) {
      const w = el('label', `f-field ${cls || ''}`);
      w.append(el('span', 'f-label', label), input);
      return w;
    }
    function textInput(cls, value, ph, max) {
      const i = el('input', cls);
      i.type = 'text';
      i.value = value || '';
      i.placeholder = ph || '';
      i.maxLength = max;
      i.spellcheck = false;
      i.autocomplete = 'off';
      return i;
    }

    function formEl() {
      const ev = form.ev;
      const f = el('form', 'ag-form');
      f.noValidate = true;
      const title = textInput('f-title', ev.title, 'TÍTULO', 200);
      const date = textInput('f-date', ev.date, 'AAAA-MM-DD', 10);
      const time = textInput('f-time', ev.time, 'HH:MM', 5);
      const end = textInput('f-end', ev.end, 'HH:MM', 5);
      const note = el('textarea', 'f-note');
      note.value = ev.note || '';
      note.rows = 2;
      note.placeholder = 'NOTA (OPCIONAL)';
      note.maxLength = 2000;
      note.spellcheck = false;

      const sw = el('div', 'f-swatches');
      COLORS.forEach((c) => {
        const b = el('button', `f-sw c-${c}${ev.color === c ? ' on' : ''}`);
        b.type = 'button';
        b.title = c;
        b.addEventListener('click', () => { ev.color = c; sw.querySelectorAll('.f-sw').forEach((x) => x.classList.toggle('on', x === b)); });
        sw.appendChild(b);
      });
      const rep = el('div', 'f-repeat');
      const opts = el('div', 'f-opts');
      REPEATS.forEach(([v, name]) => {
        const b = el('button', `f-rp${(ev.repeat || 'none') === v ? ' on' : ''}`, name);
        b.type = 'button';
        b.addEventListener('click', () => {
          const was = datesMode();
          ev.repeat = v;
          rep.querySelectorAll('.f-rp').forEach((x) => x.classList.toggle('on', x === b));
          buildOpts();
          if (was || datesMode()) renderGrid();
        });
        rep.appendChild(b);
      });

      // Opciones según el modo: CADA N, días de la semana, fin de la serie, fechas, quitadas
      const fs = form;   // estado de edición (texto de los campos numéricos y modo de fin)
      const numInput = (cls, key, ph, max) => {
        const i = textInput(cls, fs[key], ph, max);
        i.inputMode = 'numeric';
        i.addEventListener('input', () => { fs[key] = i.value; });
        return i;
      };
      function buildOpts() {
        const kids = [];
        const rp = ev.repeat || 'none';
        if (UNITS[rp]) {
          const row = el('div', 'f-row f-every');
          row.append(field('CADA', numInput('f-every-in', 'every', '1', 2), 'num'), el('span', 'f-unit', UNITS[rp][1]));
          kids.push(row);
        }
        if (rp === 'weekly') {
          const wd = el('div', 'f-days');
          WEEK_DAYS.forEach((n) => {
            const b = el('button', `f-dw${fs.days.has(n) ? ' on' : ''}`, DOW[(n + 6) % 7]);
            b.type = 'button';
            b.title = DOW_FULL[(n + 6) % 7];
            b.addEventListener('click', () => { if (fs.days.has(n)) fs.days.delete(n); else fs.days.add(n); b.classList.toggle('on', fs.days.has(n)); });
            wd.appendChild(b);
          });
          kids.push(el('div', 'f-label', 'DÍAS (VACÍO = EL DE LA FECHA)'), wd);
        }
        if (UNITS[rp]) {
          const endRow = el('div', 'f-repeat f-end');
          [['never', 'NUNCA'], ['count', 'N VECES'], ['until', 'HASTA']].forEach(([m, name]) => {
            const b = el('button', `f-rp${fs.end === m ? ' on' : ''}`, name);
            b.type = 'button';
            b.addEventListener('click', () => { fs.end = m; buildOpts(); });
            endRow.appendChild(b);
          });
          kids.push(el('div', 'f-label', 'FIN DE LA SERIE'), endRow);
          if (fs.end === 'count') kids.push(field('VECES (1-999, CUENTAN LAS QUITADAS)', numInput('f-count', 'count', '10', 3)));
          if (fs.end === 'until') {
            const u = textInput('f-until', fs.until, 'AAAA-MM-DD', 10);
            u.addEventListener('input', () => { fs.until = u.value; });
            kids.push(field('ÚLTIMO DÍA', u));
          }
        }
        if (rp === 'dates') {
          const info = el('div', 'f-dates');
          const n = el('span', 'f-label f-dates-n');
          const clr = el('button', 'cal-btn f-mini', 'LIMPIAR');
          clr.type = 'button';
          clr.addEventListener('click', () => { ev.dates = []; fs.refresh(); renderGrid(); });
          info.append(n, clr);
          fs.refresh = () => { n.textContent = `${1 + ev.dates.filter((x) => x !== ev.date).length} FECHAS MARCADAS`; };
          fs.refresh();
          kids.push(info, el('div', 'f-hint', 'CLIC EN EL CALENDARIO · ALT+←↑↓→ MUEVE · ALT+ENTER MARCA'));
        } else fs.refresh = null;
        if (rp !== 'none' && ev.skip && ev.skip.length) {
          const sk = el('div', 'f-skips');
          sk.appendChild(el('span', 'f-label', `${ev.skip.length} DÍAS QUITADOS`));
          ev.skip.slice(0, 6).forEach((d) => {
            const b = el('button', 'f-skip', `${d.slice(5)} ✕`);
            b.type = 'button';
            b.title = `Recuperar ${d}`;
            b.addEventListener('click', () => { ev.skip = ev.skip.filter((x) => x !== d); buildOpts(); });
            sk.appendChild(b);
          });
          if (ev.skip.length > 6) sk.appendChild(el('span', 'f-label', `+${ev.skip.length - 6}`));
          const all = el('button', 'cal-btn f-mini', 'RESTAURAR TODOS');
          all.type = 'button';
          all.addEventListener('click', () => { ev.skip = []; buildOpts(); });
          sk.appendChild(all);
          kids.push(sk);
        }
        opts.replaceChildren(...kids);
      }
      buildOpts();

      const err = el('div', 'f-err');
      const actions = el('div', 'f-actions');
      const ok = el('button', 'cal-btn ok', 'GUARDAR');
      ok.type = 'submit';
      const cancel = el('button', 'cal-btn', 'CANCELAR');
      cancel.type = 'button';
      cancel.addEventListener('click', closeForm);
      actions.append(ok, cancel);
      if (!form.isNew) {
        const del = el('button', 'cal-btn del', 'BORRAR');
        del.type = 'button';
        del.addEventListener('click', () => {
          if (armed === ev.id) { removeEvent(form.src); return; }
          arm(ev.id);
          del.textContent = '¿SEGURO?';
          del.classList.add('armed');
          setTimeout(() => { if (del.isConnected && armed !== ev.id) { del.textContent = 'BORRAR'; del.classList.remove('armed'); } }, 3100);
        });
        actions.appendChild(del);
      }

      f.append(
        title,
        el('div', 'f-row', ''),
        sw, rep, opts, note, err, actions,
      );
      const row = f.querySelector('.f-row');
      row.append(field('FECHA', date, 'wide'), field('HORA', time), field('FIN', end));
      f.insertBefore(el('div', 'f-label hdr', form.isNew ? 'NUEVO EVENTO' : 'EDITAR EVENTO'), title);

      date.addEventListener('input', () => { if (validDate(date.value.trim())) { ev.date = date.value.trim(); if (datesMode()) renderGrid(); } });
      const fail = (msg, input) => { err.textContent = msg; input?.focus(); input?.select?.(); };
      f.addEventListener('submit', (e) => {
        e.preventDefault();
        const t = title.value.trim();
        if (!t) return fail('FALTA EL TÍTULO', title);
        if (!validDate(date.value.trim())) return fail('FECHA: AAAA-MM-DD', date);
        const tm = time.value.trim(), en = end.value.trim();
        if (tm && !validTime(tm)) return fail('HORA: HH:MM (24 H)', time);
        if (en && !tm) return fail('EL FIN NECESITA HORA DE INICIO', time);
        if (en && !validTime(en)) return fail('FIN: HH:MM (24 H)', end);
        const rp = ev.repeat || 'none';
        if (UNITS[rp]) {
          const n = fs.every.trim() === '' ? 1 : Number(fs.every);
          if (!Number.isInteger(n) || n < 1 || n > 99) return fail('CADA: DE 1 A 99', f.querySelector('.f-every-in'));
          ev.every = n;
          delete ev.count; delete ev.until;
          if (fs.end === 'count') {
            const c = Number(fs.count);
            if (fs.count.trim() === '' || !Number.isInteger(c) || c < 1 || c > 999) return fail('VECES: DE 1 A 999', f.querySelector('.f-count'));
            ev.count = c;
          } else if (fs.end === 'until') {
            const u = fs.until.trim();
            if (!validDate(u)) return fail('ÚLTIMO DÍA: AAAA-MM-DD', f.querySelector('.f-until'));
            if (u < date.value.trim()) return fail('EL ÚLTIMO DÍA ES ANTERIOR A LA FECHA', f.querySelector('.f-until'));
            ev.until = u;
          }
        }
        if (rp === 'weekly') ev.days = WEEK_DAYS.filter((n) => fs.days.has(n));
        ev.title = t;
        ev.date = date.value.trim();
        ev.time = tm;
        ev.end = en;
        ev.note = note.value.trim();
        commitForm();
      });
      f.addEventListener('keydown', (e) => {
        if (e.altKey && datesMode() && datesKey(e)) { e.preventDefault(); e.stopPropagation(); return; }
        if (e.key === 'Enter' && e.target === note && e.shiftKey) return;     // salto de línea en la nota
        if (e.key === 'Enter' && e.target.tagName !== 'BUTTON') { e.preventDefault(); f.requestSubmit(); }
      });
      f.addEventListener('mousedown', (e) => { if (e.target.tagName === 'BUTTON') e.preventDefault(); });
      return f;
    }

    function openForm(src) {
      if (!loaded) return;
      disarm();
      if (src) {
        // copia propia de los arrays: lo editado no toca el evento hasta GUARDAR
        form = { ev: { repeat: 'none', ...src, skip: [...(src.skip || [])], dates: [...(src.dates || [])] }, isNew: false, src };
        pick = Math.max(0, editable(sel).indexOf(src));
      } else {
        form = { ev: { id: uid(), date: sel, time: '', end: '', title: '', note: '', color: COLORS[Math.floor(Math.random() * COLORS.length)], repeat: 'none', skip: [], dates: [] }, isNew: true, src: null };
      }
      const e0 = form.ev;
      Object.assign(form, {
        every: String(e0.every || 1), count: e0.count ? String(e0.count) : '', until: e0.until || '',
        end: e0.count ? 'count' : e0.until ? 'until' : 'never',
        days: new Set(e0.days || []), refresh: null,
      });
      renderList();
      if (datesMode()) renderGrid();
    }
    function closeForm() {
      if (!form) return;
      const was = datesMode();
      form = null;
      if (document.activeElement && document.activeElement.blur && root.contains(document.activeElement)) document.activeElement.blur();
      renderList();
      if (was) renderGrid();
    }
    function commitForm() {
      const { ev, isNew, src } = form;
      const clean = { ...ev };
      // solo se guardan los campos que aplican al modo elegido
      const rp = clean.repeat || 'none';
      if (rp === 'none') { for (const k of ['repeat', 'every', 'until', 'count', 'days', 'dates', 'skip']) delete clean[k]; }
      else if (rp === 'dates') {
        for (const k of ['every', 'until', 'count', 'days']) delete clean[k];
        clean.dates = [...new Set(clean.dates)].filter((x) => validDate(x) && x !== clean.date).sort().slice(0, MAX_DATES);
      } else {
        delete clean.dates;
        if (!(clean.every > 1)) delete clean.every;
        if (rp !== 'weekly' || !clean.days || !clean.days.length || (clean.days.length === 1 && clean.days[0] === parseDate(clean.date).getDay())) delete clean.days;
      }
      if (!clean.skip || !clean.skip.length) delete clean.skip;
      if (!clean.dates || !clean.dates.length) delete clean.dates;
      if (!clean.time) { clean.time = ''; clean.end = ''; }
      if (isNew) data.events.push(clean);
      else data.events[data.events.indexOf(src)] = clean;
      form = null;
      sel = clean.date;
      pick = Math.max(0, editable(sel).indexOf(clean));
      if (document.activeElement && root.contains(document.activeElement)) document.activeElement.blur();
      renderAll();
      changed();
    }
    function removeEvent(ev) {
      const i = data.events.indexOf(ev);
      if (i < 0) return;
      data.events.splice(i, 1);
      disarm();
      form = null;
      if (document.activeElement && root.contains(document.activeElement)) document.activeElement.blur();
      renderAll();
      changed();
    }
    function requestDelete(ev) {
      if (!ev || ev.feed) return;
      if (armed === ev.id) { removeEvent(ev); return; }
      arm(ev.id);
      renderList();
    }

    // ── Quitar / recuperar apariciones sueltas ───────────────────────────
    function toggleSkip(ev, ds) {
      if (!ev || ev.feed || !repeats(ev)) return;
      const list = ev.skip || [];
      ev.skip = list.includes(ds) ? list.filter((x) => x !== ds) : [...list, ds].sort();
      if (!ev.skip.length) delete ev.skip;
      renderAll();
      changed();
    }

    // ── Modo FECHAS del formulario: la cuadrícula marca/desmarca días ────
    function toggleDate(ds) {
      const ev = form.ev;
      sel = ds;
      if (ds !== ev.date) {   // la fecha del evento siempre ocurre: no se conmuta
        if (ev.dates.includes(ds)) ev.dates = ev.dates.filter((x) => x !== ds);
        else if (ev.dates.length < MAX_DATES) ev.dates = [...ev.dates, ds].sort();
      }
      if (form.refresh) form.refresh();
      renderGrid();
      renderHead();
    }
    // Mueve el día elegido sin cerrar el formulario
    function pickDay(ds) {
      sel = ds;
      renderGrid();
      renderHead();
      renderNext();
    }
    // Teclas del modo FECHAS (con ALT, para que funcionen también con el foco en un campo)
    function datesKey(ev) {
      const d = parseDate(sel);
      const m = (n) => { const t = d.getFullYear() * 12 + d.getMonth() + n, y = Math.floor(t / 12), mo = t - y * 12; return fmt(new Date(y, mo, Math.min(d.getDate(), daysIn(y, mo)))); };
      switch (ev.key) {
        case 'ArrowLeft': pickDay(fmt(addDays(d, -1))); return true;
        case 'ArrowRight': pickDay(fmt(addDays(d, 1))); return true;
        case 'ArrowUp': pickDay(fmt(addDays(d, -7))); return true;
        case 'ArrowDown': pickDay(fmt(addDays(d, 7))); return true;
        case 'PageUp': case '[': pickDay(m(-1)); return true;
        case 'PageDown': case ']': pickDay(m(1)); return true;
        case 'Enter': case ' ': toggleDate(sel); return true;
        default: return false;
      }
    }

    // ── Selección y navegación ───────────────────────────────────────────
    function select(ds) {
      if (ds === sel) return;
      disarm(); pick = 0; form = null;
      const monthChanged = ds.slice(0, 7) !== sel.slice(0, 7);
      const prev = sel;
      sel = ds;
      if (monthChanged) { renderAll(); return; }
      if (prev !== ds) {
        gridEl.querySelectorAll('.day.sel').forEach((c) => c.classList.remove('sel'));
        const c = gridEl.querySelector(`.day[data-date="${ds}"]`);
        if (c) c.classList.add('sel');
      }
      renderSide();
    }
    function shiftMonth(n) {
      const s = parseDate(sel);
      const total = s.getFullYear() * 12 + s.getMonth() + n;
      const y = Math.floor(total / 12), m = total - y * 12;
      go(fmt(new Date(y, m, Math.min(s.getDate(), daysIn(y, m)))));
    }
    const go = (ds) => (datesMode() ? pickDay(ds) : select(ds));

    // ── Carga ────────────────────────────────────────────────────────────
    ctx.api('/api/calendar')
      .then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); })
      .then((d) => {
        data = { version: 1, events: Array.isArray(d.events) ? d.events : [] };
        loaded = true;
        setStatus('ok');
        renderAll();
      })
      .catch((e) => { console.error('calendar load', e); setStatus('error'); });

    function loadFeeds() {
      feedsAt = Date.now();
      ctx.api('/api/calendar/feeds')
        .then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); })
        .then((d) => {
          feedEvents = Array.isArray(d.events) ? d.events : [];
          feedInfo = Array.isArray(d.feeds) ? d.feeds : [];
          const bad = feedInfo.filter((f) => !f.ok).length;
          feedsEl.hidden = !feedInfo.length;
          feedsEl.className = `cal-feeds${bad ? ' bad' : ''}`;
          feedsEl.textContent = bad ? `ICS: ${bad} CON ERROR` : `ICS: ${feedInfo.length} CAL`;
          if (!form) renderAll(); else renderGrid();
        })
        .catch((e) => console.error('calendar feeds', e));
    }
    loadFeeds();

    // Acciones de los botones
    root.addEventListener('click', (ev) => {
      const b = ev.target.closest('[data-act]');
      if (!b) return;
      switch (b.dataset.act) {
        case 'prev': shiftMonth(-1); break;
        case 'next': shiftMonth(1); break;
        case 'today': today = todayStr(); go(today); break;
        case 'new': openForm(null); break;
        default:
      }
    });
    root.addEventListener('mousedown', (ev) => { if (ev.target.closest('button')) ev.preventDefault(); });

    // ── Animación y fecha ────────────────────────────────────────────────
    let blink = false;
    drawCat(catEl, false);
    function step(n) {
      const b = n % 40 > 37;                      // parpadeo corto cada 5 s
      if (b !== blink) { blink = b; drawCat(catEl, b); }
      if (n % 240 === 0) {                         // cambio de día a medianoche
        const t = todayStr();
        if (t !== today) { today = t; renderAll(); }
      }
    }

    // ── Teclado ──────────────────────────────────────────────────────────
    function key(ev) {
      if (form) {
        if (ev.key === 'Escape') { closeForm(); return true; }
        return false;
      }
      if (ev.ctrlKey || ev.altKey || ev.metaKey || !loaded) return false;
      const k = ev.key;
      const lower = k.length === 1 ? k.toLowerCase() : k;
      if (lower !== 'Delete' && armed) { disarm(); renderList(); }
      const d = parseDate(sel);
      const local = editable(sel);
      switch (lower) {
        case 'ArrowLeft': select(fmt(addDays(d, -1))); break;
        case 'ArrowRight': select(fmt(addDays(d, 1))); break;
        case 'ArrowUp': select(fmt(addDays(d, -7))); break;
        case 'ArrowDown': select(fmt(addDays(d, 7))); break;
        case 'PageUp': case '[': shiftMonth(-1); break;
        case 'PageDown': case ']': shiftMonth(1); break;
        case 'Home': case 'h': today = todayStr(); select(today); break;
        case 'n': openForm(null); break;
        case 'Enter': case 'e': openForm(local[pick] || null); break;
        case ',': case '.':
          if (local.length) { pick = (pick + (lower === '.' ? 1 : -1) + local.length) % local.length; renderList(); }
          break;
        case 'Delete': if (local[pick]) requestDelete(local[pick]); break;
        case 'q': if (local[pick] && repeats(local[pick])) toggleSkip(local[pick], sel); break;
        default: return false;
      }
      ev.preventDefault();
      return true;
    }

    return {
      enter() {
        today = todayStr();
        if (Date.now() - feedsAt > FEEDS_TTL) loadFeeds();
        if (loaded) renderAll();
      },
      leave() { if (form) closeForm(); disarm(); },
      key,
      step,
      /** Lo próximo en 7 días; hoy no cuenta lo que ya pasó. */
      peek() {
        if (!loaded) return null;
        const now = new Date();
        const hm = `${pad(now.getHours())}:${pad(now.getMinutes())}`;
        for (let i = 0; i < 7; i++) {
          const d = addDays(now, i);
          const ev = eventsOn(fmt(d), d).find((e) => i || !e.time || e.time >= hm);
          if (ev) return { day: ['HOY', 'MAÑANA'][i] || DOW[dow(d)], time: ev.time || '', title: ev.title || '(sin título)' };
        }
        return { title: '' };
      },
    };
  },
};
