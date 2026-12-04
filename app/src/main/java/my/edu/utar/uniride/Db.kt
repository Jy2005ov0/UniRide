package my.edu.utar.uniride

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Local storage: users, rides, bookings, ratings, reports and blocks in SQLite. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "uniride.db", null, 2) {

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
        onUpgrade(db, 1, 2)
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
        bookingId = if (bookingIdCol >= 0) c.getLong(bookingIdCol) else 0L
    )

    private val rideCols =
        "r.id, r.driver_id, u.name, r.origin, r.dest, r.depart_ms, r.seats_total, r.seats_left, r.km, r.rate_cents, r.type, " +
            "(SELECT AVG(stars) FROM ratings WHERE driver_id = r.driver_id), r.women_only"

    fun postRide(
        driverId: Long, origin: String, dest: String, departMs: Long, seats: Int, km: Double,
        womenOnly: Boolean = false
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
        }
        return writableDatabase.insert("rides", null, cv)
    }

    fun searchRides(from: String?, to: String?, type: String?, userId: Long): List<Ride> {
        // Rides from drivers this user blocked are left out.
        val where = StringBuilder(
            "r.depart_ms > ? AND r.driver_id != ? AND r.driver_id NOT IN (SELECT driver_id FROM blocks WHERE user_id = ?)"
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

    /** 0 = booked, 1 = full, 2 = already booked, 3 = own ride, 4 = not found, 5 = driver blocked. */
    fun book(rideId: Long, userId: Long): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ride = getRide(rideId)
            val code = when {
                ride == null -> 4
                ride.driverId == userId -> 3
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

    fun cancel(rideId: Long, userId: Long): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val bid = activeBookingId(rideId, userId)
            if (bid == 0L) return false
            db.execSQL("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", arrayOf<Any>(bid))
            db.execSQL("UPDATE rides SET seats_left = seats_left + 1 WHERE id = ?", arrayOf<Any>(rideId))
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun myBookings(userId: Long): List<Ride> {
        val c = readableDatabase.rawQuery(
            "SELECT $rideCols, b.id FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "JOIN users u ON u.id = r.driver_id WHERE b.user_id = ? AND b.status = 'BOOKED' ORDER BY r.depart_ms",
            arrayOf(userId.toString())
        )
        val out = ArrayList<Ride>()
        c.use { while (it.moveToNext()) out.add(rideFrom(it, 13)) }
        return out
    }

    /** Impact of the rides this user has taken as a passenger. */
    fun impact(userId: Long): Impact {
        var rides = 0
        var km = 0.0
        var saved = 0.0
        for (r in myBookings(userId)) {
            rides++
            km += r.km
            saved += r.km * Rules.COST_PER_KM - r.rateCents / 100.0
        }
        return Impact(rides, km, km * Rules.CO2_PER_KM, saved)
    }

    /**
     * CO2 saved (kg) in each of the last [weeks] weeks, oldest first, counted from when the seat was booked.
     */
    fun weeklyCo2(userId: Long, weeks: Int = 4): FloatArray {
        val out = FloatArray(weeks)
        val week = 7L * 24 * 3600 * 1000
        val now = System.currentTimeMillis()
        val c = readableDatabase.rawQuery(
            "SELECT b.created_ms, r.km FROM bookings b JOIN rides r ON r.id = b.ride_id " +
                "WHERE b.user_id = ? AND b.status = 'BOOKED' AND b.created_ms > ?",
            arrayOf(userId.toString(), (now - weeks * week).toString())
        )
        c.use {
            while (it.moveToNext()) {
                val ago = ((now - it.getLong(0)) / week).toInt().coerceIn(0, weeks - 1)
                out[weeks - 1 - ago] += (it.getDouble(1) * Rules.CO2_PER_KM).toFloat()
            }
        }
        return out
    }

    /** How many rides this driver has posted. */
    fun ridesBy(driverId: Long): Int {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM rides WHERE driver_id = ?", arrayOf(driverId.toString()))
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    // ---------- ratings ----------

    /** Stores a rating (1-5), or updates it when this rider already rated this ride. */
    fun rate(rideId: Long, raterId: Long, driverId: Long, stars: Int) {
        val cv = ContentValues().apply {
            put("ride_id", rideId)
            put("rater_id", raterId)
            put("driver_id", driverId)
            put("stars", stars)
        }
        writableDatabase.insertWithOnConflict("ratings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun myRating(rideId: Long, raterId: Long): Int {
        val c = readableDatabase.rawQuery(
            "SELECT stars FROM ratings WHERE ride_id = ? AND rater_id = ?",
            arrayOf(rideId.toString(), raterId.toString())
        )
        return c.use { if (it.moveToFirst()) it.getInt(0) else 0 }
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
        val h = 3600_000L
        val now = System.currentTimeMillis()
        fun add(d: Int, o: String, t: String, inMs: Long, seats: Int, women: Boolean = false): Long {
            val km = Places.estimateRoadKm(Places.find(o), Places.find(t))
            return postRide(ids[d], o, t, now + inMs, seats, km, women)
        }
        val r0 = add(0, "Westlake", "UTAR Kampar Campus", 20 * h, 3)
        add(0, "Taman Mahsuri Impian", "UTAR Kampar Campus", 44 * h, 3)
        val r1 = add(1, "Unisuites", "UTAR Kampar Campus", 22 * h, 3)
        add(1, "UTAR Kampar Campus", "Ipoh", 50 * h, 3)
        val r2 = add(2, "UTAR Kampar Campus", "Kuala Lumpur", 72 * h, 3)
        add(2, "Meadow Park", "UTAR Kampar Campus", 25 * h, 2)
        add(2, "Champs Elysees", "UTAR Kampar Campus", 28 * h, 3)
        add(1, "Stanford", "UTAR Kampar Campus", 47 * h, 3, women = true)
        add(0, "UTAR Kampar Campus", "Penang (George Town)", 96 * h, 3)
        // demo ratings so drivers already have a score
        rate(r0, ids[1], ids[0], 5); rate(r0, ids[2], ids[0], 4)
        rate(r1, ids[0], ids[1], 5); rate(r1, ids[2], ids[1], 5)
        rate(r2, ids[0], ids[2], 4); rate(r2, ids[1], ids[2], 4)
    }
}
