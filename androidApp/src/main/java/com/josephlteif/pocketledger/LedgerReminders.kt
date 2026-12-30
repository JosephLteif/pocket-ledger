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

internal fun LedgerScheduleEntity.isDue(today: LocalDate): Boolean =
    isEnabled && !LocalDate.of(nextYear, nextMonth, nextDay).isAfter(today)

private fun Context.reminderPrefs() = getSharedPreferences(REMINDERS, Context.MODE_PRIVATE)

private fun Context.canNotify(): Boolean =
    (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        getSystemService(NotificationManager::class.java).areNotificationsEnabled()

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = context.reminderPrefs()
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val preferredHour = prefs.getInt("reminder_hour", 9).coerceIn(7, 21)
        if (!prefs.getBoolean("enabled", false) || !context.canNotify() || now.hour !in preferredHour..21 ||
            prefs.getString("last_day", null) == today.toString()) return Result.success()

        val db = openLedgerDatabase(context)
        val due = try {
            db.ledger().schedules().any { it.isDue(today) }
        } catch (_: android.database.sqlite.SQLiteException) {
            return Result.retry()
        } finally {
            db.close()
        }
        if (!due || !prefs.getBoolean("enabled", false)) return Result.success()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(REMINDERS, "Scheduled transactions", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, REMINDERS)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Pocket Ledger")
            .setContentText("Scheduled transactions are ready to review.")
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
            prefs.edit().putString("last_day", today.toString()).apply()
        } catch (_: SecurityException) {
            // Permission can be revoked while reading the ledger.
        }
        return Result.success()
    }
}

@Composable
fun ReminderSettings() {
    val context = LocalContext.current
    val prefs = remember { context.reminderPrefs() }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var reminderHour by remember { mutableStateOf(prefs.getInt("reminder_hour", 9).coerceIn(7, 21)) }
    var denied by remember { mutableStateOf(enabled && !context.canNotify()) }
    fun setEnabled(value: Boolean) {
        denied = value && !context.canNotify()
        enabled = value && !denied
        prefs.edit().putBoolean("enabled", enabled).apply()
        val work = WorkManager.getInstance(context)
        if (enabled) {
            work.enqueueUniquePeriodicWork(REMINDERS, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.HOURS).build())
        } else {
            work.cancelUniqueWork(REMINDERS)
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { setEnabled(true) }
    LedgerCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Daily reminder for due items", Modifier.weight(1f), color = LocalLedgerColors.current.textPrimary)
            Switch(checked = enabled, onCheckedChange = {
                if (it && Build.VERSION.SDK_INT >= 33 && !context.canNotify()) {
                    request.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else setEnabled(it)
            })
        }
        if (enabled) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Reminder time", Modifier.weight(1f), color = LocalLedgerColors.current.textSecondary)
                androidx.compose.material3.TextButton(
                    enabled = reminderHour > 7,
                    onClick = {
                        reminderHour -= 1
                        prefs.edit().putInt("reminder_hour", reminderHour).apply()
                    },
                ) { Text("−") }
                Text(formatReminderHour(reminderHour), color = LocalLedgerColors.current.textPrimary)
                androidx.compose.material3.TextButton(
                    enabled = reminderHour < 21,
                    onClick = {
                        reminderHour += 1
                        prefs.edit().putInt("reminder_hour", reminderHour).apply()
                    },
                ) { Text("+") }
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
