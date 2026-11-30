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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.doolan.train.route.LatLng
import com.doolan.train.route.Route
import com.doolan.train.route.RouteApi
import com.doolan.train.training.formatKm
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.random.Random

/** The free OpenRouteService key, kept only on this phone (not in backups). */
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

/** Plans a loop of [km] from where you are, shows it on a map, and hands it to Google Maps to follow. */
@Composable
fun RouteScreen(km: Double, title: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { routePrefs(context) }
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(prefs.getString("ors_key", "") ?: "") }
    var editingKey by remember { mutableStateOf(key.isBlank()) }
    var start by remember { mutableStateOf<LatLng?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableIntStateOf(Random.nextInt(1, 1000)) }

    fun plan(newSeed: Boolean) {
        if (newSeed) seed = Random.nextInt(1, 1000)
        busy = true
        error = null
        scope.launch {
            var here = start
            if (here == null) {
                status = "Finding where you are…"
                here = currentLocation(context)
            }
            if (here == null) {
                error = "Couldn't find your location. Turn on Location in your phone's settings and try again."
            } else {
                start = here
                status = "Planning a ${formatKm(km)} km loop…"
                runCatching { RouteApi.loop(here, km, seed, key) }
                    .onSuccess { route = it }
                    .onFailure { error = it.message ?: "Couldn't plan a route. Try again." }
            }
            busy = false
            status = null
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) {
            plan(newSeed = false)
        } else {
            error = "The app needs your location to start the route from where you are."
        }
    }

    fun makeRoute(newSeed: Boolean) {
        if (hasLocationPermission(context)) {
            plan(newSeed)
        } else {
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Route · ${formatKm(km)} km") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
                actions = { if (!editingKey) TextButton(onClick = { editingKey = true }) { Text("Settings") } },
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
                            onValueChange = { key = it.trim() },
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
                        Button(enabled = key.isNotBlank(), onClick = {
                            prefs.edit().putString("ors_key", key).apply()
                            editingKey = false
                        }) { Text("Save") }
                    }
                }
            } else {
                val r = route
                if (r == null) {
                    Text(
                        "Plans a loop of about ${formatKm(km)} km on footpaths and streets, " +
                            "starting and finishing where you are now.",
                    )
                    Button(onClick = { makeRoute(newSeed = false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Make a route from here")
                    }
                } else {
                    Text(
                        "${formatKm(r.distanceKm)} km loop" + (r.climbM?.let { " · about $it m of climbing" } ?: ""),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (abs(r.distanceKm - km) / km > RouteApi.CLOSE_ENOUGH) {
                        Text(
                            "That's the closest loop found to ${formatKm(km)} km. Tap Try another for a different loop, " +
                                if (r.distanceKm < km) "or run the extra ${formatKm(km - r.distanceKm)} km at the end."
                                else "or it's fine to finish ${formatKm(r.distanceKm - km)} km over.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RouteApi.googleMapsUrl(r))))
                    }, modifier = Modifier.fillMaxWidth()) { Text("Open in Google Maps") }
                    Text(
                        "Google Maps gives turn-by-turn directions along the loop. Its distance may differ a little " +
                            "because it follows only some of the points.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { makeRoute(newSeed = true) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text("Try another")
                        }
                        OutlinedButton(onClick = {
                            start = null
                            makeRoute(newSeed = false)
                        }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text("I've moved")
                        }
                    }
                    RouteMap(r, Modifier.fillMaxWidth().height(320.dp))
                    Text("Pinch and drag the map to look around.", style = MaterialTheme.typography.labelSmall)
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                error?.let { WarningText(it) }
                Text(
                    "Map © OpenStreetMap contributors. Routes by openrouteservice.org.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun RouteMap(route: Route, modifier: Modifier) {
    val lineColour = MaterialTheme.colorScheme.tertiary.toArgb()
    var mapView by remember { mutableStateOf<MapView?>(null) }
    DisposableEffect(Unit) {
        onDispose { mapView?.onDetach() }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            Configuration.getInstance().apply {
                userAgentValue = ctx.packageName
                osmdroidBasePath = File(ctx.cacheDir, "osmdroid")
                osmdroidTileCache = File(ctx.cacheDir, "osmdroid/tiles")
            }
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                // Let the map take drags and pinches instead of the page scrolling.
                setOnTouchListener { v, _ ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    false
                }
                mapView = this
            }
        },
        update = { map ->
            val points = route.points.map { GeoPoint(it.lat, it.lng) }
            map.overlays.clear()
            map.overlays.add(
                Polyline(map).apply {
                    setPoints(points)
                    outlinePaint.color = lineColour
                    outlinePaint.strokeWidth = 12f
                },
            )
            map.overlays.add(
                Marker(map).apply {
                    position = points.first()
                    title = "Start and finish"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                },
            )
            val box = BoundingBox.fromGeoPoints(points)
            map.post { map.zoomToBoundingBox(box, false, 60) }
            map.invalidate()
        },
    )
}
