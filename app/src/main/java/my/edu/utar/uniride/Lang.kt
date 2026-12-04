package my.edu.utar.uniride

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** In-app language setting: English, Chinese, Malay and Tamil. Saved in SharedPreferences. */
object Lang {
    private const val FILE = "settings"
    private const val KEY = "lang"

    /** Language codes with their names written in that language. */
    val options = listOf(
        "en" to "English",
        "zh" to "中文 (简体)",
        "ms" to "Bahasa Melayu",
        "ta" to "தமிழ்"
    )

    /** The chosen code, or the phone's language when it is one of ours, else English. */
    fun current(ctx: Context): String {
        val saved = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
        if (saved != null) return saved
        val phone = Locale.getDefault().language
        return if (options.any { it.first == phone }) phone else "en"
    }

    fun name(ctx: Context): String = options.first { it.first == current(ctx) }.second

    private fun locale(code: String): Locale = when (code) {
        "zh" -> Locale.SIMPLIFIED_CHINESE
        "ms" -> Locale("ms", "MY")
        "ta" -> Locale("ta", "MY")
        else -> Locale("en", "MY")
    }

    /** Wraps an activity's base context so its resources use the chosen language. */
    fun wrap(base: Context): Context {
        val loc = locale(current(base))
        Locale.setDefault(loc)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        cfg.setLayoutDirection(loc)
        Theme.apply(base, cfg)
        return base.createConfigurationContext(cfg)
    }

    /** Saves the language and reloads the screen in it. */
    fun set(activity: Activity, code: String) {
        if (code == current(activity)) return
        activity.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, code).apply()
        activity.recreate()
    }
}

/** Every screen extends this so it opens in the chosen language and appearance. */
open class BaseActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }
}
