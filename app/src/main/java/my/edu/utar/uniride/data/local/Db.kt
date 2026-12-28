package my.edu.utar.uniride.data.local

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Base64
import my.edu.utar.uniride.data.remote.CloudSnapshot
import my.edu.utar.uniride.data.remote.Live
import my.edu.utar.uniride.logic.DriverProfile
import my.edu.utar.uniride.logic.FeedItem
import my.edu.utar.uniride.logic.Places
import my.edu.utar.uniride.logic.Review
import my.edu.utar.uniride.logic.Reviews
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.logic.SharedTrip
import my.edu.utar.uniride.model.Car
import my.edu.utar.uniride.model.Contact
import my.edu.utar.uniride.model.DriverSpot
import my.edu.utar.uniride.model.Impact
import my.edu.utar.uniride.model.Message
import my.edu.utar.uniride.model.Place
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.model.RideRequest
import my.edu.utar.uniride.model.User
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val DB_VERSION = 11

/** Local storage: users, rides, bookings, ratings, reports and blocks in SQLite. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "uniride.db", null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE users(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "email TEXT NOT NULL UNIQUE, salt TEXT NOT NULL, hash TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE rides(id INTEGER PRIMARY KEY AUTOINCREMENT, driver_id INTEGER NOT NULL, " +
                "origin TEXT NOT NULL, dest TEXT NOT NULL, depart_ms INTEGER NOT NULL, " +
                "seats_total INTEGER NOT NULL, seats_left INTEGER NOT NULL, km REAL NOT NULL, " +
                "rate_cents INTEGER NOT NULL, type TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE ratings(id INTEGER PRIMARY KEY AUTOINCREMENT, ride_id INTEGER NOT NULL, " +
                "rater_id INTEGER NOT NULL, driver_id INTEGER NOT NULL, stars INTEGER NOT NULL, " +
                "UNIQUE(ride_id, rater_id))"
        )
        db.execSQL(
            "CREATE TABLE bookings(id INTEGER PRIMARY KEY AUTOINCREMENT, ride_id INTEGER NOT NULL, " +
                "user_id INTEGER NOT NULL, created_ms INTEGER NOT NULL, status TEXT NOT NULL)"
        )
        onUpgrade(db, 1, DB_VERSION)
    }

    /** Upgrades keep the user's data: each step only adds columns and tables. */
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        if (o < 2) {
            // Version 2: phone and emergency contact, women-only rides, reports and blocked drivers.
            db.execSQL("ALTER TABLE users ADD COLUMN phone TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE users ADD COLUMN em_name TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE users ADD COLUMN em_phone TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE rides ADD COLUMN women_only INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE reports(id INTEGER PRIMARY KEY AUTOINCREMENT, ride_id INTEGER NOT NULL, " +
                    "reporter_id INTEGER NOT NULL, driver_id INTEGER NOT NULL, reason TEXT NOT NULL, " +
                    "created_ms INTEGER NOT NULL, UNIQUE(ride_id, reporter_id))"
            )
            db.execSQL(
                "CREATE TABLE blocks(user_id INTEGER NOT NULL, driver_id INTEGER NOT NULL, " +
                    "PRIMARY KEY(user_id, driver_id))"
            )
        }
        if (o < 3) {
            // Version 3: the driver's car, and an optional comment with a rating.
            db.execSQL("ALTER TABLE users ADD COLUMN car_model TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE users ADD COLUMN car_colour TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE users ADD COLUMN car_plate TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE ratings ADD COLUMN comment TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE ratings ADD COLUMN created_ms INTEGER NOT NULL DEFAULT 0")
        }
        if (o < 4) {
            // Version 4: quick tags with a rating ("on_time,safe").
            db.execSQL("ALTER TABLE ratings ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
        }
        if (o < 5) {
            // Version 5: the account's id in Supabase, when the app uses the online database.
            db.execSQL("ALTER TABLE users ADD COLUMN remote_id TEXT")
            db.execSQL("CREATE UNIQUE INDEX users_remote ON users(remote_id)")
            // Ride requests: a passenger asks for a ride and a driver accepts it.
            db.execSQL(
                "CREATE TABLE requests(id INTEGER PRIMARY KEY AUTOINCREMENT, rider_id INTEGER NOT NULL, " +
                    "origin TEXT NOT NULL, dest TEXT NOT NULL, depart_ms INTEGER NOT NULL, km REAL NOT NULL, " +
                    "status TEXT NOT NULL, ride_id INTEGER, created_ms INTEGER NOT NULL)"
            )
        }
        if (o < 6) {
            // Version 6: the exact pick-up and drop-off spots, dragged into place on the map.
            for (t in listOf("rides", "requests")) for (col in listOf("o_lat", "o_lon", "d_lat", "d_lon"))
                db.execSQL("ALTER TABLE $t ADD COLUMN $col REAL")
        }
        if (o < 7) {
            // Version 7: a chat for each ride, and the driver's live location.
            db.execSQL(
                "CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, ride_id INTEGER NOT NULL, " +
                    "sender_id INTEGER NOT NULL, body TEXT NOT NULL, created_ms INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE ride_locations(ride_id INTEGER PRIMARY KEY, lat REAL NOT NULL, lon REAL NOT NULL, " +
                    "updated_ms INTEGER NOT NULL)"
            )
        }
        if (o < 8) {
            // Version 8: UniRide is only for trips around campus, so long trips (over 30 km) are removed...
            val far = "SELECT id FROM rides WHERE km > ${Rules.MAX_KM}"
            for (t in listOf("bookings", "ratings", "reports", "messages", "ride_locations"))
                db.execSQL("DELETE FROM $t WHERE ride_id IN ($far)")
            db.execSQL("DELETE FROM rides WHERE km > ${Rules.MAX_KM}")
            db.execSQL("DELETE FROM requests WHERE km > ${Rules.MAX_KM}")
            // ...and the rest get the new price (RM1.00 a seat plus the shared distance cost).
            db.execSQL(
                "UPDATE rides SET rate_cents = CAST(ROUND((100 + km * 60.0 / (seats_total + 1)) / 10.0) * 10 AS INTEGER)"
            )
        }
        if (o < 9) {
            // Version 9: a driver can cancel a ride and a passenger a seat, saying why (e.g. an emergency)...
            for (t in listOf("rides", "bookings")) {
                db.execSQL("ALTER TABLE $t ADD COLUMN cancel_reason TEXT")
                db.execSQL("ALTER TABLE $t ADD COLUMN cancelled_ms INTEGER NOT NULL DEFAULT 0")
            }
            // ...and everyone's number of shared trips, as Supabase counts it, for the level badge.
            db.execSQL("ALTER TABLE users ADD COLUMN trips INTEGER NOT NULL DEFAULT 0")
        }
        if (o < 10) {
            // Version 10: when the driver confirmed that the passengers were picked up (Start trip).
            db.execSQL("ALTER TABLE rides ADD COLUMN started_ms INTEGER NOT NULL DEFAULT 0")
        }
        if (o < 11) {
            // Version 11: when the driver ended the trip (End trip), so the ride shows as completed.
            db.execSQL("ALTER TABLE rides ADD COLUMN ended_ms INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** The place stored in columns [at] and [at]+1, or null when the ride has no map spot. */
    private fun spot(c: Cursor, name: String, at: Int): Place? =
        if (c.isNull(at) || c.isNull(at + 1)) null else Place(name, c.getDouble(at), c.getDouble(at + 1))

    private fun ContentValues.putSpots(from: Place?, to: Place?) {
        if (from != null) { put("o_lat", from.lat); put("o_lon", from.lon) }
        if (to != null) { put("d_lat", to.lat); put("d_lon", to.lon) }
    }

    // ---------- users ----------

    private fun hash(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(password.toCharArray(), salt, 10000, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /** Returns the new user id, or -1 when the email is already registered. */
    fun register(name: String, email: String, password: String): Long {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cv = ContentValues().apply {
            put("name", name.trim())
            put("email", email.trim().lowercase())
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("hash", hash(password, salt))
        }
        return writableDatabase.insert("users", null, cv)
    }

    fun login(email: String, password: String): User? {
        val c = readableDatabase.rawQuery(
            "SELECT id, name, email, salt, hash FROM users WHERE email = ?",
            arrayOf(email.trim().lowercase())
        )
        return c.use {
            if (!it.moveToFirst()) {
                null
            } else {
                val salt = Base64.decode(it.getString(3), Base64.NO_WRAP)
                if (hash(password, salt) == it.getString(4)) {
                    User(it.getLong(0), it.getString(1), it.getString(2))
                } else null
            }
        }
    }

    /** Removes an account and everything it made from this phone: its rides (with their bookings,
     * reviews and chat), its bookings, reviews, reports, blocks, requests and messages. */
    fun deleteUser(uid: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val mine = "SELECT id FROM rides WHERE driver_id = $uid"
            for (t in listOf("bookings", "ratings", "reports", "messages", "ride_locations"))
                db.execSQL("DELETE FROM $t WHERE ride_id IN ($mine)")
            db.execSQL("DELETE FROM rides WHERE driver_id = $uid")
            db.execSQL("DELETE FROM bookings WHERE user_id = $uid")
            db.execSQL("DELETE FROM ratings WHERE rater_id = $uid OR driver_id = $uid")
            db.execSQL("DELETE FROM reports WHERE reporter_id = $uid OR driver_id = $uid")
            db.execSQL("DELETE FROM blocks WHERE user_id = $uid OR driver_id = $uid")
            db.execSQL("DELETE FROM requests WHERE rider_id = $uid")
            db.execSQL("DELETE FROM messages WHERE sender_id = $uid")
            db.execSQL("DELETE FROM users WHERE id = $uid")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getUser(id: Long): User? {
        val c = readableDatabase.rawQuery("SELECT id, name, email FROM users WHERE id = ?", arrayOf(id.toString()))
        return c.use { if (it.moveToFirst()) User(it.getLong(0), it.getString(1), it.getString(2)) else null }
    }

    // ---------- rides ----------

    private fun rideFrom(c: Cursor, bookingIdCol: Int = -1): Ride = Ride(
        id = c.getLong(0),
        driverId = c.getLong(1),
        driverName = c.getString(2),
        origin = c.getString(3),
        dest = c.getString(4),
        departMs = c.getLong(5),
        seatsTotal = c.getInt(6),
        seatsLeft = c.getInt(7),
        km = c.getDouble(8),
        rateCents = c.getInt(9),
        type = c.getString(10),
        rating = if (c.isNull(11)) 0.0 else c.getDouble(11),
        womenOnly = c.getInt(12) == 1,
        bookingId = if (bookingIdCol >= 0) c.getLong(bookingIdCol) else 0L,
        pickup = spot(c, c.getString(3), 13),
        dropoff = spot(c, c.getString(4), 15),
        cancelReason = if (c.isNull(17)) null else c.getString(17),
        startedMs = c.getLong(18),
        endedMs = c.getLong(19)
    )

    private val rideCols =
        "r.id, r.driver_id, u.name, r.origin, r.dest, r.depart_ms, r.seats_total, r.seats_left, r.km, r.rate_cents, r.type, " +
            "(SELECT AVG(stars) FROM ratings WHERE driver_id = r.driver_id), r.women_only, r.o_lat, r.o_lon, r.d_lat, r.d_lon, " +
            "r.cancel_reason, r.started_ms, r.ended_ms"

    fun postRide(
        driverId: Long, origin: String, dest: String, departMs: Long, seats: Int, km: Double,
        womenOnly: Boolean = false, from: Place? = null, to: Place? = null
    ): Long {
        val cv = ContentValues().apply {
            put("driver_id", driverId)
            put("origin", origin)
            put("dest", dest)
            put("depart_ms", departMs)
            put("seats_total", seats)
            put("seats_left", seats)
            put("km", km)
            put("rate_cents", Rules.rateCents(km, seats))
            put("type", Rules.typeFor(km))
            put("women_only", if (womenOnly) 1 else 0)
            putSpots(from, to)
        }
        return writableDatabase.insert("rides", null, cv)
    }

    /** Every upcoming ride this user could book: not their own, not from a driver they blocked. */
    fun upcomingRides(userId: Long): List<Ride> = searchRides(null, null, null, userId)

    fun searchRides(from: String?, to: String?, type: String?, userId: Long): List<Ride> {
        // Rides from drivers this user blocked are left out.
        val where = StringBuilder(
            "r.depart_ms > ? AND r.cancel_reason IS NULL AND r.driver_id != ? AND r.driver_id NOT IN (SELECT driver_id FROM blocks WHERE user_id = ?)"
        )
        val args = arrayListOf(System.currentTimeMillis().toString(), userId.toString(), userId.toString())
        if (from != null) { where.append(" AND r.origin = ?"); args.add(from) }
        if (to != null) { where.append(" AND r.dest = ?"); args.add(to) }
        if (type != null) { where.append(" AND r.type = ?"); args.add(type) }
        val c = readableDatabase.rawQuery(
            "SELECT $rideCols FROM rides r JOIN users u ON u.id = r.driver_id WHERE $where ORDER BY r.depart_ms",
            args.toTypedArray()
        )
        val out = ArrayList<Ride>()
        c.use { while (it.moveToNext()) out.add(rideFrom(it)) }
        return out
    }

    fun getRide(id: Long): Ride? {
        val c = readableDatabase.rawQuery(
            "SELECT $rideCols FROM rides r JOIN users u ON u.id = r.driver_id WHERE r.id = ?",
            arrayOf(id.toString())
        )
        return c.use { if (it.moveToFirst()) rideFrom(it) else null }
    }

    fun myPosts(userId: Long): List<Ride> {
        val c = readableDatabase.rawQuery(
            "SELECT $rideCols FROM rides r JOIN users u ON u.id = r.driver_id WHERE r.driver_id = ? ORDER BY r.depart_ms",
            arrayOf(userId.toString())
        )
        val out = ArrayList<Ride>()
        c.use { while (it.moveToNext()) out.add(rideFrom(it)) }
        return out
    }

    // ---------- bookings ----------

    fun activeBookingId(rideId: Long, userId: Long): Long {
        val c = readableDatabase.rawQuery(
            "SELECT id FROM bookings WHERE ride_id = ? AND user_id = ? AND status = 'BOOKED'",
            arrayOf(rideId.toString(), userId.toString())
        )
        return c.use { if (it.moveToFirst()) it.getLong(0) else 0L }
    }

    /**
     * 0 = booked, 1 = full, 2 = already booked, 3 = own ride, 4 = not found, 5 = driver blocked, 6 = already left,
     * 7 = cancelled by the driver.
     */
    fun book(rideId: Long, userId: Long): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ride = getRide(rideId)
            val code = when {
                ride == null -> 4
                ride.driverId == userId -> 3
                ride.cancelled -> 7
                ride.departMs <= System.currentTimeMillis() -> 6
                activeBookingId(rideId, userId) != 0L -> 2
                isBlocked(userId, ride.driverId) -> 5
                ride.seatsLeft <= 0 -> 1
                else -> 0
            }
            if (code == 0) {
                val cv = ContentValues().apply {
                    put("ride_id", rideId)
                    put("user_id", userId)
                    put("created_ms", System.currentTimeMillis())
                    put("status", "BOOKED")
                }
                db.insert("bookings", null, cv)
                db.execSQL("UPDATE rides SET seats_left = seats_left - 1 WHERE id = ?", arrayOf<Any>(rideId))
            }
            db.setTransactionSuccessful()
            return code
        } finally {
            db.endTransaction()
        }
    }

    /** A passenger cancels their seat; [reason] is a key of [Rules.CANCEL_REASONS]. */
    fun cancel(rideId: Long, userId: Long, reason: String = "other"): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val bid = activeBookingId(rideId, userId)
            if (bid == 0L) return false
            // Not in the last 30 minutes before the ride leaves (or after): the driver is counting on the seat.
            if (Rules.tooLateToCancel(getRide(rideId)?.departMs ?: 0L)) return false
            db.execSQL("UPDATE bookings SET status = 'CANCELLED', cancel_reason = ?, cancelled_ms = ? WHERE id = ?",
                arrayOf<Any>(reason, System.currentTimeMillis(), bid))
            db.execSQL("UPDATE rides SET seats_left = seats_left + 1 WHERE id = ?", arrayOf<Any>(rideId))
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    /**
     * The driver cancels the whole ride before it leaves. Passengers keep their bookings, so My trips and
     * the bell tell them it was cancelled and why. False when it is not their ride, has left or was cancelled already.
     */
    fun cancelRide(rideId: Long, driverId: Long, reason: String): Boolean {
        val cv = ContentValues().apply {
            put("cancel_reason", reason)
            put("cancelled_ms", System.currentTimeMillis())
        }
        // Not in the last 30 minutes before it leaves: the passengers are on their way.
        return writableDatabase.update("rides", cv, "id = ? AND driver_id = ? AND cancel_reason IS NULL AND depart_ms > ?",
            arrayOf(rideId.toString(), driverId.toString(), (System.currentTimeMillis() + Rules.CANCEL_CUTOFF_MS).toString())) == 1
    }

    /**
     * The driver confirms the passengers are in the car, from 30 minutes before the ride until 4 hours after.
     * False when it is not their ride, was cancelled, already started, or it is not that time.
     */
    fun startTrip(rideId: Long, driverId: Long): Boolean {
        val now = System.currentTimeMillis()
        return writableDatabase.update("rides", ContentValues().apply { put("started_ms", now) },
            "id = ? AND driver_id = ? AND cancel_reason IS NULL AND started_ms = 0 AND depart_ms <= ? AND depart_ms > ?",
            arrayOf(rideId.toString(), driverId.toString(), (now + Live.SHARE_FROM_MS).toString(),
                (now - Live.SHARE_UNTIL_MS).toString())) == 1
    }

    /** Saves that a ride's trip started and ended, as a passenger's phone hears it from the online database. */
    fun markEnded(rideId: Long, startedMs: Long, endedMs: Long) {
        writableDatabase.update("rides", ContentValues().apply {
            if (startedMs > 0L) put("started_ms", startedMs)
            put("ended_ms", endedMs)
        }, "id = ?", arrayOf(rideId.toString()))
    }

    /** The driver ends a trip they started (everyone arrived). False when not possible. */
    fun endTrip(rideId: Long, driverId: Long): Boolean {
        val now = System.currentTimeMillis()
        val ok = writableDatabase.update("rides", ContentValues().apply { put("ended_ms", now) },
            "id = ? AND driver_id = ? AND cancel_reason IS NULL AND started_ms > 0 AND ended_ms = 0",
            arrayOf(rideId.toString(), driverId.toString())) == 1
        if (ok) clearLocation(rideId)
        return ok
    }

    fun myBookings(userId: Long): List<Ride> {
        val c = readableDatabase.rawQuery(
            "SELECT $rideCols, b.id FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "JOIN users u ON u.id = r.driver_id WHERE b.user_id = ? AND b.status = 'BOOKED' ORDER BY r.depart_ms",
            arrayOf(userId.toString())
        )
        val out = ArrayList<Ride>()
        c.use { while (it.moveToNext()) out.add(rideFrom(it, 19)) }
        return out
    }

    /**
     * Every trip this user shared: seats they booked, and rides they drove that had at least one rider.
     * Both count for the Impact tab, because each rider in a car is one car trip fewer.
     */
    fun sharedTrips(userId: Long): List<SharedTrip> {
        val out = ArrayList<SharedTrip>()
        for (r in myBookings(userId).filter { !it.cancelled }) out.add(SharedTrip(r, asDriver = false, riders = 1))
        for (r in myPosts(userId).filter { !it.cancelled }) {
            val riders = r.seatsTotal - r.seatsLeft
            if (riders > 0) out.add(SharedTrip(r, asDriver = true, riders = riders))
        }
        return out
    }

    /**
     * Impact of the user's shared trips. A rider saves one car trip; a driver saves one for each
     * rider they carry. Money is what riders save against driving alone, plus the fuel cost drivers get back.
     */
    fun impact(userId: Long): Impact {
        var km = 0.0
        var co2Km = 0.0
        var saved = 0.0
        val trips = sharedTrips(userId)
        for (t in trips) {
            km += t.ride.km
            if (t.asDriver) {
                co2Km += t.ride.km * t.riders
                saved += t.ride.rateCents * t.riders / 100.0
            } else {
                co2Km += t.ride.km
                saved += maxOf(0.0, t.ride.km * Rules.COST_PER_KM - t.ride.rateCents / 100.0)
            }
        }
        return Impact(trips.size, km, co2Km * Rules.CO2_PER_KM, saved)
    }

    /** CO2 saved (kg) in each of the last [weeks] weeks, oldest first, by the day each trip leaves. */
    fun weeklyCo2(userId: Long, weeks: Int = 4): FloatArray {
        val out = FloatArray(weeks)
        val week = 7L * 24 * 3600 * 1000
        val now = System.currentTimeMillis()
        for (t in sharedTrips(userId)) {
            // Upcoming trips count in this week.
            val ago = Math.floorDiv(now - t.ride.departMs, week).coerceAtLeast(0)
            if (ago >= weeks) continue
            out[weeks - 1 - ago.toInt()] += (t.ride.km * Rules.CO2_PER_KM * (if (t.asDriver) t.riders else 1)).toFloat()
        }
        return out
    }

    fun ratingsGiven(userId: Long): Int {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM ratings WHERE rater_id = ?", arrayOf(userId.toString()))
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    // ---------- demo history (debug builds only) ----------

    /**
     * Adds four weeks of past shared trips for [userId] so the Impact tab can be shown full in a demo.
     * Returns the ids of the rides it made, so [removeDemo] can take them out again.
     */
    fun loadDemo(userId: Long): List<Long> {
        val drivers = ArrayList<Long>()
        readableDatabase.rawQuery("SELECT id FROM users WHERE id != ? ORDER BY id LIMIT 3", arrayOf(userId.toString())).use {
            while (it.moveToNext()) drivers.add(it.getLong(0))
        }
        if (drivers.isEmpty()) return emptyList()
        val day = 86_400_000L
        val today = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val routes = listOf("Westlake", "Unisuites", "Meadow Park", "Champs Elysees", "Stanford", "Kampar Town")
        val ids = ArrayList<Long>()
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Mornings and evenings over the last 26 days, with a 9-day streak ending yesterday (Silver medals).
            val daysAgo = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12, 15, 16, 18, 22, 23, 25)
            for ((i, d) in daysAgo.withIndex()) {
                val evening = i % 3 == 2
                val depart = today - d * day + (if (evening) 17 * 60 + 30 else 7 * 60 + 40) * 60_000L
                val home = routes[i % routes.size]
                val (o, t) = if (evening) "UTAR Kampar Campus" to home else home to "UTAR Kampar Campus"
                val km = Places.estimateRoadKm(Places.get(o), Places.get(t))
                val rideId = postRide(drivers[i % drivers.size], o, t, depart, 3, km)
                db.execSQL("UPDATE rides SET seats_left = 2 WHERE id = ?", arrayOf<Any>(rideId))
                val cv = ContentValues().apply {
                    put("ride_id", rideId); put("user_id", userId)
                    put("created_ms", depart - 12 * 3_600_000L); put("status", "BOOKED")
                }
                db.insert("bookings", null, cv)
                ids.add(rideId)
            }
            // One Saturday trip to Gopeng.
            val far = postRide(drivers[0], "UTAR Kampar Campus", "Gopeng", today - 20 * day + 15 * 3_600_000L, 3,
                Places.estimateRoadKm(Places.get("UTAR Kampar Campus"), Places.get("Gopeng")))
            db.execSQL("UPDATE rides SET seats_left = 2 WHERE id = ?", arrayOf<Any>(far))
            db.insert("bookings", null, ContentValues().apply {
                put("ride_id", far); put("user_id", userId); put("created_ms", today - 21 * day); put("status", "BOOKED")
            })
            ids.add(far)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return ids
    }

    fun removeDemo(rideIds: Collection<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (id in rideIds) {
                db.delete("bookings", "ride_id = ?", arrayOf(id.toString()))
                db.delete("ratings", "ride_id = ?", arrayOf(id.toString()))
                db.delete("rides", "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Trips this user shared that this phone knows of: rides they took, and rides they drove with at least
     * one passenger, once the ride has left and was not cancelled. Used for the level badge.
     */
    fun sharedTripCount(uid: Long): Int {
        val now = System.currentTimeMillis().toString()
        val id = uid.toString()
        val c = readableDatabase.rawQuery(
            "SELECT (SELECT COUNT(*) FROM rides r WHERE r.driver_id = ? AND r.cancel_reason IS NULL AND r.depart_ms < ? " +
                "AND EXISTS (SELECT 1 FROM bookings b WHERE b.ride_id = r.id AND b.status = 'BOOKED')) + " +
                "(SELECT COUNT(*) FROM bookings b JOIN rides r ON r.id = b.ride_id WHERE b.user_id = ? AND b.status = 'BOOKED' " +
                "AND r.cancel_reason IS NULL AND r.depart_ms < ?)",
            arrayOf(id, now, id, now)
        )
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    /** The trip count Supabase sent for this user (it can see everyone's bookings; this phone cannot). */
    fun knownTrips(uid: Long): Int {
        val c = readableDatabase.rawQuery("SELECT trips FROM users WHERE id = ?", arrayOf(uid.toString()))
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    /** How many rides this driver has posted (not counting ones they cancelled). */
    fun ridesBy(driverId: Long): Int {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM rides WHERE driver_id = ? AND cancel_reason IS NULL", arrayOf(driverId.toString()))
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    // ---------- ratings ----------

    /** Stores a rating (1-5) with optional quick tags and a comment, or updates it when this rider already rated this ride. */
    fun rate(rideId: Long, raterId: Long, driverId: Long, stars: Int,
             tags: Collection<String> = emptyList(), comment: String = "",
             createdMs: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("ride_id", rideId)
            put("rater_id", raterId)
            put("driver_id", driverId)
            put("stars", stars)
            put("tags", tags.filter { it in Reviews.TAGS }.joinToString(","))
            put("comment", comment.trim().take(Reviews.MAX_COMMENT))
            put("created_ms", createdMs)
        }
        writableDatabase.insertWithOnConflict("ratings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun myRating(rideId: Long, raterId: Long): Int = myReview(rideId, raterId)?.stars ?: 0

    /** This rider's earlier review of this ride, or null. */
    fun myReview(rideId: Long, raterId: Long): Review? = reviews(
        "g.ride_id = ? AND g.rater_id = ?", arrayOf(rideId.toString(), raterId.toString()), 1
    ).firstOrNull()

    private fun reviews(where: String, args: Array<String>, limit: Int): List<Review> {
        val c = readableDatabase.rawQuery(
            "SELECT g.stars, g.tags, g.comment, g.created_ms, u.name FROM ratings g " +
                "LEFT JOIN users u ON u.id = g.rater_id WHERE $where " +
                "ORDER BY g.created_ms DESC, g.id DESC LIMIT $limit", args
        )
        val out = ArrayList<Review>()
        c.use {
            while (it.moveToNext()) out.add(Review(
                it.getInt(0),
                it.getString(1).split(",").filter { t -> t.isNotBlank() },
                it.getString(2),
                it.getLong(3),
                it.getString(4) ?: ""
            ))
        }
        return out
    }

    /** Everything the driver profile shows: score, star breakdown, top tags, trips and recent reviews. */
    fun driverProfile(driverId: Long): DriverProfile {
        val id = arrayOf(driverId.toString())
        val hist = IntArray(5)
        readableDatabase.rawQuery("SELECT stars, COUNT(*) FROM ratings WHERE driver_id = ? GROUP BY stars", id).use {
            while (it.moveToNext()) { val s = it.getInt(0); if (s in 1..5) hist[s - 1] = it.getInt(1) }
        }
        val tagCounts = LinkedHashMap<String, Int>()
        readableDatabase.rawQuery("SELECT tags FROM ratings WHERE driver_id = ? AND tags != ''", id).use {
            while (it.moveToNext()) for (t in it.getString(0).split(",")) if (t in Reviews.TAGS) tagCounts[t] = (tagCounts[t] ?: 0) + 1
        }
        // Seats taken on their rides: the same as their bookings, and also right with the online database,
        // where the phone only sees other people's rides, not who booked them.
        val riders = readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(seats_total - seats_left), 0) FROM rides WHERE driver_id = ?", id
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val recent = reviews("g.driver_id = ? AND (g.comment != '' OR g.tags != '')", id, 20)
        return DriverProfile(hist, tagCounts.entries.sortedByDescending { it.value }.map { it.key to it.value },
            ridesBy(driverId), riders, recent)
    }

    // ---------- activity feed ----------

    /** Things that happened around this user, newest first: their bookings, riders on their rides, ratings they got. */
    fun feedEvents(uid: Long, limit: Int = 40): List<FeedItem> {
        val id = arrayOf(uid.toString())
        val out = ArrayList<FeedItem>()
        readableDatabase.rawQuery(
            "SELECT b.created_ms, u.name, r.id, r.origin, r.dest FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "JOIN users u ON u.id = r.driver_id WHERE b.user_id = ? AND b.status = 'BOOKED' ORDER BY b.created_ms DESC LIMIT $limit", id
        ).use { while (it.moveToNext()) out.add(FeedItem(FeedItem.MY_BOOKING, it.getLong(0), it.getString(1), it.getLong(2), it.getString(3), it.getString(4))) }
        readableDatabase.rawQuery(
            "SELECT b.created_ms, u.name, r.id, r.origin, r.dest FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "JOIN users u ON u.id = b.user_id WHERE r.driver_id = ? AND b.status = 'BOOKED' ORDER BY b.created_ms DESC LIMIT $limit", id
        ).use { while (it.moveToNext()) out.add(FeedItem(FeedItem.RIDER_JOINED, it.getLong(0), it.getString(1), it.getLong(2), it.getString(3), it.getString(4))) }
        readableDatabase.rawQuery(
            "SELECT g.created_ms, u.name, r.id, r.origin, r.dest, g.stars, g.comment FROM ratings g JOIN rides r ON r.id = g.ride_id " +
                "JOIN users u ON u.id = g.rater_id WHERE g.driver_id = ? AND g.created_ms > 0 ORDER BY g.created_ms DESC LIMIT $limit", id
        ).use { while (it.moveToNext()) out.add(FeedItem(FeedItem.RATED_ME, it.getLong(0), it.getString(1), it.getLong(2), it.getString(3), it.getString(4), it.getInt(5), it.getString(6))) }
        // The driver cancelled a ride this user booked (the reason goes in comment).
        readableDatabase.rawQuery(
            "SELECT r.cancelled_ms, u.name, r.id, r.origin, r.dest, r.cancel_reason FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "JOIN users u ON u.id = r.driver_id WHERE b.user_id = ? AND b.status = 'BOOKED' AND r.cancel_reason IS NOT NULL " +
                "ORDER BY r.cancelled_ms DESC LIMIT $limit", id
        ).use { while (it.moveToNext()) out.add(FeedItem(FeedItem.RIDE_CANCELLED, it.getLong(0), it.getString(1), it.getLong(2), it.getString(3), it.getString(4), comment = it.getString(5))) }
        // A passenger cancelled their seat on this user's ride.
        readableDatabase.rawQuery(
            "SELECT b.cancelled_ms, u.name, r.id, r.origin, r.dest, b.cancel_reason FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "JOIN users u ON u.id = b.user_id WHERE r.driver_id = ? AND b.status = 'CANCELLED' AND b.cancelled_ms > 0 " +
                "ORDER BY b.cancelled_ms DESC LIMIT $limit", id
        ).use { while (it.moveToNext()) out.add(FeedItem(FeedItem.RIDER_LEFT, it.getLong(0), it.getString(1), it.getLong(2), it.getString(3), it.getString(4), comment = it.getString(5) ?: "other")) }
        return out.sortedByDescending { it.timeMs }.take(limit)
    }

    // ---------- my info (phone and emergency contact) ----------

    fun getContact(userId: Long): Contact {
        val c = readableDatabase.rawQuery(
            "SELECT phone, em_name, em_phone FROM users WHERE id = ?", arrayOf(userId.toString())
        )
        return c.use { if (it.moveToFirst()) Contact(it.getString(0), it.getString(1), it.getString(2)) else Contact() }
    }

    fun saveContact(userId: Long, contact: Contact) {
        val cv = ContentValues().apply {
            put("phone", contact.phone.trim())
            put("em_name", contact.emName.trim())
            put("em_phone", contact.emPhone.trim())
        }
        writableDatabase.update("users", cv, "id = ?", arrayOf(userId.toString()))
    }

    // ---------- the driver's car ----------

    fun getCar(userId: Long): Car {
        val c = readableDatabase.rawQuery(
            "SELECT car_model, car_colour, car_plate FROM users WHERE id = ?", arrayOf(userId.toString())
        )
        return c.use { if (it.moveToFirst()) Car(it.getString(0), it.getString(1), it.getString(2)) else Car() }
    }

    fun saveCar(userId: Long, car: Car) {
        val cv = ContentValues().apply {
            put("car_model", car.model.trim())
            put("car_colour", car.colour.trim())
            put("car_plate", Rules.plate(car.plate))
        }
        writableDatabase.update("users", cv, "id = ?", arrayOf(userId.toString()))
    }

    // ---------- reports and blocked drivers ----------

    /** Saves a report about the driver of [rideId]. Reporting the same ride again replaces the reason. */
    fun report(rideId: Long, reporterId: Long, driverId: Long, reason: String) {
        val cv = ContentValues().apply {
            put("ride_id", rideId)
            put("reporter_id", reporterId)
            put("driver_id", driverId)
            put("reason", reason)
            put("created_ms", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("reports", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun reportsBy(userId: Long): Int {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM reports WHERE reporter_id = ?", arrayOf(userId.toString()))
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    /** The passengers booked on a ride: local id and name. */
    fun ridersOn(rideId: Long): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        readableDatabase.rawQuery(
            "SELECT u.id, u.name FROM bookings b JOIN users u ON u.id = b.user_id WHERE b.ride_id = ? AND b.status = 'BOOKED' ORDER BY u.name",
            arrayOf(rideId.toString())
        ).use { while (it.moveToNext()) out.add(it.getLong(0) to it.getString(1)) }
        return out
    }

    fun hasReported(rideId: Long, userId: Long): Boolean {
        val c = readableDatabase.rawQuery(
            "SELECT 1 FROM reports WHERE ride_id = ? AND reporter_id = ?", arrayOf(rideId.toString(), userId.toString())
        )
        return c.use { it.moveToFirst() }
    }

    fun block(userId: Long, driverId: Long) {
        val cv = ContentValues().apply {
            put("user_id", userId)
            put("driver_id", driverId)
        }
        writableDatabase.insertWithOnConflict("blocks", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun unblock(userId: Long, driverId: Long) {
        writableDatabase.delete("blocks", "user_id = ? AND driver_id = ?", arrayOf(userId.toString(), driverId.toString()))
    }

    fun isBlocked(userId: Long, driverId: Long): Boolean {
        val c = readableDatabase.rawQuery(
            "SELECT 1 FROM blocks WHERE user_id = ? AND driver_id = ?", arrayOf(userId.toString(), driverId.toString())
        )
        return c.use { it.moveToFirst() }
    }

    fun blockedDrivers(userId: Long): List<User> {
        val c = readableDatabase.rawQuery(
            "SELECT u.id, u.name, u.email FROM blocks b JOIN users u ON u.id = b.driver_id WHERE b.user_id = ? ORDER BY u.name",
            arrayOf(userId.toString())
        )
        val out = ArrayList<User>()
        c.use { while (it.moveToNext()) out.add(User(it.getLong(0), it.getString(1), it.getString(2))) }
        return out
    }

    // ---------- demo data ----------

    fun seedIfEmpty() {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM rides", null)
        val n = c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
        if (n > 0) return
        val names = listOf("Aiman", "Mei Ling", "Karthik")
        val ids = names.map { nm ->
            register(nm, nm.lowercase().replace(" ", "") + "@1utar.my", "demo-" + System.nanoTime())
        }
        saveCar(ids[0], Car("Perodua Myvi", "White", "AKN 4821"))
        saveCar(ids[1], Car("Honda City", "Silver", "WVB 3307"))
        saveCar(ids[2], Car("Proton Saga", "Red", "PKA 1295"))
        val h = 3600_000L
        val now = System.currentTimeMillis()
        fun add(d: Int, o: String, t: String, inMs: Long, seats: Int, women: Boolean = false): Long {
            val km = Places.estimateRoadKm(Places.get(o), Places.get(t))
            return postRide(ids[d], o, t, now + inMs, seats, km, women)
        }
        val r0 = add(0, "Westlake", "UTAR Kampar Campus", 20 * h, 3)
        add(0, "Taman Mahsuri Impian", "UTAR Kampar Campus", 44 * h, 3)
        val r1 = add(1, "Unisuites", "UTAR Kampar Campus", 22 * h, 3)
        add(1, "UTAR Kampar Campus", "Gopeng", 50 * h, 3)
        val r2 = add(2, "UTAR Kampar Campus", "Tapah", 72 * h, 3)
        add(2, "Meadow Park", "UTAR Kampar Campus", 25 * h, 2)
        add(2, "Champs Elysees", "UTAR Kampar Campus", 28 * h, 3)
        add(1, "Stanford", "UTAR Kampar Campus", 47 * h, 3, women = true)
        add(0, "UTAR Kampar Campus", "Kampar Town", 96 * h, 3)
        // demo ratings so drivers already have a score
        val d = 24 * h
        rate(r0, ids[1], ids[0], 5, listOf("on_time", "friendly"), "Picked me up right at the Westlake gate. Great music too!", now - 2 * d)
        rate(r0, ids[2], ids[0], 4, listOf("safe"), "Careful driver, a few minutes late because of the rain.", now - 9 * d)
        rate(r1, ids[0], ids[1], 5, listOf("on_time", "clean", "safe"), "Super clean car and very punctual.", now - 1 * d)
        rate(r1, ids[2], ids[1], 5, listOf("friendly", "chat"), "", now - 5 * d)
        rate(r2, ids[0], ids[2], 4, listOf("smooth"), "Smooth drive to Tapah, dropped me right at my door.", now - 4 * d)
        rate(r2, ids[1], ids[2], 4, listOf("on_time"), "", now - 20 * d)
    }

    // ---------- ride requests ----------

    fun postRequest(riderId: Long, origin: String, dest: String, departMs: Long, km: Double,
                    from: Place? = null, to: Place? = null): Long =
        writableDatabase.insert("requests", null, ContentValues().apply {
            put("rider_id", riderId); put("origin", origin); put("dest", dest); put("depart_ms", departMs)
            put("km", km); put("status", "OPEN"); put("created_ms", System.currentTimeMillis())
            putSpots(from, to)
        })

    private fun requests(where: String, args: Array<String>): List<RideRequest> {
        val c = readableDatabase.rawQuery(
            "SELECT q.id, q.rider_id, u.name, q.origin, q.dest, q.depart_ms, q.km, q.status, q.ride_id, " +
                "q.o_lat, q.o_lon, q.d_lat, q.d_lon " +
                "FROM requests q JOIN users u ON u.id = q.rider_id WHERE $where ORDER BY q.depart_ms", args
        )
        val out = ArrayList<RideRequest>()
        c.use {
            while (it.moveToNext()) out.add(RideRequest(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3),
                it.getString(4), it.getLong(5), it.getDouble(6), it.getString(7), if (it.isNull(8)) 0L else it.getLong(8),
                spot(it, it.getString(3), 9), spot(it, it.getString(4), 11)))
        }
        return out
    }

    /** Open requests from other people that a driver could accept. */
    fun openRequests(userId: Long): List<RideRequest> = requests(
        "q.status = 'OPEN' AND q.depart_ms > ? AND q.rider_id != ?",
        arrayOf(System.currentTimeMillis().toString(), userId.toString())
    )

    /** This user's own requests still waiting for a driver. */
    fun myRequests(userId: Long): List<RideRequest> = requests(
        "q.status = 'OPEN' AND q.depart_ms > ? AND q.rider_id = ?",
        arrayOf(System.currentTimeMillis().toString(), userId.toString())
    )

    fun getRequest(id: Long): RideRequest? = requests("q.id = ?", arrayOf(id.toString())).firstOrNull()

    fun cancelRequest(id: Long, userId: Long): Boolean {
        val cv = ContentValues().apply { put("status", "CANCELLED") }
        return writableDatabase.update("requests", cv, "id = ? AND rider_id = ? AND status = 'OPEN'",
            arrayOf(id.toString(), userId.toString())) > 0
    }

    /**
     * The driver accepts a request: a ride with [seatsOffered] seats is made and the passenger takes one.
     * Returns the new ride's id, or -1 taken or cancelled, -2 own request, -3 already left.
     */
    fun acceptRequest(id: Long, driverId: Long, seatsOffered: Int): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val q = getRequest(id)
            val code = when {
                q == null || q.status != "OPEN" -> -1L
                q.riderId == driverId -> -2L
                q.departMs <= System.currentTimeMillis() -> -3L
                else -> 0L
            }
            if (code < 0 || q == null) return code
            val rideId = postRide(driverId, q.origin, q.dest, q.departMs, seatsOffered.coerceIn(1, 6), q.km,
                from = q.pickup, to = q.dropoff)
            db.insert("bookings", null, ContentValues().apply {
                put("ride_id", rideId); put("user_id", q.riderId)
                put("created_ms", System.currentTimeMillis()); put("status", "BOOKED")
            })
            db.execSQL("UPDATE rides SET seats_left = seats_left - 1 WHERE id = ?", arrayOf<Any>(rideId))
            db.execSQL("UPDATE requests SET status = 'ACCEPTED', ride_id = ? WHERE id = ?", arrayOf<Any>(rideId, id))
            db.setTransactionSuccessful()
            return rideId
        } finally {
            db.endTransaction()
        }
    }

    // ---------- chat and live location (this phone only, when there is no online database) ----------

    /** True when [userId] drives [rideId] or has a seat booked on it. */
    fun onRide(rideId: Long, userId: Long): Boolean =
        getRide(rideId)?.driverId == userId || activeBookingId(rideId, userId) != 0L

    fun messages(rideId: Long, afterId: Long): List<Message> =
        readableDatabase.rawQuery(
            "SELECT m.id, m.sender_id, IFNULL(u.name, ''), m.body, m.created_ms FROM messages m " +
                "LEFT JOIN users u ON u.id = m.sender_id WHERE m.ride_id = ? AND m.id > ? ORDER BY m.id",
            arrayOf(rideId.toString(), afterId.toString())
        ).use { c ->
            val out = ArrayList<Message>()
            while (c.moveToNext()) out.add(Message(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getLong(4)))
            out
        }

    /** False when [userId] is not on the ride. */
    fun sendMessage(rideId: Long, userId: Long, body: String): Boolean {
        if (!onRide(rideId, userId)) return false
        writableDatabase.insert("messages", null, ContentValues().apply {
            put("ride_id", rideId); put("sender_id", userId); put("body", body); put("created_ms", System.currentTimeMillis())
        })
        return true
    }

    fun setLocation(rideId: Long, lat: Double, lon: Double) {
        writableDatabase.insertWithOnConflict("ride_locations", null, ContentValues().apply {
            put("ride_id", rideId); put("lat", lat); put("lon", lon); put("updated_ms", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun clearLocation(rideId: Long) {
        writableDatabase.delete("ride_locations", "ride_id = ?", arrayOf(rideId.toString()))
    }

    fun location(rideId: Long): DriverSpot? =
        readableDatabase.rawQuery("SELECT lat, lon, updated_ms FROM ride_locations WHERE ride_id = ?", arrayOf(rideId.toString())).use {
            if (it.moveToFirst()) DriverSpot(it.getDouble(0), it.getDouble(1), it.getLong(2)) else null
        }

    /** A user's name, or an empty string. */
    fun nameOf(userId: Long): String =
        readableDatabase.rawQuery("SELECT name FROM users WHERE id = ?", arrayOf(userId.toString())).use {
            if (it.moveToFirst()) it.getString(0) else ""
        }

    // ---------- online database (Supabase) ----------

    /** The Supabase id of a local account, or null for an account that only exists on this phone. */
    fun remoteId(localId: Long): String? =
        readableDatabase.rawQuery("SELECT remote_id FROM users WHERE id = ?", arrayOf(localId.toString())).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null
        }

    /** The local id of a Supabase account already on this phone, or -1. */
    fun findRemote(remoteId: String): Long =
        readableDatabase.rawQuery("SELECT id FROM users WHERE remote_id = ?", arrayOf(remoteId)).use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        }

    /** The local id for a Supabase account, adding or updating its row. */
    fun localUser(remoteId: String, name: String, email: String? = null): Long {
        val db = writableDatabase
        val existing = db.rawQuery("SELECT id FROM users WHERE remote_id = ?", arrayOf(remoteId)).use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        }
        val cv = ContentValues().apply {
            put("name", name)
            // Other people's emails are private, so they get a placeholder that is never shown.
            put("email", (email ?: "$remoteId@uniride.online").lowercase())
        }
        if (email != null) {
            // An account made on this phone before the online database: link it instead of adding a copy.
            val local = db.rawQuery("SELECT id FROM users WHERE email = ? AND remote_id IS NULL", arrayOf(email.lowercase())).use {
                if (it.moveToFirst()) it.getLong(0) else -1L
            }
            if (local > 0 && existing < 0) {
                cv.put("remote_id", remoteId)
                db.update("users", cv, "id = ?", arrayOf(local.toString()))
                return local
            }
            // Both exist: move the old phone-only copy out of the way, so the email stays unique.
            if (local > 0) db.execSQL("UPDATE users SET email = 'old.' || id || '.' || email WHERE id = ?", arrayOf<Any>(local))
        }
        if (existing > 0) {
            db.update("users", cv, "id = ?", arrayOf(existing.toString()))
            return existing
        }
        cv.put("remote_id", remoteId)
        cv.put("salt", "")
        cv.put("hash", "")
        return db.insert("users", null, cv)
    }

    /**
     * Replaces this phone's copy of rides, bookings, ratings, reports and blocks with what Supabase sent.
     * Ride ids are Supabase's own, so a ride keeps its id on every phone. [me] is the logged-in profile.
     */
    /** Copies the map spots of a Supabase row, when it has them. */
    private fun ContentValues.putCloudSpots(j: org.json.JSONObject) {
        for (col in listOf("o_lat", "o_lon", "d_lat", "d_lon")) if (j.has(col) && !j.isNull(col)) put(col, j.getDouble(col))
    }

    /** Copies why and when a ride or booking was cancelled, when Supabase has those columns. */
    private fun ContentValues.putCancel(j: org.json.JSONObject) {
        if (j.has("cancel_reason") && !j.isNull("cancel_reason")) put("cancel_reason", j.getString("cancel_reason"))
        if (j.has("cancelled_ms") && !j.isNull("cancelled_ms")) put("cancelled_ms", j.getLong("cancelled_ms"))
        if (j.has("started_ms") && !j.isNull("started_ms")) put("started_ms", j.getLong("started_ms"))
        if (j.has("ended_ms") && !j.isNull("ended_ms")) put("ended_ms", j.getLong("ended_ms"))
    }

    fun applyCloud(snap: CloudSnapshot) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ids = HashMap<String, Long>()
            fun uid(remote: String): Long = ids[remote] ?: localUser(remote, "").also { ids[remote] = it }
            snap.me?.let { m ->
                val me = localUser(m.getString("id"), m.optString("name"), m.optString("email"))
                ids[m.getString("id")] = me
                db.update("users", ContentValues().apply {
                    for (k in listOf("phone", "em_name", "em_phone", "car_model", "car_colour", "car_plate")) put(k, m.optString(k))
                }, "id = ?", arrayOf(me.toString()))
            }
            for (d in snap.drivers) if (d.getString("id") !in ids) ids[d.getString("id")] = localUser(d.getString("id"), d.optString("name"))
            for (d in snap.drivers) {
                db.update("users", ContentValues().apply {
                    for (k in listOf("car_model", "car_colour", "car_plate")) put(k, d.optString(k))
                    if (d.has("trips") && !d.isNull("trips")) put("trips", d.getInt("trips"))
                }, "id = ?", arrayOf(uid(d.getString("id")).toString()))
            }
            for (t in listOf("requests", "bookings", "ratings", "reports", "blocks", "rides")) db.delete(t, null, null)
            for (r in snap.rides) db.insert("rides", null, ContentValues().apply {
                put("id", r.getLong("id")); put("driver_id", uid(r.getString("driver_id")))
                put("origin", r.getString("origin")); put("dest", r.getString("dest"))
                put("depart_ms", r.getLong("depart_ms")); put("seats_total", r.getInt("seats_total"))
                put("seats_left", r.getInt("seats_left")); put("km", r.getDouble("km"))
                put("rate_cents", r.getInt("rate_cents")); put("type", r.getString("type"))
                put("women_only", if (r.optBoolean("women_only")) 1 else 0)
                putCloudSpots(r)
                putCancel(r)
            })
            for (b in snap.bookings) db.insert("bookings", null, ContentValues().apply {
                put("id", b.getLong("id")); put("ride_id", b.getLong("ride_id")); put("user_id", uid(b.getString("user_id")))
                put("created_ms", b.getLong("created_ms")); put("status", b.getString("status"))
                putCancel(b)
            })
            for (g in snap.ratings) db.insert("ratings", null, ContentValues().apply {
                put("id", g.getLong("id")); put("ride_id", g.getLong("ride_id")); put("rater_id", uid(g.getString("rater_id")))
                put("driver_id", uid(g.getString("driver_id"))); put("stars", g.getInt("stars"))
                put("tags", g.optString("tags")); put("comment", g.optString("comment")); put("created_ms", g.getLong("created_ms"))
            })
            for (p in snap.reports) db.insert("reports", null, ContentValues().apply {
                put("id", p.getLong("id")); put("ride_id", p.getLong("ride_id")); put("reporter_id", uid(p.getString("reporter_id")))
                put("driver_id", uid(p.getString("driver_id"))); put("reason", p.getString("reason")); put("created_ms", p.getLong("created_ms"))
            })
            for (q in snap.requests) db.insert("requests", null, ContentValues().apply {
                put("id", q.getLong("id")); put("rider_id", uid(q.getString("rider_id")))
                put("origin", q.getString("origin")); put("dest", q.getString("dest"))
                put("depart_ms", q.getLong("depart_ms")); put("km", q.getDouble("km")); put("status", q.getString("status"))
                if (!q.isNull("ride_id")) put("ride_id", q.getLong("ride_id"))
                put("created_ms", q.getLong("created_ms"))
                putCloudSpots(q)
            })
            for (k in snap.blocks) db.insert("blocks", null, ContentValues().apply {
                put("user_id", uid(k.getString("user_id"))); put("driver_id", uid(k.getString("driver_id")))
            })
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
