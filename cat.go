// El gato que vive en la habitación: de serie o hecho en el creador
// (xeland314.github.io/pixel-desk).
//
//	GET  /api/cat                {cat, cats, sprite}: el elegido, los de serie y si hay que
//	                             dibujarlo con sprites (los retocados a mano)
//	POST /api/cat?id=…           elige uno de serie
//	POST /api/cat/pick           pregunta por un archivo del creador (.json o .html)
//	POST /api/cat/web            abre el creador en el navegador
//	GET  /api/cat/spec           cuadros y rutinas del atlas
//	GET  /api/cat/sheet?light=…&theme=…  atlas con sus colores
//
// Un gato es una paleta de 6 colores (cuerpo, rayas, pecho, orejas, ojos y
// nariz), colores extra y retoques por píxel: {"0": [[x, y, v], …]} con v = 0
// para borrar o el índice de paleta + 1. Se guarda en cat.json, que comparte
// con la versión mínima (mini/look.c), y CatLook.kt hace lo mismo en Android.
package main

/*
#cgo pkg-config: gtk+-3.0
#include <gtk/gtk.h>
#include <stdlib.h>

typedef struct { GMutex lock; GCond cond; gboolean done; char *path; } PdPick;

static gboolean pd_pick_idle(gpointer data) {
  PdPick *p = data;
  GtkWidget *d = gtk_file_chooser_dialog_new("Elige tu gato", NULL, GTK_FILE_CHOOSER_ACTION_OPEN,
    "Cancelar", GTK_RESPONSE_CANCEL, "Abrir", GTK_RESPONSE_ACCEPT, NULL);
  GtkFileFilter *f = gtk_file_filter_new();
  gtk_file_filter_set_name(f, "Gatos de Pixel Desk (.json, .html)");
  gtk_file_filter_add_pattern(f, "*.json");
  gtk_file_filter_add_pattern(f, "*.html");
  gtk_file_chooser_add_filter(GTK_FILE_CHOOSER(d), f);
  const char *dir = g_get_user_special_dir(G_USER_DIRECTORY_DOWNLOAD);
  if (dir) gtk_file_chooser_set_current_folder(GTK_FILE_CHOOSER(d), dir);
  char *path = gtk_dialog_run(GTK_DIALOG(d)) == GTK_RESPONSE_ACCEPT ? gtk_file_chooser_get_filename(GTK_FILE_CHOOSER(d)) : NULL;
  gtk_widget_destroy(d);
  g_mutex_lock(&p->lock);
  p->path = path;
  p->done = TRUE;
  g_cond_signal(&p->cond);
  g_mutex_unlock(&p->lock);
  return G_SOURCE_REMOVE;
}
static char *pd_pick(void) {
  PdPick p = {0};
  g_mutex_init(&p.lock);
  g_cond_init(&p.cond);
  g_mutex_lock(&p.lock);
  g_idle_add(pd_pick_idle, &p);
  while (!p.done) g_cond_wait(&p.cond, &p.lock);
  g_mutex_unlock(&p.lock);
  g_mutex_clear(&p.lock);
  g_cond_clear(&p.cond);
  return p.path;
}

static gboolean pd_uri_idle(gpointer uri) {
  GError *err = NULL;
  if (!g_app_info_launch_default_for_uri(uri, NULL, &err)) { g_printerr("%s: %s\n", (char *)uri, err->message); g_error_free(err); }
  g_free(uri);
  return G_SOURCE_REMOVE;
}
static void pd_open_uri(const char *uri) { g_idle_add(pd_uri_idle, g_strdup(uri)); }
*/
import "C"

import (
	"bytes"
	"embed"
	"encoding/json"
	"errors"
	"image"
	"image/color"
	"image/draw"
	"image/png"
	"log"
	"net/http"
	"os"
	"path"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"sync/atomic"
	"unsafe"
)

const (
	catAssets  = "android/app/src/main/assets"
	catWeb     = "https://xeland314.github.io/pixel-desk/"
	catMaxFile = 4 << 20
	catExtras  = 16
)

//go:embed android/app/src/main/assets/cats.json android/app/src/main/assets/cat-roles.png
//go:embed android/app/src/main/assets/dark/scene.json
//go:embed android/app/src/main/assets/*/*/cat.png
var catFS embed.FS

type catDesign struct {
	V       int                 `json:"v,omitempty"`
	ID      string              `json:"id,omitempty"`
	Name    string              `json:"name"`
	Palette []string            `json:"palette"`
	Extra   []string            `json:"extra,omitempty"`
	Ov      map[string][][3]int `json:"ov,omitempty"`
}

var catHex = regexp.MustCompile(`^#[0-9a-fA-F]{6}$`)

func catFile(name string) []byte {
	b, err := catFS.ReadFile(path.Join(catAssets, name))
	if err != nil {
		log.Fatal(err)
	}
	return b
}

func catPresets() (cats []catDesign) {
	if err := json.Unmarshal(catFile("cats.json"), &cats); err != nil {
		log.Fatal(err)
	}
	return cats
}

// parseCat lee un gato del creador: suelto, el primero de una lista, o el
// primero de una página .html generada.
func parseCat(data []byte) (d catDesign, err error) {
	if _, after, ok := bytes.Cut(data, []byte("PixelDeskDesigns = [")); ok {
		data = append([]byte("["), after...)
	}
	data = bytes.TrimSpace(data)
	dec := json.NewDecoder(bytes.NewReader(data)) // tras la lista del .html sigue la página
	if len(data) > 0 && data[0] == '[' {
		var all []catDesign
		if err = dec.Decode(&all); err == nil && len(all) == 0 {
			err = errors.New("no trae ningún gato")
		}
		if err == nil {
			d = all[0]
		}
	} else {
		err = dec.Decode(&d)
	}
	if err != nil {
		return d, err
	}
	if len(d.Palette) != 6 || len(d.Extra) > catExtras {
		return d, errors.New("no es un gato de Pixel Desk")
	}
	for _, c := range slices.Concat(d.Palette, d.Extra) {
		if !catHex.MatchString(c) {
			return d, errors.New("color no válido")
		}
	}
	if d.V < 2 { // antes, el sexto color no era la nariz
		d.V, d.Palette[5] = 2, d.Palette[1]
	}
	if r := []rune(d.Name); len(r) > 40 {
		d.Name = string(r[:40])
	}
	return d, nil
}

func catPath() string { return filepath.Join(dataDir(), "cat.json") }

func currentCat() catDesign {
	if b, err := os.ReadFile(catPath()); err == nil {
		d, err := parseCat(b)
		if err == nil {
			return d
		}
		log.Printf("gato: %s: %v", catPath(), err)
	}
	return catPresets()[0]
}

func saveCat(d catDesign) error {
	d.V = 2
	b, err := json.Marshal(d)
	if err != nil {
		return err
	}
	return writeFileAtomic(catPath(), b)
}

func catRGB(hex string) [3]float64 {
	n, _ := strconv.ParseUint(hex[1:], 16, 32)
	return [3]float64{float64(n >> 16 & 255), float64(n >> 8 & 255), float64(n & 255)}
}

func catImage(name string) (*image.NRGBA, error) {
	src, err := png.Decode(bytes.NewReader(catFile(name)))
	if err != nil {
		return nil, err
	}
	out := image.NewNRGBA(src.Bounds())
	draw.Draw(out, out.Rect, src, image.Point{}, draw.Src)
	return out, nil
}

// catSheet pinta el atlas de una luz con los colores del gato. Cada zona cambia
// de color conservando su sombra; lo pintado a mano recibe la luz media.
func catSheet(d catDesign, theme, light string) (*image.NRGBA, error) {
	img, err := catImage(path.Join(theme, light, "cat.png"))
	if err != nil {
		return nil, err
	}
	day, err := catImage(path.Join(theme, "day", "cat.png"))
	if err != nil {
		return nil, err
	}
	roles, err := catImage("cat-roles.png")
	if err != nil {
		return nil, err
	}
	var pal, base [][3]float64
	for _, c := range slices.Concat(d.Palette, d.Extra) {
		pal = append(pal, catRGB(c))
	}
	for _, c := range catPresets()[0].Palette {
		base = append(base, catRGB(c))
	}
	var lit, ref [3]float64
	for i := 0; i < len(img.Pix); i += 4 {
		r := int(roles.Pix[i])
		if r == 0 || r > 6 || img.Pix[i+3] == 0 {
			continue
		}
		for k := range 3 {
			if r == 1 {
				lit[k] += float64(img.Pix[i+k])
				ref[k] += float64(day.Pix[i+k])
			}
			img.Pix[i+k] = uint8(min(255, float64(img.Pix[i+k])*pal[r-1][k]/base[r-1][k]+0.5))
		}
	}
	var spec struct{ Frames [][6]int }
	if err := json.Unmarshal(catFile("dark/scene.json"), &spec); err != nil {
		return nil, err
	}
	for key, px := range d.Ov {
		n, err := strconv.Atoi(key)
		if err != nil || n < 0 || n >= len(spec.Frames) {
			continue
		}
		f := spec.Frames[n]
		for _, p := range px {
			if p[0] < 0 || p[1] < 0 || p[0] >= f[2] || p[1] >= f[3] || p[2] < 0 || p[2] > len(pal) {
				continue
			}
			var c color.NRGBA
			if p[2] > 0 {
				v := pal[p[2]-1]
				l := func(k int) uint8 { return uint8(min(255, v[k]*lit[k]/ref[k]+0.5)) }
				c = color.NRGBA{l(0), l(1), l(2), 255}
			}
			img.SetNRGBA(f[0]+p[0], f[1]+p[1], c)
		}
	}
	return img, nil
}

func openURI(uri string) {
	c := C.CString(uri)
	defer C.free(unsafe.Pointer(c))
	C.pd_open_uri(c)
}

func init() {
	extraRoutes = append(extraRoutes, func(mux *http.ServeMux, authed func(http.HandlerFunc) http.HandlerFunc) {
		post := func(h http.HandlerFunc) http.HandlerFunc {
			return authed(func(w http.ResponseWriter, r *http.Request) {
				if r.Method != http.MethodPost {
					http.Error(w, "POST", http.StatusMethodNotAllowed)
					return
				}
				h(w, r)
			})
		}
		choose := func(w http.ResponseWriter, d catDesign) {
			if err := saveCat(d); err != nil {
				log.Printf("gato: %v", err)
				http.Error(w, "no se pudo guardar", http.StatusInternalServerError)
				return
			}
			w.WriteHeader(http.StatusNoContent)
		}
		mux.HandleFunc("/api/cat", authed(func(w http.ResponseWriter, r *http.Request) {
			cats := catPresets()
			if r.Method == http.MethodPost {
				i := slices.IndexFunc(cats, func(c catDesign) bool { return c.ID == r.URL.Query().Get("id") })
				if i < 0 {
					http.Error(w, "id desconocido", http.StatusNotFound)
					return
				}
				choose(w, cats[i])
				return
			}
			d := currentCat()
			sprite := len(d.Ov) > 0
			d.Ov = nil // la página no lo necesita: pide el atlas ya pintado
			sendJSON(w, map[string]any{"cat": d, "cats": cats, "sprite": sprite})
		}))
		var picking atomic.Bool
		mux.HandleFunc("/api/cat/pick", post(func(w http.ResponseWriter, r *http.Request) {
			if !picking.CompareAndSwap(false, true) {
				http.Error(w, "ya hay un diálogo abierto", http.StatusConflict)
				return
			}
			defer picking.Store(false)
			c := C.pd_pick()
			if c == nil {
				w.WriteHeader(http.StatusAccepted) // cancelado
				return
			}
			file := C.GoString(c)
			C.g_free(C.gpointer(unsafe.Pointer(c)))
			st, err := os.Stat(file)
			if err == nil && st.Size() > catMaxFile {
				err = errors.New("demasiado grande")
			}
			var b []byte
			if err == nil {
				b, err = os.ReadFile(file)
			}
			var d catDesign
			if err == nil {
				d, err = parseCat(b)
			}
			if err != nil {
				log.Printf("gato: %v", err)
				http.Error(w, "ese archivo no trae un gato de Pixel Desk", http.StatusUnprocessableEntity)
				return
			}
			d.ID = ""
			choose(w, d)
		}))
		mux.HandleFunc("/api/cat/web", post(func(w http.ResponseWriter, r *http.Request) {
			openURI(catWeb)
			w.WriteHeader(http.StatusAccepted)
		}))
		mux.HandleFunc("/api/cat/spec", authed(func(w http.ResponseWriter, r *http.Request) {
			w.Header().Set("Content-Type", "application/json")
			w.Write(catFile("dark/scene.json"))
		}))
		mux.HandleFunc("/api/cat/sheet", authed(func(w http.ResponseWriter, r *http.Request) {
			theme, light := r.URL.Query().Get("theme"), r.URL.Query().Get("light")
			if !validTheme(theme) || !strings.Contains(" day dusk night ", " "+light+" ") || light == "" {
				http.Error(w, "theme o light", http.StatusBadRequest)
				return
			}
			img, err := catSheet(currentCat(), theme, light)
			if err != nil {
				http.Error(w, err.Error(), http.StatusInternalServerError)
				return
			}
			w.Header().Set("Content-Type", "image/png")
			png.Encode(w, img)
		}))
	})
}
