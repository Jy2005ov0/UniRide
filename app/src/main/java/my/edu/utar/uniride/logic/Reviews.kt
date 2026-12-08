package my.edu.utar.uniride.logic

import my.edu.utar.uniride.R

/** One rider's review of a driver: stars, quick tags and an optional comment. */
data class Review(
    val stars: Int,
    val tags: List<String>,
    val comment: String,
    val createdMs: Long,
    val raterName: String
)

/** What the driver profile shows. [histogram] holds the number of 1..5 star ratings (index 0 = 1 star). */
data class DriverProfile(
    val histogram: IntArray,
    val topTags: List<Pair<String, Int>>,
    val tripsDriven: Int,
    val ridersCarried: Int,
    val recent: List<Review>
) {
    val count get() = histogram.sum()
    val average get() = if (count == 0) 0.0 else histogram.withIndex().sumOf { (i, n) -> (i + 1) * n }.toDouble() / count
}

object Reviews {
    /** Quick tags a rider can add; the labels are in the review_tags string array, in the same order. */
    val TAGS = listOf("on_time", "safe", "friendly", "clean", "smooth", "chat")
    const val MAX_COMMENT = 200

    fun label(ctx: android.content.Context, tag: String): String {
        val i = TAGS.indexOf(tag)
        val labels = ctx.resources.getStringArray(R.array.review_tags)
        return if (i in labels.indices) labels[i] else tag
    }

    /** Only the first name and initial of the last word, e.g. "Mei Ling Tan" -> "Mei Ling T." */
    fun shortName(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.size < 2) return name.trim()
        return parts.dropLast(1).joinToString(" ") + " " + parts.last().first() + "."
    }

    /** "today", "yesterday", "3 days ago", "2 weeks ago", or a date for older reviews. */
    fun ago(ctx: android.content.Context, ms: Long, now: Long = System.currentTimeMillis()): String {
        if (ms <= 0) return ""
        val days = ((now - ms) / 86_400_000L).toInt()
        val r = ctx.resources
        return when {
            days <= 0 -> r.getString(R.string.ago_today)
            days == 1 -> r.getString(R.string.ago_yesterday)
            days < 14 -> r.getQuantityString(R.plurals.ago_days, days, days)
            days < 60 -> r.getQuantityString(R.plurals.ago_weeks, days / 7, days / 7)
            else -> Rules.localDate("dMMMyyyy", ms)
        }
    }
}
