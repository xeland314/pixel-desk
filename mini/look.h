// El aspecto del gato: de serie o hecho en el creador. Mismo archivo y mismas
// cuentas que cat.go y CatLook.kt.
#pragma once
#include <cairo.h>
#include <glib.h>

enum { LOOK_COLORS = 6 + 16 };

/** Lee cat.json (el que comparte con la versión completa), o deja el de serie. */
void look_load(const char *file);
/** Elige el de serie `i` y lo guarda. */
gboolean look_preset(int i, const char *file);
/** Trae uno del creador (.json o .html) y lo guarda. */
gboolean look_import(const char *from, const char *file);
/** Cuál de serie es, o -1 si es propio. */
int look_current(void);
/** Pinta el atlas `cat` de una luz; `day` es el de día y `roles` el de zonas. */
void look_paint(cairo_surface_t *cat, cairo_surface_t *day, cairo_surface_t *roles);
