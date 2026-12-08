package my.edu.utar.uniride.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.widget.RemoteViews
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Cloud
import my.edu.utar.uniride.logic.Feed
import my.edu.utar.uniride.logic.FeedItem
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.ui.main.MainActivity
import my.edu.utar.uniride.ui.ride.RideDetailActivity

/**
 * Tells the user on the phone, not only in the bell, when a ride they are on changes:
 * the driver cancelled a ride they booked, or a passenger left a ride they drive.
 * The check runs before each reminder, every 15 minutes in the background, and when a push arrives.
 */
object CancelAlerts {
    private const val CHANNEL = "ride_changes"
    private const val PREFS = "cancel_alerts"
    private const val JOB_ID = 4201
    private const val EVERY_MS = 15 * 60_000L
    private const val HOUR = 3_600_000L

    /**
     * Fetches the latest data and posts an alert for each new change. Blocks, so call it off the main thread.
     * Returns false when Supabase could not be reached (the last copy is still checked).
     */
    @Synchronized
    fun checkNow(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val uid = Session.userId(app)
        if (uid < 0 || Session.isGuest(app)) return true
        val ok = !Cloud.enabled || (Store.loggedIn(app, uid) && Store.syncNow(app))
        alertNew(app, uid)
        return ok
    }

    private fun key(i: FeedItem) = "${i.kind}:${i.rideId}:${i.timeMs}"

    /** Posts the changes not alerted before. */
    fun alertNew(ctx: Context, uid: Long, now: Long = System.currentTimeMillis()) {
        val db = Db(ctx)
        val items = db.feedEvents(uid).filter { it.kind == FeedItem.RIDE_CANCELLED || it.kind == FeedItem.RIDER_LEFT }
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seenKey = "seen_$uid"
        val first = !p.contains(seenKey)
        val seen = p.getStringSet(seenKey, emptySet())!!.toMutableSet()
        for (item in items) {
            // The first time (a new phone or log-in), only alert on the last hour's changes.
            if (!seen.add(key(item)) || (first && now - item.timeMs > HOUR)) continue
            val ride = db.getRide(item.rideId) ?: continue
            if (item.kind == FeedItem.RIDE_CANCELLED) Reminders.cancel(ctx, ride.id)
            if (ride.departMs > now) post(ctx, item, ride, now)
        }
        // Keep only what can still show up, so the list does not grow forever.
        val live = items.map { key(it) }.toSet()
        p.edit().putStringSet(seenKey, seen.filter { it in live }.toSet()).apply()
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(NotificationChannel(
            CHANNEL, ctx.getString(R.string.channel_changes), NotificationManager.IMPORTANCE_HIGH
        ).apply { description = ctx.getString(R.string.channel_changes_desc) })
    }

    /**
     * Posts the alert as a UniRide card: a coloured badge and tag (rose for a cancelled ride, amber for a
     * passenger who left), the route, when it was meant to leave, and buttons to find another ride or open it.
     */
    private fun post(ctx: Context, item: FeedItem, ride: Ride, now: Long) {
        if (!Reminders.canNotify(ctx)) return
        ensureChannel(ctx)
        val (title, line) = Feed.texts(ctx, item, now)
        val cancelled = item.kind == FeedItem.RIDE_CANCELLED
        val reason = Rules.cancelText(ctx, item.comment)
        val whenText = Rules.whenText(ride.departMs)
        val route = item.origin + " → " + item.dest
        val first = item.who.trim().split(" ").firstOrNull() ?: item.who
        val body = ctx.getString(if (cancelled) R.string.notify_cancel_body else R.string.notify_left_body, first)
        val accent = if (cancelled) 0xFFB0285A.toInt() else 0xFF9A5B00.toInt()
        val badge = if (cancelled) R.drawable.notify_badge_rose else R.drawable.notify_badge_amber
        val id = 100_000 + item.rideId.toInt()

        val small = RemoteViews(ctx.packageName, R.layout.notify_change_small).apply {
            setInt(R.id.n_badge, "setBackgroundResource", badge)
            setInt(R.id.n_badge, "setColorFilter", accent)
            setTextViewText(R.id.n_title, title)
            setTextViewText(R.id.n_sub, "$reason · $whenText")
        }
        val big = RemoteViews(ctx.packageName, R.layout.notify_change_big).apply {
            setInt(R.id.n_badge, "setBackgroundResource", badge)
            setInt(R.id.n_badge, "setColorFilter", accent)
            setTextViewText(R.id.n_tag, ctx.getString(if (cancelled) R.string.notify_tag_cancelled else R.string.notify_tag_left, reason))
            setInt(R.id.n_tag, "setBackgroundResource", if (cancelled) R.drawable.notify_pill_rose else R.drawable.notify_pill_amber)
            setTextColor(R.id.n_tag, accent)
            setTextViewText(R.id.n_route, route)
            setTextViewText(R.id.n_when, whenText)
            setTextViewText(R.id.n_body, body)
        }

        val home = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val open = PendingIntent.getActivities(
            ctx, id,
            arrayOf(home, Intent(ctx, RideDetailActivity::class.java).putExtra("ride_id", item.rideId)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.emerald))
            // Title and text also stay as plain text, for the lock screen, watches and screen readers.
            .setContentTitle(title)
            .setContentText(line)
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(open)
            .setAutoCancel(true)
        if (cancelled) {
            val find = PendingIntent.getActivity(ctx, id + 1, Intent(home).putExtra("tab", 0),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            n.addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_search),
                ctx.getString(R.string.notify_find), find).build())
        }
        n.addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_trips),
            ctx.getString(R.string.notify_view), open).build())
        ctx.getSystemService(NotificationManager::class.java)?.notify(id, n.build())
    }

    /** Starts the 15-minute background check (only with Supabase, where other phones can change rides). */
    fun start(ctx: Context) {
        if (!Cloud.enabled) return
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_ID) != null) return
        js.schedule(JobInfo.Builder(JOB_ID, ComponentName(ctx, CancelCheckJob::class.java))
            .setPeriodic(EVERY_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build())
    }

    fun stop(ctx: Context) {
        ctx.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }
}

/** The background check. Android runs it about every 15 minutes when there is internet. */
class CancelCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            val ok = runCatching { CancelAlerts.checkNow(applicationContext) }.getOrDefault(false)
            jobFinished(params, !ok)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
