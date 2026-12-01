package com.doolan.train.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.doolan.train.data.Importers
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.ActivityDay
import com.doolan.train.training.Analytics
import com.doolan.train.training.ExerciseLibrary
import com.doolan.train.training.GymProfile
import com.doolan.train.training.MuscleGroup
import com.doolan.train.training.MuscleState
import com.doolan.train.training.WeightLog
import com.doolan.train.training.formatKg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM")

// ---------------- Body map ----------------

@Composable
private fun stateColor(s: MuscleState?): Color = when (s) {
    MuscleState.RECOVERING -> MaterialTheme.colorScheme.tertiary
    MuscleState.TRAINED -> MaterialTheme.colorScheme.primary
    MuscleState.LOW -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    else -> MaterialTheme.colorScheme.outlineVariant
}

/** A front and back figure, each muscle coloured by whether it's trained, recovering or missed this week. */
@Composable
fun BodyMapCard(states: Map<MuscleGroup, MuscleState>) {
    val colors = MuscleGroup.entries.associateWith { stateColor(states[it]) }
    val skin = MaterialTheme.colorScheme.surfaceVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Muscle map", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(130.dp, 250.dp)) { drawFront(colors, skin) }
                    Text("Front", style = MaterialTheme.typography.labelSmall)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(130.dp, 250.dp)) { drawBack(colors, skin) }
                    Text("Back", style = MaterialTheme.typography.labelSmall)
                }
            }
            listOf(MuscleState.TRAINED, MuscleState.LOW, MuscleState.RECOVERING, MuscleState.UNTRAINED).forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(stateColor(s)))
                    val names = states.filterValues { it == s }.keys.joinToString(", ") { it.label }
                    Text(s.label + if (names.isNotEmpty()) ": $names" else "", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun DrawScope.part(c: Color, x1: Float, y1: Float, x2: Float, y2: Float, round: Float = 0.04f) {
    val w = size.width
    val h = size.height
    drawRoundRect(c, Offset(x1 * w, y1 * h), Size((x2 - x1) * w, (y2 - y1) * h), CornerRadius(round * w, round * w))
}

private fun DrawScope.both(c: Color, x1: Float, y1: Float, x2: Float, y2: Float, round: Float = 0.04f) {
    part(c, x1, y1, x2, y2, round)
    part(c, 1 - x2, y1, 1 - x1, y2, round)
}

private fun DrawScope.base(skin: Color) {
    val w = size.width
    drawCircle(skin, radius = 0.09f * w, center = Offset(0.5f * w, 0.07f * size.height))
    part(skin, 0.45f, 0.11f, 0.55f, 0.15f, 0.02f) // neck
    part(skin, 0.33f, 0.15f, 0.67f, 0.5f, 0.08f) // torso
    both(skin, 0.13f, 0.17f, 0.31f, 0.56f, 0.06f) // arms
    both(skin, 0.35f, 0.5f, 0.49f, 0.97f, 0.06f) // legs
}

private fun DrawScope.drawFront(c: Map<MuscleGroup, Color>, skin: Color) {
    base(skin)
    both(c.getValue(MuscleGroup.SHOULDERS), 0.2f, 0.15f, 0.34f, 0.24f, 0.08f)
    both(c.getValue(MuscleGroup.CHEST), 0.35f, 0.17f, 0.495f, 0.28f, 0.05f)
    both(c.getValue(MuscleGroup.ARMS), 0.16f, 0.25f, 0.28f, 0.38f, 0.06f) // biceps
    both(c.getValue(MuscleGroup.ARMS), 0.14f, 0.4f, 0.25f, 0.52f, 0.05f) // forearms
    both(c.getValue(MuscleGroup.QUADS), 0.36f, 0.54f, 0.485f, 0.74f, 0.07f)
    both(c.getValue(MuscleGroup.CALVES), 0.38f, 0.79f, 0.47f, 0.93f, 0.05f)
}

private fun DrawScope.drawBack(c: Map<MuscleGroup, Color>, skin: Color) {
    base(skin)
    both(c.getValue(MuscleGroup.SHOULDERS), 0.2f, 0.15f, 0.34f, 0.24f, 0.08f)
    part(c.getValue(MuscleGroup.BACK), 0.38f, 0.15f, 0.62f, 0.25f, 0.05f) // upper back
    both(c.getValue(MuscleGroup.BACK), 0.34f, 0.26f, 0.495f, 0.42f, 0.05f) // lats
    both(c.getValue(MuscleGroup.ARMS), 0.16f, 0.25f, 0.28f, 0.38f, 0.06f) // triceps
    part(c.getValue(MuscleGroup.HAMSTRINGS_GLUTES), 0.36f, 0.46f, 0.64f, 0.56f, 0.07f) // glutes
    both(c.getValue(MuscleGroup.HAMSTRINGS_GLUTES), 0.36f, 0.58f, 0.485f, 0.75f, 0.07f)
    both(c.getValue(MuscleGroup.CALVES), 0.37f, 0.78f, 0.48f, 0.92f, 0.06f)
}

// ---------------- Activity heatmap ----------------

/** Six months of training as little squares: purple weights, orange runs, dark both. */
@Composable
fun ActivityHeatmapCard(days: List<ActivityDay>, today: LocalDate) {
    val lift = MaterialTheme.colorScheme.primary
    val run = MaterialTheme.colorScheme.tertiary
    val both = MaterialTheme.colorScheme.onPrimaryContainer
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val sessions = days.sumOf { it.total }
    val streak = Analytics.activeWeeksInARow(days, today)
    val weeks = maxOf(1, days.size / 7)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Last 6 months", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "$sessions sessions · $streak ${if (streak == 1) "week" else "weeks"} in a row with training",
                style = MaterialTheme.typography.bodySmall,
            )
            Canvas(Modifier.fillMaxWidth().aspectRatio(weeks / 7f)) {
                val cell = size.width / weeks
                val gap = cell * 0.18f
                days.forEachIndexed { i, d ->
                    val color = when {
                        d.date.isAfter(today) -> Color.Transparent
                        d.lifts > 0 && d.runs > 0 -> both
                        d.lifts > 0 -> lift
                        d.runs > 0 -> run
                        else -> empty
                    }
                    drawRoundRect(
                        color, Offset((i / 7) * cell, (i % 7) * cell), Size(cell - gap, cell - gap),
                        CornerRadius(cell * 0.2f, cell * 0.2f),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Weights" to lift, "Run" to run, "Both" to both).forEach { (l, c) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(c))
                        Text(l, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

// ---------------- Bodyweight progress ----------------

private const val BODY_PREFS = "body_prefs"

fun goalWeight(context: Context): Double? =
    context.getSharedPreferences(BODY_PREFS, Context.MODE_PRIVATE).getFloat("goal_kg", 0f).toDouble().takeIf { it > 0 }

/** Every weigh-in as a dot, the 7-day average as a line, your goal as a dashed line, plus the trend. */
@Composable
fun WeightProgressCard(weights: List<WeightLog>, today: LocalDate) {
    val context = LocalContext.current
    var goal by remember { mutableStateOf(goalWeight(context)) }
    var range by rememberSaveable { mutableIntStateOf(1) }
    var editingGoal by remember { mutableStateOf(false) }
    val ranges = listOf("1 month" to 30, "3 months" to 90, "6 months" to 182, "All" to null)
    val trend = Analytics.weightTrend(weights, today, ranges[range].second, goal)
    val line = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val goalColor = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bodyweight progress", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ranges.forEachIndexed { i, (label, _) ->
                    FilterChip(
                        selected = range == i, onClick = { range = i },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            if (trend.points.size < 2) {
                Text("Log your weight a few times to see your progress line.", style = MaterialTheme.typography.bodySmall)
            } else {
                val values = trend.points.map { it.second } + trend.average.map { it.second } + listOfNotNull(goal)
                val lo = values.min() - 0.5
                val hi = values.max() + 0.5
                val first = trend.points.first().first
                val spanDays = maxOf(1L, ChronoUnit.DAYS.between(first, trend.points.last().first))
                Row {
                    Column(Modifier.height(180.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Text(formatKg((hi * 10).roundToInt() / 10.0), style = MaterialTheme.typography.labelSmall)
                        Text(formatKg((lo * 10).roundToInt() / 10.0), style = MaterialTheme.typography.labelSmall)
                    }
                    Canvas(Modifier.weight(1f).height(180.dp).padding(start = 6.dp)) {
                        fun x(d: LocalDate) = ChronoUnit.DAYS.between(first, d).toFloat() / spanDays * size.width
                        fun y(v: Double) = ((hi - v) / (hi - lo) * size.height).toFloat()
                        for (i in 0..3) {
                            val gy = size.height * i / 3f
                            drawLine(grid, Offset(0f, gy), Offset(size.width, gy), 1f)
                        }
                        goal?.let { g ->
                            drawLine(
                                goalColor, Offset(0f, y(g)), Offset(size.width, y(g)), 3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                            )
                        }
                        trend.points.forEach { (d, v) -> drawCircle(dot, 5f, Offset(x(d), y(v))) }
                        val path = Path()
                        trend.average.forEachIndexed { i, (d, v) ->
                            if (i == 0) path.moveTo(x(d), y(v)) else path.lineTo(x(d), y(v))
                        }
                        drawPath(path, line, style = Stroke(width = 6f))
                        trend.average.lastOrNull()?.let { (d, v) -> drawCircle(line, 9f, Offset(x(d), y(v))) }
                    }
                }
                Row {
                    Text(
                        first.format(SHORT_DATE), style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f).padding(start = 28.dp),
                    )
                    Text(trend.points.last().first.format(SHORT_DATE), style = MaterialTheme.typography.labelSmall)
                }
                val now = trend.average.last().second
                val change = now - trend.average.first().second
                Text(
                    "Now ${formatKg((now * 10).roundToInt() / 10.0)} kg (7-day average) · " +
                        (if (change <= 0) "down " else "up ") +
                        "${formatKg((abs(change) * 10).roundToInt() / 10.0)} kg in this period",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                trend.perWeek?.let { pw ->
                    val r = (abs(pw) * 100).roundToInt() / 100.0
                    Text(
                        "Trend: " + (if (pw < 0) "losing" else "gaining") + " about ${formatKg(r)} kg a week. " +
                            when {
                                abs(pw) < 0.1 -> "Steady, which suits recomposition."
                                pw < -0.9 -> "That's fast; you may lose muscle. Eat a little more."
                                pw > 0.5 -> "That's fast; some of it will be fat."
                                else -> "A sensible pace."
                            },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                trend.goalDate?.let {
                    Text(
                        "At this rate you'll reach your goal around ${it.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = goalColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text("Dots: each weigh-in · Line: 7-day average · Dashed: your goal", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { editingGoal = true }) {
                Text(goal?.let { "Goal: ${formatKg(it)} kg · change" } ?: "Set a goal weight")
            }
        }
    }

    if (editingGoal) {
        var text by remember { mutableStateOf(goal?.let(::formatKg) ?: "") }
        AlertDialog(
            onDismissRequest = { editingGoal = false },
            title = { Text("Goal weight") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "For recomposition, your goal may be close to your weight now. The waist measurement tells you more.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                        label = { Text("kg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = text.toDoubleOrNull()?.takeIf { it in 30.0..300.0 }
                    context.getSharedPreferences(BODY_PREFS, Context.MODE_PRIVATE).edit()
                        .putFloat("goal_kg", (v ?: 0.0).toFloat()).apply()
                    goal = v
                    editingGoal = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingGoal = false }) { Text("Cancel") } },
        )
    }
}

// ---------------- Before / after photos ----------------

@Composable
private fun PhotoLabel(text: String, modifier: Modifier) {
    Text(
        text, color = Color.White, style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .padding(8.dp)
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Two photos on top of each other: drag the slider to wipe between before and after. */
@Composable
fun PhotoCompare(photos: List<File>) {
    if (photos.size < 2) return
    var before by remember(photos.size) { mutableIntStateOf(0) }
    var after by remember(photos.size) { mutableIntStateOf(photos.lastIndex) }
    var split by remember { mutableFloatStateOf(0.5f) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Before and after: drag the slider", style = MaterialTheme.typography.labelLarge)
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(16.dp))) {
            AsyncImage(
                model = photos[after], contentDescription = "After", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            AsyncImage(
                model = photos[before],
                contentDescription = "Before",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().drawWithContent {
                    clipRect(right = size.width * split) { this@drawWithContent.drawContent() }
                    drawLine(Color.White, Offset(size.width * split, 0f), Offset(size.width * split, size.height), 6f)
                },
            )
            PhotoLabel(photos[before].nameWithoutExtension, Modifier.align(Alignment.TopStart))
            PhotoLabel(photos[after].nameWithoutExtension, Modifier.align(Alignment.TopEnd))
        }
        Slider(value = split, onValueChange = { split = it })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Before:", style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { before-- }, enabled = before > 0) { Text("‹ Earlier") }
            TextButton(onClick = { before++ }, enabled = before < after - 1) { Text("Later ›") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("After:", style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { after-- }, enabled = after > before + 1) { Text("‹ Earlier") }
            TextButton(onClick = { after++ }, enabled = after < photos.lastIndex) { Text("Later ›") }
        }
    }
}

// ---------------- Gym equipment ----------------

/** Your gyms: which bar and plates each has. The plate calculator uses the one ticked. */
@Composable
fun GymProfilesCard() {
    val context = LocalContext.current
    val store = remember { TrainingStore(context) }
    var gyms by remember { mutableStateOf(store.loadGyms()) }
    var editing by remember { mutableStateOf<Int?>(null) }
    fun save(list: List<GymProfile>) {
        gyms = list
        store.saveGyms(list)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Gyms and equipment", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("The plate calculator only uses the plates your gym has. Tick the gym you're at.", style = MaterialTheme.typography.bodySmall)
            gyms.forEachIndexed { i, g ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = i == 0, onClick = { save(listOf(g) + gyms.filterIndexed { j, _ -> j != i }) })
                    Column(Modifier.weight(1f)) {
                        Text(g.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${formatKg(g.barKg)} kg bar · plates " + g.plates.sortedDescending().joinToString(", ") { formatKg(it) },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = { editing = i }) { Text("Edit") }
                }
            }
            OutlinedButton(onClick = {
                save(gyms + GymProfile("Gym ${gyms.size + 1}"))
                editing = gyms.lastIndex
            }) { Text("+ Add a gym") }
        }
    }
    val i = editing
    val g = i?.let { gyms.getOrNull(it) }
    if (i != null && g != null) {
        var name by remember(i) { mutableStateOf(g.name) }
        var bar by remember(i) { mutableStateOf(g.barKg) }
        var plates by remember(i) { mutableStateOf(g.plates.toSet()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit gym") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(30) },
                        label = { Text("Name, e.g. Anytime Mascot") }, singleLine = true,
                    )
                    Text("Bar", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(20.0, 15.0, 10.0, 7.0).forEach { b ->
                            FilterChip(selected = bar == b, onClick = { bar = b }, label = { Text("${formatKg(b)} kg") })
                        }
                    }
                    Text("Plates (each)", style = MaterialTheme.typography.labelLarge)
                    listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25, 0.5).chunked(4).forEach { row ->
                        Row {
                            row.forEach { p ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Checkbox(checked = p in plates, onCheckedChange = { on -> plates = if (on) plates + p else plates - p })
                                    Text(formatKg(p), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    save(
                        gyms.mapIndexed { j, old ->
                            if (j == i) GymProfile(name.ifBlank { old.name }, bar, plates.sortedDescending().ifEmpty { old.plates }) else old
                        },
                    )
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = {
                if (gyms.size > 1) {
                    TextButton(onClick = {
                        save(gyms.filterIndexed { j, _ -> j != i })
                        editing = null
                    }) { Text("Delete") }
                }
            },
        )
    }
}

// ---------------- Import ----------------

/** Bring in old workouts from Strong, Hevy or FitNotes (their CSV export). */
@Composable
fun ImportCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                    val lib = context.assets.open("exercises.json").bufferedReader().use { ExerciseLibrary.parse(it.readText()) }
                    val result = Importers.parse(text, Importers.matcher(lib.associate { it.id to it.name }))
                    if (result == null) {
                        "That file isn't a Strong, Hevy or FitNotes export. Export as CSV from the other app and try again."
                    } else {
                        val store = TrainingStore(context)
                        val old = store.loadSessions()
                        val merged = Importers.merge(old, result.sessions)
                        store.saveSessions(merged)
                        val added = merged.size - old.size
                        "Imported $added ${if (added == 1) "workout" else "workouts"} from ${result.source.label}" +
                            (if (result.sessions.size > added) " (${result.sessions.size - added} were already here)" else "") +
                            ". Warm-ups and cardio were left out. Suggested weights now use this history."
                    }
                }
            }.getOrElse { "Couldn't read that file." }
            busy = false
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Import old workouts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Used Strong, Hevy or FitNotes before? Export your workouts as a CSV file in that app, then pick the file here.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = { picker.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) }, enabled = !busy) {
                Text(if (busy) "Importing…" else "Choose CSV file")
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
