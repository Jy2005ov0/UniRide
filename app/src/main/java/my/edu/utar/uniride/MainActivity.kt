package my.edu.utar.uniride

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/** Hosts the four tabs as Fragments, with the greeting header and the floating tab bar. */
class MainActivity : BaseActivity() {

    private var current = -1

    private val tabIds = intArrayOf(R.id.tab_search, R.id.tab_post, R.id.tab_trips, R.id.tab_impact)
    private val iconIds = intArrayOf(R.id.ic_search, R.id.ic_post, R.id.ic_trips, R.id.ic_impact)
    private val textIds = intArrayOf(R.id.tx_search, R.id.tx_post, R.id.tx_trips, R.id.tx_impact)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val guest = Session.isGuest(this)
        val user = if (guest) User(Session.GUEST, getString(R.string.guest_name), "")
                   else Db(this).getUser(Session.userId(this))
        if (user == null) {
            Session.clear(this)
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_main)

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        findViewById<TextView>(R.id.greet).setText(
            when {
                hour < 12 -> R.string.greet_morning
                hour < 18 -> R.string.greet_afternoon
                else -> R.string.greet_evening
            }
        )
        findViewById<TextView>(R.id.hello).text = user.name.split(" ").take(2).joinToString(" ") + " 👋"

        val avatar = findViewById<TextView>(R.id.avatar)
        if (guest) avatar.setText(R.string.initial_guest) else {
            Fx.avatar(avatar, user.name)
            avatar.backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.lime))
        }
        Fx.pressable(avatar)
        avatar.setOnClickListener {
            Popup.profile(this, user, guest,
                onLanguage = { Popup.language(this) { code -> Lang.set(this, code) } },
                onSafety = { startActivity(Intent(this, SafetyActivity::class.java)) },
                onLogout = {
                    Session.clear(this)
                    startActivity(Intent(this, LoginActivity::class.java))
                    finish()
                })
        }

        for (i in tabIds.indices) {
            val tab = findViewById<View>(tabIds[i])
            Fx.pressable(tab)
            tab.setOnClickListener { select(i) }
        }
        select(savedInstanceState?.getInt("tab") ?: intent.getIntExtra("tab", 0))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }

    fun select(i: Int) {
        if (i == current) return
        current = i
        val f: Fragment = when (i) {
            0 -> SearchFragment()
            1 -> PostFragment()
            2 -> TripsFragment()
            else -> ImpactFragment()
        }
        fragmentManager.beginTransaction().replace(R.id.container, f).commit()

        // The greeting header belongs to Find; the Impact tab is dark from top to bottom.
        val dark = i == 3
        findViewById<View>(R.id.header).visibility = if (i == 0) View.VISIBLE else View.GONE
        findViewById<View>(R.id.root).setBackgroundColor(getColor(if (dark) R.color.ink else R.color.bg))
        window.statusBarColor = getColor(if (dark) R.color.ink else R.color.bg)
        window.navigationBarColor = getColor(if (dark) R.color.ink else R.color.bg)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        findViewById<View>(R.id.nav).setBackgroundResource(if (dark) R.drawable.bg_popup else R.drawable.bg_nav)

        for (k in tabIds.indices) {
            val on = k == i
            val tab = findViewById<LinearLayout>(tabIds[k])
            val text = findViewById<TextView>(textIds[k])
            // The chosen tab becomes a pill with the icon and name side by side.
            tab.orientation = if (on) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            (tab.layoutParams as LinearLayout.LayoutParams).apply {
                weight = if (on) 1.6f else 1f
                tab.layoutParams = this
            }
            tab.setBackgroundResource(
                when {
                    !on -> 0
                    dark -> R.drawable.bg_segment_on
                    else -> R.drawable.bg_nav_on
                }
            )
            (text.layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = if (on) dp(6) else 0
                topMargin = if (on) 0 else dp(2)
                text.layoutParams = this
            }
            text.textSize = if (on) 13f else 11f
            val colour = when {
                on && dark -> getColor(R.color.lime)
                on -> getColor(R.color.ink)
                dark -> getColor(R.color.text_secondary)
                else -> getColor(R.color.ink_muted)
            }
            findViewById<ImageView>(iconIds[k]).setColorFilter(colour)
            text.setTextColor(colour)
        }
    }
}
