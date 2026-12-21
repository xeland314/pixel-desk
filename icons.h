// Iconos del escritorio: lo que hay en ~/Desktop, convertido a pixel-art.
// Lo usan la versión web (desktop.go) y la mínima en C (mini/).
#pragma once
#include <gtk/gtk.h>
#include <stdint.h>

typedef struct {
  char *id;         // nombre del archivo dentro de la carpeta del escritorio
  char *name;       // lo que se lee debajo
  uint32_t *art;    // grid×grid colores ARGB, 0 = vacío
  int grid;
  int x, y;         // hueco guardado, o -1
  int w;            // huecos de ancho: 1, o más en los widgets
} DeskIcon;

/** Ruta de la carpeta del escritorio. */
const char *desk_dir(void);
/** Lee la carpeta; `slots` es el archivo de posiciones. Array de DeskIcon*. Hilo de GTK. */
GPtrArray *desk_icons_load(const char *slots);
/** Hueco guardado de `id`; FALSE si no tiene. */
gboolean desk_slot(GKeyFile *saved, const char *id, int *x, int *y);
/** Guarda los huecos (x, y) de todos. */
gboolean desk_icons_save(GPtrArray *icons, const char *slots);
/** Abre el elemento `id`. Pregunta antes de ejecutar un .desktop sin permiso de ejecución. Hilo de GTK. */
gboolean desk_icon_open(const char *id, GtkWindow *parent);
/** Pregunta y mueve el elemento `id` a la papelera; nunca borra del todo. Hilo de GTK. */
gboolean desk_icon_trash(const char *id, GtkWindow *parent);
