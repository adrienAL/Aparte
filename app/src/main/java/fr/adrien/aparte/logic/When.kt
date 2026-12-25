package fr.adrien.aparte.logic

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Dates en français et raccourcis de planification. */
object When {
    private val fr = Locale.FRENCH
    private fun f(p: String) = DateTimeFormatter.ofPattern(p, fr)

    fun local(ms: Long, z: ZoneId = ZoneId.systemDefault()): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), z)
    fun millis(t: LocalDateTime, z: ZoneId = ZoneId.systemDefault()): Long = t.atZone(z).toInstant().toEpochMilli()

    fun time(t: LocalDateTime): String = t.format(f("H:mm"))

    fun day(d: LocalDate, today: LocalDate): String = when {
        d == today -> "Aujourd'hui"
        d == today.minusDays(1) -> "Hier"
        d == today.plusDays(1) -> "Demain"
        d.year == today.year || d.isAfter(today) && d.isBefore(today.plusMonths(6)) -> d.format(f("EEE d MMM")).replaceFirstChar { it.uppercase() }
        else -> d.format(f("d MMM yyyy"))
    }

    /** « 16:42 », « Hier », « lun. 21 déc. » pour la liste des conversations. */
    fun short(t: LocalDateTime, now: LocalDateTime): String = if (t.toLocalDate() == now.toLocalDate()) time(t) else day(t.toLocalDate(), now.toLocalDate())

    /** « demain à 9:00 » */
    fun sentence(t: LocalDateTime, now: LocalDateTime): String = day(t.toLocalDate(), now.toLocalDate()).replaceFirstChar { it.lowercase(fr) } + " à " + time(t)

    data class Preset(val label: String, val at: LocalDateTime)

    fun presets(now: LocalDateTime): List<Preset> = buildList {
        add(Preset("Dans 1 h", roundUp(now.plusHours(1))))
        val evening = now.toLocalDate().atTime(19, 0)
        if (now.isBefore(evening.minusMinutes(30))) add(Preset("Ce soir", evening))
        add(Preset("Demain matin", now.toLocalDate().plusDays(1).atTime(9, 0)))
        val monday = now.toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        if (monday != now.toLocalDate().plusDays(1)) add(Preset("Lundi", monday.atTime(9, 0)))
    }

    /** Arrondi aux 5 minutes supérieures, pas de la roulette. */
    fun roundUp(t: LocalDateTime): LocalDateTime {
        val base = t.withSecond(0).withNano(0)
        val up = if (base == t) base else base.plusMinutes(1)
        return up.plusMinutes(((5 - up.minute % 5) % 5).toLong())
    }

    fun of(day: LocalDate, hour: Int, minute: Int): LocalDateTime = day.atTime(LocalTime.of(hour, minute))
}
