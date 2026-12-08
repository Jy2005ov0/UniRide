package my.edu.utar.uniride.logic

import my.edu.utar.uniride.data.remote.Geo
import my.edu.utar.uniride.model.Place
import my.edu.utar.uniride.model.Ride
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/** Everything the Filters sheet can set. The defaults mean "no filter". */
data class Filters(
    val type: String? = null,          // kept for older code; every ride is now a trip around campus
    val leaving: Int = ANY,            // ANY, TODAY, TOMORROW or WEEK
    val peakOnly: Boolean = false,
    val womenOnly: Boolean = false,
    val maxCents: Int = 0,             // 0 = any price
    val minSeats: Int = 1,
    val minRating: Double = 0.0,
    val sort: Int = SORT_MATCH
) {
    /** How many filters differ from the defaults (shown on the Filters chip). The ride type has its own chips. */
    val active: Int
        get() = listOf(leaving != ANY, peakOnly, womenOnly, maxCents > 0, minSeats > 1, minRating > 0.0, sort != SORT_MATCH)
            .count { it }

    companion object {
        const val ANY = 0
        const val TODAY = 1
        const val TOMORROW = 2
        const val WEEK = 3
        const val SORT_MATCH = 0
        const val SORT_SOON = 1
        const val SORT_PRICE = 2

        /** Steps of the price slider, in sen. The first, 0, means any price. */
        val PRICE_STEPS = intArrayOf(0, 100, 200, 300, 500, 1000, 2000)
    }
}

/** A ride in the results, with how well it fits the search. */
data class Match(val ride: Ride, val percent: Int, val pickupKm: Double)

/**
 * Finds and ranks rides for a From / To search.
 *
 * A place can be typed in part ("utar", "west"). Rides that start or end within [NEAR_KM] of the
 * chosen places also count, so a rider in Westlake still sees a ride leaving from nearby Unisuites.
 * The match score weighs: route fit 50%, driver rating 20%, price 15%, seats left 10%, leaving soon 5%.
 */
object Matcher {
    const val NEAR_KM = 3.0

    /** The place the user means by [text]: an exact name, or the only place whose name contains it. */
    fun resolve(text: String): Place? {
        val t = text.trim().lowercase(Locale.ROOT)
        if (t.isEmpty()) return null
        Places.all.firstOrNull { it.name.lowercase(Locale.ROOT) == t }?.let { return it }
        // "west" means Westlake (a main place) even though Westlake Villas also contains it.
        val hits = Places.main.filter { it.name.lowercase(Locale.ROOT).contains(t) }
            .ifEmpty { Places.all.filter { it.name.lowercase(Locale.ROOT).contains(t) } }
        return hits.singleOrNull() ?: Geo.cached(text)
    }

    /** How well a ride's place fits what was typed: 1 for the same place, less the further away, null if too far. */
    private fun placeFit(rideName: String, spot: Place?, text: String): Pair<Double, Double>? {
        if (text.isBlank()) return 1.0 to 0.0
        val wanted = resolve(text)
        if (wanted == null) {
            // Not one known place: fall back to matching the name.
            return if (rideName.lowercase(Locale.ROOT).contains(text.trim().lowercase(Locale.ROOT))) 0.9 to 0.0 else null
        }
        if (rideName == wanted.name && spot == null) return 1.0 to 0.0
        val at = spot ?: Places.find(rideName)
            ?: return if (rideName.lowercase(Locale.ROOT).contains(text.trim().lowercase(Locale.ROOT))) 0.9 to 0.0 else null
        val km = Places.haversineKm(at, wanted)
        return if (km <= NEAR_KM) (1.0 - 0.6 * km / NEAR_KM) to km else null
    }

    fun search(rides: List<Ride>, from: String, to: String, f: Filters, now: Long = System.currentTimeMillis()): List<Match> {
        val kept = rides.filter { passes(it, f, now) }
        val cheapest = kept.minOfOrNull { it.rateCents } ?: 0
        val dearest = kept.maxOfOrNull { it.rateCents } ?: 0
        val out = ArrayList<Match>()
        for (r in kept) {
            val a = placeFit(r.origin, r.pickup, from) ?: continue
            val b = placeFit(r.dest, r.dropoff, to) ?: continue
            val route = (a.first + b.first) / 2
            val rating = if (r.rating > 0) r.rating / 5.0 else 0.6
            val price = if (dearest == cheapest) 1.0 else 1.0 - (r.rateCents - cheapest).toDouble() / (dearest - cheapest)
            val seats = (r.seatsLeft / 3.0).coerceAtMost(1.0)
            val hours = (r.departMs - now) / 3_600_000.0
            val soon = (1.0 - hours / (24 * 7)).coerceIn(0.0, 1.0)
            val score = 0.5 * route + 0.2 * rating + 0.15 * price + 0.1 * seats + 0.05 * soon
            out.add(Match(r, (score * 100).roundToInt().coerceIn(0, 100), a.second))
        }
        return when (f.sort) {
            Filters.SORT_SOON -> out.sortedBy { it.ride.departMs }
            Filters.SORT_PRICE -> out.sortedWith(compareBy({ it.ride.rateCents }, { it.ride.departMs }))
            else -> if (from.isBlank() && to.isBlank()) out.sortedBy { it.ride.departMs }
                    else out.sortedWith(compareByDescending<Match> { it.percent }.thenBy { it.ride.departMs })
        }
    }

    fun passes(r: Ride, f: Filters, now: Long): Boolean {
        if (f.type != null && r.type != f.type) return false
        if (f.womenOnly && !r.womenOnly) return false
        if (f.maxCents > 0 && r.rateCents > f.maxCents) return false
        if (r.seatsLeft < f.minSeats) return false
        if (f.minRating > 0 && r.rating < f.minRating) return false
        val c = Calendar.getInstance().apply { timeInMillis = r.departMs }
        if (f.peakOnly && !isPeak(c)) return false
        if (f.leaving != Filters.ANY) {
            val days = dayDiff(now, r.departMs)
            val ok = when (f.leaving) {
                Filters.TODAY -> days == 0
                Filters.TOMORROW -> days == 1
                else -> days in 0..6
            }
            if (!ok) return false
        }
        return true
    }

    /** Peak hours for campus traffic: 7-9 AM and 5-7 PM. */
    fun isPeak(c: Calendar): Boolean {
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return m in 7 * 60 until 9 * 60 || m in 17 * 60 until 19 * 60
    }

    private fun dayDiff(a: Long, b: Long): Int {
        fun start(ms: Long) = Calendar.getInstance().apply {
            timeInMillis = ms
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return ((start(b) - start(a)) / 86_400_000L).toInt()
    }
}
