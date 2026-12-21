package main

import (
	"os"
	"path/filepath"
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

func TestParseIconsFlag(t *testing.T) {
	cases := map[string]bool{`{"rooms":["desk"]}`: true, `{"icons":true}`: true, `{"icons":false}`: false, `roto`: true}
	for in, want := range cases {
		if got := parseIconsFlag([]byte(in)); got != want {
			t.Errorf("%s: %v, esperado %v", in, got, want)
		}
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
