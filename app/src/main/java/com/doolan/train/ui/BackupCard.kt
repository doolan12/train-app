package com.doolan.train.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doolan.train.data.Backup
import com.doolan.train.data.FoodStore
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.LiftGoal
import com.doolan.train.training.ProgramGenerator
import com.doolan.train.training.SampleData
import com.doolan.train.reminders.ReminderStore
import com.doolan.train.reminders.WeeklyReminder
import java.time.LocalDate

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun BackupCard() {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    var askSample by remember { mutableStateOf(false) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val out = context.contentResolver.openOutputStream(uri) ?: error("no output")
            out.use { it.write(Backup.create(context).toByteArray()) }
        }.onSuccess {
            message = "Backup saved. Keep the file somewhere safe, like Google Drive."
        }.onFailure {
            message = "Couldn't save the backup. Try a different folder."
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: error("no input")
            input.use { it.readBytes().decodeToString() }
        }.onSuccess { text ->
            val problem = Backup.check(text)
            if (problem != null) message = problem else pending = text
        }.onFailure {
            message = "Couldn't read that file."
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Backup", fontWeight = FontWeight.Bold)
            Text(
                "Save your plans, workouts, runs, food diary and settings to one file. " +
                    "Restore it on this phone or a new one. Your USDA key isn't included.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { saveLauncher.launch("forge-backup-${LocalDate.now()}.json") }) { Text("Save backup") }
                OutlinedButton(onClick = {
                    openLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }) { Text("Restore") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text("Testing", fontWeight = FontWeight.Bold)
            Text(
                "Fill the app with 8 weeks of made-up workouts, runs, weigh-ins and food, to try out " +
                    "the charts, history and coach.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { askSample = true }) { Text("Fill with sample history") }
        }
    }

    if (askSample) {
        AlertDialog(
            onDismissRequest = { askSample = false },
            title = { Text("Fill with sample history?") },
            text = {
                Text(
                    "This replaces your logged workouts, runs, weigh-ins and food diary with 8 weeks of made-up " +
                        "history. Your plans, targets and settings stay as they are.\n\n" +
                        "To get your real data back later, tap Save backup first, then Restore it when you're done testing.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askSample = false
                    runCatching {
                        val profileStore = ProfileStore(context)
                        val trainingStore = TrainingStore(context)
                        val today = LocalDate.now()
                        val profile = profileStore.loadProfile()
                        val sample = SampleData.generate(
                            today = today,
                            program = trainingStore.loadProgram()
                                ?: ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, today),
                            runPlan = trainingStore.loadRunProgram(),
                            week = trainingStore.loadWeekPlan(),
                            currentKg = profile?.weightKg ?: 85.0,
                            losing = (profile?.goal?.factor ?: 1.0) < 1.0,
                            targets = savedTargets(profileStore, trainingStore, today),
                        )
                        trainingStore.saveSessions(sample.sessions)
                        trainingStore.saveRuns(sample.runs)
                        trainingStore.saveWeights(sample.weights)
                        trainingStore.saveDraft(null)
                        FoodStore(context).saveEntries(sample.food)
                    }.onSuccess {
                        context.findActivity()?.recreate() // reload every screen with the new history
                    }.onFailure { message = "Couldn't make the sample history: ${it.message}" }
                }) { Text("Fill") }
            },
            dismissButton = { TextButton(onClick = { askSample = false }) { Text("Cancel") } },
        )
    }

    pending?.let { text ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = {
                Text(
                    "This replaces everything in the app on this phone with the backup from ${Backup.describe(text)}. " +
                        "It can't be undone.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    runCatching { Backup.restore(context, text) }
                        .onSuccess {
                            val reminders = ReminderStore(context)
                            WeeklyReminder.apply(context, reminders.enabled, reminders.hour)
                            context.findActivity()?.recreate() // reload every screen with the restored data
                        }
                        .onFailure { message = "Restore failed partway. Try the file again." }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}
