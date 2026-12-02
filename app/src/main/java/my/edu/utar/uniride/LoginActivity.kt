package my.edu.utar.uniride

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

class LoginActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = Db(this)
        if (Session.isGuest(this)) Session.clear(this)
        db.seedIfEmpty()
        if (db.getUser(Session.userId(this)) != null) {
            openMain()
            return
        }
        setContentView(R.layout.activity_login)

        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val error = findViewById<TextView>(R.id.error)
        val btn = findViewById<Button>(R.id.btn_login)
        Fx.pressable(btn)

        btn.setOnClickListener {
            val user = db.login(email.text.toString(), password.text.toString())
            if (user == null) {
                error.setText(R.string.err_login)
                error.visibility = TextView.VISIBLE
                Fx.shake(btn)
            } else {
                Session.set(this, user.id)
                openMain()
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
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
