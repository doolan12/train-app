package com.doolan.train.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.Balance
import com.doolan.train.training.ExerciseRepo
import com.doolan.train.training.Measurement
import com.doolan.train.training.Measurements
import com.doolan.train.training.MuscleGroup
import com.doolan.train.training.MuscleSets
import com.doolan.train.training.Recovery
import com.doolan.train.training.WeekReport
import com.doolan.train.training.formatKg
import com.doolan.train.training.formatKm
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val dayMonth = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun WeekReportCard(r: WeekReport, repo: ExerciseRepo?, title: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "$title · ${r.start.format(dayMonth)}–${r.start.plusDays(6).format(dayMonth)}",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            )
            Text(
                "Workouts: ${r.workouts}" + (if (r.planned > 0) " of ${r.planned}" else "") +
                    " · ${r.sets} sets · ${formatKg((r.volumeKg / 100).roundToInt() / 10.0)} t lifted" +
                    (if (r.minutes > 0) " · ${r.minutes} min" else ""),
                style = MaterialTheme.typography.bodySmall,
            )
            if (r.prs.isNotEmpty()) {
                Text(
                    "New bests: " + r.prs.joinToString(", ") { repo?.name(it) ?: it.replace('_', ' ') },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (r.runs > 0) Text("Runs: ${r.runs} · ${formatKm(r.runKm)} km", style = MaterialTheme.typography.bodySmall)
            if (r.avgKcal != null) {
                Text("Food: about ${r.avgKcal} kcal and ${r.avgProtein} g protein a day (logged days)", style = MaterialTheme.typography.bodySmall)
            }
            r.weightChange?.let {
                val t = when {
                    it < 0 -> "down ${formatKg(-it)} kg"
                    it > 0 -> "up ${formatKg(it)} kg"
                    else -> "no change"
                }
                Text("Bodyweight (7-day average): $t", style = MaterialTheme.typography.bodySmall)
            }
            if (r.workouts == 0 && r.runs == 0) Text("Nothing logged this week yet.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun MuscleSetsCard(list: List<MuscleSets>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Sets per muscle this week", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "Most people grow best on about 10–20 working sets a muscle each week. Priority muscles aim a bit higher.",
                style = MaterialTheme.typography.bodySmall,
            )
            list.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(m.group.label, Modifier.width(130.dp), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = { (m.sets.toFloat() / m.range.last).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f),
                        color = when (m.status) {
                            "On target" -> MaterialTheme.colorScheme.primary
                            "High" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.tertiary
                        },
                    )
                    Text("${m.sets} / ${m.range.first}–${m.range.last}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun BalanceCard(b: Balance?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Strength balance (last 4 weeks)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (b == null) {
                Text("Log a few weeks of workouts to see your balance score.", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("${b.score} / 100", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                b.pullPerPush?.let {
                    Text(
                        "Pulling vs pushing sets: ${formatKg((it * 10).roundToInt() / 10.0)} to 1 (aim for 1 or more)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                b.hamsPerQuads?.let {
                    Text(
                        "Hamstrings & glutes vs quads: ${formatKg((it * 10).roundToInt() / 10.0)} to 1 (aim for 0.75 or more)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                b.tips.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** Asked after a workout: how each muscle trained today had recovered from last time. */
@Composable
fun RecoveryDialog(groups: List<MuscleGroup>, onDone: (Map<MuscleGroup, Recovery>) -> Unit) {
    var answers by remember { mutableStateOf(groups.associateWith { Recovery.GOOD }) }
    AlertDialog(
        onDismissRequest = { onDone(emptyMap()) },
        title = { Text("Quick recovery check") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Before today's session, how had each muscle recovered from the last one? Your sets for next time adjust to match.",
                    style = MaterialTheme.typography.bodySmall,
                )
                groups.forEach { g ->
                    Text(g.label, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Recovery.entries.forEach { r ->
                            FilterChip(
                                selected = answers[g] == r,
                                onClick = { answers = answers + (g to r) },
                                label = { Text(r.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(answers) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onDone(emptyMap()) }) { Text("Skip") } },
    )
}

/** Tape measurements and progress photos. */
@Composable
fun BodySection(measures: List<Measurement>, onSave: (Measurement) -> Unit) {
    val context = LocalContext.current
    val store = remember { TrainingStore(context) }
    var adding by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf(store.photos()) }
    var viewing by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val file = File(store.photoDir(), "${LocalDate.now()}.jpg")
            savePhoto(context, uri, file)
        }.onSuccess {
            photos = store.photos()
            version++
            message = "Photo saved for today. It stays on this phone only."
        }.onFailure { message = "Couldn't save that photo." }
    }

    SectionTitle("Body measurements")
    if (measures.isEmpty()) {
        Text(
            "Measure every 2–4 weeks, first thing in the morning. Waist going down while arms and chest hold or go up is recomposition working.",
            style = MaterialTheme.typography.bodySmall,
        )
    } else {
        Measurements.FIELDS.forEach { (label, pick) ->
            Measurements.change(measures, pick)?.let { (now, diff) ->
                val unit = if (label.contains("%")) "%" else " cm"
                val d = (diff * 10).roundToInt() / 10.0
                Text(
                    "$label: ${formatKg((now * 10).roundToInt() / 10.0)}$unit" +
                        if (d != 0.0) " (${if (d > 0) "+" else "−"}${formatKg(kotlin.math.abs(d))} since you started)" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    OutlinedButton(onClick = { adding = true }) { Text("Log measurements") }

    SectionTitle("Progress photos")
    Text(
        "Same spot, same light, same time of day, every 2–4 weeks. Photos stay on this phone and aren't in backups.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (photos.size >= 2) {
        Text("First vs latest", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(photos.first(), photos.last()).forEach { f ->
                Column(Modifier.weight(1f)) {
                    AsyncImage(
                        model = f, contentDescription = f.nameWithoutExtension, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).clickable { viewing = f },
                    )
                    Text(f.nameWithoutExtension, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (photos.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(photos.reversed(), key = { it.name + version }) { f ->
                Column {
                    AsyncImage(
                        model = f, contentDescription = f.nameWithoutExtension, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(90.dp).aspectRatio(0.75f).clickable { viewing = f },
                    )
                    Text(f.nameWithoutExtension, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    OutlinedButton(onClick = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }) { Text("Add today's photo") }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

    if (adding) {
        MeasureDialog(
            last = measures.lastOrNull(),
            onDismiss = { adding = false },
            onSave = {
                adding = false
                onSave(it)
            },
        )
    }
    viewing?.let { f ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(f.nameWithoutExtension) },
            text = { AsyncImage(model = f, contentDescription = null, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text("Close") } },
            dismissButton = {
                TextButton(onClick = {
                    f.delete()
                    photos = store.photos()
                    viewing = null
                }) { Text("Delete") }
            },
        )
    }
}

/** Copies a picked photo, shrunk to at most 1600 px, so it doesn't fill the phone. */
private fun savePhoto(context: android.content.Context, uri: Uri, file: File) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    val bmp = context.contentResolver.openInputStream(uri)!!.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("not an image")
    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
}

@Composable
private fun MeasureDialog(last: Measurement?, onDismiss: () -> Unit, onSave: (Measurement) -> Unit) {
    val labels = listOf("Waist (cm)", "Chest (cm)", "Arm (cm)", "Thigh (cm)", "Calf (cm)", "Body fat %")
    var values by remember { mutableStateOf(List(labels.size) { "" }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Today's measurements") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Fill in any you measured. Leave the rest blank.", style = MaterialTheme.typography.bodySmall)
                labels.forEachIndexed { i, label ->
                    val hint = last?.let { Measurements.FIELDS[i].second(it) }?.let { "last ${formatKg(it)}" }
                    OutlinedTextField(
                        value = values[i],
                        onValueChange = { v ->
                            values = values.toMutableList().also { it[i] = v.filter { c -> c.isDigit() || c == '.' }.take(5) }
                        },
                        label = { Text(label) },
                        placeholder = { if (hint != null) Text(hint) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = values.map { it.toDoubleOrNull()?.takeIf { d -> d > 0 } }
                onSave(Measurement(LocalDate.now().toString(), v[0], v[1], v[2], v[3], v[4], v[5]))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
