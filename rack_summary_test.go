package main

import "testing"

func TestRackSummaryVacio(t *testing.T) {
	s := &rackState{chk: map[string]*rackChk{}}
	got := s.summary()
	if got["bad"] != 0 || got["warn"] != 0 {
		t.Fatalf("esperaba 0/0, obtuve %v", got)
	}
}
