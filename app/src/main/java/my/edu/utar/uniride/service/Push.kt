package my.edu.utar.uniride.service

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Cloud

/**
 * Push messages through Firebase Cloud Messaging. When a ride changes, the Supabase function
 * notify-change sends a short "something changed" message to the people on that ride; the phone then
 * fetches the latest data and shows the alert ([CancelAlerts]). Nothing about the ride travels in the push.
 * Without Firebase (no google-services.json, or a phone without Google Play) the 15-minute check still works.
 */
object Push {
    private const val PREFS = "push"
    private const val KEY = "token"

    /** Asks Firebase for this phone's push address and saves it online for the logged-in user. */
    fun register(ctx: Context) {
        if (!Cloud.enabled) return
        val app = ctx.applicationContext
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token -> save(app, token) }
        } catch (e: Exception) {
            Log.i("UniRide", "Push messages are not available on this phone", e)
        }
    }

    /** Saves [token] online (off the main thread). */
    fun save(ctx: Context, token: String) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, token).apply()
        if (Session.userId(app) < 0 || Session.isGuest(app)) return
        Thread { runCatching { Cloud.savePushToken(app, token) }.onFailure { Log.w("UniRide", "Saving the push token failed", it) } }.start()
    }

    /** This phone's last known push address, or null. */
    fun token(ctx: Context): String? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
}

/** Receives the push messages. Each one only says "check for changes". */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = Push.save(this, token)

    override fun onMessageReceived(message: RemoteMessage) {
        // Already on a background thread, with time to fetch the latest data.
        runCatching { CancelAlerts.checkNow(applicationContext) }
    }
}
