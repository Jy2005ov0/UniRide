package my.edu.utar.uniride.logic

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.service.Reminders
import my.edu.utar.uniride.ui.ride.RideDetailActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp

/** One line in the activity feed. [who] is the other person (driver, rider or rater). */
data class FeedItem(
    val kind: Int,
    val timeMs: Long,
    val who: String,
    val rideId: Long,
    val origin: String,
    val dest: String,
    val stars: Int = 0,
    val comment: String = ""
) {
    companion object {
        const val LEAVING_SOON = 0   // a ride the user is on leaves within a day
        const val TO_RATE = 1        // a past ride the user has not rated yet
        const val MY_BOOKING = 2
        const val RIDER_JOINED = 3   // someone booked a seat on the user's ride
        const val RATED_ME = 4
        const val RIDE_CANCELLED = 5 // the driver cancelled a ride the user booked ([comment] = reason key)
        const val RIDER_LEFT = 6     // a passenger cancelled their seat on the user's ride ([comment] = reason key)
    }
}

/**
 * The bell on Find: "Needs you" (rides leaving soon, trips to rate) and recent activity
 * (seats booked, riders joining your rides, ratings you got). New items since the last look are counted on the bell.
 */
object Feed {
    private const val PREFS = "feed"
    private const val DAY = 86_400_000L

    /** Rides leaving within a day, and finished rides from the last two weeks not yet rated. */
    fun needsYou(db: Db, uid: Long, now: Long = System.currentTimeMillis()): List<FeedItem> {
        val out = ArrayList<FeedItem>()
        for (r in Reminders.upcoming(db, uid, now).filter { it.departMs - now < DAY }.sortedBy { it.departMs })
            out.add(FeedItem(FeedItem.LEAVING_SOON, r.departMs, r.driverName, r.id, r.origin, r.dest))
        for (r in db.myBookings(uid).filter { it.departMs < now && now - it.departMs < 14 * DAY && db.myRating(it.id, uid) == 0 }
            .filter { !it.cancelled }.sortedByDescending { it.departMs })
            out.add(FeedItem(FeedItem.TO_RATE, r.departMs, r.driverName, r.id, r.origin, r.dest))
        return out
    }

    private fun lastSeen(ctx: Context, uid: Long) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("seen_$uid", 0L)

    /** The number on the bell: things that need the user plus events from other people since the last look. */
    fun unread(ctx: Context, db: Db, uid: Long): Int {
        if (uid < 0) return 0
        val seen = lastSeen(ctx, uid)
        val events = db.feedEvents(uid).count { it.kind != FeedItem.MY_BOOKING && it.timeMs > seen }
        return needsYou(db, uid).size + events
    }

    fun show(activity: Activity, onClosed: () -> Unit) {
        val uid = Session.userId(activity)
        val db = Db(activity)
        val seen = lastSeen(activity, uid)
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("seen_$uid", System.currentTimeMillis()).apply()

        val dialog = Dialog(activity)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(22), activity.dp(12), activity.dp(22), activity.dp(26))
        }
        body.addView(View(activity).apply { setBackgroundResource(R.drawable.bg_handle) },
            LinearLayout.LayoutParams(activity.dp(44), activity.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(TextView(activity).apply {
            setText(R.string.feed_title)
            textSize = 22f
            typeface = activity.resources.getFont(R.font.jakarta_extrabold)
            setTextColor(activity.getColor(R.color.ink))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = activity.dp(12) })

        // A one-tap way to turn reminders on, or a note that they are on.
        val lead = Reminders.leadMinutes(activity)
        body.addView(TextView(activity).apply {
            text = if (lead > 0 && Reminders.canNotify(activity)) activity.getString(R.string.feed_reminders_on, Popup.leadText(activity, lead))
                   else activity.getString(R.string.feed_reminders_off)
            textSize = 13f
            setTextColor(activity.getColor(R.color.text_secondary))
            tag = "feed_reminders"
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = activity.dp(4) })

        var n = 0
        fun open(item: FeedItem) {
            dialog.dismiss()
            activity.startActivity(Intent(activity, RideDetailActivity::class.java)
                .putExtra("ride_id", item.rideId)
                .putExtra("rate", item.kind == FeedItem.TO_RATE))
        }
        val needs = if (uid >= 0) needsYou(db, uid) else emptyList()
        if (needs.isNotEmpty()) {
            body.addView(label(activity, R.string.feed_needs_you))
            for (item in needs) body.addView(row(activity, item, isNew = true, index = n++) { open(item) })
        }
        val events = if (uid >= 0) db.feedEvents(uid) else emptyList()
        if (events.isNotEmpty()) {
            body.addView(label(activity, R.string.feed_recent))
            for (item in events) body.addView(row(activity, item, isNew = item.kind != FeedItem.MY_BOOKING && item.timeMs > seen, index = n++) { open(item) })
        }
        if (n == 0) body.addView(TextView(activity).apply {
            setText(R.string.feed_empty)
            textSize = 14f
            setTextColor(activity.getColor(R.color.text_secondary))
            setBackgroundResource(R.drawable.bg_card)
            setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(16))
            tag = "feed_empty"
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = activity.dp(16) })

        val scroll = ScrollView(activity).apply {
            setBackgroundResource(R.drawable.bg_sheet)
            addView(body)
            tag = "feed_sheet"
        }
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(scroll)
        dialog.setOnDismissListener { onClosed() }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxH = (activity.resources.displayMetrics.heightPixels * 0.8).toInt()
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.45f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            scroll.post { if (scroll.height > maxH) setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH) }
        }
        dialog.show()
        scroll.translationY = activity.dp(300).toFloat()
        scroll.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun label(activity: Activity, text: Int) = TextView(activity, null, 0, R.style.Label).apply {
        setText(text)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = activity.dp(18); bottomMargin = activity.dp(6)
        }
    }

    /** Title and detail for an item, e.g. "Mei Ling booked a seat" / "Westlake → UTAR · 2 h ago". */
    fun texts(ctx: Context, item: FeedItem, now: Long = System.currentTimeMillis()): Pair<String, String> {
        val route = item.origin + " → " + item.dest
        val first = item.who.trim().split(" ").firstOrNull() ?: item.who
        return when (item.kind) {
            FeedItem.LEAVING_SOON -> ctx.getString(R.string.feed_leaving, Fx.until(ctx, item.timeMs).lowercase()) to route
            FeedItem.TO_RATE -> ctx.getString(R.string.feed_to_rate, first) to route
            FeedItem.MY_BOOKING -> ctx.getString(R.string.feed_my_booking, first) to "$route · ${Reviews.ago(ctx, item.timeMs, now)}"
            FeedItem.RIDER_JOINED -> ctx.getString(R.string.feed_rider_joined, first) to "$route · ${Reviews.ago(ctx, item.timeMs, now)}"
            FeedItem.RIDE_CANCELLED -> ctx.getString(R.string.feed_ride_cancelled, first) to
                "${Rules.cancelText(ctx, item.comment)} · $route · ${Reviews.ago(ctx, item.timeMs, now)}"
            FeedItem.RIDER_LEFT -> ctx.getString(R.string.feed_rider_left, first) to
                "${Rules.cancelText(ctx, item.comment)} · $route · ${Reviews.ago(ctx, item.timeMs, now)}"
            else -> ctx.getString(R.string.feed_rated_me, first, "★".repeat(item.stars.coerceIn(0, 5))) to
                (if (item.comment.isNotBlank()) ctx.getString(R.string.quoted, item.comment) + " · " else "") + Reviews.ago(ctx, item.timeMs, now)
        }
    }

    private fun row(activity: Activity, item: FeedItem, isNew: Boolean, index: Int, onTap: () -> Unit): View {
        val (title, sub) = texts(activity, item)
        val (icon, tint) = when (item.kind) {
            FeedItem.LEAVING_SOON -> R.drawable.ic_clock to R.color.emerald
            FeedItem.TO_RATE -> R.drawable.ic_star to R.color.amber
            FeedItem.MY_BOOKING -> R.drawable.ic_check to R.color.emerald
            FeedItem.RIDER_JOINED -> R.drawable.ic_person to R.color.emerald
            FeedItem.RIDE_CANCELLED, FeedItem.RIDER_LEFT -> R.drawable.ic_block to R.color.rose
            else -> R.drawable.ic_star to R.color.amber
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_chip_off)
            setPadding(activity.dp(14), activity.dp(12), activity.dp(14), activity.dp(12))
            tag = "feed_${item.kind}_${item.rideId}"
            contentDescription = "$title. $sub"
        }
        row.addView(ImageView(activity).apply {
            setImageResource(icon)
            setColorFilter(activity.getColor(tint))
            setBackgroundResource(R.drawable.bg_square_cream)
            setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(activity.dp(38), activity.dp(38)))
        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(activity).apply {
            text = title
            textSize = 14f
            typeface = activity.resources.getFont(R.font.jakarta_bold)
            setTextColor(activity.getColor(R.color.ink))
        })
        texts.addView(TextView(activity).apply {
            text = sub
            textSize = 12f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(activity.getColor(R.color.text_secondary))
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = activity.dp(12) })
        if (isNew) row.addView(View(activity).apply { setBackgroundResource(R.drawable.bg_dot_new) },
            LinearLayout.LayoutParams(activity.dp(8), activity.dp(8)).apply { marginStart = activity.dp(8) })
        Fx.pressable(row)
        row.setOnClickListener { onTap() }
        row.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = activity.dp(8)
        }
        Fx.staggerIn(row, index)
        return row
    }
}
