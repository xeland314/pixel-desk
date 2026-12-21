// Orden de las ventanas de fondo. Lo usan la versión web (main.go) y la mini.
#pragma once
#include <X11/Xlib.h>
#include <gtk/gtk.h>

gboolean stack_is_desktop(Display *dpy, Window w);
/** Mantiene `win`, de tipo escritorio y ya visible, encima de los demás fondos (pcmanfm-qt --desktop, xfdesktop…). */
void stack_keep_on_top(GtkWidget *win);
