package com.calum.traininglog

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.calum.traininglog.core.CheckInReminder
import com.calum.traininglog.core.UserSettings
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * The Saturday weekly check-in reminder (docs/bike-coach-spec.md D12). Reads the saved data, asks [CheckInReminder] (which
 * asks Coach) whether a check-in is due, posts at most one quiet notification and queues itself for next Saturday. A
 * separate chain from [ReminderWorker], with its own counter, so it never uses the evening nudge's weekly quota. Never
 * uses exact alarms; a run more than 2 hours late posts nothing.
 */
class CheckInReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val data = Store(app).load()
        val settings = data.profile.settings
        try {
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            if (!CheckInReminderManager.alreadySent(app, today)) {
                val text = CheckInReminder.nudgeText(data.profile, data.records, now)
                if (text != null && post(app, text)) CheckInReminderManager.recordSent(app, today)
            }
        } finally {
            CheckInReminderManager.schedule(app, settings)
        }
        return Result.success()
    }

    private fun post(ctx: Context, text: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        CheckInReminderManager.ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_CHECK_IN)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CheckInReminderManager.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle("Training Log")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(CheckInReminderManager.NOTIFICATION_ID, n)
        return true
    }
}

object CheckInReminderManager {
    const val CHANNEL_ID = "weekly_checkin"
    const val NOTIFICATION_ID = 4108
    const val WORK = "checkin-reminder"
    private const val PREFS = "checkin_reminder_prefs"
    private const val KEY_LAST = "last_sent_epoch_day"
    private const val KEY_COUNT = "count"

    fun ensureChannel(ctx: Context) {
        val ch = NotificationChannel(CHANNEL_ID, "Weekly check-in", NotificationManager.IMPORTANCE_DEFAULT)
        ch.enableVibration(false)
        ch.description = "An optional, quiet Saturday note that your weekly check-in is ready."
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** Queues the next Saturday check, or cancels it when the reminder is off. No exact alarms. */
    fun schedule(ctx: Context, settings: UserSettings, now: LocalDateTime = LocalDateTime.now()) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (!settings.checkInReminderEnabled) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val delay = Duration.between(now, CheckInReminder.nextFire(now, settings)).toMillis()
        val req = OneTimeWorkRequestBuilder<CheckInReminderWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        wm.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
    }

    /** Convenience for app start: reads the saved settings and (re)schedules. */
    fun onAppStart(ctx: Context) = schedule(ctx, Store(ctx.applicationContext).load().profile.settings)

    /** One notification per Saturday at most, even if the work runs twice. */
    fun alreadySent(ctx: Context, today: LocalDate): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST, -1) == today.toEpochDay()

    fun recordSent(ctx: Context, today: LocalDate) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putLong(KEY_LAST, today.toEpochDay()).putInt(KEY_COUNT, p.getInt(KEY_COUNT, 0) + 1).apply()
    }
}
