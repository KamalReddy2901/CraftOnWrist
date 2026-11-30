package com.craftonwrist

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

internal data class ReminderSettings(
    val briefing: Boolean = false,
    val dayBefore: Boolean = true,
    val sameDay: Boolean = true,
    val priority: Boolean = false,
    val hour: Int = 8,
    val minute: Int = 0,
) {
    val enabled get() = briefing || dayBefore || sameDay || priority

    fun save(context: Context) {
        context.getSharedPreferences("reminder-settings", Context.MODE_PRIVATE).edit()
            .putBoolean("briefing", briefing).putBoolean("day-before", dayBefore)
            .putBoolean("same-day", sameDay).putBoolean("priority", priority)
            .putInt("hour", hour).putInt("minute", minute).apply()
    }

    companion object {
        fun load(context: Context): ReminderSettings {
            val prefs = context.getSharedPreferences("reminder-settings", Context.MODE_PRIVATE)
            return ReminderSettings(
                prefs.getBoolean("briefing", false), prefs.getBoolean("day-before", true),
                prefs.getBoolean("same-day", true), prefs.getBoolean("priority", false),
                prefs.getInt("hour", 8), prefs.getInt("minute", 0),
            )
        }
    }
}

internal data class Reminder(
    val kind: String,
    val day: LocalDate,
    val title: String,
    val body: String,
    val screen: String,
    val taskId: String? = null,
) {
    val key get() = if (taskId == null) "$kind/$day" else "$kind/$day/$taskId"
}

internal fun dueReminders(tasks: TaskList, now: ZonedDateTime, settings: ReminderSettings): List<Reminder> {
    val local = now.withZoneSameInstant(craftZone)
    if (local.hour * 60 + local.minute < settings.hour * 60 + settings.minute) return emptyList()
    val day = local.toLocalDate()
    val pending = tasks.sections.flatMap(Section::pending)
    val priority = tasks.priority?.pending.orEmpty()
    val tomorrow = day.plusDays(1)
    val dates = listOf(
        Triple(settings.dayBefore, tomorrow, "Due tomorrow"),
        Triple(settings.sameDay, day, "Due today"),
    )
    return buildList {
        if (settings.briefing && pending.isNotEmpty()) {
            val todayCount = pending.count { it.date == day }
            val tomorrowCount = pending.count { it.date == tomorrow }
            add(Reminder(
                "briefing", day, "Craft morning briefing",
                "$todayCount due today · $tomorrowCount due tomorrow\n${priority.size} priority · ${pending.size} pending",
                "home",
            ))
        }
        for ((enabled, date, label) in dates) {
            if (enabled) {
                val kind = if (date == day) "same-day" else "day-before"
                pending.filter { it.date == date }.forEach { task ->
                    add(Reminder(kind, day, label, task.title, "task/${task.id}", task.id.lowercase()))
                }
            }
        }
        if (settings.priority && priority.isNotEmpty()) {
            add(Reminder("priority", day, "${priority.size} unfinished priorities", summary(priority), "priority"))
        }
    }
}

private fun summary(tasks: List<Task>): String {
    val first = tasks.take(3).joinToString("\n") { it.title }
    return if (tasks.size > 3) "$first\n+${tasks.size - 3} more" else first
}

internal fun unseenReminders(due: List<Reminder>, delivered: Set<String>): List<Reminder> =
    due.filterNot { it.key in delivered }.distinctBy(Reminder::key)

private const val CHANNEL = "craft-reminders"
private val reminderLock = Mutex()

internal fun nextReminderTime(now: ZonedDateTime, settings: ReminderSettings): ZonedDateTime {
    val local = now.withZoneSameInstant(craftZone)
    val target = local.toLocalDate().atTime(settings.hour, settings.minute).atZone(craftZone)
    return if (target.isAfter(local)) target else target.plusDays(1)
}

internal fun reminderNotificationsEnabled(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return false
    val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)
    return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        channel?.importance != NotificationManager.IMPORTANCE_NONE
}

internal fun scheduleReminders(context: Context) {
    val work = WorkManager.getInstance(context)
    val settings = ReminderSettings.load(context)
    if (settings.enabled && reminderNotificationsEnabled(context)) {
        val now = ZonedDateTime.now(craftZone)
        val target = nextReminderTime(now, settings)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(Duration.between(now, target))
            .setInputData(workDataOf("daily" to true))
            .build()
        work.enqueueUniqueWork("craft-reminders-at/${target.toEpochSecond()}", ExistingWorkPolicy.KEEP, request)
    }
    // Retire the frequent polling job left by existing installs.
    work.cancelUniqueWork("craft-reminders")
}

internal fun checkReminders(context: Context) {
    if (!ReminderSettings.load(context).enabled || !reminderNotificationsEnabled(context)) return
    WorkManager.getInstance(context).enqueueUniqueWork("craft-reminders-now", ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<ReminderWorker>().build())
}

private fun reminderChannel(context: Context) {
    context.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, "Craft reminders", NotificationManager.IMPORTANCE_DEFAULT))
}

internal fun sendTestReminder(context: Context): Boolean {
    if (!reminderNotificationsEnabled(context)) return false
    reminderChannel(context)
    val alert = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_reminder)
        .setContentTitle("Craft reminder test")
        .setContentText("Reminders are enabled on this watch.")
        .setContentIntent(screenIntent(context, "home"))
        .setAutoCancel(true)
        .build()
    return try {
        NotificationManagerCompat.from(context).notify("craft-test", 0, alert)
        true
    } catch (_: SecurityException) {
        false
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (inputData.getBoolean("daily", false)) scheduleReminders(context)
        val settings = ReminderSettings.load(context)
        if (!settings.enabled || !reminderNotificationsEnabled(context)) return Result.success()
        val snapshot = context.craftStore.local().snapshot ?: return Result.success()
        val notifications = NotificationManagerCompat.from(context)
        val now = ZonedDateTime.now(craftZone)
        return withContext(Dispatchers.IO) {
            reminderLock.withLock {
                val ledger = context.getSharedPreferences("reminder-history", Context.MODE_PRIVATE)
                val snoozed = inputData.getString("snooze")
                val due = dueReminders(snapshot.tasks, now, settings)
                reminderChannel(context)
                if (!reminderNotificationsEnabled(context)) return@withLock Result.success()
                val delivered = ledger.all.keys
                val pending = if (snoozed == null) {
                    unseenReminders(due, delivered)
                } else {
                    val previousDay = now.minusDays(1).withHour(23).withMinute(59)
                    (due + dueReminders(snapshot.tasks, previousDay, settings)).filter { it.key == snoozed }
                }
                for (reminder in pending) {
                    if (post(context, notifications, reminder) &&
                        !ledger.edit().putLong(reminder.key, now.toEpochSecond()).commit()
                    ) return@withLock Result.retry()
                }
                val expiration = now.minusDays(7).toEpochSecond()
                ledger.edit().apply {
                    for ((key, value) in ledger.all) {
                        if (value is Long && value < expiration) remove(key)
                    }
                }.apply()
                Result.success()
            }
        }
    }

    private fun post(context: Context, manager: NotificationManagerCompat, reminder: Reminder): Boolean {
        val snoozeIntent = Intent(context, SnoozeReceiver::class.java).apply {
            data = Uri.Builder().scheme("craftwrist").authority("snooze").appendPath(reminder.key).build()
        }
        val snooze = PendingIntent.getBroadcast(context, 0, snoozeIntent, PendingIntent.FLAG_IMMUTABLE)
        val alert = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(reminder.title)
            .setContentText(reminder.body.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(screenIntent(context, reminder.screen))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Snooze 30 min", snooze)
            .build()
        return try {
            manager.notify(reminder.key, 0, alert)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}

class SnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.data?.lastPathSegment ?: return
        NotificationManagerCompat.from(context).cancel(key, 0)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(Duration.ofMinutes(30))
            .setInputData(workDataOf("snooze" to key)).build()
        WorkManager.getInstance(context).enqueueUniqueWork("craft-snooze/$key", ExistingWorkPolicy.REPLACE, request)
    }
}
