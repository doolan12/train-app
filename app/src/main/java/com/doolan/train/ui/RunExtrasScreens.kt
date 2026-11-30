@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.doolan.train.route.LatLng
import com.doolan.train.track.Segment
import com.doolan.train.track.Segments
import com.doolan.train.track.Track
import com.doolan.train.track.TrackMath
import com.doolan.train.training.RunLog
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKm
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

private val ORANGE = Color(0xFFE8590C)

private fun dateOf(trackId: String): String =
    runCatching { LocalDate.parse(trackId.take(10)).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")) }.getOrDefault(trackId)

/** Your segments, each with your best and latest time and every effort. */
@Composable
fun SegmentsScreen(segments: List<Segment>, tracks: List<Track>, onDelete: (Segment) -> Unit, onBack: () -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("My segments") }, navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (segments.isEmpty()) {
                item {
                    Text(
                        "No segments yet. Open a recorded run (View map and splits), tap Make a segment and pick the " +
                            "stretch you want to time, like the canal path or a hill. Every run that covers it is timed " +
                            "automatically, so you can see if you're getting faster.",
                    )
                }
            }
            items(segments) { seg ->
                val efforts = remember(seg, tracks) { Segments.efforts(seg, tracks) }
                val best = efforts.minByOrNull { it.seconds }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(seg.name, fontWeight = FontWeight.Bold)
                                Text(
                                    "${formatKm(seg.distanceKm)} km · run ${efforts.size} " + if (efforts.size == 1) "time" else "times",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = { open = if (open == seg.id) null else seg.id }) {
                                Text(if (open == seg.id) "Hide" else "Times")
                            }
                        }
                        best?.let {
                            Text(
                                "Best ${formatDuration(it.seconds)} (${paceText((it.seconds / seg.distanceKm).roundToInt())}) on ${dateOf(it.trackId)}",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        efforts.lastOrNull()?.takeIf { it != best }?.let {
                            val diff = it.seconds - (best?.seconds ?: it.seconds)
                            Text("Latest ${formatDuration(it.seconds)}, ${diff}s off your best", style = MaterialTheme.typography.bodySmall)
                        }
                        if (open == seg.id) {
                            RunMap(listOf(MapLine(seg.path, ORANGE.toArgb())), Modifier.fillMaxWidth().height(200.dp), startMarker = seg.start)
                            efforts.reversed().forEach { e ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text(dateOf(e.trackId), Modifier.weight(1f))
                                    Text(
                                        formatDuration(e.seconds) + if (e == best) "  🏅" else "",
                                        fontWeight = if (e == best) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                            TextButton(onClick = { onDelete(seg) }) { Text("Delete segment") }
                        }
                    }
                }
            }
        }
    }
}

/** Every recorded run on one map: the more you've run a street, the stronger its line. */
@Composable
fun HeatmapScreen(tracks: List<Track>, runs: List<RunLog>, onBack: () -> Unit) {
    val covered = remember(tracks) { Segments.covered(tracks) }
    val colour = ORANGE.copy(alpha = 0.35f).toArgb()
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Map of all my runs") }, navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } })
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tracks.isEmpty()) {
                Text("Record a few runs and they'll build up here, showing which streets you run most.")
                return@Column
            }
            Text(
                "${tracks.size} recorded runs · ${formatKm(runs.filter { it.trackId != null }.sumOf { it.distanceKm })} km in total · " +
                    "about ${formatKm(Segments.uniqueKm(covered))} km of different ground",
                fontWeight = FontWeight.SemiBold,
            )
            RunMap(
                tracks.map { t -> MapLine(t.points.map { LatLng(it.lat, it.lng) }, colour, 10f) },
                Modifier.fillMaxWidth().height(480.dp),
            )
            Text(
                "Brighter lines are streets you run more often. Want somewhere new? Tick New streets when you plan a loop.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Segment times found on one run. */
@Composable
fun SegmentTimes(track: Track, segments: List<Segment>, allTracks: List<Track>) {
    val found = remember(track, segments) { segments.mapNotNull { s -> Segments.effort(s, track)?.let { s to it } } }
    if (found.isEmpty()) return
    Text("Segments", style = MaterialTheme.typography.titleMedium)
    found.forEach { (seg, effort) ->
        val all = Segments.efforts(seg, allTracks)
        val isBest = all.minOfOrNull { it.seconds } == effort.seconds
        Row(Modifier.fillMaxWidth()) {
            Text(seg.name, Modifier.weight(1f))
            Text(
                formatDuration(effort.seconds) + if (isBest && all.size > 1) "  🏅 best" else "",
                fontWeight = if (isBest) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

/** Pick part of a run to time on future runs. */
@Composable
fun MakeSegmentDialog(track: Track, onSave: (Segment) -> Unit, onDismiss: () -> Unit) {
    val totalKm = TrackMath.distanceKm(track.points).toFloat().coerceAtLeast(0.2f)
    var range by remember { mutableStateOf(0f..totalKm) }
    var name by remember { mutableStateOf("") }
    val seg = Segments.fromTrack(
        LocalDateTime.now().toString(), name.trim(), track.points, range.start.toDouble(), range.endInclusive.toDouble(),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Make a segment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Slide the ends to the stretch you want to time.", style = MaterialTheme.typography.bodySmall)
                RangeSlider(value = range, onValueChange = { range = it }, valueRange = 0f..totalKm)
                Text(
                    "From ${formatKm(range.start.toDouble())} km to ${formatKm(range.endInclusive.toDouble())} km · " +
                        "${formatKm(seg?.distanceKm ?: 0.0)} km long",
                )
                RunMap(
                    listOfNotNull(
                        MapLine(track.points.map { LatLng(it.lat, it.lng) }, Color(0x55888888).toArgb(), 8f),
                        seg?.let { MapLine(it.path, ORANGE.toArgb(), 14f) },
                    ),
                    Modifier.fillMaxWidth().height(200.dp),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Name, e.g. Canal path") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = seg != null && name.isNotBlank() && seg.distanceKm >= 0.2,
                onClick = { seg?.let(onSave) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Draws a share picture of a run (route shape, distance, time, pace) and opens Android's share sheet,
 * so you can post it to Instagram, WhatsApp and so on.
 */
fun shareRun(context: Context, log: RunLog, track: Track?) {
    val width = 1080
    val bmp = Bitmap.createBitmap(width, 1350, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(0xFF15131F.toInt())
    val pts = track?.points.orEmpty()
    if (pts.size >= 2) {
        // Fit the route into the top square, keeping its shape.
        val k = cos(Math.toRadians(pts.map { it.lat }.average()))
        val xs = pts.map { it.lng * k }
        val ys = pts.map { it.lat }
        val minX = xs.min()
        val minY = ys.min()
        val spanX = xs.max() - minX
        val spanY = ys.max() - minY
        val span = max(spanX, spanY).coerceAtLeast(1e-6)
        val pad = 120f
        val box = width - 2 * pad
        val offX = pad + ((span - spanX) / span * box / 2).toFloat()
        val offY = pad + ((span - spanY) / span * box / 2).toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF7A2E.toInt()
            strokeWidth = 14f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = android.graphics.Path()
        pts.forEachIndexed { i, p ->
            val x = offX + ((p.lng * k - minX) / span * box).toFloat()
            val y = offY + box - ((p.lat - minY) / span * box).toFloat()
            if (i == 0 || p.gap) path.moveTo(x, y) else path.lineTo(x, y)
        }
        c.drawPath(path, paint)
    }
    val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 84f
        typeface = Typeface.DEFAULT_BOLD
    }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC8C5D0.toInt()
        textSize = 40f
    }
    val pace = if (log.distanceKm > 0) paceText((log.durationSec / log.distanceKm).roundToInt()).removeSuffix(" /km") else "–"
    listOf("${formatKm(log.distanceKm)} km" to "Distance", formatDuration(log.durationSec) to "Time", pace to "Pace /km")
        .forEachIndexed { i, (value, label) ->
            val x = 60f + i * 340f
            c.drawText(value, x, 1130f, big)
            c.drawText(label, x, 1190f, small)
        }
    c.drawText("${log.type.label} · ${dateOf(log.trackId ?: log.date)} · Forge", 60f, 1290f, small)

    val dir = File(context.cacheDir, "shares").apply { mkdirs() }
    val file = File(dir, "forge-run.png")
    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share your run"))
}
