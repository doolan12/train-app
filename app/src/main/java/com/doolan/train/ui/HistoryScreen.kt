@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doolan.train.data.TrainingStore
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.doolan.train.data.FoodStore
import com.doolan.train.data.ProfileStore
import com.doolan.train.training.BodyWeight
import com.doolan.train.training.ExerciseRepo
import com.doolan.train.training.RunLog
import com.doolan.train.training.Session
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKm
import com.doolan.train.training.watchText
import com.doolan.train.training.formatPace
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

private fun prettyDate(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DATE_FORMAT) }.getOrDefault(iso)

private sealed interface Entry {
    val date: String
}

private data class LiftEntry(val index: Int, val session: Session) : Entry {
    override val date: String get() = session.date
}

private data class RunEntry(val index: Int, val run: RunLog) : Entry {
    override val date: String get() = run.date
}

@Composable
fun HistoryScreen(store: TrainingStore, repo: ExerciseRepo?) {
    var sessions by remember { mutableStateOf(store.loadSessions()) }
    var runs by remember { mutableStateOf(store.loadRuns()) }
    var toDelete by remember { mutableStateOf<Entry?>(null) }

    val entries: List<Entry> =
        (sessions.mapIndexed { i, s -> LiftEntry(i, s) } + runs.mapIndexed { i, r -> RunEntry(i, r) })
            .sortedByDescending { it.date }

    var showProgress by rememberSaveable { mutableStateOf(false) }
    var weights by remember { mutableStateOf(store.loadWeights()) }
    var measures by remember { mutableStateOf(store.loadMeasurements()) }
    val context = LocalContext.current

    Scaffold(topBar = { TopAppBar(title = { Text("History") }) }) { padding ->
        Column(Modifier.padding(padding)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                ChipRow(listOf("Log", "Progress"), if (showProgress) 1 else 0) { showProgress = it == 1 }
            }
            if (showProgress) {
                val food = remember { FoodStore(context).loadEntries() }
                val targets = remember { savedTargets(ProfileStore(context), store, LocalDate.now()) }
                ProgressContent(
                    sessions, runs, food, targets, repo, weights,
                    program = remember { store.loadProgram() },
                    measures = measures,
                    onMeasure = { m ->
                        val list = com.doolan.train.training.Measurements.upsert(measures, m)
                        measures = list
                        store.saveMeasurements(list)
                    },
                ) { kg ->
                    val today = LocalDate.now()
                    val list = BodyWeight.upsert(weights, today, kg)
                    weights = list
                    store.saveWeights(list)
                    // Keep the macro calculator on the 7-day average, not one day's reading.
                    val profileStore = ProfileStore(context)
                    val avg = BodyWeight.average7(list, today)
                    val profile = profileStore.loadProfile()
                    if (profile != null && avg != null) {
                        profileStore.saveProfile(profile.copy(weightKg = BodyWeight.oneDecimal(avg)))
                    }
                }
            } else if (entries.isEmpty()) {
                Text(
                    "Nothing logged yet. Finish a workout on the Lift tab or log a run on the Run tab and it will show here.",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(entries) { e ->
                        when (e) {
                            is LiftEntry -> LiftCard(e.session, repo) { toDelete = e }
                            is RunEntry -> RunHistoryCard(e.run) { toDelete = e }
                        }
                    }
                }
            }
        }
    }

    toDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(if (entry is RunEntry) "Delete this run?" else "Delete this workout?") },
            text = {
                Text(
                    if (entry is RunEntry) {
                        "It will be removed from your history and your running plan."
                    } else {
                        "It will be removed from your history and from weight suggestions."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    when (entry) {
                        is LiftEntry -> {
                            val list = sessions.filterIndexed { i, _ -> i != entry.index }
                            sessions = list
                            store.saveSessions(list)
                        }
                        is RunEntry -> {
                            val list = runs.filterIndexed { i, _ -> i != entry.index }
                            runs = list
                            store.saveRuns(list)
                        }
                    }
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EntryHeader(title: String, subtitle: String, @androidx.annotation.DrawableRes icon: Int, color: androidx.compose.ui.graphics.Color, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBadge(icon, color)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onDelete) { Text("Delete") }
    }
}

@Composable
private fun LiftCard(s: Session, repo: ExerciseRepo?, onDelete: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            EntryHeader(
                s.dayName,
                "${prettyDate(s.date)} · week ${s.week}" + (s.minutes?.let { " · $it min" } ?: "") +
                    " · ${s.exercises.sumOf { it.sets.size }} sets",
                ForgeIcons.LIFT, MaterialTheme.colorScheme.primary, onDelete,
            )
            s.exercises.forEach { e ->
                Text(repo?.name(e.exerciseId) ?: e.exerciseId.replace('_', ' '), fontWeight = FontWeight.SemiBold)
                Text(describeSets(e), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun RunHistoryCard(r: RunLog, onDelete: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            EntryHeader(r.type.label, "${prettyDate(r.date)} · week ${r.week}", ForgeIcons.RUN, MaterialTheme.colorScheme.tertiary, onDelete)
            Text(
                "${formatKm(r.distanceKm)} km in ${formatDuration(r.durationSec)} · ${formatPace(r.distanceKm, r.durationSec)}" +
                    r.watchText(),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
