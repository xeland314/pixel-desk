// pixel-desk-mini — la habitación del gato como fondo de escritorio, en C.
//
// Sin WebKit ni OpenGL: compone sprites ya horneados (ver bake.py) a baja
// resolución y los amplía sin suavizar. Va a 8 pasos por segundo, solo repinta
// los píxeles que cambian y se para cuando otra ventana tapa el escritorio.
// Encima van los iconos de ~/Desktop (icons.c) y los widgets (widgets.c).
#include <cairo.h>
#include <fontconfig/fontconfig.h>
#include <gdk/gdkx.h>
#include <X11/Xatom.h>
#include <gtk/gtk.h>
#include <math.h>
#include <string.h>
#include <time.h>

#include "../icons.h"
#include "../stack.h"
#include "cats.h"
#include "look.h"
#include "scene.h"
#include "widgets.h"

enum { FPS = 8, TILE = 8 };

static int theme, u, W, H, ox, oy, wall_dy;   // u: píxeles de pantalla por píxel de escena
static int force_u;
static double force_hour = -1;
static gboolean desktop_mode;
static GtkWidget *win, *area;

// ── Dibujo a baja resolución ────────────────────────────────────────────────
typedef struct { cairo_surface_t *room, *wall, *desk, *deck, *cat; } Sprites;
static Sprites loaded[2][3];
static const char *LIGHT[] = {"day", "dusk", "night"};
static int from, to, mix;                     // luz: `from` y, encima, `to` con opacidad mix/8
static cairo_surface_t *still, *frame, *before;

static cairo_status_t read_bytes(void *p, unsigned char *out, unsigned n) {
  return g_input_stream_read_all(p, out, n, NULL, NULL, NULL) ? CAIRO_STATUS_SUCCESS : CAIRO_STATUS_READ_ERROR;
}

static cairo_surface_t *resource_png(char *path) {
  GInputStream *in = g_resources_open_stream(path, 0, NULL);
  cairo_surface_t *s = cairo_image_surface_create_from_png_stream(read_bytes, in);
  g_object_unref(in);
  g_free(path);
  return s;
}

static cairo_surface_t *sprite_png(int light, const char *name) {
  return resource_png(g_strdup_printf("/pixeldesk/sprites/%s/%s/%s.png", theme ? "light" : "dark", LIGHT[light], name));
}

/** El atlas del gato con los colores elegidos. */
static cairo_surface_t *cat_png(int light) {
  cairo_surface_t *s = sprite_png(light, "cat"), *day = sprite_png(0, "cat"), *roles = resource_png(g_strdup("/pixeldesk/sprites/cat-roles.png"));
  look_paint(s, day, roles);
  cairo_surface_destroy(day);
  cairo_surface_destroy(roles);
  return s;
}

static Sprites *sprites(int light) {
  Sprites *s = &loaded[theme][light];
  if (!s->room) *s = (Sprites){sprite_png(light, "room"), sprite_png(light, "wall"), sprite_png(light, "desk"), sprite_png(light, "deck"), cat_png(light)};
  return s;
}

static void drop_unused(void) {
  for (int t = 0; t < 2; t++) for (int l = 0; l < 3; l++) {
    Sprites *s = &loaded[t][l];
    if (!s->room || (t == theme && (l == from || (mix && l == to)))) continue;
    cairo_surface_destroy(s->room); cairo_surface_destroy(s->wall); cairo_surface_destroy(s->desk);
    cairo_surface_destroy(s->deck); cairo_surface_destroy(s->cat);
    *s = (Sprites){0};
  }
}

/** Copia un trozo (sx, sy, w, h) de un sprite a (x, y). */
static void blit(cairo_t *c, cairo_surface_t *s, int sx, int sy, int w, int h, int x, int y, double alpha) {
  cairo_save(c);
  cairo_rectangle(c, x, y, w, h);
  cairo_clip(c);
  cairo_set_source_surface(c, s, x - sx, y - sy);
  cairo_paint_with_alpha(c, alpha);
  cairo_restore(c);
}

#define EACH_LIGHT(s, a) \
  for (int _i = 0; _i < (mix ? 2 : 1); _i++) \
    for (Sprites *s = sprites(_i ? to : from); s; s = NULL) \
      for (double a = _i ? mix / 8.0 : 1; a > 0; a = 0)

static void px(cairo_t *c, int color, int x, int y, int w, int h) {
  uint32_t v = COLORS[theme][color];
  cairo_set_source_rgb(c, (v >> 16 & 255) / 255.0, (v >> 8 & 255) / 255.0, (v & 255) / 255.0);
  cairo_rectangle(c, x, y, w, h);
  cairo_fill(c);
}

// Letra de 3×5: 15 bits por signo, fila a fila (solo lo que hace falta).
static const char *glyph(char ch) {
  static const char *digit[] = {"111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
                                "111100111001111", "111100111101111", "111001001001001", "111101111101111", "111101111001111"};
  static const char *letter[] = {
    "010101111101101", "110101110101110", "011100100100011", "110101101101110", "111100110100111", "111100110100100", "011100101101011",
    "101101111101101", "111010010010111", "001001001101010", "101101110101101", "100100100100111", "101111111101101", "110101101101101",
    "010101101101010", "110101110100100", "010101101111011", "110101110101101", "011100010001110", "111010010010010", "101101101101111",
    "101101101101010", "101101111111101", "101101010101101", "101101010010010", "111001010100111"};
  if (ch >= '0' && ch <= '9') return digit[ch - '0'];
  if (ch >= 'A' && ch <= 'Z') return letter[ch - 'A'];
  return ch == ':' ? "000010000010000" : ch == '$' ? "011110010011110" : ch == '>' ? "100010001010100" : ch == '_' ? "000000000000111" : NULL;
}

static void text(cairo_t *c, const char *s, int x, int y, int color, int k) {
  for (; *s; s++, x += 4 * k) {
    const char *g = glyph(*s);
    for (int i = 0; g && i < 15; i++) if (g[i] == '1') px(c, color, x + i % 3 * k, y + i / 3 * k, k, k);
  }
}

/** Ventana de la pared: el cielo sigue la hora. */
static void draw_sky(cairo_t *c, int hour) {
  gboolean night = hour < 6 || hour >= 19, dusk = hour == 6 || hour == 18;
  static const int star[][2] = {{6, 12}, {15, 20}, {24, 10}, {44, 24}, {31, 26}, {10, 28}, {47, 12}};
  px(c, night ? C_NIGHT : dusk ? C_RUST : C_ALT, 0, 0, 52, 36);
  if (night) {
    for (guint i = 0; i < G_N_ELEMENTS(star); i++) px(c, C_CREAM, star[i][0], star[i][1], 1, 1);
    px(c, C_CREAM, 36, 12, 6, 6);
    px(c, C_NIGHT, 39, 11, 5, 5);
  } else px(c, dusk ? C_ORANGE : C_NUM, 36, 12, 7, 7);
  int cloud = night ? C_GRAY : C_CREAM;
  px(c, cloud, 6, 15, 12, 3); px(c, cloud, 9, 13, 6, 2);
  px(c, C_STR, 0, 30, 52, 6); px(c, C_STR, 4, 28, 16, 2); px(c, C_STR, 30, 27, 18, 3);
  px(c, C_PANEL2, 0, 0, 52, 7);
  px(c, C_BAD, 2, 2, 3, 3); px(c, C_NUM, 7, 2, 3, 3); px(c, C_OK, 12, 2, 3, 3); px(c, C_LINE, 18, 2, 30, 3);
}

/** Hoja del calendario de la pared. */
static void draw_page(cairo_t *c, const struct tm *t) {
  static const char *MON[] = {"ENE", "FEB", "MAR", "ABR", "MAY", "JUN", "JUL", "AGO", "SEP", "OCT", "NOV", "DIC"};
  static const char *DAY[] = {"DOM", "LUN", "MAR", "MIE", "JUE", "VIE", "SAB"};
  char d[12];
  g_snprintf(d, sizeof d, "%d", t->tm_mday);
  px(c, C_CREAM, 0, 0, 66, 36);
  px(c, C_RUST, 0, 0, 66, 8);
  text(c, MON[t->tm_mon], 3, 2, C_CREAM, 1);
  text(c, DAY[t->tm_wday], 52, 2, C_CREAM, 1);
  text(c, d, (66 - ((int)strlen(d) * 12 - 3)) / 2, 15, C_CHARCOAL, 3);
}

static void draw_crt(cairo_t *c, const struct tm *t, gboolean cursor) {
  char s[16];
  g_snprintf(s, sizeof s, "%02d:%02d", t->tm_hour, t->tm_min);
  px(c, C_SCREEN, 0, 0, 30, 20);
  text(c, "$", 2, 2, C_OK, 1);
  px(c, C_SAGE, 7, 3, 12, 1); px(c, C_SAGE, 7, 5, 7, 1);
  text(c, s, 6, 9, C_OK, 1);
  if (cursor) text(c, "_", 25, 13, C_ORANGE, 1);
  px(c, C_SCREEN2, 0, 16, 30, 1);
  text(c, ">", 2, 16, C_ALT, 1);
}

#define AT(c, x, y, call) do { cairo_save(c); cairo_translate(c, x, y); call; cairo_restore(c); } while (0)

/** Luz a una hora decimal; cambia por escalones de 1/8 (como lighting.js). */
static void set_light(double h) {
  static const struct { double h; int l; } K[] = {{5.5, 2}, {6.5, 1}, {7.5, 0}, {17.5, 0}, {18.5, 1}, {19.5, 2}};
  from = to = 2; mix = 0;
  for (int i = 1; i < 6; i++) if (h > K[i - 1].h && h <= K[i].h) {
    from = K[i - 1].l; to = K[i].l;
    mix = from == to ? 0 : (int)lround((h - K[i - 1].h) / (K[i].h - K[i - 1].h) * 8);
    if (mix == 8) { from = to; mix = 0; }
  }
}

/** Lo quieto: pared, suelo, cielo y calendario. */
static void draw_still(const struct tm *t) {
  cairo_t *c = cairo_create(still);
  int y0 = oy + ROOM_Y, x0 = ox % TILE - TILE;
  EACH_LIGHT(s, a) for (int x = x0; x < W; x += TILE) {
    blit(c, s->room, 0, 0, TILE, cairo_image_surface_get_height(s->room), x, y0, a);
    for (int y = y0 - TILE; y > -TILE; y -= TILE) blit(c, s->room, 0, 0, TILE, TILE, x, y, a);   // pantallas más altas que el sprite
  }
  // El cielo y la hoja van detrás de la pared, que tiene ahí huecos.
  AT(c, ox + SKY_X, oy + SKY_Y + wall_dy, draw_sky(c, t->tm_hour));
  AT(c, ox + PAGE_X, oy + PAGE_Y + wall_dy, draw_page(c, t));
  EACH_LIGHT(s, a) blit(c, s->wall, 0, 0, 240, 200, ox + WALL_X, oy + WALL_Y + wall_dy, a);
  cairo_destroy(c);
}

// ── El gato: las rutinas de cat.js, grabadas cuadro a cuadro ────────────────
#define ANIM(n) {anim_##n, G_N_ELEMENTS(anim_##n)}
enum { SIT, NAP_IN, SLEEP, NAP_OUT, BELLY_IN, BELLY, BELLY_OUT };
static const Anim ANIMS[] = {ANIM(sit), ANIM(napIn), ANIM(sleep), ANIM(napOut), ANIM(bellyIn), ANIM(bellyLoop), ANIM(bellyOut)};
static const Anim BLINK = ANIM(blink), PEEK = ANIM(peek), NOD = ANIM(nod);
static struct { int mode, k, loops, peek, frame, z; double until, blink, peek_at; } cat;

static double rnd(double a, double b) { return g_random_double_range(a, b); }

static void cat_enter(int mode, double now, gboolean night) {
  cat.mode = mode; cat.k = 0; cat.peek = -1;
  if (mode == SIT) { cat.until = now + (night ? rnd(20, 60) : rnd(90, 240)); cat.blink = now + rnd(3, 7); }
  if (mode == SLEEP) { cat.until = now + 8 * 60; cat.peek_at = now + rnd(40, 120); }
  if (mode == BELLY) cat.loops = g_random_int_range(4, 8);
}

static void cat_tick(double now, gboolean night) {
  static const int after[] = {0, SLEEP, 0, SIT, BELLY, BELLY_OUT, SIT};
  Anim a = ANIMS[cat.mode];
  if (cat.mode == SIT) { if (now >= cat.until) cat_enter(night || rnd(0, 1) < 0.45 ? NAP_IN : BELLY_IN, now, night); }
  else if (cat.mode == SLEEP) { if (now >= cat.until && !night) cat_enter(NAP_OUT, now, night); }
  else if (cat.k >= a.n * (cat.mode == BELLY ? cat.loops : 1)) cat_enter(after[cat.mode], now, night);
  a = ANIMS[cat.mode];
  int k = cat.k++;
  cat.z = -1;
  if (cat.mode == SIT && music.playing) a = NOD;          // cabecea al compás
  if (cat.mode == SIT && now >= cat.blink) { a = BLINK; cat.blink = now + rnd(3, 7); }
  if (cat.mode == SLEEP) {
    // De noche, de tanto en tanto, alza una oreja y abre un ojo.
    if (night && cat.peek < 0 && now >= cat.peek_at) cat.peek = 0;
    if (cat.peek < 8 || cat.peek > 23) cat.z = k % 24;      // con el ojo abierto no ronca
    if (cat.peek >= 0) {
      a = PEEK; k = cat.peek;
      if (++cat.peek >= PEEK.n) { cat.peek = -1; cat.peek_at = now + rnd(40, 120); }
    }
  }
  cat.frame = a.f[k % a.n];
}

/** El tocadiscos: baja el brazo y gira mientras suena música. */
static int deck_tick(void) {
  static int arm, angle;
  int n = G_N_ELEMENTS(anim_arm);
  if (!music.playing) { arm = MAX(0, arm - 1); angle = 0; }
  else if (arm < n) arm++;
  else angle = (angle + 1) % G_N_ELEMENTS(anim_spin);
  return arm == n ? anim_spin[angle] : anim_arm[arm];
}

static int deck;

/** Un paso completo en `frame`. */
static void draw_frame(const struct tm *t, gboolean cursor) {
  cairo_t *c = cairo_create(frame);
  cairo_set_source_surface(c, still, 0, 0);
  cairo_paint(c);
  AT(c, ox + CRT_X, oy + CRT_Y, draw_crt(c, t, cursor));
  const short *d = DECK_FRAMES[deck], *f = CAT_FRAMES[cat.frame];
  EACH_LIGHT(s, a) blit(c, s->desk, 0, 0, 240, 180, ox + DESK_X, oy + DESK_Y, a);
  EACH_LIGHT(s, a) blit(c, s->deck, d[0], d[1], d[2], d[3], ox + d[4], oy + d[5], a);
  EACH_LIGHT(s, a) blit(c, s->cat, f[0], f[1], f[2], f[3], ox + f[4], oy + f[5], a);
  for (int i = 0; i < 2 && cat.z >= 0; i++) {
    int k = (cat.z + i * 12) % 24, x = ox + Z_AT[i][0] + (k >> 3), y = oy + Z_AT[i][1] - (k >> 1);
    px(c, C_CREAM, x - 2, y - 2, 5, 1);
    for (int j = 1; j <= 3; j++) px(c, C_CREAM, x + 2 - j, y - 2 + j, 1, 1);
    px(c, C_CREAM, x - 2, y + 2, 5, 1);
  }
  cairo_destroy(c);
}

/** Pide repintar solo el rectángulo que cambió respecto al paso anterior. */
static void damage(void) {
  cairo_surface_flush(frame);
  int stride = cairo_image_surface_get_stride(frame), x0 = W, x1 = -1, y0 = H, y1 = -1;
  unsigned char *a = cairo_image_surface_get_data(frame), *b = cairo_image_surface_get_data(before);
  for (int y = 0; y < H; y++) {
    uint32_t *p = (uint32_t *)(a + y * stride), *q = (uint32_t *)(b + y * stride);
    if (!memcmp(p, q, W * 4)) continue;
    y0 = MIN(y0, y); y1 = y;
    for (int x = 0; x < x0; x++) if (p[x] != q[x]) x0 = x;
    for (int x = W - 1; x > x1; x--) if (p[x] != q[x]) x1 = x;
    memcpy(q, p, W * 4);
  }
  cairo_surface_mark_dirty(before);
  if (y1 >= 0) gtk_widget_queue_draw_area(area, x0 * u, y0 * u, (x1 - x0 + 1) * u, (y1 - y0 + 1) * u);
}

// ── Iconos ──────────────────────────────────────────────────────────────────
static GPtrArray *icons;
static cairo_surface_t **looks;               // dos por icono: normal y resaltado
static char *slots_file;
static GdkRectangle room_for;                 // zona sin paneles, en píxeles de la ventana
static int cell_w, cell_h, cols, rows;
static int hover = -1, selected = -1, dragging = -1;
static double press_x, press_y, drag_x, drag_y;
static gboolean moved;

static void metrics(void) {
  cell_w = MAX(24 * u + 8 * u, 96);
  cell_h = 24 * u + 2 * u + 2 * 16 + 4 * u;
  cols = MAX(1, room_for.width / cell_w);
  rows = MAX(1, room_for.height / cell_h);
}

/** Los widgets van en la misma lista; una «/» no puede salir en un nombre de archivo. */
static const char *WIDGET[] = {"/music", "/sys"};
static gboolean is_widget(const DeskIcon *it) { return it->id[0] == '/'; }
static int widget_index(WidgetKind k) {
  for (guint i = 0; i < icons->len; i++) if (!strcmp(((DeskIcon *)icons->pdata[i])->id, WIDGET[k])) return i;
  return -1;
}

static int icon_in(int x, int y) {
  for (guint i = 0; i < icons->len; i++) {
    DeskIcon *it = icons->pdata[i];
    if (it->x >= 0 && x >= it->x && x < it->x + it->w && it->y == y) return i;
  }
  return -1;
}

/** ¿Caben `w` huecos libres en (x, y)? Lo que ocupe `self` no cuenta. */
static gboolean fits(int x, int y, int w, int self) {
  if (x < 0 || y < 0 || x + w > cols || y >= rows) return FALSE;
  for (int i = 0; i < w; i++) { int o = icon_in(x + i, y); if (o >= 0 && o != self) return FALSE; }
  return TRUE;
}

/** Da hueco a los que no tienen: los iconos, por columnas desde la izquierda; los widgets, desde la derecha. */
static void place_icons(void) {
  for (guint i = 0; i < icons->len; i++) {
    DeskIcon *it = icons->pdata[i];
    int x = it->x, y = it->y;
    it->x = it->y = -1;                       // los siguientes aún no cuentan: gana el primero
    for (guint j = i + 1; j < icons->len; j++) ((DeskIcon *)icons->pdata[j])->x -= 1000;
    if (fits(x, y, it->w, -1)) { it->x = x; it->y = y; }
    for (guint j = i + 1; j < icons->len; j++) ((DeskIcon *)icons->pdata[j])->x += 1000;
  }
  for (int pass = 1; pass >= 0; pass--) for (guint i = 0; i < icons->len; i++) {
    DeskIcon *it = icons->pdata[i];
    if (it->x >= 0 || is_widget(it) != pass) continue;
    for (int s = 0; s < cols * rows && it->x < 0; s++) {
      int x = pass ? cols - it->w - s / rows : s / rows;
      if (fits(x, s % rows, it->w, -1)) { it->x = x; it->y = s % rows; }
    }                                         // si no cabe, queda sin hueco y no se ve
  }
}

static void ink(cairo_t *c, uint32_t v) { cairo_set_source_rgb(c, (v >> 16 & 255) / 255.0, (v >> 8 & 255) / 255.0, (v & 255) / 255.0); }

/** Texto en VT323 sin suavizar, recortado a `lines` renglones de `width` píxeles. */
static PangoLayout *term_text(const char *str, int width, int lines, PangoAlignment align) {
  PangoLayout *l = gtk_widget_create_pango_layout(area, str);
  PangoFontDescription *fd = pango_font_description_from_string("VT323");
  pango_font_description_set_absolute_size(fd, 16 * PANGO_SCALE);
  pango_layout_set_font_description(l, fd);
  pango_font_description_free(fd);
  cairo_font_options_t *fo = cairo_font_options_create();
  cairo_font_options_set_antialias(fo, CAIRO_ANTIALIAS_NONE);
  pango_cairo_context_set_font_options(pango_layout_get_context(l), fo);
  pango_layout_context_changed(l);
  cairo_font_options_destroy(fo);
  pango_layout_set_width(l, width * PANGO_SCALE);
  pango_layout_set_height(l, -lines);
  pango_layout_set_wrap(l, PANGO_WRAP_WORD_CHAR);
  pango_layout_set_ellipsize(l, PANGO_ELLIPSIZE_END);
  pango_layout_set_alignment(l, align);
  return l;
}

// Widgets: un panel de borde escalonado, como los de la versión web.
enum { PAD = 10, BUTTON = 24, BUTTONS_X = 24 * 2 + 2 * PAD };   // en píxeles de pantalla

static void rect(cairo_t *c, uint32_t v, double x, double y, double w, double h) { ink(c, v); cairo_rectangle(c, x, y, w, h); cairo_fill(c); }

static void line(cairo_t *c, const char *str, uint32_t v, int x, int y, int w, PangoAlignment a) {
  PangoLayout *l = term_text(str, w, 1, a);
  ink(c, v);
  cairo_move_to(c, x, y);
  pango_cairo_show_layout(c, l);
  g_object_unref(l);
}

/** Dibujo de 1 bit: una fila por cadena. */
static void bits(cairo_t *c, const char *const *rows_, int n, uint32_t v, int x, int y, int k) {
  for (int j = 0; j < n; j++) for (int i = 0; rows_[j][i]; i++) if (rows_[j][i] == '1') rect(c, v, x + i * k, y + j * k, k, k);
}

static int buttons_y(void) { return cell_h - 4 * u - PAD - 14; }

static cairo_surface_t *widget_look(DeskIcon *it, gboolean lit) {
  int w = cell_w * it->w, h = cell_h - 4 * u;
  uint32_t fg = theme ? 0x0f172b : 0xf9e6c6, muted = theme ? 0x737373 : 0x9c9e8f, accent = theme ? 0xf97316 : 0xf1a449;
  uint32_t panel = theme ? 0xffffff : 0x0b0b0b, off = theme ? 0xd4d4d4 : 0x2e2e2e, edge = lit ? accent : off;
  cairo_surface_t *s = cairo_image_surface_create(CAIRO_FORMAT_ARGB32, w, cell_h);
  cairo_t *c = cairo_create(s);
  cairo_set_antialias(c, CAIRO_ANTIALIAS_NONE);
  rect(c, edge, 2 + u, 0, w - 4 - 2 * u, h);
  rect(c, edge, 2, u, w - 4, h - 2 * u);
  rect(c, panel, 2 + u, u, w - 4 - 2 * u, h - 2 * u);
  if (!strcmp(it->id, WIDGET[W_MUSIC])) {
    static const char *NOTE[] = {"01111", "01111", "01001", "01001", "11011", "11011"};
    static const char *PREV[] = {"1000100", "1001100", "1011100", "1111100", "1011100", "1001100", "1000100"};
    static const char *NEXT[] = {"1000100", "1100100", "1110100", "1111100", "1110100", "1100100", "1000100"};
    static const char *PLAY[] = {"1100000", "1111000", "1111110", "1111111", "1111110", "1111000", "1100000"};
    static const char *STOP[] = {"1100110", "1100110", "1100110", "1100110", "1100110", "1100110", "1100110"};
    int ay = (h - 48) / 2;
    rect(c, off, PAD, ay, 48, 48);
    if (music.art) {
      cairo_save(c);
      cairo_translate(c, PAD, ay);
      cairo_scale(c, 2, 2);
      gdk_cairo_set_source_pixbuf(c, music.art, 0, 0);
      cairo_pattern_set_filter(cairo_get_source(c), CAIRO_FILTER_NEAREST);
      cairo_paint(c);
      cairo_restore(c);
    } else bits(c, NOTE, 6, muted, PAD + 14, ay + 12, 4);
    int x = BUTTONS_X, tw = w - x - PAD;
    if (!music.player) line(c, "Sin música", muted, x, h / 2 - 8, tw, PANGO_ALIGN_LEFT);
    else {
      line(c, music.title && *music.title ? music.title : "Sin título", fg, x, PAD - 2, tw, PANGO_ALIGN_LEFT);
      if (music.artist) line(c, music.artist, muted, x, PAD + 14, tw, PANGO_ALIGN_LEFT);
      int y = buttons_y();
      bits(c, PREV, 7, accent, x, y, 2);
      bits(c, music.playing ? STOP : PLAY, 7, accent, x + BUTTON + 8, y, 2);
      bits(c, NEXT, 7, accent, x + 2 * (BUTTON + 8), y, 2);
    }
  } else {
    char t[32];
    int bw = w - 2 * PAD, n = G_N_ELEMENTS(load.hist), step_w = bw / n, gh = h - 2 * PAD - 44;
    double mem = load.mem_total ? load.mem_used / load.mem_total : 0;
    line(c, "CPU", muted, PAD, PAD - 4, bw, PANGO_ALIGN_LEFT);
    g_snprintf(t, sizeof t, "%.0f %%", load.cpu);
    line(c, t, load.cpu >= 90 ? 0xff5f57 : fg, PAD, PAD - 4, bw, PANGO_ALIGN_RIGHT);
    // Historial de CPU en barras; debajo, la memoria en 16 bloques.
    int gx = PAD + (bw - step_w * n) / 2, gy = PAD + 14;
    for (int i = 0; i < n; i++) {
      int v = MAX(2, (int)(gh * load.hist[i] / 100) / 2 * 2);
      rect(c, load.hist[i] >= 90 ? 0xff5f57 : theme ? 0x4d9a2a : 0x7cfb4c, gx + i * step_w, gy + gh - v, step_w - 1, v);
    }
    line(c, "RAM", muted, PAD, h - PAD - 24, bw, PANGO_ALIGN_LEFT);
    g_snprintf(t, sizeof t, "%.1f / %.1f GB", load.mem_used, load.mem_total);
    line(c, t, mem >= 0.9 ? 0xff5f57 : fg, PAD, h - PAD - 24, bw, PANGO_ALIGN_RIGHT);
    int cell = bw / 16, mx = PAD + (bw - cell * 16) / 2;
    for (int i = 0; i < 16; i++) rect(c, i < mem * 16 ? (mem >= 0.9 ? 0xff5f57 : accent) : off, mx + i * cell, h - PAD - 5, cell - 2, 6);
  }
  cairo_destroy(c);
  return s;
}

static cairo_surface_t *look(DeskIcon *it, gboolean lit) {
  if (is_widget(it)) return widget_look(it, lit);
  cairo_surface_t *s = cairo_image_surface_create(CAIRO_FORMAT_ARGB32, cell_w, cell_h);
  cairo_t *c = cairo_create(s);
  cairo_set_antialias(c, CAIRO_ANTIALIAS_NONE);
  int g = it->grid, k = MAX(1, (24 * u + g / 2) / g);
  int x0 = (cell_w - g * k) / 2, y0 = (24 * u - g * k) / 2 + (lit ? 0 : u);   // resaltado, salta un píxel
  #define FULL(x, y) ((x) >= 0 && (y) >= 0 && (x) < g && (y) < g && it->art[(y) * g + (x)])
  for (int y = 0; y < g; y++) for (int x = 0; x < g; x++) {
    uint32_t v = it->art[y * g + x];
    // Los del tema PixelDesk (16 celdas) ya traen su contorno.
    if (!v && (lit || g > 16) && (FULL(x - 1, y) || FULL(x + 1, y) || FULL(x, y - 1) || FULL(x, y + 1))) v = lit ? COLORS[0][C_ORANGE] : 0xff483025;
    if (!v) continue;
    rect(c, v, x0 + x * k, y0 + y * k, k, k);
  }
  #undef FULL
  // Nombre: dos renglones con borde duro, para que se lea sobre cualquier fondo.
  PangoLayout *l = term_text(it->name, cell_w - 4, 2, PANGO_ALIGN_CENTER);
  int ty = 26 * u;
  if (theme) cairo_set_source_rgb(c, 1, 1, 1); else cairo_set_source_rgb(c, 0, 0, 0);
  for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) if (dx || dy) {
    cairo_move_to(c, 2 + dx, ty + dy);
    pango_cairo_show_layout(c, l);
  }
  ink(c, lit ? (theme ? 0xf97316 : 0xf1a449) : theme ? 0x0f172b : 0xf9e6c6);
  cairo_move_to(c, 2, ty);
  pango_cairo_show_layout(c, l);
  g_object_unref(l);
  cairo_destroy(c);
  return s;
}

static void drop_looks(void) {
  for (guint i = 0; looks && i < icons->len * 2; i++) if (looks[i]) cairo_surface_destroy(looks[i]);
  g_clear_pointer(&looks, g_free);
}

static void layout_icons(void) {
  drop_looks();
  metrics();
  place_icons();
  looks = g_new0(cairo_surface_t *, icons->len * 2 + 1);
  gtk_widget_queue_draw(area);
}

static char *data_file(const char *name) { return g_build_filename(g_get_user_data_dir(), "pixel-desk", name, NULL); }

// Qué widgets se ven: una palabra por widget en el archivo; si no existe, todos.
static gboolean widget_on[W_COUNT] = {TRUE, TRUE};
static void widgets_file(gboolean save) {
  char *f = data_file("widgets-mini"), *txt = NULL;
  if (save) {
    txt = g_strdup_printf("%s %s\n", widget_on[W_MUSIC] ? "music" : "", widget_on[W_SYS] ? "sys" : "");
    char *dir = g_path_get_dirname(f);
    g_mkdir_with_parents(dir, 0755);
    g_file_set_contents(f, txt, -1, NULL);
    g_free(dir);
  } else if (g_file_get_contents(f, &txt, NULL, NULL)) {
    for (int k = 0; k < W_COUNT; k++) widget_on[k] = strstr(txt, WIDGET[k] + 1) != NULL;
  }
  g_free(txt); g_free(f);
}

static void read_icons(void) {
  if (icons) g_ptr_array_unref(icons);
  icons = desk_icons_load(slots_file);
  GKeyFile *saved = g_key_file_new();
  g_key_file_load_from_file(saved, slots_file, 0, NULL);
  for (int k = 0; k < W_COUNT; k++) {
    if (!widget_on[k]) continue;
    DeskIcon *it = g_new0(DeskIcon, 1);
    it->id = g_strdup(WIDGET[k]);
    it->w = 2;
    if (!desk_slot(saved, it->id, &it->x, &it->y)) it->x = it->y = -1;
    g_ptr_array_insert(icons, 0, it);           // delante: si dos quieren un hueco, gana el widget
  }
  g_key_file_free(saved);
}

static void load_icons(void) {
  drop_looks();
  read_icons();
  hover = selected = dragging = -1;
  layout_icons();
}

static void cell_rect(int i, GdkRectangle *r) {
  DeskIcon *it = icons->pdata[i];
  *r = (GdkRectangle){room_for.x + it->x * cell_w, room_for.y + it->y * cell_h, cell_w * it->w, cell_h};
}

static void redraw_icon(int i) {
  if (i < 0) return;
  GdkRectangle r;
  cell_rect(i, &r);
  gtk_widget_queue_draw_area(area, r.x, r.y, r.width, r.height);
}

/** Lo que muestra un widget cambió. */
static void refresh_widget(WidgetKind k) {
  int i = icons && looks ? widget_index(k) : -1;
  if (i < 0) return;
  for (int j = 0; j < 2; j++) g_clear_pointer(&looks[i * 2 + j], cairo_surface_destroy);
  redraw_icon(i);
}
static void on_music(void) { refresh_widget(W_MUSIC); }

/** Botón del widget de música bajo el puntero, o NULL. */
static const char *music_button(int i, double x, double y) {
  static const char *METHOD[] = {"Previous", "PlayPause", "Next"};
  if (i < 0 || i != widget_index(W_MUSIC) || !music.player) return NULL;
  GdkRectangle r;
  cell_rect(i, &r);
  int b = (int)floor((x - r.x - BUTTONS_X + 6) / (BUTTON + 8));
  return y >= r.y + buttons_y() - 6 && y < r.y + buttons_y() + 22 && b >= 0 && b < 3 ? METHOD[b] : NULL;
}

static int icon_at(double x, double y) {
  for (guint i = 0; i < icons->len; i++) {
    GdkRectangle r;
    cell_rect(i, &r);
    if (((DeskIcon *)icons->pdata[i])->x < 0) continue;
    if (is_widget(icons->pdata[i])) {
      if (x >= r.x && x < r.x + r.width && y >= r.y && y < r.y + r.height - 4 * u) return i;
      continue;
    }
    // Solo la figura y su nombre, no los márgenes de la celda.
    if (x >= r.x + 4 * u && x < r.x + r.width - 4 * u && y >= r.y && y < r.y + 26 * u + 24) return i;
  }
  return -1;
}

static void highlight(int *which, int i) {
  if (*which == i) return;
  redraw_icon(*which);
  *which = i;
  redraw_icon(i);
}

static void open_icon(int i) {
  if (i < 0) return;
  if (is_widget(icons->pdata[i])) {
    if (i == widget_index(W_MUSIC)) music_command("PlayPause");
    return;
  }
  char *id = g_strdup(((DeskIcon *)icons->pdata[i])->id);   // el diálogo puede recargar la lista
  desk_icon_open(id, GTK_WINDOW(win));
  g_free(id);
}

// ── Ventana ─────────────────────────────────────────────────────────────────
static int last_min = -1, last_cursor = -1, last_frame = -1, last_z = -2, last_deck = -1;

static struct tm clock_now(void) {
  time_t s = time(NULL);
  struct tm t;
  localtime_r(&s, &t);
  if (force_hour >= 0) { t.tm_hour = (int)force_hour; t.tm_min = (int)((force_hour - t.tm_hour) * 60); }
  return t;
}

static void step(void) {
  struct tm t = clock_now();
  gboolean night = t.tm_hour >= 22 || t.tm_hour < 7;
  cat_tick(g_get_monotonic_time() / 1e6, night);
  deck = deck_tick();
  int minute = t.tm_yday * 1440 + t.tm_hour * 60 + t.tm_min, cursor = t.tm_sec % 2 == 0;
  if (minute != last_min) {
    set_light(t.tm_hour + t.tm_min / 60.0);
    draw_still(&t);
    drop_unused();
  } else if (cursor == last_cursor && cat.frame == last_frame && cat.z == last_z && deck == last_deck) return;
  last_min = minute; last_cursor = cursor; last_frame = cat.frame; last_z = cat.z; last_deck = deck;
  draw_frame(&t, cursor);
  damage();
}

static GdkMonitor *main_monitor(void) {
  GdkDisplay *d = gdk_display_get_default();
  GdkMonitor *m = gdk_display_get_primary_monitor(d);
  return m ? m : gdk_display_get_monitor(d, 0);
}

static void resize(int w, int h) {
  u = force_u ? force_u : MAX(1, MIN(w / 176, h / 320));
  W = (w + u - 1) / u; H = (h + u - 1) / u;
  ox = W / 2;
  oy = H - 156 + MAX(0, 400 - H) / 3;
  wall_dy = (400 - H) / 2 + 8;
  cairo_surface_t **s[] = {&still, &frame, &before};
  for (int i = 0; i < 3; i++) {
    if (*s[i]) cairo_surface_destroy(*s[i]);
    *s[i] = cairo_image_surface_create(CAIRO_FORMAT_RGB24, W, H);
  }
  last_min = -1;
  room_for = (GdkRectangle){0, 0, w, h};
  if (desktop_mode && main_monitor()) {
    GdkMonitor *m = main_monitor();
    GdkRectangle g, wa;
    gdk_monitor_get_geometry(m, &g);
    gdk_monitor_get_workarea(m, &wa);
    room_for = (GdkRectangle){wa.x - g.x, wa.y - g.y, wa.width, wa.height};
  }
  room_for.x += 2 * u; room_for.y += 2 * u; room_for.width -= 4 * u; room_for.height -= 4 * u;
  layout_icons();
  step();
}

static void on_size(GtkWidget *w, GdkRectangle *a, gpointer d) {
  (void)w; (void)d;
  static int pw, ph;
  if (a->width == pw && a->height == ph) return;
  pw = a->width; ph = a->height;
  resize(pw, ph);
}

static void on_workarea(GObject *o, GParamSpec *p, gpointer d) {
  (void)o; (void)p; (void)d;
  if (frame) resize(gtk_widget_get_allocated_width(area), gtk_widget_get_allocated_height(area));
}

static gboolean on_draw(GtkWidget *w, cairo_t *c, gpointer d) {
  (void)w; (void)d;
  if (!frame) return FALSE;
  cairo_save(c);
  cairo_scale(c, u, u);
  cairo_set_source_surface(c, frame, 0, 0);
  cairo_pattern_set_filter(cairo_get_source(c), CAIRO_FILTER_NEAREST);
  cairo_set_operator(c, CAIRO_OPERATOR_SOURCE);
  cairo_paint(c);
  cairo_restore(c);
  GdkRectangle clip, r, hit;
  if (!gdk_cairo_get_clip_rectangle(c, &clip)) return FALSE;
  for (guint i = 0; i < icons->len; i++) {
    if (((DeskIcon *)icons->pdata[i])->x < 0) continue;
    cell_rect(i, &r);
    gboolean drag = (int)i == dragging && moved, lit = drag || (int)i == hover || (int)i == selected;
    if (drag) { r.x += drag_x - press_x; r.y += drag_y - press_y; }
    if (!gdk_rectangle_intersect(&clip, &r, &hit)) continue;
    cairo_surface_t **s = &looks[i * 2 + lit];
    if (!*s) *s = look(icons->pdata[i], lit);
    cairo_set_source_surface(c, *s, r.x, r.y);
    cairo_paint(c);
  }
  return FALSE;
}

/** ¿La ventana activa tapa entera la zona útil? Entonces no hay nada que animar. */
static gboolean covered(void) {
  Display *dpy = GDK_DISPLAY_XDISPLAY(gdk_display_get_default());
  static Atom active;
  if (!active) active = XInternAtom(dpy, "_NET_ACTIVE_WINDOW", False);
  Window self = GDK_WINDOW_XID(gtk_widget_get_window(win)), root = DefaultRootWindow(dpy), other = 0, child;
  Atom type; int fmt; unsigned long n, left; unsigned char *data = NULL;
  gboolean yes = FALSE;
  gdk_x11_display_error_trap_push(gdk_display_get_default());
  if (XGetWindowProperty(dpy, root, active, 0, 1, False, XA_WINDOW, &type, &fmt, &n, &left, &data) == Success && data && n == 1) other = *(Window *)data;
  if (data) XFree(data);
  XWindowAttributes a, me;
  int x, y, mx, my;
  if (other && other != self && !stack_is_desktop(dpy, other) && XGetWindowAttributes(dpy, other, &a) && a.map_state == IsViewable && XGetWindowAttributes(dpy, self, &me)
      && XTranslateCoordinates(dpy, other, root, 0, 0, &x, &y, &child) && XTranslateCoordinates(dpy, self, root, 0, 0, &mx, &my, &child)) {
    int slack = 40;                             // la barra de título del marco no es de la ventana
    yes = x <= mx + room_for.x && y <= my + room_for.y + slack
       && x + a.width >= mx + room_for.x + room_for.width && y + a.height >= my + room_for.y + room_for.height - slack / 4;
  }
  gdk_x11_display_error_trap_pop_ignored(gdk_display_get_default());
  return yes;
}

static gboolean on_step(gpointer d) {
  (void)d;
  static int n;
  static gboolean hidden;
  if (desktop_mode && n++ % FPS == 0) hidden = covered();
  if (frame && !hidden) {
    step();
    static int s;
    if (widget_on[W_SYS] && s++ % (2 * FPS) == 0) { load_sample(); refresh_widget(W_SYS); }
  }
  return G_SOURCE_CONTINUE;
}

static void set_cursor(int i) {
  GdkCursor *c = i < 0 ? NULL : gdk_cursor_new_from_name(gdk_display_get_default(), "pointer");
  gdk_window_set_cursor(gtk_widget_get_window(area), c);
  g_clear_object(&c);
}

static gboolean on_motion(GtkWidget *w, GdkEventMotion *e, gpointer d) {
  (void)w; (void)d;
  if (dragging >= 0) {
    if (!moved && !gtk_drag_check_threshold(area, press_x, press_y, e->x, e->y)) return TRUE;
    GdkRectangle r;
    cell_rect(dragging, &r);
    if (!moved) redraw_icon(dragging);
    else gtk_widget_queue_draw_area(area, r.x + drag_x - press_x - 1, r.y + drag_y - press_y - 1, r.width + 2, r.height + 2);
    moved = TRUE; drag_x = e->x; drag_y = e->y;
    gtk_widget_queue_draw_area(area, r.x + drag_x - press_x - 1, r.y + drag_y - press_y - 1, r.width + 2, r.height + 2);
    return TRUE;
  }
  int i = icon_at(e->x, e->y);
  if (i != hover) { highlight(&hover, i); set_cursor(i); }
  return TRUE;
}

static gboolean on_leave(GtkWidget *w, GdkEventCrossing *e, gpointer d) {
  (void)w; (void)e; (void)d;
  if (dragging < 0) highlight(&hover, -1);
  return FALSE;
}

static void menu_open(GtkMenuItem *m, gpointer d) { (void)m; (void)d; open_icon(selected); }
static void trash_icon(int i) {
  if (i < 0 || is_widget(icons->pdata[i])) return;
  char *id = g_strdup(((DeskIcon *)icons->pdata[i])->id);      // la lista puede recargarse con el diálogo abierto
  desk_icon_trash(id, GTK_WINDOW(win));
  g_free(id);
}
static void menu_trash(GtkMenuItem *m, gpointer d) { (void)m; (void)d; trash_icon(selected); }
static void menu_folder(GtkMenuItem *m, gpointer d) {
  (void)m; (void)d;
  char *uri = desk_dir() ? g_filename_to_uri(desk_dir(), NULL, NULL) : NULL;
  GError *err = NULL;
  if (uri && !gtk_show_uri_on_window(GTK_WINDOW(win), uri, GDK_CURRENT_TIME, &err)) { g_printerr("%s\n", err->message); g_error_free(err); }
  g_free(uri);
}
static void menu_sort(GtkMenuItem *m, gpointer d) {
  (void)m; (void)d;
  for (guint i = 0; i < icons->len; i++) if (!is_widget(icons->pdata[i])) ((DeskIcon *)icons->pdata[i])->x = -1;
  layout_icons();
  desk_icons_save(icons, slots_file);
}
// ── Tema claro u oscuro ─────────────────────────────────────────────────────
typedef enum { AUTO, DARK_ONLY, LIGHT_ONLY } ThemeMode;
static const char *MODES[] = {"auto", "dark", "light"};
static ThemeMode theme_mode;
static GSettings *desktop_conf;   // org.gnome.desktop.interface, si tiene color-scheme

static char *lxqt_conf(void) {
  const char *de = g_getenv("XDG_CURRENT_DESKTOP");
  return de && strstr(de, "LXQt") ? g_build_filename(g_get_user_config_dir(), "lxqt", "lxqt.conf", NULL) : NULL;
}

/** ¿El sistema usa colores claros? Decide el fondo de las ventanas. */
static gboolean system_light(void) {
  GdkRGBA bg;
  gboolean found = FALSE;
  // LXQt: la paleta de sus aplicaciones Qt.
  char *path = lxqt_conf(), *text = NULL;
  if (path && g_file_get_contents(path, &text, NULL, NULL)) {
    char **lines = g_strsplit(text, "\n", -1);
    for (char **l = lines; *l; l++)
      if (g_str_has_prefix(*l, "window_color=")) found = gdk_rgba_parse(&bg, g_strstrip(*l + strlen("window_color=")));
    g_strfreev(lines);
  }
  g_free(text); g_free(path);
  if (!found && desktop_conf) {
    char *cs = g_settings_get_string(desktop_conf, "color-scheme");
    int v = !strcmp(cs, "prefer-dark") ? 0 : !strcmp(cs, "prefer-light") ? 1 : -1;
    g_free(cs);
    if (v >= 0) return v;
  }
  if (!found) found = gtk_style_context_lookup_color(gtk_widget_get_style_context(win), "theme_bg_color", &bg);
  return !found || 0.299 * bg.red + 0.587 * bg.green + 0.114 * bg.blue > 0.5;
}

static void apply_theme(void) {
  int t = theme_mode == AUTO ? system_light() : theme_mode == LIGHT_ONLY;
  if (t == theme) return;
  theme = t;
  if (!frame) return;   // aún sin mostrar
  last_min = -1;
  layout_icons();
  step();
}

static guint theme_id;
static gboolean on_theme_wait(gpointer d) { (void)d; theme_id = 0; apply_theme(); return G_SOURCE_REMOVE; }
static void system_changed(void) {   // un cambio de tema da varios avisos seguidos
  if (theme_id) g_source_remove(theme_id);
  theme_id = g_timeout_add(300, on_theme_wait, NULL);
}

static void watch_system(void) {
  GSettingsSchemaSource *src = g_settings_schema_source_get_default();
  GSettingsSchema *sch = src ? g_settings_schema_source_lookup(src, "org.gnome.desktop.interface", TRUE) : NULL;
  if (sch && g_settings_schema_has_key(sch, "color-scheme")) {
    desktop_conf = g_settings_new("org.gnome.desktop.interface");
    g_signal_connect(desktop_conf, "changed::color-scheme", G_CALLBACK(system_changed), NULL);
  }
  if (sch) g_settings_schema_unref(sch);
  g_signal_connect(gtk_settings_get_default(), "notify::gtk-theme-name", G_CALLBACK(system_changed), NULL);
  g_signal_connect(gtk_settings_get_default(), "notify::gtk-application-prefer-dark-theme", G_CALLBACK(system_changed), NULL);
  char *path = lxqt_conf();
  if (!path) return;
  GFile *f = g_file_new_for_path(path);
  GFileMonitor *mon = g_file_monitor_file(f, G_FILE_MONITOR_NONE, NULL, NULL);   // vive lo que el programa
  if (mon) g_signal_connect(mon, "changed", G_CALLBACK(system_changed), NULL);
  g_object_unref(f); g_free(path);
}

static gboolean parse_mode(const char *name) {
  for (int i = 0; i < 3; i++) if (name && g_str_has_prefix(name, MODES[i])) { theme_mode = i; return TRUE; }
  return FALSE;
}

static void menu_theme(GtkMenuItem *m, gpointer d) {
  if (!gtk_check_menu_item_get_active(GTK_CHECK_MENU_ITEM(m))) return;   // el que se desmarca
  theme_mode = GPOINTER_TO_INT(d);
  char *f = data_file("theme-mini"), *dir = g_path_get_dirname(f);
  g_mkdir_with_parents(dir, 0755);
  g_file_set_contents(f, MODES[theme_mode], -1, NULL);
  g_free(f); g_free(dir);
  apply_theme();
}

static void add_themes(GtkWidget *menu) {
  static const char *LABELS[] = {"Según el sistema", "Oscuro", "Claro"};
  GtkWidget *it = gtk_menu_item_new_with_label("Tema"), *sub = gtk_menu_new();
  GSList *group = NULL;
  for (int i = 0; i < 3; i++) {
    GtkWidget *o = gtk_radio_menu_item_new_with_label(group, LABELS[i]);
    group = gtk_radio_menu_item_get_group(GTK_RADIO_MENU_ITEM(o));
    gtk_check_menu_item_set_active(GTK_CHECK_MENU_ITEM(o), i == (int)theme_mode);
    gtk_menu_shell_append(GTK_MENU_SHELL(sub), o);
    g_object_set_data(G_OBJECT(o), "modo", GINT_TO_POINTER(i));
  }
  // Se conectan al final: marcar el actual no debe contar como elegirlo.
  for (GSList *l = group; l; l = l->next) g_signal_connect(l->data, "activate", G_CALLBACK(menu_theme), g_object_get_data(l->data, "modo"));
  gtk_menu_item_set_submenu(GTK_MENU_ITEM(it), sub);
  gtk_menu_shell_append(GTK_MENU_SHELL(menu), it);
}

static void menu_widget(GtkMenuItem *m, gpointer d) {
  (void)m;
  int k = GPOINTER_TO_INT(d);
  widget_on[k] = !widget_on[k];
  widgets_file(TRUE);
  load_icons();
}

static void add_toggle(GtkWidget *menu, const char *label, WidgetKind k) {
  GtkWidget *it = gtk_check_menu_item_new_with_label(label);
  gtk_check_menu_item_set_active(GTK_CHECK_MENU_ITEM(it), widget_on[k]);
  g_signal_connect(it, "activate", G_CALLBACK(menu_widget), GINT_TO_POINTER(k));
  gtk_menu_shell_append(GTK_MENU_SHELL(menu), it);
}

// ── Gato ────────────────────────────────────────────────────────────────────
/** Tira los atlas ya pintados para que se rehagan con el gato nuevo. */
static void new_cat(void) {
  for (int t = 0; t < 2; t++) for (int l = 0; l < 3; l++) if (loaded[t][l].room) {
    cairo_surface_destroy(loaded[t][l].cat);
    int keep = theme;
    theme = t;
    loaded[t][l].cat = cat_png(l);
    theme = keep;
  }
  last_frame = -1;
}

static void menu_cat(GtkMenuItem *m, gpointer d) {
  if (!gtk_check_menu_item_get_active(GTK_CHECK_MENU_ITEM(m))) return;
  char *f = data_file("cat.json");
  if (look_preset(GPOINTER_TO_INT(d), f)) new_cat();
  g_free(f);
}

static void menu_cat_file(GtkMenuItem *m, gpointer d) {
  (void)m; (void)d;
  GtkWidget *c = gtk_file_chooser_dialog_new("Elige tu gato", GTK_WINDOW(win), GTK_FILE_CHOOSER_ACTION_OPEN,
    "Cancelar", GTK_RESPONSE_CANCEL, "Abrir", GTK_RESPONSE_ACCEPT, NULL);
  GtkFileFilter *t = gtk_file_filter_new();
  gtk_file_filter_set_name(t, "Gatos de Pixel Desk (.json, .html)");
  gtk_file_filter_add_pattern(t, "*.json");
  gtk_file_filter_add_pattern(t, "*.html");
  gtk_file_chooser_add_filter(GTK_FILE_CHOOSER(c), t);
  const char *dir = g_get_user_special_dir(G_USER_DIRECTORY_DOWNLOAD);
  if (dir) gtk_file_chooser_set_current_folder(GTK_FILE_CHOOSER(c), dir);
  char *from = gtk_dialog_run(GTK_DIALOG(c)) == GTK_RESPONSE_ACCEPT ? gtk_file_chooser_get_filename(GTK_FILE_CHOOSER(c)) : NULL, *f = data_file("cat.json");
  gtk_widget_destroy(c);
  if (from && look_import(from, f)) new_cat();
  else if (from) {
    GtkWidget *e = gtk_message_dialog_new(GTK_WINDOW(win), GTK_DIALOG_MODAL, GTK_MESSAGE_ERROR, GTK_BUTTONS_CLOSE, "Ese archivo no trae un gato de Pixel Desk");
    gtk_dialog_run(GTK_DIALOG(e));
    gtk_widget_destroy(e);
  }
  g_free(from); g_free(f);
}

static void menu_cat_web(GtkMenuItem *m, gpointer d) {
  (void)m; (void)d;
  GError *err = NULL;
  if (!gtk_show_uri_on_window(GTK_WINDOW(win), "https://xeland314.github.io/pixel-desk/", GDK_CURRENT_TIME, &err)) { g_printerr("%s\n", err->message); g_error_free(err); }
}

static void add_item(GtkWidget *menu, const char *label, GCallback cb) {
  GtkWidget *it = gtk_menu_item_new_with_label(label);
  g_signal_connect(it, "activate", cb, NULL);
  gtk_menu_shell_append(GTK_MENU_SHELL(menu), it);
}

static void add_cats(GtkWidget *menu) {
  GtkWidget *it = gtk_menu_item_new_with_label("Gato"), *sub = gtk_menu_new();
  GSList *group = NULL;
  int now = look_current();
  if (now < 0) {
    GtkWidget *o = gtk_radio_menu_item_new_with_label(NULL, "Mi gato");
    group = gtk_radio_menu_item_get_group(GTK_RADIO_MENU_ITEM(o));
    gtk_check_menu_item_set_active(GTK_CHECK_MENU_ITEM(o), TRUE);
    gtk_menu_shell_append(GTK_MENU_SHELL(sub), o);
  }
  for (guint i = 0; i < G_N_ELEMENTS(CATS); i++) {
    GtkWidget *o = gtk_radio_menu_item_new_with_label(group, CATS[i].name);
    group = gtk_radio_menu_item_get_group(GTK_RADIO_MENU_ITEM(o));
    if ((int)i == now) gtk_check_menu_item_set_active(GTK_CHECK_MENU_ITEM(o), TRUE);
    g_signal_connect(o, "activate", G_CALLBACK(menu_cat), GINT_TO_POINTER(i));
    gtk_menu_shell_append(GTK_MENU_SHELL(sub), o);
  }
  gtk_menu_shell_append(GTK_MENU_SHELL(sub), gtk_separator_menu_item_new());
  add_item(sub, "Traer uno del creador…", G_CALLBACK(menu_cat_file));
  add_item(sub, "Diseñar uno en la web", G_CALLBACK(menu_cat_web));
  gtk_menu_item_set_submenu(GTK_MENU_ITEM(it), sub);
  gtk_menu_shell_append(GTK_MENU_SHELL(menu), it);
}

static void popup(GdkEvent *e, int i) {
  GtkWidget *m = gtk_menu_new();
  if (i >= 0 && !is_widget(icons->pdata[i])) {
    add_item(m, "Abrir", G_CALLBACK(menu_open));
    add_item(m, "Mover a la papelera…", G_CALLBACK(menu_trash));
  } else {
    add_item(m, "Ordenar iconos", G_CALLBACK(menu_sort));
    add_item(m, "Abrir la carpeta del escritorio", G_CALLBACK(menu_folder));
    add_toggle(m, "Widget de música", W_MUSIC);
    add_toggle(m, "Widget de CPU y RAM", W_SYS);
    add_cats(m);
    add_themes(m);
    add_item(m, "Salir de pixel-desk", G_CALLBACK(gtk_main_quit));
  }
  gtk_menu_attach_to_widget(GTK_MENU(m), area, NULL);
  g_signal_connect(m, "selection-done", G_CALLBACK(gtk_widget_destroy), NULL);
  gtk_widget_show_all(m);
  gtk_menu_popup_at_pointer(GTK_MENU(m), e);
}

static gboolean on_press(GtkWidget *w, GdkEventButton *e, gpointer d) {
  (void)w; (void)d;
  int i = icon_at(e->x, e->y);
  if (e->type == GDK_2BUTTON_PRESS && e->button == 1) {
    dragging = -1;
    if (i >= 0 && !is_widget(icons->pdata[i])) open_icon(i);
    return TRUE;
  }
  if (e->type != GDK_BUTTON_PRESS) return TRUE;
  highlight(&selected, i);
  if (e->button == 3) popup((GdkEvent *)e, i);
  if (e->button == 1 && i >= 0) { dragging = i; moved = FALSE; press_x = e->x; press_y = e->y; }
  return TRUE;
}

static gboolean on_release(GtkWidget *w, GdkEventButton *e, gpointer d) {
  (void)w; (void)d;
  if (e->button != 1 || dragging < 0) return TRUE;
  DeskIcon *it = icons->pdata[dragging];
  if (moved) {
    GdkRectangle r;
    cell_rect(dragging, &r);
    int x = CLAMP((int)floor((r.x + e->x - press_x - room_for.x) / cell_w + 0.5), 0, cols - it->w);
    int y = CLAMP((int)floor((r.y + e->y - press_y - room_for.y) / cell_h + 0.5), 0, rows - 1);
    int other = icon_in(x, y);
    DeskIcon *o = other >= 0 && other != dragging ? icons->pdata[other] : NULL;
    if (fits(x, y, it->w, dragging)) { it->x = x; it->y = y; }
    else if (o && o->w == it->w && o->x == x) { o->x = it->x; o->y = it->y; it->x = x; it->y = y; }   // ocupado: se cambian
    // Un widget y un icono no se apartan: vuelve a su sitio.
    desk_icons_save(icons, slots_file);
    gtk_widget_queue_draw(area);
  } else {
    const char *cmd = music_button(dragging, e->x, e->y);
    if (cmd) music_command(cmd);
  }
  dragging = -1;
  return TRUE;
}

static gboolean on_key(GtkWidget *w, GdkEventKey *e, gpointer d) {
  (void)w; (void)d;
  static const struct { guint k; int dx, dy; } K[] = {{GDK_KEY_Left, -1, 0}, {GDK_KEY_Right, 1, 0}, {GDK_KEY_Up, 0, -1}, {GDK_KEY_Down, 0, 1}};
  if (e->keyval == GDK_KEY_Return || e->keyval == GDK_KEY_KP_Enter) { open_icon(selected); return TRUE; }
  if (e->keyval == GDK_KEY_Delete) { trash_icon(selected); return TRUE; }
  if (e->keyval == GDK_KEY_Escape) { highlight(&selected, -1); return TRUE; }
  for (int k = 0; k < 4; k++) if (e->keyval == K[k].k) {
    DeskIcon *s = selected >= 0 ? icons->pdata[selected] : NULL;
    int best = s ? selected : -1, score = G_MAXINT;
    for (guint i = 0; i < icons->len; i++) {
      DeskIcon *it = icons->pdata[i];
      if (it->x < 0 || (int)i == selected) continue;
      int dx = s ? it->x - s->x : it->x, dy = s ? it->y - s->y : it->y;
      int along = dx * K[k].dx + dy * K[k].dy, side = ABS(dx * K[k].dy) + ABS(dy * K[k].dx);
      if (s && along <= 0) continue;
      int v = s ? along + 3 * side : dx * 1000 + dy;
      if (v < score) { score = v; best = i; }
    }
    highlight(&selected, best);
    return TRUE;
  }
  return FALSE;
}

static guint reload_id;
static gboolean on_reload(gpointer d) { (void)d; if (dragging >= 0) return G_SOURCE_CONTINUE; reload_id = 0; load_icons(); return G_SOURCE_REMOVE; }
static void on_folder(GFileMonitor *m, GFile *a, GFile *b, GFileMonitorEvent e, gpointer d) {
  (void)m; (void)a; (void)b; (void)e; (void)d;
  if (reload_id) g_source_remove(reload_id);
  reload_id = g_timeout_add(400, on_reload, NULL);   // copiar un archivo da muchos avisos
}

static void fit_monitor(void) {
  GdkMonitor *m = main_monitor();
  if (!m) return;
  GdkRectangle g;
  gdk_monitor_get_geometry(m, &g);
  gtk_window_move(GTK_WINDOW(win), g.x, g.y);
  gtk_window_resize(GTK_WINDOW(win), g.width, g.height);
}
static guint fit_id;
static gboolean fit_idle(gpointer d) { (void)d; fit_id = 0; fit_monitor(); on_workarea(NULL, NULL, NULL); return G_SOURCE_REMOVE; }
// xrandr emite los cambios en ráfaga: se agrupan.
static void on_screen(void) { if (fit_id) g_source_remove(fit_id); fit_id = g_timeout_add(300, fit_idle, NULL); }

/** VT323 va dentro del binario; fontconfig la necesita como archivo. */
static void add_font(void) {
  GBytes *b = g_resources_lookup_data("/pixeldesk/VT323.ttf", 0, NULL);
  char *f = g_build_filename(g_get_user_cache_dir(), "pixel-desk", "VT323.ttf", NULL), *dir = g_path_get_dirname(f);
  g_mkdir_with_parents(dir, 0755);
  if (g_file_test(f, G_FILE_TEST_EXISTS) || g_file_set_contents(f, g_bytes_get_data(b, NULL), g_bytes_get_size(b), NULL))
    FcConfigAppFontAddFile(FcConfigGetCurrent(), (const FcChar8 *)f);
  g_bytes_unref(b); g_free(f); g_free(dir);
}

int main(int argc, char **argv) {
  int w = 1280, h = 720;
  char *theme_arg = NULL, *pose = NULL;
  GOptionEntry opts[] = {
    {"desktop", 0, 0, G_OPTION_ARG_NONE, &desktop_mode, "ventana de fondo de escritorio, detrás de todo", NULL},
    {"theme", 0, 0, G_OPTION_ARG_STRING, &theme_arg, "auto (según el sistema), dark o light; por defecto, lo elegido en el menú", "TEMA"},
    {"width", 'w', 0, G_OPTION_ARG_INT, &w, "ancho en modo ventana", "PX"},
    {"height", 'h', 0, G_OPTION_ARG_INT, &h, "alto en modo ventana", "PX"},
    {"px", 0, 0, G_OPTION_ARG_INT, &force_u, "tamaño de un píxel de escena (0 = según la pantalla)", "N"},
    {"hour", 0, 0, G_OPTION_ARG_DOUBLE, &force_hour, "depuración: fija la hora (18.5 = 18:30)", "H"},
    {"cat", 0, 0, G_OPTION_ARG_STRING, &pose, "depuración: nap, sleep o belly", "RUTINA"},
    {0},
  };
  // Se compone en CPU sobre X11, sin tocar la GPU.
  gdk_set_allowed_backends("x11");
  GError *err = NULL;
  if (!gtk_init_with_args(&argc, &argv, NULL, opts, NULL, &err)) {
    g_printerr("%s\n", err ? err->message : "no hay pantalla X11");
    return 1;
  }
  force_u = CLAMP(force_u, 0, 12);
  add_font();
  win = gtk_window_new(GTK_WINDOW_TOPLEVEL);
  if (theme_arg && !parse_mode(theme_arg)) g_printerr("tema desconocido: %s (auto, dark o light)\n", theme_arg);
  if (!theme_arg) {
    char *f = data_file("theme-mini");
    if (g_file_get_contents(f, &theme_arg, NULL, NULL)) parse_mode(theme_arg);
    g_free(f);
  }
  watch_system();
  apply_theme();
  slots_file = data_file("icons-mini");
  widgets_file(FALSE);
  char *mine = data_file("cat.json");
  look_load(mine);
  g_free(mine);
  read_icons();
  load_sample();
  music_start(on_music);

  struct tm t = clock_now();
  cat_enter(SIT, g_get_monotonic_time() / 1e6, t.tm_hour >= 22 || t.tm_hour < 7);
  if (pose) cat_enter(!strcmp(pose, "sleep") ? SLEEP : !strcmp(pose, "belly") ? BELLY_IN : NAP_IN, g_get_monotonic_time() / 1e6, FALSE);

  gtk_window_set_title(GTK_WINDOW(win), "pixel-desk-mini");
  area = gtk_drawing_area_new();
  gtk_container_add(GTK_CONTAINER(win), area);
  gtk_widget_add_events(area, GDK_BUTTON_PRESS_MASK | GDK_BUTTON_RELEASE_MASK | GDK_POINTER_MOTION_MASK | GDK_LEAVE_NOTIFY_MASK);
  g_signal_connect(area, "size-allocate", G_CALLBACK(on_size), NULL);
  g_signal_connect(area, "draw", G_CALLBACK(on_draw), NULL);
  g_signal_connect(area, "motion-notify-event", G_CALLBACK(on_motion), NULL);
  g_signal_connect(area, "leave-notify-event", G_CALLBACK(on_leave), NULL);
  g_signal_connect(area, "button-press-event", G_CALLBACK(on_press), NULL);
  g_signal_connect(area, "button-release-event", G_CALLBACK(on_release), NULL);
  g_signal_connect(win, "key-press-event", G_CALLBACK(on_key), NULL);
  g_signal_connect(win, "destroy", G_CALLBACK(gtk_main_quit), NULL);
  g_signal_connect(gtk_icon_theme_get_default(), "changed", G_CALLBACK(load_icons), NULL);
  if (desktop_mode) {
    // El tipo hay que fijarlo antes de mostrar la ventana.
    gtk_window_set_type_hint(GTK_WINDOW(win), GDK_WINDOW_TYPE_HINT_DESKTOP);
    gtk_window_set_decorated(GTK_WINDOW(win), FALSE);
    gtk_window_set_skip_taskbar_hint(GTK_WINDOW(win), TRUE);
    gtk_window_set_skip_pager_hint(GTK_WINDOW(win), TRUE);
    gtk_window_stick(GTK_WINDOW(win));
    fit_monitor();
    GdkScreen *scr = gdk_screen_get_default();
    g_signal_connect(scr, "monitors-changed", G_CALLBACK(on_screen), NULL);
    g_signal_connect(scr, "size-changed", G_CALLBACK(on_screen), NULL);
    GdkMonitor *m = main_monitor();
    if (m) g_signal_connect(m, "notify::workarea", G_CALLBACK(on_workarea), NULL);   // el panel arranca después
  } else {
    gtk_window_set_default_size(GTK_WINDOW(win), w, h);
  }
  GFileMonitor *mon = NULL;
  if (desk_dir()) {
    GFile *f = g_file_new_for_path(desk_dir());
    mon = g_file_monitor_directory(f, G_FILE_MONITOR_WATCH_MOVES, NULL, NULL);
    if (mon) g_signal_connect(mon, "changed", G_CALLBACK(on_folder), NULL);
    g_object_unref(f);
  }
  gtk_widget_show_all(win);
  if (desktop_mode) stack_keep_on_top(win);
  g_timeout_add(1000 / FPS, on_step, NULL);
  gtk_main();
  g_clear_object(&mon);
  return 0;
}
