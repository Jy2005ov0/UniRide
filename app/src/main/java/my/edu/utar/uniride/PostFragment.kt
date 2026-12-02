package my.edu.utar.uniride

import android.app.DatePickerDialog
import android.app.Fragment
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

/** Post a ride. The fixed rate is previewed live, and the real road distance comes from OSRM on submit. */
class PostFragment : Fragment() {

    private lateinit var spFrom: Spinner
    private lateinit var spTo: Spinner
    private lateinit var seats: SeekBar
    private lateinit var seatsLabel: TextView
    private lateinit var estimate: TextView
    private lateinit var error: TextView
    private lateinit var btnPost: Button
    private val cal: Calendar = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 8)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_post, container, false)
        spFrom = v.findViewById(R.id.sp_from)
        spTo = v.findViewById(R.id.sp_to)
        seats = v.findViewById(R.id.seats)
        seatsLabel = v.findViewById(R.id.seats_label)
        estimate = v.findViewById(R.id.estimate)
        error = v.findViewById(R.id.error)
        btnPost = v.findViewById(R.id.btn_post)
        val btnDate = v.findViewById<Button>(R.id.btn_date)
        val btnTime = v.findViewById<Button>(R.id.btn_time)

        val adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, Places.names())
        spFrom.adapter = adapter
        spTo.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, Places.names())
        spTo.setSelection(1)
        val change = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, view: View?, pos: Int, id: Long) = refresh()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        spFrom.onItemSelectedListener = change
        spTo.onItemSelectedListener = change
        seats.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, user: Boolean) = refresh()
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        fun labels() {
            btnDate.text = android.text.format.DateFormat.format("EEE d MMM yyyy", cal)
            btnTime.text = android.text.format.DateFormat.format("h:mm a", cal)
        }
        labels()
        btnDate.setOnClickListener {
            DatePickerDialog(activity, { _, y, m, d ->
                cal.set(y, m, d)
                labels()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        btnTime.setOnClickListener {
            TimePickerDialog(activity, { _, h, min ->
                cal.set(Calendar.HOUR_OF_DAY, h)
                cal.set(Calendar.MINUTE, min)
                labels()
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
        }
        Fx.pressable(btnPost)
        btnPost.setOnClickListener { submit() }
        refresh()
        Fx.crossfade(v)
        return v
    }

    private fun seatCount() = seats.progress + 1

    private fun refresh() {
        seatsLabel.text = getString(R.string.seats_offered, seatCount())
        val a = Places.all[spFrom.selectedItemPosition]
        val b = Places.all[spTo.selectedItemPosition]
        val km = Places.estimateRoadKm(a, b)
        estimate.text = getString(R.string.estimate_line, km, Rules.rateCents(km, seatCount()) / 100.0)
    }

    private fun fail(msg: Int) {
        error.setText(msg)
        error.visibility = View.VISIBLE
        Fx.shake(btnPost)
    }

    private fun submit() {
        if (!Session.requireAccount(activity)) return
        val a = Places.all[spFrom.selectedItemPosition]
        val b = Places.all[spTo.selectedItemPosition]
        if (a.name == b.name) return fail(R.string.same_place)
        if (cal.timeInMillis <= System.currentTimeMillis()) return fail(R.string.past_time)
        error.visibility = View.GONE
        btnPost.isEnabled = false
        btnPost.setText(R.string.posting)
        val seatsOffered = seatCount()
        val whenMs = cal.timeInMillis
        Osrm.route(a, b) { route ->
            if (!isAdded) return@route
            Db(activity).postRide(Session.userId(activity), a.name, b.name, whenMs, seatsOffered, route.km)
            btnPost.isEnabled = true
            btnPost.setText(R.string.post_ride)
            Toast.makeText(activity, R.string.posted_ok, Toast.LENGTH_SHORT).show()
            (activity as MainActivity).select(2)
        }
    }
}
