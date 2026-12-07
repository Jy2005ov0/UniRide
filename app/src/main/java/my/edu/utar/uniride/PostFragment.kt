package my.edu.utar.uniride

import android.app.Fragment
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import java.util.Calendar

/**
 * Post a ride: route, a strip of days, common departure times, a seat stepper and the live fair rate.
 * "More" and "Other" open the full date and time pickers. The road distance comes from OSRM on submit.
 */
class PostFragment : Fragment(), Refreshable {

    private lateinit var spFrom: Spinner
    private lateinit var spTo: Spinner
    private lateinit var seatsLabel: TextView
    private lateinit var seatCountView: TextView
    private lateinit var fareTitle: TextView
    private lateinit var estimate: TextView
    private lateinit var error: TextView
    private lateinit var btnPost: Button
    private lateinit var days: LinearLayout
    private lateinit var times: LinearLayout
    private lateinit var timeOther: android.widget.FrameLayout
    private var seats = 3

    /** True: a passenger asking for a ride. False: a driver offering one. */
    private var asking = false

    private val cal: Calendar = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 8)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    /** Quick departure times (hour, minute); "Other" opens the full time picker. */
    private val quickTimes = listOf(7 to 0, 8 to 0, 9 to 0, 12 to 0, 17 to 0, 18 to 0)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_post, container, false)
        spFrom = v.findViewById(R.id.sp_from)
        spTo = v.findViewById(R.id.sp_to)
        seatsLabel = v.findViewById(R.id.seats_label)
        seatCountView = v.findViewById(R.id.seat_count)
        fareTitle = v.findViewById(R.id.fare_title)
        estimate = v.findViewById(R.id.estimate)
        error = v.findViewById(R.id.error)
        btnPost = v.findViewById(R.id.btn_post)
        days = v.findViewById(R.id.days)
        times = v.findViewById(R.id.times)
        timeOther = v.findViewById(R.id.time_other)

        spFrom.adapter = Fx.places(activity, Places.names())
        spTo.adapter = Fx.places(activity, Places.names())
        spTo.setSelection(1)
        val change = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, view: View?, pos: Int, id: Long) = updateFare()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        spFrom.onItemSelectedListener = change
        spTo.onItemSelectedListener = change

        val minus = v.findViewById<ImageView>(R.id.btn_minus)
        val plus = v.findViewById<ImageView>(R.id.btn_plus)
        Fx.pressable(minus)
        Fx.pressable(plus)
        minus.setOnClickListener { if (seats > 1) { seats--; updateFare() } }
        plus.setOnClickListener { if (seats < 6) { seats++; updateFare() } }

        val segDrive = v.findViewById<TextView>(R.id.seg_drive)
        val segNeed = v.findViewById<TextView>(R.id.seg_need)
        segDrive.setOnClickListener { asking = false; showMode(v) }
        segNeed.setOnClickListener { asking = true; showMode(v) }
        showMode(v)

        buildDays()
        buildTimes()
        Fx.pressable(btnPost)
        btnPost.setOnClickListener { submit() }
        updateFare()
        Fx.crossfade(v)
        return v
    }

    /** Driver mode shows seats, women-only and the car; passenger mode only needs the route and time. */
    private fun showMode(v: View) {
        for ((seg, on) in listOf(v.findViewById<TextView>(R.id.seg_drive) to !asking, v.findViewById<TextView>(R.id.seg_need) to asking)) {
            seg.setBackgroundResource(if (on) R.drawable.bg_segment_on else 0)
            seg.setTextColor(activity.getColor(if (on) R.color.lime else R.color.text_secondary))
        }
        v.findViewById<TextView>(R.id.post_heading).setText(if (asking) R.string.request_heading else R.string.post_title)
        val driverOnly = if (asking) View.GONE else View.VISIBLE
        for (id in listOf(R.id.seats_card, R.id.women_card, R.id.car_line)) v.findViewById<View>(id).visibility = driverOnly
        v.findViewById<View>(R.id.request_note).visibility = if (asking) View.VISIBLE else View.GONE
        btnPost.setText(if (asking) R.string.post_request else R.string.post_ride)
        error.visibility = View.GONE
        updateFare()
    }

    // ---- day strip -------------------------------------------------------------------------

    private fun buildDays() {
        days.removeAllViews()
        val ctx = activity
        val today = Calendar.getInstance()
        var matched = false
        for (i in 0 until 5) {
            val d = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, i) }
            val top = when (i) {
                0 -> getString(R.string.today)
                1 -> getString(R.string.tomorrow)
                else -> android.text.format.DateFormat.format("EEE", d).toString()
            }
            val on = sameDay(d, cal)
            if (on) matched = true
            val cell = dayCell(top, d.get(Calendar.DAY_OF_MONTH).toString(), on)
            cell.tag = "day_$i"
            cell.setOnClickListener {
                cal.set(d.get(Calendar.YEAR), d.get(Calendar.MONTH), d.get(Calendar.DAY_OF_MONTH))
                buildDays()
            }
            days.addView(cell)
        }
        // "More" opens the full date picker; it shows the chosen date when that is further out.
        val more = dayCell(
            getString(R.string.more),
            if (matched) "…" else cal.get(Calendar.DAY_OF_MONTH).toString(),
            !matched
        )
        more.tag = "day_more"
        more.setOnClickListener { Pickers.date(ctx, cal) { buildDays() } }
        days.addView(more)
    }

    private fun dayCell(top: String, main: String, on: Boolean): LinearLayout {
        val ctx = activity
        val cell = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            layoutParams = LinearLayout.LayoutParams(0, ctx.dp(66), 1f).apply {
                marginEnd = if (top == getString(R.string.more)) 0 else ctx.dp(6)
            }
            contentDescription = "$top $main"
        }
        cell.addView(TextView(ctx).apply {
            text = top
            textSize = 11f
            maxLines = 1
            gravity = Gravity.CENTER
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ctx.getColor(if (on) R.color.ink_muted else R.color.text_secondary))
        })
        cell.addView(TextView(ctx).apply {
            text = main
            textSize = 20f
            gravity = Gravity.CENTER
            typeface = ctx.resources.getFont(R.font.jakarta_extrabold)
            setTextColor(ctx.getColor(if (on) R.color.lime else R.color.ink))
        })
        Fx.pressable(cell)
        return cell
    }

    // ---- time chips ------------------------------------------------------------------------

    private fun buildTimes() {
        times.removeAllViews()
        timeOther.removeAllViews()
        val ctx = activity
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        var matched = false
        for ((qh, qm) in quickTimes) {
            val c = (cal.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, qh); set(Calendar.MINUTE, qm) }
            val on = qh == h && qm == m
            if (on) matched = true
            val chip = timeChip(android.text.format.DateFormat.getTimeFormat(ctx).format(c.time), on)
            chip.tag = "time_$qh"
            chip.setOnClickListener {
                cal.set(Calendar.HOUR_OF_DAY, qh)
                cal.set(Calendar.MINUTE, qm)
                buildTimes()
            }
            times.addView(chip)
        }
        val other = timeChip(
            if (matched) getString(R.string.other_time)
            else android.text.format.DateFormat.getTimeFormat(ctx).format(cal.time),
            !matched
        )
        other.tag = "time_other"
        other.setOnClickListener { Pickers.time(ctx, cal) { buildTimes() } }
        (other.layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        timeOther.addView(other, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(44)))
    }

    private fun timeChip(label: String, on: Boolean): TextView {
        val ctx = activity
        return TextView(ctx).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = ctx.resources.getFont(R.font.jakarta_bold)
            setPadding(ctx.dp(16), 0, ctx.dp(16), 0)
            setBackgroundResource(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
            setTextColor(ctx.getColor(if (on) R.color.lime else R.color.ink))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(44)).apply {
                marginEnd = ctx.dp(8)
            }
            Fx.pressable(this)
        }
    }

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    // ---- seats and fare --------------------------------------------------------------------

    override fun onResume() {
        super.onResume()
        showCar()
    }

    override fun refresh() = showCar()

    /** "Riders will look for: White Perodua Myvi · AKN 4821", or a nudge to add the car. Tapping opens Safety & my info. */
    private fun showCar() {
        val line = view?.findViewById<TextView>(R.id.car_line) ?: return
        val uid = Session.userId(activity)
        val car = if (Session.isGuest(activity)) Car() else Db(activity).getCar(uid)
        line.text = if (car.isSet) getString(R.string.riders_look_for, car.describe()) else getString(R.string.add_car)
        Fx.pressable(line)
        line.setOnClickListener {
            if (Session.requireAccount(activity)) startActivity(android.content.Intent(activity, SafetyActivity::class.java))
        }
    }

    private fun updateFare() {
        seatCountView.text = seats.toString()
        seatsLabel.text = resources.getQuantityString(R.plurals.seats_sub, seats, seats)
        val a = Places.all[spFrom.selectedItemPosition]
        val b = Places.all[spTo.selectedItemPosition]
        val km = Places.estimateRoadKm(a, b)
        fareTitle.text = getString(R.string.fare_title, km)
        // A passenger sees what they would pay if the driver offers three seats.
        estimate.text = Rules.rm(Rules.rateCents(km, if (asking) 3 else seats))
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
        val seatsOffered = seats
        val whenMs = cal.timeInMillis
        val request = asking
        Osrm.route(a, b) { route ->
            if (!isAdded) return@route
            if (request) {
                Store.postRequest(activity, Session.userId(activity), a.name, b.name, whenMs, route.km) { id ->
                    if (!isAdded) return@postRequest
                    btnPost.isEnabled = true
                    btnPost.setText(R.string.post_request)
                    if (id <= 0) return@postRequest fail(R.string.err_cloud)
                    Popup.banner(activity, R.string.request_posted)
                    (activity as MainActivity).select(2)
                }
                return@route
            }
            val women = view?.findViewById<android.widget.Switch>(R.id.switch_women)?.isChecked == true
            Store.postRide(activity, Session.userId(activity), a.name, b.name, whenMs, seatsOffered, route.km, women) { id ->
                if (!isAdded) return@postRide
                btnPost.isEnabled = true
                btnPost.setText(R.string.post_ride)
                if (id <= 0) return@postRide fail(R.string.err_cloud)
                Db(activity).getRide(id)?.let { Reminders.schedule(activity, it) }
                Reminders.askOnce(activity)
                Popup.banner(activity, R.string.posted_ok)
                (activity as MainActivity).select(2)
            }
        }
    }
}
