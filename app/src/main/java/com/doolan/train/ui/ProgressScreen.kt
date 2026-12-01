package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.doolan.train.food.FoodEntry
import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.BodyWeight
import com.doolan.train.training.ExerciseRepo
import com.doolan.train.training.WeightLog
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import com.doolan.train.training.Progress
import com.doolan.train.training.RunLog
import com.doolan.train.training.Session
import com.doolan.train.training.formatKg
import com.doolan.train.training.formatKm
import com.doolan.train.training.formatPace
import java.time.LocalDate
import kotlin.math.roundToInt

private fun halfKg(v: Double) = formatKg((v * 2).roundToInt() / 2.0) + " kg"

/** Charts of your lifts, runs and food, under History > Progress. */
@Composable
fun ProgressContent(
    sessions: List<Session>,
    runs: List<RunLog>,
    food: List<FoodEntry>,
    targets: MacroTargets?,
    repo: ExerciseRepo?,
    weights: List<WeightLog>,
    program: com.doolan.train.training.Program? = null,
    measures: List<com.doolan.train.training.Measurement> = emptyList(),
    onMeasure: (com.doolan.train.training.Measurement) -> Unit = {},
    onLogWeight: (Double) -> Unit,
) {
    val today = LocalDate.now()
    val insights = com.doolan.train.training.Insights
    val thisWeek = insights.weekStart(today)
    val planned = program?.daysPerWeek ?: 0
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Weekly report ----
        SectionTitle("Weekly report")
        WeekReportCard(insights.report(thisWeek, sessions, planned, runs, food, weights), repo, "This week")
        WeekReportCard(insights.report(thisWeek.minusWeeks(1), sessions, planned, runs, food, weights), repo, "Last week")
        MuscleSetsCard(insights.weeklySets(sessions, thisWeek, repo, program?.options?.priority.orEmpty().toSet()))
        BalanceCard(insights.balance(sessions, today, repo))
        BodyMapCard(
            com.doolan.train.training.Analytics.muscleStates(
                sessions, today, repo, program?.options?.priority.orEmpty().toSet(),
            ),
        )
        ActivityHeatmapCard(com.doolan.train.training.Analytics.activity(sessions, runs, today), today)

        // ---- Bodyweight ----
        SectionTitle("Bodyweight")
        var kg by rememberSaveable { mutableStateOf("") }
        val entered = kg.toDoubleOrNull()?.takeIf { it in 30.0..300.0 }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = kg,
                onValueChange = { input -> kg = input.filter { it.isDigit() || it == '.' }.take(5) },
                label = { Text("Today's weight") },
                suffix = { Text("kg") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    entered?.let(onLogWeight)
                    kg = ""
                },
                enabled = entered != null,
            ) { Text("Log") }
        }
        val avg = BodyWeight.average7(weights, today)
        if (avg == null) {
            Text(
                "Weigh yourself first thing in the morning, a few times a week. Your macros will use your 7-day average.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            val change = BodyWeight.twoWeekChange(weights, today)
            Text(
                "7-day average: ${formatKg(BodyWeight.oneDecimal(avg))} kg" +
                    (change?.let {
                        val c = BodyWeight.oneDecimal(it)
                        when {
                            c < 0 -> " · down ${formatKg(-c)} kg in 2 weeks"
                            c > 0 -> " · up ${formatKg(c)} kg in 2 weeks"
                            else -> " · no change in 2 weeks"
                        }
                    } ?: "") + ". Your macros use this average.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        WeightProgressCard(weights, today)

        BodySection(measures, onMeasure)

        // ---- Lifts ----
        SectionTitle("Lifts")
        val exercises = Progress.loggedExercises(sessions)
        if (exercises.isEmpty()) {
            Text("Finish a workout on the Lift tab to see your lifts here.", style = MaterialTheme.typography.bodySmall)
        } else {
            var chosen by rememberSaveable { mutableStateOf(exercises.first()) }
            val ex = if (chosen in exercises) chosen else exercises.first()
            ChipRow(exercises.map { repo?.name(it) ?: it.replace('_', ' ') }, exercises.indexOf(ex)) { chosen = exercises[it] }
            var showMax by rememberSaveable { mutableStateOf(false) }
            ChipRow(listOf("Heaviest weight", "Estimated 1-rep max"), if (showMax) 1 else 0) { showMax = it == 1 }
            val heaviest = Progress.heaviest(sessions, ex)
            val maxes = Progress.bestOneRepMax(sessions, ex)
            LineChart(if (showMax) maxes else heaviest, ::halfKg)
            val best = maxes.mapNotNull { it.value }.maxOrNull()
            best?.let {
                val pct = com.doolan.train.training.Analytics.percentOfBodyweight(it, BodyWeight.average7(weights, today))
                Text(
                    "Best estimated one-rep max: ${halfKg(it)} (worked out from your reps, not lifted for real)" +
                        (pct?.let { p -> ". That's ${(p * 100).roundToInt()}% of your bodyweight." } ?: "."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (heaviest.size < 3) {
                Text("Log a few more sessions to see a trend.", style = MaterialTheme.typography.bodySmall)
            }
        }

        // ---- Running ----
        SectionTitle("Running")
        if (runs.isEmpty()) {
            Text("Log a run on the Run tab to see your running here.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Kilometres per week (last 8 weeks)", style = MaterialTheme.typography.labelLarge)
            BarChart(Progress.weeklyKm(runs, today), null, { "${formatKm(it)} km" })
            Text("Pace on each run (lower is faster)", style = MaterialTheme.typography.labelLarge)
            LineChart(Progress.pace(runs), { formatPace(1.0, it.roundToInt()) })
        }

        // ---- Food ----
        SectionTitle("Food")
        val calories = Progress.dailyCalories(food, today)
        if (calories.all { it.value == null }) {
            Text("Log food on the Food tab to see your calories here.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Calories each day (last 14 days)", style = MaterialTheme.typography.labelLarge)
            BarChart(calories, targets?.calories?.toDouble(), { "${it.roundToInt()} kcal" })
            if (targets != null) {
                Text("The dashed line is your daily target. Empty days had nothing logged.", style = MaterialTheme.typography.bodySmall)
            }
            Progress.averageProtein(food, today)?.let { p ->
                Text(
                    "Average protein on logged days: ${p.roundToInt()} g" +
                        (targets?.let { " (target ${it.proteinG} g)" } ?: "") + ".",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
