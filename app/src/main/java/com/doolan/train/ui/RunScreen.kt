@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.PlannedRun
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunProgram
import com.doolan.train.training.RunTarget
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKm
import com.doolan.train.training.formatPace
import java.time.LocalDate

@Composable
fun RunScreen(store: TrainingStore) {
    var plan by remember { mutableStateOf(store.loadRunProgram()) }
    var runs by remember { mutableStateOf(store.loadRuns()) }
    var changing by remember { mutableStateOf(false) }
    var routeFor by remember { mutableStateOf<PlannedRun?>(null) }
    val today = LocalDate.now()

    routeFor?.let { run ->
        RouteScreen(km = run.distanceKm, title = run.type.label) { routeFor = null }
        return
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Running") }) }) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val p = plan
            if (p == null || changing) {
                RunSetup(
                    defaultTarget = p?.target ?: RunTarget.FIVE_K,
                    canCancel = p != null,
                    onCancel = { changing = false },
                    onCreate = { target, km ->
                        val np = RunPlanner.generate(target, km, today)
                        store.saveRunProgram(np)
                        plan = np
                        changing = false
                    },
                )
            } else {
                RunHome(
                    plan = p,
                    runs = runs,
                    today = today,
                    onLog = { log ->
                        val all = runs + log
                        runs = all
                        store.saveRuns(all)
                    },
                    onDeleteLog = { log ->
                        val all = runs - log
                        runs = all
                        store.saveRuns(all)
                    },
                    onChange = { changing = true },
                    onMap = { routeFor = it },
                    onNewBlock = {
                        // Start the next block from week 7's distance, so the 10% rule still holds.
                        val from = p.weeks.getOrNull(6)?.totalKm ?: p.startWeeklyKm
                        val np = RunPlanner.generate(p.target, from, today, p.runsPerWeek)
                        store.saveRunProgram(np)
                        plan = np
                    },
                )
            }
        }
    }
}

@Composable
private fun RunSetup(
    defaultTarget: RunTarget,
    canCancel: Boolean,
    onCancel: () -> Unit,
    onCreate: (RunTarget, Double) -> Unit,
) {
    var target by rememberSaveable { mutableStateOf(defaultTarget) }
    var km by rememberSaveable { mutableStateOf("") }
    val weekly = km.toDoubleOrNull() ?: 0.0

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Build an 8-week running plan", style = MaterialTheme.typography.titleLarge)

        SectionTitle("Target")
        ChipRow(RunTarget.entries.map { it.label }, target.ordinal) { target = RunTarget.entries[it] }

        SectionTitle("How far do you run in a normal week now?")
        OutlinedTextField(
            value = km,
            onValueChange = { input -> km = input.filter { it.isDigit() || it == '.' }.take(5) },
            label = { Text("Weekly distance") },
            suffix = { Text("km") },
            placeholder = { Text("0 if you don't run yet") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Three runs a week: one easy, one harder, one long. Week 1 starts at " +
                "${formatKm(RunPlanner.floorHalf(weekly.coerceIn(RunPlanner.startKm(target), RunPlanner.capKm(target))))} km. " +
                "No week goes more than 10% above your biggest week so far, and week 4 is lighter." +
                runTargetNote(target),
            style = MaterialTheme.typography.bodySmall,
        )
        longTargetWarning(target, weekly)?.let { WarningText(it) }

        Button(onClick = { onCreate(target, weekly) }, modifier = Modifier.fillMaxWidth()) {
            Text("Create running plan")
        }
        if (canCancel) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            Text("Runs you've already logged are kept.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun runTargetNote(target: RunTarget): String = when {
    RunPlanner.isLongTarget(target) ->
        " Your long run builds over several 8-week blocks, up to ${formatKm(RunPlanner.longRunCapKm(target))} km."
    target.raceKm != null -> " Week 8 ends with a ${target.label} time trial."
    else -> ""
}

/** Warns when a long-distance plan would start well above what you run now. */
internal fun longTargetWarning(target: RunTarget, weeklyKm: Double): String? =
    if (RunPlanner.isLongTarget(target) && weeklyKm < RunPlanner.startKm(target)) {
        "${target.label} plans start at ${formatKm(RunPlanner.startKm(target))} km a week, more than you run now. " +
            "If that feels like a big jump, do a block of 10K first and build up."
    } else {
        null
    }

@Composable
internal fun WarningText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun RunHome(
    plan: RunProgram,
    runs: List<RunLog>,
    today: LocalDate,
    onLog: (RunLog) -> Unit,
    onDeleteLog: (RunLog) -> Unit,
    onChange: () -> Unit,
    onMap: (PlannedRun) -> Unit,
    onNewBlock: () -> Unit,
) {
    val current = RunPlanner.weekNumber(plan, today)
    val finished = current > plan.weeks.size
    var shown by rememberSaveable(current) { mutableIntStateOf(current.coerceIn(1, plan.weeks.size)) }
    val week = plan.weeks[shown.coerceIn(1, plan.weeks.size) - 1]
    val logs = runs.filter { it.date >= plan.startDate }
    val doneKm = logs.filter { it.week == week.week }.sumOf { it.distanceKm }
    var logging by remember { mutableStateOf<Int?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text("${plan.target.label} plan · ${plan.runsPerWeek} runs a week", style = MaterialTheme.typography.titleMedium)
                Text(if (finished) "8-week block finished" else "Week $current of ${plan.weeks.size}")
            }
        }
        if (finished) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Block done. Start another 8 weeks, picking up from your week 7 distance.")
                        Button(onClick = onNewBlock) { Text("Start new block") }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChipRow((1..plan.weeks.size).map { "Wk $it" }, week.week - 1) { shown = it + 1 }
                Text(week.note, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Planned ${formatKm(week.totalKm)} km · Done ${formatKm(doneKm)} km",
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        itemsIndexed(week.runs) { i, run ->
            val log = logs.lastOrNull { it.week == week.week && it.runIndex == i }
            RunCard(
                number = i + 1,
                run = run,
                log = log,
                onLog = { logging = i },
                onMap = { onMap(run) },
                onDelete = { log?.let(onDeleteLog) },
            )
        }
        item {
            OutlinedButton(onClick = onChange, modifier = Modifier.fillMaxWidth()) { Text("Change running plan") }
        }
    }

    logging?.let { i ->
        val run = week.runs[i]
        LogRunDialog(
            run = run,
            onDismiss = { logging = null },
            onSave = { distance, seconds ->
                onLog(RunLog(today.toString(), week.week, i, run.type, run.distanceKm, distance, seconds))
                logging = null
            },
        )
    }
}

@Composable
private fun RunCard(number: Int, run: PlannedRun, log: RunLog?, onLog: () -> Unit, onMap: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Run $number · ${run.type.label}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text("${formatKm(run.distanceKm)} km", fontWeight = FontWeight.Bold)
            }
            Text(run.description, style = MaterialTheme.typography.bodySmall)
            if (log != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Done: ${formatKm(log.distanceKm)} km in ${formatDuration(log.durationSec)} · " +
                            formatPace(log.distanceKm, log.durationSec),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDelete) { Text("Undo") }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onLog) { Text("Log run") }
                    OutlinedButton(onClick = onMap) { Text("Map a route") }
                }
            }
        }
    }
}

@Composable
private fun LogRunDialog(run: PlannedRun, onDismiss: () -> Unit, onSave: (Double, Int) -> Unit) {
    var distance by remember { mutableStateOf(formatKm(run.distanceKm)) }
    var minutes by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf("") }
    val km = distance.toDoubleOrNull() ?: 0.0
    val totalSec = (minutes.toIntOrNull() ?: 0) * 60 + (seconds.toIntOrNull() ?: 0).coerceAtMost(59)
    val valid = km > 0.0 && totalSec > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log ${run.type.label.lowercase()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = distance,
                    onValueChange = { input -> distance = input.filter { it.isDigit() || it == '.' }.take(5) },
                    label = { Text("Distance") },
                    suffix = { Text("km") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minutes,
                        onValueChange = { input -> minutes = input.filter { it.isDigit() }.take(3) },
                        label = { Text("Minutes") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = seconds,
                        onValueChange = { input -> seconds = input.filter { it.isDigit() }.take(2) },
                        label = { Text("Seconds") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (valid) Text("Pace: ${formatPace(km, totalSec)}", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(km, totalSec) }, enabled = valid) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
