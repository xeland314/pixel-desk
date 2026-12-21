package main

import (
	"bytes"
	"strings"
	"testing"
)

const catJSON = `{"v":2,"name":"Azul","palette":["#4060ff","#ffffff","#f9e6c6","#edc699","#483025","#ff80a0"],"extra":["#00ff00"],"ov":{"0":[[0,0,7],[18,20,0]]}}`

func TestParseCat(t *testing.T) {
	old := strings.Replace(catJSON, `"v":2,`, ``, 1)
	good := map[string]string{ // archivo → color de la nariz
		catJSON:             "#ff80a0",
		"[" + catJSON + "]": "#ff80a0",
		old:                 "#ffffff",
		"<script>\nwindow.PixelDeskDesigns = [" + old + "," + catJSON + "];\n</script><p>[": "#ffffff",
	}
	for in, nose := range good {
		d, err := parseCat([]byte(in))
		if err != nil || d.Name != "Azul" || d.Palette[5] != nose || len(d.Ov["0"]) != 2 {
			t.Errorf("%.40s: %+v %v", in, d, err)
		}
	}
	for _, in := range []string{"", "{}", "[]", "hola", `{"palette":["#fff"]}`, strings.Replace(catJSON, "#ffffff", "url(x)", 1)} {
		if _, err := parseCat([]byte(in)); err == nil {
			t.Errorf("%q debería fallar", in)
		}
	}
}

func TestCatSheet(t *testing.T) {
	orig, _ := catImage("dark/night/cat.png")
	same, err := catSheet(catPresets()[0], "dark", "night")
	if err != nil || !bytes.Equal(orig.Pix, same.Pix) {
		t.Fatalf("Michi debe salir igual que horneado (%v)", err)
	}
	d, _ := parseCat([]byte(catJSON))
	day, _ := catSheet(d, "dark", "day")
	f := [2]int{323, 81} // cuadro 0
	if c := day.NRGBAAt(f[0], f[1]); c.G != 255 || c.R != 0 || c.A != 255 {
		t.Errorf("píxel pintado: %v", c)
	}
	if c := day.NRGBAAt(f[0]+18, f[1]+20); c.A != 0 {
		t.Errorf("píxel borrado: %v", c)
	}
	roles, _ := catImage("cat-roles.png")
	for i := 0; i < len(day.Pix); i += 4 { // los costados son cuerpo, no rayas
		if roles.Pix[i] == 1 && day.Pix[i+3] > 0 && day.Pix[i+2] < day.Pix[i] {
			t.Fatalf("cuerpo que no es azul en %d: %v", i/4, day.Pix[i:i+4])
		}
	}
}

func TestCatPresets(t *testing.T) {
	for _, c := range catPresets() {
		if len(c.Palette) != 6 || c.ID == "" || c.Name == "" {
			t.Errorf("%+v", c)
		}
	}
}
