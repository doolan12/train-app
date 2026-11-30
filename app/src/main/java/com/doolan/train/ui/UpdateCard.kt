package com.doolan.train.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doolan.train.BuildConfig
import com.doolan.train.update.AppUpdate
import com.doolan.train.update.Release
import kotlinx.coroutines.launch

private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L

private fun updatePrefs(context: Context) = context.getSharedPreferences("update_prefs", Context.MODE_PRIVATE)

private fun savedRelease(context: Context): Release? {
    val p = updatePrefs(context)
    val build = p.getInt("latest_build", 0)
    val url = p.getString("latest_url", null) ?: return null
    return Release(build, url, p.getString("latest_notes", null)).takeIf { build > 0 }
}

private fun saveRelease(context: Context, r: Release) {
    updatePrefs(context).edit()
        .putLong("last_check", System.currentTimeMillis())
        .putInt("latest_build", r.build)
        .putString("latest_url", r.apkUrl)
        .putString("latest_notes", r.notes)
        .apply()
}

/** Shown at the top of the Week tab only when a newer build is out. Checks GitHub at most twice a day. */
@Composable
fun UpdateBanner() {
    val context = LocalContext.current
    var latest by remember { mutableStateOf(savedRelease(context)) }
    LaunchedEffect(Unit) {
        val last = updatePrefs(context).getLong("last_check", 0)
        if (System.currentTimeMillis() - last > CHECK_EVERY_MS) {
            runCatching { AppUpdate.latest() }.onSuccess {
                saveRelease(context, it)
                latest = it
            }
        }
    }
    val r = latest ?: return
    if (r.build > BuildConfig.BUILD_NUMBER) UpdateCardBody(r, highlight = true)
}

/** Lives next to Backup: shows your build and checks for a newer one on request. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var latest by remember { mutableStateOf(savedRelease(context)) }
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val newer = latest?.takeIf { it.build > BuildConfig.BUILD_NUMBER }
    if (newer != null) {
        UpdateCardBody(newer, highlight = false)
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("App updates", style = MaterialTheme.typography.titleMedium)
            Text(
                "You're on build ${BuildConfig.BUILD_NUMBER} (version ${BuildConfig.VERSION_NAME}).",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(enabled = !checking, onClick = {
                checking = true
                message = null
                scope.launch {
                    runCatching { AppUpdate.latest() }
                        .onSuccess {
                            saveRelease(context, it)
                            latest = it
                            if (it.build <= BuildConfig.BUILD_NUMBER) message = "You have the latest version."
                        }
                        .onFailure { message = it.message }
                    checking = false
                }
            }) { Text(if (checking) "Checking…" else "Check for updates") }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun UpdateCardBody(release: Release, highlight: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var downloading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsPermission by remember { mutableStateOf(false) }
    Card(
        colors = if (highlight) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Update available", style = MaterialTheme.typography.titleMedium)
            Text(
                "Build ${release.build} is ready (you're on ${BuildConfig.BUILD_NUMBER}). " +
                    "Your workouts, food and settings are kept.",
                style = MaterialTheme.typography.bodySmall,
            )
            release.notes?.let {
                Text("What's new: $it", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
            when {
                downloading -> {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Downloading… ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
                needsPermission && !AppUpdate.canInstall(context) -> {
                    Text(
                        "Android needs your OK to let Forge install its own updates (once only). Tap Allow updates, " +
                            "switch on \"Allow from this source\", then come back and tap Update now.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(onClick = { AppUpdate.openInstallPermission(context) }) { Text("Allow updates") }
                    OutlinedButton(onClick = { needsPermission = false }) { Text("Update now") }
                }
                else -> Button(onClick = {
                    if (!AppUpdate.canInstall(context)) {
                        needsPermission = true
                    } else {
                        downloading = true
                        error = null
                        scope.launch {
                            runCatching { AppUpdate.download(context, release) { progress = it } }
                                .onSuccess { AppUpdate.install(context, it) }
                                .onFailure { error = it.message }
                            downloading = false
                        }
                    }
                }) { Text("Update now") }
            }
            error?.let { WarningText(it) }
        }
    }
}
