package my.edu.utar.uniride

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class User(val id: Long, val name: String, val email: String)

/** A passenger asking for a ride. A driver who accepts it gets a ride with the passenger already booked. */
data class RideRequest(
    val id: Long,
    val riderId: Long,
    val riderName: String,
    val origin: String,
    val dest: String,
    val departMs: Long,
    val km: Double,
    val status: String,      // OPEN, ACCEPTED or CANCELLED
    val rideId: Long = 0L,   // the ride made when a driver accepted
    val pickup: Place? = null,   // exact spots chosen on the map, when the user set them
    val dropoff: Place? = null
)

data class Ride(
    val id: Long,
    val driverId: Long,
    val driverName: String,
    val origin: String,
    val dest: String,
    val departMs: Long,
    val seatsTotal: Int,
    val seatsLeft: Int,
    val km: Double,
    val rateCents: Int,
    val type: String,
    val rating: Double = 0.0,
    val womenOnly: Boolean = false,
    val bookingId: Long = 0L,
    val pickup: Place? = null,   // exact spots chosen on the map, when the driver set them
    val dropoff: Place? = null,
    val cancelReason: String? = null   // set when the driver cancelled the ride (a key of Rules.CANCEL_REASONS)
) {
    val cancelled get() = cancelReason != null
}

/** The user's own phone number and emergency contact (all optional). */
data class Contact(val phone: String = "", val emName: String = "", val emPhone: String = "") {
    val hasEmergency get() = emName.isNotBlank() && emPhone.isNotBlank()
}

/** A driver's car, shown to riders so they know what to look for. All optional. */
data class Car(val model: String = "", val colour: String = "", val plate: String = "") {
    val isSet get() = model.isNotBlank() || plate.isNotBlank()

    /** "White Perodua Myvi · AKN 4821" */
    fun describe(): String = listOf(listOf(colour, model).filter { it.isNotBlank() }.joinToString(" "), plate)
        .filter { it.isNotBlank() }.joinToString(" · ")
}

data class Place(val name: String, val lat: Double, val lon: Double)

/** One message in a ride's chat. [atMs] is when it was sent. */
data class Message(val id: Long, val senderId: Long, val senderName: String, val body: String, val atMs: Long)

/** Where the driver was at [atMs], while they share their live location. */
data class DriverSpot(val lat: Double, val lon: Double, val atMs: Long)

data class Impact(val rides: Int, val km: Double, val co2: Double, val saved: Double)

object Rules {
    const val COST_PER_KM = 0.60
    /** Every seat starts at RM1.00, so a short ride round the corner is never just a few sen. */
    const val BASE_CENTS = 100
    const val CO2_PER_KM = 0.17
    /** UniRide is for trips around the Kampar campus: a ride or request can be at most this long. */
    const val MAX_KM = 30.0

    /** Why a driver or passenger cancels, saved as these keys; shown with [cancelText]. */
    val CANCEL_REASONS = listOf("emergency", "car_trouble", "plans_changed", "other")

    fun cancelText(ctx: android.content.Context, key: String?): String = ctx.getString(
        when (key) {
            "emergency" -> R.string.reason_emergency
            "car_trouble" -> R.string.reason_car
            "plans_changed" -> R.string.reason_plans
            else -> R.string.reason_other
        }
    )
    val DOMAINS = listOf("@1utar.my", "@utar.edu.my")

    /** A phone number: 8 to 15 digits, allowing spaces, dashes and a leading +. */
    fun isPhone(s: String): Boolean {
        val t = s.trim()
        if (!Regex("""\+?[0-9 -]+""").matches(t)) return false
        return t.count { it.isDigit() } in 8..15
    }

    /** Upper case with single spaces, e.g. "akn  4821" becomes "AKN 4821". */
    fun plate(s: String): String = s.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    /** A Malaysian-style plate: letters then digits, optionally a letter at the end (e.g. "WVB 3307", "PKA 1295 A"). */
    fun isPlate(s: String): Boolean = Regex("[A-Z]{1,3} ?[0-9]{1,4} ?[A-Z]?").matches(plate(s))

    const val MIN_PASSWORD = 8

    /** Why a password is not allowed (a string id), or 0 when it is fine: 8+ characters with a letter and a digit. */
    fun passwordProblem(p: String): Int = when {
        p.length < MIN_PASSWORD -> R.string.err_password_short
        p.none { it.isLetter() } || p.none { it.isDigit() } -> R.string.err_password_mix
        else -> 0
    }

    /** 0 = weak, 1 = okay, 2 = strong. Longer passwords and a mix of letter cases, digits and symbols score higher. */
    fun passwordStrength(p: String): Int {
        if (passwordProblem(p) != 0) return 0
        var kinds = 0
        if (p.any { it.isLowerCase() }) kinds++
        if (p.any { it.isUpperCase() }) kinds++
        if (p.any { it.isDigit() }) kinds++
        if (p.any { !it.isLetterOrDigit() }) kinds++
        return if (p.length >= 12 || kinds >= 4 || (p.length >= 10 && kinds >= 3)) 2 else 1
    }

    fun isCampusEmail(email: String): Boolean {
        val e = email.trim().lowercase(Locale.ROOT)
        return DOMAINS.any { e.endsWith(it) && e.length > it.length }
    }

    /** rate (RM) = RM1.00 + (km x cost per km) / (seats offered + 1), rounded to the nearest 10 sen */
    fun rateCents(km: Double, seatsOffered: Int): Int =
        ((BASE_CENTS + km * COST_PER_KM * 100.0 / (seatsOffered + 1)) / 10.0).roundToInt() * 10

    /** Every ride is a trip around campus; the type column stays for older databases. */
    fun typeFor(@Suppress("UNUSED_PARAMETER") km: Double): String = "COMMUTE"

    fun kmText(km: Double): String = String.format(Locale.US, "%.1f km", km)

    fun rm(cents: Int): String = String.format(Locale.US, "RM%.2f", cents / 100.0)

    fun whenText(ms: Long): String =
        localDate("EEEdMMMjmm", ms)

    /** Formats [ms] with the best pattern for the app's language, e.g. "Fri 4 Dec" or "12月4日周五". */
    fun localDate(skeleton: String, ms: Long): String {
        val loc = Locale.getDefault()
        return SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(loc, skeleton), loc).format(Date(ms))
    }
}

/** Demo places around UTAR Kampar. Coordinates are approximate. */
object Places {
    /** The main places students travel between. Matching a part of a name ("west") prefers these. */
    val main = listOf(
        Place("UTAR Kampar Campus", 4.3382, 101.1390),
        Place("Westlake", 4.3313, 101.1348),
        Place("Unisuites", 4.32784, 101.14782),
        Place("Meadow Park", 4.31582, 101.12403),
        Place("Champs Elysees", 4.32234, 101.12492),
        Place("Stanford", 4.3355, 101.1470),
        Place("Taman Mahsuri Impian", 4.32808, 101.15182),
        Place("Kampar Town", 4.3070, 101.1500),
        Place("Gopeng", 4.4710, 101.1660),
        Place("Tapah", 4.1980, 101.2610)
    )

    /** Exact spots on and around campus, taken from OpenStreetMap, so a pin lands on the right building. */
    val spots = listOf(
        Place("UTAR Block N (FICT)", 4.33874, 101.13671),
        Place("UTAR Block P (FAS)", 4.33849, 101.13719),
        Place("UTAR Library", 4.33972, 101.14303),
        Place("UTAR Administration Block", 4.33963, 101.14358),
        Place("UTAR FEGT", 4.33863, 101.14355),
        Place("UTAR FSc", 4.33795, 101.14375),
        Place("UTAR FBF", 4.34095, 101.14300),
        Place("UTAR Lecture Complex I (IDK)", 4.34078, 101.14262),
        Place("UTAR Lecture Complex II", 4.34175, 101.14005),
        Place("UTAR Learning Complex I", 4.33626, 101.14119),
        Place("UTAR Heritage Hall", 4.33517, 101.14118),
        Place("UTAR Grand Hall", 4.34029, 101.13768),
        Place("UTAR Student Pavilion I", 4.33723, 101.14235),
        Place("UTAR Student Pavilion II", 4.34200, 101.14125),
        Place("Hospital UTAR", 4.33575, 101.13371),
        Place("Unisuites Block A", 4.32712, 101.14766),
        Place("Unisuites Block B", 4.32765, 101.14767),
        Place("Unisuites Block C", 4.32825, 101.14779),
        Place("Unisuites Block D", 4.32906, 101.14800),
        Place("Kampar Lake Campus Condominium", 4.33194, 101.14552),
        Place("Westlake Villas", 4.32717, 101.13251),
        Place("Kampus West City Condo", 4.32467, 101.12983),
        Place("The Trails of Kampar", 4.31992, 101.12363),
        Place("Kampar Putra", 4.32128, 101.12992),
        Place("Kampar Putra Sentral", 4.31736, 101.13153),
        Place("Kampar Bus Terminal", 4.31586, 101.14914),
        Place("Grand Kampar Hotel", 4.32754, 101.14528),
        Place("Lotus's Kampar", 4.33489, 101.15403),
        Place("Econsave Kampar", 4.32737, 101.14701),
        Place("McDonald's Kampar", 4.32631, 101.14472),
        Place("Hospital Kampar", 4.31222, 101.15694),
        Place("MH UniLodge", 4.32963, 101.15449)
    )

    val all = main + spots

    /** Words of a name, lower case, without punctuation: "Lotus's Kampar" -> [lotuss, kampar]. */
    fun words(text: String): List<String> =
        text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]"), "").split(Regex("\\s+")).filter { it.isNotEmpty() }

    /**
     * Whether every typed word starts a different word of [name]: "uni b" fits "Unisuites Block B",
     * "utar block b" does not fit "UTAR Block N", and "lib" fits "UTAR Library".
     */
    fun fits(name: String, typed: String): Boolean {
        val want = words(typed)
        if (want.isEmpty()) return false
        val left = words(name).toMutableList()
        // Longer typed words first, so a short one ("b") cannot take the word a long one needs.
        for (w in want.sortedByDescending { it.length }) {
            val i = left.indexOfFirst { it.startsWith(w) }
            if (i < 0) return false
            left.removeAt(i)
        }
        return true
    }

    /** Our places that fit [typed], best first: the exact name, then names that start with it, then shorter names. */
    fun matching(typed: String): List<Place> {
        val t = words(typed).joinToString(" ")
        return all.filter { fits(it.name, typed) }.sortedWith(compareBy(
            { words(it.name).joinToString(" ") != t },
            { !words(it.name).joinToString(" ").startsWith(t) },
            { it !in main },
            { it.name.length }))
    }

    /** Our own place, or one this phone has already looked up on the map ([Geo]); null if neither. */
    fun find(name: String): Place? = Geo.cached(name)

    /** For the app's own demo places, which are always known. */
    fun get(name: String): Place = all.first { it.name == name }

    fun names(): List<String> = all.map { it.name }

    fun haversineKm(a: Place, b: Place): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return r * 2 * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Road distance is usually longer than the straight line; 1.3 is a rough factor. */
    fun estimateRoadKm(a: Place, b: Place): Double = haversineKm(a, b) * 1.3
}
