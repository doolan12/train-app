package com.doolan.train.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.doolan.train.gym.RestTimer
import com.doolan.train.training.ExerciseNote
import com.doolan.train.training.ExerciseRepo
import com.doolan.train.training.Plates
import com.doolan.train.training.formatKg
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDateTime

/** "1:30" style text. */
fun clockText(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Ticks every second while shown. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}

/** Workout clock and rest countdown, shown at the top of a workout. */
@Composable
fun WorkoutTopBar(startedAt: String?) {
    val context = LocalContext.current
    val endsAt by RestTimer.endsAt.collectAsState()
    val length by RestTimer.length.collectAsState()
    val now = rememberNow()
    val elapsed = startedAt?.let {
        runCatching { Duration.between(LocalDateTime.parse(it), LocalDateTime.now()).seconds }.getOrNull()
    }
    val left = if (endsAt == 0L) 0 else ((endsAt - now + 999) / 1000).toInt().coerceAtLeast(0)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (left > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Workout time ${elapsed?.let { clockText(it) } ?: "–"}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (left > 0) {
                    Text("Rest ${clockText(left.toLong())}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
            if (left > 0) {
                LinearProgressIndicator(
                    progress = { if (length > 0) 1f - left.toFloat() / length else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { RestTimer.add(context, -15) }) { Text("−15s") }
                    TextButton(onClick = { RestTimer.add(context, 15) }) { Text("+15s") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { RestTimer.stop(context) }) { Text("Skip rest") }
                }
            } else {
                Text(
                    "Tick a set and the rest timer starts. Your phone buzzes when it's time to go again.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** How hard was that set? Reps you could still have done (RIR). */
@Composable
fun RirChips(value: String, onPick: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Reps left:", style = MaterialTheme.typography.labelSmall)
        listOf("0", "1", "2", "3", "4+").forEach { label ->
            val v = label.removeSuffix("+")
            FilterChip(
                selected = value == v,
                onClick = { onPick(if (value == v) "" else v) },
                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

/** Shows which plates go on each side of the bar. */
@Composable
fun PlateDialog(startKg: Double?, gym: com.doolan.train.training.GymProfile? = null, onDismiss: () -> Unit) {
    var target by remember { mutableStateOf(startKg?.let(::formatKg) ?: "") }
    var bar by remember { mutableStateOf(gym?.barKg?.let(::formatKg) ?: "20") }
    val t = target.toDoubleOrNull()
    val b = bar.toDoubleOrNull() ?: 20.0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plate calculator") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it.filter { c -> c.isDigit() || c == '.' }.take(6) },
                    label = { Text("Total weight (kg)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                gym?.let { Text("${it.name}: plates you have there only. Change in Settings.", style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("20", "15", "10", "7").forEach { opt ->
                        FilterChip(selected = bar == opt, onClick = { bar = opt }, label = { Text("$opt kg bar") })
                    }
                }
                if (t != null) {
                    val load = Plates.perSide(t, b, gym?.plates ?: Plates.STANDARD)
                    Text("Each side: ${Plates.text(load)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (!load.exact) {
                        Text(
                            "Can't make exactly ${formatKg(t)} kg with standard plates. Closest below: ${formatKg(load.loadedKg)} kg.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** Your note for an exercise, plus the "held for time" switch. */
@Composable
fun NotesDialog(name: String, note: ExerciseNote, onDismiss: () -> Unit, onSave: (ExerciseNote) -> Unit) {
    var text by remember { mutableStateOf(note.text) }
    var timed by remember { mutableStateOf(note.timed) }
    var perSide by remember { mutableStateOf(note.perSide ?: com.doolan.train.training.Analytics.isPerSide(name)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notes: $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(300) },
                    label = { Text("e.g. seat on notch 4, narrow grip") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = timed, onCheckedChange = { timed = it })
                    Text("Held for time (log seconds, like a plank)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = perSide, onCheckedChange = { perSide = it })
                    Text("One side at a time (log reps for each side)")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(ExerciseNote(text.trim(), timed, perSide)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Pick any exercise from the library to add to today's workout. */
@Composable
fun AddExerciseDialog(repo: ExerciseRepo, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val shown = remember(q) {
        if (q.length < 2) {
            emptyList()
        } else {
            repo.all.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.primaryMuscles.any { m -> m.contains(q, ignoreCase = true) } ||
                    (it.equipment ?: "").contains(q, ignoreCase = true)
            }.take(60)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add an exercise") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search, e.g. plank, calf, cable") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (q.length < 2) {
                    Text("Type at least 2 letters.", style = MaterialTheme.typography.bodySmall)
                } else if (shown.isEmpty()) {
                    Text("No matches.")
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown) { ex ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(ex.id) }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(ex.name)
                            Text(
                                listOfNotNull(ex.primaryMuscles.firstOrNull(), ex.equipment).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
