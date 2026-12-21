#include "look.h"

#include <stdlib.h>
#include <string.h>

#include "cats.h"

typedef struct { int frame, x, y, v; } Dot;
static uint32_t pal[LOOK_COLORS];
static int colors;
static GArray *dots;

// ── JSON: lo justo para recorrer un archivo de gato ─────────────────────────
static const char *ws(const char *p) { while (*p && strchr(" \t\r\n", *p)) p++; return p; }

/** Salta un valor; NULL si está mal escrito. */
static const char *skip(const char *p, int depth) {
  p = ws(p);
  if (depth > 32) return NULL;
  if (*p == '"') {
    for (p++; *p && *p != '"'; p++) if (*p == '\\' && !*++p) return NULL;
    return *p ? p + 1 : NULL;
  }
  if (*p == '{' || *p == '[') {
    char end = *p == '{' ? '}' : ']';
    p = ws(p + 1);
    if (*p == end) return p + 1;
    for (;;) {
      if (end == '}') {
        if (*p != '"' || !(p = skip(p, depth + 1))) return NULL;
        p = ws(p);
        if (*p++ != ':') return NULL;
      }
      if (!(p = skip(p, depth + 1))) return NULL;
      p = ws(p);
      if (*p == end) return p + 1;
      if (*p++ != ',') return NULL;
      p = ws(p);
    }
  }
  const char *s = p;
  while (g_ascii_isalnum(*p) || (*p && strchr("+-.", *p))) p++;
  return p > s ? p : NULL;
}

/** Primer elemento de una lista u objeto ya comprobados, o NULL. */
static const char *first(const char *p) { p = ws(ws(p) + 1); return *p == ']' || *p == '}' ? NULL : p; }
static const char *next(const char *p) { p = ws(skip(p, 0)); return *p == ',' ? ws(p + 1) : NULL; }
/** Valor que sigue a una clave. */
static const char *value(const char *key) { return ws(ws(skip(key, 0)) + 1); }

static const char *member(const char *obj, const char *name) {
  size_t n = strlen(name);
  for (const char *k = first(obj); k; k = next(value(k))) if (!strncmp(k + 1, name, n) && k[n + 1] == '"') return value(k);
  return NULL;
}

/** Añade los colores de una lista de "#rrggbb". */
static gboolean read_colors(const char *list, uint32_t *out, int *n, int max) {
  if (!list || *list != '[') return FALSE;
  for (const char *c = first(list); c; c = next(c)) {
    if (*n >= max || c[0] != '"' || c[1] != '#' || c[8] != '"') return FALSE;
    for (int i = 2; i < 8; i++) if (!g_ascii_isxdigit(c[i])) return FALSE;
    out[(*n)++] = strtoul(c + 2, NULL, 16);
  }
  return TRUE;
}

/** Toma el gato de `txt`; devuelve su texto (hay que liberarlo) o NULL. */
static char *parse(const char *txt) {
  const char *p = strstr(txt, "PixelDeskDesigns = [");
  p = ws(p ? strchr(p, '[') : txt);
  const char *end = skip(p, 0);
  if (end && *p == '[') { p = first(p); end = p ? skip(p, 0) : NULL; }
  if (!end || *p != '{') return NULL;
  uint32_t c[LOOK_COLORS];
  int n = 0;
  const char *extra = member(p, "extra"), *ov = member(p, "ov"), *v = member(p, "v");
  if (!read_colors(member(p, "palette"), c, &n, 6) || n != 6) return NULL;
  if (extra && *extra == '[' && !read_colors(extra, c, &n, LOOK_COLORS)) return NULL;
  if (!v || atoi(v) < 2) c[5] = c[1];           // antes, el sexto color no era la nariz
  GArray *d = g_array_new(FALSE, FALSE, sizeof(Dot));
  if (ov && *ov == '{') for (const char *k = first(ov); k; k = next(value(k))) {
    const char *list = value(k);
    if (*list == '[') for (const char *t = first(list); t; t = next(t)) {
      int xyv[3] = {-1, -1, -1}, i = 0;
      if (*t == '[') for (const char *e = first(t); e && i < 3; e = next(e)) xyv[i++] = atoi(e);
      Dot dot = {atoi(k + 1), xyv[0], xyv[1], xyv[2]};
      g_array_append_val(d, dot);
    }
  }
  memcpy(pal, c, sizeof pal);
  colors = n;
  if (dots) g_array_unref(dots);
  dots = d;
  return g_strndup(p, end - p);
}

static gboolean keep(const char *json, const char *file) {
  char *dir = g_path_get_dirname(file);
  g_mkdir_with_parents(dir, 0755);
  g_free(dir);
  GError *err = NULL;
  gboolean ok = g_file_set_contents(file, json, -1, &err);
  if (!ok) { g_printerr("gato: %s\n", err->message); g_error_free(err); }
  return ok;
}

void look_load(const char *file) {
  char *txt = NULL, *json = g_file_get_contents(file, &txt, NULL, NULL) ? parse(txt) : NULL;
  if (!json) json = parse(CATS[0].json);
  g_free(json); g_free(txt);
}

gboolean look_preset(int i, const char *file) {
  char *json = parse(CATS[i].json);
  gboolean ok = json && keep(json, file);
  g_free(json);
  return ok;
}

gboolean look_import(const char *from, const char *file) {
  char *txt = NULL;
  gsize len = 0;
  gboolean ok = FALSE;
  if (g_file_get_contents(from, &txt, &len, NULL) && len <= 4 << 20) {
    char *json = parse(txt);
    ok = json && keep(json, file);
    g_free(json);
  }
  g_free(txt);
  return ok;
}

int look_current(void) {
  if (colors != 6 || dots->len) return -1;
  for (guint i = 0; i < G_N_ELEMENTS(CATS); i++) {
    uint32_t c[6];
    int n = 0;
    read_colors(member(CATS[i].json, "palette"), c, &n, 6);
    if (!memcmp(c, pal, sizeof c)) return i;
  }
  return -1;
}

void look_paint(cairo_surface_t *cat, cairo_surface_t *day, cairo_surface_t *roles) {
  uint32_t base[6];
  int n = 0, w = cairo_image_surface_get_width(cat), h = cairo_image_surface_get_height(cat);
  read_colors(member(CATS[0].json, "palette"), base, &n, 6);
  cairo_surface_flush(cat);
  unsigned char *a = cairo_image_surface_get_data(cat), *b = cairo_image_surface_get_data(day), *r = cairo_image_surface_get_data(roles);
  int as = cairo_image_surface_get_stride(cat), bs = cairo_image_surface_get_stride(day), rs = cairo_image_surface_get_stride(roles);
  double lit[3] = {0}, ref[3] = {0};
  for (int y = 0; y < h; y++) {
    uint32_t *p = (uint32_t *)(a + y * as), *q = (uint32_t *)(b + y * bs), *z = (uint32_t *)(r + y * rs);
    for (int x = 0; x < w; x++) {
      int role = z[x] & 255;
      if (!role || role > 6 || !(p[x] >> 24)) continue;
      uint32_t out = 0xff000000;
      for (int s = 0; s <= 16; s += 8) {
        int v = p[x] >> s & 255;
        if (role == 1) { lit[s / 8] += v; ref[s / 8] += q[x] >> s & 255; }
        out |= (uint32_t)MIN(255, v * (double)(pal[role - 1] >> s & 255) / (base[role - 1] >> s & 255) + 0.5) << s;
      }
      p[x] = out;
    }
  }
  // Lo pintado a mano no tiene sombra propia: recibe la luz media.
  for (guint i = 0; i < dots->len; i++) {
    Dot d = g_array_index(dots, Dot, i);
    if (d.frame < 0 || d.frame >= (int)G_N_ELEMENTS(CAT_AT)) continue;
    const short *f = CAT_AT[d.frame];
    if (d.x < 0 || d.y < 0 || d.x >= f[2] || d.y >= f[3] || d.v < 0 || d.v > colors) continue;
    uint32_t out = d.v ? 0xff000000 : 0;
    for (int s = 0; d.v && s <= 16; s += 8) out |= (uint32_t)MIN(255, (pal[d.v - 1] >> s & 255) * lit[s / 8] / ref[s / 8] + 0.5) << s;
    ((uint32_t *)(a + (f[1] + d.y) * as))[f[0] + d.x] = out;
  }
  cairo_surface_mark_dirty(cat);
}
