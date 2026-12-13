# pixel-desk-android

La habitación de [pixel-desk](https://github.com/xeland314/pixel-desk) como
fondo animado de Android: la mesa, el gato y un CRT que da la hora.

- **Sigue la hora.** Día, atardecer y noche, con el flexo encendido y el cielo
  de la ventana a juego.
- **Sigue el tema del sistema**, claro u oscuro, y Material You toma de la
  escena sus colores.
- **El gato** hace las mismas rutinas que en el escritorio: mueve la cola,
  parpadea, duerme la siesta, se pone panza arriba y de noche duerme.
- **Ligero.** Kotlin sin dependencias ni permisos. Compone a baja resolución
  (180×400 en un móvil de 1080×2400), va a 8 pasos por segundo, no redibuja si
  nada cambia y se para del todo cuando no se ve. Con el ahorro de energía el
  gato se queda quieto y solo avanza el reloj.

## Instalar

Android 8.1 o posterior.

```sh
./gradlew installDebug
```

Al abrir la app sale la vista previa del sistema para ponerlo de fondo.

## Cómo está hecho

| Archivo | Qué hace |
|---|---|
| `PixelDeskWallpaper.kt` | servicio de fondo: pasos, visibilidad y volcado a pantalla |
| `Scene.kt` | compone los sprites; lo quieto se guarda y solo se rehace si cambia la luz |
| `Cat.kt` | rutinas del gato |
| `Light.kt` | qué luces se mezclan a cada hora, en octavos |
| `Layout.kt` | escala entera y encaje en cualquier proporción |
| `Pixels.kt` | lo que se dibuja en vivo: reloj, cielo y las «Z» |

### Sprites

No se editan a mano: salen de la escena 3D de pixel-desk (`cat.js`,
`lighting.js`, `tokens.css`), recompuesta en vertical en `tools/export/scene.js`.

```sh
node tools/export/export.mjs       # necesita Chrome y Node 22
```

Busca pixel-desk en `../this_pc/pixel-desk`; se cambia con `PIXEL_DESK=/ruta`.
La miniatura (`drawable-nodpi/thumbnail.png`) es una captura y no se regenera sola.
