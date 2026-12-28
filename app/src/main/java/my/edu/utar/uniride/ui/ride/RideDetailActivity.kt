package my.edu.utar.uniride.ui.ride

import android.animation.Animator
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Geo
import my.edu.utar.uniride.data.remote.Live
import my.edu.utar.uniride.data.remote.Osrm
import my.edu.utar.uniride.data.remote.RouteResult
import my.edu.utar.uniride.logic.Levels
import my.edu.utar.uniride.logic.Places
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Place
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.service.LocationService
import my.edu.utar.uniride.service.Reminders
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.ui.main.MainActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.ui.widget.SheetScrollView
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.Theme
import my.edu.utar.uniride.util.dp
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

/**
 * Ride details: OSRM route on an OpenStreetMap map, booking, cancelling and navigation hand-off,
 * plus the safety tools: SOS, share trip, report driver and block driver.
 */
class RideDetailActivity : BaseActivity() {

    private lateinit var db: Db
    private lateinit var map: MapView
    private lateinit var ride: Ride
    private var uid = -1L
    private var shimmer: Animator? = null
    private var routePts: List<GeoPoint>? = null
    private var sheetDown = false
    private var car: Marker? = null
    /** The route line and the destination pin, hidden until the trip starts (see [pickupPhase]). */
    private val DAY_MS = 86_400_000L
    private var routeLine: Polyline? = null
    private var endPin: Marker? = null
    private var startPin: GeoPoint? = null
    /** The driver's last spot as the server stamped it, and when this phone first saw that stamp. */
    private var spotStamp = -1L
    private var spotSeenAt = 0L
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val livePoll = object : Runnable {
        override fun run() {
            checkDriver()
            handler.postDelayed(this, LIVE_POLL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = packageName
        setContentView(R.layout.activity_ride_detail)

        db = Db(this)
        uid = Session.userId(this)
        val r = db.getRide(intent.getLongExtra("ride_id", -1))
        if (r == null) {
            finish()
            return
        }
        ride = r

        map = findViewById(R.id.map)
        map.setTileSource(TileSourceFactory.MAPNIK)
        // Dark mode: invert the map tiles so the screen is not a bright block at night.
        if (Theme.isNight(this)) map.overlayManager.tilesOverlay.setColorFilter(
            // invert brightness, keep it a little green and dim so it matches the app
            android.graphics.ColorMatrixColorFilter(floatArrayOf(
                -0.85f, 0f, 0f, 0f, 230f,
                0f, -0.85f, 0f, 0f, 236f,
                0f, 0f, -0.85f, 0f, 232f,
                0f, 0f, 0f, 1f, 0f)))
        map.setMultiTouchControls(true)
        // Start on the pickup instead of a zoomed-out world map while the route loads.
        (ride.pickup ?: Places.find(ride.origin))?.let {
            map.controller.setZoom(14.0)
            map.controller.setCenter(org.osmdroid.util.GeoPoint(it.lat, it.lon))
        }

        val timeFmt = android.text.format.DateFormat.getTimeFormat(this)
        findViewById<TextView>(R.id.from).text = ride.origin
        findViewById<TextView>(R.id.to).text = ride.dest
        findViewById<TextView>(R.id.time).text = timeFmt.format(java.util.Date(ride.departMs))
        findViewById<TextView>(R.id.date).text =
            Rules.localDate("EEEEdMMMM", ride.departMs)
        Fx.avatar(findViewById(R.id.avatar), ride.driverName)
        findViewById<TextView>(R.id.driver).text = ride.driverName

        val back = findViewById<View>(R.id.back)
        Fx.pressable(back)
        back.setOnClickListener { finish() }

        setUpSheet()

        val btnBook = findViewById<Button>(R.id.btn_book)
        val btnNav = findViewById<ImageView>(R.id.btn_nav)
        Fx.pressable(btnBook)
        Fx.pressable(btnNav)
        btnBook.setOnClickListener { onBookClicked() }
        btnNav.setOnClickListener { navigate() }
        // The driver card opens the driver's profile with their reviews.
        val card = findViewById<View>(R.id.driver_card)
        Fx.pressable(card)
        card.setOnClickListener {
            startActivity(android.content.Intent(this, DriverActivity::class.java)
                .putExtra(DriverActivity.EXTRA_ID, ride.driverId)
                .putExtra(DriverActivity.EXTRA_NAME, ride.driverName))
        }
        Fx.pressable(findViewById(R.id.btn_rate))
        findViewById<Button>(R.id.btn_rate).setOnClickListener { rateDriver() }
        findViewById<TextView>(R.id.women_tag).visibility = if (ride.womenOnly) View.VISIBLE else View.GONE
        // So riders know which car to look for.
        val car = db.getCar(ride.driverId)
        if (car.isSet) findViewById<TextView>(R.id.driver_car).apply {
            text = getString(R.string.look_for, car.describe())
            visibility = View.VISIBLE
        }

        for (id in listOf(R.id.btn_chat, R.id.btn_live, R.id.btn_start_trip, R.id.btn_end_trip)) Fx.pressable(findViewById(id))
        findViewById<Button>(R.id.btn_start_trip).setOnClickListener { startTrip() }
        findViewById<Button>(R.id.btn_end_trip).setOnClickListener { endTrip() }
        findViewById<Button>(R.id.btn_chat).setOnClickListener {
            startActivity(Intent(this, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_RIDE, ride.id))
        }
        findViewById<Button>(R.id.btn_live).setOnClickListener { onLiveClicked() }

        Fx.pressable(findViewById(R.id.btn_cancel_ride))
        findViewById<Button>(R.id.btn_cancel_ride).setOnClickListener { cancelRide() }
        findViewById<Button>(R.id.btn_no_show).setOnClickListener { reportNoShow() }

        val sos = findViewById<Button>(R.id.btn_sos)
        Fx.pressable(sos)
        sos.setOnClickListener { sos() }
        for ((id, action) in listOf<Pair<Int, () -> Unit>>(
            R.id.action_share to { shareTrip() }, R.id.action_calendar to { addToCalendar() }, R.id.action_report to { reportDriver() }, R.id.action_block to { toggleBlock() }
        )) {
            val v = findViewById<TextView>(id)
            smallIcon(v)
            Fx.pressable(v)
            v.setOnClickListener { action() }
        }

        // What "Verified" means, for someone deciding whether to get in a stranger's car.
        findViewById<View>(R.id.verified_badge).setOnClickListener {
            Popup.show(this, icon = R.drawable.ic_shield, title = getString(R.string.verified),
                message = getString(R.string.verified_explain), primary = R.string.close)
        }

        refreshRide()
        loadRoute()
        // Opened from "Rate your trip" in the activity feed.
        if (savedInstanceState == null && intent.getBooleanExtra("rate", false) && db.activeBookingId(ride.id, uid) != 0L)
            findViewById<View>(R.id.btn_rate).post { rateDriver() }
    }

    private fun refreshRide() {
        val fresh = db.getRide(ride.id) ?: return
        ride = fresh
        findViewById<TextView>(R.id.price).text = Rules.rm(ride.rateCents)
        findViewById<TextView>(R.id.seats).text = getString(R.string.seats_of, ride.seatsLeft, ride.seatsTotal)
        Fx.seatBars(findViewById<LinearLayout>(R.id.seat_bar), ride.seatsTotal, ride.seatsLeft,
            R.drawable.bg_seat_on, R.drawable.bg_seat_off, wDp = 28, hDp = 8)
        val rating = Fx.stars(ride)
        val count = db.ridesBy(ride.driverId).let { resources.getQuantityString(R.plurals.rides_given, it, it) }
        Levels.badge(findViewById(R.id.driver_level), Levels.of(db, ride.driverId))
        findViewById<TextView>(R.id.driver_rating).text =
            listOf(rating, count, getString(R.string.see_reviews)).filter { it.isNotEmpty() }.joinToString(" · ")

        val btnBook = findViewById<Button>(R.id.btn_book)
        val booked = db.activeBookingId(ride.id, uid) != 0L
        // Booking is the page's one strong button; once booked, cancelling becomes a quiet outlined one.
        if (booked) {
            btnBook.setText(R.string.cancel_booking)
            btnBook.setBackgroundResource(R.drawable.bg_btn_outline)
            btnBook.setTextColor(getColor(R.color.rose))
        } else {
            btnBook.setBackgroundResource(R.drawable.bg_btn_dark)
            btnBook.setTextColor(android.graphics.Color.WHITE)
            btnBook.text = Fx.highlight(getString(R.string.book_seat_price, Rules.rm(ride.rateCents)),
                Rules.rm(ride.rateCents), getColor(R.color.lime))
        }
        val mine = ride.driverId == uid
        val blocked = !mine && db.isBlocked(uid, ride.driverId)
        // Once the ride has left, or the driver has started or ended the trip, it can no longer be booked or cancelled.
        val left = ride.departMs <= System.currentTimeMillis() || ride.started || ride.ended
        val cancelled = ride.cancelled
        btnBook.visibility = if (mine || left || cancelled || (blocked && !booked)) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btn_rate).visibility = if (booked && !cancelled) View.VISIBLE else View.GONE
        // After it leaves, the driver can say a passenger did not turn up (one report per ride).
        val noShow = findViewById<Button>(R.id.btn_no_show)
        val since = System.currentTimeMillis() - ride.departMs
        noShow.visibility = if (!Session.isGuest(this) && mine && !cancelled && since in 0..DAY_MS &&
            ride.seatsTotal > ride.seatsLeft) View.VISIBLE else View.GONE
        noShow.isEnabled = !db.hasReported(ride.id, uid)
        noShow.setText(if (noShow.isEnabled) R.string.no_show else R.string.no_show_sent)
        // "You can cancel until 7:30 PM": the 30-minute rule shown before it bites.
        val until = findViewById<TextView>(R.id.cancel_until)
        val now = System.currentTimeMillis()
        if (booked && !left && !cancelled) {
            val last = ride.departMs - Rules.CANCEL_CUTOFF_MS
            show(until, if (now < last) getString(R.string.cancel_until, timeText(last), Fx.until(this, last).lowercase())
                        else getString(R.string.cancel_closed))
        } else until.visibility = View.GONE
        findViewById<View>(R.id.action_calendar).visibility = if ((booked || mine) && !left && !cancelled) View.VISIBLE else View.GONE
        val note = findViewById<TextView>(R.id.cancelled_note)
        if (cancelled) show(note, getString(if (mine) R.string.cancelled_you else R.string.cancelled_by_driver,
            Rules.cancelText(this, ride.cancelReason)))
        else note.visibility = View.GONE

        // SOS for the people on this trip: riders who booked it and the driver.
        val account = !Session.isGuest(this)
        // It stays during the trip (up to 12 hours after it leaves).
        val onTrip = System.currentTimeMillis() < ride.departMs + 12 * 3_600_000L && !cancelled && !ride.ended
        findViewById<View>(R.id.btn_sos).visibility = if (account && (booked || mine) && onTrip) View.VISIBLE else View.GONE
        findViewById<View>(R.id.btn_cancel_ride).visibility = if (account && mine && !left && !cancelled) View.VISIBLE else View.GONE
        // The ride's chat: the driver and the riders who booked.
        // The driver only gets the chat once someone has booked: before that there is nobody to talk to.
        val riders = ride.seatsTotal - ride.seatsLeft
        findViewById<View>(R.id.btn_chat).visibility =
            if (account && (booked || (mine && riders > 0))) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btn_chat).setText(if (mine) R.string.chat_open_driver else R.string.chat_open)
        val ended = ride.ended
        refreshLive(account && mine && !cancelled && !ended, account && booked && !cancelled && !ended)
        // Once the driver has ended the trip, both sides see it is completed.
        val done = findViewById<TextView>(R.id.trip_done_note)
        if (ended && (mine || booked)) show(done,
            if (mine) getString(R.string.trip_done_driver, timeText(ride.endedMs))
            else getString(R.string.trip_done_rider, timeText(ride.endedMs), ride.driverName))
        else done.visibility = View.GONE
        findViewById<View>(R.id.btn_end_trip).visibility =
            if (account && mine && !cancelled && ride.started && !ended) View.VISIBLE else View.GONE
        if (ended && booked) askToRate()
        // The driver confirms once that everyone is in the car; then both sides' maps show the whole route.
        findViewById<View>(R.id.btn_start_trip).visibility =
            if (account && mine && !cancelled && !ride.started && riders > 0 && Live.shareOpen(ride)) View.VISIBLE else View.GONE
        applyPhase()
        // Report and block are about someone else, so not on your own ride, and not for guests.
        val other = if (account && !mine) View.VISIBLE else View.GONE
        findViewById<View>(R.id.action_report).visibility = other
        findViewById<View>(R.id.action_block).visibility = other
        findViewById<TextView>(R.id.action_block).setText(if (blocked) R.string.unblock else R.string.block)
        findViewById<TextView>(R.id.action_report).setText(if (db.hasReported(ride.id, uid)) R.string.reported else R.string.report)

        val error = findViewById<TextView>(R.id.error)
        if (cancelled) {
            error.visibility = View.GONE
        } else if (left && !mine && !booked) {
            error.setText(R.string.err_departed)
            error.visibility = View.VISIBLE
        } else if (blocked && !booked) {
            error.setText(R.string.err_blocked)
            error.visibility = View.VISIBLE
        } else if (error.text.toString() == getString(R.string.err_blocked)) {
            error.visibility = View.GONE
        }
    }

    /** Shrinks a chip's icon to 16dp so it sits well next to small text. */
    private fun smallIcon(v: TextView) {
        val d = v.compoundDrawablesRelative[0] ?: return
        d.setBounds(0, 0, dp(16), dp(16))
        v.setCompoundDrawablesRelative(d, null, null, null)
    }

    // ---- live location ------------------------------------------------------------------

    /** The driver's share button and the line under it; riders see whether the driver is sharing. */
    private fun refreshLive(driving: Boolean, riding: Boolean) {
        val button = findViewById<Button>(R.id.btn_live)
        val status = findViewById<TextView>(R.id.live_status)
        val sharing = LocationService.sharing == ride.id
        // "Location is off" under the button: tapping it opens the phone's Location settings.
        status.setOnClickListener { if (driving && sharing && !LocationService.locationOn(this)) openLocationSettings() }
        button.visibility = if (driving && !Live.shareOver(ride)) View.VISIBLE else View.GONE
        button.setText(if (sharing) R.string.live_stop_sharing else R.string.live_share)
        when {
            driving && sharing -> show(status, getString(
                if (LocationService.locationOn(this)) R.string.live_you_sharing else R.string.live_status_off))
            driving && !Live.shareOver(ride) && !Live.shareOpen(ride) -> show(status, getString(R.string.live_from))
            riding && Live.shareOpen(ride) -> if (status.visibility != View.VISIBLE)
                show(status, getString(R.string.live_waiting, ride.driverName))
            else -> status.visibility = View.GONE
        }
        val watch = (riding || (driving && sharing)) && Live.shareOpen(ride)
        handler.removeCallbacks(livePoll)
        if (watch) handler.post(livePoll) else car?.let { map.overlays.remove(it); car = null; map.invalidate() }
    }

    private fun show(v: TextView, text: String) {
        v.text = text
        v.visibility = View.VISIBLE
    }

    /** Moves the driver's car on the map to their last shared spot. */
    private fun checkDriver() {
        Live.where(this, ride.id) { spot ->
            if (isFinishing || isDestroyed) return@where
            // The server's clock stamps each spot, and this phone's clock can be minutes off, so "how old" is
            // measured from when this phone first saw a new stamp.
            val now = System.currentTimeMillis()
            if (spot != null && spot.atMs != spotStamp) {
                spotSeenAt = now
                spotStamp = spot.atMs
            }
            val fresh = spot != null && now - spotSeenAt < Live.STALE_MS
            val driving = ride.driverId == uid
            if (driving && LocationService.sharing == ride.id) {
                // Tell the driver when riders cannot see them yet, instead of leaving them to think it works.
                val status = findViewById<TextView>(R.id.live_status)
                show(status, getString(when {
                    !LocationService.locationOn(this) -> R.string.live_status_off
                    LocationService.sendFailed -> R.string.live_send_failed
                    LocationService.lastOk == 0L && now - LocationService.startedAt > 15_000L -> R.string.live_finding
                    else -> R.string.live_you_sharing
                }))
            }
            if (!driving) {
                val status = findViewById<TextView>(R.id.live_status)
                // Before pick-up: about how far away the car is (straight line at town speed, at least 1 minute).
                val pick = startPin
                if (fresh && pick != null && pickupPhase()) {
                    val km = Places.haversineKm(Place("", spot!!.lat, spot.lon), Place("", pick.latitude, pick.longitude))
                    val min = maxOf(1, Math.round(km / 30.0 * 60.0).toInt())
                    show(status, if (km < 0.15) getString(R.string.live_arrived, ride.driverName)
                                 else getString(R.string.live_eta, ride.driverName, min, ago(spotSeenAt)))
                } else if (fresh) show(status, getString(R.string.live_seen, ride.driverName, ago(spotSeenAt)))
                else show(status, getString(if (spot == null) R.string.live_waiting else R.string.live_lost, ride.driverName))
            }
            if (!fresh) {
                car?.let { map.overlays.remove(it); car = null; map.invalidate() }
                return@where
            }
            val at = GeoPoint(spot!!.lat, spot.lon)
            val first = car == null
            val m = car ?: Marker(map).also {
                it.icon = getDrawable(R.drawable.bg_car_live)
                it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                it.title = if (driving) getString(R.string.live_you) else ride.driverName
                map.overlays.add(it)
                car = it
            }
            m.position = at
            if (first) { if (pickupPhase()) zoomToRoute() else map.controller.animateTo(at) }
            map.invalidate()
        }
        // Riders find out that the driver has started the trip (their map switches to the whole route), and
        // later that the driver ended it (the ride shows as completed and they are asked to rate the driver).
        if (!ride.ended && ride.driverId != uid) Live.tripTimes(this, ride.id) { t ->
            if (isFinishing || isDestroyed || t == null) return@tripTimes
            val (startMs, endMs) = t
            if (startMs > 0L && !ride.started) {
                ride = ride.copy(startedMs = startMs)
                applyPhase()
                if (endMs <= 0L) Popup.banner(this, getString(R.string.trip_on_way, ride.dest))
            }
            if (endMs > 0L && !ride.ended) {
                db.markEnded(ride.id, startMs, endMs)
                refreshRide()
            }
        }
    }

    /**
     * Before the driver confirms the pick-up (from 30 minutes before the ride), the driver and the booked riders
     * see only the pick-up pin and the driver's car; after it, the whole route with both pins.
     */
    private fun pickupPhase(): Boolean {
        if (ride.cancelled || ride.started || !Live.shareOpen(ride) || Session.isGuest(this)) return false
        return ride.driverId == uid || db.activeBookingId(ride.id, uid) != 0L
    }

    /** Shows or hides the route and destination pin for [pickupPhase]; the map only re-fits when that changes. */
    private fun applyPhase(force: Boolean = false) {
        val before = pickupPhase()
        routeLine?.isEnabled = !before
        endPin?.isEnabled = !before
        map.invalidate()
        if (force || before != shownPhase) { shownPhase = before; zoomToRoute() }
    }
    private var shownPhase: Boolean? = null

    /** The driver confirms that everyone has arrived; the ride is then completed and live location stops. */
    private fun endTrip() {
        Popup.show(
            this, icon = R.drawable.ic_flag,
            title = getString(R.string.end_trip_title),
            message = getString(R.string.end_trip_message, ride.dest),
            primary = R.string.end_trip_yes,
            onPrimary = {
                val button = findViewById<View>(R.id.btn_end_trip)
                button.isEnabled = false
                Store.endTrip(this, ride.id, uid) done@{ code ->
                    if (isFinishing || isDestroyed) return@done
                    button.isEnabled = true
                    when (code) {
                        0 -> {
                            if (LocationService.sharing == ride.id) LocationService.stop(this)
                            refreshRide()
                            Popup.banner(this, R.string.trip_ended)
                        }
                        1 -> refreshRide()
                        2 -> showError(R.string.err_end_setup)
                        else -> showError(R.string.err_cloud)
                    }
                }
            },
            secondary = R.string.not_yet
        )
    }

    /** "11:04 am", in the phone's own 12- or 24-hour style. */
    private fun timeText(ms: Long): String = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(ms))

    /** Once a trip is completed, a passenger who has not rated the driver gets the Trip completed page once. */
    private fun askToRate() {
        if (db.myReview(ride.id, uid) != null) return
        val prefs = getSharedPreferences("rate_asked", MODE_PRIVATE)
        val key = "ride_${ride.id}"
        if (prefs.getBoolean(key, false)) return
        prefs.edit().putBoolean(key, true).apply()
        RateActivity.open(this, ride.id)
    }

    private fun startTrip() {
        Popup.show(
            this, icon = R.drawable.ic_check,
            title = getString(R.string.start_trip_title),
            message = getString(R.string.start_trip_message, ride.dest),
            primary = R.string.start_trip_yes,
            onPrimary = {
                val button = findViewById<View>(R.id.btn_start_trip)
                button.isEnabled = false
                Store.startTrip(this, ride.id, uid) done@{ code ->
                    if (isFinishing || isDestroyed) return@done
                    button.isEnabled = true
                    when (code) {
                        0 -> { refreshRide(); Popup.banner(this, getString(R.string.trip_on_way, ride.dest)) }
                        1 -> refreshRide()
                        2 -> showError(R.string.err_start_setup)
                        else -> showError(R.string.err_cloud)
                    }
                }
            },
            secondary = R.string.cancel
        )
    }

    /** "just now", "40 s ago", "2 min ago". */
    private fun ago(ms: Long): String {
        val s = ((System.currentTimeMillis() - ms) / 1000).coerceAtLeast(0)
        return when {
            s < 10 -> getString(R.string.ago_now)
            s < 60 -> getString(R.string.ago_seconds, s.toInt())
            else -> getString(R.string.ago_minutes, (s / 60).toInt())
        }
    }

    private fun onLiveClicked() {
        if (LocationService.sharing == ride.id) {
            LocationService.stop(this)
            Popup.banner(this, R.string.live_stopped)
            handler.postDelayed({ if (!isFinishing && !isDestroyed) refreshRide() }, 300)
            return
        }
        if (!Live.shareOpen(ride)) {
            Popup.show(this, icon = R.drawable.ic_clock, title = getString(R.string.live_early_title),
                message = getString(R.string.live_from), primary = R.string.close)
            return
        }
        Popup.show(
            this, icon = R.drawable.ic_pin,
            title = getString(R.string.live_confirm_title),
            message = getString(R.string.live_confirm_message),
            primary = R.string.live_start,
            onPrimary = {
                // Android 13+ also asks before the app can show notifications outside the app, like the
                // "Sharing your live location" one.
                val ask = buildList {
                    if (!LocationService.canUseLocation(this@RideDetailActivity)) {
                        add(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    if (!Reminders.canNotify(this@RideDetailActivity) && Build.VERSION.SDK_INT >= 33)
                        add(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                if (ask.isEmpty()) startSharing() else requestPermissions(ask.toTypedArray(), REQ_LOCATION)
            },
            secondary = R.string.cancel
        )
    }

    private fun startSharing() {
        LocationService.start(this, ride.id)
        handler.postDelayed({ if (!isFinishing && !isDestroyed) refreshRide() }, 300)
        // Allowing location for the app is not enough: the phone's own Location switch must be on too, or
        // nothing is found and riders keep seeing "hasn't shared their location yet". It starts by itself once on.
        if (!LocationService.locationOn(this)) askLocationOn()
        else Popup.banner(this, R.string.live_started)
    }

    /** Opens the phone's Location settings, where the driver turns Location on. */
    private fun askLocationOn() {
        Popup.show(this, icon = R.drawable.ic_location, title = getString(R.string.live_off_title),
            message = getString(R.string.live_off_message), primary = R.string.live_off_open,
            onPrimary = { openLocationSettings() }, secondary = R.string.cancel)
    }

    private fun openLocationSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (e: Exception) {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_LOCATION) return
        if (LocationService.canUseLocation(this)) startSharing()
        else Popup.show(this, icon = R.drawable.ic_pin, title = getString(R.string.live_need_permission_title),
            message = getString(R.string.live_need_permission), primary = R.string.close)
    }

    // ---- safety -------------------------------------------------------------------------

    /** Emergency options: call or text the saved contact, or call 999. Nothing is dialled or sent by itself. */
    private fun sos() {
        val c = db.getContact(uid)
        val items = ArrayList<Popup.Choice>()
        if (c.hasEmergency) {
            items.add(Popup.Choice(getString(R.string.sos_call, c.emName), R.drawable.ic_phone, "sos_call") { dial(c.emPhone) })
            items.add(Popup.Choice(getString(R.string.sos_sms, c.emName), R.drawable.ic_sms, "sos_sms") { textTrip(c.emPhone) })
        } else {
            items.add(Popup.Choice(getString(R.string.sos_add_contact), R.drawable.ic_person, "sos_add") {
                startActivity(Intent(this, SafetyActivity::class.java))
            })
        }
        items.add(Popup.Choice(getString(R.string.sos_999), R.drawable.ic_phone, "sos_999", danger = true) { dial("999") })
        Popup.choices(
            this, R.drawable.ic_warning, getString(R.string.sos_title),
            getString(if (c.hasEmergency) R.string.sos_message else R.string.sos_no_contact), items
        )
    }

    private fun dial(number: String) =
        open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))

    private fun textTrip(number: String) {
        val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(ride.departMs))
        val body = getString(R.string.sos_sms_body, ride.origin, ride.dest, Rules.localDate("EEEdMMM", ride.departMs) + " " + time, ride.driverName)
        open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).putExtra("sms_body", body))
    }

    /** Shares the trip as text through any app the user picks (WhatsApp, Telegram, SMS...). */
    private fun shareTrip() {
        val text = getString(R.string.share_text, ride.origin, ride.dest, Rules.whenText(ride.departMs),
            ride.driverName, Rules.rm(ride.rateCents))
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        open(Intent.createChooser(send, getString(R.string.share_trip)))
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: android.content.ActivityNotFoundException) {
            Popup.banner(this, R.string.no_app)
        }
    }

    private fun reportDriver() {
        val reasons = resources.getStringArray(R.array.report_reasons)
        val items = reasons.mapIndexed { i, r ->
            Popup.Choice(r, R.drawable.ic_flag, "reason_$i") {
                Store.report(this, ride.id, uid, ride.driverId, REASON_KEYS[i]) { ok ->
                    if (isFinishing || isDestroyed) return@report
                    Popup.banner(this, if (ok) R.string.reported_ok else R.string.err_cloud)
                    refreshRide()
                }
            }
        }
        Popup.choices(this, R.drawable.ic_flag, getString(R.string.report_title, ride.driverName),
            getString(R.string.report_message), items, close = R.string.cancel)
    }

    /** A pop-up listing the reasons to cancel (emergency first); [then] gets the chosen reason's key. */
    private fun askReason(title: String, message: String, then: (String) -> Unit) {
        val icons = mapOf("emergency" to R.drawable.ic_warning, "car_trouble" to R.drawable.ic_flag,
            "plans_changed" to R.drawable.ic_calendar, "other" to R.drawable.ic_person)
        val items = Rules.CANCEL_REASONS.map { key ->
            Popup.Choice(Rules.cancelText(this, key), icons.getValue(key), "reason_$key",
                danger = key == "emergency") { then(key) }
        }
        Popup.choices(this, R.drawable.ic_block, title, message, items, close = R.string.keep_it)
    }

    /** True (after saying so) when the ride leaves within 30 minutes, so it can no longer be cancelled. */
    private fun tooLate(): Boolean {
        if (!Rules.tooLateToCancel(ride.departMs)) return false
        Popup.show(this, icon = R.drawable.ic_clock, title = getString(R.string.cancel_late_title),
            message = getString(R.string.cancel_late_message), primary = R.string.close)
        return true
    }

    /** The driver cancels the whole ride: picks a reason, confirms, and every passenger is told. */
    private fun cancelRide() {
        if (tooLate()) return
        askReason(getString(R.string.cancel_ride_title), getString(R.string.cancel_ride_reason)) { reason ->
            val riders = ride.seatsTotal - ride.seatsLeft
            Popup.show(
                this, icon = R.drawable.ic_block,
                title = getString(R.string.cancel_ride_title),
                message = if (riders > 0) resources.getQuantityString(R.plurals.cancel_ride_riders, riders, riders,
                    Rules.cancelText(this, reason)) else getString(R.string.cancel_ride_nobody),
                primary = R.string.cancel_ride_yes,
                onPrimary = {
                    val button = findViewById<View>(R.id.btn_cancel_ride)
                    button.isEnabled = false
                    Store.cancelRide(this, ride.id, uid, reason) done@{ code ->
                        if (isFinishing || isDestroyed) return@done
                        button.isEnabled = true
                        when (code) {
                            0 -> {
                                if (LocationService.sharing == ride.id) LocationService.stop(this)
                                Reminders.cancel(this, ride.id)
                                refreshRide()
                                Popup.banner(this, R.string.ride_cancelled_ok)
                            }
                            1 -> { refreshRide(); if (!tooLate()) showError(R.string.err_departed) }
                            2 -> showError(R.string.err_cancel_setup)
                            else -> showError(R.string.err_cloud)
                        }
                    }
                },
                secondary = R.string.keep_it
            )
        }
    }

    private fun toggleBlock() {
        if (db.isBlocked(uid, ride.driverId)) {
            Store.unblock(this, uid, ride.driverId) { ok ->
                if (isFinishing || isDestroyed) return@unblock
                Popup.banner(this, if (ok) R.string.unblocked_ok else R.string.err_cloud)
                refreshRide()
            }
            return
        }
        Popup.show(
            this, icon = R.drawable.ic_block,
            title = getString(R.string.block_title, ride.driverName),
            message = getString(R.string.block_message),
            primary = R.string.block,
            onPrimary = {
                Store.block(this, uid, ride.driverId) { ok ->
                    if (isFinishing || isDestroyed) return@block
                    Popup.banner(this, if (ok) R.string.blocked_ok else R.string.err_cloud)
                    refreshRide()
                }
            },
            secondary = R.string.cancel
        )
    }

    /** Rating pop-up with five stars. Rating the same ride again updates the old rating. */
    private fun rateDriver() {
        Popup.rate(this, ride.driverName, db.myReview(ride.id, uid)) { stars, tags, comment ->
            Store.rate(this, ride.id, uid, ride.driverId, stars, tags, comment) { ok ->
                if (isFinishing || isDestroyed) return@rate
                Popup.banner(this, if (ok) R.string.rated_ok else R.string.err_cloud)
                refreshRide()
            }
        }
    }

    private fun showError(msg: Int) {
        val e = findViewById<TextView>(R.id.error)
        e.setText(msg)
        e.visibility = View.VISIBLE
        Fx.shake(findViewById(R.id.btn_book))
    }

    private fun onBookClicked() {
        if (!Session.requireAccount(this)) return
        findViewById<View>(R.id.error).visibility = View.GONE
        if (db.activeBookingId(ride.id, uid) != 0L) {
            if (tooLate()) return
            // The passenger says why first (an emergency, plans changed...), so the driver knows.
            askReason(getString(R.string.cancel_seat_title), getString(R.string.cancel_seat_message, ride.driverName)) { reason ->
                busy(true)
                Store.cancel(this, ride.id, uid, reason) { code ->
                    if (isFinishing || isDestroyed) return@cancel
                    busy(false)
                    when (code) {
                        0 -> {
                            Reminders.cancel(this, ride.id)
                            refreshRide()
                            Popup.banner(this, R.string.cancelled_ok)
                        }
                        Store.OFFLINE -> showError(R.string.err_cloud)
                        else -> { refreshRide(); if (!tooLate()) showError(R.string.err_departed) }
                    }
                }
            }
            return
        }
        // First a reminder of the rules (no cancelling in the last 30 minutes...), then book.
        Popup.rules(this, Popup.Plan.BOOK, ride.rateCents) {
            if (ride.womenOnly) {
                // Honour system: the rider confirms before the seat is booked.
                Popup.show(
                    this, icon = R.drawable.ic_person,
                    title = getString(R.string.women_title), message = getString(R.string.women_message),
                    primary = R.string.i_confirm, onPrimary = { book() }, secondary = R.string.cancel
                )
            } else book()
        }
    }

    /** Stops a second tap while a booking is being sent. */
    private fun busy(on: Boolean) {
        findViewById<View>(R.id.btn_book).isEnabled = !on
    }

    private fun book() {
        busy(true)
        Store.book(this, ride.id, uid) { code ->
            if (isFinishing || isDestroyed) return@book
            busy(false)
            booked(code)
        }
    }

    private fun booked(code: Int) {
        when (code) {
            0 -> {
                refreshRide()
                Reminders.schedule(this, ride)
                Reminders.askOnce(this)
                Popup.booked(this, ride) {
                    val trips = Intent(this, MainActivity::class.java)
                    trips.putExtra("tab", 2)
                    trips.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    startActivity(trips)
                    finish()
                }
            }
            1 -> showError(R.string.err_full)
            2 -> showError(R.string.err_already)
            3 -> showError(R.string.err_own)
            5 -> showError(R.string.err_blocked)
            6 -> { showError(R.string.err_departed); refreshRide() }
            7 -> refreshRide()   // the driver cancelled it meanwhile: the note says so
            Store.OFFLINE -> showError(R.string.err_cloud)
            else -> finish()
        }
    }

    private fun loadRoute() {
        val skeleton = findViewById<View>(R.id.skeleton)
        shimmer = Fx.shimmer(skeleton)
        // Typed places are looked up on the map first (usually already remembered on this phone).
        Thread {
            val a = ride.pickup ?: Geo.lookup(this, ride.origin)
            val b = ride.dropoff ?: Geo.lookup(this, ride.dest)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (a == null || b == null) {
                    shimmer?.cancel()
                    skeleton.visibility = View.GONE
                    // No map for typed places: offer the phone's maps app with the two names instead of a dead end.
                    findViewById<TextView>(R.id.source).apply {
                        setText(R.string.route_open_maps)
                        setTextColor(getColor(R.color.emerald))
                        minHeight = this@RideDetailActivity.dp(48)
                        gravity = android.view.Gravity.CENTER
                        setOnClickListener { openInMaps() }
                    }
                    return@runOnUiThread
                }
                showRoute(a, b, skeleton)
            }
        }.start()
    }

    /** Puts the ride in the phone's calendar, with the route and the driver, for an hour from when it leaves. */
    private fun addToCalendar() {
        val i = android.content.Intent(android.content.Intent.ACTION_INSERT)
            .setData(android.provider.CalendarContract.Events.CONTENT_URI)
            .putExtra(android.provider.CalendarContract.Events.TITLE, getString(R.string.calendar_title, ride.origin, ride.dest))
            .putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, ride.origin)
            .putExtra(android.provider.CalendarContract.Events.DESCRIPTION, getString(R.string.calendar_body, ride.driverName, Rules.rm(ride.rateCents)))
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, ride.departMs)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, ride.departMs + 3_600_000L)
        runCatching { startActivity(i) }.onFailure { showError(R.string.err_no_calendar) }
    }

    /** The driver picks the passenger who did not come; it is sent as a report the team can see. */
    private fun reportNoShow() {
        val riders = db.ridersOn(ride.id)
        if (riders.isEmpty()) return
        val names = riders.map { it.second }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.no_show_title)
            .setItems(names) { _, i ->
                Store.report(this, ride.id, uid, riders[i].first, "no_show") { ok ->
                    if (isFinishing || isDestroyed) return@report
                    if (ok) { Popup.banner(this, R.string.no_show_sent); refreshRide() } else showError(R.string.err_cloud)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Opens directions from the pick-up to the destination in the phone's maps app, if there is one. */
    private fun openInMaps() {
        val uri = android.net.Uri.parse("https://www.google.com/maps/dir/?api=1&origin=" +
            android.net.Uri.encode(ride.origin) + "&destination=" + android.net.Uri.encode(ride.dest))
        runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
            .onFailure { showError(R.string.err_no_maps) }
    }

    private fun showRoute(a: Place, b: Place, skeleton: View) {
        Osrm.route(a, b) { res ->
            if (isFinishing || isDestroyed) return@route
            shimmer?.cancel()
            skeleton.visibility = View.GONE
            val info = findViewById<TextView>(R.id.info)
            info.visibility = View.VISIBLE
            info.text = getString(R.string.route_info, res.km, res.minutes)
            findViewById<TextView>(R.id.arrive).text =
                android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(ride.departMs + res.minutes * 60_000L))
            Fx.crossfade(info)
            // Only say where the route came from when it is a guess; a real road route needs no label.
            findViewById<TextView>(R.id.source).apply {
                if (res.live) visibility = View.GONE else setText(R.string.route_offline)
            }
            drawRoute(a, b, res)
        }
    }

    private fun drawRoute(a: Place, b: Place, res: RouteResult) {
        val pts = res.points.map { GeoPoint(it[0], it[1]) }
        val line = Polyline()
        routeLine = line
        line.setPoints(pts)
        line.outlinePaint.color = getColor(R.color.emerald)
        line.outlinePaint.strokeWidth = 12f
        map.overlays.add(line)
        // The same pins as on the Post map: green for the pick-up, dark for the destination,
        // matching the dots next to the two places below the map.
        for ((p, icon) in listOf(a to R.drawable.ic_pin, b to R.drawable.ic_pin_end)) {
            val m = Marker(map)
            m.position = GeoPoint(p.lat, p.lon)
            m.title = p.name
            m.icon = getDrawable(icon)
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.setOnMarkerClickListener { _, _ -> true }  // no info bubble: the names are below the map
            map.overlays.add(m)
            if (p === b) endPin = m else startPin = m.position
        }
        routePts = pts
        applyPhase(force = true)
    }

    /** Fits the map to the route, or before the pick-up to the pick-up pin and the driver's car. */
    private fun zoomToRoute() {
        val start = startPin
        if (pickupPhase() && start != null) {
            val near = listOfNotNull(start, car?.position)
            map.post {
                if (near.size > 1) map.zoomToBoundingBox(BoundingBox.fromGeoPoints(near), true, 120)
                else { map.controller.setZoom(17.0); map.controller.setCenter(start) }
                map.invalidate()
            }
            return
        }
        val pts = routePts ?: return
        map.post {
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts), true, 80)
            map.invalidate()
        }
    }

    /**
     * The details sheet sits over the map. It is never taller than about two thirds of the screen
     * (longer content scrolls inside it, see [SheetScrollView]), and it slides down to a small strip, showing the whole map,
     * when the user taps or drags its handle, or swipes down on it while it is scrolled to the top.
     * Swiping up or tapping the handle again brings it back.
     */
    private fun setUpSheet() {
        val sheet = findViewById<SheetScrollView>(R.id.sheet)
        val handle = findViewById<View>(R.id.sheet_handle)
        val peek = dp(150)

        // Keep the route visible above the part of the sheet that shows.
        fun fitMap() {
            val visible = (sheet.height - sheet.translationY).toInt()
            val lp = map.layoutParams as android.widget.FrameLayout.LayoutParams
            val margin = (visible - dp(28)).coerceAtLeast(0)
            if (lp.bottomMargin != margin) { lp.bottomMargin = margin; map.requestLayout() }
        }
        fun slide(down: Boolean) {
            sheetDown = down
            val to = if (down) (sheet.height - peek).coerceAtLeast(0).toFloat() else 0f
            sheet.animate().translationY(to).setDuration(250)
                .withEndAction { fitMap(); zoomToRoute() }.start()
        }
        sheet.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (sheetDown) sheet.translationY = (sheet.height - peek).coerceAtLeast(0).toFloat()
            if (bottom - top != oldBottom - oldTop) { fitMap(); zoomToRoute() }
        }
        handle.setOnClickListener { slide(!sheetDown) }

        // Swipes anywhere on the sheet: down at the top of its content slides it down, up brings it back.
        sheet.isDown = { sheetDown }
        sheet.onDrag = { dy ->
            val start = if (sheetDown) (sheet.height - peek).coerceAtLeast(0).toFloat() else 0f
            sheet.translationY = (start + dy).coerceIn(0f, (sheet.height - peek).coerceAtLeast(0).toFloat())
        }
        sheet.onRelease = { dy -> slide(if (kotlin.math.abs(dy) > dp(40)) dy > 0 else sheetDown) }
    }

    /** Hands over to Google Maps, which shows live traffic for the same trip. */
    private fun navigate() {
        val a = ride.pickup ?: Places.find(ride.origin)
        val b = ride.dropoff ?: Places.find(ride.dest)
        fun at(p: Place?, name: String) =
            if (p != null) String.format(Locale.US, "%f,%f", p.lat, p.lon) else Uri.encode("$name, Malaysia")
        val uri = Uri.parse(
            "https://www.google.com/maps/dir/?api=1&origin=" + at(a, ride.origin) +
                "&destination=" + at(b, ride.dest) + "&travelmode=driving"
        )
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    override fun onResume() {
        super.onResume()
        if (::ride.isInitialized) refreshRide()
        if (::map.isInitialized) map.onResume()
        if (RateActivity.justRated) {
            RateActivity.justRated = false
            Popup.banner(this, R.string.rated_ok)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(livePoll)
        if (::map.isInitialized) map.onPause()
    }

    private companion object {
        const val LIVE_POLL_MS = 8_000L
        const val REQ_LOCATION = 31
        /** Saved with a report in English, whatever the app's language, so reports read the same. */
        val REASON_KEYS = listOf("late_or_no_show", "unsafe_driving", "rude_or_harassing", "did_not_match", "other")
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        shimmer?.cancel()
        super.onDestroy()
    }
}
