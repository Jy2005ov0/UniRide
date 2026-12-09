package my.edu.utar.uniride.data.remote

import android.content.Context
import my.edu.utar.uniride.BuildConfig
import my.edu.utar.uniride.logic.Reviews
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Car
import my.edu.utar.uniride.model.Contact
import my.edu.utar.uniride.model.Place
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Everything the phone downloads from Supabase in one refresh. */
class CloudSnapshot(
    val drivers: List<JSONObject>,
    val me: JSONObject?,
    val rides: List<JSONObject>,
    val bookings: List<JSONObject>,
    val ratings: List<JSONObject>,
    val reports: List<JSONObject>,
    val blocks: List<JSONObject>,
    val requests: List<JSONObject>
)

/**
 * REST client for the app's Supabase project: Auth (/auth/v1) for accounts and PostgREST (/rest/v1) for the
 * tables in supabase/schema.sql. Every call blocks, so it must run off the main thread (see [Store]).
 */
object Cloud {
    /** Supabase is used only when the build has a project URL and key (gradle.properties). */
    val enabled: Boolean get() = BuildConfig.SUPABASE_URL.isNotEmpty() && BuildConfig.SUPABASE_KEY.isNotEmpty()

    /** An error answer from Supabase, with its HTTP status and body. */
    class Failure(val status: Int, val body: String) : Exception("HTTP $status: $body") {
        fun says(vararg words: String) = words.any { body.contains(it, ignoreCase = true) }
    }

    private const val PREFS = "cloud"

    // ---------- HTTP ----------

    private fun call(method: String, path: String, body: Any? = null, token: String? = null, prefer: String? = null): String {
        val conn = URL(BuildConfig.SUPABASE_URL + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.requestMethod = method
        conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        // A logged-in call carries the user's token. Without one, the apikey header alone is enough; the newer
        // sb_publishable_ keys are not JWTs and must not be sent as a Bearer token.
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        else if (BuildConfig.SUPABASE_KEY.startsWith("eyJ")) conn.setRequestProperty("Authorization", "Bearer " + BuildConfig.SUPABASE_KEY)
        conn.setRequestProperty("Accept", "application/json")
        if (prefer != null) conn.setRequestProperty("Prefer", prefer)
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = conn.responseCode
            val stream = if (status < 400) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status >= 400) throw Failure(status, text)
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun list(text: String): List<JSONObject> {
        val a = JSONArray(text.ifBlank { "[]" })
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ---------- accounts (Supabase Auth) ----------

    /** The logged-in account's Supabase id, or null. */
    fun userId(ctx: Context): String? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("user", null)

    private fun save(ctx: Context, json: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("access", json.getString("access_token"))
            .putString("refresh", json.getString("refresh_token"))
            .putLong("expires_at", System.currentTimeMillis() / 1000 + json.optLong("expires_in", 3600))
            .putString("user", json.getJSONObject("user").getString("id"))
            .apply()
    }

    /**
     * Logs out on this phone at once. Online, [first] still runs with the old login (e.g. to take the driver's
     * spot off), then the login is ended. The next user can log in straight away.
     */
    fun signOut(ctx: Context, first: (token: String) -> Unit = {}) {
        val token = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("access", null)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        if (token != null) Thread {
            runCatching { first(token) }
            runCatching { call("POST", "/auth/v1/logout", JSONObject(), token) }
        }.start()
    }

    enum class SignUp { SIGNED_IN, CHECK_EMAIL, EXISTS, BAD_EMAIL }

    /** Creates the account. With email confirmation on in Supabase, the user must open the link before logging in. */
    fun signUp(ctx: Context, name: String, email: String, password: String): SignUp {
        val body = JSONObject().put("email", email.trim().lowercase()).put("password", password)
            .put("data", JSONObject().put("name", name.trim()))
        val json = try {
            JSONObject(call("POST", "/auth/v1/signup", body))
        } catch (e: Failure) {
            return when {
                e.says("already registered", "user_already_exists", "already been registered") -> SignUp.EXISTS
                e.says("UTAR email", "Database error saving new user", "email_address_invalid") -> SignUp.BAD_EMAIL
                else -> throw e
            }
        }
        if (json.has("access_token")) {
            save(ctx, json)
            return SignUp.SIGNED_IN
        }
        // With confirmation on, Supabase also answers this way for an email that is already registered.
        val identities = json.optJSONArray("identities") ?: json.optJSONObject("user")?.optJSONArray("identities")
        if (identities != null && identities.length() == 0) return SignUp.EXISTS
        return SignUp.CHECK_EMAIL
    }

    enum class SignIn { OK, WRONG, CHECK_EMAIL }

    fun signIn(ctx: Context, email: String, password: String): SignIn {
        val body = JSONObject().put("email", email.trim().lowercase()).put("password", password)
        return try {
            save(ctx, JSONObject(call("POST", "/auth/v1/token?grant_type=password", body)))
            SignIn.OK
        } catch (e: Failure) {
            when {
                e.says("email_not_confirmed", "Email not confirmed") -> SignIn.CHECK_EMAIL
                e.status == 400 || e.status == 401 -> SignIn.WRONG
                else -> throw e
            }
        }
    }

    /** A valid access token for the logged-in account (refreshed when it is about to run out), or null. */
    private fun token(ctx: Context): String? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val access = p.getString("access", null) ?: return null
        if (p.getLong("expires_at", 0) - 60 > System.currentTimeMillis() / 1000) return access
        val refresh = p.getString("refresh", null) ?: return null
        return try {
            val json = JSONObject(call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh)))
            save(ctx, json)
            json.getString("access_token")
        } catch (e: Failure) {
            if (e.status in 400..499) p.edit().clear().apply()  // the login ran out: log in again
            throw e
        }
    }

    private fun mustToken(ctx: Context): String = token(ctx) ?: throw Failure(401, "Not logged in")

    // ---------- reading ----------

    /** Downloads what this user may see. A guest (no login) gets rides, ratings and driver names. */
    fun snapshot(ctx: Context): CloudSnapshot {
        val t = token(ctx)
        val me = userId(ctx)
        fun get(q: String) = list(call("GET", "/rest/v1/$q", token = t))
        return CloudSnapshot(
            drivers = get("drivers?select=*"),
            me = if (t != null && me != null) get("profiles?select=*&id=eq.$me").firstOrNull() else null,
            rides = get("rides?select=*&order=id"),
            bookings = if (t != null) get("bookings?select=*&order=id") else emptyList(),
            ratings = get("ratings?select=*&order=id"),
            reports = if (t != null) get("reports?select=*&order=id") else emptyList(),
            blocks = if (t != null) get("blocks?select=*") else emptyList(),
            requests = if (t != null) get("requests?select=*&order=id") else emptyList()
        )
    }

    // ---------- writing ----------

    /** Adds the map spots to a new row. */
    private fun JSONObject.spots(from: Place?, to: Place?): JSONObject {
        if (from != null) put("o_lat", from.lat).put("o_lon", from.lon)
        if (to != null) put("d_lat", to.lat).put("d_lon", to.lon)
        return this
    }

    /** Inserts a row and returns its id. A project made before map spots existed has no such columns: retry without them. */
    private fun insert(ctx: Context, table: String, body: JSONObject): Long {
        val token = mustToken(ctx)
        return try {
            list(call("POST", "/rest/v1/$table", body, token, "return=representation")).first().getLong("id")
        } catch (e: Failure) {
            if (!e.says("o_lat", "o_lon", "d_lat", "d_lon")) throw e
            for (col in listOf("o_lat", "o_lon", "d_lat", "d_lon")) body.remove(col)
            list(call("POST", "/rest/v1/$table", body, token, "return=representation")).first().getLong("id")
        }
    }

    /** Posts a ride and returns its id. */
    fun postRide(ctx: Context, origin: String, dest: String, departMs: Long, seats: Int, km: Double, womenOnly: Boolean,
                 from: Place? = null, to: Place? = null): Long {
        val body = JSONObject().put("driver_id", userId(ctx)).put("origin", origin).put("dest", dest)
            .put("depart_ms", departMs).put("seats_total", seats).put("seats_left", seats).put("km", km)
            .put("rate_cents", Rules.rateCents(km, seats)).put("type", Rules.typeFor(km)).put("women_only", womenOnly)
            .spots(from, to)
        return insert(ctx, "rides", body)
    }

    /** Posts "I need a ride" and returns its id. */
    fun postRequest(ctx: Context, origin: String, dest: String, departMs: Long, km: Double,
                    from: Place? = null, to: Place? = null): Long {
        val body = JSONObject().put("rider_id", userId(ctx)).put("origin", origin).put("dest", dest)
            .put("depart_ms", departMs).put("km", km).put("status", "OPEN").put("created_ms", System.currentTimeMillis())
            .spots(from, to)
        return insert(ctx, "requests", body)
    }

    /** True when the request was still open and is now cancelled. */
    fun cancelRequest(ctx: Context, id: Long): Boolean =
        list(call("PATCH", "/rest/v1/requests?id=eq.$id&status=eq.OPEN", JSONObject().put("status", "CANCELLED"),
            mustToken(ctx), "return=representation")).isNotEmpty()

    /** The new ride's id, or -1 taken or cancelled, -2 own request, -3 already left (as [Db.acceptRequest]). */
    fun acceptRequest(ctx: Context, id: Long, seatsOffered: Int): Long =
        call("POST", "/rest/v1/rpc/accept_request", JSONObject().put("p_request", id).put("p_seats", seatsOffered),
            mustToken(ctx)).trim().toLong()

    /** 0 booked, 1 full, 2 already booked, 3 own ride, 4 not found, 5 driver blocked, 6 already left (as [Db.book]). */
    fun book(ctx: Context, rideId: Long): Int =
        call("POST", "/rest/v1/rpc/book_seat", JSONObject().put("p_ride", rideId), mustToken(ctx)).trim().toInt()

    /** Deletes the logged-in account online, with everything it made (delete_my_account). */
    fun deleteAccount(ctx: Context): Boolean =
        call("POST", "/rest/v1/rpc/delete_my_account", JSONObject(), mustToken(ctx)).trim().toBoolean()

    /** Cancels the user's seat with a reason. A project without add_emergency_cancel.sql takes no reason. */
    fun cancel(ctx: Context, rideId: Long, reason: String): Boolean {
        val token = mustToken(ctx)
        return try {
            call("POST", "/rest/v1/rpc/cancel_booking", JSONObject().put("p_ride", rideId).put("p_reason", reason), token)
                .trim().toBoolean()
        } catch (e: Failure) {
            if (!e.says("cancel_booking", "p_reason")) throw e
            call("POST", "/rest/v1/rpc/cancel_booking", JSONObject().put("p_ride", rideId), token).trim().toBoolean()
        }
    }

    /** The driver cancels the whole ride with a reason (cancel_ride). */
    /** The driver confirms the passengers are in the car (supabase/add_start_trip.sql). */
    fun startTrip(ctx: Context, rideId: Long): Boolean =
        call("POST", "/rest/v1/rpc/start_trip", JSONObject().put("p_ride", rideId), mustToken(ctx)).trim().toBoolean()

    /** The driver ends the trip once everyone has arrived (supabase/add_end_trip.sql). */
    fun endTrip(ctx: Context, rideId: Long): Boolean =
        call("POST", "/rest/v1/rpc/end_trip", JSONObject().put("p_ride", rideId), mustToken(ctx)).trim().toBoolean()

    /** When the ride's trip started and ended, 0 if not yet. Before add_end_trip.sql only the start is known. */
    fun tripTimes(ctx: Context, rideId: Long): Pair<Long, Long> {
        val row = try {
            list(call("GET", "/rest/v1/rides?select=started_ms,ended_ms&id=eq.$rideId", token = mustToken(ctx))).firstOrNull()
        } catch (e: Failure) {
            if (!e.says("ended_ms")) throw e
            list(call("GET", "/rest/v1/rides?select=started_ms&id=eq.$rideId", token = mustToken(ctx))).firstOrNull()
        } ?: return 0L to 0L
        fun ms(col: String) = if (!row.has(col) || row.isNull(col)) 0L else row.getLong(col)
        return ms("started_ms") to ms("ended_ms")
    }

    // ---------- push messages (supabase/add_push.sql and supabase/functions/notify-change) ----------

    /** Saves this phone's push address for the logged-in user. */
    fun savePushToken(ctx: Context, token: String) {
        call("POST", "/rest/v1/rpc/save_push_token", JSONObject().put("p_token", token), mustToken(ctx))
    }

    /** Stops pushes to this phone for the user whose login is [login]. */
    fun dropPushToken(login: String, token: String) {
        call("POST", "/rest/v1/rpc/drop_push_token", JSONObject().put("p_token", token), login)
    }

    /** Asks the notify-change function to tell the other people on the ride that it changed. */
    fun notifyChange(ctx: Context, rideId: Long) {
        call("POST", "/functions/v1/notify-change", JSONObject().put("ride_id", rideId), mustToken(ctx))
    }

    fun cancelRide(ctx: Context, rideId: Long, reason: String): Boolean =
        call("POST", "/rest/v1/rpc/cancel_ride", JSONObject().put("p_ride", rideId).put("p_reason", reason), mustToken(ctx))
            .trim().toBoolean()

    fun rate(ctx: Context, rideId: Long, driver: String, stars: Int, tags: Collection<String>, comment: String) {
        val body = JSONObject().put("ride_id", rideId).put("rater_id", userId(ctx)).put("driver_id", driver).put("stars", stars)
            .put("tags", tags.filter { it in Reviews.TAGS }.joinToString(","))
            .put("comment", comment.trim().take(Reviews.MAX_COMMENT)).put("created_ms", System.currentTimeMillis())
        call("POST", "/rest/v1/ratings?on_conflict=ride_id,rater_id", body, mustToken(ctx), "resolution=merge-duplicates")
    }

    fun report(ctx: Context, rideId: Long, driver: String, reason: String) {
        val body = JSONObject().put("ride_id", rideId).put("reporter_id", userId(ctx)).put("driver_id", driver)
            .put("reason", reason).put("created_ms", System.currentTimeMillis())
        call("POST", "/rest/v1/reports?on_conflict=ride_id,reporter_id", body, mustToken(ctx), "resolution=merge-duplicates")
    }

    fun block(ctx: Context, driver: String) {
        call("POST", "/rest/v1/blocks?on_conflict=user_id,driver_id", JSONObject().put("user_id", userId(ctx)).put("driver_id", driver),
            mustToken(ctx), "resolution=ignore-duplicates")
    }

    fun unblock(ctx: Context, driver: String) {
        call("DELETE", "/rest/v1/blocks?user_id=eq.${enc(userId(ctx).orEmpty())}&driver_id=eq.${enc(driver)}", token = mustToken(ctx))
    }

    // ---------- chat and live location (supabase/add_chat_and_location.sql) ----------

    /** Messages of a ride's chat with an id above [afterId], oldest first. */
    fun messages(ctx: Context, rideId: Long, afterId: Long): List<JSONObject> =
        list(call("GET", "/rest/v1/messages?select=*&ride_id=eq.$rideId&id=gt.$afterId&order=id", token = mustToken(ctx)))

    fun send(ctx: Context, rideId: Long, body: String) {
        call("POST", "/rest/v1/messages", JSONObject().put("ride_id", rideId).put("sender_id", userId(ctx)).put("body", body),
            mustToken(ctx), "return=minimal")
    }

    /** Saves where the driver is now (one row per ride, replaced each time). */
    fun shareLocation(ctx: Context, rideId: Long, lat: Double, lon: Double) {
        call("POST", "/rest/v1/ride_locations?on_conflict=ride_id",
            JSONObject().put("ride_id", rideId).put("lat", lat).put("lon", lon), mustToken(ctx), "resolution=merge-duplicates,return=minimal")
    }

    fun stopSharing(ctx: Context, rideId: Long) = stopSharing(mustToken(ctx), rideId)

    fun stopSharing(token: String, rideId: Long) {
        call("DELETE", "/rest/v1/ride_locations?ride_id=eq.$rideId", token = token)
    }

    /** The driver's last shared spot for the ride, or null when they are not sharing. */
    fun location(ctx: Context, rideId: Long): JSONObject? =
        list(call("GET", "/rest/v1/ride_locations?select=*&ride_id=eq.$rideId", token = mustToken(ctx))).firstOrNull()

    // ---------- places students add (supabase/add_shared_places.sql) ----------

    /** Every place students have added: name, lat and lon. Readable without logging in. */
    fun places(ctx: Context): List<JSONObject> =
        list(call("GET", "/rest/v1/places?select=name,lat,lon&order=id", token = token(ctx)))

    /** Shares a place with everyone. False when a place with that name is already there. */
    fun addPlace(ctx: Context, name: String, lat: Double, lon: Double): Boolean =
        call("POST", "/rest/v1/rpc/add_place", JSONObject().put("p_name", name).put("p_lat", lat).put("p_lon", lon),
            mustToken(ctx)).trim() == "true"

    /** Saves the phone number, emergency contact and car on the user's profile. */
    fun saveInfo(ctx: Context, contact: Contact, car: Car) {
        val body = JSONObject().put("phone", contact.phone.trim()).put("em_name", contact.emName.trim())
            .put("em_phone", contact.emPhone.trim()).put("car_model", car.model.trim())
            .put("car_colour", car.colour.trim()).put("car_plate", Rules.plate(car.plate))
        call("PATCH", "/rest/v1/profiles?id=eq.${enc(userId(ctx).orEmpty())}", body, mustToken(ctx))
    }
}
