package my.edu.utar.uniride.ui

import android.app.Activity
import android.content.Context
import my.edu.utar.uniride.util.Lang

/** Every screen extends this so it opens in the chosen language and appearance. */
open class BaseActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }
}
