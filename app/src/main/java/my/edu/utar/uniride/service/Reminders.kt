package my.edu.utar.uniride.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.ui.main.MainActivity
import my.edu.utar.uniride.ui.ride.RideDetailActivity

/**
 * Ride reminders: a local notification some minutes before each ride the user booked or drives.
 * Alarms use a one-minute window, so no exact-alarm permission is needed.
 */
object Reminders {
    private const val CHANNEL = "ride_reminders"
    private const val PREFS = "settings"
    private const val KEY_LEAD = "remind_min"
    const val EXTRA_RIDE = "ride_id"

    /** Choices for "remind me before": off, 15 min, 30 min, 1 h. */
    val LEADS = intArrayOf(0, 15, 30, 60)

    fun leadMinutes(ctx: Context): Int = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LEAD, 30)

    fun setLead(ctx: Context, minutes: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LEAD, minutes).apply()
        rescheduleAll(ctx)
    }

    /** Android 13+ asks before an app may post notifications. */
    fun canNotify(ctx: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Asks for the notification permission once, the first time it matters (after a booking or a post). */
    fun askOnce(activity: android.app.Activity) {
        if (canNotify(activity) || leadMinutes(activity) == 0) return
        val p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean("asked_notify", false)) return
        p.edit().putBoolean("asked_notify", true).apply()
        if (Build.VERSION.SDK_INT >= 33) activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    /** Asks for the notification permission once after logging in, so seat and ride alerts show outside the app. */
    fun askAtStart(activity: android.app.Activity) {
        if (canNotify(activity)) return
        val p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean("asked_notify_start", false)) return
        p.edit().putBoolean("asked_notify_start", true).apply()
        if (Build.VERSION.SDK_INT >= 33) activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
    }

    private fun pending(ctx: Context, rideId: Long, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            ctx, rideId.toInt(),
            Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_RIDE, rideId),
            flags or PendingIntent.FLAG_IMMUTABLE
        )

    /** When the reminder for [departMs] should fire, or null if it is off or already past. */
    fun fireAt(departMs: Long, leadMin: Int, now: Long = System.currentTimeMillis()): Long? {
        if (leadMin <= 0) return null
        val at = departMs - leadMin * 60_000L
        return if (at > now) at else null
    }

    fun schedule(ctx: Context, ride: Ride) {
        val at = fireAt(ride.departMs, leadMinutes(ctx)) ?: return cancel(ctx, ride.id)
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.setWindow(AlarmManager.RTC_WAKEUP, at, 60_000L, pending(ctx, ride.id, PendingIntent.FLAG_UPDATE_CURRENT)!!)
    }

    fun cancel(ctx: Context, rideId: Long) {
        val pi = pending(ctx, rideId, PendingIntent.FLAG_NO_CREATE) ?: return
        ctx.getSystemService(AlarmManager::class.java)?.cancel(pi)
        pi.cancel()
    }

    /** The upcoming rides the user is on: seats they booked and rides they drive. */
    fun upcoming(db: Db, uid: Long, now: Long = System.currentTimeMillis()): List<Ride> =
        (db.myBookings(uid) + db.myPosts(uid)).filter { it.departMs > now && !it.cancelled }.distinctBy { it.id }

    /** Sets every reminder again, e.g. after log-in, a reboot or a new lead time. */
    fun rescheduleAll(ctx: Context) {
        val uid = Session.userId(ctx)
        if (uid < 0) return
        for (r in upcoming(Db(ctx), uid)) schedule(ctx, r)
    }

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(NotificationChannel(
            CHANNEL, ctx.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH
        ).apply { description = ctx.getString(R.string.channel_reminders_desc) })
    }

    /** Posts the reminder for [ride]. Tapping it opens the ride, with the app behind it for Back. */
    fun notify(ctx: Context, ride: Ride, uid: Long) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val mins = ((ride.departMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1).toInt()
        val driving = ride.driverId == uid
        val title = if (driving) ctx.getString(R.string.remind_title_driver, ride.dest, mins)
                    else ctx.getString(R.string.remind_title_rider, ride.dest, mins)
        val car = Db(ctx).getCar(ride.driverId)
        val body = buildString {
            append(ride.origin).append(" → ").append(ride.dest)
            if (!driving) {
                append(" · ").append(ride.driverName)
                if (car.isSet) append(" · ").append(car.describe())
            }
        }
        val open = PendingIntent.getActivities(
            ctx, ride.id.toInt(),
            arrayOf(
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                Intent(ctx, RideDetailActivity::class.java).putExtra("ride_id", ride.id)
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.emerald))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setWhen(ride.departMs)
            .setShowWhen(true)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java)?.notify(ride.id.toInt(), n)
    }
}

/** Fires a ride reminder, if the user is still on that ride and it has not left yet. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val uid = Session.userId(ctx)
        if (uid < 0) return
        val rideId = intent.getLongExtra(Reminders.EXTRA_RIDE, -1)
        val app = ctx.applicationContext
        // First fetch the latest data, so a ride cancelled on another phone gets no reminder
        // (the user gets the "cancelled" alert instead).
        val result = goAsync()
        Thread {
            try {
                runCatching { CancelAlerts.checkNow(app) }
                val db = Db(app)
                val ride = db.getRide(rideId) ?: return@Thread
                val onIt = ride.driverId == uid || db.activeBookingId(ride.id, uid) != 0L
                if (onIt && !ride.cancelled && ride.departMs > System.currentTimeMillis()) Reminders.notify(app, ride, uid)
            } finally {
                result.finish()
            }
        }.start()
    }
}

/** Alarms are cleared when the phone restarts, so set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Reminders.rescheduleAll(ctx)
            if (Session.userId(ctx) >= 0 && !Session.isGuest(ctx)) CancelAlerts.start(ctx)
        }
    }
}
