package my.edu.utar.uniride.data.remote

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.model.DriverSpot
import my.edu.utar.uniride.model.Message
import my.edu.utar.uniride.model.Ride

/**
 * A ride's chat and the driver's live location. Like [Store], it uses Supabase when the app has it and
 * this phone's SQLite otherwise. Only the driver and the riders booked on a ride can use either; the
 * database's security rules check that online (supabase/add_chat_and_location.sql).
 *
 * Results arrive on the main thread.
 */
object Live {
    private val main = Handler(Looper.getMainLooper())

    /** Longest message, as in the database. */
    const val MAX_MESSAGE = 500

    /** The driver can share from 30 minutes before the ride leaves until 4 hours after. */
    const val SHARE_FROM_MS = 30 * 60_000L
    const val SHARE_UNTIL_MS = 4 * 3_600_000L

    /** A shared spot older than this is not shown as live any more. */
    const val STALE_MS = 3 * 60_000L

    fun shareOpen(ride: Ride, now: Long = System.currentTimeMillis()): Boolean =
        now >= ride.departMs - SHARE_FROM_MS && now < ride.departMs + SHARE_UNTIL_MS

    fun shareOver(ride: Ride, now: Long = System.currentTimeMillis()): Boolean = now >= ride.departMs + SHARE_UNTIL_MS

    private fun <T> bg(work: () -> T, done: (T) -> Unit) {
        Thread {
            val result = work()
            main.post { done(result) }
        }.start()
    }

    private fun <T> safely(what: String, fallback: T, work: () -> T): T = try {
        work()
    } catch (e: Exception) {
        Log.w("UniRide", "Live $what failed", e)
        fallback
    }

    // ---------- chat ----------

    /** Messages after [afterId], or null when they could not be loaded. */
    fun messages(ctx: Context, rideId: Long, afterId: Long, done: (List<Message>?) -> Unit) {
        val app = ctx.applicationContext
        if (!Cloud.enabled) { done(Db(app).messages(rideId, afterId)); return }
        bg({
            safely<List<Message>?>("messages", null) {
                val db = Db(app)
                Cloud.messages(app, rideId, afterId).map { m ->
                    val sender = db.findRemote(m.getString("sender_id"))
                    Message(m.getLong("id"), sender, if (sender > 0) db.nameOf(sender) else "", m.getString("body"), m.getLong("created_ms"))
                }
            }
        }, done)
    }

    /** False when the message could not be sent. */
    fun send(ctx: Context, rideId: Long, uid: Long, body: String, done: (Boolean) -> Unit) {
        val text = body.trim().take(MAX_MESSAGE)
        if (text.isEmpty()) { done(false); return }
        val app = ctx.applicationContext
        if (!Cloud.enabled) { done(Db(app).sendMessage(rideId, uid, text)); return }
        bg({ safely("send", false) { Cloud.send(app, rideId, text); true } }, done)
    }

    // ---------- live location ----------

    /** Saves the driver's spot. Blocks, so it runs on the sharing service's own thread. */
    fun shareNow(ctx: Context, rideId: Long, lat: Double, lon: Double): Boolean {
        if (!Cloud.enabled) { Db(ctx).setLocation(rideId, lat, lon); return true }
        return safely("share", false) { Cloud.shareLocation(ctx, rideId, lat, lon); true }
    }

    /** Takes the driver's spot off, so riders stop seeing it. Blocks, so it runs on the sharing service's own thread. */
    fun stopNow(ctx: Context, rideId: Long) {
        if (!Cloud.enabled) { Db(ctx).clearLocation(rideId); return }
        safely("stop", Unit) { Cloud.stopSharing(ctx, rideId) }
    }

    /**
     * When the trip started (the driver confirmed the passengers were picked up) and ended (everyone arrived),
     * each 0 if not yet; null if unknown.
     */
    fun tripTimes(ctx: Context, rideId: Long, done: (Pair<Long, Long>?) -> Unit) {
        val app = ctx.applicationContext
        if (!Cloud.enabled) { done(Db(app).getRide(rideId)?.let { it.startedMs to it.endedMs } ?: (0L to 0L)); return }
        bg({ safely<Pair<Long, Long>?>("trip", null) { Cloud.tripTimes(app, rideId) } }, done)
    }

    /** The driver's last spot, or null when they are not sharing (or it could not be loaded). */
    fun where(ctx: Context, rideId: Long, done: (DriverSpot?) -> Unit) {
        val app = ctx.applicationContext
        if (!Cloud.enabled) { done(Db(app).location(rideId)); return }
        bg({
            safely<DriverSpot?>("where", null) {
                Cloud.location(app, rideId)?.let { DriverSpot(it.getDouble("lat"), it.getDouble("lon"), it.getLong("updated_ms")) }
            }
        }, done)
    }
}
