package my.edu.utar.uniride

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView

/** My Trips: rides I booked and rides I posted. Works offline because it only reads SQLite. */
class TripsFragment : Fragment() {

    private lateinit var list: ListView
    private lateinit var empty: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_trips, container, false)
        list = v.findViewById(R.id.list)
        empty = v.findViewById(R.id.empty)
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
        val db = Db(activity)
        val uid = Session.userId(activity)
        val posts = db.myPosts(uid)
        val all = (db.myBookings(uid) + posts).sortedBy { it.departMs }
        list.adapter = RideAdapter(activity, all, posts.map { it.id }.toSet())
        empty.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
    }
}
