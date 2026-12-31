package com.josephlteif.pocketledger

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

private const val REMINDERS = "scheduled_reminders"
private const val NOTIFICATION_ID = 100
internal const val REMINDER_TARGET = "com.josephlteif.pocketledger.REMINDER"

private enum class ReminderTiming(val code: String, val label: String, val hours: Long) {
    DUE("atDue", "At due time", 0),
    HOUR("oneHourBefore", "1 hour before", 1),
    DAY("oneDayBefore", "1 day before", 24),
    THREE_DAYS("threeDaysBefore", "3 days before", 72),
    WEEK("oneWeekBefore", "1 week before", 168),
    NONE("none", "Off", 0),
}

internal fun LedgerScheduleEntity.remindAt(default: String): java.time.Instant? {
    val timing = ReminderTiming.entries.firstOrNull { it.code == (reminderTiming ?: default) } ?: return null
    if (!isEnabled || timing == ReminderTiming.NONE) return null
    return nextRunInstant().minusSeconds(timing.hours * 3600)
}

@Composable
private fun ReminderPicker(value: String?, global: Boolean, onChange: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (global) "Default reminder" else "Reminder", Modifier.weight(1f), color = LocalLedgerColors.current.textSecondary)
        androidx.compose.foundation.layout.Box {
            androidx.compose.material3.TextButton(onClick = { open = true }) {
                Text(ReminderTiming.entries.firstOrNull { it.code == value }?.label ?: "Use default")
            }
            androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (!global) androidx.compose.material3.DropdownMenuItem(text = { Text("Use default") }, onClick = { onChange(null); open = false })
                ReminderTiming.entries.forEach { option ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(option.label) }, onClick = { onChange(option.code); open = false })
                }
            }
        }
    }
}

@Composable
internal fun ScheduleTimeFields(minutes: Int, onTime: (Int) -> Unit, timing: String?, onTiming: (String?) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Run time", Modifier.weight(1f), color = LocalLedgerColors.current.textSecondary)
        androidx.compose.material3.TextButton(onClick = {
            android.app.TimePickerDialog(context, { _, hour, minute -> onTime(hour * 60 + minute) },
                minutes / 60, minutes % 60, android.text.format.DateFormat.is24HourFormat(context)).show()
        }) { Text(java.time.LocalTime.of(minutes / 60, minutes % 60).toString()) }
    }
    ReminderPicker(timing, false, onTiming)
    if (!context.reminderPrefs().getBoolean("enabled", false) && timing != "none") {
        Text("Enable scheduled reminders in Settings to get notified.", color = LocalLedgerColors.current.textSecondary)
    }
}

internal fun LedgerScheduleEntity.isDue(today: LocalDate): Boolean =
    isEnabled && !LocalDate.of(nextYear, nextMonth, nextDay).isAfter(today)

private fun Context.reminderPrefs() = getSharedPreferences(REMINDERS, Context.MODE_PRIVATE)

private fun Context.canNotify(): Boolean =
    (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        getSystemService(NotificationManager::class.java).areNotificationsEnabled()

private fun Context.postReminder(key: String, id: Int, channel: String, message: String, target: String, occurrence: String) {
    val prefs = reminderPrefs()
    val manager = getSystemService(NotificationManager::class.java)
    if (!prefs.getBoolean(key, false) || prefs.getString("last_$target", null) == occurrence) return
    val openIntent = Intent(this, MainActivity::class.java)
        .setAction("$REMINDER_TARGET.$target").putExtra(REMINDER_TARGET, target)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val open = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE)
    val channelId = if (key == "enabled") REMINDERS else key
    manager.createNotificationChannel(NotificationChannel(channelId, channel, NotificationManager.IMPORTANCE_DEFAULT))
    val notification = Notification.Builder(this, channelId)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle("Pocket Ledger")
        .setContentText(message)
        .setContentIntent(open)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setAutoCancel(true)
        .build()
    try {
        manager.notify(target, id, notification)
        prefs.edit().putString("last_$target", occurrence).apply()
    } catch (_: SecurityException) {
        // Notification permission may have changed since the worker started.
    }
}

internal fun Context.notifyRecorded(schedule: LedgerScheduleEntity) {
    val prefs = reminderPrefs()
    if (!prefs.getBoolean("enabled", false) || !canNotify()) return
    if (schedule.remindAt(prefs.getString("timing", null) ?: "oneDayBefore") == null) return
    postReminder("enabled", NOTIFICATION_ID, "Scheduled transactions", "A scheduled transaction was recorded.",
        "schedule:${schedule.id}", schedule.nextRunInstant().toString())
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = context.reminderPrefs()
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val minutes = prefs.getInt("minute_of_day", prefs.getInt("reminder_hour", 9) * 60)
        if (!context.canNotify()) return Result.success()
        val dailyTimeReached = now.hour * 60 + now.minute >= minutes
        if (dailyTimeReached) context.postReminder("daily", NOTIFICATION_ID + 1, "Daily check-in", "Remember to log today’s transactions.", "daily", today.toString())
        if (!prefs.getBoolean("enabled", false) && !prefs.getBoolean("loans", false)) return Result.success()
        val db = openLedgerDatabase(context)
        try {
            if (prefs.getBoolean("enabled", false)) {
                val default = prefs.getString("timing", null) ?: "oneDayBefore"
                val instant = java.time.Instant.now()
                for (schedule in db.ledger().schedules()) {
                    val reminder = schedule.remindAt(default) ?: continue
                    if (reminder.isAfter(instant)) continue
                    val due = schedule.nextRunInstant()
                    val message = if (due.isAfter(instant)) "A scheduled transaction is coming up." else "A scheduled transaction is due."
                    context.postReminder("enabled", NOTIFICATION_ID, "Scheduled transactions", message, "schedule:${schedule.id}", due.toString())
                }
            }
            if (dailyTimeReached && prefs.getBoolean("loans", false)) {
                for (loan in db.ledger().loans().filter { it.needsReminder(today) }) {
                    context.postReminder("loans", NOTIFICATION_ID + 2, "Loan reminders", "A loan payment is due today.", "loan:${loan.id}", today.toString())
                }
            }
        } catch (_: android.database.sqlite.SQLiteException) {
            return Result.retry()
        } finally {
            db.close()
        }
        return Result.success()
    }
}

internal fun LedgerLoanEntity.needsReminder(today: LocalDate): Boolean =
    !isClosed() && dueDate?.let(::epochMillisToLocalDate) == today

@Composable
fun ReminderSettings() {
    val context = LocalContext.current
    val prefs = remember { context.reminderPrefs() }
    val choices = listOf("enabled" to "Scheduled reminders", "daily" to "Daily transaction check-in", "loans" to "Loan payments due")
    var timing by remember { mutableStateOf(prefs.getString("timing", null) ?: "oneDayBefore") }
    var enabled by remember { mutableStateOf(choices.map { it.first }.filter { prefs.getBoolean(it, false) }.toSet()) }
    var minutes by remember { mutableStateOf(prefs.getInt("minute_of_day", prefs.getInt("reminder_hour", 9) * 60)) }
    var denied by remember { mutableStateOf(enabled.isNotEmpty() && !context.canNotify()) }
    var requested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun updateWork() {
        val work = WorkManager.getInstance(context)
        if (enabled.isEmpty()) {
            work.cancelUniqueWork(REMINDERS)
            return
        }
        val now = java.time.ZonedDateTime.now()
        val target = now.toLocalDate().atTime(minutes / 60, minutes % 60).atZone(now.zone)
        val delay = if ("enabled" in enabled) 0L else java.time.Duration.between(now, target).toMillis().coerceAtLeast(0)
        work.enqueueUniquePeriodicWork(REMINDERS, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
    }
    fun setEnabled(key: String, value: Boolean) {
        denied = value && !context.canNotify()
        if (denied) return
        enabled = if (value) enabled + key else enabled - key
        prefs.edit().putBoolean(key, value).apply()
        if (!value) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val id = NOTIFICATION_ID + choices.indexOfFirst { it.first == key }
            manager.activeNotifications.filter { it.id == id }.forEach { manager.cancel(it.tag, id) }
        }
        updateWork()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        requested?.let { key -> setEnabled(key, true) }
        requested = null
    }
    LedgerCard {
        for ((key, label) in choices) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = LocalLedgerColors.current.textPrimary)
                Switch(checked = key in enabled, onCheckedChange = {
                    if (it && Build.VERSION.SDK_INT >= 33 && !context.canNotify()) {
                        requested = key
                        request.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else setEnabled(key, it)
                })
            }
        }
        if ("enabled" in enabled) {
            ReminderPicker(timing, true) {
                timing = it ?: "oneDayBefore"
                prefs.edit().putString("timing", timing).apply()
                updateWork()
            }
        }
        if ("loans" in enabled || "daily" in enabled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Remind me around", Modifier.weight(1f), color = LocalLedgerColors.current.textSecondary)
                androidx.compose.material3.TextButton(onClick = {
                    android.app.TimePickerDialog(context, { _, hour, minute ->
                        minutes = hour * 60 + minute
                        prefs.edit().putInt("minute_of_day", minutes).apply()
                        updateWork()
                    }, minutes / 60, minutes % 60, android.text.format.DateFormat.is24HourFormat(context)).show()
                }) {
                    Text(android.text.format.DateFormat.getTimeFormat(context).format(
                        java.util.Date.from(LocalDate.now().atTime(minutes / 60, minutes % 60)
                            .atZone(java.time.ZoneId.systemDefault()).toInstant())))
                }
            }
        }
        if (denied) Text("Allow notifications in Android settings to receive reminders.", color = LocalLedgerColors.current.expense)
    }
}

internal fun formatReminderHour(hour24: Int): String {
    val h = hour24.coerceIn(0, 23)
    val suffix = if (h < 12) "AM" else "PM"
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return "$h12:00 $suffix"
}
