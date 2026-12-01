package com.doolan.train.data

import com.doolan.train.training.ExerciseLog
import com.doolan.train.training.Session
import com.doolan.train.training.SetLog
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Brings workout history in from other apps' CSV exports: Strong, Hevy and FitNotes. */
object Importers {
    enum class Source(val label: String) { STRONG("Strong"), HEVY("Hevy"), FITNOTES("FitNotes") }

    data class Result(val source: Source, val sessions: List<Session>, val skippedRows: Int)

    /** One row after reading, before grouping into workouts. */
    private data class Row(
        val date: LocalDate,
        val workout: String,
        val exercise: String,
        val kg: Double,
        val reps: Int,
        val seconds: Int,
        val drop: Boolean,
        val warmup: Boolean,
    )

    /**
     * Reads a CSV export. [match] turns another app's exercise name into a Forge exercise id
     * (or a made-up id when there's no match, so nothing is lost).
     */
    fun parse(text: String, match: (String) -> String): Result? {
        val lines = csv(text.removePrefix("﻿"))
        if (lines.isEmpty()) return null
        val header = lines.first().map { it.trim().lowercase(Locale.ROOT) }
        val source = when {
            "exercise_title" in header && "start_time" in header -> Source.HEVY
            "exercise name" in header && "set order" in header -> Source.STRONG
            "exercise" in header && header.any { it.startsWith("weight") } && "category" in header -> Source.FITNOTES
            else -> return null
        }
        fun col(vararg names: String) = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } }
        var skipped = 0
        val rows = lines.drop(1).mapNotNull { r ->
            fun at(i: Int?) = i?.let { r.getOrNull(it)?.trim() }.orEmpty()
            val row = runCatching {
                when (source) {
                    Source.STRONG -> {
                        val w = col("weight", "weight (kg)", "weight (lbs)")
                        Row(
                            date = parseDate(at(col("date"))),
                            workout = at(col("workout name")).ifEmpty { "Workout" },
                            exercise = at(col("exercise name")),
                            kg = toKg(at(w), header.getOrNull(w ?: -1)?.contains("lb") == true),
                            reps = at(col("reps")).toDoubleOrNull()?.toInt() ?: 0,
                            seconds = at(col("seconds")).toDoubleOrNull()?.toInt() ?: 0,
                            drop = false,
                            warmup = at(col("set order")).equals("W", ignoreCase = true),
                        )
                    }
                    Source.HEVY -> {
                        val type = at(col("set_type")).lowercase(Locale.ROOT)
                        Row(
                            date = parseDate(at(col("start_time"))),
                            workout = at(col("title")).ifEmpty { "Workout" },
                            exercise = at(col("exercise_title")),
                            kg = at(col("weight_kg")).toDoubleOrNull() ?: toKg(at(col("weight_lbs")), true),
                            reps = at(col("reps")).toDoubleOrNull()?.toInt() ?: 0,
                            seconds = at(col("duration_seconds")).toDoubleOrNull()?.toInt() ?: 0,
                            drop = type == "dropset",
                            warmup = type == "warmup",
                        )
                    }
                    Source.FITNOTES -> {
                        val w = col("weight (kgs)", "weight (kg)", "weight (lbs)", "weight")
                        Row(
                            date = parseDate(at(col("date"))),
                            workout = "Workout",
                            exercise = at(col("exercise")),
                            kg = toKg(at(w), header.getOrNull(w ?: -1)?.contains("lb") == true),
                            reps = at(col("reps")).toDoubleOrNull()?.toInt() ?: 0,
                            seconds = parseTime(at(col("time"))),
                            drop = false,
                            warmup = false,
                        )
                    }
                }
            }.getOrNull()
            // Warm-ups, cardio and empty rows aren't working sets.
            if (row == null || row.exercise.isBlank() || row.warmup || (row.reps <= 0 && row.seconds <= 0)) {
                skipped++
                null
            } else {
                row
            }
        }
        val sessions = rows.groupBy { it.date to it.workout }.map { (key, sets) ->
            val exercises = sets.groupBy { it.exercise }.map { (name, list) ->
                val timed = list.all { it.reps <= 0 && it.seconds > 0 }
                val logs = list.map { SetLog(it.kg, if (timed) it.seconds else it.reps, drop = it.drop) }
                val reps = logs.filter { !it.drop }.map { it.reps }.ifEmpty { listOf(8) }
                ExerciseLog(match(name), logs.count { !it.drop }, reps.min(), reps.max(), logs, timed)
            }
            Session(date = key.first.toString(), dayIndex = -1, dayName = key.second, week = 0, exercises = exercises)
        }.sortedBy { it.date }
        return Result(source, sessions, skipped)
    }

    /** Adds imported sessions, skipping any day that already has a workout of the same name. */
    fun merge(existing: List<Session>, imported: List<Session>): List<Session> {
        val have = existing.map { it.date to it.dayName }.toSet()
        return (existing + imported.filter { (it.date to it.dayName) !in have }).sortedBy { it.date }
    }

    /** Matches another app's exercise name to the closest Forge exercise by shared words. */
    fun matcher(names: Map<String, String>): (String) -> String {
        val norm = names.entries.map { (id, name) -> id to words(name) }
        return { raw ->
            val w = words(raw)
            val exact = norm.firstOrNull { it.second == w }?.first
            val close = if (w.isEmpty()) {
                null
            } else {
                norm.map { (id, nw) -> id to (w.intersect(nw).size * 2 - (nw - w).size) }
                    .filter { it.second >= 2 * w.size - 1 }
                    .maxByOrNull { it.second }?.first
            }
            exact ?: close ?: raw.trim().replace(Regex("[^A-Za-z0-9]+"), "_")
        }
    }

    private fun words(s: String): Set<String> =
        s.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() && it !in setOf("the", "a", "with", "on", "of", "and") }
            .map { it.removeSuffix("s") }.toSet()

    private fun toKg(v: String, lbs: Boolean): Double {
        val n = v.replace(",", ".").toDoubleOrNull() ?: 0.0
        return if (lbs) Math.round(n * 0.453592 * 4) / 4.0 else n
    }

    private val FORMATS = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    )

    private fun parseDate(s: String): LocalDate {
        runCatching { return LocalDate.parse(s.take(10)) }
        for (f in FORMATS) runCatching { return LocalDateTime.parse(s, f).toLocalDate() }
        error("bad date $s")
    }

    /** "0:01:30" or "90" → seconds. */
    private fun parseTime(s: String): Int {
        if (s.isBlank()) return 0
        val parts = s.split(":").mapNotNull { it.toDoubleOrNull() }
        return parts.fold(0.0) { acc, p -> acc * 60 + p }.toInt()
    }

    /** Small CSV reader: commas or semicolons, quoted fields with "" escapes, newlines inside quotes. */
    fun csv(text: String): List<List<String>> {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val sep = if (firstLine.count { it == ';' } > firstLine.count { it == ',' }) ';' else ','
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' -> quoted = !quoted
                !quoted && c == sep -> {
                    row.add(cell.toString())
                    cell.clear()
                }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row.add(cell.toString())
                    cell.clear()
                    if (row.any { it.isNotBlank() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        row.add(cell.toString())
        if (row.any { it.isNotBlank() }) rows.add(row)
        return rows
    }
}
