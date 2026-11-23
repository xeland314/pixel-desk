package main

// Tocadiscos ↔ reproductor del sistema por MPRIS (D-Bus), usando dbus-send:
// sin dependencias nuevas ni playerctl. Solo se consulta cuando la página lo
// pide (cuarto 1 visible; cada 5 s, o 2 s con el tocadiscos seleccionado).
//
//   GET  /api/music            → {"player","status","title","artist","art"} (player "" si no hay;
//                                "art" es un identificador de la carátula, "" si no hay)
//   GET  /api/music/art        → PNG 24×24 de la carátula (vecino más cercano); 404 si no hay
//   POST /api/music?cmd=playpause|next|previous

import (
	"bufio"
	"bytes"
	"context"
	"fmt"
	"hash/fnv"
	"image"
	"image/color"
	_ "image/gif"
	_ "image/jpeg"
	"image/png"
	"io"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"regexp"
	"strings"
	"sync"
	"time"
)

const mprisPrefix = "org.mpris.MediaPlayer2."

var (
	dbusString = regexp.MustCompile(`^\s*string "(.*)"\s*$`)
	dbusStatus = regexp.MustCompile(`string "([A-Za-z]+)"\s*$`)
	// Valor de un campo: puede venir solo ("string …") o tras "variant".
	dbusValue = regexp.MustCompile(`^\s*(?:variant\s+)?string "(.*)"\s*$`)
)

func dbusCall(args ...string) (string, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	out, err := exec.CommandContext(ctx, "dbus-send", append([]string{"--session", "--print-reply"}, args...)...).Output()
	return string(out), err
}

// mprisPlayer elige el reproductor: Spotify si está, si no el primero que haya.
func mprisPlayer() string {
	out, err := dbusCall("--dest=org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus.ListNames")
	if err != nil {
		return ""
	}
	var first string
	sc := bufio.NewScanner(strings.NewReader(out))
	for sc.Scan() {
		m := dbusString.FindStringSubmatch(sc.Text())
		if m == nil || !strings.HasPrefix(m[1], mprisPrefix) {
			continue
		}
		if m[1] == mprisPrefix+"spotify" {
			return m[1]
		}
		if first == "" {
			first = m[1]
		}
	}
	return first
}

func mprisGet(player, prop string) (string, error) {
	return dbusCall("--dest="+player, "/org/mpris/MediaPlayer2",
		"org.freedesktop.DBus.Properties.Get", "string:org.mpris.MediaPlayer2.Player", "string:"+prop)
}

// mprisField devuelve la primera cadena que sigue a la clave en la salida de dbus-send.
func mprisField(out, key string) string {
	lines := strings.Split(out, "\n")
	for i, l := range lines {
		if !strings.Contains(l, `"`+key+`"`) {
			continue
		}
		for _, next := range lines[i+1 : min(i+5, len(lines))] {
			if m := dbusValue.FindStringSubmatch(next); m != nil {
				return m[1]
			}
		}
	}
	return ""
}

// ── Carátula ────────────────────────────────────────────────────────────────
// La URL sale siempre de los metadatos del reproductor, nunca de la petición.

const (
	artSize   = 24
	artMaxLen = 5 << 20
)

var (
	artMu    sync.Mutex
	artCache = map[string][]byte{} // URL → PNG 24×24
)

func artID(u string) string {
	if u == "" {
		return ""
	}
	h := fnv.New64a()
	h.Write([]byte(u))
	return fmt.Sprintf("%x", h.Sum64())
}

// artFetch lee los bytes de una URL file:// o http(s)://.
func artFetch(raw string) ([]byte, error) {
	u, err := url.Parse(raw)
	if err != nil {
		return nil, err
	}
	switch u.Scheme {
	case "file":
		f, err := os.Open(u.Path)
		if err != nil {
			return nil, err
		}
		defer f.Close()
		return io.ReadAll(io.LimitReader(f, artMaxLen))
	case "http", "https":
		cl := &http.Client{Timeout: 5 * time.Second}
		resp, err := cl.Get(raw)
		if err != nil {
			return nil, err
		}
		defer resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			return nil, fmt.Errorf("art: http %d", resp.StatusCode)
		}
		b, err := io.ReadAll(io.LimitReader(resp.Body, artMaxLen+1))
		if err == nil && len(b) > artMaxLen {
			err = fmt.Errorf("art: más de 5 MB")
		}
		return b, err
	}
	return nil, fmt.Errorf("art: esquema no soportado %q", u.Scheme)
}

// artPNG reduce la imagen a 24×24 muestreando el centro de cada celda.
func artPNG(data []byte) ([]byte, error) {
	src, _, err := image.Decode(bytes.NewReader(data))
	if err != nil {
		return nil, err
	}
	b := src.Bounds()
	if b.Dx() == 0 || b.Dy() == 0 {
		return nil, fmt.Errorf("art: imagen vacía")
	}
	dst := image.NewRGBA(image.Rect(0, 0, artSize, artSize))
	for y := 0; y < artSize; y++ {
		for x := 0; x < artSize; x++ {
			sx := b.Min.X + (2*x+1)*b.Dx()/(2*artSize)
			sy := b.Min.Y + (2*y+1)*b.Dy()/(2*artSize)
			dst.Set(x, y, color.RGBAModel.Convert(src.At(sx, sy)))
		}
	}
	var buf bytes.Buffer
	if err := png.Encode(&buf, dst); err != nil {
		return nil, err
	}
	return buf.Bytes(), nil
}

func artFor(raw string) ([]byte, error) {
	artMu.Lock()
	if b, ok := artCache[raw]; ok {
		artMu.Unlock()
		return b, nil
	}
	artMu.Unlock()
	data, err := artFetch(raw)
	if err != nil {
		return nil, err
	}
	out, err := artPNG(data)
	if err != nil {
		return nil, err
	}
	artMu.Lock()
	if len(artCache) >= 32 { // pocas carátulas: se vacía si crece
		artCache = map[string][]byte{}
	}
	artCache[raw] = out
	artMu.Unlock()
	return out, nil
}

func mprisArtURL(player string) string {
	md, err := mprisGet(player, "Metadata")
	if err != nil {
		return ""
	}
	return mprisField(md, "mpris:artUrl")
}

func init() {
	extraRoutes = append(extraRoutes, func(mux *http.ServeMux, authed func(http.HandlerFunc) http.HandlerFunc) {
		mux.HandleFunc("/api/music/art", authed(func(w http.ResponseWriter, r *http.Request) {
			player := mprisPlayer()
			raw := ""
			if player != "" {
				raw = mprisArtURL(player)
			}
			if raw == "" {
				http.Error(w, "sin carátula", http.StatusNotFound)
				return
			}
			b, err := artFor(raw)
			if err != nil {
				http.Error(w, "carátula: "+err.Error(), http.StatusBadGateway)
				return
			}
			w.Header().Set("Content-Type", "image/png")
			w.Header().Set("Cache-Control", "no-store")
			w.Write(b)
		}))
		mux.HandleFunc("/api/music", authed(func(w http.ResponseWriter, r *http.Request) {
			player := mprisPlayer()
			switch r.Method {
			case http.MethodGet:
				res := map[string]string{"player": "", "status": "", "title": "", "artist": "", "art": ""}
				if player != "" {
					res["player"] = strings.TrimPrefix(player, mprisPrefix)
					if st, err := mprisGet(player, "PlaybackStatus"); err == nil {
						if m := dbusStatus.FindStringSubmatch(strings.TrimSpace(st)); m != nil {
							res["status"] = m[1] // Playing | Paused | Stopped
						}
					}
					if md, err := mprisGet(player, "Metadata"); err == nil {
						res["title"] = mprisField(md, "xesam:title")
						res["artist"] = mprisField(md, "xesam:artist")
						res["art"] = artID(mprisField(md, "mpris:artUrl"))
					}
				}
				sendJSON(w, res)
			case http.MethodPost:
				method := map[string]string{"playpause": "PlayPause", "next": "Next", "previous": "Previous"}[r.URL.Query().Get("cmd")]
				if method == "" {
					http.Error(w, "cmd desconocido", http.StatusBadRequest)
					return
				}
				if player == "" {
					http.Error(w, "sin reproductor", http.StatusNotFound)
					return
				}
				if _, err := dbusCall("--dest="+player, "/org/mpris/MediaPlayer2", "org.mpris.MediaPlayer2.Player."+method); err != nil {
					http.Error(w, "dbus: "+err.Error(), http.StatusBadGateway)
					return
				}
				w.WriteHeader(http.StatusNoContent)
			default:
				http.Error(w, "metodo no permitido", http.StatusMethodNotAllowed)
			}
		}))
	})
}
