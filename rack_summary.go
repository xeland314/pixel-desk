package main

import (
	"net/http"
	"time"
)

// summary cuenta los nodos por nivel (a partir de status()). Los que aún no se
// han comprobado solo salen en 'total'.
func (s *rackState) summary() map[string]int {
	bad, warn, ok := 0, 0, 0
	nodes, _ := s.status()["nodes"].(map[string]any)
	for _, v := range nodes {
		m, _ := v.(map[string]any)
		switch m["level"] {
		case "bad":
			bad++
		case "warn":
			warn++
		case "ok":
			ok++
		}
	}
	return map[string]int{"bad": bad, "warn": warn, "ok": ok, "total": len(nodes)}
}

func init() {
	extraRoutes = append(extraRoutes, func(mux *http.ServeMux, authed func(http.HandlerFunc) http.HandlerFunc) {
		// Resumen barato para el escritorio. Las comprobaciones solo corren
		// mientras alguien consulta, así que esto también las mantiene vivas.
		mux.HandleFunc("/api/rack/summary", authed(func(w http.ResponseWriter, r *http.Request) {
			rk.reload()
			rk.mu.Lock()
			rk.lastReq = time.Now()
			rk.mu.Unlock()
			rk.tick()
			w.Header().Set("Cache-Control", "no-store")
			sendJSON(w, rk.summary())
		}))
	})
}
