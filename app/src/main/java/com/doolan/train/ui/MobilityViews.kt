package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doolan.train.training.ExerciseImages
import com.doolan.train.training.Routine

/** The stretches in a routine, numbered, each with how long, how to do it and a video link. */
@Composable
fun RoutineSteps(routine: Routine) {
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(routine.why, style = MaterialTheme.typography.bodySmall)
        routine.items.forEachIndexed { i, s ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${s.name}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { uriHandler.openUri(ExerciseImages.videoSearchUrl(s.name + " stretch")) }) {
                        Text("Video")
                    }
                }
                Text(s.dose, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                Text(s.how, style = MaterialTheme.typography.bodySmall)
                s.easier?.let {
                    Text("Easier: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                s.harder?.let {
                    Text("Harder: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** A card that opens to show a stretching routine. */
@Composable
fun RoutineCard(routine: Routine, startOpen: Boolean = false) {
    var open by rememberSaveable(routine.title) { mutableStateOf(startOpen) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(routine.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "About ${routine.minutes} minutes · ${routine.items.size} stretches",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(onClick = { open = !open }) { Text(if (open) "Hide" else "Show") }
            }
            if (open) RoutineSteps(routine)
        }
    }
}

/** A routine in a pop-up, e.g. from a rest day on the Week tab. */
@Composable
fun RoutineDialog(routine: Routine, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${routine.title} · ${routine.minutes} min") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { RoutineSteps(routine) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
