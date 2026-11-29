package com.doolan.train.training

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

object ReminderTime {
    /** Hours offered for the Sunday reminder (24-hour clock). */
    val HOURS = (16..21).toList()
    const val DEFAULT_HOUR = 18

    /** The next Sunday at [hour]:00 that is after [now]. */
    fun next(now: LocalDateTime, hour: Int): LocalDateTime {
        var at = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(hour, 0)
        if (!at.isAfter(now)) at = at.plusWeeks(1)
        return at
    }

    /** 18 -> "6pm" */
    fun label(hour: Int): String = when {
        hour == 0 -> "12am"
        hour < 12 -> "${hour}am"
        hour == 12 -> "12pm"
        else -> "${hour - 12}pm"
    }
}
