package my.edu.utar.uniride

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.ListView
import android.widget.TextView

/**
 * Find a ride: type where you are leaving from and going to (part of a name is enough), pick a
 * ride type, and narrow it down in the Filters sheet. Rides from nearby places count too, and
 * results are ranked by how well they match.
 */
class SearchFragment : Fragment(), Refreshable {

    private lateinit var db: Db
    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var summary: TextView
    private lateinit var fromInput: AutoCompleteTextView
    private lateinit var toInput: AutoCompleteTextView
    private lateinit var chips: List<TextView>
    private lateinit var filtersChip: TextView
    private var filters = Filters()
    private var ready = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_search, container, false)
        db = Db(activity)
        list = v.findViewById(R.id.list)
        empty = v.findViewById(R.id.empty)
        summary = v.findViewById(R.id.summary)
        fromInput = v.findViewById(R.id.from_input)
        toInput = v.findViewById(R.id.to_input)
        chips = listOf(v.findViewById(R.id.chip_all), v.findViewById(R.id.chip_commute), v.findViewById(R.id.chip_long))
        filtersChip = v.findViewById(R.id.chip_filters)

        for (input in listOf(fromInput, toInput)) {
            input.setAdapter(ArrayAdapter(activity, R.layout.spinner_dropdown, Places.names()))
            input.setOnItemClickListener { _, _, _, _ -> load(); if (input === fromInput) toInput.requestFocus() else hideKeyboard() }
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { if (ready) load() }
            })
        }
        toInput.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { hideKeyboard(); true } else false
        }

        v.findViewById<View>(R.id.btn_swap).setOnClickListener { sw ->
            val a = fromInput.text.toString()
            ready = false
            fromInput.setText(toInput.text.toString(), false)
            toInput.setText(a, false)
            ready = true
            sw.animate().rotationBy(180f).setDuration(250).start()
            load()
        }

        val types = listOf<String?>(null, "COMMUTE", "LONG")
        for (i in chips.indices) {
            Fx.pressable(chips[i])
            chips[i].setOnClickListener { filters = filters.copy(type = types[i]); styleChips(); load() }
        }
        Fx.pressable(filtersChip)
        filtersChip.setOnClickListener {
            hideKeyboard()
            FiltersSheet(activity, filters, count = { results(it).size }) { f ->
                filters = f
                styleChips()
                load()
            }.show()
        }
        styleChips()
        list.setOnItemClickListener { _, _, _, id ->
            val it = Intent(activity, RideDetailActivity::class.java)
            it.putExtra("ride_id", id)
            startActivity(it)
        }
        Fx.crossfade(v)
        ready = true
        return v
    }

    private fun hideKeyboard() {
        val imm = activity.getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(toInput.windowToken, 0)
        fromInput.clearFocus()
        toInput.clearFocus()
    }

    private fun styleChips() {
        val on = when (filters.type) { "COMMUTE" -> 1; "LONG" -> 2; else -> 0 }
        for (i in chips.indices) {
            chips[i].setBackgroundResource(if (i == on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            chips[i].setTextColor(if (i == on) 0xFFFFFFFF.toInt() else activity.getColor(R.color.ink))
        }
        val n = filters.active
        filtersChip.text = if (n == 0) getString(R.string.filters) else getString(R.string.filters_n, n)
        filtersChip.setBackgroundResource(if (n > 0) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
        val colour = if (n > 0) 0xFFFFFFFF.toInt() else activity.getColor(R.color.ink)
        filtersChip.setTextColor(colour)
        filtersChip.compoundDrawablesRelative[0]?.setTint(colour)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun refresh() = load()

    private fun results(f: Filters): List<Match> =
        Matcher.search(db.upcomingRides(Session.userId(activity)), fromInput.text.toString(), toInput.text.toString(), f)

    private fun load() {
        val from = fromInput.text.toString()
        val to = toInput.text.toString()
        val matches = results(filters)
        val searching = from.isNotBlank() || to.isNotBlank()
        // The big "next ride" card only makes sense when the list is in time order with nothing chosen.
        val featured = !searching && filters.active == 0
        list.adapter = RideAdapter(activity, matches.map { it.ride }, featured,
            if (searching) matches.associateBy { it.ride.id } else emptyMap())
        empty.visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
        if (searching || filters.active > 0) {
            summary.text = resources.getQuantityString(R.plurals.rides_found, matches.size, matches.size) +
                (if (searching && filters.sort == Filters.SORT_MATCH) " · " + getString(R.string.sorted_by_match) else "")
            summary.visibility = View.VISIBLE
        } else summary.visibility = View.GONE
    }
}
