package com.oneinbox.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object Snooze {
    data class Option(val label: String, val at: Long)

    /**
     * Snooze choices relative to [now]. "Start of next week" uses the user's first work day
     * ([weekStart], Sunday by default for Israel; set Monday elsewhere).
     */
    fun options(now: Long, zone: ZoneId = ZoneId.systemDefault(), weekStart: DayOfWeek = DayOfWeek.SUNDAY): List<Option> {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        fun at(day: ZonedDateTime, h: Int) = day.with(LocalTime.of(h, 0)).toInstant().toEpochMilli()
        val list = mutableListOf(Option("Later today", now + 3 * 3_600_000L))
        if (t.hour < 17) list += Option("This evening", at(t, 18))
        list += Option("Tomorrow morning", at(t.plusDays(1), 8))
        list += Option("Start of next week", at(t.with(TemporalAdjusters.next(weekStart)), 9))
        list += Option("In a week", at(t.plusDays(7), 8))
        return list
    }

    fun describe(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val d = Instant.ofEpochMilli(at).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = d.format(DateTimeFormatter.ofPattern("HH:mm", locale))
        return when (d.toLocalDate()) {
            today -> time
            today.plusDays(1) -> "tomorrow $time"
            else -> d.format(DateTimeFormatter.ofPattern("EEE d MMM", locale)) + " " + time
        }
    }
}
