package my.edu.utar.uniride.logic

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.util.dp

/**
 * A user's level, shown as a small badge next to their name: Bronze from the start, then Silver, Gold
 * and Platinum as they share more trips. A trip is a ride they took, or a ride they drove that had at
 * least one passenger, once it has left and was not cancelled.
 */
enum class Level(val from: Int, val title: Int, val top: Int, val bottom: Int, val edge: Int, val ink: Int) {
    BRONZE(0, R.string.level_bronze, 0xFFF6D2AE.toInt(), 0xFFD08B4F.toInt(), 0xFFA8622B.toInt(), 0xFF4A2709.toInt()),
    SILVER(5, R.string.level_silver, 0xFFFBFCFD.toInt(), 0xFFB8C0C9.toInt(), 0xFF8D96A0.toInt(), 0xFF333A42.toInt()),
    GOLD(15, R.string.level_gold, 0xFFFFEFA6.toInt(), 0xFFEBB72A.toInt(), 0xFFC08F0B.toInt(), 0xFF4F3A00.toInt()),
    PLATINUM(30, R.string.level_platinum, 0xFFF1E9FF.toInt(), 0xFF9FD9EC.toInt(), 0xFF6E8FD6.toInt(), 0xFF22305E.toInt());

    /** The next level up, or null at Platinum. */
    val next: Level? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun of(trips: Int): Level = entries.last { trips >= it.from }
    }
}

object Levels {

    /** How many trips this user has shared, as far as this phone knows (Supabase sends everyone's count). */
    fun trips(db: Db, uid: Long): Int = maxOf(db.sharedTripCount(uid), db.knownTrips(uid))

    fun of(db: Db, uid: Long): Level = Level.of(trips(db, uid))

    /** Turns [v] into the little badge: a metal-coloured pill with a shield, e.g. "Gold". */
    fun badge(v: TextView, level: Level, big: Boolean = false) {
        val ctx = v.context
        v.text = ctx.getString(level.title)
        v.contentDescription = ctx.getString(R.string.level_desc, ctx.getString(level.title))
        v.textSize = if (big) 12f else 10.5f
        v.typeface = ctx.resources.getFont(R.font.jakarta_extrabold)
        v.setTextColor(level.ink)
        v.gravity = Gravity.CENTER_VERTICAL
        v.isAllCaps = false
        v.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(level.top, level.bottom)).apply {
            cornerRadius = ctx.dp(20).toFloat()
            setStroke(ctx.dp(1), level.edge)
        }
        val icon = ctx.getDrawable(R.drawable.ic_level)!!.mutate()
        icon.setTint(level.edge)
        val size = ctx.dp(if (big) 15 else 13)
        icon.setBounds(0, 0, size, size)
        v.setCompoundDrawablesRelative(icon, null, null, null)
        v.compoundDrawablePadding = ctx.dp(3)
        v.setPadding(ctx.dp(6), ctx.dp(if (big) 3 else 2), ctx.dp(9), ctx.dp(if (big) 3 else 2))
        // A soft glow under Gold and Platinum so the top levels stand out a little.
        v.elevation = if (level.ordinal >= Level.GOLD.ordinal) ctx.dp(2).toFloat() else 0f
    }

    /** "3 more trips to Silver", or that the top level is reached. */
    fun progressText(ctx: Context, trips: Int): String {
        val next = Level.of(trips).next ?: return ctx.getString(R.string.level_top)
        val left = next.from - trips
        return ctx.resources.getQuantityString(R.plurals.level_next, left, left, ctx.getString(next.title))
    }

    /** What each level needs, for the pop-up behind the badge. */
    fun howText(ctx: Context): String = ctx.getString(R.string.level_how,
        Level.SILVER.from, Level.GOLD.from, Level.PLATINUM.from)
}
