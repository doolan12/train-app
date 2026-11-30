package com.doolan.train.gym

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.doolan.train.MainActivity
import com.doolan.train.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Rest timer between sets. Starts when you tick a set, shows a countdown in the app and in the
 * notification bar, and buzzes when rest is over, even with the screen off.
 */
object RestTimer {
    private const val PREFS = "rest_timer"
    private const val CHANNEL_RUNNING = "rest_running"
    private const val CHANNEL_DONE = "rest_done"
    private const val NOTE_ID = 4301

    /** When the rest ends (wall clock millis), or 0 when no timer is running. */
    private val _endsAt = MutableStateFlow(0L)
    val endsAt: StateFlow<Long> = _endsAt

    /** Total length of the current rest, for the progress bar. */
    private val _length = MutableStateFlow(0)
    val length: StateFlow<Int> = _length

    fun restore(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val end = p.getLong("ends_at", 0L)
        _endsAt.value = if (end > System.currentTimeMillis()) end else 0L
        _length.value = p.getInt("length", 0)
    }

    fun start(context: Context, seconds: Int) {
        if (seconds <= 0) return
        val end = System.currentTimeMillis() + seconds * 1000L
        _endsAt.value = end
        _length.value = seconds
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("ends_at", end).putInt("length", seconds).apply()
        schedule(context, end)
        showRunning(context, end)
    }

    /** Adds (or with a negative number, takes off) time from the running rest. */
    fun add(context: Context, seconds: Int) {
        val end = _endsAt.value
        if (end == 0L) return
        val newEnd = maxOf(System.currentTimeMillis() + 1000, end + seconds * 1000L)
        _endsAt.value = newEnd
        _length.value = maxOf(1, _length.value + seconds)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("ends_at", newEnd).putInt("length", _length.value).apply()
        schedule(context, newEnd)
        showRunning(context, newEnd)
    }

    fun stop(context: Context) {
        _endsAt.value = 0L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("ends_at", 0L).apply()
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTE_ID)
    }

    /** Seconds left, or 0. */
    fun secondsLeft(now: Long = System.currentTimeMillis()): Int {
        val end = _endsAt.value
        return if (end == 0L) 0 else ((end - now + 999) / 1000).toInt().coerceAtLeast(0)
    }

    internal fun finished(context: Context) {
        _endsAt.value = 0L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("ends_at", 0L).apply()
        buzz(context)
        channels(context)
        val n = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Rest over")
            .setContentText("Time for your next set.")
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setContentIntent(openApp(context))
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTE_ID, n) }
    }

    private fun schedule(context: Context, end: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        // An inexact alarm needs no special permission. Usually lands within a second or two.
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, alarmIntent(context)) }
    }

    private fun showRunning(context: Context, end: Long) {
        channels(context)
        val n = NotificationCompat.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Resting")
            .setWhen(end)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp(context))
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTE_ID, n) }
    }

    private fun channels(context: Context) {
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        if (m.getNotificationChannel(CHANNEL_RUNNING) == null) {
            m.createNotificationChannel(NotificationChannel(CHANNEL_RUNNING, "Rest timer", NotificationManager.IMPORTANCE_LOW))
        }
        if (m.getNotificationChannel(CHANNEL_DONE) == null) {
            m.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Rest over", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 43, Intent(context, RestDoneReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 44, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buzz(context: Context) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        runCatching { vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 500), -1)) }
    }
}

/** Fires when the rest is over. */
class RestDoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        RestTimer.finished(context)
    }
}
