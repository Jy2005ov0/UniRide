package my.edu.utar.uniride

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView

/** Search rides with filters: from, to and ride type. */
class SearchFragment : Fragment() {

    private lateinit var db: Db
    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var spFrom: Spinner
    private lateinit var spTo: Spinner
    private lateinit var chips: List<TextView>
    private var type: String? = null
    private var ready = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_search, container, false)
        db = Db(activity)
        list = v.findViewById(R.id.list)
        empty = v.findViewById(R.id.empty)
        spFrom = v.findViewById(R.id.sp_from)
        spTo = v.findViewById(R.id.sp_to)
        chips = listOf(v.findViewById(R.id.chip_all), v.findViewById(R.id.chip_commute), v.findViewById(R.id.chip_long))

        val any = getString(R.string.any_place)
        val fromOpts = listOf(getString(R.string.from) + ": " + any) + Places.names()
        val toOpts = listOf(getString(R.string.to) + ": " + any) + Places.names()
        spFrom.adapter = Fx.places(activity, fromOpts)
        spTo.adapter = Fx.places(activity, toOpts)
        val change = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, view: View?, pos: Int, id: Long) { if (ready) load() }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        spFrom.onItemSelectedListener = change
        spTo.onItemSelectedListener = change

        v.findViewById<View>(R.id.btn_swap).setOnClickListener { sw ->
            val a = spFrom.selectedItemPosition
            ready = false
            spFrom.setSelection(spTo.selectedItemPosition)
            spTo.setSelection(a)
            ready = true
            sw.animate().rotationBy(180f).setDuration(250).start()
            load()
        }

        val types = listOf<String?>(null, "COMMUTE", "LONG")
        for (i in chips.indices) {
            Fx.pressable(chips[i])
            chips[i].setOnClickListener { type = types[i]; styleChips(i); load() }
        }
        styleChips(0)
        list.setOnItemClickListener { _, _, _, id ->
            val it = Intent(activity, RideDetailActivity::class.java)
            it.putExtra("ride_id", id)
            startActivity(it)
        }
        Fx.crossfade(v)
        ready = true
        return v
    }

    private fun styleChips(on: Int) {
        for (i in chips.indices) {
            chips[i].setBackgroundResource(if (i == on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            chips[i].setTextColor(if (i == on) 0xFFFFFFFF.toInt() else activity.getColor(R.color.ink))
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        val from = if (spFrom.selectedItemPosition == 0) null else Places.all[spFrom.selectedItemPosition - 1].name
        val to = if (spTo.selectedItemPosition == 0) null else Places.all[spTo.selectedItemPosition - 1].name
        val rides = db.searchRides(from, to, type, Session.userId(activity))
        list.adapter = RideAdapter(activity, rides, featured = true)
        empty.visibility = if (rides.isEmpty()) View.VISIBLE else View.GONE
    }
}
