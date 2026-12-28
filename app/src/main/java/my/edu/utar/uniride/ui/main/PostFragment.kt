package my.edu.utar.uniride.ui.main

import android.app.Fragment
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Cloud
import my.edu.utar.uniride.data.remote.Geo
import my.edu.utar.uniride.data.remote.Osrm
import my.edu.utar.uniride.data.remote.RouteResult
import my.edu.utar.uniride.logic.Places
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Car
import my.edu.utar.uniride.model.Place
import my.edu.utar.uniride.service.Reminders
import my.edu.utar.uniride.ui.adapter.PlaceAdapter
import my.edu.utar.uniride.ui.ride.SafetyActivity
import my.edu.utar.uniride.ui.widget.Pickers
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.ui.widget.PostMap
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp
import java.util.Calendar

/**
 * Post a ride: type the pick-up point and destination (shown on a map whose pins can be dragged to the exact
 * spot), a strip of days, common departure times, a seat stepper and the live fair rate from the road distance.
 * "More" and "Other" open the full date and time pickers.
 */
class PostFragment : Fragment(), Refreshable {

    private lateinit var fromInput: android.widget.AutoCompleteTextView
    private lateinit var toInput: android.widget.AutoCompleteTextView
    private lateinit var placeStatus: TextView
    private var postMap: PostMap? = null
    private val main = Handler(Looper.getMainLooper())

    /** The spots on the map for what was typed (null until found), and the road distance between them. */
    private var pickup: Place? = null
    private var dropoff: Place? = null
    private var routeKm: Double? = null
    /** The route the map measured, reused when posting so the fare matches what was shown. */
    private var route: RouteResult? = null
    private var lookups = 0   // bumps on every change, so a slow answer for old text is ignored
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
    /** Weekdays to repeat on (Calendar.MONDAY..), empty for a one-off ride. */
    private val repeatDays = sortedSetOf<Int>()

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
        fromInput = v.findViewById(R.id.post_from)
        toInput = v.findViewById(R.id.post_to)
        placeStatus = v.findViewById(R.id.place_status)
        seatsLabel = v.findViewById(R.id.seats_label)
        seatCountView = v.findViewById(R.id.seat_count)
        fareTitle = v.findViewById(R.id.fare_title)
        v.findViewById<View>(R.id.fare_card).apply {
            Fx.pressable(this)
            setOnClickListener {
                Popup.show(activity, icon = R.drawable.ic_trips, title = getString(R.string.fare_how),
                    message = getString(R.string.fare_how_text), primary = R.string.close)
            }
        }
        estimate = v.findViewById(R.id.estimate)
        error = v.findViewById(R.id.error)
        btnPost = v.findViewById(R.id.btn_post)
        days = v.findViewById(R.id.days)
        times = v.findViewById(R.id.times)
        timeOther = v.findViewById(R.id.time_other)

        postMap = PostMap(v.findViewById(R.id.post_map)) { isPickup, lat, lon -> moved(isPickup, lat, lon) }
        v.findViewById<View>(R.id.zoom_in).setOnClickListener { postMap?.zoomIn() }
        v.findViewById<View>(R.id.zoom_out).setOnClickListener { postMap?.zoomOut() }
        val typed = object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = placesChanged()
        }
        fromInput.addTextChangedListener(typed)
        toInput.addTextChangedListener(typed)
        // Suggestions while typing; a picked one keeps its exact spot on the map.
        for (input in listOf(fromInput, toInput)) {
            input.setAdapter(PlaceAdapter(activity, input))
            input.setOnItemClickListener { parent, _, pos, _ ->
                val hit = parent.getItemAtPosition(pos) as Geo.Hit
                Geo.remember(activity, hit.name, hit.lat, hit.lon)
                placesChanged()
                if (input === fromInput) toInput.requestFocus()
            }
        }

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
        buildRepeat(v)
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
    /** Seven round day chips, Monday first; tapping one adds or removes that weekday. */
    private fun buildRepeat(v: View) {
        val row = v.findViewById<LinearLayout>(R.id.repeat_days) ?: return
        val note = v.findViewById<TextView>(R.id.repeat_note)
        val days = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        val names = java.text.DateFormatSymbols.getInstance().shortWeekdays
        fun paint() {
            for (i in days.indices) {
                val chip = row.getChildAt(i) as TextView
                val on = days[i] in repeatDays
                chip.setBackgroundResource(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                chip.setTextColor(if (on) 0xFFFFFFFF.toInt() else activity.getColor(R.color.ink))
                chip.contentDescription = names[days[i]] + if (on) ", " + getString(R.string.repeat_on_day) else ""
            }
            note.text = if (repeatDays.isEmpty()) getString(R.string.repeat_off)
                        else getString(R.string.repeat_on, repeatDays.joinToString(", ") { names[it] }, Rules.REPEAT_WEEKS)
        }
        for (d in days) row.addView(TextView(activity).apply {
            text = names[d].take(2)
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setOnClickListener { if (!repeatDays.remove(d)) repeatDays.add(d); paint() }
        }, LinearLayout.LayoutParams(0, activity.dp(44), 1f).apply { marginEnd = activity.dp(4) })
        paint()
    }

    private fun showMode(v: View) {
        for ((seg, on) in listOf(v.findViewById<TextView>(R.id.seg_drive) to !asking, v.findViewById<TextView>(R.id.seg_need) to asking)) {
            seg.setBackgroundResource(if (on) R.drawable.bg_segment_on else 0)
            seg.setTextColor(activity.getColor(if (on) R.color.lime else R.color.text_secondary))
        }
        v.findViewById<TextView>(R.id.post_heading).setText(if (asking) R.string.request_heading else R.string.post_title)
        val driverOnly = if (asking) View.GONE else View.VISIBLE
        v.findViewById<View>(R.id.seats_card).visibility = driverOnly
        v.findViewById<View>(R.id.request_note).visibility = if (asking) View.VISIBLE else View.GONE
        btnPost.setText(if (asking) R.string.post_request else R.string.post_ride)
        showCar()
        error.visibility = View.GONE
        updateFare()
    }

    // ---- places and map ----------------------------------------------------------------------

    private val findPlaces = Runnable { findPlaces() }

    /** Text changed: look the places up once typing pauses. */
    private fun placesChanged() {
        lookups++
        pickup = null; dropoff = null; routeKm = null; route = null
        error.visibility = View.GONE
        updateFare()
        main.removeCallbacks(findPlaces)
        main.postDelayed(findPlaces, 900)
    }

    private fun findPlaces() {
        val from = fromInput.text.toString().trim()
        val to = toInput.text.toString().trim()
        if (from.isEmpty() && to.isEmpty()) {
            placeStatus.text = ""
            showMap(false)
            return
        }
        val ticket = lookups
        placeStatus.setText(R.string.place_looking)
        placeStatus.visibility = View.VISIBLE
        val app = activity.applicationContext
        Thread {
            val a = if (from.isEmpty()) null else Geo.lookup(app, from)
            val b = if (to.isEmpty()) null else Geo.lookup(app, to)
            main.post {
                if (!isAdded || ticket != lookups) return@post
                pickup = a?.copy(name = Geo.tidy(from))
                dropoff = b?.copy(name = Geo.tidy(to))
                placeStatus.text = when {
                    from.isNotEmpty() && a == null -> getString(R.string.place_not_found, from)
                    to.isNotEmpty() && b == null -> getString(R.string.place_not_found, to)
                    else -> ""
                }
                placeStatus.visibility = if (placeStatus.text.isEmpty()) View.GONE else View.VISIBLE
                showMap(pickup != null || dropoff != null)
                showShare()
                postMap?.show(pickup, dropoff)
                measure()
            }
        }.start()
    }

    private fun showMap(on: Boolean) {
        val v = view ?: return
        val card = v.findViewById<View>(R.id.map_card)
        card.visibility = if (on) View.VISIBLE else View.GONE
        // The "press and hold a pin" tip always sits under the map.
        v.findViewById<View>(R.id.map_hint).visibility = if (on) View.VISIBLE else View.GONE
        if (!on) v.findViewById<View>(R.id.map_info).visibility = View.GONE
        placeStatus.visibility = if (placeStatus.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** Offers to share the typed places with everyone when the app does not know them yet (logged-in users only). */
    private fun showShare() {
        val box = view?.findViewById<View>(R.id.share_places) ?: return
        val fresh = listOfNotNull(pickup, dropoff).any { Geo.worthSharing(it.name) }
        box.visibility = if (fresh && Cloud.enabled && Cloud.userId(activity) != null) View.VISIBLE else View.GONE
    }

    /** After posting: shares the new places, at the spots their pins ended on, so they show up for every student. */
    private fun shareNewPlaces(vararg spots: Place) {
        val box = view?.findViewById<android.widget.CheckBox>(R.id.share_places) ?: return
        if (box.visibility != View.VISIBLE || !box.isChecked) return
        val app = activity.applicationContext
        val fresh = spots.filter { Geo.worthSharing(it.name) }
        Thread { for (p in fresh) Geo.share(app, p.name, p.lat, p.lon) }.start()
    }

    /** A pin was dragged: keep the typed name, use the new spot, and measure the road again. */
    private fun moved(isPickup: Boolean, lat: Double, lon: Double) {
        if (isPickup) pickup = pickup?.copy(lat = lat, lon = lon) else dropoff = dropoff?.copy(lat = lat, lon = lon)
        postMap?.show(pickup, dropoff, frame = false)
        measure()
    }

    /** Road distance and time between the two pins, shown on the map and used for the fare. */
    private fun measure() {
        val a = pickup
        val b = dropoff
        routeKm = null
        route = null
        updateFare()
        val info = view?.findViewById<TextView>(R.id.map_info) ?: return
        if (a == null || b == null) { info.visibility = View.GONE; return }
        val ticket = lookups
        Osrm.route(a, b) { res ->
            if (!isAdded || ticket != lookups || pickup != a || dropoff != b) return@route
            routeKm = res.km
            route = res
            // Without a road route, say plainly that the distance is only a guess.
            info.text = getString(if (res.live) R.string.route_info else R.string.route_info_guess, res.km, res.minutes)
            info.visibility = View.VISIBLE
            postMap?.road(res)
            updateFare()
        }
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
        val now = System.currentTimeMillis()
        for ((qh, qm) in quickTimes) {
            val c = (cal.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, qh); set(Calendar.MINUTE, qm) }
            val on = qh == h && qm == m
            if (on) matched = true
            val chip = timeChip(android.text.format.DateFormat.getTimeFormat(ctx).format(c.time), on)
            chip.tag = "time_$qh"
            // A time that has already passed today is greyed out and cannot be picked.
            if (c.timeInMillis <= now && !on) {
                chip.alpha = 0.35f
                chip.isEnabled = false
            }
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
        postMap?.resume()
        // Coming back later (even after midnight): "Today" must be today, and a chosen time that has passed
        // moves to tomorrow at 8:00, so a ride can never be set in the past.
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            val next = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
            cal.set(next.get(Calendar.YEAR), next.get(Calendar.MONTH), next.get(Calendar.DAY_OF_MONTH), 8, 0, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }
        buildDays()
        buildTimes()
    }

    override fun onPause() {
        super.onPause()
        postMap?.pause()
    }

    override fun onDestroyView() {
        main.removeCallbacks(findPlaces)
        lookups++  // ignore answers that arrive after the screen is gone
        super.onDestroyView()
    }

    override fun refresh() = showCar()

    /** "Riders will look for: White Perodua Myvi · AKN 4821", or a nudge to add the car. Tapping opens Safety & my info. */
    private fun showCar() {
        val line = view?.findViewById<TextView>(R.id.car_line) ?: return
        val uid = Session.userId(activity)
        val car = if (Session.isGuest(activity)) Car() else Db(activity).getCar(uid)
        // Only a nudge when the car is missing: once it is saved, the ride page shows it to riders.
        line.setText(R.string.add_car)
        line.visibility = if (asking || car.isSet) View.GONE else View.VISIBLE
        Fx.pressable(line)
        line.setOnClickListener {
            if (Session.requireAccount(activity)) startActivity(android.content.Intent(activity, SafetyActivity::class.java))
        }
    }

    private fun updateFare() {
        seatCountView.text = seats.toString()
        seatsLabel.text = resources.getQuantityString(R.plurals.seats_sub, seats, seats)
        val a = pickup
        val b = dropoff
        val km = routeKm ?: if (a != null && b != null) Places.estimateRoadKm(a, b) else null
        if (km == null) {
            fareTitle.setText(R.string.fare_title_wait)
            estimate.setText(R.string.rm_wait)
            return
        }
        if (km > Rules.MAX_KM) {
            // UniRide is for trips around campus: no price for a trip that cannot be posted.
            fareTitle.text = getString(R.string.fare_title_far, km)
            estimate.setText(R.string.rm_wait)
            return
        }
        fareTitle.text = getString(R.string.fare_title, km)
        // A passenger sees what they would pay if the driver offers three seats.
        estimate.text = Rules.rm(Rules.rateCents(km, if (asking) 3 else seats))
    }

    /** The route already on the map, or a fresh one if the pins have not been measured yet. */
    private fun withRoute(a: Place, b: Place, done: (RouteResult) -> Unit) {
        val known = route
        if (known != null) done(known) else Osrm.route(a, b, done)
    }

    private fun fail(msg: Int) {
        error.setText(msg)
        error.visibility = View.VISIBLE
        Fx.shake(btnPost)
    }

    /** [agreed] is true once the user has seen the ride rules and tapped I understand. */
    private fun submit(agreed: Boolean = false) {
        if (!Session.requireAccount(activity)) return
        val fromText = fromInput.text.toString().trim()
        val toText = toInput.text.toString().trim()
        if (fromText.isEmpty() || toText.isEmpty()) return fail(R.string.err_places)
        if (Geo.tidy(fromText).equals(Geo.tidy(toText), ignoreCase = true)) return fail(R.string.same_place)
        val a = pickup
        val b = dropoff
        if (a == null || b == null) {
            // Still looking them up (or not found): look again now instead of waiting.
            main.removeCallbacks(findPlaces)
            findPlaces()
            return fail(R.string.place_looking)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) return fail(R.string.past_time)
        error.visibility = View.GONE
        btnPost.isEnabled = false
        btnPost.setText(R.string.posting)
        val seatsOffered = seats
        val whenMs = cal.timeInMillis
        val request = asking
        withRoute(a, b) { route ->
            if (!isAdded) return@withRoute
            if (route.km > Rules.MAX_KM) {
                btnPost.isEnabled = true
                btnPost.setText(if (request) R.string.post_request else R.string.post_ride)
                return@withRoute fail(R.string.too_far)
            }
            if (!agreed) {
                // Everything checks out: a reminder of the rules (no cancelling in the last 30 minutes...)
                // before it is posted.
                btnPost.isEnabled = true
                btnPost.setText(if (request) R.string.post_request else R.string.post_ride)
                Popup.rules(activity, if (request) Popup.Plan.REQUEST else Popup.Plan.POST) { if (isAdded) submit(agreed = true) }
                return@withRoute
            }
            if (request) {
                Store.postRequest(activity, Session.userId(activity), a.name, b.name, whenMs, route.km, a, b) { id ->
                    if (!isAdded) return@postRequest
                    btnPost.isEnabled = true
                    btnPost.setText(R.string.post_request)
                    if (id <= 0) return@postRequest fail(R.string.err_cloud)
                    shareNewPlaces(a, b)
                    Popup.banner(activity, R.string.request_posted)
                    (activity as MainActivity).select(2)
                }
                return@withRoute
            }
            val women = view?.findViewById<android.widget.Switch>(R.id.switch_women)?.isChecked == true
            Store.postRide(activity, Session.userId(activity), a.name, b.name, whenMs, seatsOffered, route.km, women, a, b) { id ->
                if (!isAdded) return@postRide
                btnPost.isEnabled = true
                btnPost.setText(R.string.post_ride)
                if (id <= 0) return@postRide fail(R.string.err_cloud)
                shareNewPlaces(a, b)
                Db(activity).getRide(id)?.let { Reminders.schedule(activity, it) }
                Reminders.askOnce(activity)
                val copies = Rules.repeatTimes(whenMs, repeatDays)
                if (copies.isNotEmpty()) postCopies(a, b, copies, seatsOffered, route.km, women)
                Popup.banner(activity, R.string.posted_ok)
                (activity as MainActivity).select(2)
            }
        }
    }

    /** Posts the repeats one after another (each through the same rules as the first), then says how many went up. */
    private fun postCopies(a: Place, b: Place, times: List<Long>, seats: Int, km: Double, women: Boolean) {
        val app = activity.applicationContext
        val uid = Session.userId(app)
        var made = 0
        fun next(i: Int) {
            if (i == times.size) {
                if (isAdded) Popup.banner(activity, resources.getQuantityString(R.plurals.repeat_posted, made, made))
                return
            }
            Store.postRide(app, uid, a.name, b.name, times[i], seats, km, women, a, b) { id ->
                if (id > 0) { made++; Db(app).getRide(id)?.let { Reminders.schedule(app, it) } }
                next(i + 1)
            }
        }
        next(0)
    }
}
