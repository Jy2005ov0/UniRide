package my.edu.utar.uniride.ui.main

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.RideRequest
import my.edu.utar.uniride.ui.adapter.TripAdapter
import my.edu.utar.uniride.ui.ride.RideDetailActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp

/**
 * My Trips as tickets, split into Upcoming and Past. Rides I drive are dark tickets.
 * Works offline because it only reads SQLite.
 */
class TripsFragment : Fragment(), Refreshable {

    private lateinit var list: ListView
    private lateinit var requestsBox: LinearLayout
    private lateinit var empty: TextView
    private lateinit var segUp: TextView
    private lateinit var segPast: TextView
    private var showPast = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_trips, container, false)
        list = v.findViewById(R.id.list)
        // The open requests scroll with the trips (as the list's header), so many of them never push
        // the trips off the screen.
        requestsBox = v.findViewById(R.id.requests_box)
        (requestsBox.parent as ViewGroup).removeView(requestsBox)
        requestsBox.layoutParams = android.widget.AbsListView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val c = inflater.context
        requestsBox.setPadding(c.dp(20), c.dp(4), c.dp(20), 0)
        list.addHeaderView(requestsBox, null, false)
        empty = v.findViewById(R.id.empty)
        segUp = v.findViewById(R.id.seg_up)
        segPast = v.findViewById(R.id.seg_past)
        segUp.setOnClickListener { showPast = false; load() }
        segPast.setOnClickListener { showPast = true; load() }
        list.setOnItemClickListener { _, _, _, id ->
            val it = Intent(activity, RideDetailActivity::class.java)
            it.putExtra("ride_id", id)
            startActivity(it)
        }
        Fx.crossfade(v)
        return v
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun refresh() = load()

    private fun load() {
        val db = Db(activity)
        val uid = Session.userId(activity)
        val posts = db.myPosts(uid)
        val now = System.currentTimeMillis()
        val all = db.myBookings(uid) + posts
        // A completed trip (the driver ended it) is past, even if it ended before its departure time.
        val upcoming = all.filter { it.departMs > now && !it.ended }.sortedBy { it.departMs }
        val past = all.filter { it.departMs <= now || it.ended }.sortedByDescending { it.departMs }

        segUp.text = getString(R.string.upcoming_n, upcoming.size)
        segPast.text = getString(R.string.past_n, past.size)
        for ((seg, on) in listOf(segUp to !showPast, segPast to showPast)) {
            seg.setBackgroundResource(if (on) R.drawable.bg_segment_on else 0)
            seg.setTextColor(activity.getColor(if (on) R.color.lime else R.color.text_secondary))
        }

        val shown = if (showPast) past else upcoming
        list.adapter = TripAdapter(activity, shown, posts.map { it.id }.toSet())
        val waiting = if (showPast) emptyList() else db.myRequests(uid)
        showRequests(waiting)
        empty.setText(if (showPast) R.string.empty_past else R.string.empty_trips)
        empty.visibility = if (shown.isEmpty() && waiting.isEmpty()) View.VISIBLE else View.GONE
    }

    /** "Waiting for a driver" cards for the user's open ride requests, each with Cancel request. */
    private fun showRequests(items: List<RideRequest>) {
        if (!::requestsBox.isInitialized) return
        val box = requestsBox
        box.removeAllViews()
        box.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        val ctx = activity
        for (q in items) {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(16))
            }
            val text = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            text.addView(TextView(ctx).apply {
                setText(R.string.my_requests_title)
                textSize = 11f
                typeface = ctx.resources.getFont(R.font.jakarta_extrabold)
                setTextColor(ctx.getColor(R.color.ink_fixed))
                setBackgroundResource(R.drawable.bg_tag_lime)
                setPadding(ctx.dp(8), ctx.dp(3), ctx.dp(8), ctx.dp(3))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            text.addView(TextView(ctx).apply {
                this.text = q.origin + " → " + q.dest
                textSize = 18f
                typeface = ctx.resources.getFont(R.font.jakarta_extrabold)
                setTextColor(ctx.getColor(R.color.ink))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(10) })
            text.addView(TextView(ctx).apply {
                this.text = Rules.whenText(q.departMs)
                textSize = 13f
                setTextColor(ctx.getColor(R.color.text_secondary))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(3) })
            card.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ctx.dp(12) })
            val cancel = TextView(ctx, null, 0, R.style.Chip).apply {
                setText(R.string.cancel_request)
                setTextColor(ctx.getColor(R.color.ink))
                tag = "cancel_request_${q.id}"
            }
            Fx.pressable(cancel)
            cancel.setOnClickListener {
                Store.cancelRequest(ctx, q.id, Session.userId(ctx)) { code ->
                    if (!isAdded) return@cancelRequest
                    Popup.banner(ctx, when (code) {
                        0 -> R.string.request_cancelled
                        Store.OFFLINE -> R.string.err_cloud
                        else -> R.string.err_request_gone
                    })
                    load()
                }
            }
            card.addView(cancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            (cancel.layoutParams as LinearLayout.LayoutParams).marginEnd = 0
            box.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = ctx.dp(12)
            })
        }
    }
}
