package my.edu.utar.uniride

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView

/** Shows rides in a ListView. [mineIds] marks rides the user is driving. */
class RideAdapter(private val ctx: Context, private val items: List<Ride>, private val mineIds: Set<Long> = emptySet()) :
    BaseAdapter() {

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = items[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = convertView ?: LayoutInflater.from(ctx).inflate(R.layout.item_ride, parent, false)
        val r = items[position]
        v.findViewById<TextView>(R.id.route).text = r.origin + " → " + r.dest
        v.findViewById<TextView>(R.id.time).text = Rules.whenText(r.departMs)
        v.findViewById<TextView>(R.id.meta).text =
            Fx.driverText(ctx, r) + "  •  " + ctx.getString(R.string.seats_left, r.seatsLeft)
        v.findViewById<TextView>(R.id.price).text = Rules.rm(r.rateCents)
        v.findViewById<TextView>(R.id.tag).text = when {
            r.id in mineIds -> ctx.getString(R.string.role_driver)
            r.bookingId != 0L -> ctx.getString(R.string.role_passenger)
            r.type == "COMMUTE" -> ctx.getString(R.string.chip_commute)
            else -> ctx.getString(R.string.chip_long)
        }
        Fx.staggerIn(v, position)
        return v
    }
}
