package com.doolan.train.training

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ReminderTimeTest {

    @Test
    fun laterTheSameSunday() {
        // Sunday 29 Nov 2026, 2:19pm -> 6pm today
        assertEquals(
            LocalDateTime.of(2026, 11, 29, 18, 0),
            ReminderTime.next(LocalDateTime.of(2026, 11, 29, 14, 19), 18),
        )
    }

    @Test
    fun nextSundayOnceTheTimeHasPassed() {
        assertEquals(
            LocalDateTime.of(2026, 12, 6, 18, 0),
            ReminderTime.next(LocalDateTime.of(2026, 11, 29, 18, 0), 18),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 6, 18, 0),
            ReminderTime.next(LocalDateTime.of(2026, 11, 29, 21, 30), 18),
        )
    }

    @Test
    fun fromMidweek() {
        // Wednesday 2 Dec 2026 -> Sunday 6 Dec, 8pm
        assertEquals(
            LocalDateTime.of(2026, 12, 6, 20, 0),
            ReminderTime.next(LocalDateTime.of(2026, 12, 2, 9, 0), 20),
        )
    }

    @Test
    fun labels() {
        assertEquals("6pm", ReminderTime.label(18))
        assertEquals("4pm", ReminderTime.label(16))
        assertEquals("12pm", ReminderTime.label(12))
    }
}
