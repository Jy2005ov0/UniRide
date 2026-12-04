package my.edu.utar.uniride

import java.util.Calendar

/** One trip the user shared, as a rider or as the driver (with [riders] people in the car). */
data class SharedTrip(val ride: Ride, val asDriver: Boolean, val riders: Int)

/** A medal with three tiers. [value] is the user's progress; [tiers] are the bronze, silver and gold targets. */
data class Medal(val key: String, val title: Int, val unit: Int, val value: Double, val tiers: DoubleArray) {
    /** 0 = none yet, 1 = bronze, 2 = silver, 3 = gold. */
    val tier: Int get() = tiers.count { value >= it }
    val next: Double? get() = tiers.firstOrNull { value < it }
    /** Progress from the last tier reached to the next one, 0..1. */
    val progress: Float
        get() {
            val n = next ?: return 1f
            val from = if (tier == 0) 0.0 else tiers[tier - 1]
            return ((value - from) / (n - from)).toFloat().coerceIn(0f, 1f)
        }
}

data class Achievement(val key: String, val title: Int, val desc: Int, val done: Boolean)

/** Everything the Impact tab shows besides the totals. */
data class Rewards(
    val currentStreak: Int,
    val bestStreak: Int,
    val medals: List<Medal>,
    val achievements: List<Achievement>
)

/**
 * Streaks, medals and achievements, worked out from the user's shared trips. A day counts for a
 * streak when the user shared at least one trip that day; a streak is a run of such days in a row.
 */
object RewardRules {

    fun compute(trips: List<SharedTrip>, co2Kg: Double, ratingsGiven: Int, hasEmergency: Boolean, now: Long = System.currentTimeMillis()): Rewards {
        val days = trips.map { dayIndex(it.ride.departMs) }.toSortedSet()
        var best = 0
        var run = 0
        var prev = Long.MIN_VALUE
        for (d in days) {
            run = if (d == prev + 1) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        // The current streak is the run that ends today or yesterday.
        val today = dayIndex(now)
        var current = 0
        var d = if (today in days) today else today - 1
        while (d in days) { current++; d-- }

        val driven = trips.count { it.asDriver }
        val medals = listOf(
            Medal("trips", R.string.medal_trips, R.string.unit_trips, trips.size.toDouble(), doubleArrayOf(3.0, 10.0, 25.0)),
            Medal("co2", R.string.medal_co2, R.string.unit_kg, co2Kg, doubleArrayOf(2.0, 10.0, 25.0)),
            Medal("streak", R.string.medal_streak, R.string.unit_days, best.toDouble(), doubleArrayOf(3.0, 7.0, 14.0)),
            Medal("driver", R.string.medal_driver, R.string.unit_drives, driven.toDouble(), doubleArrayOf(1.0, 5.0, 15.0))
        )

        fun cal(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }
        val peak = trips.count { Matcher.isPeak(cal(it.ride.departMs)) }
        val early = trips.any { cal(it.ride.departMs).get(Calendar.HOUR_OF_DAY) < 8 }
        val long = trips.any { it.ride.type == "LONG" }
        val fullCar = trips.any { it.asDriver && it.ride.seatsLeft == 0 }
        val weekKg = trips.groupBy { dayIndex(it.ride.departMs) / 7 }
            .values.maxOfOrNull { week -> week.sumOf { t -> t.ride.km * Rules.CO2_PER_KM * (if (t.asDriver) t.riders else 1) } } ?: 0.0
        val achievements = listOf(
            Achievement("first", R.string.ach_first, R.string.ach_first_d, trips.isNotEmpty()),
            Achievement("early", R.string.ach_early, R.string.ach_early_d, early),
            Achievement("peak", R.string.ach_peak, R.string.ach_peak_d, peak >= 5),
            Achievement("long", R.string.ach_long, R.string.ach_long_d, long),
            Achievement("green_week", R.string.ach_week, R.string.ach_week_d, weekKg >= 1.0),
            Achievement("full_car", R.string.ach_full, R.string.ach_full_d, fullCar),
            Achievement("reviewer", R.string.ach_reviewer, R.string.ach_reviewer_d, ratingsGiven >= 3),
            Achievement("safety", R.string.ach_safety, R.string.ach_safety_d, hasEmergency)
        )
        return Rewards(current, best, medals, achievements)
    }

    /** Days since 1970 in the phone's time zone, so "a day" matches the user's calendar. */
    fun dayIndex(ms: Long): Long {
        val tz = java.util.TimeZone.getDefault()
        return Math.floorDiv(ms + tz.getOffset(ms), 86_400_000L)
    }
}
