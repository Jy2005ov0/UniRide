package my.edu.utar.uniride

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent

/** Remembers the logged-in user between launches (SharedPreferences). */
object Session {
    private const val FILE = "session"
    private const val KEY = "user_id"

    /** Id used for guest mode. Guests can browse but not book, post or rate. */
    const val GUEST = -2L

    fun isGuest(ctx: Context): Boolean = userId(ctx) == GUEST

    /** Returns true for a real account. For a guest it shows a sign-up prompt and returns false. */
    fun requireAccount(activity: Activity): Boolean {
        if (!isGuest(activity)) return true
        AlertDialog.Builder(activity)
            .setTitle(R.string.guest_title)
            .setMessage(R.string.guest_need)
            .setPositiveButton(R.string.login) { _, _ ->
                clear(activity)
                activity.startActivity(Intent(activity, LoginActivity::class.java))
                activity.finishAffinity()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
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
