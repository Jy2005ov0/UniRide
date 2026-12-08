package my.edu.utar.uniride.ui.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.logic.Match
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp

/**
 * Rides in the Find list. With [featured] the first ride (the next to leave) gets the dark
 * highlighted card; the rest are white cards with an avatar, seat bars and a price tag.
 * [matches] adds "92% match" (and the distance to the pick-up) when the user searched.
 */
class RideAdapter(
    private val ctx: Context,
    private val items: List<Ride>,
    private val featured: Boolean = false,
    private val matches: Map<Long, Match> = emptyMap()
) : BaseAdapter() {

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = items[position].id
    override fun getViewTypeCount() = 2
    override fun getItemViewType(position: Int) = if (featured && position == 0) 1 else 0

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val big = getItemViewType(position) == 1
        val v = convertView ?: LayoutInflater.from(ctx)
            .inflate(if (big) R.layout.item_ride_featured else R.layout.item_ride, parent, false)
        val r = items[position]
        val time = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(r.departMs))
        val stars = Fx.stars(r)

        Fx.avatar(v.findViewById(R.id.avatar), r.driverName)
        v.findViewById<TextView>(R.id.route).text = r.origin + " → " + r.dest
        v.findViewById<TextView>(R.id.price).text = Rules.rm(r.rateCents)
        val seats = v.findViewById<LinearLayout>(R.id.seats)

        if (big) {
            v.findViewById<TextView>(R.id.tag).text = ctx.getString(R.string.leaving_in, Fx.until(ctx, r.departMs))
            val women = if (r.womenOnly) ctx.getString(R.string.women_only) else ""
            v.findViewById<TextView>(R.id.time).text = listOf(r.driverName, stars, time, women).filter { it.isNotEmpty() }.joinToString(" · ")
            Fx.seatBars(seats, r.seatsTotal, r.seatsLeft, R.drawable.bg_seat_lime, R.drawable.bg_seat_dim)
        } else {
            val day = Rules.localDate("EEEdMMM", r.departMs)
            v.findViewById<TextView>(R.id.time).text = listOf("$day, $time", r.driverName, stars).filter { it.isNotEmpty() }.joinToString(" · ")
            Fx.seatBars(seats, r.seatsTotal, r.seatsLeft, R.drawable.bg_seat_on, R.drawable.bg_seat_off)
            // How well the ride matches the search, and how far its pick-up is from the place typed.
            val m = matches[r.id]
            val matchView = v.findViewById<TextView>(R.id.match)
            if (m != null) {
                matchView.text = if (m.pickupKm >= 0.1) ctx.getString(R.string.match_near, m.percent, m.pickupKm)
                    else ctx.getString(R.string.match_pct, m.percent)
                matchView.visibility = View.VISIBLE
            } else matchView.visibility = View.GONE
            // Women-only rides show that in the tag instead of the ride type.
            val tag = v.findViewById<TextView>(R.id.tag)
            if (r.womenOnly) {
                tag.setText(R.string.women_only)
                tag.setBackgroundResource(R.drawable.bg_tag_rose)
                tag.setTextColor(ctx.getColor(R.color.rose))
                tag.setPadding(ctx.dp(6), ctx.dp(1), ctx.dp(6), ctx.dp(1))
            } else {
                tag.text = Rules.kmText(r.km)
                tag.background = null
                tag.setTextColor(ctx.getColor(R.color.text_secondary))
                tag.setPadding(0, 0, 0, 0)
            }
        }
        Fx.staggerIn(v, position)
        return v
    }
}

/**
 * Trips as tickets. Booked rides are white with a countdown; rides the user drives are dark
 * and show how many riders joined and how much of the fuel cost they cover.
 */
class TripAdapter(
    private val ctx: Context,
    private val items: List<Ride>,
    private val mineIds: Set<Long>
) : BaseAdapter() {

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = items[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = convertView ?: LayoutInflater.from(ctx).inflate(R.layout.item_trip, parent, false)
        val r = items[position]
        val driving = r.id in mineIds
        val upcoming = r.departMs > System.currentTimeMillis()
        val white = 0xFFFFFFFF.toInt()
        val ink = ctx.getColor(R.color.ink)
        val muted = ctx.getColor(R.color.text_secondary)
        val inkMuted = ctx.getColor(R.color.ink_muted)

        v.findViewById<View>(R.id.ticket).setBackgroundResource(if (driving) R.drawable.bg_card_dark else R.drawable.bg_card)
        v.findViewById<View>(R.id.tear).alpha = if (driving) 0.35f else 1f

        val tag = v.findViewById<TextView>(R.id.tag)
        tag.setText(if (driving) R.string.tag_driving else R.string.tag_booked)
        tag.setBackgroundResource(if (driving) R.drawable.bg_tag_lime else R.drawable.bg_tag_mint)
        tag.setTextColor(if (driving) ctx.getColor(R.color.ink_fixed) else ctx.getColor(R.color.emerald_dark))
        if (r.cancelled) {
            // Cancelled by the driver: say so on the ticket, with the reason.
            tag.text = ctx.getString(R.string.tag_cancelled, Rules.cancelText(ctx, r.cancelReason))
            tag.setBackgroundResource(R.drawable.bg_tag_rose)
            tag.setTextColor(ctx.getColor(R.color.rose))
        }

        v.findViewById<TextView>(R.id.route).apply {
            text = r.origin + " → " + r.dest
            setTextColor(if (driving) white else ink)
        }
        v.findViewById<TextView>(R.id.time).apply {
            text = Rules.whenText(r.departMs)
            setTextColor(if (driving) inkMuted else muted)
        }

        val sideLabel = v.findViewById<TextView>(R.id.side_label)
        val sideValue = v.findViewById<TextView>(R.id.side_value)
        val riders = r.seatsTotal - r.seatsLeft
        if (driving) {
            sideLabel.setText(R.string.riders_label)
            sideValue.text = "$riders/${r.seatsTotal}"
            sideValue.setTextColor(ctx.getColor(R.color.lime))
        } else {
            sideLabel.setText(if (upcoming) R.string.in_label else R.string.done_label)
            sideValue.text = if (upcoming) Fx.until(ctx, r.departMs).lowercase() else "✓"
            sideValue.setTextColor(ink)
        }
        sideLabel.setTextColor(if (driving) inkMuted else muted)

        val avatar = v.findViewById<TextView>(R.id.avatar)
        val meta = v.findViewById<TextView>(R.id.meta)
        val price = v.findViewById<TextView>(R.id.price)
        if (driving) {
            avatar.visibility = View.GONE
            price.visibility = View.GONE
            meta.text = ctx.getString(R.string.earn_back, Rules.rm(r.rateCents * riders))
            meta.setTextColor(ctx.getColor(R.color.ink_muted))
        } else {
            avatar.visibility = View.VISIBLE
            price.visibility = View.VISIBLE
            Fx.avatar(avatar, r.driverName)
            meta.text = listOf(r.driverName, Fx.stars(r)).filter { it.isNotEmpty() }.joinToString("  ")
            meta.setTextColor(ink)
            price.text = Rules.rm(r.rateCents)
        }
        Fx.staggerIn(v, position)
        return v
    }
}
