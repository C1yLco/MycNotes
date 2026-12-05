package com.philkes.notallyx.utils

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.getSystemService
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.Reminder
import com.philkes.notallyx.data.model.nextNotification
import com.philkes.notallyx.presentation.activity.note.reminders.ReminderReceiver
import com.philkes.notallyx.presentation.format
import java.util.Date

private const val TAG = "ReminderExtensions"

fun Context.scheduleReminder(noteId: Long, reminder: Reminder, forceRepetition: Boolean = false) {
    val now = Date()
    val date = when {
        !forceRepetition && reminder.nextDue == null && reminder.repetition?.weekdays.isNullOrEmpty() &&
            !reminder.dateTime.before(now) -> reminder.dateTime
        reminder.repetition != null -> reminder.nextNotification(now)
        else -> null
    } ?: return
    Log.d(TAG, "scheduleReminder: noteId: $noteId reminderId: ${reminder.id} dateTime: ${date.format()}")
    scheduleReminder(noteId, reminder.id, date)
}

fun Context.pinAndScheduleReminders(notes: List<BaseNote>) {
    notes.forEach { note ->
        note.reminders.forEach { reminder -> scheduleReminder(note.id, reminder) }
        if (note.isPinnedToStatus) {
            PinnedNotificationManager.notify(this, note)
        }
    }
}

fun Context.cancelPinAndReminders(noteId: Long, reminders: List<Reminder>) {
    reminders.forEach { reminder -> cancelReminder(noteId, reminder.id) }
    PinnedNotificationManager.cancel(this, noteId)
}

fun Context.cancelPinAndReminders(notes: List<BaseNote>) {
    notes.forEach { note -> cancelPinAndReminders(note.id, note.reminders) }
}

@SuppressLint("ScheduleExactAlarm")
private fun Context.scheduleReminder(noteId: Long, reminderId: Long, dateTime: Date) {
    val pendingIntent = createReminderAlarmIntent(noteId, reminderId)
    val alarmManager = getSystemService<AlarmManager>()
    if (canScheduleAlarms()) {
        alarmManager?.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            dateTime.time,
            pendingIntent,
        )
    }
}

fun Array<StatusBarNotification>.noneExceptFor(noteId: Long, reminderId: Long) = none {
    ReminderReceiver.isReminderNotification(it.tag) &&
        !(it.tag == ReminderReceiver.reminderNotificationTag(noteId) && it.id == reminderId.toInt())
}

fun Context.cancelReminder(noteId: Long, reminderId: Long) {
    Log.d(TAG, "cancelReminder: noteId: $noteId reminderId: $reminderId")
    val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pendingIntent = createReminderAlarmIntent(noteId, reminderId)
    alarmManager.cancel(pendingIntent)
    pendingIntent.cancel()
    getSystemService<NotificationManager>()?.let { manager ->
        val notificationTag = ReminderReceiver.reminderNotificationTag(noteId)
        manager.cancel(notificationTag, reminderId.toInt())
        if (manager.activeNotifications.noneExceptFor(noteId, reminderId)) {
            Log.d(TAG, "cancelReminder: cancel reminder summary notification")
            manager.cancel(ReminderReceiver.SUMMARY_ID)
        }
    }
}

private fun Context.createReminderAlarmIntent(noteId: Long, reminderId: Long): PendingIntent {
    val intent = Intent(this, ReminderReceiver::class.java)
    intent.putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminderId)
    intent.putExtra(ReminderReceiver.EXTRA_NOTE_ID, noteId)
    val legacyRequestCode = (noteId.toString() + reminderId.toString()).toIntOrNull()
    if (legacyRequestCode == null) {
        intent.data = Uri.Builder().scheme("notallyx-reminder")
            .authority("alarm").appendPath(noteId.toString()).appendPath(reminderId.toString()).build()
    }
    return PendingIntent.getBroadcast(
        this,
        legacyRequestCode ?: 0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (legacyRequestCode == null) PendingIntent.FLAG_IMMUTABLE
             else PendingIntent.FLAG_MUTABLE),
    )
}

fun Context.canScheduleAlarms() =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService<AlarmManager>()?.canScheduleExactAlarms() == true
    } else true
