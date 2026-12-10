@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.material3.Switch
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.doolan.train.route.LatLng
import com.doolan.train.track.BestEffort
import com.doolan.train.track.RecStatus
import com.doolan.train.track.Recording
import com.doolan.train.track.RunRecorder
import com.doolan.train.track.Track
import com.doolan.train.track.TrackMath
import com.doolan.train.track.TrackPoint
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunType
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKm
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clipToBounds
import org.osmdroid.config.Configuration
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** One line on a [RunMap]. */
data class MapLine(val points: List<LatLng>, val colour: Int, val width: Float = 12f)

/** "5:12 /km" from seconds per km. */
fun paceText(secPerKm: Int?): String =
    if (secPerKm == null || secPerKm <= 0 || secPerKm > 3600) "–:–" else "%d:%02d /km".format(secPerKm / 60, secPerKm % 60)

/**
 * An OpenStreetMap map showing lines. With [followLast] it keeps the newest point of the first line centred;
 * otherwise it zooms once to fit everything.
 */
@Composable
fun RunMap(
    lines: List<MapLine>,
    modifier: Modifier,
    startMarker: LatLng? = null,
    followLast: Boolean = false,
    here: LatLng? = null,
) {
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var fitted by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { mapView?.onDetach() } }
    val hereColour = MaterialTheme.colorScheme.primary.toArgb()
    AndroidView(
        // The map draws outside its box unless clipped.
        modifier = modifier.clipToBounds(),
        factory = { ctx ->
            Configuration.getInstance().apply {
                userAgentValue = ctx.packageName
                osmdroidBasePath = File(ctx.cacheDir, "osmdroid")
                osmdroidTileCache = File(ctx.cacheDir, "osmdroid/tiles")
                // Keep maps you've looked at for 30 days (up to 300 MB), so they still show with no signal.
                tileFileSystemCacheMaxBytes = 300L * 1024 * 1024
                tileFileSystemCacheTrimBytes = 250L * 1024 * 1024
                expirationOverrideDuration = 30L * 24 * 60 * 60 * 1000
            }
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                setOnTouchListener { v, _ ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    false
                }
                controller.setZoom(16.0)
                mapView = this
            }
        },
        update = { map ->
            map.overlays.clear()
            lines.filter { it.points.size >= 2 }.forEach { line ->
                map.overlays.add(
                    Polyline(map).apply {
                        setPoints(line.points.map { GeoPoint(it.lat, it.lng) })
                        outlinePaint.color = line.colour
                        outlinePaint.strokeWidth = line.width
                    },
                )
            }
            startMarker?.let {
                map.overlays.add(
                    Marker(map).apply {
                        position = GeoPoint(it.lat, it.lng)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        title = "Start"
                    },
                )
            }
            here?.let { h ->
                // A dot where you are now.
                map.overlays.add(
                    org.osmdroid.views.overlay.Polygon(map).apply {
                        points = org.osmdroid.views.overlay.Polygon.pointsAsCircle(GeoPoint(h.lat, h.lng), 8.0)
                        fillPaint.color = hereColour
                        outlinePaint.color = android.graphics.Color.WHITE
                        outlinePaint.strokeWidth = 4f
                    },
                )
            }
            val all = lines.flatMap { it.points }
            if (followLast) {
                (here ?: lines.firstOrNull()?.points?.lastOrNull() ?: all.firstOrNull())
                    ?.let { map.controller.setCenter(GeoPoint(it.lat, it.lng)) }
            } else if (!fitted && all.size >= 2) {
                val box = BoundingBox.fromGeoPoints(all.map { GeoPoint(it.lat, it.lng) })
                map.post { map.zoomToBoundingBox(box, false, 60) }
                fitted = true
            }
            map.invalidate()
        },
    )
}

private val SLOWER = Color(0xFF2E9E44)
private val AVERAGE = Color(0xFFF2B705)
private val FASTER = Color(0xFFD62828)

/** Splits a track into short coloured lines by pace: green slower than your average, yellow about average, red faster. */
fun paceLines(points: List<TrackPoint>): List<MapLine> {
    if (points.size < 2) return emptyList()
    val paces = TrackMath.paces(points)
    val known = paces.filterNotNull()
    if (known.isEmpty()) return listOf(MapLine(points.map { LatLng(it.lat, it.lng) }, AVERAGE.toArgb()))
    val avg = known.average()
    fun colourFor(p: Int?): Int {
        if (p == null) return AVERAGE.toArgb()
        val r = (avg - p) / (avg * 0.08) // +1 = 8% faster than average
        return when {
            r < -1 -> SLOWER
            r > 1 -> FASTER
            else -> AVERAGE
        }.toArgb()
    }
    val out = mutableListOf<MapLine>()
    var current = mutableListOf(LatLng(points[0].lat, points[0].lng))
    var colour = colourFor(paces.getOrNull(1))
    for (i in 1 until points.size) {
        val c = colourFor(paces[i])
        val p = LatLng(points[i].lat, points[i].lng)
        if (points[i].gap) {
            out += MapLine(current, colour)
            current = mutableListOf(p)
            colour = c
            continue
        }
        current += p
        if (c != colour) {
            out += MapLine(current, colour)
            current = mutableListOf(p)
            colour = c
        }
    }
    out += MapLine(current, colour)
    return out
}

private fun hasLocation(context: android.content.Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** The live screen while running: big numbers, a map, pause and finish. */
@Composable
fun RecordRunScreen(
    title: String,
    plannedKm: Double?,
    week: Int?,
    runIndex: Int?,
    type: RunType?,
    follow: List<LatLng>,
    pace: Pair<Int, Int>? = null,
    onFinished: (Recording) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val state by RunRecorder.state.collectAsState()
    var seconds by remember { mutableIntStateOf(RunRecorder.seconds()) }
    var confirmFinish by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            seconds = RunRecorder.seconds()
            delay(500)
        }
    }

    fun begin() = RunRecorder.start(context, title, plannedKm, week, runIndex, type, follow, pace)
    var voiceOn by remember { mutableStateOf(com.doolan.train.track.Speaker.enabled(context)) }

    // Opens Google Maps walking directions along the route, starting from where you are.
    fun openMaps() {
        val line = RunRecorder.state.value.rec.follow.ifEmpty { follow }
        if (line.size < 2) return
        val url = com.doolan.train.route.RouteApi.googleMapsUrl(line, fromHere = true)
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            .onFailure { error = "Couldn't open Google Maps. Check it's installed." }
    }
    var mapsAfterStart by remember { mutableStateOf(false) }

    // Warm the GPS up as soon as the screen opens, so it's ready when you press Start.
    var warmFix by remember { mutableStateOf<LatLng?>(null) }
    var warmAccuracy by remember { mutableStateOf<Float?>(null) }
    var permissionTick by remember { mutableIntStateOf(0) }
    DisposableEffect(state.status == RecStatus.IDLE, permissionTick) {
        val client = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(context)
        val callback = object : com.google.android.gms.location.LocationCallback() {
            override fun onLocationResult(result: com.google.android.gms.location.LocationResult) {
                result.lastLocation?.let {
                    warmFix = LatLng(it.latitude, it.longitude)
                    warmAccuracy = if (it.hasAccuracy()) it.accuracy else null
                }
            }
        }
        if (state.status == RecStatus.IDLE && hasLocation(context)) {
            runCatching {
                @Suppress("MissingPermission")
                client.requestLocationUpdates(
                    com.google.android.gms.location.LocationRequest.Builder(
                        com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, 1000,
                    ).build(),
                    callback,
                    android.os.Looper.getMainLooper(),
                )
            }
        }
        onDispose { client.removeLocationUpdates(callback) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            permissionTick++
            begin()
            if (mapsAfterStart) openMaps()
        } else {
            error = "Recording needs precise location. Allow it when Android asks (\"While using the app\" is fine)."
        }
    }

    val shownTitle = state.rec.title.ifBlank { title }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(shownTitle.ifBlank { "Record a run" }) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val km = state.distanceKm
            val avg = if (km > 0.05) (seconds / km).roundToInt() else null
            val current = TrackMath.paces(state.rec.points.takeLast(60)).lastOrNull()
            Row(Modifier.fillMaxWidth()) {
                BigStat("Time", formatDuration(seconds), Modifier.weight(1f))
                BigStat("Distance", "${formatKm(km)} km", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth()) {
                BigStat("Pace now", paceText(current), Modifier.weight(1f))
                BigStat("Average", paceText(avg), Modifier.weight(1f))
            }
            (state.rec.plannedKm ?: plannedKm)?.let { target ->
                Text(
                    if (km >= target) {
                        "Planned ${formatKm(target)} km done! Finish when you're ready."
                    } else {
                        "${formatKm(target - km)} km to go of ${formatKm(target)} km"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (state.offRoute) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text("Off route! Head back to the orange line.", Modifier.padding(12.dp), fontWeight = FontWeight.Bold)
                }
            }
            val accuracy = if (state.status == RecStatus.IDLE) warmAccuracy else state.accuracyM
            val fix = if (state.status == RecStatus.IDLE) warmFix else state.here ?: warmFix
            val gpsText = when {
                state.status == RecStatus.IDLE && !hasLocation(context) -> "Tap Start and allow location to begin."
                fix == null -> "Waiting for GPS… This can take up to a minute, faster outside with a clear view of the sky."
                accuracy != null && accuracy > TrackMath.MAX_ACCURACY_M ->
                    "GPS is weak (±${accuracy.roundToInt()} m). Distance starts counting once it's within ±${TrackMath.MAX_ACCURACY_M.roundToInt()} m. Head outside if you're indoors."
                else -> "GPS ready ✓" + (accuracy?.let { " (±${it.roundToInt()} m)" } ?: "")
            }
            Text(
                gpsText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (gpsText.startsWith("GPS ready")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            )

            when (state.status) {
                RecStatus.IDLE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fun startRun(withMaps: Boolean) {
                        error = null
                        mapsAfterStart = withMaps
                        if (hasLocation(context)) {
                            begin()
                            if (withMaps) openMaps()
                        } else {
                            // First time: ask for location, then start.
                            val perms = mutableListOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                            if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                            permission.launch(perms.toTypedArray())
                        }
                    }
                    Button(
                        onClick = { startRun(withMaps = false) },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                    ) { Text("Start", fontSize = 22.sp) }
                    if (follow.size >= 2) {
                        OutlinedButton(
                            onClick = { startRun(withMaps = true) },
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) { Text("Start + Google Maps directions") }
                        Text(
                            "Forge records your run in the background while Google Maps talks you through each turn. " +
                                "In Google Maps, tap Start. Come back to Forge to pause or finish.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                RecStatus.RECORDING -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { RunRecorder.pause(context) }, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text("Pause")
                    }
                    Button(onClick = { confirmFinish = true }, modifier = Modifier.weight(1f).height(56.dp)) { Text("Finish") }
                }
                RecStatus.PAUSED -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { RunRecorder.resume(context) }, modifier = Modifier.weight(1f).height(56.dp)) {
                        Text("Resume")
                    }
                    Button(
                        onClick = { confirmFinish = true },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) { Text("Finish") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Voice updates", fontWeight = FontWeight.SemiBold)
                    val shownPace = state.rec.paceFast?.let { f -> state.rec.paceSlow?.let { f to it } } ?: pace
                    Text(
                        if (shownPace != null) {
                            "Every km, plus a nudge if you drift off ${paceText(shownPace.first).removeSuffix(" /km")}–${paceText(shownPace.second)}."
                        } else {
                            "Every km: distance, time and pace."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = voiceOn, onCheckedChange = {
                    voiceOn = it
                    com.doolan.train.track.Speaker.setEnabled(context, it)
                })
            }
            if (state.status != RecStatus.IDLE && state.rec.follow.ifEmpty { follow }.size >= 2) {
                OutlinedButton(onClick = { openMaps() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Google Maps directions")
                }
            }
            error?.let { WarningText(it) }

            val runLine = state.rec.points.map { LatLng(it.lat, it.lng) }
            val route = state.rec.follow.ifEmpty { follow }
            val routeColour = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f).toArgb()
            val runColour = MaterialTheme.colorScheme.primary.toArgb()
            RunMap(
                lines = listOf(MapLine(runLine, runColour)) +
                    if (route.isNotEmpty()) listOf(MapLine(route, routeColour, 18f)) else emptyList(),
                modifier = Modifier.fillMaxWidth().height(300.dp),
                startMarker = runLine.firstOrNull() ?: route.firstOrNull(),
                followLast = true,
                here = if (state.status == RecStatus.IDLE) warmFix else state.here ?: warmFix,
            )
            Text(
                "Keeps recording with the screen off. You'll feel a short buzz at every kilometre" +
                    if (route.isNotEmpty()) ", and a long buzz if you go off the route." else ".",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish this run?") },
            text = { Text("${formatKm(state.distanceKm)} km in ${formatDuration(seconds)}. It's saved to your log.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmFinish = false
                    val rec = RunRecorder.stop(context)
                    if (rec != null) onFinished(rec) else onBack()
                }) { Text("Finish and save") }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
}

@Composable
private fun BigStat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    }
}

/** Turns a finished recording into a log entry and a stored track. */
fun recordingToLog(rec: Recording): Pair<RunLog, Track> {
    val km = Math.round(TrackMath.distanceKm(rec.points) * 100) / 100.0
    val sec = TrackMath.movingSeconds(rec.points)
    val log = RunLog(
        date = rec.id.take(10).ifBlank { LocalDate.now().toString() },
        week = rec.week ?: 0,
        runIndex = rec.runIndex ?: -1,
        type = rec.type ?: RunType.EASY,
        plannedKm = rec.plannedKm ?: km,
        distanceKm = km,
        durationSec = sec,
        trackId = rec.id,
        climbM = TrackMath.climbM(rec.points),
    )
    return log to Track(rec.id, rec.points)
}

/** A finished run: pace-coloured map, stats, splits, hill profile and any new personal bests. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RunDetailScreen(
    log: RunLog,
    track: Track?,
    allTracks: List<Track>,
    segments: List<com.doolan.train.track.Segment> = emptyList(),
    onSaveSegment: (com.doolan.train.track.Segment) -> Unit = {},
    onSaveRoute: (String) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var makingSegment by remember { mutableStateOf(false) }
    var savedRoute by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(log.type.label) },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(LocalDate.parse(log.date).format(DateTimeFormatter.ofPattern("EEEE d MMMM")))
            val avg = if (log.distanceKm > 0) (log.durationSec / log.distanceKm).roundToInt() else null
            Row(Modifier.fillMaxWidth()) {
                BigStat("Distance", "${formatKm(log.distanceKm)} km", Modifier.weight(1f))
                BigStat("Time", formatDuration(log.durationSec), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth()) {
                BigStat("Average", paceText(avg), Modifier.weight(1f))
                BigStat("Climb", log.climbM?.let { "$it m" } ?: "–", Modifier.weight(1f))
            }
            if (track == null || track.points.size < 2) {
                Text("This run was typed in, so there's no map. Record your next run to see it here.")
                return@Column
            }

            val before = TrackMath.personalBests(allTracks.filter { it.id != track.id })
            val mine = TrackMath.PB_DISTANCES.mapNotNull { km -> TrackMath.bestEffortSec(track.points, km)?.let { km to it } }
            val newPbs = mine.filter { (km, sec) -> before[km]?.let { sec < it.seconds } ?: true }
            if (newPbs.isNotEmpty()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("🏅 New personal best!", fontWeight = FontWeight.Bold)
                        newPbs.forEach { (km, sec) -> Text("${pbLabel(km)}: ${formatDuration(sec)}") }
                    }
                }
            }

            RunMap(
                paceLines(track.points),
                Modifier.fillMaxWidth().height(320.dp),
                startMarker = track.points.first().let { LatLng(it.lat, it.lng) },
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { shareRun(context, log, track) }) { Text("Share") }
                OutlinedButton(onClick = { makingSegment = true }) { Text("Make a segment") }
                OutlinedButton(enabled = !savedRoute, onClick = {
                    onSaveRoute("${log.type.label} ${formatKm(log.distanceKm)} km · ${log.date}")
                    savedRoute = true
                }) { Text(if (savedRoute) "Saved" else "Save route") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Legend(SLOWER, "Slower")
                Legend(AVERAGE, "About average")
                Legend(FASTER, "Faster")
            }

            Text("Splits", style = MaterialTheme.typography.titleMedium)
            val splits = TrackMath.splits(track.points)
            val fastest = splits.filter { it.km >= 0.99 }.minOfOrNull { it.paceSec }
            splits.forEach { s ->
                Row(Modifier.fillMaxWidth()) {
                    Text(if (s.km >= 0.99) "Km ${s.number}" else "Last ${formatKm(s.km)} km", Modifier.weight(1f))
                    Text(
                        paceText(s.paceSec) + if (s.paceSec == fastest) "  ⚡" else "",
                        fontWeight = if (s.paceSec == fastest) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }

            SegmentTimes(track, segments, allTracks)

            if (track.points.count { it.alt != null } >= 10) {
                Text("Hills", style = MaterialTheme.typography.titleMedium)
                ElevationChart(track.points, Modifier.fillMaxWidth().height(120.dp))
            }
        }
    }

    if (makingSegment && track != null) {
        MakeSegmentDialog(track, onSave = {
            onSaveSegment(it)
            makingSegment = false
        }, onDismiss = { makingSegment = false })
    }
}

@Composable
private fun Legend(colour: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.size(12.dp)) { drawCircle(colour) }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/** Height against distance for a recorded run. */
@Composable
fun ElevationChart(points: List<TrackPoint>, modifier: Modifier) {
    val dist = TrackMath.cumulative(points)
    ElevationProfile(points.indices.mapNotNull { i -> points[i].alt?.let { dist[i] to it } }, modifier)
}

/** Draws (metres along, height) pairs as a filled hill profile. */
@Composable
fun ElevationProfile(pairs: List<Pair<Double, Double>>, modifier: Modifier) {
    if (pairs.size < 2) return
    val fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    val line = MaterialTheme.colorScheme.primary
    val low = pairs.minOf { it.second }
    val high = pairs.maxOf { it.second }
    Text(
        "Lowest ${low.roundToInt()} m · highest ${high.roundToInt()} m above sea level",
        style = MaterialTheme.typography.bodySmall,
    )
    Canvas(modifier) {
        val maxX = pairs.last().first.coerceAtLeast(1.0)
        val range = (high - low).coerceAtLeast(10.0)
        fun x(d: Double) = (d / maxX * size.width).toFloat()
        fun y(h: Double) = (size.height - (h - low) / range * size.height * 0.9).toFloat()
        val area = Path().apply {
            moveTo(0f, size.height)
            pairs.forEach { (d, h) -> lineTo(x(d), y(h)) }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(area, fill)
        val top = Path().apply {
            moveTo(x(pairs[0].first), y(pairs[0].second))
            pairs.drop(1).forEach { (d, h) -> lineTo(x(d), y(h)) }
        }
        drawPath(top, line, style = Stroke(width = 4f))
        drawLine(line.copy(alpha = 0.3f), Offset(0f, size.height), Offset(size.width, size.height))
    }
}

fun pbLabel(km: Double): String = when (km) {
    1.0 -> "1 km"
    5.0 -> "5 km"
    10.0 -> "10 km"
    21.1 -> "Half marathon"
    42.2 -> "Marathon"
    else -> "${formatKm(km)} km"
}

/** Fastest times from recorded runs, plus your longest run. */
@Composable
fun PersonalBestsCard(tracks: List<Track>, runs: List<RunLog>) {
    val pbs: Map<Double, BestEffort> = remember(tracks) { TrackMath.personalBests(tracks) }
    val longest = runs.maxByOrNull { it.distanceKm }
    if (pbs.isEmpty() && longest == null) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Personal bests", fontWeight = FontWeight.Bold)
            TrackMath.PB_DISTANCES.forEach { km ->
                pbs[km]?.let { pb ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(pbLabel(km), Modifier.weight(1f))
                        Text("${formatDuration(pb.seconds)} · ${pb.trackId.take(10)}", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            longest?.let {
                Row(Modifier.fillMaxWidth()) {
                    Text("Longest run", Modifier.weight(1f))
                    Text("${formatKm(it.distanceKm)} km · ${it.date}", fontWeight = FontWeight.SemiBold)
                }
            }
            if (pbs.isEmpty()) {
                Text("Record runs in the app to track your fastest 1 km, 5 km and 10 km.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** A run that was still recording when the app closed. */
@Composable
fun UnfinishedRunCard(rec: Recording, onSave: () -> Unit, onDiscard: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Unsaved run found", fontWeight = FontWeight.Bold)
            Text(
                "${formatKm(TrackMath.distanceKm(rec.points))} km in ${formatDuration(TrackMath.movingSeconds(rec.points))}, " +
                    "started ${rec.id.replace('T', ' ').take(16)}. The app was closed before you finished it.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSave) { Text("Save it") }
                OutlinedButton(onClick = onDiscard) { Text("Discard") }
            }
        }
    }
}
