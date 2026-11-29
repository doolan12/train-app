@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.doolan.train.training.ExerciseRepo
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

private fun prettyDate(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DATE_FORMAT) }.getOrDefault(iso)

@Composable
fun HistoryScreen(store: TrainingStore, repo: ExerciseRepo?) {
    var sessions by remember { mutableStateOf(store.loadSessions()) }
    var toDelete by remember { mutableStateOf<Int?>(null) }

    Scaffold(topBar = { TopAppBar(title = { Text("History") }) }) { padding ->
        if (sessions.isEmpty()) {
            Text(
                "No workouts logged yet. Finish a workout on the Train tab and it will show here.",
                modifier = Modifier
                    .padding(padding)
                    .padding(16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(sessions.asReversed()) { reversedIndex, s ->
                    val realIndex = sessions.lastIndex - reversedIndex
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${prettyDate(s.date)} · ${s.dayName}",
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { toDelete = realIndex }) { Text("Delete") }
                            }
                            Text("Week ${s.week}", style = MaterialTheme.typography.bodySmall)
                            s.exercises.forEach { e ->
                                Text(
                                    repo?.name(e.exerciseId) ?: e.exerciseId.replace('_', ' '),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(describeSets(e), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }

    toDelete?.let { idx ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete this workout?") },
            text = { Text("It will be removed from your history and from weight suggestions.") },
            confirmButton = {
                TextButton(onClick = {
                    val list = sessions.filterIndexed { i, _ -> i != idx }
                    sessions = list
                    store.saveSessions(list)
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}
