package com.doolan.train.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doolan.train.health.HealthConnect
import com.doolan.train.health.WatchDay
import com.doolan.train.health.WatchImport
import kotlinx.coroutines.launch

/** Garmin (and any other Health Connect app): recovery check, steps, and run/weight import. */
@Composable
fun GarminCard(compact: Boolean = false, onSynced: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("garmin_prefs", Context.MODE_PRIVATE) }
    val status = remember { HealthConnect.status(context) }
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf<Set<String>?>(null) }
    var day by remember { mutableStateOf<WatchDay?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    val launcher = rememberLauncherForActivityResult(HealthConnect.permissionContract()) { result ->
        granted = result
        refresh++
    }

    suspend fun syncNow() {
        busy = true
        runCatching { HealthConnect.sync(context) }
            .onSuccess { r ->
                val parts = listOfNotNull(
                    r.runs.takeIf { it > 0 }?.let { "$it ${if (it == 1) "run" else "runs"}" },
                    r.weights.takeIf { it > 0 }?.let { "$it weigh-${if (it == 1) "in" else "ins"}" },
                    r.bodyFat.takeIf { it > 0 }?.let { "$it body fat ${if (it == 1) "reading" else "readings"}" },
                )
                message = if (parts.isEmpty()) "Up to date." else "Added " + parts.joinToString(", ") + "."
                prefs.edit().putLong("last_sync", System.currentTimeMillis()).apply()
                if (parts.isNotEmpty()) onSynced()
            }
            .onFailure { message = "Couldn't read from Health Connect. Open Health Connect and check Forge is allowed." }
        runCatching { day = HealthConnect.today(context) }
        busy = false
    }

    LaunchedEffect(refresh) {
        if (status != HealthConnect.Status.READY) return@LaunchedEffect
        val g = runCatching { HealthConnect.granted(context) }.getOrDefault(emptySet())
        granted = g
        if (g.isNotEmpty()) syncNow()
    }

    if (compact) {
        // On the Week screen: just today's recovery, once connected. Setup lives in Settings.
        val d = day ?: return
        val r = WatchImport.readiness(d)
        val bits = listOfNotNull(
            d.sleepMin?.let { "Sleep ${it / 60}h ${it % 60}m" },
            d.restingHr?.let { "Resting HR $it" },
            d.stepsToday?.let { "${"%,d".format(it)} steps" },
        )
        if (r == null && bits.isEmpty()) return
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                r?.let {
                    Text((if (it.good) "✅ " else "⚠️ ") + it.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                if (bits.isNotEmpty()) Text("Garmin · " + bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val g = granted
            val hasData = day?.let { it.sleepMin != null || it.restingHr != null || it.stepsToday != null } == true
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Garmin watch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    when {
                        g.isNullOrEmpty() -> "Not connected"
                        hasData -> "Connected ✓"
                        else -> "Waiting for data"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (hasData) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                status != HealthConnect.Status.READY -> {
                    Text(
                        if (status == HealthConnect.Status.NEEDS_UPDATE) {
                            "Health Connect needs updating before Forge can read your Garmin data."
                        } else {
                            "Forge reads your Garmin data through Google's free Health Connect app. Install it first."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = {
                        runCatching { context.startActivity(HealthConnect.playStore(HealthConnect.healthConnectPackage())) }
                    }) { Text(if (status == HealthConnect.Status.NEEDS_UPDATE) "Update Health Connect" else "Get Health Connect") }
                }
                g == null -> Text("Checking…", style = MaterialTheme.typography.bodySmall)
                g.isEmpty() -> {
                    Text(
                        "Bring your Garmin runs, sleep, heart rate, steps and weight into Forge. Free, no Garmin login needed.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    SetupSteps()
                    Button(onClick = { launcher.launch(HealthConnect.PERMISSIONS) }) { Text("Connect") }
                }
                else -> {
                    val d = day
                    if (d == null) {
                        Text(if (busy) "Reading your watch data…" else "No data yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        WatchImport.readiness(d)?.let { r ->
                            Text(
                                (if (r.good) "✅ " else "⚠️ ") + r.text,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val bits = listOfNotNull(
                            d.sleepMin?.let { "Sleep ${it / 60}h ${it % 60}m" },
                            d.restingHr?.let { "Resting HR $it" },
                            d.stepsToday?.let { "Steps today ${"%,d".format(it)}" },
                            d.stepsAvg7?.let { "7-day avg ${"%,d".format(it)}" },
                        )
                        if (bits.isEmpty()) {
                            Text(
                                "Forge can read Health Connect, but nothing from your Garmin has arrived yet. " +
                                    "Garmin Connect needs to be sharing with Health Connect too:",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            SetupSteps()
                        } else {
                            Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    val missing = g.size < HealthConnect.PERMISSIONS.size
                    if (missing) {
                        Text("Some data types are switched off. Tap Allow more to share them.", style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = { scope.launch { syncNow() } }) {
                            Text(if (busy) "Syncing…" else "Sync now")
                        }
                        if (missing) {
                            TextButton(onClick = { launcher.launch(HealthConnect.PERMISSIONS) }) { Text("Allow more") }
                        }
                        TextButton(onClick = { showHelp = !showHelp }) { Text(if (showHelp) "Hide help" else "Help") }
                    }
                    if (showHelp) SetupSteps()
                }
            }
        }
    }
}

@Composable
private fun SetupSteps() {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("One-time setup:", style = MaterialTheme.typography.labelLarge)
        listOf(
            "1. Update the Garmin Connect app.",
            "2. In Garmin Connect: More (☰) > Settings > Health Connect (or Connected Apps > Health Connect). Turn it on and allow everything.",
            "3. Here in Forge, tap Connect and allow the data types.",
            "4. Runs from your watch then appear in your run log and tick off your plan. Forge syncs each time you open it.",
        ).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
