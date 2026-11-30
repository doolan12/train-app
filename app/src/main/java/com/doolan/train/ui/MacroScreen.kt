@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.doolan.train.data.ProfileStore
import androidx.compose.runtime.mutableIntStateOf
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.formatKm
import java.time.LocalDate
import kotlin.math.roundToInt
import com.doolan.train.macros.ActivityLevel
import com.doolan.train.macros.Goal
import com.doolan.train.macros.MacroCalculator
import com.doolan.train.macros.MacroTargets
import com.doolan.train.macros.Sex

@Composable
fun MacroScreen(store: ProfileStore, trainingStore: TrainingStore, onBack: (() -> Unit)? = null) {
    val weekPlan = remember { trainingStore.loadWeekPlan() }
    val runPlan = remember { trainingStore.loadRunProgram() }
    val saved = remember { store.loadProfile() }
    val savedCustom = remember { store.loadCustom() }

    var age by rememberSaveable { mutableStateOf(saved?.age?.toString() ?: "") }
    var sex by rememberSaveable { mutableStateOf(saved?.sex ?: Sex.MALE) }
    var height by rememberSaveable { mutableStateOf(saved?.heightCm?.let(::trim) ?: "") }
    var weight by rememberSaveable { mutableStateOf(saved?.weightKg?.let(::trim) ?: "") }
    var activity by rememberSaveable { mutableStateOf(saved?.activity ?: ActivityLevel.MODERATE) }
    var goal by rememberSaveable { mutableStateOf(saved?.goal ?: Goal.MAINTAIN) }
    var days by rememberSaveable { mutableStateOf(saved?.trainingDays ?: 3) }

    var allowBelowFloor by rememberSaveable { mutableStateOf(store.allowBelowFloor) }
    var useCustom by rememberSaveable { mutableStateOf(store.useCustom) }
    var cCal by rememberSaveable { mutableStateOf(savedCustom?.calories?.toString() ?: "") }
    var cProtein by rememberSaveable { mutableStateOf(savedCustom?.proteinG?.toString() ?: "") }
    var cFat by rememberSaveable { mutableStateOf(savedCustom?.fatG?.toString() ?: "") }
    var cCarbs by rememberSaveable { mutableStateOf(savedCustom?.carbsG?.toString() ?: "") }
    var savedMessage by remember { mutableStateOf<String?>(null) }

    var useWeekPlan by rememberSaveable { mutableStateOf(store.useWeekPlan) }
    var sport by rememberSaveable { mutableIntStateOf(store.sportSessions) }

    // With a Week plan: activity comes from weights + other sport, and running is added from distance.
    val planActive = weekPlan != null && useWeekPlan
    val liftDays = weekPlan?.liftDays ?: 0
    val weeklyKm = if (planActive && (weekPlan?.runsPerWeek ?: 0) > 0 && runPlan != null) {
        val wk = RunPlanner.weekNumber(runPlan, LocalDate.now()).coerceIn(1, runPlan.weeks.size)
        runPlan.weeks[wk - 1].totalKm
    } else {
        0.0
    }
    val effectiveActivity = if (planActive) MacroCalculator.activityFromSessions(liftDays + sport) else activity

    val (profile, problem) = MacroCalculator.parseProfile(age, sex, height, weight, effectiveActivity, goal, days)
    val runKcal = profile?.let { MacroCalculator.runKcalPerDay(it.weightKg, weeklyKm) } ?: 0.0
    val result = profile?.let { MacroCalculator.calculate(it, allowBelowFloor, runKcal) }

    val customTargets = run {
        val c = cCal.toIntOrNull()
        val p = cProtein.toIntOrNull()
        val f = cFat.toIntOrNull()
        val cb = cCarbs.toIntOrNull()
        if (c != null && p != null && f != null && cb != null) MacroTargets(c, p, f, cb) else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Targets") },
                navigationIcon = { if (onBack != null) TextButton(onClick = onBack) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("About you")
            NumberField("Age", age, { age = it; savedMessage = null }, "years", decimal = false)
            ChipRow(Sex.entries.map { it.label }, sex.ordinal) { sex = Sex.entries[it]; savedMessage = null }
            NumberField("Height", height, { height = it; savedMessage = null }, "cm")
            NumberField("Bodyweight", weight, { weight = it; savedMessage = null }, "kg")

            SectionTitle("Activity level")
            if (weekPlan != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Use my week plan", modifier = Modifier.weight(1f))
                    Switch(checked = useWeekPlan, onCheckedChange = { useWeekPlan = it; savedMessage = null })
                }
            }
            if (planActive) {
                Text("Other sport each week, like soccer", style = MaterialTheme.typography.labelLarge)
                ChipRow((0..7).map { it.toString() }, sport) { sport = it; savedMessage = null }
                Text(
                    "$liftDays weights + $sport other sport = ${effectiveActivity.label}." +
                        if (weeklyKm > 0) " Running this week (${formatKm(weeklyKm)} km) is added on top." else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                ActivityLevel.entries.forEach { level ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = activity == level, onClick = { activity = level; savedMessage = null }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = activity == level, onClick = { activity = level; savedMessage = null })
                        Text(level.label)
                    }
                }
                if (weekPlan == null) {
                    Text(
                        "Tip: make a plan on the Week tab and your activity can be worked out from it.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            SectionTitle("Goal")
            ChipRow(Goal.entries.map { it.label }, goal.ordinal) { goal = Goal.entries[it]; savedMessage = null }

            SectionTitle("Training days per week")
            ChipRow((1..7).map { it.toString() }, days - 1) { days = it + 1; savedMessage = null }

            HorizontalDivider()

            if (problem != null) {
                Text(problem, color = MaterialTheme.colorScheme.error)
            }

            if (result != null) {
                SectionTitle("Your daily targets")
                Text("Resting burn (BMR): ${result.bmr} kcal")
                Text("Maintenance: ${result.maintenance} kcal")
                if (runKcal > 0) {
                    Text(
                        "Includes running: about +${runKcal.roundToInt()} kcal a day " +
                            "(${formatKm(weeklyKm)} km this week, spread over 7 days)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (result.belowFloor) {
                    WarningCard(
                        if (allowBelowFloor) {
                            "You're using ${result.rawTarget} kcal, which is below the usual minimum of " +
                                "${result.floor} kcal. Eating this little can cost muscle and energy. " +
                                "Only do this with advice from a doctor or dietitian."
                        } else {
                            "The formula gives ${result.rawTarget} kcal, which is below the minimum of " +
                                "${result.floor} kcal, so ${result.floor} kcal is used instead."
                        },
                    )
                    OutlinedButton(onClick = { allowBelowFloor = !allowBelowFloor; savedMessage = null }) {
                        Text(if (allowBelowFloor) "Go back to the ${result.floor} kcal minimum" else "Use ${result.rawTarget} kcal anyway")
                    }
                }

                if (!useCustom) TargetsCard(result.targets)
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Use my own targets", modifier = Modifier.weight(1f))
                Switch(checked = useCustom, onCheckedChange = { useCustom = it; savedMessage = null })
            }

            if (useCustom) {
                NumberField("Calories", cCal, { cCal = it; savedMessage = null }, "kcal", decimal = false)
                NumberField("Protein", cProtein, { cProtein = it; savedMessage = null }, "g", decimal = false)
                NumberField("Fat", cFat, { cFat = it; savedMessage = null }, "g", decimal = false)
                NumberField("Carbs", cCarbs, { cCarbs = it; savedMessage = null }, "g", decimal = false)

                if (customTargets != null) {
                    val fromMacros = customTargets.proteinG * 4 + customTargets.carbsG * 4 + customTargets.fatG * 9
                    Text("Your macros add up to $fromMacros kcal.", style = MaterialTheme.typography.bodySmall)
                    val floor = MacroCalculator.calorieFloor(sex)
                    if (customTargets.calories < floor) {
                        WarningCard(
                            "${customTargets.calories} kcal is below the usual minimum of $floor kcal. " +
                                "Only do this with advice from a doctor or dietitian.",
                        )
                    }
                    TargetsCard(customTargets)
                } else {
                    Text("Fill in all four boxes to use your own targets.", style = MaterialTheme.typography.bodySmall)
                }
            }

            Button(
                onClick = {
                    // Keep the hand-picked activity level, so switching the week plan off restores it.
                    profile?.let { store.saveProfile(it.copy(activity = activity)) }
                    store.useWeekPlan = useWeekPlan
                    store.sportSessions = sport
                    store.allowBelowFloor = allowBelowFloor
                    store.useCustom = useCustom
                    customTargets?.let { store.saveCustom(it) }
                    savedMessage = if (profile != null) "Saved on this phone." else "Fix the details above first."
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }

            savedMessage?.let { Text(it) }

            Text(
                "General guide only. If you have a medical condition, check your targets with a doctor or dietitian.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    suffix: String,
    decimal: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            onChange(input.filter { it.isDigit() || (decimal && it == '.') }.take(6))
        },
        label = { Text(label) },
        suffix = { Text(suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun ChipRow(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(label) })
        }
    }
}

/** Like [ChipRow], but any number can be picked. Wraps onto more lines. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun MultiChipRow(labels: List<String>, selected: Set<Int>, onToggle: (Int) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected = i in selected, onClick = { onToggle(i) }, label = { Text(label) })
        }
    }
}

@Composable
private fun TargetsCard(t: MacroTargets) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${t.calories} kcal", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            MacroLine("Protein", t.proteinG)
            MacroLine("Fat", t.fatG)
            MacroLine("Carbs", t.carbsG)
        }
    }
}

@Composable
private fun MacroLine(name: String, grams: Int) {
    Row(Modifier.fillMaxWidth()) {
        Text(name, modifier = Modifier.weight(1f))
        Text("$grams g", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WarningCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
    }
}

/** 180.0 -> "180", 81.5 -> "81.5" */
private fun trim(d: Double): String =
    if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
