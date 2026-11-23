package main

import "testing"

func TestWeatherCategory(t *testing.T) {
	cases := map[int]string{
		0: "clear", 1: "clear", 2: "cloudy", 3: "cloudy", 45: "fog", 48: "fog",
		51: "rain", 55: "rain", 63: "rain", 80: "rain", 82: "rain",
		71: "snow", 77: "snow", 85: "snow", 95: "storm", 99: "storm", 1234: "cloudy",
	}
	for code, want := range cases {
		if got := weatherCategory(code); got != want {
			t.Errorf("código %d: %s, esperado %s", code, got, want)
		}
	}
}
