package my.edu.utar.uniride

import android.app.Activity
import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView

/** Hosts the four tabs as Fragments. */
class MainActivity : Activity() {

    private lateinit var userName: String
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
        userName = user.name
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.hello).text = getString(R.string.hello, user.name)
        if (guest) findViewById<TextView>(R.id.btn_logout).setText(R.string.login)
        if (!guest) findViewById<TextView>(R.id.hello).setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle(R.string.profile_title)
                .setMessage(user.name + "\n" + user.email + "\n" + getString(R.string.verified))
                .setPositiveButton(R.string.close, null)
                .show()
        }
        findViewById<TextView>(R.id.btn_logout).setOnClickListener {
            Session.clear(this)
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }
        for (i in tabIds.indices) {
            val tab = findViewById<View>(tabIds[i])
            Fx.pressable(tab)
            tab.setOnClickListener { select(i) }
        }
        select(savedInstanceState?.getInt("tab") ?: 0)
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
        for (k in tabIds.indices) {
            val on = k == i
            val color = if (on) getColor(R.color.teal_primary) else getColor(R.color.text_secondary)
            findViewById<ImageView>(iconIds[k]).setColorFilter(color)
            findViewById<TextView>(textIds[k]).setTextColor(color)
        }
    }
}
