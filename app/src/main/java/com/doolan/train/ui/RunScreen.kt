@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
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
import com.doolan.train.training.RunPaces
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunType
import com.doolan.train.training.Stretching
import com.doolan.train.training.RunProgram
import com.doolan.train.training.RunTarget
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKm
import com.doolan.train.training.watchText
import com.doolan.train.training.formatPace
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import com.doolan.train.route.LatLng
import com.doolan.train.track.RecStatus
import com.doolan.train.track.Recording
import com.doolan.train.track.RunRecorder
import com.doolan.train.track.Track
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** What to record: a planned run (with week and position) or an extra run. */
data class RecordTarget(
    val title: String,
    val plannedKm: Double?,
    val week: Int?,
    val runIndex: Int?,
    val type: RunType,
    val follow: List<LatLng> = emptyList(),
    /** Target pace (fast, slow) in seconds per km, for spoken coaching. */
    val pace: Pair<Int, Int>? = null,
)

@Composable
fun RunScreen(store: TrainingStore) {
    val context = LocalContext.current
    var plan by remember { mutableStateOf(store.loadRunProgram()) }
    var runs by remember { mutableStateOf(store.loadRuns()) }
    var tracks by remember { mutableStateOf(store.loadTracks()) }
    var changing by remember { mutableStateOf(false) }
    var routeFor by remember { mutableStateOf<RecordTarget?>(null) }
    var recordFor by remember { mutableStateOf<RecordTarget?>(null) }
    var viewing by remember { mutableStateOf<RunLog?>(null) }
    var segments by remember { mutableStateOf(store.loadSegments()) }
    var showSegments by remember { mutableStateOf(false) }
    var showHeatmap by remember { mutableStateOf(false) }
    var unfinished by remember { mutableStateOf(RunRecorder.unfinished(context)) }
    val recording by RunRecorder.state.collectAsState()
    val today = LocalDate.now()

    /** Saves a finished recording to the log and opens its map. */
    fun saveRecording(rec: Recording) {
        val (log, track) = recordingToLog(rec)
        runs = runs + log
        store.saveRuns(runs)
        tracks = tracks + track
        store.saveTracks(tracks)
        val p = plan
        if (p != null && (log.type == RunType.TIME_TRIAL || log.type == RunType.RACE)) {
            val np = p.copy(fitnessKm = log.distanceKm, fitnessSec = log.durationSec)
            store.saveRunProgram(np)
            plan = np
        }
        recordFor = null
        viewing = log
    }

    viewing?.let { log ->
        androidx.activity.compose.BackHandler { viewing = null }
        val track = tracks.firstOrNull { it.id == log.trackId }
        RunDetailScreen(
            log = log,
            track = track,
            allTracks = tracks,
            segments = segments,
            onSaveSegment = {
                segments = segments + it
                store.saveSegments(segments)
            },
            onSaveRoute = { name ->
                if (track != null) {
                    val route = com.doolan.train.route.SavedRoute(
                        id = java.time.LocalDateTime.now().toString(),
                        name = name,
                        kind = "From a run",
                        points = track.points.map { LatLng(it.lat, it.lng) },
                        distanceKm = log.distanceKm,
                        climbM = log.climbM,
                        heights = if (track.points.all { it.alt != null }) track.points.map { it.alt!! } else emptyList(),
                    )
                    store.saveRoutes(store.loadRoutes() + route)
                }
            },
            onBack = { viewing = null },
        )
        return
    }
    if (showSegments) {
        androidx.activity.compose.BackHandler { showSegments = false }
        SegmentsScreen(segments, tracks, onDelete = {
            segments = segments - it
            store.saveSegments(segments)
        }, onBack = { showSegments = false })
        return
    }
    if (showHeatmap) {
        androidx.activity.compose.BackHandler { showHeatmap = false }
        HeatmapScreen(tracks, runs) { showHeatmap = false }
        return
    }
    val target = recordFor
    if (target != null || recording.status != RecStatus.IDLE) {
        // Before starting, Back closes the screen. During a run, Back does nothing so a pocket tap can't lose it.
        androidx.activity.compose.BackHandler { if (recording.status == RecStatus.IDLE) recordFor = null }
        RecordRunScreen(
            title = target?.title ?: "",
            plannedKm = target?.plannedKm,
            week = target?.week,
            runIndex = target?.runIndex,
            type = target?.type,
            follow = target?.follow ?: emptyList(),
            pace = target?.pace,
            onFinished = { saveRecording(it) },
            onBack = { recordFor = null },
        )
        // While recording, this screen stays up; other tabs still work and the run keeps going.
        return
    }

    routeFor?.let { target ->
        androidx.activity.compose.BackHandler { routeFor = null }
        RouteScreen(
            km = target.plannedKm ?: 5.0,
            title = target.title,
            store = store,
            onRun = { r ->
                recordFor = target.copy(follow = r.points)
                routeFor = null
            },
            onBack = { routeFor = null },
        )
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
                    defaultFitness = p?.fitnessKm?.let { k -> p.fitnessSec?.let { k to it } },
                    canCancel = p != null,
                    onCancel = { changing = false },
                    onCreate = { target, km, raceDate, fitness ->
                        val np = RunPlanner.generate(
                            target, km, today, p?.runsPerWeek ?: 3,
                            raceDate = raceDate,
                            fitnessKm = fitness?.first,
                            fitnessSec = fitness?.second,
                        )
                        store.saveRunProgram(np)
                        plan = np
                        changing = false
                    },
                )
            } else {
                RunHome(
                    plan = p,
                    runs = runs,
                    tracks = tracks,
                    unfinished = unfinished,
                    onSaveUnfinished = {
                        unfinished?.let { saveRecording(it) }
                        RunRecorder.discardUnfinished(context)
                        unfinished = null
                    },
                    onDiscardUnfinished = {
                        RunRecorder.discardUnfinished(context)
                        unfinished = null
                    },
                    onRecord = { recordFor = it },
                    onView = { viewing = it },
                    onSegments = { showSegments = true },
                    onHeatmap = { showHeatmap = true },
                    today = today,
                    onLog = { log ->
                        val all = runs + log
                        runs = all
                        store.saveRuns(all)
                        // A time trial or race is the best guide to your fitness, so paces follow it.
                        if (log.type == RunType.TIME_TRIAL || log.type == RunType.RACE) {
                            val np = p.copy(fitnessKm = log.distanceKm, fitnessSec = log.durationSec)
                            store.saveRunProgram(np)
                            plan = np
                        }
                    },
                    onSetFitness = { km, sec ->
                        val np = p.copy(fitnessKm = km, fitnessSec = sec)
                        store.saveRunProgram(np)
                        plan = np
                    },
                    onDeleteLog = { log ->
                        val all = runs - log
                        runs = all
                        store.saveRuns(all)
                        log.trackId?.let { id ->
                            tracks = tracks.filter { it.id != id }
                            store.saveTracks(tracks)
                        }
                    },
                    onChange = { changing = true },
                    onMap = { routeFor = it },
                    onNewBlock = {
                        // Start the next block from week 7's distance, so the 10% rule still holds.
                        val from = p.weeks.getOrNull(6)?.totalKm ?: p.startWeeklyKm
                        val np = RunPlanner.generate(
                            p.target, from, today, p.runsPerWeek,
                            fitnessKm = p.fitnessKm, fitnessSec = p.fitnessSec,
                        )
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
    defaultFitness: Pair<Double, Int>?,
    canCancel: Boolean,
    onCancel: () -> Unit,
    onCreate: (RunTarget, Double, LocalDate?, Pair<Double, Int>?) -> Unit,
) {
    var target by rememberSaveable { mutableStateOf(defaultTarget) }
    var km by rememberSaveable { mutableStateOf("") }
    var raceDate by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingDate by remember { mutableStateOf(false) }
    var fitness by remember { mutableStateOf(defaultFitness) }
    val weekly = km.toDoubleOrNull() ?: 0.0
    val today = LocalDate.now()

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Build a running plan", style = MaterialTheme.typography.titleLarge)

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

        if (target.raceKm != null) {
            SectionTitle("Race date (optional)")
            val date = raceDate?.let(LocalDate::parse)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickingDate = true }) {
                    Text(date?.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")) ?: "Pick a date")
                }
                if (date != null) TextButton(onClick = { raceDate = null }) { Text("Clear") }
            }
            Text(
                if (date == null) {
                    "With a race date, the plan counts down to race day: it builds, then eases off before the race " +
                        "(a taper) so you're fresh. Without one, you get 8-week blocks."
                } else {
                    val weeks = RunPlanner.weeksToRace(today, date)
                    "$weeks-week plan, with the last ${RunPlanner.taperFractions(target).size.coerceAtMost(weeks - 1)} " +
                        "easing off before race day." +
                        if (weeks > RunPlanner.MAX_WEEKS) " (Over ${RunPlanner.MAX_WEEKS} weeks away, so it starts with the first ${RunPlanner.MAX_WEEKS}.)" else ""
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionTitle("Recent race or time trial (optional)")
        FitnessFields(fitness) { fitness = it }

        Button(onClick = { onCreate(target, weekly, raceDate?.let(LocalDate::parse), fitness) }, modifier = Modifier.fillMaxWidth()) {
            Text("Create running plan")
        }
        if (canCancel) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            Text("Runs you've already logged are kept.", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (pickingDate) {
        val startOfToday = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= startOfToday + 7 * 86_400_000L
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        raceDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    pickingDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

private val FITNESS_DISTANCES = listOf("5K" to 5.0, "10K" to 10.0, "Half" to 21.1, "Marathon" to 42.2)

/** "25:30" or "1:52:10" → seconds. */
internal fun parseRaceTime(text: String): Int? {
    val parts = text.trim().split(":").map { it.toIntOrNull() ?: return null }
    val sec = when (parts.size) {
        2 -> parts[0] * 60 + parts[1]
        3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        else -> return null
    }
    return if (parts.drop(1).all { it in 0..59 } && sec > 0) sec else null
}

/** Pick a race distance and type its time. Calls [onChange] with (km, seconds), or null when incomplete. */
@Composable
private fun FitnessFields(current: Pair<Double, Int>?, onChange: (Pair<Double, Int>?) -> Unit) {
    var distance by remember { mutableStateOf(FITNESS_DISTANCES.indexOfFirst { it.second == current?.first }.coerceAtLeast(0)) }
    var time by remember { mutableStateOf(current?.second?.let(::formatDuration) ?: "") }
    fun update() {
        onChange(parseRaceTime(time)?.let { FITNESS_DISTANCES[distance].second to it })
    }
    ChipRow(FITNESS_DISTANCES.map { it.first }, distance) {
        distance = it
        update()
    }
    OutlinedTextField(
        value = time,
        onValueChange = { input ->
            time = input.filter { it.isDigit() || it == ':' }.take(8)
            update()
        },
        label = { Text("Your time") },
        placeholder = { Text("e.g. 26:40 or 1:58:00") },
        singleLine = true,
        isError = time.isNotBlank() && parseRaceTime(time) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Used to give every run a pace range. A recent all-out effort works best (within the last couple of months). " +
            "Leave blank and runs go by feel; your week-8 time trial fills it in later.",
        style = MaterialTheme.typography.bodySmall,
    )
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
    tracks: List<Track>,
    unfinished: Recording?,
    onSaveUnfinished: () -> Unit,
    onDiscardUnfinished: () -> Unit,
    onRecord: (RecordTarget) -> Unit,
    onView: (RunLog) -> Unit,
    onSegments: () -> Unit,
    onHeatmap: () -> Unit,
    today: LocalDate,
    onLog: (RunLog) -> Unit,
    onSetFitness: (Double, Int) -> Unit,
    onDeleteLog: (RunLog) -> Unit,
    onChange: () -> Unit,
    onMap: (RecordTarget) -> Unit,
    onNewBlock: () -> Unit,
) {
    var editingFitness by remember { mutableStateOf(false) }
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
        unfinished?.let { rec -> item { UnfinishedRunCard(rec, onSaveUnfinished, onDiscardUnfinished) } }
        item {
            val thisWeek = plan.weeks.getOrNull(current.coerceIn(1, plan.weeks.size) - 1)
            val weekDone = logs.filter { it.week == current }.sumOf { it.distanceKm }
            HeroCard(
                caption = "${plan.target.label} plan · " + when {
                    finished && plan.raceDate != null -> "race plan finished"
                    finished -> "${plan.weeks.size}-week block finished"
                    else -> "week $current of ${plan.weeks.size}"
                },
                title = if (thisWeek != null && !finished) {
                    "${formatKm(weekDone)} of ${formatKm(thisWeek.totalKm)} km"
                } else {
                    "Plan finished"
                },
                color = MaterialTheme.colorScheme.tertiary,
                icon = ForgeIcons.RUN,
            ) {
                if (thisWeek != null && !finished) {
                    LinearProgressIndicator(
                        progress = { if (thisWeek.totalKm > 0) (weekDone / thisWeek.totalKm).toFloat().coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = androidx.compose.ui.graphics.Color.White,
                        trackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.25f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    HeroText("${plan.runsPerWeek} runs a week · this week's distance so far")
                }
                plan.raceDate?.let { d ->
                    val days = java.time.temporal.ChronoUnit.DAYS.between(today, LocalDate.parse(d))
                    HeroText(
                        "🏁 Race day: " + LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEE d MMM")) +
                            when {
                                days > 1 -> " · $days days to go"
                                days == 1L -> " · tomorrow!"
                                days == 0L -> " · today! Good luck."
                                else -> ""
                            },
                    )
                }
            }
            RunPlanner.readinessWarning(plan)?.let { Box(Modifier.padding(top = 8.dp)) { WarningText(it) } }
        }
        item {
            val km = plan.fitnessKm
            val sec = plan.fitnessSec
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (km != null && sec != null) {
                        Text("Your paces", fontWeight = FontWeight.Bold)
                        Text(
                            "Based on ${formatKm(km)} km in ${formatDuration(sec)}. " +
                                (RunPaces.predictionText(plan.target, km, sec)?.let { "$it." } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { editingFitness = true }) { Text("Update from a new race or time trial") }
                    } else {
                        Text("Get pace targets", fontWeight = FontWeight.Bold)
                        Text(
                            "Add a recent race or time trial and every run gets a pace range, so easy runs stay easy " +
                                "and hard sessions hit the right speed.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { editingFitness = true }) { Text("Add a recent time") }
                    }
                }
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
                Text(
                    "About ${(RunPlanner.easyShare(week) * 100).toInt()}% easy running this week (coaches aim for around 80%).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(week.runs) { i, run ->
            val coachPace = com.doolan.train.track.RunCoach.target(run.type, plan.target, plan.fitnessKm, plan.fitnessSec)
            val log = logs.lastOrNull { it.week == week.week && it.runIndex == i }
            RunCard(
                number = i + 1,
                run = run,
                pace = if (plan.fitnessKm != null && plan.fitnessSec != null) {
                    RunPaces.text(run.type, plan.target, plan.fitnessKm, plan.fitnessSec)
                } else {
                    null
                },
                log = log,
                onLog = { logging = i },
                onRecord = { onRecord(RecordTarget(run.type.label, run.distanceKm, week.week, i, run.type, pace = coachPace)) },
                onView = { log?.let(onView) },
                onMap = { onMap(RecordTarget(run.type.label, run.distanceKm, week.week, i, run.type, pace = coachPace)) },
                onDelete = { log?.let(onDeleteLog) },
            )
        }
        item {
            OutlinedButton(
                onClick = { onRecord(RecordTarget("Extra run", null, null, null, RunType.EASY)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Record a run that's not in the plan") }
        }
        item {
            OutlinedButton(
                onClick = { onMap(RecordTarget("Extra run", 5.0, null, null, RunType.EASY)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Plan a route · my saved routes") }
        }
        item { PersonalBestsCard(tracks, runs) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onSegments, modifier = Modifier.weight(1f)) { Text("My segments") }
                OutlinedButton(onClick = onHeatmap, modifier = Modifier.weight(1f)) { Text("Map of all my runs") }
            }
        }
        item {
            val recorded = runs.filter { it.trackId != null }.sortedByDescending { it.trackId }.take(5)
            if (recorded.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Recent recorded runs", fontWeight = FontWeight.Bold)
                    recorded.forEach { r ->
                        TextButton(onClick = { onView(r) }) {
                            Text("${r.date} · ${r.type.label} · ${formatKm(r.distanceKm)} km in ${formatDuration(r.durationSec)}")
                        }
                    }
                }
            }
        }
        item {
            OutlinedButton(onClick = onChange, modifier = Modifier.fillMaxWidth()) { Text("Change running plan") }
        }
    }

    if (editingFitness) {
        var value by remember { mutableStateOf(plan.fitnessKm?.let { k -> plan.fitnessSec?.let { k to it } }) }
        AlertDialog(
            onDismissRequest = { editingFitness = false },
            title = { Text("Recent race or time trial") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { FitnessFields(value) { value = it } } },
            confirmButton = {
                TextButton(enabled = value != null, onClick = {
                    value?.let { onSetFitness(it.first, it.second) }
                    editingFitness = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingFitness = false }) { Text("Cancel") } },
        )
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
private fun RunCard(
    number: Int,
    run: PlannedRun,
    pace: String?,
    log: RunLog?,
    onLog: () -> Unit,
    onRecord: () -> Unit,
    onView: () -> Unit,
    onMap: () -> Unit,
    onDelete: () -> Unit,
) {
    var showStretches by remember { mutableStateOf(false) }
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
            pace?.let {
                Text(it, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.tertiary)
            }
            Text(run.description, style = MaterialTheme.typography.bodySmall)
            if (log != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Done: ${formatKm(log.distanceKm)} km in ${formatDuration(log.durationSec)} · " +
                            formatPace(log.distanceKm, log.durationSec) + log.watchText(),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDelete) { Text("Undo") }
                }
                if (log.trackId != null) TextButton(onClick = onView) { Text("View map and splits") }
            } else {
                Button(onClick = onRecord, modifier = Modifier.fillMaxWidth()) { Text("Record run with GPS") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onLog) { Text("Type it in") }
                    OutlinedButton(onClick = onMap) { Text("Map a route") }
                }
            }
            TextButton(onClick = { showStretches = true }) { Text("Warm-up and stretches") }
        }
    }

    if (showStretches) {
        AlertDialog(
            onDismissRequest = { showStretches = false },
            title = { Text("Warm-up and stretches") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(Stretching.runWarmUp, Stretching.runCoolDown).forEach { r ->
                        Text("${r.title} · ${r.minutes} min", style = MaterialTheme.typography.titleMedium)
                        RoutineSteps(r)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStretches = false }) { Text("Done") } },
        )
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
