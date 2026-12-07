package main

import (
	"strings"
	"testing"
	"time"
)

const testICS = "BEGIN:VCALENDAR\r\n" +
	"BEGIN:VEVENT\r\nUID:a1\r\nDTSTART;VALUE=DATE:20261120\r\nDTEND;VALUE=DATE:20261123\r\nSUMMARY:Viaje\\, largo\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a2\r\nDTSTART:20261116T150000Z\r\nDTEND:20261116T160000Z\r\nSUMMARY:Reunion UTC\r\n" +
	" con linea plegada\r\nDESCRIPTION:linea1\\nlinea2\r\nBEGIN:VALARM\r\nTRIGGER:-PT10M\r\nSUMMARY:no\r\nEND:VALARM\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a3\r\nDTSTART;TZID=America/Guayaquil:20261117T090000\r\nDTEND;TZID=America/Guayaquil:20261117T100000\r\nSUMMARY:Local TZ\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a4\r\nDTSTART:20261102T100000\r\nSUMMARY:Semanal LU y MI\r\nRRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=6\r\nEXDATE:20261111T100000\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a5\r\nDTSTART;VALUE=DATE:20261201\r\nSUMMARY:Cada 2 meses\r\nRRULE:FREQ=MONTHLY;INTERVAL=2;UNTIL=20270601\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a6\r\nDTSTART;VALUE=DATE:20261205\r\nSUMMARY:Diario\r\nRRULE:FREQ=DAILY;INTERVAL=3;COUNT=4\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a8\r\nDTSTART;VALUE=DATE:20261202\r\nSUMMARY:Ver semanal desfasado\r\nRRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a9\r\nDTSTART;VALUE=DATE:20261202\r\nSUMMARY:Mensual con BYDAY\r\nRRULE:FREQ=MONTHLY;BYDAY=MO\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:b1\r\nDTSTART;VALUE=DATE:20261203\r\nSUMMARY:Jueves a lunes\r\nRRULE:FREQ=WEEKLY;BYDAY=SU,MO\r\nEND:VEVENT\r\n" +
	"BEGIN:VEVENT\r\nUID:a7\r\nDTSTART;VALUE=DATE:20261206\r\nSUMMARY:Cancelado\r\nSTATUS:CANCELLED\r\nEND:VEVENT\r\n" +
	"END:VCALENDAR\r\n"

func TestParseICS(t *testing.T) {
	time.Local = time.UTC
	evs := parseICS(testICS, calFeed{ID: "t", Title: "T", Color: "cyan"})
	byTitle := map[string][]calEvent{}
	for _, e := range evs {
		byTitle[e.Title] = append(byTitle[e.Title], e)
		if e.Feed != "t" || e.Color != "cyan" {
			t.Errorf("feed/color mal: %+v", e)
		}
	}
	// día completo de 3 días (DTEND exclusivo): 20, 21, 22
	if v := byTitle["Viaje, largo"]; len(v) != 3 || v[0].Date != "2026-11-20" || v[2].Date != "2026-11-22" || v[0].Time != "" {
		t.Errorf("viaje: %+v", v)
	}
	if v := byTitle["Reunion UTCcon linea plegada"]; len(v) != 1 || v[0].Time != "15:00" || v[0].End != "16:00" || v[0].Note != "linea1\nlinea2" {
		t.Errorf("utc: %+v", v)
	}
	// 09:00 Guayaquil (UTC-5) = 14:00 UTC
	if v := byTitle["Local TZ"]; len(v) != 1 || v[0].Time != "14:00" {
		t.Errorf("tzid: %+v", v)
	}
	v := byTitle["Semanal LU y MI"]
	// un solo evento con BYDAY → days, COUNT real (la fecha saltada cuenta)
	if len(v) != 1 || v[0].Repeat != "weekly" || v[0].Date != "2026-11-02" || v[0].Count != 6 || v[0].Until != "" ||
		len(v[0].Days) != 2 || v[0].Days[0] != 1 || v[0].Days[1] != 3 || len(v[0].Skip) != 1 || v[0].Skip[0] != "2026-11-11" {
		t.Errorf("semanal: %+v", v)
	}
	if v := byTitle["Jueves a lunes"]; len(v) != 1 || v[0].Date != "2026-12-06" || len(v[0].Days) != 2 || v[0].Days[0] != 0 {
		t.Errorf("byday desde otro día: %+v", v)
	}
	if v := byTitle["Ver semanal desfasado"]; len(v) != 1 || v[0].Repeat != "" {
		t.Errorf("semana desfasada: %+v", v)
	}
	if v := byTitle["Mensual con BYDAY"]; len(v) != 1 || v[0].Repeat != "" {
		t.Errorf("mensual byday: %+v", v)
	}
	if v := byTitle["Cada 2 meses"]; len(v) != 1 || v[0].Repeat != "monthly" || v[0].Every != 2 || v[0].Until != "2027-06-01" {
		t.Errorf("mensual: %+v", v)
	}
	if v := byTitle["Diario"]; len(v) != 1 || v[0].Repeat != "daily" || v[0].Every != 3 || v[0].Count != 4 || v[0].Date != "2026-12-05" {
		t.Errorf("diario: %+v", v)
	}
	if _, ok := byTitle["Cancelado"]; ok {
		t.Error("el cancelado no debe salir")
	}
	if _, ok := byTitle["no"]; ok {
		t.Error("el VALARM no debe contarse")
	}
}

func TestSanitize(t *testing.T) {
	in := []calEvent{
		{ID: "1", Date: "2026-02-30", Title: "malo"},
		{ID: "", Date: "2026-02-10", Title: "sin id"},
		{ID: "2", Date: "2026-02-10", Time: "25:00", End: "10:00", Title: strings.Repeat("x", 500), Color: "nope", Repeat: "daily"},
		{ID: "3", Date: "2026-02-10", Title: "feed", Feed: "x"},
		{ID: "4", Date: "2026-02-10", Title: "raro", Repeat: "hourly", Every: 5, Count: 3},
	}
	out := calSanitize(in)
	if len(out) != 2 || out[0].Time != "" || out[0].End != "" || out[0].Color != "orange" || out[0].Repeat != "daily" || len([]rune(out[0].Title)) != 200 {
		t.Errorf("sanitize: %+v", out)
	}
	if out[1].Repeat != "" || out[1].Every != 0 || out[1].Count != 0 {
		t.Errorf("repeat desconocido: %+v", out[1])
	}
}

func TestSanitizeRepeatFields(t *testing.T) {
	base := calEvent{ID: "a", Date: "2026-02-10", Title: "t", Color: "cyan"}
	mk := func(f func(e *calEvent)) calEvent {
		e := base
		f(&e)
		return calSanitize([]calEvent{e})[0]
	}
	// valores fuera de rango o inválidos se descartan
	e := mk(func(e *calEvent) {
		e.Repeat, e.Every, e.Count, e.Until = "daily", 100, 1000, "2026-13-01"
		e.Days, e.Dates = []int{1}, []string{"2026-03-01"}
	})
	if e.Every != 0 || e.Count != 0 || e.Until != "" || e.Days != nil || e.Dates != nil {
		t.Errorf("daily: %+v", e)
	}
	e = mk(func(e *calEvent) { e.Repeat, e.Every, e.Count, e.Until = "monthly", 2, 999, "2027-01-01" })
	if e.Every != 2 || e.Count != 999 || e.Until != "2027-01-01" {
		t.Errorf("límites válidos: %+v", e)
	}
	// weekly: days únicos, ordenados y 0-6
	e = mk(func(e *calEvent) { e.Repeat, e.Days = "weekly", []int{5, 1, 5, 7, -1, 0} })
	if len(e.Days) != 3 || e.Days[0] != 0 || e.Days[1] != 1 || e.Days[2] != 5 {
		t.Errorf("days: %+v", e.Days)
	}
	// dates: válidas, únicas, ordenadas; sin every/count/until/days
	e = mk(func(e *calEvent) {
		e.Repeat, e.Every, e.Count, e.Until, e.Days = "dates", 3, 4, "2027-01-01", []int{1}
		e.Dates = []string{"2026-05-02", "2026-02-30", "2026-03-01", "2026-05-02", "basura"}
		e.Skip = []string{"2026-03-01", "x", "2026-03-01"}
	})
	if len(e.Dates) != 2 || e.Dates[0] != "2026-03-01" || e.Dates[1] != "2026-05-02" || e.Every != 0 || e.Count != 0 || e.Until != "" || e.Days != nil {
		t.Errorf("dates: %+v", e)
	}
	if len(e.Skip) != 1 || e.Skip[0] != "2026-03-01" {
		t.Errorf("skip: %+v", e.Skip)
	}
	// máximo 366 fechas
	many := make([]string, 0, 500)
	for d := time.Date(2027, 1, 1, 0, 0, 0, 0, time.UTC); len(many) < 500; d = d.AddDate(0, 0, 1) {
		many = append(many, d.Format("2006-01-02"))
	}
	e = mk(func(e *calEvent) { e.Repeat, e.Dates = "dates", many })
	if len(e.Dates) != 366 {
		t.Errorf("máx. fechas: %d", len(e.Dates))
	}
	// sin repetición no se guarda nada de la serie
	e = mk(func(e *calEvent) {
		e.Repeat, e.Every, e.Count, e.Days, e.Skip = "none", 2, 3, []int{1}, []string{"2026-03-01"}
	})
	if e.Every != 0 || e.Count != 0 || e.Days != nil || e.Skip != nil {
		t.Errorf("none: %+v", e)
	}
}
