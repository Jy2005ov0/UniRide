package my.edu.utar.uniride.logic

import my.edu.utar.uniride.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object Rules {
    const val COST_PER_KM = 0.60
    /** Every seat starts at RM1.00, so a short ride round the corner is never just a few sen. */
    const val BASE_CENTS = 100
    const val CO2_PER_KM = 0.17
    /** UniRide is for trips around the Kampar campus: a ride or request can be at most this long. */
    const val MAX_KM = 30.0

    /** Why a driver or passenger cancels, saved as these keys; shown with [cancelText]. */
    val CANCEL_REASONS = listOf("emergency", "car_trouble", "plans_changed", "other")

    /** In the last 30 minutes before a ride leaves, neither the driver nor a passenger can cancel it. */
    const val CANCEL_CUTOFF_MS = 30 * 60_000L

    /** Whether it is too late to cancel [departMs]'s ride (or seat) now. */
    fun tooLateToCancel(departMs: Long, now: Long = System.currentTimeMillis()): Boolean = now >= departMs - CANCEL_CUTOFF_MS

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

    /** How many weeks ahead a repeating ride is posted. */
    const val REPEAT_WEEKS = 4

    /**
     * The departure times for a ride repeated on [days] (Calendar.MONDAY..), same clock time as [firstMs],
     * over the next [REPEAT_WEEKS] weeks, not counting [firstMs] itself.
     */
    fun repeatTimes(firstMs: Long, days: Set<Int>, weeks: Int = REPEAT_WEEKS): List<Long> {
        if (days.isEmpty()) return emptyList()
        val c = java.util.Calendar.getInstance().apply { timeInMillis = firstMs }
        val out = ArrayList<Long>()
        for (i in 1 until weeks * 7) {
            c.add(java.util.Calendar.DAY_OF_MONTH, 1)
            if (c.get(java.util.Calendar.DAY_OF_WEEK) in days) out.add(c.timeInMillis)
        }
        return out
    }

    /** True once the part after @ can no longer become a UTAR domain (so "@gm" is already wrong, "@1ut" is not yet). */
    fun wrongEmailDomain(email: String): Boolean {
        val at = email.indexOf('@')
        if (at < 0) return false
        val typed = email.substring(at).trim().lowercase(Locale.ROOT)
        return typed.length > 1 && DOMAINS.none { it.startsWith(typed) || typed == it }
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
