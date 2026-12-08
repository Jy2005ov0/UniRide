package my.edu.utar.uniride.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.remote.Live
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.ui.main.MainActivity
import my.edu.utar.uniride.ui.ride.RideDetailActivity

/**
 * Shares the driver's location with the riders on one ride. It runs as a foreground service with a
 * notification (so it keeps going with the screen off or in Google Maps), sends the spot every few seconds,
 * and stops by itself 4 hours after the ride leaves, or when the driver taps Stop.
 */
class LocationService : Service(), LocationListener {

    private var rideId = -1L
    private var ride: Ride? = null
    private var lastSent = 0L
    private val worker = HandlerThread("live-location").apply { start() }
    private val bgHandler = Handler(worker.looper)
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSharing()
            return START_NOT_STICKY
        }
        val id = intent?.getLongExtra(EXTRA_RIDE, -1L) ?: -1L
        val r = Db(this).getRide(id)
        if (r == null || !canUseLocation(this) || Live.shareOver(r)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (rideId > 0 && rideId != id) Live.stop(this, rideId)
        rideId = id
        ride = r
        sharing = id
        val n = notification(r)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(NOTIFY_ID, n)
        startUpdates()
        main.removeCallbacks(checkEnd)
        main.postDelayed(checkEnd, 60_000L)
        return START_NOT_STICKY
    }

    @Suppress("MissingPermission")  // checked in canUseLocation before the service starts
    private fun startUpdates() {
        val lm = getSystemService(LocationManager::class.java) ?: return
        lm.removeUpdates(this)
        var best: Location? = null
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (!lm.isProviderEnabled(p)) continue
            lm.requestLocationUpdates(p, 4_000L, 0f, this, Looper.getMainLooper())
            val last = lm.getLastKnownLocation(p)
            if (last != null && (best == null || last.time > best.time)) best = last
        }
        // Show where the driver is straight away, if the phone knows it from the last few minutes.
        best?.takeIf { System.currentTimeMillis() - it.time < Live.STALE_MS }?.let { onLocationChanged(it) }
    }

    override fun onLocationChanged(location: Location) {
        val r = ride ?: return
        if (Live.shareOver(r)) { stopSharing(); return }
        val now = System.currentTimeMillis()
        if (now - lastSent < MIN_GAP_MS) return
        lastSent = now
        val id = rideId
        val lat = location.latitude
        val lon = location.longitude
        bgHandler.post { Live.shareNow(this, id, lat, lon) }
    }

    @Deprecated("Needed below Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private val checkEnd = object : Runnable {
        override fun run() {
            val r = ride ?: return
            if (Live.shareOver(r)) stopSharing() else main.postDelayed(this, 60_000L)
        }
    }

    private fun stopSharing() {
        if (rideId > 0) Live.stop(this, rideId)
        rideId = -1L
        ride = null
        sharing = -1L
        getSystemService(LocationManager::class.java)?.removeUpdates(this)
        main.removeCallbacks(checkEnd)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java)?.removeUpdates(this)
        main.removeCallbacks(checkEnd)
        if (sharing == rideId) sharing = -1L
        worker.quitSafely()
        super.onDestroy()
    }

    private fun notification(r: Ride): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL) == null) nm?.createNotificationChannel(NotificationChannel(
            CHANNEL, getString(R.string.channel_live), NotificationManager.IMPORTANCE_LOW
        ).apply { description = getString(R.string.channel_live_desc) })
        val open = PendingIntent.getActivities(
            this, r.id.toInt(),
            arrayOf(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                Intent(this, RideDetailActivity::class.java).putExtra("ride_id", r.id)
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, LocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(getColor(R.color.emerald))
            .setContentTitle(getString(R.string.live_notify_title))
            .setContentText(getString(R.string.live_notify_text, r.origin, r.dest))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.live_stop), stop).build())
            .build()
    }

    companion object {
        const val EXTRA_RIDE = "ride_id"
        private const val ACTION_STOP = "my.edu.utar.uniride.STOP_SHARING"
        private const val CHANNEL = "live_location"
        private const val NOTIFY_ID = 4242
        private const val MIN_GAP_MS = 5_000L

        /** The ride whose location this phone is sharing now, or -1. */
        @Volatile var sharing = -1L
            private set

        fun canUseLocation(ctx: Context): Boolean =
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(ctx: Context, rideId: Long) {
            ctx.startForegroundService(Intent(ctx, LocationService::class.java).putExtra(EXTRA_RIDE, rideId))
        }

        fun stop(ctx: Context) {
            if (sharing < 0) return
            ctx.startService(Intent(ctx, LocationService::class.java).setAction(ACTION_STOP))
        }
    }
}
