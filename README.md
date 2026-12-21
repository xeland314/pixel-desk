<div align="center">

# 🐈 pixel-desk

**Un escritorio pixel-art 2.5D para Linux (X11).**<br>
Tu fondo de escritorio es la habitación de un gato: cada objeto abre una app o
una herramienta, tus carpetas cuelgan de la pared y los widgets se abren en un
tablero de corcho, un calendario, un monitor del sistema y un rack de servidores.

![X11](https://img.shields.io/badge/X11-LXQt%20%2B%20xfwm4-f1a449?style=flat-square&labelColor=0b0b0b)
![Go](https://img.shields.io/badge/Go-WebKitGTK-f1a449?style=flat-square&labelColor=0b0b0b&logo=go&logoColor=f9e6c6)
![three.js](https://img.shields.io/badge/three.js-0.180-f1a449?style=flat-square&labelColor=0b0b0b&logo=threedotjs&logoColor=f9e6c6)
![sin Electron](https://img.shields.io/badge/binario-11%20MB%20·%20sin%20Electron-f1a449?style=flat-square&labelColor=0b0b0b)
![MIT](https://img.shields.io/badge/licencia-MIT-f1a449?style=flat-square&labelColor=0b0b0b)

<img src="docs/img/escena-oscura.png" alt="La escena de pixel-desk en modo oscuro: una mesa con un monitor CRT, libros, un gato naranja con un portátil, un tocadiscos y un caballete" width="100%">

</div>

<img src="docs/img/ventana-tablero.png" alt="El tablero de corcho abierto en una ventana en la parte de arriba, con el gato a la vista debajo" width="100%">

---

## ✨ Qué tiene

<table>
<tr>
<td width="50%" valign="top">

### Una habitación que lanza apps
Pasa el ratón (o usa `← →`) y el objeto salta con su etiqueta. Clic o `Enter`
lo abre. El monitor CRT marca la hora, el cielo de la ventana sigue el día y
el clima real (lluvia, niebla, tormenta, nublado, nieve y rayos de sol; Open-Meteo,
sin clave, ubicación en `weather.json`) y los cajones se deslizan hacia fuera.

### Un gato de verdad (bueno, de cajas)
La mascota de la marca, en 3D con la paleta del sprite original, todo a 8 pasos
por segundo. Sentado junto a su portátil, con las patitas juntas, mueve la cola y
parpadea. Cada pocos minutos hace algo al azar: o se levanta, da su vuelta de
gato, se enrosca y duerme 8 minutos (luego se estira delante y detrás y vuelve a
sentarse), o se tumba panza arriba moviendo las patitas. De noche (22–7 h) se
duerme pronto y sigue así hasta la mañana; de tanto en tanto alza una oreja,
abre un ojo y vuelve a dormirse.

</td>
<td width="50%" valign="top">

<img src="docs/img/gato.gif" alt="Animación: el gato, sentado con las patitas juntas, mueve la cola y parpadea mientras gira el disco del tocadiscos" width="100%">

</td>
</tr>
</table>

### Claro y oscuro
`T` alterna en vivo, también con una ventana abierta. El modo claro usa la paleta de los carruseles de
cover-creator-cli: blanco, tinta azul noche y naranja `#f97316`.

<img src="docs/img/claro-oscuro.png" alt="La misma escena en modo oscuro y en modo claro, lado a lado" width="100%">

### Todo el escritorio a juego
Marcos de ventana, panel, menú, iconos y rofi salen de los mismos tokens de
color que la escena.

<img src="docs/img/sesion-oscura.png" alt="Sesión completa en oscuro: gestor de archivos y editor con marcos pixel-art sobre la escena" width="100%">

<details>
<summary><b>Ver la sesión en modo claro</b></summary>

<img src="docs/img/sesion-clara.png" alt="Sesión completa en modo claro" width="100%">

</details>

---

## 🏠 Los cuartos

El gato está siempre a la vista. Cada cuarto se abre en una ventana por encima
con un clic en su widget (el de CPU/RAM abre el monitor), o con `Tab` /
`Shift+Tab`, que las recorren. Se cierra con `Esc`, la ✕ o un clic en la escena.
En pantallas de unos 1000 px de alto o más la ventana deja ver al gato debajo.

¿Te sobra alguno? En `~/.config/pixel-desk/layout.json` eliges cuáles hay
y en qué orden los recorre `Tab` (si no existe, salen todos; ver [`config/layout.json`](config/layout.json)):

```json
{ "rooms": ["desk", "board", "calendar"] }
```

Sin su cuarto, el widget tampoco sale. Los cambios se aplican al reiniciar.

### 2 · Tablero de corcho
Kanban de tres columnas (por hacer, en progreso, hecho) y una pizarra de
**información fija**. Notas de papel con chincheta: arrastrar y soltar, doble
clic para editar, o todo con teclado (`N` nueva, `Enter` editar, `Shift+← →`
mover, `C` color, `Supr` dos veces para borrar).

Tiene **espacios** separados, como TRABAJO y PERSONAL, cada uno con su propio
tablero. `W` o `1-9` cambian de espacio y `M` lleva la nota seleccionada al
siguiente. `Shift+N` crea un espacio, `F2` o doble clic en la pestaña lo
renombra, y `Shift+Supr` dos veces lo borra si está vacío. Un `board.json`
antiguo se migra solo: sus notas pasan a TRABAJO y el original queda como
`board.v1.json`.

<img src="docs/img/cuarto-tablero.png" alt="Tablero de corcho con notas en columnas Por hacer, En progreso, Hecho e Info fija" width="100%">

### 3 · Monitor del sistema
Pared de pantallas estilo terminal: CPU por núcleo, memoria y swap, procesos
tipo htop (`S` ordena por CPU o memoria), red, discos, sistema (temperatura,
batería, carga) y paneles que consultan una **API**. Se configura en
`~/.config/pixel-desk/monitor.json` (si no existe, usa
[`config/monitor.json`](config/monitor.json)). Lee `/proc` y `/sys`
directamente, sin ejecutar comandos.

**Otras máquinas:** un panel con `"server"` muestra otro equipo leyendo su
[Netdata](https://www.netdata.cloud/), sin instalar nada más en él (por
ejemplo, a través de Tailscale). Allí la tabla de procesos muestra los
**contenedores**. Se pide como mucho cada 2 s y solo con el cuarto a la vista.

```json
"servers": { "srv": { "name": "MI SERVIDOR", "netdata": "https://servidor:19999" } },
"panels": [
  { "type": "cpu",   "title": "SRV CPU",          "server": "srv" },
  { "type": "procs", "title": "SRV CONTENEDORES", "server": "srv", "span": [2, 2] },
  { "type": "disk",  "title": "SRV DISCOS",       "server": "srv", "mounts": ["/", "/mnt/datos"] }
]
```

<img src="docs/img/cuarto-monitor.png" alt="Monitor con pantallas verdes de CPU, memoria, procesos, red, disco, sistema y API" width="100%">

### 4 · Calendario
Mes completo (semana desde el lunes, número de semana ISO), agenda del día,
próximos 7 días, fase lunar y un gato que parpadea. Eventos con hora o de día
completo, repetición diaria, semanal (con días elegidos), mensual, anual o en
fechas sueltas, cada N periodos, con fin (nunca, tras N veces o hasta una fecha)
y días sueltos que se pueden quitar (`Q`), y **suscripciones ICS** de solo
lectura (por ejemplo, el enlace privado de Google Calendar) en
`~/.config/pixel-desk/calendar.json`.

<img src="docs/img/cuarto-calendario.png" alt="Calendario de noviembre con eventos de colores y panel de agenda" width="100%">

### 5 · Rack de servidores
Cada nodo es una unidad de rack con LEDs: TCP, HTTP, días restantes del
certificado TLS, ping, DNS y contenedores Docker. Las comprobaciones HTTP
aceptan `"keyword"`, igual que los monitores de palabra clave de Uptime Kuma.
`Enter` copia el `ssh` del
nodo, `R` comprueba ahora, `F` deja solo los que fallan. La lista va en
`~/.config/pixel-desk/rack.json` (se recarga sola); el ejemplo incluido solo
comprueba tu propia máquina y example.com.
Para cambiar el orden, `Shift+↑/↓` sube o baja un nodo y `Shift+←/→` mueve el
armario; también puedes arrastrar un nodo dentro de su armario. El orden se guarda
en `~/.local/share/pixel-desk/rack-order.json` (o `$XDG_DATA_HOME`), no en `rack.json`.

<img src="docs/img/cuarto-rack.png" alt="Rack con nodos y LEDs verdes, naranjas y rojos, y panel de detalle" width="100%">

<details>
<summary><b>Ver los cuartos en modo claro</b></summary>

<img src="docs/img/cuartos-claro.png" alt="Los cuartos en modo claro" width="100%">

</details>

---

## 🎛️ Los objetos

| | Objeto | Abre |
|---|---|---|
| 📁 | Archivadores de la repisa | gestor de archivos (`pcmanfm-qt`) |
| 🖥️ | Monitor CRT con reloj | terminal (`qterminal`) |
| 📚 | Pila de libros (colores del resaltado de sintaxis) | VS Code |
| 🐈 | El gato con su portátil | lanzador (`rofi -show drun`) |
| 💿 | Tocadiscos | Spotify en su escritorio virtual (el 8). Seleccionado: `Espacio` pausa, `,` `.` cambian de pista y la etiqueta muestra qué suena |
| 🪟 | Ventana en la pared | navegador (Brave) |
| 📓 | Cuaderno | **bitácora rápida** (panel) |
| 🧰 | Cajón de arriba | **bóveda de comandos** (panel) |
| 🔑 | Cajón de abajo | apagar / cerrar sesión |

Todo se configura en `~/.config/pixel-desk/apps.json` (si no existe, [`config/apps.json`](config/apps.json)): un objeto lanza un
programa (`cmd`) o abre un panel (`panel`). La página solo envía un `id`; el
binario ejecuta únicamente lo que está en esa lista.

### Bóveda de comandos (cajón)
Escribe para filtrar tus comandos frecuentes; `Enter` copia el elegido al
portapapeles y cierra. **Nunca ejecuta nada.** Admite huecos `{{host}}` que se
rellenan antes de copiar. Los comandos viven en
`~/.local/share/pixel-desk/snippets.json` (se crea con ejemplos genéricos).

<img src="docs/img/panel-comandos.png" alt="Panel de la bóveda de comandos con una búsqueda y la lista filtrada" width="100%">

### Bitácora rápida (cuaderno)
Para las interrupciones del día: `Enter` anota con la hora puesta, `#etiqueta`
o `Alt+1-4` clasifican (incidencia, cambio, consulta, nota), `↑` corrige la
última y `Ctrl+E` exporta la semana a Markdown (y lo copia). El archivo
`bitacora.jsonl` es de solo añadir: nunca se reescribe.

<img src="docs/img/panel-bitacora.png" alt="Panel de bitácora con entradas del día etiquetadas" width="100%">

**Controles:** ratón · `← →` mover · `Enter` abrir · `1-9` directo · `Tab` ventanas · `Esc` cerrar · `T` tema · `Ctrl+Q` salir

---

## 📦 Instalar

Una línea:

```bash
curl -fsSL https://raw.githubusercontent.com/xeland314/pixel-desk/main/install.sh | bash
```

En Debian, Ubuntu y derivadas pregunta cómo instalarlo:

1. **Paquete `.deb`** de la última [Release](https://github.com/xeland314/pixel-desk/releases)
   (por defecto): comprueba su suma sha256 y lo instala con apt, que pone las
   dependencias. Pide sudo. Sirve para Debian 12+ y Ubuntu 24.04+.
2. **Compilar** en `~/.local`, sin root: necesita Go ≥ 1.24, gcc, pkg-config,
   GTK 3 (paquete de desarrollo) y WebKitGTK 4.1; si falta algo, te dice el
   comando exacto para tu distro.

En otras distros compila directamente. Desde un clon (`./install.sh`) la
opción por defecto es compilar ese código. Opciones (tras `bash -s --` si usas `curl`):

| Opción | Qué hace |
|---|---|
| `--deb` / `--source` | elige sin preguntar: paquete `.deb` o compilar |
| `--mini` | la [versión mínima en C](#-versión-mínima-en-c), para equipos antiguos; se combina con las demás |
| `--deps` | al compilar y con el tema, instala antes las dependencias (apt, dnf, pacman o zypper; pide sudo) |
| `--autostart` | lo arranca como fondo de escritorio al iniciar sesión (no pisa un autoarranque tuyo) |
| `--theme` | además, el [tema del escritorio](#-tema-del-escritorio) para LXQt; `--theme=dark` o `--theme=light` para elegir (si no, según tu LXQt) |
| `--theme-only` | solo el tema, sin instalar pixel-desk (también `=dark` o `=light`) |
| `--uninstall` | quita lo instalado, paquete o compilado, y el tema, que vuelve al que tenías (con `--mini`, solo la mínima; con `--theme-only`, solo el tema); deja tu configuración y tus datos |
| `--ref REF` | al compilar, otra rama o etiqueta; con `--deb`, otra Release (`v0.1.0`) |

El paquete deja `/usr/bin/pixel-desk` y el resto en `/usr/share/pixel-desk`.
También se puede bajar a mano de Releases (`sudo apt install ./pixel-desk_*_amd64.deb`)
o construir con `packaging/build-deb.sh --docker` (lo deja en `dist/`; compila
dentro de Debian 12 para que sirva también en sistemas más nuevos).

Al compilar, three.js se baja con npm o, sin npm, del registro con su suma
sha512 comprobada. La instalación compilada deja:

| Ruta | Qué es |
|---|---|
| `~/.local/bin/pixel-desk` | el binario (lleva `web/` y la configuración de serie dentro) |
| `~/.config/pixel-desk/*.json` | configuración de ejemplo para editar (nunca se sobrescribe; también con el `.deb`) |
| `~/.local/share/pixel-desk/scripts/` | el script del tocadiscos |
| `~/.local/share/applications/pixel-desk.desktop` | entrada en el menú |

## 🗂️ Iconos del escritorio

Lo que tengas en la carpeta del escritorio (`~/Desktop` o la que diga
`xdg-user-dirs`) sale sobre la escena, convertido a pixel-art al vuelo con el
mismo método que `theme/icons.py`. Doble clic o `Enter` abre; arrastrar mueve y
el sitio se recuerda. Un lanzador `.desktop` sin permiso de ejecución pregunta
antes de ejecutarse. Clic derecho o `Supr` lo mueve a la papelera, tras
preguntar. Para no verlos, `"icons": false` en `layout.json`.

En la misma rejilla están los **widgets**, que se arrastran igual y con un clic
abren su ventana:

| Widget | Muestra | Abre |
|---|---|---|
| `music` | carátula, título y botones del reproductor (MPRIS) | |
| `sys` | CPU y RAM | monitor |
| `calendar` | el día y lo próximo de la agenda | calendario |
| `board` | notas por columna y la que toca | tablero de corcho |
| `rack` | un LED por servidor y cuántos fallan | rack |

`"widgets": ["sys", "calendar"]` en `layout.json` elige cuáles; `[]`, ninguno.

## 🐾 Tu propio gato

Clic derecho en la pared elige entre ocho gatos o trae uno hecho en el
[creador](https://xeland314.github.io/pixel-desk/): el `.json` que guarda o la
página `.html` que genera (de esa, el primer gato). Vale igual en la versión
mínima y en [Android](android/).

<img src="docs/img/gatos.png" alt="El menú de clic derecho con los ocho gatos de serie, y Domino, negro y blanco, en la mesa" width="100%">

Un gato son seis colores (cuerpo, rayas, pecho, orejas, ojos y nariz) y, si
quieres, píxeles pintados a mano. Los de solo colores siguen en 3D; los
retocados se dibujan con los sprites de la versión mínima, que son los que se
pintan en el creador. En los dos casos les da la luz de la hora.

## 🪶 Versión mínima en C

[`mini/`](mini/) es solo la habitación con el gato, el reloj, el calendario y
los iconos: sin WebKit, OpenGL, Go ni npm. Pensada para equipos antiguos, donde
la versión completa no arranca si la gráfica no llega a WebGL2.

```bash
curl -fsSL https://raw.githubusercontent.com/xeland314/pixel-desk/main/install.sh | bash -s -- --mini
pixel-desk-mini --desktop           # como fondo; --help para el resto
```

Es un paquete aparte (`pixel-desk-mini_*.deb`), para no arrastrar WebKit, y
puede convivir con la completa. `--autostart` deja como fondo la última que
instales con esa opción. Para compilarla a mano: `make -C mini` (gcc, make,
pkg-config y las cabeceras de GTK 3).

Clic derecho en la pared: ordenar iconos, encender o apagar los widgets, gato,
tema y salir; en un icono, abrirlo o moverlo a la papelera. No tiene cuartos, paneles ni clima.

Sigue el tema claro u oscuro del sistema, también si cambia en marcha: en LXQt
mira la paleta de sus aplicaciones; en los demás, `color-scheme` y el tema GTK.
Para fijar uno, menú → Tema o `--theme dark|light|auto`.

## 📱 Android

[`android/`](android/) es la habitación como fondo animado e inicio de móvil, en
Kotlin sin dependencias. Las tres versiones comparten el arte, con la escena 3D
de `web/` como única fuente:

```
web/ (three.js) ──► android/tools/export ──► sprites ──► android/ y mini/
```

```bash
npm install && node android/tools/export/export.mjs   # vuelve a hornear los sprites
mini/bake.py                                          # y sus índices para la versión en C
```

## 🚀 Uso (desarrollo)

```bash
nvm use            # .nvmrc → node 22.23.4
npm install        # baja three.js y lo copia a web/vendor/
npm run build      # go build → ./pixel-desk (embebe web/ y config/)

npm start          # ventana normal, sirve web/ desde disco (editar y F5)
npm run desktop    # como fondo de escritorio
npm run stop       # cerrarlo
```

| Opción | Qué hace |
|---|---|
| `-desktop` | ventana `_NET_WM_WINDOW_TYPE_DESKTOP`: detrás de todo, a pantalla completa |
| `-theme light` | arranca en modo claro (por defecto `dark`) |
| `-room N` | arranca con un cuarto abierto: su número en la lista activa (1 = ninguno) o su id (`board`, `monitor`, `calendar`, `rack`) |
| `-px N` | tamaño del píxel: `3` por defecto (640×400 en 1920×1200), `6` grueso, `2` fino |
| `-software` | sin aceleración por GPU |
| `-shot f.png` | guarda una captura y sale |
| `-config ruta` | otra lista de apps (por defecto `~/.config/pixel-desk/apps.json` y, si no existe, `config/apps.json`) |

Para arrancarlo con la sesión, una entrada en `~/.config/autostart/`:

```ini
[Desktop Entry]
Type=Application
Name=pixel-desk
Exec=/ruta/a/pixel-desk/pixel-desk -desktop
Path=/ruta/a/pixel-desk
OnlyShowIn=LXQt;
```

---

## 🎨 Tema del escritorio

Para LXQt con xfwm4. Una línea, en una terminal de tu sesión:

```bash
curl -fsSL https://raw.githubusercontent.com/xeland314/pixel-desk/main/install.sh | bash -s -- --theme-only
```

Queda en `~/.local/share/pixel-desk-theme`; `--uninstall --theme-only` devuelve
el que tenías. Si falta algo (PyQt6, Pillow, Papirus…), dice cómo instalarlo o
lo hace con `--deps`.

Desde un clon, [`theme/theme.py`](theme/theme.py) genera e instala todo el
conjunto, siempre con copia de seguridad de lo que había:

```bash
python3 theme/icons.py                 # convierte los iconos (ver abajo)
python3 theme/theme.py apply           # instala y activa (guarda lo anterior en theme/backup/)
python3 theme/theme.py apply --light   # activa la variante clara
python3 theme/theme.py switch light    # alterna sin regenerar (o dark)
python3 theme/theme.py revert          # vuelve a como estaba
```

Las dos variantes se instalan a la vez (`PixelDesk` / `PixelDesk-Light`,
`pixel-desk` / `pixel-desk-light`). Con el tema aplicado, la tecla `T` de
pixel-desk cambia también el del sistema: pcmanfm-qt, el panel, rofi y los
marcos de las ventanas pasan a claro u oscuro en vivo. pixel-desk recuerda la
última elección para el siguiente arranque (salvo que se pase `-theme`).

| Pieza | Resultado |
|---|---|
| **xfwm4** `PixelDesk` | marcos de 3 px, esquinas escalonadas, botones con glifos 5×5; naranja la activa, gris las demás. Sin sombras blandas del compositor (se restauran con `revert`) |
| **LXQt** `pixel-desk` | panel negro con línea de acento, nada redondeado, paleta Qt a juego, fuente Silkscreen |
| **Menú** | el colibrí de LXQt que trae Debian, redibujado en 12×12 |
| **rofi** | marco de 3 px, selección en bloque, fuente VT323, iconos pixel-art |
| **Iconos** `PixelDesk` | carpetas dibujadas a mano + el resto convertido; en LXQt, en las apps GTK y junto al gato |

<table>
<tr>
<td><img src="docs/img/rofi-oscuro.png" alt="rofi con el tema oscuro"></td>
<td><img src="docs/img/rofi-claro.png" alt="rofi con el tema claro"></td>
</tr>
</table>

### Carpetas dibujadas a mano

Con emblema para Inicio, Escritorio, Documentos, Descargas, Música, Imágenes,
Vídeos y Red, más el monitor del botón "mostrar escritorio".

<img src="docs/img/carpetas.png" alt="Iconos de carpeta pixel-art en naranja, cada uno con su emblema">

### Iconos convertidos, sin IA

[`theme/icons.py`](theme/icons.py) pasa los iconos de Papirus a pixel-art con
un algoritmo determinista:

1. rasteriza el SVG a 8 píxeles por celda;
2. cada celda de la rejilla (16×16, o 12×12 a tamaño de panel) toma su color
   **dominante**, no el promedio, para que los bordes no se enturbien;
3. reduce la paleta del icono por corte de mediana;
4. añade un contorno de una celda con el marrón del gato.

Convierte las apps instaladas (si no están en Papirus, el icono que traen), los
tipos de archivo y los dispositivos
(~550 iconos en 7 s); `--all` convierte las ~3700 apps de Papirus.

<img src="docs/img/iconos-antes-despues.png" alt="Arriba, iconos originales de Papirus; abajo, los mismos convertidos a pixel-art" width="100%">

---

## 🧱 Cómo funciona

```
┌───────────────────────── pixel-desk (binario Go, 11 MB) ─────────────────────────┐
│                                                                                  │
│  ventana GTK3 ──► WebKitGTK ──► http://127.0.0.1:<aleatorio>/?t=<token>          │
│  (tipo DESKTOP)                    │                                             │
│                                    ▼                                             │
│                     web/desk.js · three.js                                       │
│                     cajas 3D en proyección oblicua, render a 640×400,            │
│                     escalado ×3 sin suavizado, animación a 8 fps                 │
│                                    │                                             │
│                     POST /api/launch?id=terminal  (cabecera X-Desk-Token)        │
│                                    ▼                                             │
│  lanzador ──► solo ids de config/apps.json ──► setsid qterminal                  │
└──────────────────────────────────────────────────────────────────────────────────┘
```

- **Pixel-art con volumen:** las caras frontales quedan 1:1 con la rejilla de
  píxeles y solo la profundidad se inclina. La luz es fija, así cada cara de una
  caja tiene un único tono, como en un sprite.
- **Sin Electron:** usa el WebKitGTK que ya trae el sistema; se enlaza contra la
  librería de runtime, así que no hace falta el paquete `-dev`.
- **Seguro por defecto:** el servidor escucha solo en `127.0.0.1`, la API exige
  un token nuevo en cada arranque, y la página no puede pedir comandos, solo ids.
  Las URLs de APIs, calendarios y servidores viven en el backend y nunca llegan
  a la página; todo texto ajeno se pinta como texto, nunca como HTML.
- **Cuartos y paneles como módulos:** cada cuarto es un archivo de
  `web/rooms/` y cada herramienta de un objeto, uno de `web/panels/`, con un
  contrato de pocas funciones (documentado en `web/rooms.js` y `web/panels.js`).

### Dónde se guardan las cosas

| Archivo | Qué es |
|---|---|
| `~/.local/share/pixel-desk/board.json` | notas del tablero |
| `~/.local/share/pixel-desk/calendar.json` | eventos del calendario |
| `~/.local/share/pixel-desk/snippets.json` | comandos de la bóveda (se edita a mano) |
| `~/.local/share/pixel-desk/bitacora.jsonl` | bitácora (solo añadir) y `reportes/` con los Markdown |
| `~/.local/share/pixel-desk/cat.json` | el gato elegido (lo comparten la versión web y la mínima) |
| `~/.config/pixel-desk/rack.json` | servidores del rack (lo escribes tú) |
| `~/.local/share/pixel-desk/rack-order.json` | orden de racks y nodos que pones desde el cuarto (lo escribe la app) |
| `~/.config/pixel-desk/weather.json` | coordenadas del clima de la ventana (`latitude`, `longitude`; por defecto Quito) |
| `~/.config/pixel-desk/calendar.json` | suscripciones ICS |
| `~/.config/pixel-desk/monitor.json` | pantallas del monitor y servidores remotos |
| `~/.config/pixel-desk/apps.json` | objetos del escritorio y qué abren |
| `~/.config/pixel-desk/layout.json` | qué cuartos hay y en qué orden (`rooms`), si salen los iconos (`icons`) y qué widgets (`widgets`); se lee al arrancar |
| `~/.local/share/pixel-desk/icons-web.json`, `icons-mini` | sitio de cada icono del escritorio (versión web y mínima) |

Se escriben de forma atómica, y si un archivo aparece corrupto se aparta como
`*.corrupto-<fecha>` en vez de perderse.

<details>
<summary><b>Estructura del proyecto</b></summary>

```
install.sh          instalador (curl | bash o desde el clon)
packaging/          build-deb.sh: paquetes .deb (lo publica .github/workflows/deb.yml)
main.go             servidor local + ventana GTK/WebKit + lanzador + portapapeles
board.go            API del tablero          calendar.go   API del calendario + ICS
sysinfo.go          monitor (/proc, /sys)    rack.go       comprobaciones del rack
netdata.go          monitor de otras máquinas vía Netdata
snippets.go         bóveda de comandos       bitacora.go   bitácora y exportación
desktop.go icons.c  iconos de ~/Desktop en pixel-art (icons.c lo comparte mini/)
stack.c             mantiene la ventana sobre otros fondos (lo comparte mini/)
mini/               versión mínima en C con GTK3, sin WebKit
android/            fondo animado e inicio para Android (Kotlin)
mpris.go            tocadiscos ↔ reproductor por D-Bus
config/             apps.json, monitor.json, rack.json, calendar.json, weather.json y layout.json de ejemplo
web/desk.js         la escena (habitación, objetos, selección, entrada)
web/cat.js          el gato: poses y rutinas (siesta, estiramiento, panza)
web/rooms.js        ventanas de los cuartos  web/rooms/    tablero, monitor, calendario, rack
web/icons.js        iconos del escritorio    web/widgets.js  música y CPU/RAM
web/panels.js       paneles modales          web/panels/   bóveda de comandos y bitácora
web/desk.css        HUD y etiquetas
web/assets/styles/  tokens.css (copia de social-media/shared) y light.css
web/assets/fonts/   Press Start 2P, Silkscreen, VT323 (OFL)
web/vendor/         three.js (lo genera npm install)
scripts/            spotify-desk.sh
theme/theme.py      generador e instalador del tema
theme/icons.py      conversión de iconos de Papirus a pixel-art
docs/img/           capturas de este README
```

</details>

---

## 📝 Notas

- Pensado para LXQt + xfwm4 en X11 (Debian 13). En Wayland la ventana tipo
  escritorio no funciona igual.
- Compilar requiere `libgtk-3-dev`; ejecutar, `libwebkit2gtk-4.1-0`.
- El tema no cambia el tema GTK. Las apps con interfaz propia (Brave, VS Code,
  Spotify) solo reciben el marco de ventana, y los iconos de la bandeja los
  dibuja cada app.
- Mientras está abierto tapa el escritorio de pcmanfm-qt (iconos y fondo).
- Los iconos convertidos derivan de [Papirus](https://github.com/PapirusDevelopmentTeam/papirus-icon-theme)
  (GPL-3.0) y se generan en local; no se incluyen en el repositorio.

## 📄 Licencia

[MIT](LICENSE) © 2026 Christopher Villamarín. Incluye [three.js](https://threejs.org) (MIT).

<div align="center">
<br>
<img src="docs/img/gato-detalle.png" alt="Primer plano del gato pixel-art" width="320">
<br>
<sub>hecho por <b>@xeland314</b></sub>
</div>
