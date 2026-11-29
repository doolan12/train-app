package com.doolan.train.training

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodItem
import com.doolan.train.food.Meal
import com.doolan.train.macros.MacroTargets
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/** Made-up history for trying the app out. */
data class SampleHistory(
    val sessions: List<Session>,
    val runs: List<RunLog>,
    val weights: List<WeightLog>,
    val food: List<FoodEntry>,
)

/**
 * Builds about [weeks] weeks of realistic-looking history ending yesterday:
 * workouts that progress (with one lift stalling near the end), runs that get a little faster,
 * a bodyweight trend towards the current weight, and a food diary close to the targets.
 */
object SampleData {
    const val SOURCE = "Sample"

    private val foods = mapOf(
        "oats" to FoodItem("Rolled oats, raw", SOURCE, 379.0, 13.2, 6.5, 67.7),
        "milk" to FoodItem("Milk, reduced fat", SOURCE, 47.0, 3.6, 1.4, 4.9),
        "banana" to FoodItem("Banana, raw", SOURCE, 94.0, 1.4, 0.3, 20.0),
        "eggs" to FoodItem("Eggs, whole, cooked", SOURCE, 140.0, 12.6, 9.9, 0.3),
        "toast" to FoodItem("Bread, wholemeal, toasted", SOURCE, 255.0, 10.5, 3.2, 43.0),
        "chicken" to FoodItem("Chicken breast, cooked", SOURCE, 165.0, 31.0, 3.6, 0.0),
        "rice" to FoodItem("Rice, white, cooked", SOURCE, 130.0, 2.4, 0.3, 28.6),
        "veg" to FoodItem("Mixed vegetables, cooked", SOURCE, 45.0, 2.5, 0.4, 7.0),
        "mince" to FoodItem("Beef mince, lean, cooked", SOURCE, 210.0, 27.0, 11.0, 0.0),
        "pasta" to FoodItem("Pasta, cooked", SOURCE, 155.0, 5.5, 0.9, 30.6),
        "salmon" to FoodItem("Salmon, cooked", SOURCE, 200.0, 25.0, 11.0, 0.0),
        "potato" to FoodItem("Potato, baked", SOURCE, 90.0, 2.5, 0.1, 19.0),
        "yoghurt" to FoodItem("Greek yoghurt, plain", SOURCE, 97.0, 9.0, 5.0, 4.0),
        "bar" to FoodItem("Protein bar", SOURCE, 380.0, 33.0, 13.0, 33.0),
        "apple" to FoodItem("Apple, raw", SOURCE, 52.0, 0.3, 0.2, 13.8),
        "wrap" to FoodItem("Wholemeal wrap", SOURCE, 290.0, 9.0, 6.5, 47.0),
        "tuna" to FoodItem("Tuna in springwater, drained", SOURCE, 110.0, 25.0, 1.0, 0.0),
    )

    /** Each menu: (meal, food key, grams at 2500 kcal a day). */
    private val menus: List<List<Triple<Meal, String, Double>>> = listOf(
        listOf(
            Triple(Meal.BREAKFAST, "oats", 80.0), Triple(Meal.BREAKFAST, "milk", 300.0), Triple(Meal.BREAKFAST, "banana", 120.0),
            Triple(Meal.LUNCH, "chicken", 180.0), Triple(Meal.LUNCH, "rice", 250.0), Triple(Meal.LUNCH, "veg", 150.0),
            Triple(Meal.DINNER, "mince", 180.0), Triple(Meal.DINNER, "pasta", 250.0), Triple(Meal.DINNER, "veg", 150.0),
            Triple(Meal.SNACKS, "yoghurt", 200.0), Triple(Meal.SNACKS, "apple", 150.0),
        ),
        listOf(
            Triple(Meal.BREAKFAST, "eggs", 150.0), Triple(Meal.BREAKFAST, "toast", 90.0),
            Triple(Meal.LUNCH, "wrap", 70.0), Triple(Meal.LUNCH, "tuna", 150.0), Triple(Meal.LUNCH, "veg", 100.0),
            Triple(Meal.DINNER, "salmon", 180.0), Triple(Meal.DINNER, "potato", 350.0), Triple(Meal.DINNER, "veg", 150.0),
            Triple(Meal.SNACKS, "bar", 60.0), Triple(Meal.SNACKS, "banana", 120.0), Triple(Meal.SNACKS, "milk", 250.0),
        ),
        listOf(
            Triple(Meal.BREAKFAST, "oats", 70.0), Triple(Meal.BREAKFAST, "yoghurt", 200.0), Triple(Meal.BREAKFAST, "banana", 120.0),
            Triple(Meal.LUNCH, "chicken", 170.0), Triple(Meal.LUNCH, "wrap", 70.0), Triple(Meal.LUNCH, "veg", 100.0),
            Triple(Meal.DINNER, "chicken", 180.0), Triple(Meal.DINNER, "rice", 280.0), Triple(Meal.DINNER, "veg", 150.0),
            Triple(Meal.SNACKS, "bar", 60.0), Triple(Meal.SNACKS, "apple", 150.0),
        ),
    )

    fun generate(
        today: LocalDate,
        program: Program,
        runPlan: RunProgram?,
        week: WeekPlan?,
        currentKg: Double,
        losing: Boolean,
        targets: MacroTargets?,
        weeks: Int = 8,
        random: Random = Random(42),
    ): SampleHistory {
        val start = today.minusDays(weeks * 7L)
        val dates = (0 until weeks * 7).map { start.plusDays(it.toLong()) }

        val liftDays = week?.days?.filter { it.kind == SessionKind.LIFT }?.map { it.dayOfWeek }?.takeIf { it.isNotEmpty() }
            ?: when (program.days.size) {
                2 -> listOf(1, 4)
                3 -> listOf(1, 3, 5)
                4 -> listOf(1, 2, 4, 5)
                else -> (1..program.days.size.coerceAtMost(6)).toList()
            }
        val runDays: List<Pair<Int, Int>> = week?.days
            ?.mapNotNull { d -> d.runIndex?.takeIf { d.kind != SessionKind.LIFT }?.let { d.dayOfWeek to it } }
            ?.takeIf { it.isNotEmpty() }
            ?: runPlan?.let { plan -> listOf(2, 4, 7).take(plan.runsPerWeek).mapIndexed { i, d -> d to i } }
            ?: emptyList()

        // ---- Lifting ----
        val allSlots = program.days.flatMap { it.slots }
        val stallId = allSlots.firstOrNull { it.role == SlotRole.MAIN && !it.lowerBody }?.exerciseId
        val weight = mutableMapOf<String, Double>()
        val reps = mutableMapOf<String, Int>()
        allSlots.forEach { s ->
            val base = when (s.role) {
                SlotRole.MAIN -> if (s.lowerBody) 0.95 * currentKg else 0.7 * currentKg
                SlotRole.SECONDARY -> if (s.lowerBody) 0.6 * currentKg else 0.4 * currentKg
                SlotRole.ACCESSORY -> 0.15 * currentKg
            }
            weight.putIfAbsent(s.exerciseId, roundTo(base, s.incrementKg.coerceAtLeast(1.0)))
            reps.putIfAbsent(s.exerciseId, s.repMin)
        }
        val sessions = mutableListOf<Session>()
        var dayIndex = 0
        dates.forEach { d ->
            if (d.dayOfWeek.value !in liftDays || random.nextDouble() < 0.08) return@forEach
            val wk = ((d.toEpochDay() - start.toEpochDay()) / 7).toInt() + 1
            val day = program.days[dayIndex % program.days.size]
            val logs = day.slots.map { slot ->
                val id = slot.exerciseId
                val w = weight.getValue(id)
                val r = reps.getValue(id)
                val stalled = id == stallId && wk > weeks - 3
                val sets = (0 until slot.sets).map { i ->
                    val last = i == slot.sets - 1
                    val got = if (stalled) max(1, slot.repMin - (if (last) 1 else 0)) else r
                    SetLog(w, if (last && !stalled && random.nextDouble() < 0.25) max(1, got - 1) else got)
                }
                if (!stalled) {
                    if (sets.all { it.reps >= slot.repMax }) {
                        weight[id] = w + slot.incrementKg
                        reps[id] = slot.repMin
                    } else {
                        reps[id] = (r + 1).coerceAtMost(slot.repMax)
                    }
                }
                ExerciseLog(id, slot.sets, slot.repMin, slot.repMax, sets)
            }
            sessions += Session(d.toString(), dayIndex % program.days.size, day.name, wk, logs)
            dayIndex++
        }

        // ---- Running ----
        val runs = mutableListOf<RunLog>()
        if (runPlan != null && runPlan.weeks.isNotEmpty()) {
            dates.forEach { d ->
                val slot = runDays.firstOrNull { it.first == d.dayOfWeek.value } ?: return@forEach
                if (random.nextDouble() < 0.1) return@forEach
                val wk = ((d.toEpochDay() - start.toEpochDay()) / 7).toInt() + 1
                val planWeek = runPlan.weeks[(wk - 1).coerceAtMost(runPlan.weeks.size - 1)]
                val run = planWeek.runs.getOrNull(slot.second) ?: return@forEach
                val km = (run.distanceKm * (0.95 + random.nextDouble() * 0.1) * 10).roundToInt() / 10.0
                val basePace = when (run.type) {
                    RunType.INTERVALS -> 330
                    RunType.TEMPO -> 320
                    RunType.TIME_TRIAL -> 300
                    RunType.STEADY -> 350
                    RunType.LONG -> 380
                    RunType.EASY, RunType.RECOVERY -> 370
                }
                val pace = basePace - wk * 3 + random.nextInt(-8, 9)
                runs += RunLog(d.toString(), wk, slot.second, run.type, run.distanceKm, km, (pace * km).roundToInt())
            }
        }

        // ---- Bodyweight ----
        val startKg = currentKg + if (losing) 2.6 else -1.8
        val weights = dates.mapIndexedNotNull { i, d ->
            if (random.nextDouble() < 0.25) return@mapIndexedNotNull null
            val trend = startKg + (currentKg - startKg) * i / (dates.size - 1)
            WeightLog(d.toString(), ((trend + random.nextDouble(-0.5, 0.5)) * 10).roundToInt() / 10.0)
        }

        // ---- Food ----
        val scale = (targets?.calories ?: 2500) / 2500.0
        val food = dates.flatMapIndexed { i, d ->
            if (random.nextDouble() < 0.15) return@flatMapIndexed emptyList()
            val menu = menus[(i + random.nextInt(2)) % menus.size]
            val dayScale = scale * (0.9 + random.nextDouble() * 0.2)
            val skipSnacks = random.nextDouble() < 0.2
            menu.filter { !(skipSnacks && it.first == Meal.SNACKS) }.map { (meal, key, g) ->
                FoodEntry(d.toString(), meal, foods.getValue(key), max(5.0, (g * dayScale / 5).roundToInt() * 5.0))
            }
        }

        return SampleHistory(sessions, runs, weights, food)
    }

    private fun roundTo(x: Double, step: Double): Double = max(step, (x / step).roundToInt() * step)
}
