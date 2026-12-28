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
import android.view.View
import android.widget.RemoteViews
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Cloud
import my.edu.utar.uniride.logic.Feed
import my.edu.utar.uniride.logic.FeedItem
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.logic.SavedSearches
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

    /** What gets an alert: a cancel, a passenger leaving, a new passenger, or a seat someone else booked for you (an accepted request). */
    private val KINDS = setOf(FeedItem.RIDE_CANCELLED, FeedItem.RIDER_LEFT, FeedItem.RIDER_JOINED, FeedItem.MY_BOOKING)

    /** Marks what is there now as seen, after the user's own change, so their own booking does not alert them. */
    fun markSeen(ctx: Context, uid: Long) = alertNew(ctx, uid, quiet = true)

    private fun key(i: FeedItem) = "${i.kind}:${i.rideId}:${i.timeMs}"

    /** Posts the changes not alerted before. */
    fun alertNew(ctx: Context, uid: Long, now: Long = System.currentTimeMillis(), quiet: Boolean = false) {
        val db = Db(ctx)
        val items = db.feedEvents(uid).filter { it.kind in KINDS }
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seenKey = "seen_$uid"
        val first = !p.contains(seenKey)
        val seen = p.getStringSet(seenKey, emptySet())!!.toMutableSet()
        for (item in items) {
            // The first time (a new phone or log-in), only alert on the last hour's changes.
            if (!seen.add(key(item)) || quiet || (first && now - item.timeMs > HOUR)) continue
            val ride = db.getRide(item.rideId) ?: continue
            if (item.kind == FeedItem.RIDE_CANCELLED) Reminders.cancel(ctx, ride.id)
            if (ride.departMs <= now) continue
            if (item.kind == FeedItem.RIDE_CANCELLED || item.kind == FeedItem.RIDER_LEFT) post(ctx, item, ride, now)
            else postNews(ctx, item, now)
        }
        // New rides on a route the user asked to hear about.
        for ((saved, rides) in SavedSearches.newMatches(ctx, uid)) if (!quiet) postMatch(ctx, saved, rides)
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
     * Posts the alert in the style of the My Trips ride tickets (no card, in the app's Jakarta font): a status tag (rose for a cancelled
     * ride, amber for a passenger who left), the route and the time it was leaving, who made the change, and
     * buttons to find another ride or open this one.
     */
    private fun post(ctx: Context, item: FeedItem, ride: Ride, now: Long) {
        if (!Reminders.canNotify(ctx)) return
        ensureChannel(ctx)
        val (title, line) = Feed.texts(ctx, item, now)
        val cancelled = item.kind == FeedItem.RIDE_CANCELLED
        val reason = Rules.cancelText(ctx, item.comment)
        val time = Rules.localDate("jmm", ride.departMs)
        val loc = java.util.Locale.getDefault()
        val initials = item.who.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
            .joinToString("") { it.take(1) }.uppercase(loc)
        val tag = ctx.getString(if (cancelled) R.string.notify_tag_cancelled else R.string.notify_tag_left, reason.uppercase(loc))
        val id = 100_000 + item.rideId.toInt()

        // A small ticket in the list, and the full ride ticket when pulled down. Its colours come from
        // values/ and values-night/, so it is dark text in light mode and light text in dark mode.
        val small = RemoteViews(ctx.packageName, R.layout.notify_ticket_small).apply {
            setInt(R.id.n_dot, "setBackgroundResource", if (cancelled) R.drawable.notify_dot_rose else R.drawable.notify_dot_amber)
            setTextViewText(R.id.n_title, title)
            setTextViewText(R.id.n_sub, "$reason · ${item.origin} → ${item.dest}")
            setTextViewText(R.id.n_time, time)
        }
        val big = RemoteViews(ctx.packageName, R.layout.notify_ticket_big).apply {
            // Two tags with their own colours (rose or amber), so both follow the phone's light or dark mode.
            val shown = if (cancelled) R.id.n_tag else R.id.n_tag_left
            setTextViewText(shown, "●  $tag")
            setViewVisibility(R.id.n_tag, if (cancelled) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.n_tag_left, if (cancelled) View.GONE else View.VISIBLE)
            setTextViewText(R.id.n_day, Rules.localDate("EEEdMMM", ride.departMs).uppercase(loc))
            setTextViewText(R.id.n_from, item.origin)
            setTextViewText(R.id.n_to, item.dest)
            setTextViewText(R.id.n_time, time)
            setTextViewText(R.id.n_was, ctx.getString(R.string.notify_was_leaving))
            setTextViewText(R.id.n_avatar, initials)
            setTextViewText(R.id.n_who, item.who.trim())
            setTextViewText(R.id.n_note, ctx.getString(if (cancelled) R.string.notify_cancel_body else R.string.notify_left_body))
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

    /** A plain alert for good news: a passenger joined the user's ride, or a driver accepted the user's request. */
    private fun postNews(ctx: Context, item: FeedItem, now: Long) {
        if (!Reminders.canNotify(ctx)) return
        ensureChannel(ctx)
        val (title, line) = Feed.texts(ctx, item, now)
        val id = 200_000 + item.rideId.toInt()
        val home = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val open = PendingIntent.getActivities(
            ctx, id,
            arrayOf(home, Intent(ctx, RideDetailActivity::class.java).putExtra("ride_id", item.rideId)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.emerald))
            .setContentTitle(title)
            .setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(line))
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_trips),
                ctx.getString(R.string.notify_view), open).build())
        ctx.getSystemService(NotificationManager::class.java)?.notify(id, n.build())
    }

    /** "2 new rides: Westlake → UTAR", opening the first one. */
    private fun postMatch(ctx: Context, saved: SavedSearches.Saved, rides: List<Ride>) {
        if (!Reminders.canNotify(ctx)) return
        ensureChannel(ctx)
        val first = rides.minByOrNull { it.departMs } ?: return
        val route = listOf(saved.from, saved.to).filter { it.isNotBlank() }.joinToString(" → ")
        val title = ctx.resources.getQuantityString(R.plurals.saved_new_rides, rides.size, rides.size, route)
        val line = ctx.getString(R.string.saved_first, first.driverName, Rules.localDate("EEEdMMM", first.departMs) + " " +
            Rules.localDate("jmm", first.departMs), Rules.rm(first.rateCents))
        val id = 300_000 + (route.hashCode() and 0xFFFF)
        val home = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val open = PendingIntent.getActivities(ctx, id,
            arrayOf(home, Intent(ctx, RideDetailActivity::class.java).putExtra("ride_id", first.id)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.emerald))
            .setContentTitle(title)
            .setContentText(line)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setContentIntent(open)
            .setAutoCancel(true)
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
