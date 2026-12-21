package com.xeland314.pixeldesk

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AgendaTest {
    private val zone = ZoneId.of("America/Guayaquil")
    private val es = Locale.forLanguageTag("es-EC")
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private fun utc(s: String) = LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun timed(title: String, from: String, to: String) = Event(title, ms(from), ms(to), false)
    private fun page(now: String, vararg e: Event) = Page.of(e.toList(), ms(now), zone, es)
    private val now = "2026-12-13T14:00"            // domingo

    @Test fun onlyTheDate() = assertEquals(Page("DIC", "DOM", 13, "", ""), page(now))

    @Test fun nextEventToday() {
        val p = page(now, timed("Cena", "2026-12-13T20:00", "2026-12-13T21:00"), timed("Dentista", "2026-12-13T16:30", "2026-12-13T17:00"))
        assertEquals("16:30" to "Dentista", p.time to p.title)
    }

    @Test fun anEventWellUnderwayGivesWayToTheNext() {
        val late = timed("Reunión", "2026-12-13T13:00", "2026-12-13T15:00")
        assertEquals("", page(now, late).time)
        assertEquals("Cena", page(now, late, timed("Cena", "2026-12-13T20:00", "2026-12-13T21:00")).title)
        assertEquals("Reunión", page("2026-12-13T13:10", late).title)
    }

    @Test fun otherDaysShowTheWeekday() =
        assertEquals("LUN 9:05", page(now, timed("Clase", "2026-12-14T09:05", "2026-12-14T10:00")).time)

    @Test fun allDayEventsUseTheirOwnDate() {
        val today = Event("Feriado", utc("2026-12-13T00:00"), utc("2026-12-14T00:00"), true)
        val yesterday = Event("Ayer", utc("2026-12-12T00:00"), utc("2026-12-13T00:00"), true)
        assertEquals("HOY" to "Feriado", page(now, yesterday, today).let { it.time to it.title })
        // De noche en Guayaquil ya es otro día en UTC; sigue siendo hoy.
        assertEquals("Feriado", page("2026-12-13T22:00", today).title)
        // Lo que tiene hora va antes.
        assertEquals("Cena", page(now, today, timed("Cena", "2026-12-13T20:00", "2026-12-13T21:00")).title)
    }

    @Test fun languagesWithoutGlyphsFallBackToEnglish() =
        assertEquals("DEC" to "SUN", Page.of(emptyList(), ms(now), zone, Locale.forLanguageTag("ru")).let { it.month to it.weekday })

    @Test fun textIsCleanedAndWrapped() {
        assertEquals("CUMPLE DE NONA", Text35.clean("Cumple de «Ñoña» 🎂"))
        assertEquals(listOf("CITA CON", "EL", "OTORRINOL"), Text35.wrap("Cita con el otorrinolaringólogo", 9, 3))
        assertEquals(emptyList<String>(), Text35.wrap("", 9, 3))
    }
}
