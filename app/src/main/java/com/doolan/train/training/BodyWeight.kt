package com.doolan.train.training

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.roundToInt

@Serializable
data class WeightLog(
    /** ISO date, e.g. 2026-11-29 */
    val date: String,
    val kg: Double,
)

/** Bodyweight logging: one weigh-in per day, smoothed with a 7-day average. */
object BodyWeight {

    /** Adds or replaces the weigh-in for [date]. Keeps the list oldest first. */
    fun upsert(list: List<WeightLog>, date: LocalDate, kg: Double): List<WeightLog> =
        (list.filter { it.date != date.toString() } + WeightLog(date.toString(), kg)).sortedBy { it.date }

    /** Average of weigh-ins in the 7 days ending [day], or null if there are none. */
    fun average7(list: List<WeightLog>, day: LocalDate): Double? {
        val from = day.minusDays(6).toString()
        val to = day.toString()
        val inWindow = list.filter { it.date in from..to }
        return if (inWindow.isEmpty()) null else inWindow.map { it.kg }.average()
    }

    /** Change in the 7-day average over the last 2 weeks (negative = lost), or null if not enough data. */
    fun twoWeekChange(list: List<WeightLog>, today: LocalDate): Double? {
        val now = average7(list, today) ?: return null
        val before = average7(list, today.minusDays(14)) ?: return null
        return now - before
    }

    /** Weigh-ins in the last [days] days, oldest first, for the chart. */
    fun series(list: List<WeightLog>, today: LocalDate, days: Int = 60): List<ChartPoint> {
        val from = today.minusDays((days - 1).toLong()).toString()
        return list.filter { it.date >= from && it.date <= today.toString() }
            .mapNotNull { w ->
                runCatching { LocalDate.parse(w.date) }.getOrNull()?.let { ChartPoint(Progress.shortDate(it), it, w.kg) }
            }
    }

    /** Rounds to one decimal place, e.g. 84.26 -> 84.3 */
    fun oneDecimal(kg: Double): Double = (kg * 10).roundToInt() / 10.0
}

/** Tape measurements in cm. Any can be left blank. Body fat (%) can come from Garmin scales via Health Connect. */
@Serializable
data class Measurement(
    val date: String,
    val waistCm: Double? = null,
    val chestCm: Double? = null,
    val armCm: Double? = null,
    val thighCm: Double? = null,
    val calfCm: Double? = null,
    val bodyFatPct: Double? = null,
)

object Measurements {
    /** Each measurement with its label, for display and charts. */
    val FIELDS: List<Pair<String, (Measurement) -> Double?>> = listOf(
        "Waist" to { m -> m.waistCm },
        "Chest" to { m -> m.chestCm },
        "Arm" to { m -> m.armCm },
        "Thigh" to { m -> m.thighCm },
        "Calf" to { m -> m.calfCm },
        "Body fat %" to { m -> m.bodyFatPct },
    )

    /** Adds or merges the entry for its date (blank fields keep the earlier value from that day). */
    fun upsert(list: List<Measurement>, m: Measurement): List<Measurement> {
        val old = list.firstOrNull { it.date == m.date }
        val merged = if (old == null) m else Measurement(
            m.date,
            m.waistCm ?: old.waistCm, m.chestCm ?: old.chestCm, m.armCm ?: old.armCm,
            m.thighCm ?: old.thighCm, m.calfCm ?: old.calfCm, m.bodyFatPct ?: old.bodyFatPct,
        )
        return (list.filter { it.date != m.date } + merged).sortedBy { it.date }
    }

    /** "Waist: 84 cm (−2 since 1/11)" style change from the first to the latest reading. */
    fun change(list: List<Measurement>, pick: (Measurement) -> Double?): Pair<Double, Double>? {
        val with = list.filter { pick(it) != null }
        if (with.isEmpty()) return null
        val first = pick(with.first())!!
        val last = pick(with.last())!!
        return last to (last - first)
    }
}
