package my.edu.utar.uniride

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/** Create an account with a UTAR email. */
class RegisterActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)
        val db = Db(this)

        val name = findViewById<EditText>(R.id.name)
        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val confirm = findViewById<EditText>(R.id.confirm)
        val error = findViewById<TextView>(R.id.error)
        val btn = findViewById<Button>(R.id.btn_register)
        Fx.pressable(btn)

        fun fail(msg: Int) {
            error.setText(msg)
            error.visibility = TextView.VISIBLE
            Fx.shake(btn)
        }

        btn.setOnClickListener {
            when {
                name.text.toString().isBlank() -> fail(R.string.err_name_empty)
                !Rules.isCampusEmail(email.text.toString()) -> fail(R.string.err_email_domain)
                password.text.length < 6 -> fail(R.string.err_password_short)
                password.text.toString() != confirm.text.toString() -> fail(R.string.err_password_match)
                else -> {
                    val id = db.register(name.text.toString(), email.text.toString(), password.text.toString())
                    if (id < 0) {
                        fail(R.string.err_email_exists)
                    } else {
                        Session.set(this, id)
                        startActivity(Intent(this, MainActivity::class.java))
                        finishAffinity()
                    }
                }
            }
        }
        findViewById<TextView>(R.id.link_login).setOnClickListener { finish() }
        findViewById<android.view.View>(R.id.back).apply {
            Fx.pressable(this)
            setOnClickListener { finish() }
        }
    }
}
