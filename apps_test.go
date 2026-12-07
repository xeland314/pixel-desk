package main

import (
	"os"
	"path/filepath"
	"reflect"
	"testing"
)

func TestAppsConfigPaths(t *testing.T) {
	if got := appsConfigPaths("/x/apps.json"); !reflect.DeepEqual(got, []string{"/x/apps.json"}) {
		t.Errorf("con -config: %v", got)
	}
	t.Setenv("PIXEL_DESK_APPS", "/env/apps.json")
	t.Setenv("XDG_CONFIG_HOME", "/cfg")
	want := []string{"/env/apps.json", "/cfg/pixel-desk/apps.json", filepath.Join("config", "apps.json")}
	if got := appsConfigPaths(""); !reflect.DeepEqual(got, want) {
		t.Errorf("sin -config: %v, esperado %v", got, want)
	}
}

func TestLoadAppsFirstReadableWins(t *testing.T) {
	dir := t.TempDir()
	p := filepath.Join(dir, "apps.json")
	if err := os.WriteFile(p, []byte(`[{"id":"a","cmd":["true"]}]`), 0o644); err != nil {
		t.Fatal(err)
	}
	apps, src := loadApps([]string{filepath.Join(dir, "no-existe.json"), p})
	if src != p || len(apps) != 1 || apps[0].ID != "a" {
		t.Errorf("%v %s", apps, src)
	}
	if _, src := loadApps([]string{filepath.Join(dir, "no-existe.json")}); src != "embebida" {
		t.Errorf("sin archivos: %s", src)
	}
}
