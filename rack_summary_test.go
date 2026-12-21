package main

import "testing"

func TestRackSummaryVacio(t *testing.T) {
	s := &rackState{chk: map[string]*rackChk{}}
	got := s.summary()
	if got["bad"] != 0 || got["warn"] != 0 || got["ok"] != 0 || got["total"] != 0 {
		t.Fatalf("esperaba todo a 0, obtuve %v", got)
	}
}
