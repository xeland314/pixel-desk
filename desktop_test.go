package main

import (
	"maps"
	"os"
	"path/filepath"
	"slices"
	"testing"
)

func TestValidIcon(t *testing.T) {
	dir := t.TempDir()
	os.WriteFile(filepath.Join(dir, "Mi nota.txt"), nil, 0o644)
	os.WriteFile(filepath.Join(dir, ".oculto"), nil, 0o644)
	cases := map[string]bool{"Mi nota.txt": true, "otro": false, "": false, ".": false, "..": false, "../x": false, "/etc/passwd": false, ".oculto": false}
	for id, want := range cases {
		if got := validIcon(dir, id); got != want {
			t.Errorf("%q: %v, esperado %v", id, got, want)
		}
	}
	if validIcon("", "Mi nota.txt") {
		t.Error("sin carpeta no hay iconos")
	}
}

func TestParseDeskLayout(t *testing.T) {
	cases := []struct {
		in      string
		icons   bool
		widgets []string
	}{
		{`{"rooms":["desk"]}`, true, knownWidgets},
		{`{"icons":false}`, false, knownWidgets},
		{`{"icons":true,"widgets":[]}`, true, nil},
		{`{"widgets":["sys","sys","cocina"]}`, true, []string{"sys"}},
		{`roto`, true, knownWidgets},
	}
	for _, c := range cases {
		icons, widgets := parseDeskLayout([]byte(c.in))
		if icons != c.icons || !slices.Equal(widgets, c.widgets) {
			t.Errorf("%s: %v %v, esperado %v %v", c.in, icons, widgets, c.icons, c.widgets)
		}
	}
}

func TestParseLoad(t *testing.T) {
	got := parseLoad("cpu  10 1 5 80 4 0 0 0 7 7\ncpu0 1 1 1 1 1 1 1 1\n", "MemTotal: 4 kB\nMemFree: 1 kB\nMemAvailable: 3 kB\n")
	want := map[string]uint64{"total": 100, "idle": 84, "mem_total": 4096, "mem_used": 1024}
	if !maps.Equal(got, want) {
		t.Errorf("%v, esperado %v", got, want)
	}
}

func TestSlotsIgnoresBrokenFile(t *testing.T) {
	t.Setenv("XDG_DATA_HOME", t.TempDir())
	os.WriteFile(slotsFile(), []byte(`{"a":[1,2]}`), 0o644)
	if s := readSlots(); s["a"] != [2]int{1, 2} {
		t.Errorf("huecos: %v", s)
	}
	os.WriteFile(slotsFile(), []byte(`{"a":`), 0o644)
	if s := readSlots(); len(s) != 0 {
		t.Errorf("archivo roto: %v", s)
	}
}
