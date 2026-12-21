// Iconos del escritorio: lo que hay en ~/Desktop, sobre la escena del cuarto 1.
//
//	GET  /api/desktop            {icons, widgets}: el dibujo de cada icono y dónde va; con
//	                             If-None-Match responde 304 si la carpeta sigue igual
//	POST /api/desktop/open?id=…  abre uno (solo lo que está en la carpeta)
//	POST /api/desktop/trash?id=… lo mueve a la papelera, tras preguntar
//	POST /api/desktop/folder     abre la carpeta en el gestor de archivos
//	POST /api/desktop/slots      guarda los huecos: {"archivo": [x, y], …}
//	GET  /api/desktop/load       contadores de CPU y memoria para el widget
//
// Leer la carpeta, convertir a pixel-art y abrir está en icons.c, que comparte
// con la versión mínima (mini/). GTK solo se toca desde su hilo, así que cada
// llamada viaja en un g_idle_add. Se apagan con "icons": false en layout.json;
// "widgets": ["music", "sys", "calendar", "board", "rack"] elige los widgets.
package main

/*
#cgo pkg-config: gtk+-3.0 gio-unix-2.0
#include <stdlib.h>
#include "icons.h"

typedef struct { GMutex lock; GCond cond; GPtrArray *out; } PdLoad;

static gboolean pd_load_idle(gpointer data) {
  PdLoad *j = data;
  GPtrArray *a = desk_icons_load("");
  g_mutex_lock(&j->lock);
  j->out = a;
  g_cond_signal(&j->cond);
  g_mutex_unlock(&j->lock);
  return G_SOURCE_REMOVE;
}
static GPtrArray *pd_load(void) {
  PdLoad j = {0};
  g_mutex_init(&j.lock);
  g_cond_init(&j.cond);
  g_mutex_lock(&j.lock);
  g_idle_add(pd_load_idle, &j);
  while (!j.out) g_cond_wait(&j.cond, &j.lock);
  g_mutex_unlock(&j.lock);
  g_mutex_clear(&j.lock);
  g_cond_clear(&j.cond);
  return j.out;
}
static DeskIcon *pd_icon(GPtrArray *a, guint i) { return a->pdata[i]; }

// No se espera: puede abrir un diálogo.
static gboolean pd_open_idle(gpointer id) {
  desk_icon_open(id, NULL);
  g_free(id);
  return G_SOURCE_REMOVE;
}
static void pd_open(const char *id) { g_idle_add(pd_open_idle, g_strdup(id)); }
static gboolean pd_trash_idle(gpointer id) {
  desk_icon_trash(id, NULL);
  g_free(id);
  return G_SOURCE_REMOVE;
}
static void pd_trash(const char *id) { g_idle_add(pd_trash_idle, g_strdup(id)); }
*/
import "C"

import (
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"unsafe"
)

type deskIcon struct {
	ID   string  `json:"id"`
	Name string  `json:"name"`
	Grid int     `json:"grid"`
	RGBA []byte  `json:"rgba"` // grid×grid×4, en base64
	Slot *[2]int `json:"slot,omitempty"`
}

type deskWidget struct {
	ID   string  `json:"id"`
	Slot *[2]int `json:"slot,omitempty"`
}

type deskItems struct {
	Icons   []deskIcon   `json:"icons"`
	Widgets []deskWidget `json:"widgets"`
}

// Los ids de widget llevan «/» delante: no pueden chocar con un archivo.
// calendar, board y rack abren su cuarto; la página los omite si no está en "rooms".
var knownWidgets = []string{"music", "sys", "calendar", "board", "rack"}

var deskMu sync.Mutex // archivo de huecos y conversión de iconos

func slotsFile() string { return filepath.Join(dataDir(), "icons-web.json") }

func readSlots() map[string][2]int {
	slots := map[string][2]int{}
	if b, err := os.ReadFile(slotsFile()); err == nil {
		if err := json.Unmarshal(b, &slots); err != nil {
			log.Printf("iconos: %s no es válido: %v", slotsFile(), err)
			return map[string][2]int{}
		}
	}
	return slots
}

// validIcon: solo nombres de la propia carpeta, nunca rutas.
func validIcon(dir, id string) bool {
	if dir == "" || id == "" || strings.HasPrefix(id, ".") || strings.ContainsAny(id, "/\x00") {
		return false
	}
	_, err := os.Lstat(filepath.Join(dir, id))
	return err == nil
}

// parseDeskLayout lee "icons" y "widgets" de layout.json; lo que falte, se ve.
func parseDeskLayout(data []byte) (icons bool, widgets []string) {
	l := struct {
		Icons   *bool     `json:"icons"`
		Widgets *[]string `json:"widgets"`
	}{}
	if json.Unmarshal(data, &l) != nil {
		return true, knownWidgets
	}
	icons = l.Icons == nil || *l.Icons
	if l.Widgets == nil {
		return icons, knownWidgets
	}
	for _, w := range *l.Widgets {
		if slices.Contains(knownWidgets, w) && !slices.Contains(widgets, w) {
			widgets = append(widgets, w)
		}
	}
	return icons, widgets
}

func deskLayout() (bool, []string) {
	for _, p := range layoutConfigPaths() {
		if b, err := os.ReadFile(p); err == nil {
			return parseDeskLayout(b)
		}
	}
	return true, knownWidgets
}

// parseLoad saca los contadores de /proc/stat (acumulados desde el arranque:
// el % lo calcula la página entre dos lecturas) y la memoria en bytes.
func parseLoad(stat, meminfo string) map[string]uint64 {
	out := map[string]uint64{}
	first, _, _ := strings.Cut(stat, "\n")
	for i, f := range strings.Fields(first) {
		if i == 0 || i > 8 {
			continue
		}
		n, _ := strconv.ParseUint(f, 10, 64)
		out["total"] += n
		if i == 4 || i == 5 { // idle + iowait
			out["idle"] += n
		}
	}
	mem := map[string]uint64{}
	for _, ln := range strings.Split(meminfo, "\n") {
		if f := strings.Fields(ln); len(f) >= 2 {
			n, _ := strconv.ParseUint(f[1], 10, 64)
			mem[f[0]] = n * 1024
		}
	}
	out["mem_total"] = mem["MemTotal:"]
	if mem["MemAvailable:"] <= mem["MemTotal:"] {
		out["mem_used"] = mem["MemTotal:"] - mem["MemAvailable:"]
	}
	return out
}

func loadDeskIcons() []deskIcon {
	arr := C.pd_load()
	defer C.g_ptr_array_unref(arr)
	slots := readSlots()
	out := make([]deskIcon, 0, int(arr.len))
	for i := C.guint(0); i < arr.len; i++ {
		c := C.pd_icon(arr, i)
		n := int(c.grid) * int(c.grid)
		rgba := make([]byte, 0, n*4)
		for _, v := range unsafe.Slice((*uint32)(unsafe.Pointer(c.art)), n) {
			rgba = append(rgba, byte(v>>16), byte(v>>8), byte(v), byte(v>>24))
		}
		ic := deskIcon{ID: C.GoString(c.id), Name: C.GoString(c.name), Grid: int(c.grid), RGBA: rgba}
		if s, ok := slots[ic.ID]; ok {
			ic.Slot = &s
		}
		out = append(out, ic)
	}
	return out
}

func init() {
	extraRoutes = append(extraRoutes, func(mux *http.ServeMux, authed func(http.HandlerFunc) http.HandlerFunc) {
		dir := C.GoString(C.desk_dir())
		icons, widgets := deskLayout()
		if !icons {
			dir = ""
		}
		loadWidgets := func() []deskWidget {
			slots, out := readSlots(), []deskWidget{}
			for _, id := range widgets {
				w := deskWidget{ID: "/" + id}
				if s, ok := slots[w.ID]; ok {
					w.Slot = &s
				}
				out = append(out, w)
			}
			return out
		}
		post := func(h http.HandlerFunc) http.HandlerFunc {
			return authed(func(w http.ResponseWriter, r *http.Request) {
				if r.Method != http.MethodPost {
					http.Error(w, "POST", http.StatusMethodNotAllowed)
					return
				}
				h(w, r)
			})
		}
		mux.HandleFunc("/api/desktop", authed(func(w http.ResponseWriter, r *http.Request) {
			// La fecha de la carpeta cambia al añadir, quitar o renombrar.
			tag := `"sin-carpeta"`
			st, err := os.Stat(dir)
			if err == nil {
				tag = fmt.Sprintf(`"%d"`, st.ModTime().UnixNano())
			}
			w.Header().Set("ETag", tag)
			if r.Header.Get("If-None-Match") == tag {
				w.WriteHeader(http.StatusNotModified)
				return
			}
			deskMu.Lock()
			defer deskMu.Unlock()
			out := deskItems{Icons: []deskIcon{}, Widgets: loadWidgets()}
			if err == nil {
				out.Icons = loadDeskIcons()
			}
			sendJSON(w, out)
		}))
		mux.HandleFunc("/api/desktop/load", authed(func(w http.ResponseWriter, r *http.Request) {
			sendJSON(w, parseLoad(readFile("/proc/stat"), readFile("/proc/meminfo")))
		}))
		withIcon := func(do func(id *C.char)) http.HandlerFunc {
			return post(func(w http.ResponseWriter, r *http.Request) {
				id := r.URL.Query().Get("id")
				if !validIcon(dir, id) {
					http.Error(w, "id desconocido", http.StatusNotFound)
					return
				}
				cid := C.CString(id)
				defer C.free(unsafe.Pointer(cid))
				do(cid)
				w.WriteHeader(http.StatusAccepted)
			})
		}
		mux.HandleFunc("/api/desktop/open", withIcon(func(id *C.char) { C.pd_open(id) }))
		mux.HandleFunc("/api/desktop/trash", withIcon(func(id *C.char) { C.pd_trash(id) }))
		mux.HandleFunc("/api/desktop/folder", post(func(w http.ResponseWriter, r *http.Request) {
			if dir == "" {
				http.Error(w, "sin carpeta", http.StatusNotFound)
				return
			}
			openURI((&url.URL{Scheme: "file", Path: dir}).String())
			w.WriteHeader(http.StatusAccepted)
		}))
		mux.HandleFunc("/api/desktop/slots", post(func(w http.ResponseWriter, r *http.Request) {
			var in map[string][2]int
			if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&in); err != nil {
				http.Error(w, "json", http.StatusBadRequest)
				return
			}
			for id := range in {
				if !validIcon(dir, id) && !slices.Contains(knownWidgets, strings.TrimPrefix(id, "/")) {
					delete(in, id)
				}
			}
			deskMu.Lock()
			defer deskMu.Unlock()
			b, _ := json.MarshalIndent(in, "", " ")
			if err := writeFileAtomic(slotsFile(), b); err != nil {
				log.Printf("iconos: %v", err)
				http.Error(w, "no se pudo guardar", http.StatusInternalServerError)
				return
			}
			w.WriteHeader(http.StatusNoContent)
		}))
	})
}
