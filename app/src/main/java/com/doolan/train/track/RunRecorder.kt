package com.doolan.train.track

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.doolan.train.MainActivity
import com.doolan.train.R
import com.doolan.train.route.LatLng
import com.doolan.train.training.RunType
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKm
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sqrt

enum class RecStatus { IDLE, RECORDING, PAUSED }

/** The run in progress. Saved to recording.json as it goes, so nothing is lost if Android closes the app. */
@Serializable
data class Recording(
    val id: String = "",
    val title: String = "",
    val plannedKm: Double? = null,
    val week: Int? = null,
    val runIndex: Int? = null,
    val type: RunType? = null,
    val points: List<TrackPoint> = emptyList(),
    /** A route to follow, if any. */
    val follow: List<LatLng> = emptyList(),
    /** Target pace range in seconds per km (fast, slow) for spoken coaching, if the run has one. */
    val paceFast: Int? = null,
    val paceSlow: Int? = null,
)

data class RecState(
    val status: RecStatus = RecStatus.IDLE,
    val rec: Recording = Recording(),
    val seconds: Int = 0,
    val distanceKm: Double = 0.0,
    val offRoute: Boolean = false,
    val gpsWeak: Boolean = false,
    /** Where the phone last said you are, and how sure it is (metres), even if the fix wasn't used. */
    val here: LatLng? = null,
    val accuracyM: Float? = null,
)

/**
 * Records a run with the phone's GPS through a foreground service (so it keeps going with the screen off,
 * showing a notification). Moving time excludes pauses.
 */
object RunRecorder {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(RecState())
    val state: StateFlow<RecState> = _state

    private var activeMsBefore = 0L
    private var resumedAt = 0L
    private var gapNext = false
    private var offCount = 0
    private var lastKmBuzz = 0
    private var lastKmSec = 0
    private var lastHalf = 0
    private var lastHalfSec = 0

    private fun file(context: Context) = File(context.filesDir, "recording.json")

    fun seconds(): Int {
        val s = _state.value
        val running = if (s.status == RecStatus.RECORDING) SystemClock.elapsedRealtime() - resumedAt else 0
        return ((activeMsBefore + running) / 1000).toInt()
    }

    fun start(
        context: Context,
        title: String,
        plannedKm: Double?,
        week: Int?,
        runIndex: Int?,
        type: RunType?,
        follow: List<LatLng>,
        pace: Pair<Int, Int>? = null,
    ) {
        if (_state.value.status != RecStatus.IDLE) return
        val id = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))
        activeMsBefore = 0
        resumedAt = SystemClock.elapsedRealtime()
        gapNext = false
        offCount = 0
        lastKmBuzz = 0
        lastKmSec = 0
        lastHalf = 0
        lastHalfSec = 0
        _state.value = RecState(
            RecStatus.RECORDING,
            Recording(id, title, plannedKm, week, runIndex, type, emptyList(), follow, pace?.first, pace?.second),
        )
        Speaker.say(context, RunCoach.startLine(pace))
        save(context)
        ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java))
    }

    fun pause(context: Context) {
        val s = _state.value
        if (s.status != RecStatus.RECORDING) return
        activeMsBefore += SystemClock.elapsedRealtime() - resumedAt
        _state.value = s.copy(status = RecStatus.PAUSED, seconds = seconds())
        Speaker.say(context, "Run paused.")
        RecordingService.refresh(context)
    }

    fun resume(context: Context) {
        val s = _state.value
        if (s.status != RecStatus.PAUSED) return
        resumedAt = SystemClock.elapsedRealtime()
        gapNext = true
        _state.value = s.copy(status = RecStatus.RECORDING)
        Speaker.say(context, "Run resumed.")
        RecordingService.refresh(context)
    }

    /** Ends the run and returns it, or null if almost nothing was recorded. */
    fun stop(context: Context): Recording? {
        val s = _state.value
        if (s.status == RecStatus.IDLE) return null
        if (s.status == RecStatus.RECORDING) activeMsBefore += SystemClock.elapsedRealtime() - resumedAt
        context.stopService(Intent(context, RecordingService::class.java))
        Speaker.sayAndFinish(context, RunCoach.finishLine(s.distanceKm, (activeMsBefore / 1000).toInt()))
        _state.value = RecState()
        file(context).delete()
        return s.rec.takeIf { it.points.size >= 2 }
    }

    /** A run left over from last time the app was closed mid-run, if any. */
    fun unfinished(context: Context): Recording? =
        if (_state.value.status != RecStatus.IDLE) null
        else runCatching { json.decodeFromString(Recording.serializer(), file(context).readText()) }.getOrNull()
            ?.takeIf { it.points.size >= 2 }

    fun discardUnfinished(context: Context) {
        file(context).delete()
    }

    private fun save(context: Context) {
        runCatching { file(context).writeText(json.encodeToString(Recording.serializer(), _state.value.rec)) }
    }

    internal fun onFix(context: Context, lat: Double, lng: Double, alt: Double?, accuracy: Float?) {
        val s = _state.value
        if (s.status != RecStatus.RECORDING) return
        val sec = seconds()
        val last = s.rec.points.lastOrNull()
        val weak = accuracy != null && accuracy > TrackMath.MAX_ACCURACY_M
        val here = LatLng(lat, lng)
        if (!TrackMath.accept(if (gapNext) null else last, lat, lng, sec, accuracy)) {
            _state.value = s.copy(seconds = sec, gpsWeak = weak, here = here, accuracyM = accuracy)
            return
        }
        val point = TrackPoint(
            Math.round(lat * 1e6) / 1e6, Math.round(lng * 1e6) / 1e6, sec,
            alt?.let { Math.round(it * 10) / 10.0 }, gap = gapNext && last != null,
        )
        gapNext = false
        val points = s.rec.points + point
        val km = TrackMath.distanceKm(points)

        var off = s.offRoute
        if (s.rec.follow.size >= 2) {
            val away = RouteFollow.distanceToRouteM(lat, lng, s.rec.follow)
            offCount = if (away > RouteFollow.OFF_ROUTE_M) offCount + 1 else 0
            val nowOff = offCount >= 3
            if (nowOff && !off) buzz(context, longArrayOf(0, 400, 200, 400))
            off = nowOff
        }
        val range = s.rec.paceFast?.let { f -> s.rec.paceSlow?.let { f to it } }
        val halves = (km * 2).toInt()
        if (halves > lastHalf) {
            // Every 500 m: a quick nudge, but only when you're off pace and it's not a full-km mark.
            val halfPace = (sec - lastHalfSec) * 2 / (halves - lastHalf)
            if (halves % 2 == 1 && halves > 1) RunCoach.halfLine(halfPace, range)?.let { Speaker.say(context, it) }
            lastHalf = halves
            lastHalfSec = sec
        }
        if (km.toInt() > lastKmBuzz) {
            val done = km.toInt()
            val split = (sec - lastKmSec) / (done - lastKmBuzz)
            lastKmBuzz = done
            lastKmSec = sec
            buzz(context, longArrayOf(0, 150))
            Speaker.say(context, RunCoach.kmLine(done, sec, split, range))
        }
        _state.value = s.copy(
            rec = s.rec.copy(points = points), seconds = sec, distanceKm = km, offRoute = off,
            gpsWeak = weak, here = here, accuracyM = accuracy,
        )
        if (points.size % 10 == 0) save(context)
        RecordingService.refresh(context)
    }

    private fun buzz(context: Context, pattern: LongArray) {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1)) }
    }
}

/** Following a planned route: how far you are from it. */
object RouteFollow {
    const val OFF_ROUTE_M = 40.0

    /** Shortest distance in metres from a point to a route line. */
    fun distanceToRouteM(lat: Double, lng: Double, route: List<LatLng>): Double {
        // Flat-earth maths is accurate enough over a few km.
        val mPerLat = 111_320.0
        val mPerLng = 111_320.0 * cos(Math.toRadians(lat))
        var best = Double.MAX_VALUE
        for (i in 1 until route.size) {
            val ax = (route[i - 1].lng - lng) * mPerLng
            val ay = (route[i - 1].lat - lat) * mPerLat
            val bx = (route[i].lng - lng) * mPerLng
            val by = (route[i].lat - lat) * mPerLat
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + t * dx
            val py = ay + t * dy
            best = min(best, sqrt(px * px + py * py))
        }
        return best
    }
}

/** Keeps GPS running in the background during a run, with a notification showing time and distance. */
class RecordingService : Service() {

    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (loc in result.locations) {
                RunRecorder.onFix(
                    applicationContext, loc.latitude, loc.longitude,
                    if (loc.hasAltitude()) loc.altitude else null,
                    if (loc.hasAccuracy()) loc.accuracy else null,
                )
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(this)
        val notification = build(this)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(ID, notification)
        }
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000)
                .setMinUpdateIntervalMillis(1000)
                .build()
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } else {
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        client.removeLocationUpdates(callback)
        super.onDestroy()
    }

    companion object {
        private const val ID = 4201
        private const val CHANNEL = "run_recording"
        private var lastRefresh = 0L

        private fun createChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Run recording", NotificationManager.IMPORTANCE_LOW),
                )
            }
        }

        private fun build(context: Context): Notification {
            val s = RunRecorder.state.value
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val text = "${formatKm(s.distanceKm)} km · ${formatDuration(RunRecorder.seconds())}" +
                if (s.status == RecStatus.PAUSED) " · paused" else ""
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(if (s.rec.title.isBlank()) "Recording run" else "Recording: ${s.rec.title}")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build()
        }

        /** Updates the notification, at most every 5 seconds. */
        fun refresh(context: Context) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastRefresh < 5000) return
            lastRefresh = now
            runCatching {
                context.getSystemService(NotificationManager::class.java).notify(ID, build(context))
            }
        }
    }
}
