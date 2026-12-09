package my.edu.utar.uniride.ui.main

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
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.logic.Filters
import my.edu.utar.uniride.logic.Match
import my.edu.utar.uniride.logic.Matcher
import my.edu.utar.uniride.logic.Places
import my.edu.utar.uniride.model.RideRequest
import my.edu.utar.uniride.service.Reminders
import my.edu.utar.uniride.ui.adapter.RequestAdapter
import my.edu.utar.uniride.ui.adapter.RideAdapter
import my.edu.utar.uniride.ui.ride.RideDetailActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx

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
    private lateinit var chipRequests: TextView

    /** True when the list shows passengers asking for a ride instead of rides offered. */
    private var showRequests = false
    private var ready = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_search, container, false)
        db = Db(activity)
        list = v.findViewById(R.id.list)
        empty = v.findViewById(R.id.empty)
        summary = v.findViewById(R.id.summary)
        fromInput = v.findViewById(R.id.from_input)
        toInput = v.findViewById(R.id.to_input)
        chips = listOf(v.findViewById(R.id.chip_all))
        filtersChip = v.findViewById(R.id.chip_filters)
        chipRequests = v.findViewById(R.id.chip_requests)
        Fx.pressable(chipRequests)
        chipRequests.setOnClickListener { showRequests = !showRequests; styleChips(); load() }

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

        for (chip in chips) {
            Fx.pressable(chip)
            chip.setOnClickListener { showRequests = false; filters = filters.copy(type = null); styleChips(); load() }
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
            if (showRequests) { accept(id); return@setOnItemClickListener }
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
        val on = if (showRequests) -1 else 0
        chipRequests.setBackgroundResource(if (showRequests) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
        val reqColour = if (showRequests) 0xFFFFFFFF.toInt() else activity.getColor(R.color.ink)
        chipRequests.setTextColor(reqColour)
        chipRequests.compoundDrawablesRelative[0]?.setTint(reqColour)
        filtersChip.visibility = if (showRequests) View.GONE else View.VISIBLE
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

    /** Requests from other people, narrowed by the places typed (part of a name is enough). */
    private fun requests(): List<RideRequest> {
        val from = fromInput.text.toString().trim()
        val to = toInput.text.toString().trim()
        return db.openRequests(Session.userId(activity)).filter {
            (from.isEmpty() || it.origin.contains(from, true)) && (to.isEmpty() || it.dest.contains(to, true))
        }
    }

    /** A driver takes a request: pick the seats to offer, then the ride is made with the passenger booked. */
    private fun accept(id: Long) {
        if (!Session.requireAccount(activity)) return
        // A reminder of the driver's rules first, then how many seats to offer.
        Popup.rules(activity, Popup.Plan.ACCEPT) { if (isAdded) chooseSeats(id) }
    }

    private fun chooseSeats(id: Long) {
        val q = db.getRequest(id) ?: return
        val first = q.riderName.split(" ").first()
        val options = (1..4).map { n ->
            Popup.Choice(resources.getQuantityString(R.plurals.accept_seats, n, n), R.drawable.ic_person, "seats_$n") {
                Store.acceptRequest(activity, id, Session.userId(activity), n) { result ->
                    if (!isAdded) return@acceptRequest
                    when {
                        result > 0 -> {
                            Db(activity).getRide(result)?.let { Reminders.schedule(activity, it) }
                            Popup.banner(activity, R.string.accepted_ok)
                            (activity as MainActivity).select(2)
                        }
                        result == -Store.OFFLINE.toLong() -> Popup.banner(activity, R.string.err_cloud)
                        result == -3L -> { Popup.banner(activity, R.string.err_departed); load() }
                        else -> { Popup.banner(activity, R.string.err_request_gone); load() }
                    }
                }
            }
        }
        Popup.choices(activity, R.drawable.ic_trips, getString(R.string.accept_title, first),
            getString(R.string.accept_message, first), options, close = R.string.cancel)
    }

    private fun load() {
        if (showRequests) {
            val reqs = requests()
            list.adapter = RequestAdapter(activity, reqs)
            empty.setText(R.string.empty_requests)
            empty.visibility = if (reqs.isEmpty()) View.VISIBLE else View.GONE
            summary.text = resources.getQuantityString(R.plurals.requests_found, reqs.size, reqs.size)
            summary.visibility = View.VISIBLE
            return
        }
        empty.setText(R.string.empty_rides)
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
