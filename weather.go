// Clima real en la ventana de la pared: GET /api/weather devuelve
// {"code","is_day","temp","wind","ok"} desde Open-Meteo (sin clave).
//
// Ubicación: $PIXEL_DESK_WEATHER, $XDG_CONFIG_HOME/pixel-desk/weather.json
// (por defecto ~/.config/pixel-desk/weather.json), ./config/weather.json y, si
// no hay ninguno, el config/weather.json embebido. Solo se envían al servicio
// las coordenadas de ese archivo; nada que identifique al usuario.
// El resultado se guarda 15 min; si falla, ok:false (la ventana no cambia).
package main

import (
	_ "embed"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"sync"
	"time"
)

//go:embed config/weather.json
var defaultWeather []byte

const (
	weatherTTL     = 15 * time.Minute
	weatherTimeout = 8 * time.Second
	weatherURL     = "https://api.open-meteo.com/v1/forecast"
)

type weatherLoc struct {
	Latitude  float64 `json:"latitude"`
	Longitude float64 `json:"longitude"`
}

type weatherOut struct {
	Code  int     `json:"code"`
	Cat   string  `json:"cat"`
	IsDay bool    `json:"is_day"`
	Temp  float64 `json:"temp"`
	Wind  float64 `json:"wind"`
	OK    bool    `json:"ok"`
}

// weatherCategory agrupa los códigos WMO: clear, cloudy, fog, rain
// (llovizna y lluvia), storm, snow.
func weatherCategory(code int) string {
	switch {
	case code == 0 || code == 1:
		return "clear"
	case code == 2 || code == 3:
		return "cloudy"
	case code == 45 || code == 48:
		return "fog"
	case code >= 51 && code <= 67, code >= 80 && code <= 82:
		return "rain"
	case code >= 71 && code <= 77, code == 85 || code == 86:
		return "snow"
	case code >= 95 && code <= 99:
		return "storm"
	}
	return "cloudy"
}

func weatherConfigPaths() []string {
	var paths []string
	if p := os.Getenv("PIXEL_DESK_WEATHER"); p != "" {
		paths = append(paths, p)
	}
	if cfg := os.Getenv("XDG_CONFIG_HOME"); cfg != "" {
		paths = append(paths, filepath.Join(cfg, "pixel-desk", "weather.json"))
	} else if home, err := os.UserHomeDir(); err == nil {
		paths = append(paths, filepath.Join(home, ".config", "pixel-desk", "weather.json"))
	}
	return append(paths, filepath.Join("config", "weather.json"))
}

func loadWeatherLoc() weatherLoc {
	data := defaultWeather
	for _, p := range weatherConfigPaths() {
		if b, err := os.ReadFile(p); err == nil {
			data = b
			break
		}
	}
	var l weatherLoc
	if err := json.Unmarshal(data, &l); err != nil || l.Latitude < -90 || l.Latitude > 90 || l.Longitude < -180 || l.Longitude > 180 {
		l = weatherLoc{}
		_ = json.Unmarshal(defaultWeather, &l)
	}
	return l
}

func fetchWeather(loc weatherLoc) (weatherOut, error) {
	u := fmt.Sprintf("%s?latitude=%.4f&longitude=%.4f&current=weather_code,is_day,temperature_2m,wind_speed_10m",
		weatherURL, loc.Latitude, loc.Longitude)
	cl := &http.Client{Timeout: weatherTimeout}
	resp, err := cl.Get(u)
	if err != nil {
		return weatherOut{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return weatherOut{}, fmt.Errorf("estado %d", resp.StatusCode)
	}
	var r struct {
		Current struct {
			Code  int     `json:"weather_code"`
			IsDay int     `json:"is_day"`
			Temp  float64 `json:"temperature_2m"`
			Wind  float64 `json:"wind_speed_10m"`
		} `json:"current"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 64<<10)).Decode(&r); err != nil {
		return weatherOut{}, err
	}
	c := r.Current
	return weatherOut{Code: c.Code, Cat: weatherCategory(c.Code), IsDay: c.IsDay == 1, Temp: c.Temp, Wind: c.Wind, OK: true}, nil
}

var weatherCache struct {
	sync.Mutex
	at  time.Time
	val weatherOut
}

func currentWeather() weatherOut {
	c := &weatherCache
	c.Lock()
	defer c.Unlock()
	age := time.Since(c.at)
	if c.val.OK && age < weatherTTL {
		return c.val
	}
	// Tras un fallo no se reintenta durante un minuto.
	if !c.val.OK && !c.at.IsZero() && age < time.Minute {
		return c.val
	}
	v, err := fetchWeather(loadWeatherLoc())
	if err != nil {
		log.Printf("clima: %v", err)
		if c.val.OK && age < 2*weatherTTL {
			return c.val // dato algo viejo, mejor que nada
		}
		c.at = time.Now()
		c.val = weatherOut{}
		return c.val
	}
	c.at = time.Now()
	c.val = v
	return v
}

func init() {
	extraRoutes = append(extraRoutes, func(mux *http.ServeMux, authed func(http.HandlerFunc) http.HandlerFunc) {
		mux.HandleFunc("/api/weather", authed(func(w http.ResponseWriter, r *http.Request) {
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(currentWeather())
		}))
	})
}
