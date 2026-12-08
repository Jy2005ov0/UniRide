package my.edu.utar.uniride.ui.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.RideRequest
import my.edu.utar.uniride.util.Fx

/** Ride requests in the Find tab's Requests list: who needs a ride, where, when, and the fair rate for 3 seats. */
class RequestAdapter(private val ctx: Context, private val items: List<RideRequest>) : BaseAdapter() {

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = items[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = convertView ?: LayoutInflater.from(ctx).inflate(R.layout.item_ride, parent, false)
        val q = items[position]
        val time = android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(q.departMs))
        val day = Rules.localDate("EEEdMMM", q.departMs)
        Fx.avatar(v.findViewById(R.id.avatar), q.riderName)
        v.findViewById<TextView>(R.id.route).text = q.origin + " → " + q.dest
        v.findViewById<TextView>(R.id.time).text = "$day, $time · ${q.riderName}"
        v.findViewById<View>(R.id.seats).visibility = View.GONE
        v.findViewById<TextView>(R.id.match).apply {
            text = ctx.getString(R.string.tag_request)
            visibility = View.VISIBLE
            (layoutParams as android.view.ViewGroup.MarginLayoutParams).marginStart = 0  // no seat bars before it
        }
        v.findViewById<TextView>(R.id.price).text = Rules.rm(Rules.rateCents(q.km, 3))
        v.findViewById<TextView>(R.id.tag).apply {
            text = Rules.kmText(q.km)
            background = null
            setTextColor(ctx.getColor(R.color.text_secondary))
            setPadding(0, 0, 0, 0)
        }
        Fx.staggerIn(v, position)
        return v
    }
}
