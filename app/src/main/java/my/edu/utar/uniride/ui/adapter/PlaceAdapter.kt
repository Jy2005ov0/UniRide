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
 * Unisuites Block A ...). Known places show at once; places from OpenStreetMap's online search are added
 * when they arrive. Both are found off the main thread by [Geo.suggest].
 */
class PlaceAdapter(private val ctx: Context, private val box: android.widget.AutoCompleteTextView) : BaseAdapter(), Filterable {
    private var hits: List<Geo.Hit> = emptyList()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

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
        // Runs on a background thread. Known places only, so the list shows at once; online results follow.
        override fun performFiltering(text: CharSequence?): FilterResults {
            val found = if (text == null) emptyList() else Geo.suggest(ctx, text.toString(), online = false)
            return FilterResults().apply { values = found; count = found.size }
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(text: CharSequence?, results: FilterResults?) {
            show((results?.values as? List<Geo.Hit>) ?: emptyList())
            val typed = text?.toString() ?: return
            if (hits.size >= MAX) return
            // Then ask OpenStreetMap. Its places are added only while the box still holds the same text and the
            // list is open (or was empty), so a list the user closed or picked from does not pop up again.
            Thread {
                val more = Geo.suggest(ctx, typed)
                main.post {
                    val same = box.text.toString() == typed && box.hasFocus()
                    if (same && more.size > hits.size && (box.isPopupShowing || hits.isEmpty())) show(more)
                }
            }.start()
        }

        override fun convertResultToString(result: Any?) = (result as? Geo.Hit)?.name ?: ""
    }

    private fun show(list: List<Geo.Hit>) {
        hits = list
        if (hits.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
    }

    private companion object {
        const val MAX = 8
    }
}
