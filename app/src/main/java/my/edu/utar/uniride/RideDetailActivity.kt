package my.edu.utar.uniride

import android.animation.Animator
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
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
class RideDetailActivity : Activity() {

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

        findViewById<TextView>(R.id.route).text = ride.origin + " → " + ride.dest
        findViewById<TextView>(R.id.time).text = Rules.whenText(ride.departMs)
        findViewById<TextView>(R.id.driver).text = Fx.driverText(this, ride)

        val btnBook = findViewById<Button>(R.id.btn_book)
        val btnNav = findViewById<Button>(R.id.btn_nav)
        Fx.pressable(btnBook)
        Fx.pressable(btnNav)
        btnBook.setOnClickListener { onBookClicked() }
        btnNav.setOnClickListener { navigate() }
        Fx.pressable(findViewById(R.id.btn_rate))
        findViewById<Button>(R.id.btn_rate).setOnClickListener { rateDriver() }
        findViewById<View>(R.id.success).setOnClickListener { finish() }

        refreshRide()
        loadRoute()
    }

    private fun refreshRide() {
        val fresh = db.getRide(ride.id) ?: return
        ride = fresh
        findViewById<TextView>(R.id.price).text = Rules.rm(ride.rateCents) + " / seat"
        findViewById<TextView>(R.id.seats).text = getString(R.string.seats_left, ride.seatsLeft)
        val taken = ride.seatsTotal - ride.seatsLeft
        Fx.progress(findViewById<ProgressBar>(R.id.seat_bar), taken * 100 / ride.seatsTotal)

        val btnBook = findViewById<Button>(R.id.btn_book)
        val booked = db.activeBookingId(ride.id, uid) != 0L
        btnBook.setText(if (booked) R.string.cancel_booking else R.string.book_seat)
        btnBook.visibility = if (ride.driverId == uid) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.driver).text = Fx.driverText(this, ride)
        findViewById<View>(R.id.btn_rate).visibility = if (booked) View.VISIBLE else View.GONE
    }

    /** Rating dialog. Rating the same ride again updates the old rating. */
    private fun rateDriver() {
        val items = arrayOf("5 \u2605", "4 \u2605", "3 \u2605", "2 \u2605", "1 \u2605")
        android.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.rate_title, ride.driverName))
            .setItems(items) { _, which ->
                db.rate(ride.id, uid, ride.driverId, 5 - which)
                android.widget.Toast.makeText(this, R.string.rated_ok, android.widget.Toast.LENGTH_SHORT).show()
                refreshRide()
            }
            .show()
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
            findViewById<TextView>(R.id.success_text).setText(R.string.cancelled_ok)
            refreshRide()
            return
        }
        when (db.book(ride.id, uid)) {
            0 -> {
                refreshRide()
                findViewById<TextView>(R.id.success_text).setText(R.string.booked_ok)
                val overlay = findViewById<View>(R.id.success)
                overlay.visibility = View.VISIBLE
                Fx.crossfade(overlay)
                findViewById<CheckView>(R.id.check).play()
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
            info.text = String.format(Locale.US, "%.1f km  •  about %d min", res.km, res.minutes)
            findViewById<TextView>(R.id.source).setText(if (res.live) R.string.route_live else R.string.route_offline)
            drawRoute(a, b, res)
        }
    }

    private fun drawRoute(a: Place, b: Place, res: RouteResult) {
        val pts = res.points.map { GeoPoint(it[0], it[1]) }
        val line = Polyline()
        line.setPoints(pts)
        line.outlinePaint.color = getColor(R.color.teal_primary)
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
