package my.edu.utar.uniride.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.remote.Cloud
import my.edu.utar.uniride.model.Car
import my.edu.utar.uniride.model.Contact
import my.edu.utar.uniride.model.Place
import my.edu.utar.uniride.service.LocationService
import my.edu.utar.uniride.service.Push

/**
 * Every change a screen makes goes through here. With Supabase set up ([Cloud.enabled]) the change is sent
 * to the online database first and this phone's SQLite copy is then refreshed from it, so all phones see
 * the same rides. Without it, the change is made in SQLite on this phone only, as before.
 *
 * Results always arrive on the main thread. Network work runs on a background thread.
 */
object Store {
    private val main = Handler(Looper.getMainLooper())

    /** Code for "could not reach Supabase" in [book] and [cancel] results. */
    const val OFFLINE = 99

    private fun <T> bg(work: () -> T, done: (T) -> Unit) {
        Thread {
            val result = work()
            main.post { done(result) }
        }.start()
    }

    /** Downloads the latest data into this phone's SQLite copy. */
    private fun pull(ctx: Context) = Db(ctx).applyCloud(Cloud.snapshot(ctx))

    /** Refreshes this phone's copy from Supabase. Reports false when offline (the last copy stays). */
    fun sync(ctx: Context, done: (Boolean) -> Unit = {}) {
        if (!Cloud.enabled) { done(true); return }
        val app = ctx.applicationContext
        bg({ attempt("sync") { pull(app) } }, done)
    }

    /** Like [sync] but waits for it, for background work. False when Supabase could not be reached. */
    fun syncNow(ctx: Context): Boolean = !Cloud.enabled || attempt("sync") { pull(ctx.applicationContext) }

    /** Pushes "the ride changed" to the other people on it. Without the notify-change function, they find out within 15 minutes. */
    private fun tell(ctx: Context, rideId: Long) = attempt("push") { Cloud.notifyChange(ctx, rideId) }

    /** The user's own change is already seen, so it does not alert them on this phone. */
    private fun quietly(ctx: Context, uid: Long) = attempt("seen") { my.edu.utar.uniride.service.CancelAlerts.markSeen(ctx, uid) }

    private fun attempt(what: String, work: () -> Unit): Boolean = try {
        work(); true
    } catch (e: Exception) {
        Log.w("UniRide", "Supabase $what failed", e)
        false
    }

    // ---------- accounts ----------

    /** [error] is 0 when it worked (then [userId] is the local id), or the message to show. */
    class Account(val error: Int, val userId: Long = -1L)

    /** True when the saved login still belongs to [localId] (always true without Supabase). */
    fun loggedIn(ctx: Context, localId: Long): Boolean =
        !Cloud.enabled || (Cloud.userId(ctx) != null && Db(ctx).remoteId(localId) == Cloud.userId(ctx))

    private fun localIdAfterLogin(ctx: Context, name: String, email: String): Long {
        val remote = Cloud.userId(ctx) ?: return -1L
        attempt("first sync") { pull(ctx) }
        val db = Db(ctx)
        return db.findRemote(remote).takeIf { it > 0 } ?: db.localUser(remote, name, email.trim().lowercase())
    }

    fun register(ctx: Context, name: String, email: String, password: String, done: (Account) -> Unit) {
        if (!Cloud.enabled) {
            val id = Db(ctx).register(name, email, password)
            done(if (id < 0) Account(R.string.err_email_exists) else Account(0, id))
            return
        }
        val app = ctx.applicationContext
        bg({
            try {
                when (Cloud.signUp(app, name, email, password)) {
                    Cloud.SignUp.SIGNED_IN -> Account(0, localIdAfterLogin(app, name.trim(), email))
                    Cloud.SignUp.CHECK_EMAIL -> Account(R.string.check_email)
                    Cloud.SignUp.EXISTS -> Account(R.string.err_email_exists)
                    Cloud.SignUp.BAD_EMAIL -> Account(R.string.err_email_domain)
                }
            } catch (e: Exception) {
                Log.w("UniRide", "Supabase sign-up failed", e)
                Account(R.string.err_cloud)
            }
        }, done)
    }

    fun login(ctx: Context, email: String, password: String, done: (Account) -> Unit) {
        if (!Cloud.enabled) {
            val user = Db(ctx).login(email, password)
            done(if (user == null) Account(R.string.err_login) else Account(0, user.id))
            return
        }
        val app = ctx.applicationContext
        bg({
            try {
                when (Cloud.signIn(app, email, password)) {
                    Cloud.SignIn.OK -> Account(0, localIdAfterLogin(app, email.substringBefore("@"), email))
                    Cloud.SignIn.WRONG -> Account(R.string.err_login)
                    Cloud.SignIn.CHECK_EMAIL -> Account(R.string.check_email)
                }
            } catch (e: Exception) {
                Log.w("UniRide", "Supabase login failed", e)
                Account(R.string.err_cloud)
            }
        }, done)
    }

    fun logout(ctx: Context) {
        val sharing = LocationService.sharing
        LocationService.stop(ctx)
        if (!Cloud.enabled) return
        val app = ctx.applicationContext
        // With the old login: take the driver's spot off (the service would be too late) and stop push
        // messages to this phone.
        val pushToken = Push.token(app)
        Cloud.signOut(app) { login ->
            if (sharing > 0) runCatching { Cloud.stopSharing(login, sharing) }
            if (pushToken != null) runCatching { Cloud.dropPushToken(login, pushToken) }
        }
    }

    /** Deletes the account (online first when there is a database), then this phone's copy. False if it could not. */
    fun deleteAccount(ctx: Context, uid: Long, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        bg({
            var ok = !Cloud.enabled
            if (Cloud.enabled) attempt("delete account") { ok = Cloud.deleteAccount(app) }
            if (ok) Db(app).deleteUser(uid)
            ok
        }, done)
    }

    // ---------- rides and bookings ----------

    /** The new ride's id, or -1 when it could not be saved online. */
    fun postRide(ctx: Context, uid: Long, origin: String, dest: String, departMs: Long, seats: Int, km: Double,
                 womenOnly: Boolean, from: Place?, to: Place?, done: (Long) -> Unit) {
        if (!Cloud.enabled) { done(Db(ctx).postRide(uid, origin, dest, departMs, seats, km, womenOnly, from, to)); return }
        val app = ctx.applicationContext
        bg({
            var id = -1L
            attempt("post") { id = Cloud.postRide(app, origin, dest, departMs, seats, km, womenOnly, from, to) }
            if (id > 0) attempt("sync") { pull(app) }
            id
        }, done)
    }

    /** The same codes as [Db.book], or [OFFLINE]. */
    fun book(ctx: Context, rideId: Long, uid: Long, done: (Int) -> Unit) {
        if (!Cloud.enabled) { done(Db(ctx).book(rideId, uid)); return }
        val app = ctx.applicationContext
        bg({
            var code = OFFLINE
            attempt("book") { code = Cloud.book(app, rideId) }
            if (code != OFFLINE) attempt("sync") { pull(app) }
            if (code == 0) { quietly(app, uid); tell(app, rideId) }
            code
        }, done)
    }

    /** A passenger cancels their seat, saying why. 0 cancelled, 1 not possible (the ride has left), or [OFFLINE]. */
    fun cancel(ctx: Context, rideId: Long, uid: Long, reason: String, done: (Int) -> Unit) {
        if (!Cloud.enabled) { done(if (Db(ctx).cancel(rideId, uid, reason)) 0 else 1); return }
        val app = ctx.applicationContext
        bg({
            var code = OFFLINE
            attempt("cancel") { code = if (Cloud.cancel(app, rideId, reason)) 0 else 1 }
            if (code == 0) tell(app, rideId)
            if (code != OFFLINE) attempt("sync") { pull(app) }
            code
        }, done)
    }

    /**
     * The driver cancels the whole ride, saying why. 0 cancelled, 1 not possible (it has left or was
     * already cancelled), 2 the online database has no cancel_ride yet (add_emergency_cancel.sql), or [OFFLINE].
     */
    fun cancelRide(ctx: Context, rideId: Long, uid: Long, reason: String, done: (Int) -> Unit) {
        if (!Cloud.enabled) { done(if (Db(ctx).cancelRide(rideId, uid, reason)) 0 else 1); return }
        val app = ctx.applicationContext
        bg({
            var code = OFFLINE
            try {
                code = if (Cloud.cancelRide(app, rideId, reason)) 0 else 1
            } catch (e: Cloud.Failure) {
                Log.w("UniRide", "Supabase cancel ride failed", e)
                if (e.says("cancel_ride")) code = 2
            } catch (e: Exception) {
                Log.w("UniRide", "Supabase cancel ride failed", e)
            }
            if (code == 0) tell(app, rideId)
            if (code != OFFLINE) attempt("sync") { pull(app) }
            code
        }, done)
    }

    /**
     * The driver confirms the passengers are in the car. 0 started, 1 not possible (not the time, cancelled or
     * already started), 2 the online database has no start_trip yet (add_start_trip.sql), or [OFFLINE].
     */
    /**
     * The driver ends the trip once everyone has arrived. 0 ended, 1 not possible (not started, cancelled or
     * already ended), 2 the online database has no end_trip yet (add_end_trip.sql), or [OFFLINE].
     */
    fun endTrip(ctx: Context, rideId: Long, uid: Long, done: (Int) -> Unit) {
        if (!Cloud.enabled) { done(if (Db(ctx).endTrip(rideId, uid)) 0 else 1); return }
        val app = ctx.applicationContext
        bg({
            var code = OFFLINE
            try {
                code = if (Cloud.endTrip(app, rideId)) 0 else 1
            } catch (e: Cloud.Failure) {
                Log.w("UniRide", "Supabase end trip failed", e)
                if (e.says("end_trip")) code = 2
            } catch (e: Exception) {
                Log.w("UniRide", "Supabase end trip failed", e)
            }
            if (code != OFFLINE) attempt("sync") { pull(app) }
            code
        }, done)
    }

    fun startTrip(ctx: Context, rideId: Long, uid: Long, done: (Int) -> Unit) {
        if (!Cloud.enabled) { done(if (Db(ctx).startTrip(rideId, uid)) 0 else 1); return }
        val app = ctx.applicationContext
        bg({
            var code = OFFLINE
            try {
                code = if (Cloud.startTrip(app, rideId)) 0 else 1
            } catch (e: Cloud.Failure) {
                Log.w("UniRide", "Supabase start trip failed", e)
                if (e.says("start_trip")) code = 2
            } catch (e: Exception) {
                Log.w("UniRide", "Supabase start trip failed", e)
            }
            if (code != OFFLINE) attempt("sync") { pull(app) }
            code
        }, done)
    }

    // ---------- ride requests ----------

    /** The new request's id, or -1 when it could not be saved online. */
    fun postRequest(ctx: Context, uid: Long, origin: String, dest: String, departMs: Long, km: Double,
                    from: Place?, to: Place?, done: (Long) -> Unit) {
        if (!Cloud.enabled) { done(Db(ctx).postRequest(uid, origin, dest, departMs, km, from, to)); return }
        val app = ctx.applicationContext
        bg({
            var id = -1L
            attempt("request") { id = Cloud.postRequest(app, origin, dest, departMs, km, from, to) }
            if (id > 0) attempt("sync") { pull(app) }
            id
        }, done)
    }

    /** 0 cancelled, 1 no longer open, or [OFFLINE]. */
    fun cancelRequest(ctx: Context, id: Long, uid: Long, done: (Int) -> Unit) {
        if (!Cloud.enabled) { done(if (Db(ctx).cancelRequest(id, uid)) 0 else 1); return }
        val app = ctx.applicationContext
        bg({
            var code = OFFLINE
            attempt("cancel request") { code = if (Cloud.cancelRequest(app, id)) 0 else 1 }
            if (code != OFFLINE) attempt("sync") { pull(app) }
            code
        }, done)
    }

    /** The new ride's id, the negative codes of [Db.acceptRequest], or -[OFFLINE]. */
    fun acceptRequest(ctx: Context, id: Long, uid: Long, seatsOffered: Int, done: (Long) -> Unit) {
        if (!Cloud.enabled) { done(Db(ctx).acceptRequest(id, uid, seatsOffered)); return }
        val app = ctx.applicationContext
        bg({
            var result = -OFFLINE.toLong()
            attempt("accept") { result = Cloud.acceptRequest(app, id, seatsOffered) }
            if (result != -OFFLINE.toLong()) attempt("sync") { pull(app) }
            if (result > 0) { quietly(app, uid); tell(app, result) }
            result
        }, done)
    }

    // ---------- ratings, reports, blocks and my info ----------

    /** Runs [local] without Supabase, or [online] then a refresh; [done] gets false when it could not be saved. */
    private fun change(ctx: Context, what: String, local: (Db) -> Unit, online: (Context) -> Unit, done: (Boolean) -> Unit) {
        if (!Cloud.enabled) { local(Db(ctx)); done(true); return }
        val app = ctx.applicationContext
        bg({
            val ok = attempt(what) { online(app) }
            if (ok) attempt("sync") { pull(app) }
            ok
        }, done)
    }

    private fun remote(ctx: Context, localId: Long): String =
        Db(ctx).remoteId(localId) ?: throw IllegalStateException("No online account for user $localId")

    fun rate(ctx: Context, rideId: Long, uid: Long, driverId: Long, stars: Int, tags: Collection<String>, comment: String,
             done: (Boolean) -> Unit) = change(ctx, "rate",
        { it.rate(rideId, uid, driverId, stars, tags, comment) },
        { Cloud.rate(it, rideId, remote(it, driverId), stars, tags, comment) }, done)

    fun report(ctx: Context, rideId: Long, uid: Long, driverId: Long, reason: String, done: (Boolean) -> Unit) =
        change(ctx, "report", { it.report(rideId, uid, driverId, reason) },
            { Cloud.report(it, rideId, remote(it, driverId), reason) }, done)

    fun block(ctx: Context, uid: Long, driverId: Long, done: (Boolean) -> Unit) =
        change(ctx, "block", { it.block(uid, driverId) }, { Cloud.block(it, remote(it, driverId)) }, done)

    fun unblock(ctx: Context, uid: Long, driverId: Long, done: (Boolean) -> Unit) =
        change(ctx, "unblock", { it.unblock(uid, driverId) }, { Cloud.unblock(it, remote(it, driverId)) }, done)

    fun saveInfo(ctx: Context, uid: Long, contact: Contact, car: Car, done: (Boolean) -> Unit) =
        change(ctx, "save info", { it.saveContact(uid, contact); it.saveCar(uid, car) },
            { Cloud.saveInfo(it, contact, car) }, done)
}
