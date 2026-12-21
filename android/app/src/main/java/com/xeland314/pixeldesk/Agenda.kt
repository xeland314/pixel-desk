package com.xeland314.pixeldesk

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.CalendarContract.Instances
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.Executors

data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean)

/** La hoja del calendario de pared. Sin evento, [time] va vacío. */
data class Page(val month: String, val weekday: String, val day: Int, val time: String, val title: String) {
    companion object {
        private const val LATE_MS = 15 * 60_000L

        fun of(events: List<Event>, now: Long, zone: ZoneId, locale: Locale): Page {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            fun weekday(d: LocalDate) = short { d.dayOfWeek.getDisplayName(TextStyle.SHORT, it) }(locale)
            /** Los de todo el día vienen en UTC. */
            fun date(e: Event) = Instant.ofEpochMilli(e.begin).atZone(if (e.allDay) ZoneOffset.UTC else zone).toLocalDate()
            fun lastDate(e: Event) = Instant.ofEpochMilli(e.end - 1).atZone(ZoneOffset.UTC).toLocalDate()

            val next = events
                // Empezado hace un rato ya no avisa de nada: paso al siguiente.
                .filter { if (it.allDay) !lastDate(it).isBefore(today) else it.end > now && it.begin > now - LATE_MS }
                // En el mismo día, lo que tiene hora va antes que lo de todo el día.
                .minWithOrNull(compareBy({ maxOf(date(it), today) }, { it.allDay }, { it.begin }))
            val time = next?.let {
                val d = maxOf(date(it), today)
                val clock = if (it.allDay) "" else LocalDateTime.ofInstant(Instant.ofEpochMilli(it.begin), zone).let { t -> "%d:%02d".format(Locale.ROOT, t.hour, t.minute) }
                (if (d == today) clock.ifEmpty { "HOY" } else "${weekday(d)} $clock").trim()
            }
            val month = short { today.month.getDisplayName(TextStyle.SHORT, it) }(locale)
            return Page(month, weekday(today), today.dayOfMonth, time.orEmpty(), next?.title.orEmpty())
        }

        /** Tres letras; en inglés si el idioma no se puede escribir con la letra 3×5. */
        private fun short(name: (Locale) -> String): (Locale) -> String = { locale ->
            Text35.clean(name(locale)).take(3).takeIf { it.length >= 2 } ?: Text35.clean(name(Locale.ENGLISH)).take(3)
        }
    }
}

/** Los próximos eventos del calendario del teléfono, si hay permiso. */
class Agenda private constructor(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var watching = false
    private var readAt = 0L

    /** Lista nueva en cada lectura. */
    var events: List<Event> = emptyList()
        private set

    val allowed get() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Vuelve a leer si hace rato de la última vez; los cambios llegan solos. */
    fun refresh(force: Boolean = false) {
        if (!allowed) {
            events = emptyList()
            return
        }
        if (!watching) {
            watching = true
            context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, object : ContentObserver(main) {
                override fun onChange(self: Boolean) = refresh(force = true)
            })
        }
        val now = SystemClock.elapsedRealtime()
        if (!force && readAt != 0L && now - readAt < STALE_MS) return
        readAt = now
        worker.execute {
            val found = read()
            main.post { events = found }
        }
    }

    private fun read(): List<Event> {
        // Desde un día antes: los de todo el día empiezan en hora UTC.
        val now = System.currentTimeMillis()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - DAY_MS)
            ContentUris.appendId(it, now + 7 * DAY_MS)
        }.build()
        return try {
            context.contentResolver.query(
                uri, arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY),
                "${Instances.VISIBLE} = 1 AND (${Instances.SELF_ATTENDEE_STATUS} IS NULL OR ${Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED})",
                null, Instances.BEGIN,
            )?.use { c ->
                generateSequence { if (c.moveToNext()) Event(c.getString(0).orEmpty(), c.getLong(1), c.getLong(2), c.getInt(3) == 1) else null }.toList()
            }.orEmpty()
        } catch (e: SecurityException) {          // permiso retirado mientras leía
            Log.w("PixelDesk", "sin acceso al calendario", e)
            emptyList()
        }
    }

    companion object {
        private const val DAY_MS = 24 * 3600_000L
        private const val STALE_MS = 30 * 60_000L
        private var instance: Agenda? = null

        /** Solo desde el hilo principal. */
        fun get(context: Context) = instance ?: Agenda(context.applicationContext).also { instance = it }
    }
}
