package my.edu.utar.uniride.util

import android.app.Activity
import android.content.Context
import android.content.res.Configuration

/** Appearance setting: follow the phone, always light, or always dark. Saved in SharedPreferences. */
object Theme {
    private const val FILE = "settings"
    private const val KEY = "theme"
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2

    fun mode(ctx: Context): Int = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY, SYSTEM)

    /** Sets the night bits of [cfg] for the chosen mode; "follow the phone" leaves them as they are. */
    fun apply(ctx: Context, cfg: Configuration) {
        val night = when (mode(ctx)) {
            LIGHT -> Configuration.UI_MODE_NIGHT_NO
            DARK -> Configuration.UI_MODE_NIGHT_YES
            else -> return
        }
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
    }

    fun isNight(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Saves the mode and reloads the screen in it. */
    fun set(activity: Activity, m: Int) {
        if (m == mode(activity)) return
        activity.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(KEY, m).apply()
        activity.recreate()
    }
}
