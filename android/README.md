# pixel-desk-android

La habitación de [pixel-desk](https://github.com/xeland314/pixel-desk) en
Android: un fondo animado con la mesa, el gato y un CRT que da la hora, y una
pantalla de inicio a juego. Se pueden usar juntos o por separado.

![El inicio de día, un cuarto con widgets en la pared, una carpeta abierta como un cajón, y el tema claro al anochecer](docs/captura.png)

## El fondo

- **Sigue la hora.** Día, atardecer y noche, con el flexo encendido y el cielo
  de la ventana a juego.
- **Sigue el tema del sistema**, claro u oscuro, y Material You toma de la
  escena sus colores.
- **El gato** hace las mismas rutinas que en el escritorio: mueve la cola,
  parpadea, duerme la siesta, se pone panza arriba y de noche duerme.
- **El tocadiscos** gira y suelta notas mientras suena música, y el gato
  cabecea al compás.
- **El calendario de la pared** da la fecha y, si le das permiso, el próximo
  evento. Con el móvil bloqueado solo se ve la fecha.
- **Ligero.** Kotlin sin dependencias. El único permiso es el del calendario,
  que es opcional. Compone a baja resolución
  (180×400 en un móvil de 1080×2400), va a 8 pasos por segundo, no redibuja si
  nada cambia y se para del todo cuando no se ve. Con el ahorro de energía el
  gato se queda quieto y solo avanza el reloj.
- **Sin fondos animados**, como en muchos Android Go (el ZTE Blade A3 Lite, por
  ejemplo), la habitación se dibuja dentro del propio inicio, detrás de los
  iconos, con todo lo anterior. Se para al abrir otra app o cuando un cajón la
  tapa. La pantalla de bloqueo se queda con el fondo del sistema.
- **Si el sistema quita el fondo.** Algunos móviles (ZTE) cierran la app para
  liberar memoria y Android vuelve entonces a la foto de antes. Con la app como
  inicio, la habitación se dibuja ahí mismo; se apaga en los ajustes.

## El inicio

- **Iconos en pixel-art.** Los de cualquier app se convierten en el propio
  móvil, con el método de `theme/icons.py`. Un píxel de icono mide lo mismo que
  uno del fondo.
- **Cuadrícula y dock.** Mantén pulsado un icono para moverlo. Arriba aparecen
  **Quitar** e **Info** (desde ahí se desinstala).
- **Carpetas.** Suelta un icono justo encima de otro y se guardan en un cajón;
  si lo sueltas al borde del hueco, se cambian de sitio. Toca la etiqueta del
  cajón para ponerle nombre y arrastra una app fuera para sacarla.
- **Cajón de apps.** Desliza hacia arriba o toca la flecha. Al buscar, Intro
  abre el primer resultado. Mantén pulsada una app para llevarla al inicio.
- **Más cuartos.** Desliza de lado para pasar al siguiente, con la pared libre
  para iconos y widgets. Siempre hay uno vacío al final, hasta cinco; el dock es
  el mismo en todos. Para llevar algo a otro cuarto, arrástralo al borde de la
  pantalla. El botón de inicio vuelve a la mesa.
- **Widgets de otras apps**, cada uno en su marco. Mantén pulsado el fondo y
  elige **Colgar un widget**, o usa el «añadir widget» de la propia app. Para
  moverlo o quitarlo, mantenlo pulsado. Si lo sueltas sin moverlo, o lo llevas a
  **Ajustar**, puedes cambiarle el tamaño, abrir sus opciones y **pixelarlo**
  (desde Android 9). Se pueden apagar en la app: dejan de verse y de
  actualizarse, pero siguen guardados en su sitio.
- **Cambiar el fondo** y los **ajustes** también están al mantenerlo pulsado.
- **Modo escritorio.** Encendido en los ajustes, con el inicio a la vista y el
  móvil cargando, la pantalla no se apaga: la habitación hace de reloj,
  calendario y tocadiscos. Al abrir otra app, desenchufar o pulsar el botón de
  encendido, todo vuelve a ser como siempre. No necesita permisos.

Con la habitación detrás, de fondo o dentro del inicio, los objetos también responden:

| Objeto | Al tocarlo |
|---|---|
| Gato | todas las apps |
| Tocadiscos | pausa lo que suene o sigue con [x314 music](https://github.com/xeland314/x314_music); mantenido, siguiente canción |
| Calendario | pide permiso la primera vez; luego abre tu calendario |
| CRT | buscar en Google |
| Ventana | navegador |
| Repisa | archivos |
| Cajones de la mesa | correo |

Algunos fabricantes (ZTE, por ejemplo) no dejan que una app despierte a otra. Ahí,
si x314 music está cerrada, el tocadiscos la abre en pantalla y empieza a sonar.

## Instalar

Android 8.1 o posterior.

```sh
./gradlew installDebug
```

Al abrir la app hay botones para poner el fondo, usarla como inicio, ver la
agenda en la pared, cambiar de gato (uno de serie o el `.json` del
[creador](https://xeland314.github.io/pixel-desk/)), y encender o apagar el modo escritorio y los widgets. Otro
elige qué se ve en el inicio cuando no hay fondo animado: la habitación o el
fondo del sistema. Para
volver a tu inicio anterior: Ajustes → Apps → Apps predeterminadas.

## Cómo está hecho

| Archivo | Qué hace |
|---|---|
| `PixelDeskWallpaper.kt` | servicio de fondo: pasos, visibilidad y volcado a pantalla |
| `RoomView.kt` | la habitación dentro del inicio, donde no hay fondos animados, y su interruptor |
| `Scene.kt` | compone los sprites; lo quieto se guarda y solo se rehace si cambia la luz |
| `Cat.kt` | rutinas del gato |
| `CatLook.kt`, `CatPicker.kt` | los colores y retoques del gato, y el diálogo para elegirlo |
| `Deck.kt`, `Music.kt` | el tocadiscos, y saber si suena música y manejarla |
| `Player.kt` | arrancar x314 music donde se quedó |
| `Agenda.kt` | próximos eventos y la hoja del calendario |
| `Light.kt` | qué luces se mezclan a cada hora, en octavos |
| `Layout.kt` | escala entera y encaje en cualquier proporción |
| `Pixels.kt` | lo que se dibuja en vivo: reloj, cielo, calendario, notas y las «Z» |
| `Text35.kt` | la letra de 3×5 de la escena |
| `LauncherActivity.kt` | el inicio: une las vistas, guarda los huecos y abre apps |
| `DeskMode.kt` | el modo escritorio: pantalla encendida mientras carga y se ve el inicio |
| `HomeView.kt`, `FolderView.kt` | cuartos, cuadrícula y dock, y carpeta abierta |
| `SheetView.kt`, `DrawerView.kt`, `PickerView.kt` | el panel que sube desde abajo: cajón de apps y cajón de widgets |
| `Widgets.kt`, `PinActivity.kt` | trato con Android para colgar widgets, desde el inicio o desde otra app, y su interruptor |
| `WidgetFrame.kt`, `AdjustView.kt` | el marco de un widget y sus ajustes |
| `AppGrid.kt`, `IconView.kt` | rejilla de apps y cada icono |
| `Slots.kt` | qué app, carpeta o widget hay en cada hueco de cada cuarto |
| `Apps.kt` | apps instaladas y caché de iconos |
| `PixelArt.kt` | de icono a pixel-art |
| `Style.kt`, `Buttons.kt` | medidas, letras, colores y botones |

### Sprites

`cat-roles.png` dice a qué zona pertenece cada píxel del gato; `cats.json`, los
gatos de serie. Los usan también la versión web y la mínima.

No se editan a mano: salen de la escena 3D de pixel-desk (`cat.js`,
`lighting.js`, `tokens.css`), recompuesta en vertical en `tools/export/scene.js`.

```sh
node tools/export/export.mjs       # necesita Chrome y Node 22
```

Usa el `web/` de este mismo repositorio; se cambia con `PIXEL_DESK=/ruta`.
La miniatura (`drawable-nodpi/thumbnail.png`) es una captura y no se regenera sola.

## Licencia

El código es [MIT](LICENSE). Las fuentes de `app/src/main/res/font` son de sus
autores y van con la [SIL Open Font License 1.1](https://openfontlicense.org):
[VT323](https://github.com/phoikoi/VT323), de Peter Hull, y
[Silkscreen](https://github.com/googlefonts/silkscreen), de Jason Kottke.
