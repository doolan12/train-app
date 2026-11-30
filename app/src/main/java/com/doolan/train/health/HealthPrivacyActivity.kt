package com.doolan.train.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.doolan.train.ui.theme.ForgeTheme

/** Shown by Health Connect when you ask why Forge wants access. Required by Android. */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ForgeTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .safeDrawingPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("How Forge uses your health data", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Forge only reads from Health Connect. It never writes to it, and nothing is sent to any server.",
                        )
                        Text("What it reads and why:", style = MaterialTheme.typography.titleMedium)
                        Text("• Runs (distance, time, climb, heart rate): added to your run log and running plan.")
                        Text("• Sleep, resting heart rate and heart rate: a daily \"recovered or take it easier\" check.")
                        Text("• Steps: shown on the Week screen.")
                        Text("• Weight and body fat: added to your bodyweight and measurement charts.")
                        Text(
                            "Everything stays on this phone in Forge's own storage. You can turn any of it off at any time in " +
                                "Settings > Health Connect > App permissions > Forge.",
                        )
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}
