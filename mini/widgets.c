#include "widgets.h"

#include <stdio.h>
#include <string.h>

Music music;
Load load;

// ── CPU y memoria ───────────────────────────────────────────────────────────
void load_sample(void) {
  static unsigned long long prev_total, prev_idle;
  unsigned long long v[8] = {0}, total = 0;
  FILE *f = fopen("/proc/stat", "r");
  if (f) {
    if (fscanf(f, "cpu %llu %llu %llu %llu %llu %llu %llu %llu", &v[0], &v[1], &v[2], &v[3], &v[4], &v[5], &v[6], &v[7]) == 8) {
      for (int i = 0; i < 8; i++) total += v[i];
      unsigned long long idle = v[3] + v[4];
      if (prev_total && total > prev_total && idle >= prev_idle) load.cpu = CLAMP(100.0 * (1 - (double)(idle - prev_idle) / (total - prev_total)), 0, 100);
      if (prev_total) {
        memmove(load.hist, load.hist + 1, sizeof load.hist - sizeof *load.hist);
        load.hist[G_N_ELEMENTS(load.hist) - 1] = load.cpu;
      }
      prev_total = total; prev_idle = idle;
    }
    fclose(f);
  }
  f = fopen("/proc/meminfo", "r");
  if (f) {
    char line[128];
    double kb, all = 0, avail = 0;
    while (fgets(line, sizeof line, f) && !(all && avail)) {
      if (sscanf(line, "MemTotal: %lf", &kb) == 1) all = kb;
      if (sscanf(line, "MemAvailable: %lf", &kb) == 1) avail = kb;
    }
    fclose(f);
    load.mem_total = all / 1048576;
    load.mem_used = (all - avail) / 1048576;
  }
}

// ── Música ──────────────────────────────────────────────────────────────────
#define PREFIX "org.mpris.MediaPlayer2."
static GDBusConnection *bus;
static void (*notify)(void);
static guint refresh_id;
static GCancellable *art_job;

static void set_string(char **dst, char *v) { g_free(*dst); *dst = v; }

static void drop_art(void) {
  if (art_job) g_cancellable_cancel(art_job);
  g_clear_object(&art_job);
  g_clear_object(&music.art);
}

static void on_art(GObject *src, GAsyncResult *r, gpointer d) {
  (void)src; (void)d;
  GError *err = NULL;
  GdkPixbuf *pb = gdk_pixbuf_new_from_stream_finish(r, &err);
  // Cancelado: ya es otra canción.
  if (!pb) { g_clear_error(&err); return; }
  g_clear_object(&music.art);
  music.art = pb;
  notify();
}

static void on_art_open(GObject *src, GAsyncResult *r, gpointer d) {
  GCancellable *job = d;
  GFileInputStream *in = g_file_read_finish(G_FILE(src), r, NULL);
  if (in && !g_cancellable_is_cancelled(job)) gdk_pixbuf_new_from_stream_at_scale_async(G_INPUT_STREAM(in), 24, 24, FALSE, job, on_art, NULL);
  g_clear_object(&in);
  g_object_unref(job);
}

/** file:// siempre; https:// si el sistema tiene gvfs. Sin carátula se dibuja una nota. */
static void load_art(void) {
  drop_art();
  if (!music.url || !(g_str_has_prefix(music.url, "file://") || g_str_has_prefix(music.url, "https://"))) return;
  art_job = g_cancellable_new();
  GFile *f = g_file_new_for_uri(music.url);
  g_file_read_async(f, G_PRIORITY_LOW, art_job, on_art_open, g_object_ref(art_job));
  g_object_unref(f);
}

static void on_props(GObject *src, GAsyncResult *r, gpointer d) {
  char *asked = d;
  GVariant *v = g_dbus_connection_call_finish(G_DBUS_CONNECTION(src), r, NULL);
  if (v && !g_strcmp0(asked, music.player)) {
    GVariant *props = g_variant_get_child_value(v, 0), *meta = g_variant_lookup_value(props, "Metadata", G_VARIANT_TYPE_VARDICT);
    const char *status = NULL;
    char *title = NULL, *url = NULL, **artist = NULL;
    g_variant_lookup(props, "PlaybackStatus", "&s", &status);
    if (meta) {
      g_variant_lookup(meta, "xesam:title", "s", &title);
      g_variant_lookup(meta, "xesam:artist", "^as", &artist);
      g_variant_lookup(meta, "mpris:artUrl", "s", &url);
    }
    music.playing = !g_strcmp0(status, "Playing");
    set_string(&music.title, title);
    set_string(&music.artist, artist ? g_strjoinv(", ", artist) : NULL);
    gboolean other = g_strcmp0(url, music.url);
    set_string(&music.url, url);
    if (other) load_art();
    notify();
    g_strfreev(artist);
    if (meta) g_variant_unref(meta);
    g_variant_unref(props);
  }
  if (v) g_variant_unref(v);
  g_free(asked);
}

/** Elige reproductor: Spotify si está; si no, el primero (igual que mpris.go). */
static void on_names(GObject *src, GAsyncResult *r, gpointer d) {
  (void)d;
  GVariant *v = g_dbus_connection_call_finish(G_DBUS_CONNECTION(src), r, NULL);
  if (!v) return;
  GVariantIter *it;
  const char *n;
  char *best = NULL;
  g_variant_get(v, "(as)", &it);
  while (g_variant_iter_next(it, "&s", &n)) {
    if (!g_str_has_prefix(n, PREFIX)) continue;
    if (!best || !strcmp(n, PREFIX "spotify")) set_string(&best, g_strdup(n));
  }
  g_variant_iter_free(it);
  g_variant_unref(v);
  if (!best) {
    gboolean had = music.player != NULL;
    set_string(&music.player, NULL); set_string(&music.title, NULL); set_string(&music.artist, NULL); set_string(&music.url, NULL);
    music.playing = FALSE;
    drop_art();
    if (had) notify();
    return;
  }
  set_string(&music.player, best);
  g_dbus_connection_call(bus, best, "/org/mpris/MediaPlayer2", "org.freedesktop.DBus.Properties", "GetAll",
                         g_variant_new("(s)", "org.mpris.MediaPlayer2.Player"), G_VARIANT_TYPE("(a{sv})"),
                         G_DBUS_CALL_FLAGS_NO_AUTO_START, 3000, NULL, on_props, g_strdup(best));
}

static gboolean refresh(gpointer d) {
  (void)d;
  refresh_id = 0;
  g_dbus_connection_call(bus, "org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "ListNames",
                         NULL, G_VARIANT_TYPE("(as)"), 0, 3000, NULL, on_names, NULL);
  return G_SOURCE_REMOVE;
}

static void on_signal(GDBusConnection *c, const char *sender, const char *path, const char *iface, const char *sig, GVariant *args, gpointer d) {
  (void)c; (void)sender; (void)path; (void)iface; (void)sig; (void)args; (void)d;
  if (!refresh_id) refresh_id = g_timeout_add(150, refresh, NULL);   // vienen en ráfaga al cambiar de canción
}

static void on_bus(GObject *src, GAsyncResult *r, gpointer d) {
  (void)src; (void)d;
  GError *err = NULL;
  bus = g_bus_get_finish(r, &err);
  if (!bus) { g_printerr("música: %s\n", err->message); g_error_free(err); return; }
  g_dbus_connection_signal_subscribe(bus, NULL, "org.freedesktop.DBus.Properties", "PropertiesChanged", "/org/mpris/MediaPlayer2",
                                     "org.mpris.MediaPlayer2.Player", 0, on_signal, NULL, NULL);
  g_dbus_connection_signal_subscribe(bus, "org.freedesktop.DBus", "org.freedesktop.DBus", "NameOwnerChanged", "/org/freedesktop/DBus",
                                     "org.mpris.MediaPlayer2", G_DBUS_SIGNAL_FLAGS_MATCH_ARG0_NAMESPACE, on_signal, NULL, NULL);
  refresh(NULL);
}

void music_start(void (*changed)(void)) {
  notify = changed;
  g_bus_get(G_BUS_TYPE_SESSION, NULL, on_bus, NULL);
}

void music_command(const char *method) {
  if (bus && music.player)
    g_dbus_connection_call(bus, music.player, "/org/mpris/MediaPlayer2", "org.mpris.MediaPlayer2.Player", method,
                           NULL, NULL, G_DBUS_CALL_FLAGS_NO_AUTO_START, 3000, NULL, NULL, NULL);
}
