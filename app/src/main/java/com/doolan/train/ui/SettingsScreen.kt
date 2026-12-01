package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doolan.train.data.FoodStore

/** Everything that isn't day-to-day training: watch, reminders, food keys, backup and updates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SettingsHeading("Watch") }
            item { GarminCard() }
            item { SettingsHeading("Gym") }
            item { GymProfilesCard() }
            item { SettingsHeading("Food search") }
            item { FoodKeysCard() }
            item { SettingsHeading("Reminders") }
            item { ReminderCard() }
            item { SettingsHeading("Your data") }
            item { BackupCard() }
            item { ImportCard() }
            item { SettingsHeading("App") }
            item { UpdateCard() }
        }
    }
}

@Composable
private fun SettingsHeading(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
    )
}

@Composable
private fun FoodKeysCard() {
    val context = LocalContext.current
    val store = remember { FoodStore(context) }
    var version by remember { mutableIntStateOf(0) }
    var fsDialog by remember { mutableStateOf(false) }
    var usdaDialog by remember { mutableStateOf(false) }
    // Re-read after a dialog saves.
    val hasFs = remember(version) { store.hasFatSecret }
    val hasUsda = remember(version) { store.usdaKey.isNotBlank() }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Food databases", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Australian foods are built in. fatsecret adds a big database of brands and meals. " +
                    "Keys are kept on this phone only and left out of backups.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                if (hasFs) "fatsecret: connected ✓" else "fatsecret: not set up",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = { fsDialog = true }) { Text(if (hasFs) "Change fatsecret keys" else "Add fatsecret keys") }
            if (!hasFs) {
                Text(
                    if (hasUsda) "USDA (backup source): your own key ✓" else "USDA (backup source): shared demo key, about 50 searches a day",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { usdaDialog = true }) { Text(if (hasUsda) "Change USDA key" else "Add USDA key") }
            }
        }
    }

    if (fsDialog) {
        FatSecretKeyDialog(
            key = store.fatSecretKey,
            secret = store.fatSecretSecret,
            onDismiss = { fsDialog = false },
            onSave = { k, s ->
                store.fatSecretKey = k
                store.fatSecretSecret = s
                fsDialog = false
                version++
            },
        )
    }
    if (usdaDialog) {
        UsdaKeyDialog(
            current = store.usdaKey,
            onDismiss = { usdaDialog = false },
            onSave = {
                store.usdaKey = it
                usdaDialog = false
                version++
            },
        )
    }
}
