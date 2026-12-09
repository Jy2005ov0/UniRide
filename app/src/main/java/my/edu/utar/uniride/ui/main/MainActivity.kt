package my.edu.utar.uniride.ui.main

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Cloud
import my.edu.utar.uniride.data.remote.Geo
import my.edu.utar.uniride.logic.Feed
import my.edu.utar.uniride.model.User
import my.edu.utar.uniride.service.CancelAlerts
import my.edu.utar.uniride.service.Push
import my.edu.utar.uniride.service.Reminders
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.ui.auth.LoginActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.Lang
import my.edu.utar.uniride.util.Theme
import my.edu.utar.uniride.util.dp
import java.util.Calendar

/** A tab that can redraw itself after new data arrives from Supabase. */
interface Refreshable {
    fun refresh()
}

/** Hosts the five tabs as Fragments, with the greeting header and the floating tab bar. */
class MainActivity : BaseActivity() {

    private var current = -1

    private val tabIds = intArrayOf(R.id.tab_search, R.id.tab_post, R.id.tab_trips, R.id.tab_impact, R.id.tab_me)
    private val iconIds = intArrayOf(R.id.ic_search, R.id.ic_post, R.id.ic_trips, R.id.ic_impact, R.id.ic_me)
    private val textIds = intArrayOf(R.id.tx_search, R.id.tx_post, R.id.tx_trips, R.id.tx_impact, R.id.tx_me)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Geo.init(this)   // known places, and the ones students added, for search and suggestions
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
        // The whole name; a long one shrinks to fit on one line (see activity_main.xml).
        findViewById<TextView>(R.id.hello).text = user.name.trim() + " 👋"

        val avatar = findViewById<TextView>(R.id.avatar)
        if (guest) avatar.setText(R.string.initial_guest) else {
            Fx.avatar(avatar, user.name)
            avatar.backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.lime))
        }
        Fx.pressable(avatar)
        avatar.setOnClickListener { select(TAB_ME) }

        val bell = findViewById<View>(R.id.bell)
        Fx.pressable(bell)
        bell.setOnClickListener {
            if (Session.requireAccount(this)) Feed.show(this) { updateBell() }
        }
        if (!guest) {
            Reminders.rescheduleAll(this)
            CancelAlerts.start(this)
            Push.register(this)
            // Without this, Android 13+ shows UniRide's notifications (cancelled seats, reminders) only
            // inside the app, never on the lock screen or at the top of the screen.
            Reminders.askAtStart(this)
        }

        for (i in tabIds.indices) {
            val tab = findViewById<View>(tabIds[i])
            Fx.pressable(tab)
            tab.setOnClickListener { select(i) }
        }
        select(savedInstanceState?.getInt("tab") ?: intent.getIntExtra("tab", 0))
    }

    override fun onResume() {
        super.onResume()
        updateBell()
        // With Supabase, fetch what other phones changed (new rides, seats taken, ratings), then redraw.
        if (Cloud.enabled && System.currentTimeMillis() - lastSync > 10_000) {
            lastSync = System.currentTimeMillis()
            Store.sync(this) { ok ->
                if (!ok || isFinishing || isDestroyed) return@sync
                updateBell()
                (fragmentManager.findFragmentById(R.id.container) as? Refreshable)?.refresh()
                if (!Session.isGuest(this)) {
                    Reminders.rescheduleAll(this)
                    alertChanges()
                }
            }
        } else if (!Session.isGuest(this)) alertChanges()
    }

    /** Alerts on the phone about rides that were cancelled or riders who left since the last look. */
    private fun alertChanges() {
        val app = applicationContext
        val uid = Session.userId(this)
        Thread { runCatching { CancelAlerts.alertNew(app, uid) } }.start()
    }

    private var lastSync = 0L

    // ---------- settings, used by the Me tab ----------

    fun chooseLanguage() = Popup.language(this) { code -> Lang.set(this, code) }

    fun chooseTheme() = Popup.pick(this, R.drawable.ic_moon, R.string.appearance, null,
        resources.getStringArray(R.array.theme_names).toList(), Theme.mode(this), "theme") { m -> Theme.set(this, m) }

    fun chooseReminders(done: () -> Unit) {
        val opts = Reminders.LEADS.map { Popup.leadText(this, it) }
        Popup.pick(this, R.drawable.ic_bell, R.string.reminders, R.string.reminders_sub, opts,
            Reminders.LEADS.indexOf(Reminders.leadMinutes(this)).coerceAtLeast(0), "remind") { i ->
            Reminders.setLead(this, Reminders.LEADS[i])
            if (Reminders.LEADS[i] > 0) Reminders.askOnce(this)
            Popup.banner(this, R.string.saved_ok)
            done()
        }
    }

    /** Logs out (or, for a guest, goes to the log-in screen). */
    fun logOut() {
        if (!Session.isGuest(this)) for (r in Reminders.upcoming(Db(this), Session.userId(this))) Reminders.cancel(this, r.id)
        CancelAlerts.stop(this)
        Store.logout(this)
        Session.clear(this)
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    /** The red number on the bell. */
    private fun updateBell() {
        val badge = findViewById<TextView>(R.id.bell_badge) ?: return
        val n = Feed.unread(this, Db(this), Session.userId(this))
        badge.text = if (n > 9) "9+" else n.toString()
        badge.visibility = if (n > 0) View.VISIBLE else View.GONE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }

    companion object {
        const val TAB_ME = 4
    }

    fun select(i: Int) {
        if (i == current) return
        current = i
        val f: Fragment = when (i) {
            0 -> SearchFragment()
            1 -> PostFragment()
            2 -> TripsFragment()
            3 -> ImpactFragment()
            else -> MeFragment()
        }
        fragmentManager.beginTransaction().replace(R.id.container, f).commit()

        // The greeting header belongs to Find; the Impact tab is dark from top to bottom.
        val dark = i == 3
        findViewById<View>(R.id.header).visibility = if (i == 0) View.VISIBLE else View.GONE
        findViewById<View>(R.id.root).setBackgroundColor(getColor(if (dark) R.color.ink_fixed else R.color.bg))
        window.statusBarColor = getColor(if (dark) R.color.ink_fixed else R.color.bg)
        window.navigationBarColor = getColor(if (dark) R.color.ink_fixed else R.color.bg)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            if (dark || Theme.isNight(this)) 0
            else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        findViewById<View>(R.id.nav).setBackgroundResource(if (dark) R.drawable.bg_popup else R.drawable.bg_nav)
        val page = getColor(if (dark) R.color.ink_fixed else R.color.bg)
        findViewById<View>(R.id.nav_scrim).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(page, page, page and 0x00FFFFFF)
            )
            outlineProvider = null  // no shadow from the fade
        }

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
                on -> getColor(R.color.ink_fixed)
                dark -> getColor(R.color.text_secondary)
                else -> getColor(R.color.ink_muted)
            }
            findViewById<ImageView>(iconIds[k]).setColorFilter(colour)
            text.setTextColor(colour)
        }
    }
}
