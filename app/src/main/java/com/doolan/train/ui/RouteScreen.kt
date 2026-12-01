@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.doolan.train.data.TrainingStore
import com.doolan.train.route.Hills
import com.doolan.train.route.LatLng
import com.doolan.train.route.Route
import com.doolan.train.route.RouteApi
import com.doolan.train.route.RoutePrefs
import com.doolan.train.route.SavedRoute
import com.doolan.train.track.TrackMath
import com.doolan.train.training.formatKm
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.time.LocalDateTime
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.random.Random

/** The free OpenRouteService key and route preferences, kept only on this phone (not in backups). */
private fun routePrefs(context: Context) = context.getSharedPreferences("route_prefs", Context.MODE_PRIVATE)

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission") // only called after the permission is granted
private suspend fun currentLocation(context: Context): LatLng? = suspendCancellableCoroutine { cont ->
    LocationServices.getFusedLocationProviderClient(context)
        .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
        .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc?.let { LatLng(it.latitude, it.longitude) }) }
        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
}

private enum class Mode(val label: String) { LOOP("Loop"), OUT_BACK("Out and back"), DRAW("Draw my own") }

/** (metres along, height) for a hill profile. */
private fun profile(route: Route): List<Pair<Double, Double>> {
    if (route.heights.size != route.points.size) return emptyList()
    var d = 0.0
    return route.points.indices.map { i ->
        if (i > 0) {
            val a = route.points[i - 1]
            val b = route.points[i]
            d += TrackMath.metres(a.lat, a.lng, b.lat, b.lng)
        }
        d to route.heights[i]
    }
}

/**
 * Plans a route of about [km] from where you are: a loop, an out-and-back, or one you draw by tapping the map.
 * Routes can be saved, opened in Google Maps, or run in Forge with off-route alerts ([onRun]).
 */
@Composable
fun RouteScreen(
    km: Double,
    title: String,
    store: TrainingStore,
    onRun: (Route) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { routePrefs(context) }
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(prefs.getString("ors_key", "") ?: "") }
    var editingKey by remember { mutableStateOf(key.isBlank()) }
    var mode by remember { mutableStateOf(Mode.LOOP) }
    var distance by remember { mutableStateOf(formatKm(km)) }
    var quiet by remember { mutableStateOf(prefs.getBoolean("quiet", false)) }
    var green by remember { mutableStateOf(prefs.getBoolean("green", false)) }
    var avoidSteps by remember { mutableStateOf(prefs.getBoolean("avoid_steps", false)) }
    var hills by remember { mutableStateOf(Hills.ANY) }
    var start by remember { mutableStateOf<LatLng?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var waypoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var backToStart by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableIntStateOf(Random.nextInt(1, 1000)) }
    var saved by remember { mutableStateOf(store.loadRoutes()) }
    var naming by remember { mutableStateOf(false) }
    var drawJob by remember { mutableStateOf<Job?>(null) }
    var newStreets by remember { mutableStateOf(false) }
    val covered = remember { com.doolan.train.track.Segments.covered(store.loadTracks()) }
    val targetKm = distance.toDoubleOrNull()?.takeIf { it in 0.5..60.0 } ?: km

    fun routePrefsNow() = RoutePrefs(quiet, green, avoidSteps)

    suspend fun here(): LatLng? {
        start?.let { return it }
        status = "Finding where you are…"
        return currentLocation(context)?.also { start = it }
    }

    fun plan(newSeed: Boolean) {
        if (newSeed) seed = Random.nextInt(1, 1000)
        prefs.edit().putBoolean("quiet", quiet).putBoolean("green", green).putBoolean("avoid_steps", avoidSteps).apply()
        busy = true
        error = null
        scope.launch {
            val from = here()
            if (from == null) {
                error = "Couldn't find your location. Turn on Location in your phone's settings and try again."
            } else {
                status = "Planning about ${formatKm(targetKm)} km…"
                runCatching {
                    when {
                        mode == Mode.OUT_BACK -> RouteApi.outAndBack(from, targetKm, seed, key, routePrefsNow())
                        newStreets && covered.isNotEmpty() -> {
                            // Plan three loops and keep the one with the most streets you haven't run.
                            status = "Looking for streets you haven't run…"
                            val options = (0 until 3).mapNotNull { i ->
                                runCatching { RouteApi.loop(from, targetKm, seed + i * 211, key, routePrefsNow(), hills) }.getOrNull()
                            }
                            val best = options.maxByOrNull { com.doolan.train.track.Segments.newShare(it.points, covered) }
                                ?: throw IllegalStateException("Couldn't plan a route. Try again.")
                            val share = (com.doolan.train.track.Segments.newShare(best.points, covered) * 100).toInt()
                            best.copy(note = listOfNotNull(best.note, "About $share% of this loop is new to you.").joinToString(" "))
                        }
                        else -> RouteApi.loop(from, targetKm, seed, key, routePrefsNow(), hills)
                    }
                }.onSuccess { route = it }.onFailure { error = it.message ?: "Couldn't plan a route. Try again." }
            }
            busy = false
            status = null
        }
    }

    /** Re-plans the drawn route through the tapped points (and back to the start if ticked). */
    fun redraw(points: List<LatLng>, loop: Boolean) {
        drawJob?.cancel()
        val from = start ?: return
        val stops = listOf(from) + points + if (loop && points.isNotEmpty()) listOf(from) else emptyList()
        if (stops.size < 2) {
            route = null
            return
        }
        drawJob = scope.launch {
            busy = true
            error = null
            runCatching { RouteApi.through(stops, key, routePrefsNow()) }
                .onSuccess { route = it }
                .onFailure { error = it.message }
            busy = false
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) {
            if (mode == Mode.DRAW) scope.launch { here() } else plan(newSeed = false)
        } else {
            error = "The app needs your location to start the route from where you are."
        }
    }

    fun withLocation(action: () -> Unit) {
        if (hasLocationPermission(context)) {
            action()
        } else {
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Route · ${formatKm(targetKm)} km") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
                actions = { if (!editingKey) TextButton(onClick = { editingKey = true }) { Text("Key") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)

            if (editingKey) {
                KeySetup(key, onChange = { key = it }, onSave = {
                    prefs.edit().putString("ors_key", key).apply()
                    editingKey = false
                })
                return@Column
            }

            ChipRow(Mode.entries.map { it.label }, mode.ordinal) {
                mode = Mode.entries[it]
                route = null
                waypoints = emptyList()
                error = null
                if (mode == Mode.DRAW) withLocation { scope.launch { here() } }
            }
            Text(
                when (mode) {
                    Mode.LOOP -> "A loop that starts and finishes where you are."
                    Mode.OUT_BACK -> "Run out half the distance, turn round and come back the same way. " +
                        "Simple to follow and easy to get the distance spot on."
                    Mode.DRAW -> "Tap the map to add points. The route follows paths and streets between them, " +
                        "and the distance updates as you go."
                },
                style = MaterialTheme.typography.bodySmall,
            )

            if (mode != Mode.DRAW) {
                OutlinedTextField(
                    value = distance,
                    onValueChange = { distance = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                    label = { Text("Distance (km)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionTitle("Preferences")
            MultiChipRow(
                listOf("Quiet streets", "Parks & green", "Avoid steps"),
                setOfNotNull(0.takeIf { quiet }, 1.takeIf { green }, 2.takeIf { avoidSteps }),
            ) { i ->
                when (i) {
                    0 -> quiet = !quiet
                    1 -> green = !green
                    else -> avoidSteps = !avoidSteps
                }
            }
            if (mode == Mode.LOOP) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = newStreets, onCheckedChange = { newStreets = it })
                    Column {
                        Text("New streets")
                        Text(
                            if (covered.isEmpty()) "Record a few runs first, so the app knows where you've been."
                            else "Picks the loop with the most streets you haven't run.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text("Hills", style = MaterialTheme.typography.labelLarge)
                ChipRow(Hills.entries.map { it.label }, hills.ordinal) { hills = Hills.entries[it] }
                if (hills != Hills.ANY) {
                    Text(
                        "Compares three loops and picks the ${if (hills == Hills.FLATTER) "flattest" else "hilliest"}, " +
                            "so it takes a little longer.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (mode == Mode.DRAW) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = backToStart, onCheckedChange = {
                        backToStart = it
                        redraw(waypoints, it)
                    })
                    Text("Finish back at the start")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = waypoints.isNotEmpty() && !busy, onClick = {
                        waypoints = waypoints.dropLast(1)
                        redraw(waypoints, backToStart)
                    }) { Text("Undo point") }
                    OutlinedButton(enabled = waypoints.isNotEmpty(), onClick = {
                        waypoints = emptyList()
                        route = null
                    }) { Text("Clear") }
                }
                if (start == null) Text("Finding your location to start from…", style = MaterialTheme.typography.bodySmall)
            } else if (route == null) {
                Button(onClick = { withLocation { plan(newSeed = false) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Make a route from here")
                }
            }

            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            error?.let { WarningText(it) }

            val r = route
            if (r != null) {
                Text(
                    "${formatKm(r.distanceKm)} km" + (r.climbM?.let { " · about $it m of climbing" } ?: ""),
                    style = MaterialTheme.typography.titleMedium,
                )
                r.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (mode != Mode.DRAW && abs(r.distanceKm - targetKm) / targetKm > RouteApi.CLOSE_ENOUGH) {
                    Text(
                        "That's the closest found to ${formatKm(targetKm)} km. Tap Try another, or " +
                            if (r.distanceKm < targetKm) "run the extra ${formatKm(targetKm - r.distanceKm)} km at the end."
                            else "it's fine to finish ${formatKm(r.distanceKm - targetKm)} km over.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = { onRun(r) }, modifier = Modifier.fillMaxWidth()) { Text("Run this route in Forge") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RouteApi.googleMapsUrl(r))))
                    }, modifier = Modifier.weight(1f)) { Text("Google Maps") }
                    OutlinedButton(onClick = { naming = true }, modifier = Modifier.weight(1f)) { Text("Save route") }
                }
                if (mode != Mode.DRAW) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { withLocation { plan(newSeed = true) } }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text("Try another")
                        }
                        OutlinedButton(onClick = {
                            start = null
                            withLocation { plan(newSeed = false) }
                        }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("I've moved") }
                    }
                }
                Text(
                    "Run this route in Forge shows the line while you record, with a buzz if you go off it. " +
                        "On the next screen, Start + Google Maps directions also opens Google Maps to talk you through each turn.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            val routeColour = MaterialTheme.colorScheme.tertiary.toArgb()
            if (r != null || mode == Mode.DRAW) {
                val latestWaypoints by rememberUpdatedState(waypoints)
                val latestLoop by rememberUpdatedState(backToStart)
                PlanMap(
                    route = r,
                    start = start,
                    waypoints = if (mode == Mode.DRAW) waypoints else emptyList(),
                    colour = routeColour,
                    modifier = Modifier.fillMaxWidth().height(340.dp),
                    onTap = if (mode == Mode.DRAW) {
                        { p ->
                            if (start != null) {
                                waypoints = latestWaypoints + p
                                redraw(waypoints, latestLoop)
                            }
                        }
                    } else {
                        null
                    },
                )
                Text(
                    if (mode == Mode.DRAW) "Tap to add a point · pinch and drag to move" else "Pinch and drag the map to look around.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            r?.let { val p = profile(it); if (p.size >= 2) ElevationProfile(p, Modifier.fillMaxWidth().height(100.dp)) }

            if (saved.isNotEmpty()) {
                SectionTitle("Saved routes")
                saved.forEach { s ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${s.kind} · ${formatKm(s.distanceKm)} km" + (s.climbM?.let { " · $it m climb" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            TextButton(onClick = { onRun(s.toRoute()) }) { Text("Run") }
                            TextButton(onClick = {
                                route = s.toRoute()
                                mode = Mode.LOOP
                            }) { Text("Show") }
                            TextButton(onClick = {
                                saved = saved - s
                                store.saveRoutes(saved)
                            }) { Text("Delete") }
                        }
                    }
                }
            }

            Text(
                "No signal? Maps you've looked at are kept on your phone for 30 days, so open your route once on Wi-Fi " +
                    "and it'll still show on the run. GPS recording and the route line work without any signal.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Map © OpenStreetMap contributors. Routes by openrouteservice.org.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }

    if (naming) {
        val r = route
        var name by remember { mutableStateOf("${mode.label} ${formatKm(r?.distanceKm ?: targetKm)} km") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save route") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text("Name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(enabled = r != null && name.isNotBlank(), onClick = {
                    if (r != null) {
                        saved = saved + SavedRoute(
                            id = LocalDateTime.now().toString(),
                            name = name.trim(),
                            kind = mode.label,
                            points = r.points,
                            distanceKm = r.distanceKm,
                            climbM = r.climbM,
                            heights = r.heights,
                        )
                        store.saveRoutes(saved)
                    }
                    naming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun KeySetup(key: String, onChange: (String) -> Unit, onSave: () -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("One-time setup", fontWeight = FontWeight.Bold)
            Text(
                "Routes are planned by OpenRouteService, which is free (2,000 routes a day).\n" +
                    "1. Tap Get a free key and sign up.\n" +
                    "2. On your dashboard, copy the key (a long line of letters and numbers).\n" +
                    "3. Paste it below and tap Save.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RouteApi.SIGNUP_URL)))
            }) { Text("Get a free key") }
            OutlinedTextField(
                value = key,
                onValueChange = { onChange(it.trim()) },
                label = { Text("OpenRouteService key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Your key stays on this phone and isn't included in backups. Your start point is sent " +
                    "to OpenRouteService to plan the route.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(enabled = key.isNotBlank(), onClick = onSave) { Text("Save") }
        }
    }
}

/** A map showing a planned route, with tap-to-add points when drawing. */
@Composable
private fun PlanMap(
    route: Route?,
    start: LatLng?,
    waypoints: List<LatLng>,
    colour: Int,
    modifier: Modifier,
    onTap: ((LatLng) -> Unit)?,
) {
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var fittedFor by remember { mutableStateOf<Route?>(null) }
    var centred by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onTap)
    DisposableEffect(Unit) { onDispose { mapView?.onDetach() } }
    AndroidView(
        // The map draws outside its box unless clipped.
        modifier = modifier.clipToBounds(),
        factory = { ctx ->
            Configuration.getInstance().apply {
                userAgentValue = ctx.packageName
                osmdroidBasePath = File(ctx.cacheDir, "osmdroid")
                osmdroidTileCache = File(ctx.cacheDir, "osmdroid/tiles")
                tileFileSystemCacheMaxBytes = 300L * 1024 * 1024
                tileFileSystemCacheTrimBytes = 250L * 1024 * 1024
                expirationOverrideDuration = 30L * 24 * 60 * 60 * 1000
            }
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
                controller.setZoom(15.0)
                // Let the map take drags and pinches instead of the page scrolling.
                setOnTouchListener { v, _ ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    false
                }
                mapView = this
            }
        },
        update = { map ->
            map.overlays.clear()
            map.overlays.add(
                MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                        tap?.invoke(LatLng(p.latitude, p.longitude)) ?: return false
                        return true
                    }

                    override fun longPressHelper(p: GeoPoint) = false
                }),
            )
            val points = route?.points?.map { GeoPoint(it.lat, it.lng) }.orEmpty()
            if (points.size >= 2) {
                map.overlays.add(
                    Polyline(map).apply {
                        setPoints(points)
                        outlinePaint.color = colour
                        outlinePaint.strokeWidth = 12f
                    },
                )
            }
            (start ?: route?.points?.firstOrNull())?.let { s ->
                map.overlays.add(
                    Marker(map).apply {
                        position = GeoPoint(s.lat, s.lng)
                        title = "Start"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    },
                )
            }
            waypoints.forEachIndexed { i, w ->
                map.overlays.add(
                    Marker(map).apply {
                        position = GeoPoint(w.lat, w.lng)
                        title = "Point ${i + 1}"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    },
                )
            }
            if (points.size >= 2 && fittedFor !== route && waypoints.isEmpty()) {
                val box = BoundingBox.fromGeoPoints(points)
                map.post { map.zoomToBoundingBox(box, false, 60) }
                fittedFor = route
            } else if (!centred && start != null && points.isEmpty()) {
                map.controller.setCenter(GeoPoint(start.lat, start.lng))
                centred = true
            }
            map.invalidate()
        },
    )
}
