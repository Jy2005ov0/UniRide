package my.edu.utar.uniride.data.local

import android.app.Activity
import android.content.Context
import android.content.Intent
import my.edu.utar.uniride.R
import my.edu.utar.uniride.ui.auth.LoginActivity
import my.edu.utar.uniride.ui.widget.Popup

/** Remembers the logged-in user between launches (SharedPreferences). */
object Session {
    private const val FILE = "session"
    private const val KEY = "user_id"

    /** Id used for guest mode. Guests can browse but not book, post or rate. */
    const val GUEST = -2L

    fun isGuest(ctx: Context): Boolean = userId(ctx) == GUEST

    /** Returns true for a real account. For a guest it shows a log-in pop-up and returns false. */
    fun requireAccount(activity: Activity): Boolean {
        if (!isGuest(activity)) return true
        Popup.show(
            activity,
            icon = R.drawable.ic_lock,
            title = activity.getString(R.string.guest_title),
            message = activity.getString(R.string.guest_need),
            primary = R.string.login,
            onPrimary = {
                clear(activity)
                activity.startActivity(Intent(activity, LoginActivity::class.java))
                activity.finishAffinity()
            },
            secondary = R.string.not_now
        )
        return false
    }

    fun userId(ctx: Context): Long =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong(KEY, -1L)

    fun set(ctx: Context, id: Long) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong(KEY, id).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
