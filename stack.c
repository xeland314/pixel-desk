#include "stack.h"

#include <X11/Xatom.h>
#include <gdk/gdkx.h>

static GtkWidget *win;

/** Lee una propiedad de 32 bits (ventanas o átomos); se libera con XFree. */
static unsigned long prop32(Display *dpy, Window w, const char *name, Atom type, unsigned long **out) {
  Atom got; int fmt; unsigned long n = 0, left; unsigned char *data = NULL;
  *out = NULL;
  if (XGetWindowProperty(dpy, w, XInternAtom(dpy, name, False), 0, 4096, False, type, &got, &fmt, &n, &left, &data) != Success || !data) return 0;
  if (got != type || fmt != 32) { XFree(data); return 0; }
  *out = (unsigned long *)data;
  return n;
}

gboolean stack_is_desktop(Display *dpy, Window w) {
  unsigned long *v, n = prop32(dpy, w, "_NET_WM_WINDOW_TYPE", XA_ATOM, &v);
  gboolean yes = n && v[0] == XInternAtom(dpy, "_NET_WM_WINDOW_TYPE_DESKTOP", False);
  if (v) XFree(v);
  return yes;
}

// ── Otros fondos (pcmanfm-qt --desktop, xfdesktop…) ─────────────────────────
// Entre ventanas de tipo escritorio queda encima la última en aparecer. Si otra
// llega después, la nuestra vuelve a subir; sigue debajo de las normales.
static gboolean below_other(void) {
  Display *dpy = GDK_DISPLAY_XDISPLAY(gdk_display_get_default());
  Window self = GDK_WINDOW_XID(gtk_widget_get_window(win));
  unsigned long *v, n;
  gboolean seen = FALSE, yes = FALSE;
  gdk_x11_display_error_trap_push(gdk_display_get_default());
  n = prop32(dpy, DefaultRootWindow(dpy), "_NET_CLIENT_LIST_STACKING", XA_WINDOW, &v);
  for (unsigned long i = 0; i < n && !yes; i++) {   // de abajo a arriba
    if (v[i] == self) seen = TRUE;
    else if (seen) yes = stack_is_desktop(dpy, v[i]);
  }
  if (v) XFree(v);
  gdk_x11_display_error_trap_pop_ignored(gdk_display_get_default());
  return yes;
}

static guint rising;

static gboolean rise(gpointer d) {
  (void)d;
  // Si el otro fondo también insiste en subir, no pelear sin fin: 5 por minuto.
  static gint64 since;
  static int tries;
  static gboolean asked;
  if (!below_other()) { asked = FALSE; rising = 0; return G_SOURCE_REMOVE; }
  if (!asked) {
    gdk_window_raise(gtk_widget_get_window(win));
    asked = TRUE;
    return G_SOURCE_CONTINUE;
  }
  // xfwm4 no atiende esa petición en los escritorios: se vuelve a mostrar.
  asked = FALSE;
  gint64 now = g_get_monotonic_time();
  if (now - since > 60 * G_USEC_PER_SEC) { since = now; tries = 0; }
  if (tries++ < 5) { gtk_widget_hide(win); gtk_widget_show(win); }
  rising = 0;
  return G_SOURCE_REMOVE;
}

static GdkFilterReturn on_root(GdkXEvent *xev, GdkEvent *e, gpointer d) {
  (void)e; (void)d;
  static Atom stacking;
  XEvent *x = xev;
  if (!stacking) stacking = XInternAtom(x->xany.display, "_NET_CLIENT_LIST_STACKING", False);
  if (x->type == PropertyNotify && x->xproperty.atom == stacking && !rising) rising = g_timeout_add(250, rise, NULL);
  return GDK_FILTER_CONTINUE;
}

void stack_keep_on_top(GtkWidget *w) {
  win = w;
  GdkWindow *root = gdk_get_default_root_window();
  gdk_window_set_events(root, gdk_window_get_events(root) | GDK_PROPERTY_CHANGE_MASK);
  gdk_window_add_filter(root, on_root, NULL);
}
