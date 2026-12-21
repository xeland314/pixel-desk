#define _GNU_SOURCE   // qsort_r
#include "icons.h"

#include <gio/gdesktopappinfo.h>
#include <stdlib.h>
#include <string.h>

enum { GRID = 24, CELL = 8, MAX_COLORS = 10 };

// ── De icono a pixel-art ────────────────────────────────────────────────────
// El método de theme/icons.py y de PixelArt.kt (pixel-desk-android): cada celda
// toma su color dominante, es opaca si está cubierta al menos a la mitad, y la
// paleta se reduce por corte de mediana. Alrededor queda sitio para el contorno.

static int cmp_u32(const void *a, const void *b) {
  uint32_t x = *(const uint32_t *)a, y = *(const uint32_t *)b;
  return (x > y) - (x < y);
}

/** El valor más repetido de v (lo deja ordenado). */
static uint32_t mode_of(uint32_t *v, int n) {
  qsort(v, n, sizeof *v, cmp_u32);
  uint32_t best = v[0];
  for (int i = 0, run = 0, top = 0; i < n; i++) {
    run = i && v[i] == v[i - 1] ? run + 1 : 1;
    if (run > top) { top = run; best = v[i]; }
  }
  return best;
}

typedef struct { int from, n, shift, range; } Bucket;

static int channel(uint32_t c, int shift) { return c >> shift & 255; }

static void measure(Bucket *b, const uint32_t *v) {
  b->range = -1;
  for (int s = 16; s >= 0; s -= 8) {
    int lo = 255, hi = 0;
    for (int i = b->from; i < b->from + b->n; i++) {
      lo = MIN(lo, channel(v[i], s));
      hi = MAX(hi, channel(v[i], s));
    }
    if (hi - lo > b->range) { b->range = hi - lo; b->shift = s; }
  }
}

static int cmp_channel(const void *a, const void *b, void *shift) {
  int s = GPOINTER_TO_INT(shift);
  return channel(*(const uint32_t *)a, s) - channel(*(const uint32_t *)b, s);
}

/** Corte de mediana: deja como mucho MAX_COLORS colores. */
static void reduce(uint32_t *art, int cells) {
  uint32_t v[GRID * GRID], work[GRID * GRID];
  int n = 0;
  for (int i = 0; i < cells; i++) if (art[i]) v[n++] = art[i];
  if (!n) return;
  Bucket box[MAX_COLORS] = {{0, n, 0, 0}};
  int boxes = 1;
  measure(&box[0], v);
  while (boxes < MAX_COLORS) {
    int w = 0;
    for (int i = 1; i < boxes; i++) if (box[i].range > box[w].range) w = i;
    Bucket *b = &box[w];
    if (b->range < 24) break;
    qsort_r(v + b->from, b->n, sizeof *v, cmp_channel, GINT_TO_POINTER(b->shift));
    // El corte no separa celdas del mismo tono.
    int mid = channel(v[b->from + b->n / 2], b->shift), low = channel(v[b->from], b->shift), k = 0;
    while (k < b->n && (mid == low ? channel(v[b->from + k], b->shift) <= mid : channel(v[b->from + k], b->shift) < mid)) k++;
    box[boxes] = (Bucket){b->from + k, b->n - k, 0, 0};
    b->n = k;
    measure(b, v);
    measure(&box[boxes++], v);
  }
  for (int i = 0; i < cells; i++) {
    if (!art[i]) continue;
    // El mismo color puede estar en una sola caja: el corte es por tono.
    for (int j = 0; j < boxes; j++) {
      gboolean in = FALSE;
      for (int q = 0; q < box[j].n && !in; q++) in = v[box[j].from + q] == art[i];
      if (!in) continue;
      memcpy(work, v + box[j].from, box[j].n * sizeof *v);
      art[i] = mode_of(work, box[j].n);
      break;
    }
  }
}

static gboolean corner(int x, int y) {
  int last = GRID - 3, dx = MIN(x, last - x), dy = MIN(y, last - y);
  return dx + dy < 3 && !(dx == 1 && dy == 1);
}

/** Pasa `pb` a una rejilla de `grid` celdas dejando `margin` libres por lado. */
static uint32_t *pixelate(GdkPixbuf *pb, int grid, int margin) {
  int inner = (grid - 2 * margin) * CELL;
  int w = gdk_pixbuf_get_width(pb), h = gdk_pixbuf_get_height(pb);
  double k = (double)inner / MAX(w, h);
  int sw = MAX(1, (int)(w * k + 0.5)), sh = MAX(1, (int)(h * k + 0.5));
  GdkPixbuf *fit = gdk_pixbuf_new(GDK_COLORSPACE_RGB, TRUE, 8, inner, inner);
  gdk_pixbuf_fill(fit, 0);
  int ox = (inner - sw) / 2, oy = (inner - sh) / 2;
  gdk_pixbuf_scale(pb, fit, ox, oy, sw, sh, ox, oy, (double)sw / w, (double)sh / h, k == 1 ? GDK_INTERP_NEAREST : GDK_INTERP_BILINEAR);
  const guchar *px = gdk_pixbuf_read_pixels(fit);
  int stride = gdk_pixbuf_get_rowstride(fit);
  #define ALPHA(x, y) px[(y) * stride + (x) * 4 + 3]
  int e = inner - 1;
  gboolean tile = margin && ALPHA(0, 0) > 127 && ALPHA(e, 0) > 127 && ALPHA(0, e) > 127 && ALPHA(e, e) > 127;
  uint32_t *art = g_new0(uint32_t, grid * grid);
  for (int gy = 0; gy < grid - 2 * margin; gy++) for (int gx = 0; gx < grid - 2 * margin; gx++) {
    if (tile && corner(gx, gy)) continue;
    uint32_t c[CELL * CELL];
    int n = 0, alpha = 0;
    for (int y = gy * CELL; y < (gy + 1) * CELL; y++) for (int x = gx * CELL; x < (gx + 1) * CELL; x++) {
      const guchar *p = px + y * stride + x * 4;
      alpha += p[3];
      if (p[3] > 127) c[n++] = (p[0] << 16 | p[1] << 8 | p[2]) & 0xf8f8f8;
    }
    if (n && alpha * 2 >= CELL * CELL * 255) art[(gy + margin) * grid + gx + margin] = 0xff040404 | mode_of(c, n);
  }
  #undef ALPHA
  g_object_unref(fit);
  if (margin) reduce(art, grid * grid);
  return art;
}

static void load_art(DeskIcon *it, GIcon *gicon) {
  GtkIconTheme *theme = gtk_icon_theme_get_default();
  int size = (GRID - 2) * CELL;
  GtkIconInfo *info = gicon ? gtk_icon_theme_lookup_by_gicon(theme, gicon, size, GTK_ICON_LOOKUP_FORCE_SIZE) : NULL;
  if (!info) info = gtk_icon_theme_lookup_icon(theme, "text-x-generic", size, GTK_ICON_LOOKUP_FORCE_SIZE | GTK_ICON_LOOKUP_USE_BUILTIN);
  GdkPixbuf *pb = NULL;
  it->grid = GRID;
  int margin = 1;
  if (info) {
    // El tema PixelDesk ya es pixel-art (16 celdas con su contorno): se respeta su rejilla.
    const char *file = gtk_icon_info_get_filename(info);
    if (file && strstr(file, "/PixelDesk/96x96/")) {
      pb = gdk_pixbuf_new_from_file(file, NULL);
      if (pb) { it->grid = 16; margin = 0; }
    }
    if (!pb) pb = gtk_icon_info_load_icon(info, NULL);
    g_object_unref(info);
  }
  if (pb) {
    it->art = pixelate(pb, it->grid, margin);
    g_object_unref(pb);
    return;
  }
  // Sin tema de iconos: una hoja en blanco.
  it->art = g_new0(uint32_t, GRID * GRID);
  for (int y = 3; y < GRID - 2; y++) for (int x = 5; x < GRID - 5; x++) it->art[y * GRID + x] = 0xfff9e6c6;
}

// ── La carpeta ──────────────────────────────────────────────────────────────
const char *desk_dir(void) {
  const char *d = g_get_user_special_dir(G_USER_DIRECTORY_DESKTOP);
  // Sin carpeta propia, xdg-user-dirs apunta al home: no es un escritorio.
  return d && strcmp(d, g_get_home_dir()) ? d : NULL;
}

static void icon_free(gpointer p) {
  DeskIcon *it = p;
  g_free(it->id); g_free(it->name); g_free(it->art); g_free(it);
}

static int by_name(gconstpointer a, gconstpointer b) {
  const DeskIcon *x = *(DeskIcon *const *)a, *y = *(DeskIcon *const *)b;
  char *p = g_utf8_casefold(x->name, -1), *q = g_utf8_casefold(y->name, -1);
  int r = g_utf8_collate(p, q);
  g_free(p); g_free(q);
  return r ? r : strcmp(x->id, y->id);
}

static GKeyFile *read_entry(const char *path) {
  GKeyFile *kf = g_key_file_new();
  if (g_str_has_suffix(path, ".desktop") && g_key_file_load_from_file(kf, path, 0, NULL) && g_key_file_has_group(kf, "Desktop Entry")) return kf;
  g_key_file_free(kf);
  return NULL;
}

static char *entry(GKeyFile *kf, const char *key) { return g_key_file_get_string(kf, "Desktop Entry", key, NULL); }

gboolean desk_slot(GKeyFile *saved, const char *id, int *x, int *y) {
  // La clave va escapada: un nombre de archivo admite casi cualquier byte.
  char *key = g_uri_escape_string(id, NULL, FALSE);
  gsize n = 0;
  int *xy = g_key_file_get_integer_list(saved, "slots", key, &n, NULL);
  gboolean ok = xy && n == 2;
  if (ok) { *x = xy[0]; *y = xy[1]; }
  g_free(xy); g_free(key);
  return ok;
}

GPtrArray *desk_icons_load(const char *slots) {
  GPtrArray *out = g_ptr_array_new_with_free_func(icon_free);
  const char *dir = desk_dir();
  GFile *folder = dir ? g_file_new_for_path(dir) : NULL;
  GFileEnumerator *en = folder ? g_file_enumerate_children(folder, "standard::name,standard::display-name,standard::icon,standard::is-hidden,standard::is-backup", 0, NULL, NULL) : NULL;
  GKeyFile *saved = g_key_file_new();
  g_key_file_load_from_file(saved, slots, 0, NULL);
  GFileInfo *fi;
  while (en && (fi = g_file_enumerator_next_file(en, NULL, NULL))) {
    if (!g_file_info_get_is_hidden(fi) && !g_file_info_get_is_backup(fi)) {
      DeskIcon *it = g_new0(DeskIcon, 1);
      it->id = g_strdup(g_file_info_get_name(fi));
      GIcon *gicon = g_file_info_get_icon(fi);
      if (gicon) g_object_ref(gicon);
      char *path = g_build_filename(dir, it->id, NULL);
      GKeyFile *kf = read_entry(path);
      if (kf) {
        it->name = g_key_file_get_locale_string(kf, "Desktop Entry", "Name", NULL, NULL);
        char *ic = entry(kf, "Icon");
        if (ic && *ic) {
          g_clear_object(&gicon);
          if (g_path_is_absolute(ic)) {
            GFile *f = g_file_new_for_path(ic);
            gicon = g_file_icon_new(f);
            g_object_unref(f);
          } else {
            gicon = g_themed_icon_new(ic);
          }
        }
        g_free(ic);
        g_key_file_free(kf);
      }
      if (!it->name || !*it->name) {
        g_free(it->name);
        it->name = g_strdup(g_file_info_get_display_name(fi));
      }
      load_art(it, gicon);
      g_clear_object(&gicon);
      g_free(path);
      it->w = 1;
      if (!desk_slot(saved, it->id, &it->x, &it->y)) it->x = it->y = -1;
      g_ptr_array_add(out, it);
    }
    g_object_unref(fi);
  }
  g_clear_object(&en);
  g_clear_object(&folder);
  g_key_file_free(saved);
  g_ptr_array_sort(out, by_name);
  return out;
}

gboolean desk_icons_save(GPtrArray *icons, const char *slots) {
  GKeyFile *kf = g_key_file_new();
  for (guint i = 0; i < icons->len; i++) {
    DeskIcon *it = icons->pdata[i];
    if (it->x < 0) continue;
    char *key = g_uri_escape_string(it->id, NULL, FALSE);
    int xy[2] = {it->x, it->y};
    g_key_file_set_integer_list(kf, "slots", key, xy, 2);
    g_free(key);
  }
  char *dir = g_path_get_dirname(slots);
  g_mkdir_with_parents(dir, 0755);
  g_free(dir);
  GError *err = NULL;
  gboolean ok = g_key_file_save_to_file(kf, slots, &err);
  if (!ok) { g_printerr("iconos: %s\n", err->message); g_error_free(err); }
  g_key_file_free(kf);
  return ok;
}

// ── Abrir ───────────────────────────────────────────────────────────────────
static int ask(GtkWindow *parent, GtkMessageType type, GtkButtonsType buttons, const char *title, const char *text) {
  GtkWidget *d = gtk_message_dialog_new(parent, GTK_DIALOG_MODAL, type, buttons, "%s", title);
  gtk_message_dialog_format_secondary_text(GTK_MESSAGE_DIALOG(d), "%s", text);
  gtk_window_set_title(GTK_WINDOW(d), "pixel-desk");
  int r = gtk_dialog_run(GTK_DIALOG(d));
  gtk_widget_destroy(d);
  return r;
}

gboolean desk_icon_open(const char *id, GtkWindow *parent) {
  if (!desk_dir() || !*id || strchr(id, '/') || !strcmp(id, ".") || !strcmp(id, "..")) return FALSE;
  char *path = g_build_filename(desk_dir(), id, NULL);
  GKeyFile *kf = read_entry(path);
  char *type = kf ? entry(kf, "Type") : NULL, *cmd = kf ? entry(kf, "Exec") : NULL;
  GdkAppLaunchContext *ctx = gdk_display_get_app_launch_context(gdk_display_get_default());
  GAppLaunchContext *lc = G_APP_LAUNCH_CONTEXT(ctx);
  GError *err = NULL;
  gboolean ok = FALSE, quiet = FALSE;
  if (type && !strcmp(type, "Application")) {
    // Un .desktop bajado de internet no debe ejecutarse sin más. Los de
    // pcmanfm-qt (papelera, red…) vienen sin permiso de ejecución: son suyos.
    gboolean own = cmd && g_str_has_prefix(cmd, "pcmanfm-qt ");
    if (!own && !g_file_test(path, G_FILE_TEST_IS_EXECUTABLE)) {
      char *t = g_strdup_printf("Este lanzador no está marcado como ejecutable. Ejecutará:\n\n%s", cmd ? cmd : "(nada)");
      quiet = ask(parent, GTK_MESSAGE_WARNING, GTK_BUTTONS_OK_CANCEL, "¿Abrir el lanzador?", t) != GTK_RESPONSE_OK;
      g_free(t);
    }
    GDesktopAppInfo *app = quiet ? NULL : g_desktop_app_info_new_from_filename(path);
    if (app) {
      ok = g_app_info_launch(G_APP_INFO(app), NULL, lc, &err);
      g_object_unref(app);
    }
  } else {
    char *url = type && !strcmp(type, "Link") ? entry(kf, "URL") : NULL;
    char *uri = url ? url : g_filename_to_uri(path, NULL, NULL);
    ok = uri && g_app_info_launch_default_for_uri(uri, lc, &err);
    g_free(uri);
  }
  if (!ok && !quiet) ask(parent, GTK_MESSAGE_ERROR, GTK_BUTTONS_CLOSE, "No se pudo abrir", err ? err->message : "Falta el programa que lo abre.");
  g_clear_error(&err);
  g_object_unref(ctx);
  if (kf) g_key_file_free(kf);
  g_free(type); g_free(cmd); g_free(path);
  return ok;
}

// ── Borrar ──────────────────────────────────────────────────────────────────
gboolean desk_icon_trash(const char *id, GtkWindow *parent) {
  if (!desk_dir() || !*id || strchr(id, '/') || !strcmp(id, ".") || !strcmp(id, "..")) return FALSE;
  char *path = g_build_filename(desk_dir(), id, NULL), *shown = g_filename_display_name(id);
  GFile *f = g_file_new_for_path(path);
  gboolean ok = FALSE;
  GtkWidget *d = gtk_message_dialog_new(parent, GTK_DIALOG_MODAL, GTK_MESSAGE_QUESTION, GTK_BUTTONS_NONE, "¿Mover a la papelera?");
  gtk_message_dialog_format_secondary_text(GTK_MESSAGE_DIALOG(d), "«%s» dejará el escritorio. Podrás recuperarlo desde la papelera.", shown);
  gtk_window_set_title(GTK_WINDOW(d), "pixel-desk");
  gtk_dialog_add_buttons(GTK_DIALOG(d), "Cancelar", GTK_RESPONSE_CANCEL, "Mover a la papelera", GTK_RESPONSE_OK, NULL);
  gtk_dialog_set_default_response(GTK_DIALOG(d), GTK_RESPONSE_OK);
  int r = gtk_dialog_run(GTK_DIALOG(d));
  gtk_widget_destroy(d);
  if (r == GTK_RESPONSE_OK) {
    GError *err = NULL;
    ok = g_file_trash(f, NULL, &err);
    if (!ok) { ask(parent, GTK_MESSAGE_ERROR, GTK_BUTTONS_CLOSE, "No se pudo mover a la papelera", err->message); g_error_free(err); }
  }
  g_object_unref(f);
  g_free(shown); g_free(path);
  return ok;
}
