@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.Draft
import com.doolan.train.training.DraftExercise
import com.doolan.train.training.DraftSet
import com.doolan.train.training.ExerciseImages
import com.doolan.train.training.ExerciseLog
import com.doolan.train.training.ExerciseRepo
import com.doolan.train.training.Avoid
import com.doolan.train.training.Experience
import com.doolan.train.training.LiftGoal
import com.doolan.train.training.MuscleGroup
import com.doolan.train.training.ProgramOptions
import com.doolan.train.training.Program
import com.doolan.train.training.SlotRole
import com.doolan.train.training.Stretching
import com.doolan.train.training.Variations
import com.doolan.train.training.ProgramGenerator
import com.doolan.train.training.Progression
import com.doolan.train.training.Session
import com.doolan.train.training.Slot
import com.doolan.train.training.formatKg
import com.doolan.train.training.ExerciseNote
import com.doolan.train.training.Plates
import com.doolan.train.training.Records
import com.doolan.train.training.SetTricks
import com.doolan.train.gym.RestTimer
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate

@Composable
fun TrainScreen(store: TrainingStore, profileStore: ProfileStore, repo: ExerciseRepo?) {
    var program by remember { mutableStateOf(store.loadProgram()) }
    var sessions by remember { mutableStateOf(store.loadSessions()) }
    var draft by remember { mutableStateOf(store.loadDraft()) }
    var changingProgram by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(store.loadNotes()) }
    var workoutHidden by rememberSaveable { mutableStateOf(false) }
    var recoveryFor by remember { mutableStateOf<List<com.doolan.train.training.MuscleGroup>?>(null) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { RestTimer.restore(context) }
    val today = LocalDate.now()

    val p = program
    val d = draft
    val inWorkout = repo != null && p != null && d != null && !changingProgram && !workoutHidden && d.dayIndex < p.days.size
    androidx.activity.compose.BackHandler(enabled = changingProgram && p != null) { changingProgram = false }
    // Back from a workout goes to the programme; the workout stays saved and can be resumed.
    androidx.activity.compose.BackHandler(enabled = inWorkout) { workoutHidden = true }
    val title = if (inWorkout) p!!.days[d!!.dayIndex].name else "Training"

    recoveryFor?.let { groups ->
        RecoveryDialog(groups) { answers ->
            recoveryFor = null
            val cur = program
            if (answers.isNotEmpty() && cur != null) {
                val np = com.doolan.train.training.Insights.applyRecovery(cur, answers)
                program = np
                store.saveProgram(np)
                android.widget.Toast.makeText(
                    context, com.doolan.train.training.Insights.recoveryNote(answers), android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text(title) }) }) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                repo == null -> Text("Loading exercises…", Modifier.padding(16.dp))

                p == null || changingProgram -> ProgramSetup(
                    defaultDays = p?.daysPerWeek ?: profileStore.loadProfile()?.trainingDays ?: 3,
                    defaultGoal = p?.goal ?: LiftGoal.HYPERTROPHY,
                    defaultOptions = p?.options ?: ProgramOptions(sessionMinutes = 60),
                    canCancel = p != null,
                    onCancel = { changingProgram = false },
                    onCreate = { goal, days, options ->
                        val np = ProgramGenerator.generate(goal, days, today, options)
                        store.saveProgram(np)
                        program = np
                        store.saveDraft(null)
                        draft = null
                        changingProgram = false
                    },
                )

                d != null && !workoutHidden && d.dayIndex < p.days.size -> WorkoutScreen(
                    program = p,
                    draft = d,
                    sessions = sessions,
                    repo = repo,
                    notes = notes,
                    onNoteChange = { id, note ->
                        val guess = com.doolan.train.training.Analytics.isPerSide(repo.name(id))
                        val plain = note.text.isBlank() && !note.timed && (note.perSide ?: guess) == guess
                        val nn = if (plain) notes - id else notes + (id to note)
                        notes = nn
                        store.saveNotes(nn)
                    },
                    onDraftChange = { nd ->
                        draft = nd
                        store.saveDraft(nd)
                    },
                    onProgramChange = { np ->
                        program = np
                        store.saveProgram(np)
                    },
                    onFinish = {
                        RestTimer.stop(context)
                        val s = Progression.toSession(p, d, notes.filterValues { it.timed }.keys)
                        if (s.exercises.isNotEmpty()) {
                            // Only ask about muscles trained before, so "since last time" makes sense.
                            val before = sessions.flatMap { com.doolan.train.training.Insights.groupsIn(it, repo) }.toSet()
                            recoveryFor = com.doolan.train.training.Insights.groupsIn(s, repo).filter { it in before }
                                .takeIf { it.isNotEmpty() }
                            val all = sessions + s
                            sessions = all
                            store.saveSessions(all)
                        }
                        draft = null
                        store.saveDraft(null)
                    },
                    onDiscard = {
                        RestTimer.stop(context)
                        draft = null
                        store.saveDraft(null)
                    },
                )

                else -> ProgramHome(
                    program = p,
                    sessions = sessions,
                    repo = repo,
                    today = today,
                    inProgress = d?.takeIf { it.dayIndex < p.days.size }?.let { p.days[it.dayIndex].name },
                    onResume = { workoutHidden = false },
                    onStart = { dayIndex ->
                        val nd = Progression.newDraft(p, dayIndex, sessions, today)
                        draft = nd
                        store.saveDraft(nd)
                        workoutHidden = false
                    },
                    onChangeProgram = { changingProgram = true },
                    onNewBlock = {
                        // Same days and exercises (including swaps), fresh 8 weeks. Weights carry over.
                        val np = p.copy(startDate = today.toString())
                        program = np
                        store.saveProgram(np)
                    },
                )
            }
        }
    }
}

private fun splitName(days: Int): String = when (days) {
    1, 2, 3 -> "Full body sessions"
    4 -> "Upper body / lower body"
    5 -> "Push, pull, legs, upper, lower"
    else -> "Push, pull, legs, twice a week"
}

@Composable
private fun ProgramSetup(
    defaultDays: Int,
    defaultGoal: LiftGoal,
    defaultOptions: ProgramOptions,
    canCancel: Boolean,
    onCancel: () -> Unit,
    onCreate: (LiftGoal, Int, ProgramOptions) -> Unit,
) {
    var goal by rememberSaveable { mutableStateOf(defaultGoal) }
    var days by rememberSaveable { mutableIntStateOf(defaultDays.coerceIn(1, 7)) }
    var experience by rememberSaveable { mutableStateOf(defaultOptions.experience) }
    var minutes by rememberSaveable { mutableIntStateOf(defaultOptions.sessionMinutes) }
    var priority by remember { mutableStateOf(defaultOptions.priority.toSet()) }
    var avoid by remember { mutableStateOf(defaultOptions.avoid.toSet()) }
    var split by rememberSaveable { mutableStateOf(defaultOptions.split) }
    var timeSavers by rememberSaveable { mutableStateOf(defaultOptions.timeSavers) }
    val minuteChoices = listOf(45, 60, 75, 90)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Build an 8-week weightlifting programme", style = MaterialTheme.typography.titleLarge)

        SectionTitle("Goal")
        ChipRow(LiftGoal.entries.map { it.label }, goal.ordinal) { goal = LiftGoal.entries[it] }
        Text(
            when (goal) {
                LiftGoal.STRENGTH -> "Heavier weights, fewer reps. Main lifts: 5 sets of 3–5 reps."
                LiftGoal.HYPERTROPHY -> "Moderate weights, more reps. Main lifts: 4 sets of 6–10 reps."
            },
            style = MaterialTheme.typography.bodySmall,
        )

        SectionTitle("Training days per week")
        ChipRow((1..7).map { it.toString() }, days - 1) { days = it + 1 }
        val splits = ProgramGenerator.splitsFor(days)
        val chosenSplit = if (split in splits) split else com.doolan.train.training.Split.AUTO
        if (splits.size > 1) {
            SectionTitle("Split")
            MultiChipRow(splits.map { it.label }, setOf(splits.indexOf(chosenSplit))) { split = splits[it] }
            Text(
                chosenSplit.detail + when {
                    chosenSplit == com.doolan.train.training.Split.PUSH_PULL_LEGS && days == 3 ->
                        " With 3 days, each muscle is trained once a week, so each session is bigger. " +
                            "Your priority muscles still get hit twice."
                    chosenSplit == com.doolan.train.training.Split.AUTO -> " For you: " + splitName(days).lowercase() + "."
                    else -> ""
                } + if (days == 7) " Plus one rest day." else "",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(
                splitName(days) + if (days == 7) ", plus one rest day." else ".",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionTitle("Experience")
        ChipRow(Experience.entries.map { it.label }, experience.ordinal) { experience = Experience.entries[it] }
        Text(
            experience.detail + ". " + when (experience) {
                Experience.BEGINNER -> "Fewer sets while you learn the lifts; you'll progress quickly."
                Experience.INTERMEDIATE -> "A standard amount of work for steady progress."
                Experience.ADVANCED -> "Extra sets on supporting lifts, since you need more to keep growing."
            },
            style = MaterialTheme.typography.bodySmall,
        )

        SectionTitle("Time per session")
        ChipRow(minuteChoices.map { "$it min" }, minuteChoices.indexOf(minutes).coerceAtLeast(0)) { minutes = minuteChoices[it] }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = timeSavers, onCheckedChange = { timeSavers = it })
            Text("Use supersets and drop sets to fit more in")
        }
        Text(
            if (timeSavers) {
                "If a workout runs over, the app first pairs exercises that use different muscles into supersets " +
                    "(one rests while the other works), then adds drop sets on small exercises. Only if it still " +
                    "runs over are smaller exercises dropped. The shorter the session, the more of these you'll get. " +
                    "Your main lifts are never supersetted. No drop sets on a strength programme or in easy weeks."
            } else {
                "Workouts are trimmed to fit, dropping smaller exercises first. Your main lifts always stay."
            },
            style = MaterialTheme.typography.bodySmall,
        )

        SectionTitle("Priority muscles (optional)")
        MultiChipRow(MuscleGroup.entries.map { it.label }, priority.map { it.ordinal }.toSet()) { i ->
            val g = MuscleGroup.entries[i]
            priority = if (g in priority) priority - g else priority + g
        }
        Text(
            "Picked muscles get an extra set on each exercise and are trained at least twice a week. " +
                "Pick 1 to 3: prioritising everything means prioritising nothing.",
            style = MaterialTheme.typography.bodySmall,
        )

        SectionTitle("Movements to avoid (optional)")
        MultiChipRow(Avoid.entries.map { it.label }, avoid.map { it.ordinal }.toSet()) { i ->
            val a = Avoid.entries[i]
            avoid = if (a in avoid) avoid - a else avoid + a
        }
        Text(
            "Swapped for a safer exercise that trains the same muscles. Barbell back squats are never used.",
            style = MaterialTheme.typography.bodySmall,
        )

        Button(onClick = {
            onCreate(
                goal,
                days,
                ProgramOptions(
                    experience = experience,
                    sessionMinutes = minutes,
                    priority = MuscleGroup.entries.filter { it in priority },
                    avoid = Avoid.entries.filter { it in avoid },
                    timeSavers = timeSavers,
                    split = if (split in ProgramGenerator.splitsFor(days)) split else com.doolan.train.training.Split.AUTO,
                ),
            )
        }, modifier = Modifier.fillMaxWidth()) {
            Text("Create programme")
        }
        if (canCancel) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            Text(
                "Your logged workouts are kept, and your weights carry over to the new programme.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ProgramHome(
    program: Program,
    sessions: List<Session>,
    repo: ExerciseRepo,
    today: LocalDate,
    inProgress: String? = null,
    onResume: () -> Unit = {},
    onStart: (Int) -> Unit,
    onChangeProgram: () -> Unit,
    onNewBlock: () -> Unit,
) {
    val week = Progression.weekNumber(program, today)
    val finished = Progression.blockFinished(program, today)
    val next = Progression.nextDayIndex(program, sessions)
    var chosen by rememberSaveable(next, program.days.size) { mutableIntStateOf(next) }
    val dayIndex = chosen.coerceIn(0, program.days.lastIndex)
    val day = program.days[dayIndex]

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (inProgress != null) {
            item {
                Card(
                    onClick = onResume,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Workout in progress", color = MaterialTheme.colorScheme.onTertiary, fontWeight = FontWeight.Bold)
                            Text("$inProgress · your sets are saved", color = MaterialTheme.colorScheme.onTertiary, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Resume ›", color = MaterialTheme.colorScheme.onTertiary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            HeroCard(
                caption = (if (finished) "Block finished" else "Week $week of ${program.weeks}") +
                    " · ${program.goal.label}" + if (dayIndex == next) " · up next" else "",
                title = day.name,
                color = MaterialTheme.colorScheme.primary,
                icon = ForgeIcons.LIFT,
            ) {
                HeroText(
                    "${day.slots.size} exercises · ${day.slots.sumOf { ProgramGenerator.setsFor(program, it, week) }} sets · " +
                        "about ${ProgramGenerator.estimateMinutes(day)} min",
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { onStart(dayIndex) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = androidx.compose.ui.graphics.Color.White,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Start workout", fontWeight = FontWeight.Bold) }
            }
        }
        item {
            ChipRow(program.days.map { it.name }, dayIndex) { chosen = it }
        }
        if (!finished) {
            item {
                val scheme = ProgramGenerator.week(program, week)
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (scheme.deload) MaterialTheme.colorScheme.tertiaryContainer
                        else MaterialTheme.colorScheme.primaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (scheme.deload) "Deload week" else "Effort this week: stop each set with ${scheme.rir} reps left",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(scheme.note, style = MaterialTheme.typography.bodySmall)
                        ProgramGenerator.runningNote(program, week)?.let {
                            Text("🏃 $it", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (!scheme.deload) {
                            Text(
                                "Finish the set when you could still do about ${scheme.rir} more good reps. Hard but controlled: no grinding.",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
        if (finished) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("You've finished this block. Start another 8 weeks with the same exercises. Your weights carry over.")
                        Button(onClick = onNewBlock) { Text("Start new block") }
                    }
                }
            }
        }
        item { SectionHeader("Exercises", "${day.slots.size} in ${day.name}") }
        itemsIndexed(day.slots) { i, slot ->
            SlotSummary(program, week, slot, sessions, repo, ProgramGenerator.techniqueText(day, slot, repo::name), i + 1)
        }
        item {
            OutlinedButton(onClick = onChangeProgram, modifier = Modifier.fillMaxWidth()) {
                Text("Change programme")
            }
        }
    }
}

internal fun describeSets(log: ExerciseLog): String =
    log.sets.joinToString(", ") { "${formatKg(it.weightKg)} kg × ${it.reps}" }

/** Easier and harder versions of an exercise, each a one-tap swap with the reason shown. */
@Composable
private fun VariationButtons(exerciseId: String, repo: ExerciseRepo, onSwapTo: (String) -> Unit) {
    val v = Variations.of(exerciseId) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            v.easierId?.let { id -> OutlinedButton(onClick = { onSwapTo(id) }) { Text("↓ Easier") } }
            v.harderId?.let { id -> OutlinedButton(onClick = { onSwapTo(id) }) { Text("↑ Harder") } }
        }
        v.easierId?.let {
            Text("Easier: ${repo.name(it)}. ${v.easierWhy ?: ""}", style = MaterialTheme.typography.labelSmall)
        }
        v.harderId?.let {
            Text("Harder: ${repo.name(it)}. ${v.harderWhy ?: ""}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SlotSummary(program: Program, week: Int, slot: Slot, sessions: List<Session>, repo: ExerciseRepo, technique: String?, number: Int = 0) {
    val last = Progression.lastLog(slot.exerciseId, sessions)
    val suggestion = Progression.suggestion(slot, sessions)
    val suggested = suggestion?.weightKg
    val sets = ProgramGenerator.setsFor(program, slot, week)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (number > 0) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (slot.pair != null) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$number", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    repo.name(slot.exerciseId) + if (slot.priority) "  ★" else "",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                "$sets sets × ${slot.repMin}–${slot.repMax} reps · rest ${ProgramGenerator.restText(slot.restSec)}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (slot.pair != null || slot.dropSet) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (slot.pair != null) TechniqueTag("SUPERSET", MaterialTheme.colorScheme.tertiary)
                    if (slot.dropSet) TechniqueTag("DROP SET", MaterialTheme.colorScheme.error)
                }
            }
            technique?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold) }
            Text(ProgramGenerator.why(slot), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Variations.of(slot.exerciseId)?.let { v ->
                Text(
                    listOfNotNull(
                        v.easierId?.let { "Easier: ${repo.name(it)}" },
                        v.harderId?.let { "Harder: ${repo.name(it)}" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (last != null) {
                Text("Last time: ${describeSets(last)}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Filled in from last time. Change anything that's different, then tick each set.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (suggested != null) {
                    "Today: ${formatKg(suggested)} kg"
                } else {
                    "First time: pick a weight you can lift for ${slot.repMin}–${slot.repMax} reps with good form."
                },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
            suggestion?.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun WorkoutScreen(
    program: Program,
    draft: Draft,
    sessions: List<Session>,
    repo: ExerciseRepo,
    notes: Map<String, ExerciseNote>,
    onNoteChange: (String, ExerciseNote) -> Unit,
    onDraftChange: (Draft) -> Unit,
    onProgramChange: (Program) -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
) {
    val day = program.days[draft.dayIndex]
    val context = LocalContext.current
    var swapIndex by remember { mutableStateOf<Int?>(null) }
    var adding by remember { mutableStateOf(false) }
    var plateFor by remember { mutableStateOf<Double?>(null) }
    var showPlates by remember { mutableStateOf(false) }
    var noteFor by remember { mutableStateOf<String?>(null) }
    var confirmFinish by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    fun updateExercise(i: Int, change: (DraftExercise) -> DraftExercise) {
        onDraftChange(draft.copy(exercises = draft.exercises.mapIndexed { j, e -> if (j == i) change(e) else e }))
    }

    /** Swaps exercise [i] for [newId] today and in the programme, with a fresh suggested weight. */
    fun swapTo(i: Int, newId: String) {
        val slot = Progression.slotFor(program, draft, i)
        val slotIndex = draft.exercises[i].slotIndex ?: i
        updateExercise(i) { e ->
            val sets = slot?.let { Progression.prefill(it.copy(exerciseId = newId), sessions, e.sets.size) }
                ?: e.sets.map { DraftSet() }
            e.copy(exerciseId = newId, sets = sets)
        }
        if (slot == null) return
        onProgramChange(
            program.copy(
                days = program.days.mapIndexed { di, dd ->
                    if (di != draft.dayIndex) {
                        dd
                    } else {
                        dd.copy(slots = dd.slots.mapIndexed { si, s -> if (si == slotIndex) s.copy(exerciseId = newId) else s })
                    }
                },
            ),
        )
    }

    LazyColumn(
        modifier = Modifier.imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { WorkoutTopBar(draft.startedAt) }
        val lowerDay = day.slots.any { it.lowerBody }
        val upperDay = day.slots.any { !it.lowerBody }
        item { RoutineCard(Stretching.workoutWarmUp(lowerDay, upperDay)) }
        itemsIndexed(draft.exercises) { i, ex ->
            val slot = Progression.slotFor(program, draft, i)
            val note = notes[ex.exerciseId] ?: ExerciseNote()
            val label = SetTricks.label(draft.exercises, i)
            if (label != null && label.endsWith("1")) {
                val partner = draft.exercises.getOrNull(i + 1)?.let { repo.name(it.exerciseId) }
                Text(
                    "⚡ SUPERSET ${label.dropLast(1)}: ${repo.name(ex.exerciseId)} + ${partner ?: ""}. " +
                        "One set of each back to back, then rest.",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.tertiary)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            ExerciseCard(
                program = program,
                week = Progression.weekNumber(program, LocalDate.parse(draft.date)),
                ex = ex,
                slot = slot,
                sessions = sessions,
                repo = repo,
                note = note,
                superset = SetTricks.label(draft.exercises, i),
                canMoveUp = i > 0,
                canMoveDown = i < draft.exercises.size - 1,
                onSetChange = { si, s ->
                    val before = ex.sets.getOrNull(si)
                    updateExercise(i) { e -> e.copy(sets = Progression.fillDown(e.sets, si, s)) }
                    if (before != null && !before.done && s.done) {
                        // In a superset, rest only after the last exercise of the round.
                        val next = draft.exercises.getOrNull(i + 1)
                        val midSuperset = ex.group != null && next?.group == ex.group
                        if (!midSuperset) RestTimer.start(context, slot?.restSec ?: 90)
                    }
                },
                onAddDrop = {
                    updateExercise(i) { e ->
                        val last = e.sets.lastOrNull { !it.drop } ?: e.sets.lastOrNull()
                        if (last == null) e else e.copy(sets = e.sets + SetTricks.dropSet(last))
                    }
                },
                onPlates = { kg ->
                    plateFor = kg
                    showPlates = true
                },
                onNotes = { noteFor = ex.exerciseId },
                onMove = { by -> onDraftChange(draft.copy(exercises = SetTricks.move(draft.exercises, i, by))) },
                onSuperset = { onDraftChange(draft.copy(exercises = SetTricks.toggleSuperset(draft.exercises, i))) },
                onRemoveExercise = if (slot == null) {
                    { onDraftChange(draft.copy(exercises = draft.exercises.filterIndexed { j, _ -> j != i })) }
                } else {
                    null
                },
                onAddSet = {
                    updateExercise(i) { e ->
                        val last = e.sets.lastOrNull()
                        e.copy(sets = e.sets + DraftSet(weight = last?.weight ?: "", reps = last?.reps ?: ""))
                    }
                },
                onRemoveSet = {
                    updateExercise(i) { e -> if (e.sets.size > 1) e.copy(sets = e.sets.dropLast(1)) else e }
                },
                onSwap = { swapIndex = i },
                onSwapTo = { id -> swapTo(i, id) },
            )
        }
        item {
            OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Add an exercise for today") }
        }
        item {
            OutlinedButton(onClick = { plateFor = null; showPlates = true }, modifier = Modifier.fillMaxWidth()) { Text("Plate calculator") }
        }
        item { RoutineCard(Stretching.workoutCoolDown(lowerDay, upperDay)) }
        item {
            Button(onClick = { confirmFinish = true }, modifier = Modifier.fillMaxWidth()) { Text("Finish workout") }
        }
        item {
            OutlinedButton(onClick = { confirmDiscard = true }, modifier = Modifier.fillMaxWidth()) { Text("Discard workout") }
        }
    }

    if (adding) {
        AddExerciseDialog(repo, onDismiss = { adding = false }) { id ->
            adding = false
            val last = Progression.lastLog(id, sessions)
            val sets = List(3) {
                DraftSet(weight = last?.sets?.firstOrNull()?.weightKg?.let(::formatKg) ?: "", reps = last?.sets?.firstOrNull()?.reps?.toString() ?: "")
            }
            onDraftChange(draft.copy(exercises = draft.exercises + DraftExercise(id, sets, slotIndex = -1)))
        }
    }
    if (showPlates) PlateDialog(plateFor, remember { TrainingStore(context).loadGyms().first() }) { showPlates = false }
    noteFor?.let { id ->
        NotesDialog(repo.name(id), notes[id] ?: ExerciseNote(), onDismiss = { noteFor = null }) {
            onNoteChange(id, it)
            noteFor = null
        }
    }

    swapIndex?.let { i ->
        SwapDialog(
            currentId = draft.exercises[i].exerciseId,
            repo = repo,
            onDismiss = { swapIndex = null },
            onPick = { newId ->
                swapIndex = null
                swapTo(i, newId)
            },
        )
    }

    if (confirmFinish) {
        val ticked = draft.exercises.sumOf { e ->
            val timed = notes[e.exerciseId]?.timed == true
            e.sets.count { it.done && (timed || it.weight.toDoubleOrNull() != null) && (it.reps.toIntOrNull() ?: 0) > 0 }
        }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish workout?") },
            text = {
                Text(
                    if (ticked == 0) {
                        "No sets are ticked with a weight and reps, so nothing will be saved."
                    } else {
                        "$ticked ticked sets will be saved. Sets that aren't ticked are left out."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFinish = false
                    onFinish()
                }) { Text("Finish") }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this workout?") },
            text = { Text("Nothing from this workout will be saved.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onDiscard()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep going") } },
        )
    }
}

@Composable
private fun ExerciseCard(
    program: Program,
    week: Int,
    ex: DraftExercise,
    slot: Slot?,
    sessions: List<Session>,
    repo: ExerciseRepo,
    note: ExerciseNote,
    superset: String?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSetChange: (Int, DraftSet) -> Unit,
    onAddDrop: () -> Unit,
    onPlates: (Double?) -> Unit,
    onNotes: () -> Unit,
    onMove: (Int) -> Unit,
    onSuperset: () -> Unit,
    onRemoveExercise: (() -> Unit)?,
    onAddSet: () -> Unit,
    onRemoveSet: () -> Unit,
    onSwap: () -> Unit,
    onSwapTo: (String) -> Unit,
) {
    var showHow by rememberSaveable(ex.exerciseId) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val last = Progression.lastLog(ex.exerciseId, sessions)

    val ssColor = MaterialTheme.colorScheme.tertiary
    val hasDrop = ex.sets.any { it.drop }
    Card(
        Modifier.fillMaxWidth(),
        border = if (superset != null) androidx.compose.foundation.BorderStroke(2.dp, ssColor) else null,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (superset != null) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(ssColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(superset, color = MaterialTheme.colorScheme.onTertiary, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    repo.name(ex.exerciseId),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            if (superset != null || hasDrop) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (superset != null) TechniqueTag("SUPERSET", ssColor)
                    if (hasDrop) TechniqueTag("DROP SET", MaterialTheme.colorScheme.error)
                }
            }
            if (superset != null) {
                Text(
                    if (superset.endsWith("1")) {
                        "Do one set here, then go straight to ${superset.dropLast(1)}2 below with no rest. Rest after both."
                    } else {
                        "Do this straight after ${superset.dropLast(1)}1 above with no rest. Then rest and repeat."
                    },
                    style = MaterialTheme.typography.bodySmall, color = ssColor, fontWeight = FontWeight.SemiBold,
                )
            }
            if (hasDrop) {
                Text(
                    "Drop set on the last set: as soon as it's done, take off about 20% and keep going until you can't do another good rep.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (canMoveUp) TextButton(onClick = { onMove(-1) }) { Text("↑ Move up") }
                if (canMoveDown) TextButton(onClick = { onMove(1) }) { Text("↓ Move down") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onSwap) { Text("Swap") }
            }
            if (slot == null) Text("Added for today only.", style = MaterialTheme.typography.bodySmall)
            if (note.text.isNotBlank()) {
                Text("Note: ${note.text}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            if (slot != null) {
                val scheme = ProgramGenerator.week(program, week)
                val sets = ProgramGenerator.setsFor(program, slot, week)
                Text(
                    "$sets × ${slot.repMin}–${slot.repMax} reps · " +
                        (if (scheme.deload) "easy week" else "stop with ${scheme.rir} reps left") +
                        " · rest ${ProgramGenerator.restText(slot.restSec)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val work = ex.sets.firstOrNull()?.weight?.toDoubleOrNull()
                if (slot.role == SlotRole.MAIN && work != null) {
                    val warm = Progression.warmups(ex.exerciseId, work)
                    if (warm.isNotEmpty()) {
                        Text(
                            "Warm up first: " + warm.joinToString(", ") { "${formatKg(it.weightKg)} × ${it.reps}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (last != null) Text("Last time: ${describeSets(last)}", style = MaterialTheme.typography.bodySmall)
            val perSide = note.perSide ?: com.doolan.train.training.Analytics.isPerSide(repo.name(ex.exerciseId))
            if (note.timed) {
                com.doolan.train.training.Analytics.nextHold(ex.exerciseId, sessions)?.let { (_, tip) ->
                    Text("⏱ $tip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (perSide && !note.timed) {
                Text("One side at a time: log the reps for each side (e.g. 10 = 10 left and 10 right).", style = MaterialTheme.typography.bodySmall)
            }

            val timed = note.timed
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Set", Modifier.width(32.dp), style = MaterialTheme.typography.labelMedium)
                Text(if (timed) "Extra kg (optional)" else "Weight (kg)", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(
                    when {
                        timed -> "Seconds"
                        perSide -> "Reps each side"
                        else -> "Reps"
                    },
                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                )
                Text("Done", style = MaterialTheme.typography.labelMedium)
            }
            var straight = 0
            ex.sets.forEachIndexed { si, s ->
                if (!s.drop) straight++
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = if (s.drop) {
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f))
                    } else {
                        Modifier
                    },
                ) {
                    if (s.drop) {
                        Text(
                            "DROP", Modifier.width(32.dp), style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text("$straight", Modifier.width(32.dp))
                    }
                    SmallNumberField(s.weight, { onSetChange(si, s.copy(weight = it)) }, "kg", true, Modifier.weight(1f))
                    SmallNumberField(s.reps, { onSetChange(si, s.copy(reps = it)) }, if (timed) "sec" else "reps", false, Modifier.weight(1f))
                    Checkbox(checked = s.done, onCheckedChange = { onSetChange(si, s.copy(done = it)) })
                }
                if (s.drop) {
                    Text(
                        "↑ Drop set: straight after the set above, no rest, about 20% lighter.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error,
                    )
                }
                if (s.done && !timed) RirChips(s.rir) { onSetChange(si, s.copy(rir = it)) }
                Records.badge(ex.exerciseId, s, sessions, timed)?.let {
                    Text(it, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                }
            }
            Row {
                TextButton(onClick = onAddSet) { Text("+ Set") }
                if (ex.sets.size > 1) TextButton(onClick = onRemoveSet) { Text("− Set") }
                if (!timed) TextButton(onClick = onAddDrop) { Text("+ Drop set") }
            }
            Row {
                TextButton(onClick = onNotes) { Text(if (note.text.isBlank()) "Add note" else "Edit note") }
                if (Plates.usesBar(repo.get(ex.exerciseId))) {
                    TextButton(onClick = { onPlates(ex.sets.firstOrNull()?.weight?.toDoubleOrNull()) }) { Text("Plates") }
                }
                if (canMoveDown) TextButton(onClick = onSuperset) { Text(if (superset != null) "Superset ✓" else "Superset with next") }
                onRemoveExercise?.let { TextButton(onClick = it) { Text("Remove") } }
            }

            TextButton(onClick = { showHow = !showHow }) {
                Text(if (showHow) "Hide tips" else "Tips, easier / harder and how-to")
            }
            if (showHow) {
                if (slot != null) {
                    Text(
                        "Hit ${slot.repMax} reps on every set and the weight goes up ${formatKg(slot.incrementKg)} kg next time.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Progression.suggestion(slot.copy(exerciseId = ex.exerciseId), sessions)?.note?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "Go easier if your form breaks down or something hurts. Go harder when you hit the top of the rep " +
                        "range with good form for 2 sessions running.",
                    style = MaterialTheme.typography.bodySmall,
                )
                VariationButtons(ex.exerciseId, repo, onSwapTo)
                repo.get(ex.exerciseId)?.let { exercise -> ExerciseAnimation(exercise) }
                OutlinedButton(
                    onClick = { uriHandler.openUri(ExerciseImages.videoSearchUrl(repo.name(ex.exerciseId))) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Watch video on YouTube") }
                val steps = repo.get(ex.exerciseId)?.instructions.orEmpty()
                steps.forEachIndexed { n, line ->
                    Text("${n + 1}. $line", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun TechniqueTag(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = androidx.compose.ui.graphics.Color.White,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun SmallNumberField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    decimal: Boolean,
    modifier: Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onChange(input.filter { it.isDigit() || (decimal && it == '.') }.take(6)) },
        placeholder = { Text(hint) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun SwapDialog(
    currentId: String,
    repo: ExerciseRepo,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val options = remember(currentId) { repo.alternatives(currentId) }
    val q = query.trim()
    val shown = options.filter {
        q.isEmpty() || it.name.contains(q, ignoreCase = true) || (it.equipment ?: "").contains(q, ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Swap ${repo.name(currentId)}") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search, e.g. machine or dumbbell") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) Text("No matches.")
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown) { ex ->
                        Column {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(ex.id) }
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(ex.name)
                                Text(ex.equipment ?: "no equipment listed", style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
