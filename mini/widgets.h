// Widgets de la pared: música (MPRIS) y CPU/RAM (/proc).
#pragma once
#include <gtk/gtk.h>

typedef enum { W_MUSIC, W_SYS, W_COUNT } WidgetKind;

typedef struct {
  char *player;               // nombre en D-Bus, o NULL si no hay
  char *title, *artist, *url;
  gboolean playing;
  GdkPixbuf *art;             // carátula de 24×24, o NULL
} Music;

typedef struct {
  double cpu;                 // 0..100
  double mem_used, mem_total; // GiB
  double hist[32];            // últimas lecturas de CPU; la más nueva, al final
} Load;

extern Music music;
extern Load load;

/** Sigue al reproductor por señales de D-Bus, sin sondeos. `changed` avisa de cada cambio. */
void music_start(void (*changed)(void));
/** PlayPause, Next o Previous. */
void music_command(const char *method);
/** Lee /proc/stat y /proc/meminfo. */
void load_sample(void);
