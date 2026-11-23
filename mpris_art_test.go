package main

import (
	"bytes"
	"image"
	"image/color"
	"image/png"
	"testing"
)

func TestArtPNG(t *testing.T) {
	src := image.NewRGBA(image.Rect(0, 0, 100, 60))
	for y := 0; y < 60; y++ {
		for x := 0; x < 100; x++ {
			src.Set(x, y, color.RGBA{uint8(x * 2), uint8(y * 4), 0, 255})
		}
	}
	var in bytes.Buffer
	if err := png.Encode(&in, src); err != nil {
		t.Fatal(err)
	}
	out, err := artPNG(in.Bytes())
	if err != nil {
		t.Fatal(err)
	}
	img, err := png.Decode(bytes.NewReader(out))
	if err != nil {
		t.Fatal(err)
	}
	if b := img.Bounds(); b.Dx() != artSize || b.Dy() != artSize {
		t.Fatalf("tamaño %v", b)
	}
}

func TestArtFetchEsquema(t *testing.T) {
	if _, err := artFetch("ftp://x/y.png"); err == nil {
		t.Fatal("debería rechazar ftp")
	}
}
