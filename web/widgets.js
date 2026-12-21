// Widgets de la pared: música, CPU/RAM, calendario, tablero y rack. Los dos
// primeros son los de la versión en C (mini/widgets.c). Salvo el de música, un
// clic abre su ventana (rooms.js); los datos se los da el propio cuarto (peek).
const LOAD_MS = 2000;
const HIST = 32;
const WATCH_MS = 1000;

const BITS = {
  previous: ['1000100', '1001100', '1011100', '1111100', '1011100', '1001100', '1000100'],
  next: ['1000100', '1100100', '1110100', '1111100', '1110100', '1100100', '1000100'],
  play: ['1100000', '1111000', '1111110', '1111111', '1111110', '1111000', '1100000'],
  pause: ['1100110', '1100110', '1100110', '1100110', '1100110', '1100110', '1100110'],
  note: ['0000000', '0011110', '0011110', '0010010', '0010010', '0110110', '0110110'],
};

const el = (tag, cls, text) => {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text) e.textContent = text;
  return e;
};

/** Dibujo de 1 bit con el color de texto del elemento. */
function bits(name) {
  const ns = 'http://www.w3.org/2000/svg';
  const s = document.createElementNS(ns, 'svg');
  s.setAttribute('viewBox', '0 0 7 7');
  s.setAttribute('shape-rendering', 'crispEdges');
  const p = document.createElementNS(ns, 'path');
  p.setAttribute('fill', 'currentColor');
  p.setAttribute('d', BITS[name].flatMap((row, y) => [...row].map((v, x) => (v === '1' ? `M${x} ${y}h1v1h-1z` : ''))).join(''));
  s.appendChild(p);
  return s;
}

const ROOM = { '/sys': 'monitor', '/calendar': 'calendar', '/board': 'board', '/rack': 'rack' };
const BUILD = { '/music': musicWidget, '/sys': sysWidget, '/calendar': calendarWidget, '/board': boardWidget, '/rack': rackWidget };

/** Un widget que solo resume un cuarto no sale si ese cuarto no está. */
export const wanted = (id, { rooms }) => id === '/music' || id === '/sys' || (!!BUILD[id] && rooms.has(ROOM[id]));

/** Qué hace un clic en el widget, o undefined. */
export const opener = (id, { rooms }) => (ROOM[id] && rooms.has(ROOM[id]) ? () => rooms.open(ROOM[id]) : undefined);

/** ctx: { api, rooms, rackState(), onMusic(fn), musicCmd(cmd) } */
export function buildWidget(id, ctx) {
  const root = el('div', `widget px-panel ${id.slice(1)}`);
  if (opener(id, ctx)) root.classList.add('opens');
  BUILD[id](root, ctx);
  return root;
}

/** Llama a `paint(estado)` cuando el estado cambia; se mira cada segundo. */
function watch(get, paint) {
  let last;
  const look = () => {
    const v = get(), key = JSON.stringify(v);
    if (key === last) return;
    last = key;
    paint(v);
  };
  look();
  setInterval(look, WATCH_MS);
}

const DAYS = ['DOM', 'LUN', 'MAR', 'MIE', 'JUE', 'VIE', 'SAB'];
const MONTHS = ['ENE', 'FEB', 'MAR', 'ABR', 'MAY', 'JUN', 'JUL', 'AGO', 'SEP', 'OCT', 'NOV', 'DIC'];

/** La hoja del día y lo próximo de la agenda. */
function calendarWidget(root, { rooms }) {
  const page = el('div', 'page');
  const month = el('span'), day = el('b');
  page.append(month, day);
  const info = el('div', 'info');
  const when = el('div', 'when'), title = el('div', 'text');
  info.append(when, title);
  root.append(page, info);
  watch(() => [new Date().toDateString(), rooms.peek('calendar')], ([, next]) => {
    const now = new Date();
    month.textContent = `${DAYS[now.getDay()]} ${MONTHS[now.getMonth()]}`;
    day.textContent = now.getDate();
    when.textContent = next && next.title ? `${next.day} ${next.time}` : 'CALENDARIO';
    title.textContent = next ? next.title || 'Nada en 7 días' : '';
  });
}

/** Corcho con las cuentas de cada columna y la nota que toca. */
function boardWidget(root, { rooms }) {
  const head = el('div', 'counts');
  const note = el('div', 'note');
  const text = el('div', 'text');
  note.append(text);
  root.append(head, note);
  watch(() => rooms.peek('board'), (b) => {
    if (!b) return;
    head.replaceChildren(el('span', 'name', b.space), ...[['todo', 'Por hacer'], ['doing', 'En progreso'], ['done', 'Hecho']].map(([k, label]) => {
      const n = el('b', k, String(b[k]));
      n.title = label;
      return n;
    }));
    text.textContent = b.next || 'Sin notas pendientes';
  });
}

const LEDS = 36;
/** Un LED por nodo y cuántos fallan. */
function rackWidget(root, { rackState }) {
  const top = el('div', 'row');
  const state = el('b');
  top.append(el('span', '', 'SERVIDORES'), state);
  const leds = el('div', 'leds');
  const sum = el('div', 'text');
  root.append(top, leds, sum);
  watch(rackState, (r) => {
    if (!r) return;
    const seen = r.bad + r.warn + r.ok;
    state.textContent = r.bad ? 'FALLO' : r.warn ? 'AVISO' : seen ? 'OK' : '…';
    state.className = r.bad ? 'bad' : r.warn ? 'warn' : '';
    const kinds = ['bad', 'warn', 'ok', 'wait'].flatMap((k) => Array(k === 'wait' ? Math.max(0, r.total - seen) : r[k]).fill(k));
    leds.replaceChildren(...kinds.slice(0, LEDS).map((k) => el('i', k)));
    sum.textContent = !r.total ? 'Sin nodos' : r.bad || r.warn
      ? [r.bad && `${r.bad} ${r.bad > 1 ? 'caídos' : 'caído'}`, r.warn && `${r.warn} ${r.warn > 1 ? 'avisos' : 'aviso'}`, `${r.ok} bien`].filter(Boolean).join(' · ')
      : `${r.ok} de ${r.total} bien`;
  });
}

function musicWidget(root, { onMusic, musicCmd }) {
  const cover = el('div', 'cover');
  const title = el('div', 'title');
  const artist = el('div', 'artist');
  const bar = el('div', 'buttons');
  const button = (cmd, icon, label) => {
    const b = el('button');
    b.dataset.cmd = cmd;
    b.title = label;
    b.setAttribute('aria-label', label);
    b.append(bits(icon));
    b.addEventListener('click', () => { b.blur(); musicCmd(cmd); });
    bar.append(b);
    return b;
  };
  button('previous', 'previous', 'Anterior');
  const play = button('playpause', 'play', 'Reproducir o pausar');
  button('next', 'next', 'Siguiente');
  const info = el('div', 'info');
  info.append(title, artist, bar);
  root.append(cover, info);

  // `art` es el dibujo de la carátula (ya reducido a 24×24), o null.
  onMusic((music, art) => {
    title.textContent = music ? music.title || 'Sin título' : 'Sin música';
    artist.textContent = (music && music.artist) || '';
    root.title = music ? [music.title, music.artist].filter(Boolean).join(' · ') : '';
    bar.hidden = !music;
    play.replaceChildren(bits(music && music.status === 'Playing' ? 'pause' : 'play'));
    if (art) {
      const c = el('canvas');
      c.width = c.height = 24;
      c.getContext('2d').drawImage(art, 0, 0, 24, 24);
      cover.replaceChildren(c);
    } else cover.replaceChildren(bits('note'));
  });
}

function sysWidget(root, { api }) {
  const row = (name) => {
    const r = el('div', 'row');
    const v = el('b');
    r.append(el('span', '', name), v);
    root.append(r);
    return v;
  };
  const cpu = row('CPU');
  const chart = el('canvas');
  chart.width = HIST * 4;
  chart.height = 24;
  root.append(chart);
  const ram = row('RAM');
  const meter = el('div', 'meter');
  for (let i = 0; i < 16; i++) meter.append(el('i'));
  root.append(meter);

  const g = chart.getContext('2d');
  const hist = Array(HIST).fill(0);
  let prev = null;
  function draw() {
    const css = getComputedStyle(root);
    const ok = css.getPropertyValue('--sem-ok').trim(), bad = css.getPropertyValue('--sem-bad').trim();
    g.clearRect(0, 0, chart.width, chart.height);
    hist.forEach((v, i) => {
      const h = Math.max(2, Math.round((v * chart.height) / 200) * 2);
      g.fillStyle = v >= 90 ? bad : ok;
      g.fillRect(i * 4, chart.height - h, 3, h);
    });
  }
  const gb = (n) => (n / 2 ** 30).toFixed(1).replace('.', ',');
  async function poll() {
    if (!root.isConnected) { prev = null; return; }
    try {
      const r = await api('/api/desktop/load');
      if (!r.ok) return;
      const d = await r.json();
      if (prev && d.total > prev.total) {
        const pct = Math.min(100, Math.max(0, 100 * (1 - (d.idle - prev.idle) / (d.total - prev.total))));
        hist.push(pct);
        hist.shift();
        cpu.textContent = `${Math.round(pct)} %`;
        cpu.classList.toggle('bad', pct >= 90);
        draw();
      }
      prev = d;
      const m = d.mem_total ? d.mem_used / d.mem_total : 0;
      ram.textContent = `${gb(d.mem_used)} / ${gb(d.mem_total)} GB`;
      ram.classList.toggle('bad', m >= 0.9);
      meter.classList.toggle('bad', m >= 0.9);
      [...meter.children].forEach((c, i) => c.classList.toggle('on', i < m * 16));
    } catch (err) { console.warn('cpu/ram', err); }
  }
  draw();
  setTimeout(poll, 300);
  setInterval(poll, LOAD_MS);
}
