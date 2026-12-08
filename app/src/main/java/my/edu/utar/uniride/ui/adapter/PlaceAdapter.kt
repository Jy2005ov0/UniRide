package my.edu.utar.uniride.ui.adapter

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.remote.Geo

/**
 * Suggestions under the Post page's From / To boxes while a place is typed ("uni" -> Unisuites,
 * Unisuites Block A ...). The list is found off the main thread by [Geo.suggest], which also asks
 * OpenStreetMap when online.
 */
class PlaceAdapter(private val ctx: Context) : BaseAdapter(), Filterable {
    private var hits: List<Geo.Hit> = emptyList()

    override fun getCount() = hits.size
    override fun getItem(position: Int): Geo.Hit = hits[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = convertView ?: LayoutInflater.from(ctx).inflate(R.layout.item_place, parent, false)
        val h = hits[position]
        v.findViewById<TextView>(R.id.place_name).text = h.name
        v.findViewById<TextView>(R.id.place_area).apply {
            text = h.area
            visibility = if (h.area.isEmpty()) View.GONE else View.VISIBLE
        }
        return v
    }

    override fun getFilter() = object : Filter() {
        // Runs on a background thread, so the network is fine here.
        override fun performFiltering(text: CharSequence?): FilterResults {
            val found = if (text == null) emptyList() else Geo.suggest(ctx, text.toString())
            return FilterResults().apply { values = found; count = found.size }
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(text: CharSequence?, results: FilterResults?) {
            hits = (results?.values as? List<Geo.Hit>) ?: emptyList()
            if (hits.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
        }

        override fun convertResultToString(result: Any?) = (result as? Geo.Hit)?.name ?: ""
    }
}
