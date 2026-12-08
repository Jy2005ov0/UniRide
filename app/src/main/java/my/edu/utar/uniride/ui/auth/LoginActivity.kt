package my.edu.utar.uniride.ui.auth

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Cloud
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.ui.main.MainActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.Lang

/** Welcome screen: log in, continue as a guest, or go to registration. Also lets you pick the language. */
class LoginActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tapping the app icon while UniRide is already open (e.g. after the dialler or share sheet)
        // should bring back the screen you were on, not start again from the welcome screen.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
        val db = Db(this)
        if (Session.isGuest(this)) Session.clear(this)
        // Without Supabase the phone gets its own demo drivers; online, they come from the database.
        if (!Cloud.enabled) db.seedIfEmpty()
        if (db.getUser(Session.userId(this)) != null && Store.loggedIn(this, Session.userId(this))) {
            openMain()
            return
        }
        setContentView(R.layout.activity_login)

        // "campus." in lime on the headline
        findViewById<TextView>(R.id.headline).text =
            Fx.highlight(getString(R.string.headline), getString(R.string.headline_highlight), getColor(R.color.lime))
        findViewById<TextView>(R.id.link_register).text =
            Fx.highlight(getString(R.string.no_account), getString(R.string.no_account_action), getColor(R.color.emerald_dark))

        val lang = findViewById<TextView>(R.id.btn_language)
        lang.text = Lang.name(this)
        Fx.pressable(lang)
        lang.setOnClickListener { Popup.language(this) { code -> Lang.set(this, code) } }

        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val error = findViewById<TextView>(R.id.error)
        val btn = findViewById<Button>(R.id.btn_login)
        Fx.pressable(btn)

        btn.setOnClickListener {
            btn.isEnabled = false
            error.visibility = TextView.GONE
            Store.login(this, email.text.toString(), password.text.toString()) { result ->
                if (isFinishing || isDestroyed) return@login
                btn.isEnabled = true
                if (result.error != 0) {
                    error.setText(result.error)
                    error.visibility = TextView.VISIBLE
                    Fx.shake(btn)
                } else {
                    Session.set(this, result.userId)
                    openMain()
                }
            }
        }
        val guest = findViewById<Button>(R.id.btn_guest)
        Fx.pressable(guest)
        guest.setOnClickListener {
            Session.set(this, Session.GUEST)
            openMain()
        }
        findViewById<TextView>(R.id.link_register).setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
    }

    private fun openMain() {
        val main = Intent(this, MainActivity::class.java)
        // Debug builds pass test extras (tab, tree_kg) on, so CI can open a tab directly.
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) intent.extras?.let { main.putExtras(it) }
        startActivity(main)
        finish()
    }
}
