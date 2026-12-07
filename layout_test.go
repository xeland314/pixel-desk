package main

import (
	"reflect"
	"testing"
)

func TestParseLayout(t *testing.T) {
	cases := []struct {
		in   string
		want []string
		ok   bool
	}{
		{`{"rooms":["desk","board","monitor","calendar","rack"]}`, []string{"desk", "board", "monitor", "calendar", "rack"}, true},
		{`{"rooms":["rack","board"]}`, []string{"desk", "rack", "board"}, true},                           // desk se antepone, el orden se respeta
		{`{"rooms":["board","desk","Board"," rack ","cocina"]}`, []string{"desk", "board", "rack"}, true}, // repetidos y desconocidos fuera
		{`{"rooms":[]}`, []string{"desk"}, true},
		{`{}`, nil, false},
		{`no es json`, nil, false},
	}
	for _, c := range cases {
		got, ok := parseLayout([]byte(c.in))
		if ok != c.ok || !reflect.DeepEqual(got, c.want) {
			t.Errorf("%s: %v %v, esperado %v %v", c.in, got, ok, c.want, c.ok)
		}
	}
}

func TestDefaultLayoutHasAllRooms(t *testing.T) {
	got, ok := parseLayout(defaultLayout)
	if !ok || !reflect.DeepEqual(got, knownRooms) {
		t.Errorf("layout embebido: %v %v", got, ok)
	}
}

func TestResolveRoom(t *testing.T) {
	rooms := []string{"desk", "board", "rack"}
	cases := map[string]int{"1": 1, "3": 3, "4": 1, "0": 1, "rack": 3, "RACK": 3, "monitor": 1, "": 1}
	for arg, want := range cases {
		if got := resolveRoom(arg, rooms); got != want {
			t.Errorf("-room %q: %d, esperado %d", arg, got, want)
		}
	}
}
