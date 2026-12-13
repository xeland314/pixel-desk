#!/usr/bin/env node
// Exporta los sprites de la escena: sirve esta carpeta y la de pixel-desk,
// abre scene.html en Chrome sin ventana y guarda los archivos que devuelve.
//
//   node tools/export/export.mjs            escribe en app/src/main
//   PIXEL_DESK=/ruta CHROME=chromium node …  otras rutas
//
// Sin dependencias de npm: three.js, cat.js, lighting.js y los tokens salen
// de pixel-desk, que sigue siendo la única fuente del arte.
import http from 'node:http';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '../..');
const DESK = path.resolve(process.env.PIXEL_DESK || path.join(ROOT, '../this_pc/pixel-desk'), 'web');
const OUT = path.join(ROOT, 'app/src/main');
const CHROME = process.env.CHROME || 'google-chrome';
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css' };

await fs.access(path.join(DESK, 'vendor/three.module.js')).catch(() => {
  console.error(`No encuentro three.js en ${DESK}/vendor (¿falta «npm install» en pixel-desk? ¿PIXEL_DESK?)`);
  process.exit(1);
});

const inside = (base, rel) => {
  const p = path.resolve(base, rel);
  if (p !== base && !p.startsWith(base + path.sep)) throw new Error(`ruta fuera de ${base}`);
  return p;
};

function exportTheme(theme, profile) {
  return new Promise((resolve, reject) => {
    let chrome, timer;
    const finish = (err) => {
      clearTimeout(timer);
      server.close();
      server.closeAllConnections();
      const end = () => (err ? reject(err) : resolve());
      if (!chrome || chrome.exitCode !== null) end();
      else { chrome.once('exit', end); chrome.kill(); }
    };
    const server = http.createServer(async (req, res) => {
      const { pathname } = new URL(req.url, 'http://x');
      try {
        if (req.method === 'POST') {
          const chunks = [];
          for await (const c of req) chunks.push(c);
          const body = Buffer.concat(chunks);
          res.end('ok');
          if (pathname === '/done') finish();
          else if (pathname === '/fail') finish(new Error(body.toString()));
          else {
            const f = inside(OUT, pathname.replace(/^\/out\//, ''));
            await fs.mkdir(path.dirname(f), { recursive: true });
            await fs.writeFile(f, body);
            console.log(`  ${path.relative(ROOT, f)}  ${(body.length / 1024).toFixed(1)} KB`);
          }
          return;
        }
        const f = pathname.startsWith('/desk/') ? inside(DESK, pathname.slice(6)) : inside(HERE, pathname.slice(1));
        const data = await fs.readFile(f);
        res.writeHead(200, { 'Content-Type': TYPES[path.extname(f)] || 'application/octet-stream' });
        res.end(data);
      } catch (err) {
        res.writeHead(404);
        res.end(String(err));
      }
    });
    server.listen(0, '127.0.0.1', () => {
      const url = `http://127.0.0.1:${server.address().port}/scene.html?theme=${theme}`;
      chrome = spawn(CHROME, ['--headless=new', '--no-first-run', '--disable-extensions', '--use-angle=swiftshader',
        '--enable-unsafe-swiftshader', `--user-data-dir=${profile}`, url], { stdio: 'ignore' });
      chrome.once('error', finish);
      timer = setTimeout(() => finish(new Error('Chrome no respondió en 3 minutos')), 180_000);
    });
  });
}

const profile = await fs.mkdtemp(path.join(os.tmpdir(), 'pixel-desk-export-'));
try {
  for (const theme of ['dark', 'light']) {
    console.log(theme);
    await exportTheme(theme, profile);
  }
} finally {
  await fs.rm(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
}
