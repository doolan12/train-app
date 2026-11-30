package com.doolan.train.data

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import com.doolan.train.training.Measurement
import com.doolan.train.training.RunLog
import com.doolan.train.training.Session
import com.doolan.train.training.WeightLog
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Your logs as spreadsheet files (CSV), zipped together. Opens in Excel or Google Sheets. */
object CsvExport {
    fun cell(v: Any?): String {
        val s = when (v) {
            null -> ""
            is Double -> String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.')
            else -> v.toString()
        }
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    private fun row(vararg v: Any?) = v.joinToString(",") { cell(it) }

    fun workouts(sessions: List<Session>, name: (String) -> String): String = buildString {
        appendLine(row("date", "day", "week", "minutes", "exercise", "set", "kg", "reps_or_seconds", "reps_left", "drop_set", "timed"))
        sessions.sortedBy { it.date }.forEach { s ->
            s.exercises.forEach { e ->
                e.sets.forEachIndexed { i, set ->
                    appendLine(
                        row(
                            s.date, s.dayName, s.week, s.minutes, name(e.exerciseId), i + 1, set.weightKg, set.reps,
                            set.rir, if (set.drop) "yes" else "", if (e.timed) "yes" else "",
                        ),
                    )
                }
            }
        }
    }

    fun runs(runs: List<RunLog>): String = buildString {
        appendLine(row("date", "type", "planned_km", "km", "seconds", "pace_min_per_km", "climb_m"))
        runs.sortedBy { it.date }.forEach { r ->
            val pace = if (r.distanceKm > 0) r.durationSec / 60.0 / r.distanceKm else null
            appendLine(row(r.date, r.type.name.lowercase(), r.plannedKm, r.distanceKm, r.durationSec, pace, r.climbM))
        }
    }

    fun food(entries: List<FoodEntry>): String = buildString {
        appendLine(row("date", "meal", "food", "source", "grams", "kcal", "protein_g", "fat_g", "carbs_g"))
        entries.sortedBy { it.date }.forEach { e ->
            val t = FoodMath.entry(e)
            appendLine(row(e.date, e.meal.label, e.food.name, e.food.source, e.grams, t.kcal, t.protein, t.fat, t.carbs))
        }
    }

    fun body(weights: List<WeightLog>, measures: List<Measurement>): String = buildString {
        appendLine(row("date", "weight_kg", "waist_cm", "chest_cm", "arm_cm", "thigh_cm", "calf_cm", "body_fat_pct"))
        val dates = (weights.map { it.date } + measures.map { it.date }).distinct().sorted()
        dates.forEach { d ->
            val w = weights.firstOrNull { it.date == d }
            val m = measures.firstOrNull { it.date == d }
            appendLine(row(d, w?.kg, m?.waistCm, m?.chestCm, m?.armCm, m?.thighCm, m?.calfCm, m?.bodyFatPct))
        }
    }

    /** Writes all four CSV files into one zip. */
    fun writeZip(out: OutputStream, files: Map<String, String>) {
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    fun exportTo(
        file: File,
        sessions: List<Session>,
        runs: List<RunLog>,
        food: List<FoodEntry>,
        weights: List<WeightLog>,
        measures: List<Measurement>,
        name: (String) -> String,
    ) {
        file.outputStream().use {
            writeZip(
                it,
                linkedMapOf(
                    "workouts.csv" to workouts(sessions, name),
                    "runs.csv" to runs(runs),
                    "food.csv" to food(food),
                    "body.csv" to body(weights, measures),
                ),
            )
        }
    }
}
