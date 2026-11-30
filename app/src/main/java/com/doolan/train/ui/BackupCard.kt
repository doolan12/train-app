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
import com.doolan.train.data.TrainingStore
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
    var askClear by remember { mutableStateOf(false) }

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

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val t = TrainingStore(context)
            val tmp = java.io.File(context.cacheDir, "export.zip")
            com.doolan.train.data.CsvExport.exportTo(
                tmp, t.loadSessions(), t.loadRuns(), FoodStore(context).loadEntries(), t.loadWeights(), t.loadMeasurements(),
            ) { it.replace('_', ' ') }
            val out = context.contentResolver.openOutputStream(uri) ?: error("no output")
            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            tmp.delete()
        }.onSuccess {
            message = "Exported. The zip has workouts, runs, food and body spreadsheets (CSV) for Excel or Google Sheets."
        }.onFailure {
            message = "Couldn't export. Try a different folder."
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
                    "Restore it on this phone or a new one. Your food keys and progress photos aren't included.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { saveLauncher.launch("forge-backup-${LocalDate.now()}.json") }) { Text("Save backup") }
                OutlinedButton(onClick = {
                    openLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }) { Text("Restore") }
            }
            OutlinedButton(onClick = { csvLauncher.launch("forge-export-${LocalDate.now()}.zip") }) {
                Text("Export to spreadsheet (CSV)")
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = { askClear = true }) { Text("Clear logged history…") }
        }
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("Clear all logged history?") },
            text = {
                Text(
                    "This deletes every logged workout, run, weigh-in and food diary entry. " +
                        "Your plans, targets and settings stay. It can't be undone, so save a backup first " +
                        "if you might want them back.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askClear = false
                    runCatching {
                        val training = TrainingStore(context)
                        training.saveSessions(emptyList())
                        training.saveRuns(emptyList())
                        training.saveWeights(emptyList())
                        training.saveDraft(null)
                        FoodStore(context).saveEntries(emptyList())
                        training.saveMeasurements(emptyList())
                    }.onSuccess {
                        context.findActivity()?.recreate() // reload every screen without the old history
                    }.onFailure { message = "Couldn't clear the history. Try again." }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Cancel") } },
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
