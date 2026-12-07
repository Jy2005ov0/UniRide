package my.edu.utar.uniride

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView

/**
 * My Trips as tickets, split into Upcoming and Past. Rides I drive are dark tickets.
 * Works offline because it only reads SQLite.
 */
class TripsFragment : Fragment(), Refreshable {

    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var segUp: TextView
    private lateinit var segPast: TextView
    private var showPast = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_trips, container, false)
        list = v.findViewById(R.id.list)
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
        val upcoming = all.filter { it.departMs > now }.sortedBy { it.departMs }
        val past = all.filter { it.departMs <= now }.sortedByDescending { it.departMs }

        segUp.text = getString(R.string.upcoming_n, upcoming.size)
        segPast.text = getString(R.string.past_n, past.size)
        for ((seg, on) in listOf(segUp to !showPast, segPast to showPast)) {
            seg.setBackgroundResource(if (on) R.drawable.bg_segment_on else 0)
            seg.setTextColor(activity.getColor(if (on) R.color.lime else R.color.text_secondary))
        }

        val shown = if (showPast) past else upcoming
        list.adapter = TripAdapter(activity, shown, posts.map { it.id }.toSet())
        empty.setText(if (showPast) R.string.empty_past else R.string.empty_trips)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }
}
