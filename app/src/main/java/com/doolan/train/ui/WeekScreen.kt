@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Settings
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalContext
import com.doolan.train.reminders.ReminderStore
import com.doolan.train.reminders.WeeklyReminder
import com.doolan.train.training.ReminderTime
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.LiftGoal
import com.doolan.train.training.PlannedDay
import com.doolan.train.training.Program
import com.doolan.train.training.ProgramGenerator
import com.doolan.train.training.ProgramOptions
import com.doolan.train.training.Stretching
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunProgram
import com.doolan.train.training.RunTarget
import com.doolan.train.training.Session
import com.doolan.train.training.SessionKind
import com.doolan.train.training.WeekPlan
import com.doolan.train.training.WeekPlanner
import com.doolan.train.training.formatKm
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Tab numbers in AppRoot. */
const val TAB_LIFT = 1
const val TAB_RUN = 2

private val SHORT_DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val WEEK_OF = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun WeekScreen(store: TrainingStore, profileStore: ProfileStore, onOpenTab: (Int) -> Unit) {
    var week by remember { mutableStateOf(store.loadWeekPlan()) }
    var program by remember { mutableStateOf(store.loadProgram()) }
    var runPlan by remember { mutableStateOf(store.loadRunProgram()) }
    val sessions = remember { store.loadSessions() }
    val runs = remember { store.loadRuns() }
    var planning by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    if (settings) {
        androidx.activity.compose.BackHandler { settings = false }
        SettingsScreen(onBack = { settings = false })
        return
    }


    val w = week
    val showSetup = w == null || planning

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (showSetup) "Plan my week" else "This week") },
                actions = {
                    androidx.compose.material3.IconButton(onClick = { settings = true }) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Filled.Settings,
                            contentDescription = "Settings",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (showSetup) {
                WeekSetup(
                    existing = w,
                    program = program,
                    runPlan = runPlan,
                    defaultLiftDays = program?.daysPerWeek ?: profileStore.loadProfile()?.trainingDays ?: 3,
                    canCancel = w != null,
                    onCancel = { planning = false },
                    onCreate = { liftGoal, liftDays, runTarget, km, available, sport, liftOptions ->
                        val fit = WeekPlanner.fit(liftGoal != null, liftDays, runTarget != null, available.size)
                        if (fit.error == null) {
                            var newProgram = program
                            var newRunPlan = runPlan
                            if (liftGoal != null) {
                                newProgram = ProgramGenerator.generate(liftGoal, fit.liftDays, today, liftOptions)
                                store.saveProgram(newProgram)
                                store.saveDraft(null)
                            }
                            if (runTarget != null) {
                                // Keep the race date and paces if the target hasn't changed.
                                val same = runPlan?.takeIf { it.target == runTarget }
                                newRunPlan = RunPlanner.generate(
                                    runTarget, km, today, fit.runsPerWeek,
                                    raceDate = same?.raceDate?.let(LocalDate::parse)?.takeIf { it > today },
                                    fitnessKm = runPlan?.fitnessKm,
                                    fitnessSec = runPlan?.fitnessSec,
                                )
                                store.saveRunProgram(newRunPlan)
                            }
                            val legs = if (liftGoal != null) ProgramGenerator.legDays(fit.liftDays, split) else emptyList()
                            val plan = WeekPlanner.build(
                                available = available,
                                fit = fit,
                                legDays = legs,
                                liftStartDate = if (liftGoal != null) newProgram?.startDate else null,
                                runStartDate = if (runTarget != null) newRunPlan?.startDate else null,
                                sportDays = sport,
                            )
                            store.saveWeekPlan(plan)
                            program = newProgram
                            runPlan = newRunPlan
                            week = plan
                            planning = false
                        }
                    },
                )
            } else {
                WeekHome(
                    week = w!!,
                    program = program,
                    runPlan = runPlan,
                    sessions = sessions,
                    runs = runs,
                    today = today,
                    onOpenTab = onOpenTab,
                    onReplan = { planning = true },
                )
            }
        }
    }
}

@Composable
private fun WeekSetup(
    existing: WeekPlan?,
    program: Program?,
    runPlan: RunProgram?,
    defaultLiftDays: Int,
    canCancel: Boolean,
    onCancel: () -> Unit,
    onCreate: (LiftGoal?, Int, RunTarget?, Double, Set<Int>, Set<Int>, ProgramOptions) -> Unit,
) {
    val liftOptions = LiftGoal.entries.map { it.label } + "No weights"
    val runOptions = RunTarget.entries.map { it.label } + "No running"

    var liftChoice by rememberSaveable {
        mutableIntStateOf(
            if (existing != null && existing.liftDays == 0) LiftGoal.entries.size
            else program?.goal?.ordinal ?: LiftGoal.HYPERTROPHY.ordinal,
        )
    }
    var liftDays by rememberSaveable { mutableIntStateOf(defaultLiftDays.coerceIn(1, 6)) }
    val baseOptions = program?.options ?: ProgramOptions(sessionMinutes = 60)
    var minutes by rememberSaveable { mutableIntStateOf(baseOptions.sessionMinutes) }
    var split by rememberSaveable { mutableStateOf(baseOptions.split) }
    var timeSavers by rememberSaveable { mutableStateOf(baseOptions.timeSavers) }
    var runChoice by rememberSaveable {
        mutableIntStateOf(
            if (existing != null && existing.runsPerWeek == 0) RunTarget.entries.size
            else runPlan?.target?.ordinal ?: RunTarget.entries.size,
        )
    }
    var km by rememberSaveable { mutableStateOf("") }
    var available by remember {
        mutableStateOf(existing?.days?.filter { it.available }?.map { it.dayOfWeek - 1 }?.toSet() ?: (0..6).toSet())
    }
    var sport by remember { mutableStateOf(existing?.sportDays?.map { it - 1 }?.toSet() ?: emptySet()) }

    val liftGoal = LiftGoal.entries.getOrNull(liftChoice)
    val runTarget = RunTarget.entries.getOrNull(runChoice)
    val weekly = km.toDoubleOrNull() ?: 0.0
    val fit = WeekPlanner.fit(liftGoal != null, liftDays, runTarget != null, available.size)
    val fitError = fit.error
    val preview: List<SessionKind?>? = if (fitError == null) {
        val legs = if (liftGoal != null) ProgramGenerator.legDays(fit.liftDays, program?.options?.split ?: com.doolan.train.training.Split.AUTO) else emptyList()
        WeekPlanner.layout(available.toList(), fit.liftDays, fit.runsPerWeek, legs, sport)
    } else {
        null
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Pick what you're training for and the days you can train. The app fits it into your week, one session a day.",
            style = MaterialTheme.typography.bodyMedium,
        )

        SectionTitle("Weights")
        ChipRow(liftOptions, liftChoice) { liftChoice = it }
        if (liftGoal != null) {
            Text("Lift days per week", style = MaterialTheme.typography.labelLarge)
            ChipRow((1..6).map { it.toString() }, liftDays - 1) { liftDays = it + 1 }

            Text("Time per session", style = MaterialTheme.typography.labelLarge)
            val minuteChoices = listOf(30, 45, 60, 75, 90)
            ChipRow(minuteChoices.map { "$it min" }, minuteChoices.indexOf(minutes).coerceAtLeast(0)) { minutes = minuteChoices[it] }

            val splits = ProgramGenerator.splitsFor(liftDays)
            if (split !in splits) split = com.doolan.train.training.Split.AUTO
            if (splits.size > 1) {
                Text("Split", style = MaterialTheme.typography.labelLarge)
                MultiChipRow(splits.map { it.label }, setOf(splits.indexOf(split))) { split = splits[it] }
                Text(split.detail, style = MaterialTheme.typography.bodySmall)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(checked = timeSavers, onCheckedChange = { timeSavers = it })
                Text("Use supersets and drop sets to fit more in")
            }
            Text(
                if (timeSavers) {
                    "Shorter sessions get more supersets and drop sets, so you keep the work but cut the waiting."
                } else {
                    "Workouts that run over drop smaller exercises instead."
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionTitle("Running")
        ChipRow(runOptions, runChoice) { runChoice = it }
        if (runTarget != null) {
            OutlinedTextField(
                value = km,
                onValueChange = { input -> km = input.filter { it.isDigit() || it == '.' }.take(5) },
                label = { Text("How far you run in a normal week now") },
                suffix = { Text("km") },
                placeholder = { Text("0 if you don't run yet") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            longTargetWarning(runTarget, weekly)?.let { WarningText(it) }
        }

        SectionTitle("Days you can train")
        Text("Untick days you can't fit a session in.", style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SHORT_DAYS.forEachIndexed { d, name ->
                FilterChip(
                    selected = d in available,
                    onClick = { available = if (d in available) available - d else available + d },
                    label = { Text(name) },
                )
            }
        }

        SectionTitle("Soccer or other sport (optional)")
        Text(
            "Days you play sport. They count as hard days, so hard runs and leg workouts are kept off them " +
                "and the days either side where possible.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SHORT_DAYS.forEachIndexed { d, name ->
                FilterChip(
                    selected = d in sport,
                    onClick = { sport = if (d in sport) sport - d else sport + d },
                    label = { Text(name) },
                )
            }
        }

        if (fitError != null) {
            WarningText(fitError)
        } else if (preview != null) {
            SectionTitle("Your week")
            fit.notes.forEach { WarningText(it) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    preview.forEachIndexed { d, kind ->
                        Row {
                            Text(SHORT_DAYS[d], Modifier.width(48.dp), fontWeight = FontWeight.Bold)
                            Text(
                                when {
                                    kind != null -> kind.label
                                    d in available -> "Rest"
                                    else -> "Not training"
                                } + if (d in sport) " + sport" else "",
                            )
                        }
                    }
                }
            }
        }

        Text(
            "Creating this replaces your current weights and running plans. Logged workouts and runs are kept, " +
                "and your weights carry over.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = {
                onCreate(
                    liftGoal, liftDays, runTarget, weekly, available, sport,
                    baseOptions.copy(sessionMinutes = minutes, split = split, timeSavers = timeSavers),
                )
            },
            enabled = fitError == null,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Create my week") }
        if (canCancel) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        } else {
            Text("New phone? Restore your backup instead:", style = MaterialTheme.typography.bodySmall)
            BackupCard()
            UpdateCard()
        }
    }
}

private data class DayView(val title: String, val detail: String?, val done: Boolean, val tab: Int?)

@Composable
private fun WeekHome(
    week: WeekPlan,
    program: Program?,
    runPlan: RunProgram?,
    sessions: List<Session>,
    runs: List<RunLog>,
    today: LocalDate,
    onOpenTab: (Int) -> Unit,
    onReplan: () -> Unit,
) {
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    var showMobility by remember { mutableStateOf(false) }
    if (showMobility) RoutineDialog(Stretching.restDayMobility) { showMobility = false }
    val runWeekNumber = runPlan?.let { RunPlanner.weekNumber(it, today).coerceIn(1, it.weeks.size) }
    val runWeek = runPlan?.weeks?.getOrNull((runWeekNumber ?: 1) - 1)
    val mismatch =
        (week.liftStartDate != null && week.liftStartDate != program?.startDate) ||
            (week.runStartDate != null && week.runStartDate != runPlan?.startDate)

    fun describe(day: PlannedDay): DayView {
        val date = monday.plusDays((day.dayOfWeek - 1).toLong()).toString()
        val kind = day.kind
        return when (kind) {
            null -> DayView(
                when {
                    day.dayOfWeek in week.sportDays -> "Sport"
                    day.available -> "Rest"
                    else -> "Not training"
                },
                if (day.dayOfWeek in week.sportDays) {
                    "Counts as a hard day for your legs. Tap for stretches."
                } else {
                    "Tap for a 10-minute stretching routine"
                },
                false,
                null,
            )
            SessionKind.LIFT -> {
                val days = program?.days.orEmpty()
                val name = if (days.isEmpty()) null else days[(day.liftOrder ?: 0) % days.size].name
                DayView(
                    title = "Weights" + (name?.let { ": $it" } ?: ""),
                    detail = program?.goal?.label,
                    done = sessions.any { it.date == date },
                    tab = TAB_LIFT,
                )
            }
            else -> {
                val run = day.runIndex?.let { runWeek?.runs?.getOrNull(it) }
                val start = runPlan?.startDate ?: ""
                DayView(
                    title = run?.let { "${it.type.label} · ${formatKm(it.distanceKm)} km" } ?: kind.label,
                    detail = runPlan?.let { "${it.target.label} plan, week $runWeekNumber" },
                    done = runs.any { it.date >= start && it.week == runWeekNumber && it.runIndex == day.runIndex },
                    tab = TAB_RUN,
                )
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { UpdateBanner() }
        item { GarminCard(compact = true) }
        item {
            val views = week.days.map { describe(it) }.filter { it.tab != null }
            val done = views.count { it.done }
            HeroCard(
                caption = "Week of ${monday.format(WEEK_OF)}",
                title = if (views.isNotEmpty() && done == views.size) "Week complete 🎉" else "$done of ${views.size} done",
                color = MaterialTheme.colorScheme.primary,
                icon = ForgeIcons.WEEK,
            ) {
                LinearProgressIndicator(
                    progress = { if (views.isEmpty()) 0f else done.toFloat() / views.size },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                HeroText(
                    listOfNotNull(
                        week.liftDays.takeIf { it > 0 }?.let { "$it weights ${if (it == 1) "session" else "sessions"}" },
                        week.runsPerWeek.takeIf { it > 0 }?.let { "$it runs" },
                    ).joinToString(" · ") + ". Tap a day to open it.",
                )
            }
        }
        if (mismatch) {
            item {
                WarningText(
                    "Your weights or running plan was changed on its own tab, so this view may not match. " +
                        "Tap Re-plan my week to line them up.",
                )
            }
        }
        items(week.notes) { WarningText(it) }

        items(week.days) { day ->
            val view = describe(day)
            val isToday = monday.plusDays((day.dayOfWeek - 1).toLong()) == today
            val tab = view.tab
            val accent = when (tab) {
                TAB_LIFT -> MaterialTheme.colorScheme.primary
                TAB_RUN -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.outline
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = if (isToday) androidx.compose.foundation.BorderStroke(2.dp, accent) else null,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (tab != null) onOpenTab(tab) else showMobility = true },
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    IconBadge(
                        when (tab) {
                            TAB_LIFT -> ForgeIcons.LIFT
                            TAB_RUN -> ForgeIcons.RUN
                            else -> ForgeIcons.STRETCH
                        },
                        accent,
                    )
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                WeekPlanner.DAY_NAMES[day.dayOfWeek - 1],
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (isToday) {
                                Text(
                                    "TODAY",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(accent).padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(view.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        view.detail?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (view.done) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) { Text("✓", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
                    } else {
                        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
        item {
            OutlinedButton(onClick = onReplan, modifier = Modifier.fillMaxWidth()) { Text("Re-plan my week") }
        }
    }
}

@Composable
internal fun ReminderCard() {
    val context = LocalContext.current
    val store = remember { ReminderStore(context) }
    var enabled by remember { mutableStateOf(store.enabled && WeeklyReminder.hasPermission(context)) }
    var hour by remember { mutableIntStateOf(store.hour) }
    var blocked by remember { mutableStateOf(false) }

    fun save(on: Boolean, h: Int) {
        WeeklyReminder.apply(context, on, h)
        enabled = on
        hour = h
    }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        blocked = !granted
        save(granted, hour)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sunday reminder", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = { on ->
                        if (on && !WeeklyReminder.hasPermission(context) && Build.VERSION.SDK_INT >= 33) {
                            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            save(on, hour)
                        }
                    },
                )
            }
            Text(
                "A notification on your phone every Sunday evening to plan your training week.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (enabled) {
                ChipRow(
                    ReminderTime.HOURS.map { ReminderTime.label(it) },
                    ReminderTime.HOURS.indexOf(hour).coerceAtLeast(0),
                ) { save(true, ReminderTime.HOURS[it]) }
                Text("Next reminder: Sunday at ${ReminderTime.label(hour)}.", style = MaterialTheme.typography.bodySmall)
            }
            if (blocked) {
                WarningText(
                    "Notifications are blocked for this app. To allow them, open your phone's Settings, " +
                        "then Apps, Forge, Notifications.",
                )
            }
        }
    }
}
