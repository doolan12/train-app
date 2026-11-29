package com.doolan.train.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.doolan.train.MainActivity
import com.doolan.train.training.ReminderTime
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Remembers whether the Sunday reminder is on, and at what hour. */
class ReminderStore(context: Context) {
    private val prefs = context.getSharedPreferences("reminder_prefs", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(v) { prefs.edit().putBoolean("enabled", v).apply() }

    var hour: Int
        get() = prefs.getInt("hour", ReminderTime.DEFAULT_HOUR)
        set(v) { prefs.edit().putInt("hour", v).apply() }
}

/**
 * A notification every Sunday evening to plan the week.
 * Each reminder schedules the next one, so the time stays on the hour you chose.
 */
object WeeklyReminder {
    private const val WORK_NAME = "sunday-plan-reminder"
    private const val CHANNEL_ID = "weekly_plan"
    private const val NOTIFICATION_ID = 1001

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** Saves the setting and (re)schedules or cancels the reminder. */
    fun apply(context: Context, enabled: Boolean, hour: Int) {
        val store = ReminderStore(context)
        store.enabled = enabled
        store.hour = hour
        if (enabled) {
            enqueue(context, hour, ExistingWorkPolicy.REPLACE)
        } else {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }

    /** Called when the app opens: makes sure a reminder is waiting if it's turned on. */
    fun ensureScheduled(context: Context) {
        val store = ReminderStore(context)
        if (store.enabled) enqueue(context, store.hour, ExistingWorkPolicy.KEEP)
    }

    internal fun enqueue(context: Context, hour: Int, policy: ExistingWorkPolicy) {
        val now = LocalDateTime.now()
        val delay = Duration.between(now, ReminderTime.next(now, hour)).toMillis()
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
    }

    @SuppressLint("MissingPermission") // checked by hasPermission()
    fun show(context: Context) {
        if (!hasPermission(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Weekly planning reminder", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Plan your training week")
            .setContentText("Check which days you can train and re-plan if anything has changed.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = ReminderStore(applicationContext)
        if (!store.enabled) return Result.success()
        WeeklyReminder.show(applicationContext)
        // Queue next Sunday's reminder to run after this one finishes.
        WeeklyReminder.enqueue(applicationContext, store.hour, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}
