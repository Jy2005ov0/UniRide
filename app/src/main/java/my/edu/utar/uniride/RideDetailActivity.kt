package my.edu.utar.uniride

import android.animation.Animator
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale

/** Ride details: OSRM route on an OpenStreetMap map, booking, cancelling and navigation hand-off. */
class RideDetailActivity : BaseActivity() {

    private lateinit var db: Db
    private lateinit var map: MapView
    private lateinit var ride: Ride
    private var uid = -1L
    private var shimmer: Animator? = null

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
        map.setMultiTouchControls(true)

        val timeFmt = android.text.format.DateFormat.getTimeFormat(this)
        findViewById<TextView>(R.id.from).text = ride.origin
        findViewById<TextView>(R.id.to).text = ride.dest
        findViewById<TextView>(R.id.time).text = timeFmt.format(java.util.Date(ride.departMs))
        findViewById<TextView>(R.id.date).text =
            java.text.SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(java.util.Date(ride.departMs))
        Fx.avatar(findViewById(R.id.avatar), ride.driverName)
        findViewById<TextView>(R.id.driver).text = ride.driverName

        val back = findViewById<View>(R.id.back)
        Fx.pressable(back)
        back.setOnClickListener { finish() }

        // Keep the route visible above the sheet when the map zooms to it.
        val sheet = findViewById<View>(R.id.sheet)
        sheet.post {
            (map.layoutParams as android.widget.FrameLayout.LayoutParams).bottomMargin = sheet.height - dp(28)
            map.requestLayout()
        }

        val btnBook = findViewById<Button>(R.id.btn_book)
        val btnNav = findViewById<ImageView>(R.id.btn_nav)
        Fx.pressable(btnBook)
        Fx.pressable(btnNav)
        btnBook.setOnClickListener { onBookClicked() }
        btnNav.setOnClickListener { navigate() }
        Fx.pressable(findViewById(R.id.btn_rate))
        findViewById<Button>(R.id.btn_rate).setOnClickListener { rateDriver() }

        refreshRide()
        loadRoute()
    }

    private fun refreshRide() {
        val fresh = db.getRide(ride.id) ?: return
        ride = fresh
        findViewById<TextView>(R.id.price).text = Rules.rm(ride.rateCents)
        findViewById<TextView>(R.id.seats).text = getString(R.string.seats_of, ride.seatsLeft, ride.seatsTotal)
        Fx.seatBars(findViewById<LinearLayout>(R.id.seat_bar), ride.seatsTotal, ride.seatsLeft,
            R.drawable.bg_seat_on, R.drawable.bg_seat_off, wDp = 28, hDp = 8)
        val rating = Fx.stars(ride)
        val count = getString(R.string.rides_given, db.ridesBy(ride.driverId))
        findViewById<TextView>(R.id.driver_rating).text = listOf(rating, count).filter { it.isNotEmpty() }.joinToString(" · ")

        val btnBook = findViewById<Button>(R.id.btn_book)
        val booked = db.activeBookingId(ride.id, uid) != 0L
        if (booked) btnBook.setText(R.string.cancel_booking)
        else btnBook.text = Fx.highlight(getString(R.string.book_seat_price, Rules.rm(ride.rateCents)),
            Rules.rm(ride.rateCents), getColor(R.color.lime))
        btnBook.visibility = if (ride.driverId == uid) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btn_rate).visibility = if (booked) View.VISIBLE else View.GONE
    }

    /** Rating pop-up with five stars. Rating the same ride again updates the old rating. */
    private fun rateDriver() {
        Popup.rate(this, ride.driverName, db.myRating(ride.id, uid)) { stars ->
            db.rate(ride.id, uid, ride.driverId, stars)
            Popup.banner(this, R.string.rated_ok)
            refreshRide()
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
            db.cancel(ride.id, uid)
            refreshRide()
            Popup.banner(this, R.string.cancelled_ok)
            return
        }
        when (db.book(ride.id, uid)) {
            0 -> {
                refreshRide()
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
            else -> finish()
        }
    }

    private fun loadRoute() {
        val skeleton = findViewById<View>(R.id.skeleton)
        shimmer = Fx.shimmer(skeleton)
        val a = Places.find(ride.origin)
        val b = Places.find(ride.dest)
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
            findViewById<TextView>(R.id.source).setText(if (res.live) R.string.route_live else R.string.route_offline)
            drawRoute(a, b, res)
        }
    }

    private fun drawRoute(a: Place, b: Place, res: RouteResult) {
        val pts = res.points.map { GeoPoint(it[0], it[1]) }
        val line = Polyline()
        line.setPoints(pts)
        line.outlinePaint.color = getColor(R.color.emerald)
        line.outlinePaint.strokeWidth = 12f
        map.overlays.add(line)
        for (p in listOf(a, b)) {
            val m = Marker(map)
            m.position = GeoPoint(p.lat, p.lon)
            m.title = p.name
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            map.overlays.add(m)
        }
        map.post {
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts), true, 80)
            map.invalidate()
        }
    }

    /** Hands over to Google Maps, which shows live traffic for the same trip. */
    private fun navigate() {
        val a = Places.find(ride.origin)
        val b = Places.find(ride.dest)
        val uri = Uri.parse(
            String.format(
                Locale.US,
                "https://www.google.com/maps/dir/?api=1&origin=%f,%f&destination=%f,%f&travelmode=driving",
                a.lat, a.lon, b.lat, b.lon
            )
        )
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }

    override fun onResume() {
        super.onResume()
        if (::map.isInitialized) map.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (::map.isInitialized) map.onPause()
    }

    override fun onDestroy() {
        shimmer?.cancel()
        super.onDestroy()
    }
}
