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

    @Volatile private var rideId = -1L
    private var ride: Ride? = null
    private var lastSent = 0L
    private var lastGps = 0L
    private var located = true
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
            // Started with startForegroundService, so Android needs startForeground before it stops,
            // or the app is closed with an error.
            val now = ride
            if (now == null) {
                goForeground(notification(null, located = true))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                goForeground(notification(now, located))  // keep sharing the ride it already shares
            }
            return START_NOT_STICKY
        }
        if (rideId > 0 && rideId != id) { val old = rideId; bgHandler.post { Live.stopNow(this, old) } }
        rideId = id
        ride = r
        sharing = id
        startedAt = System.currentTimeMillis()
        lastOk = 0L
        sendFailed = false
        lastGps = 0L
        lastSent = 0L
        goForeground(notification(r, located = true))
        startUpdates()
        main.removeCallbacks(checkEnd)
        main.postDelayed(checkEnd, 60_000L)
        return START_NOT_STICKY
    }

    private fun goForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(NOTIFY_ID, n)
    }

    /**
     * Asks for the driver's spot from GPS (needs precise location) and the mobile network. With location off in
     * the phone's settings, the notification says so, and sharing starts by itself once it is turned on.
     */
    @Suppress("MissingPermission")  // checked in canUseLocation before the service starts
    private fun startUpdates() {
        val lm = getSystemService(LocationManager::class.java) ?: return
        lm.removeUpdates(this)
        val precise = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        // GPS needs precise location: with only "approximate" allowed, asking for it would close the app.
        // Android 12+ also has the "fused" provider, which mixes GPS, Wi-Fi and the mobile network and finds the
        // phone indoors much faster than GPS alone.
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(FUSED)
            if (precise) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        var best: Location? = null
        var any = false
        for (p in providers) {
            // Ask even when it is off now, so the updates start when the driver turns it on.
            try {
                lm.requestLocationUpdates(p, 4_000L, 0f, this, Looper.getMainLooper())
            } catch (e: Exception) {
                continue  // this phone has no such provider
            }
            if (!lm.isProviderEnabled(p)) continue
            any = true
            // A fresh fix now, instead of waiting for the first update (GPS indoors can take minutes).
            if (Build.VERSION.SDK_INT >= 30) runCatching {
                lm.getCurrentLocation(p, null, mainExecutor) { loc -> if (loc != null) onLocationChanged(loc) }
            }
        }
        // The last spot any app on the phone saw (Google Maps, the passive provider), so riders see the driver
        // straight away. A spot from up to 10 minutes ago is close enough until a fresh one comes in.
        for (p in providers + LocationManager.PASSIVE_PROVIDER) {
            val last = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
            if (last != null && (best == null || last.time > best.time)) best = last
        }
        located = any
        ride?.let { getSystemService(NotificationManager::class.java)?.notify(NOTIFY_ID, notification(it, any)) }
        best?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000L }?.let { send(it) }
    }

    /** Saves a spot for the riders, at most every few seconds. */
    private fun send(location: Location) {
        val now = System.currentTimeMillis()
        if (now - lastSent < MIN_GAP_MS) return
        lastSent = now
        val id = rideId
        val lat = location.latitude
        val lon = location.longitude
        // On the same thread as stopping, so a spot can never be saved after the driver stopped sharing.
        bgHandler.post {
            if (rideId != id) return@post
            val ok = Live.shareNow(this, id, lat, lon)
            if (ok) lastOk = System.currentTimeMillis()
            sendFailed = !ok
        }
    }

    override fun onLocationChanged(location: Location) {
        val r = ride ?: return
        if (Live.shareOver(r)) { stopSharing(); return }
        val now = System.currentTimeMillis()
        // A GPS spot is within metres, a mobile-network one can be hundreds of metres off: while GPS is
        // working, do not let a network spot make the car jump about on the riders' map.
        if (location.provider == LocationManager.GPS_PROVIDER || location.provider == FUSED) lastGps = now
        else if (now - lastGps < 15_000L) return
        send(location)
    }

    @Deprecated("Needed below Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) { if (ride != null && !located) startUpdates() }
    override fun onProviderDisabled(provider: String) {
        if (ride == null) return
        val lm = getSystemService(LocationManager::class.java) ?: return
        val on = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).any { lm.isProviderEnabled(it) }
        if (!on) startUpdates()
    }

    private val checkEnd = object : Runnable {
        override fun run() {
            val r = ride ?: return
            if (Live.shareOver(r)) stopSharing() else main.postDelayed(this, 60_000L)
        }
    }

    private fun stopSharing() {
        val id = rideId
        // After any spot still waiting to be sent, take the driver's spot off.
        if (id > 0) bgHandler.post { Live.stopNow(this, id) }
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
        val id = rideId
        if (id > 0) bgHandler.post { Live.stopNow(this, id) }
        if (sharing == rideId) sharing = -1L
        worker.quitSafely()  // sends what is still waiting first
        super.onDestroy()
    }

    /** The notification while sharing; [located] false says that location is off on the phone. */
    private fun notification(r: Ride?, located: Boolean): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL) == null) nm?.createNotificationChannel(NotificationChannel(
            CHANNEL, getString(R.string.channel_live), NotificationManager.IMPORTANCE_LOW
        ).apply { description = getString(R.string.channel_live_desc) })
        if (r == null) return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(R.string.live_stopped)).build()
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
            .setContentText(if (located) getString(R.string.live_notify_text, r.origin, r.dest) else getString(R.string.live_notify_off))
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
        /** LocationManager.FUSED_PROVIDER, which Android 12 added. */
        private const val FUSED = "fused"

        /** The ride whose location this phone is sharing now, or -1. */
        @Volatile var sharing = -1L
            private set

        /** When sharing started, when a spot was last saved, and whether the last try failed (for the ride page). */
        @Volatile var startedAt = 0L
            private set
        @Volatile var lastOk = 0L
            private set
        @Volatile var sendFailed = false
            private set

        /** Whether the phone's Location switch (quick settings) is on; the permission alone is not enough. */
        fun locationOn(ctx: Context): Boolean {
            val lm = ctx.getSystemService(LocationManager::class.java) ?: return false
            return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
            else listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).any { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        }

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
