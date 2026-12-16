package app.odhod.reminders

import android.Manifest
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
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.core.model.LjubljanaTime
import app.odhod.data.user.DepartureReminderEntity
import java.time.Instant

object ReminderNotificationHelper {
    const val CHANNEL_ID: String = "odhod_reminders"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminder_notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.reminder_notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun postDepartureNotification(context: Context, reminder: DepartureReminderEntity) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val depTime = LjubljanaTime.formatTime24h(Instant.ofEpochSecond(reminder.departureEpochSec))
        val title = context.getString(
            R.string.reminder_notification_title,
            reminder.routeShortName,
            depTime,
        )
        val body = context.getString(
            R.string.reminder_notification_body,
            reminder.fromStationName,
            reminder.toStationName,
        )
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            reminder.id.toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                NOTIFICATION_ID_BASE + (reminder.id.toInt() and 0x0FFF),
                notification,
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    fun postInvalidatedNotification(context: Context, reminder: DepartureReminderEntity) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val depTime = LjubljanaTime.formatTime24h(Instant.ofEpochSecond(reminder.departureEpochSec))
        val title = context.getString(R.string.reminder_invalidated_title)
        val body = context.getString(
            R.string.reminder_invalidated_body,
            reminder.routeShortName,
            reminder.fromStationName,
            reminder.toStationName,
            depTime,
        )
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            INVALIDATED_ID_BASE + (reminder.id.toInt() and 0x0FFF),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                INVALIDATED_ID_BASE + (reminder.id.toInt() and 0x0FFF),
                notification,
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    fun postRescheduledNotification(
        context: Context,
        oldReminder: DepartureReminderEntity,
        newReminder: DepartureReminderEntity,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val oldTime = LjubljanaTime.formatTime24h(Instant.ofEpochSecond(oldReminder.departureEpochSec))
        val newTime = LjubljanaTime.formatTime24h(Instant.ofEpochSecond(newReminder.departureEpochSec))
        val title = context.getString(R.string.reminder_invalidated_title)
        val body = context.getString(
            R.string.reminder_rescheduled_body,
            newReminder.routeShortName,
            newReminder.fromStationName,
            newReminder.toStationName,
            oldTime,
            newTime,
        )
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            context,
            RESCHEDULED_ID_BASE + (newReminder.id.toInt() and 0x0FFF),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                RESCHEDULED_ID_BASE + (newReminder.id.toInt() and 0x0FFF),
                notification,
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    private const val NOTIFICATION_ID_BASE = 20_000
    private const val INVALIDATED_ID_BASE = 30_000
    private const val RESCHEDULED_ID_BASE = 35_000
}
