// Qué cuartos se muestran y en qué orden.
//
// Se lee de $PIXEL_DESK_LAYOUT, $XDG_CONFIG_HOME/pixel-desk/layout.json (por
// defecto ~/.config/pixel-desk/layout.json), ./config/layout.json y, si no hay
// ninguno, del config/layout.json embebido (todos los cuartos). Formato:
//
//	{"rooms": ["desk", "board", "monitor", "calendar", "rack"]}
//
// El escritorio va siempre el primero aunque no esté en la lista: es la escena
// y no se puede quitar. Los ids desconocidos o repetidos se ignoran. Una lista
// vacía (o un archivo ilegible) deja solo el escritorio / todos, respectivamente.
// Se lee al arrancar: tras editarlo hay que reiniciar pixel-desk.
package main

import (
	_ "embed"
	"encoding/json"
	"log"
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

//go:embed config/layout.json
var defaultLayout []byte

// knownRooms son los cuartos que existen, en su orden por defecto.
var knownRooms = []string{"desk", "board", "monitor", "calendar", "rack"}

func layoutConfigPaths() []string {
	var paths []string
	if p := os.Getenv("PIXEL_DESK_LAYOUT"); p != "" {
		paths = append(paths, p)
	}
	if cfg := os.Getenv("XDG_CONFIG_HOME"); cfg != "" {
		paths = append(paths, filepath.Join(cfg, "pixel-desk", "layout.json"))
	} else if home, err := os.UserHomeDir(); err == nil {
		paths = append(paths, filepath.Join(home, ".config", "pixel-desk", "layout.json"))
	}
	return append(paths, filepath.Join("config", "layout.json"))
}

// parseLayout devuelve la lista de cuartos activos, con "desk" primero.
// ok=false si el JSON no se entiende (el llamador usa entonces el embebido).
func parseLayout(data []byte) (rooms []string, ok bool) {
	var l struct {
		Rooms *[]string `json:"rooms"`
	}
	if err := json.Unmarshal(data, &l); err != nil || l.Rooms == nil {
		return nil, false
	}
	known := map[string]bool{}
	for _, id := range knownRooms {
		known[id] = true
	}
	rooms = []string{"desk"}
	seen := map[string]bool{"desk": true}
	for _, id := range *l.Rooms {
		id = strings.ToLower(strings.TrimSpace(id))
		if seen[id] {
			continue
		}
		if !known[id] {
			log.Printf("layout: cuarto desconocido %q (válidos: %s)", id, strings.Join(knownRooms, ", "))
			continue
		}
		seen[id] = true
		rooms = append(rooms, id)
	}
	return rooms, true
}

// loadLayout devuelve los cuartos activos y de qué archivo salieron.
func loadLayout() ([]string, string) {
	for _, p := range layoutConfigPaths() {
		b, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		if rooms, ok := parseLayout(b); ok {
			return rooms, p
		}
		log.Printf("layout: %s no es válido, uso el de serie", p)
		break
	}
	if rooms, ok := parseLayout(defaultLayout); ok {
		return rooms, "embebido"
	}
	return append([]string(nil), knownRooms...), "embebido"
}

// resolveRoom traduce -room (número en la lista activa, empezando en 1, o id
// como "rack") a la posición 1-based dentro de rooms. Si no existe, 1.
func resolveRoom(arg string, rooms []string) int {
	arg = strings.ToLower(strings.TrimSpace(arg))
	if n, err := strconv.Atoi(arg); err == nil {
		if n >= 1 && n <= len(rooms) {
			return n
		}
		return 1
	}
	for i, id := range rooms {
		if id == arg {
			return i + 1
		}
	}
	if arg != "" {
		log.Printf("-room %q: ese cuarto no está activo, arranco en el escritorio", arg)
	}
	return 1
}
