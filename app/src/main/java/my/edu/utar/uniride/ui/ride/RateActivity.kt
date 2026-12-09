package my.edu.utar.uniride.ui.ride

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx

/** Trip completed: the passenger rates the driver with five stars, quick tags and an optional comment. */
class RateActivity : BaseActivity() {

    private lateinit var ride: Ride
    private var uid = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uid = Session.userId(this)
        val db = Db(this)
        val r = db.getRide(intent.getLongExtra(EXTRA_RIDE, -1))
        if (r == null || uid < 0) {
            finish()
            return
        }
        ride = r
        setContentView(R.layout.activity_rate)

        val time = android.text.format.DateFormat.getTimeFormat(this)
            .format(java.util.Date(if (ride.endedMs > 0) ride.endedMs else System.currentTimeMillis()))
        findViewById<TextView>(R.id.rate_done_at).text = getString(R.string.rate_done_at, time)
        findViewById<TextView>(R.id.rate_route).text = ride.origin + " → " + ride.dest
        findViewById<TextView>(R.id.rate_driver).text = ride.driverName
        findViewById<TextView>(R.id.rate_price).text = Rules.rm(ride.rateCents)
        findViewById<TextView>(R.id.rate_question).text = getString(R.string.rate_message, ride.driverName)

        // The tick pops in.
        findViewById<View>(R.id.rate_tick).apply {
            scaleX = 0.4f
            scaleY = 0.4f
            animate().scaleX(1f).scaleY(1f).setDuration(380)
                .setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
        }

        val submit = findViewById<Button>(R.id.btn_rate_submit)
        fun enable(on: Boolean) {
            submit.isEnabled = on
            submit.alpha = if (on) 1f else 0.4f
        }
        val form = Popup.bindRate(this, findViewById<View>(R.id.rate_more).parent as View, db.myReview(ride.id, uid)) { enable(true) }
        enable(form.stars() > 0)
        Fx.pressable(submit)
        submit.setOnClickListener {
            enable(false)
            Store.rate(this, ride.id, uid, ride.driverId, form.stars(), form.tags(), form.comment()) { ok ->
                if (isFinishing || isDestroyed) return@rate
                if (ok) {
                    justRated = true   // the ride page says thanks once it is back on screen
                    finish()
                } else {
                    enable(true)
                    Popup.banner(this, R.string.err_cloud)
                }
            }
        }
        val skip = findViewById<View>(R.id.rate_skip)
        Fx.pressable(skip)
        skip.setOnClickListener { finish() }
    }

    companion object {
        const val EXTRA_RIDE = "ride_id"

        /** Set when a rating was just sent; the ride page shows "Thanks for rating" and clears it. */
        var justRated = false

        fun open(ctx: Context, rideId: Long) {
            ctx.startActivity(Intent(ctx, RateActivity::class.java).putExtra(EXTRA_RIDE, rideId))
        }
    }
}
