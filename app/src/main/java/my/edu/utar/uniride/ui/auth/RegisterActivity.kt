package my.edu.utar.uniride.ui.auth

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.ui.main.MainActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx

/** Create an account with a UTAR email. */
class RegisterActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        val name = findViewById<EditText>(R.id.name)
        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val confirm = findViewById<EditText>(R.id.confirm)
        val error = findViewById<TextView>(R.id.error)
        val btn = findViewById<Button>(R.id.btn_register)
        Fx.pressable(btn)

        // Says straight away when the part after @ cannot become a UTAR address, not only after Create account.
        val warn = findViewById<TextView>(R.id.email_warn)
        email.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                warn.visibility = if (Rules.wrongEmailDomain(s?.toString().orEmpty())) TextView.VISIBLE else TextView.GONE
            }
        })

        fun fail(msg: Int) {
            error.setText(msg)
            error.visibility = TextView.VISIBLE
            Fx.shake(btn)
        }

        btn.setOnClickListener {
            when {
                name.text.toString().isBlank() -> fail(R.string.err_name_empty)
                !Rules.isCampusEmail(email.text.toString()) -> fail(R.string.err_email_domain)
                Rules.passwordProblem(password.text.toString()) != 0 -> fail(Rules.passwordProblem(password.text.toString()))
                password.text.toString() != confirm.text.toString() -> fail(R.string.err_password_match)
                else -> {
                    btn.isEnabled = false
                    error.visibility = TextView.GONE
                    Store.register(this, name.text.toString(), email.text.toString(), password.text.toString()) { result ->
                        if (isFinishing || isDestroyed) return@register
                        btn.isEnabled = true
                        when (result.error) {
                            0 -> {
                                Session.set(this, result.userId)
                                startActivity(Intent(this, MainActivity::class.java))
                                finishAffinity()
                            }
                            // Supabase sent a confirmation link: open it, then log in.
                            R.string.check_email -> Popup.show(this, icon = R.drawable.ic_mail,
                                title = getString(R.string.check_email_title), message = getString(R.string.check_email),
                                primary = R.string.login, onPrimary = { finish() })
                            else -> fail(result.error)
                        }
                    }
                }
            }
        }
        // Live strength meter: three bars and a word, shown once the user starts typing.
        val meter = findViewById<android.view.View>(R.id.pw_meter)
        val bars = listOf(R.id.pw_bar1, R.id.pw_bar2, R.id.pw_bar3).map { findViewById<android.view.View>(it) }
        val word = findViewById<TextView>(R.id.pw_strength)
        password.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val p = s?.toString().orEmpty()
                meter.visibility = if (p.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                val level = Rules.passwordStrength(p)
                val colour = getColor(listOf(R.color.danger, R.color.sun, R.color.emerald)[level])
                bars.forEachIndexed { i, bar ->
                    bar.background.mutate().setTint(if (i <= level) colour else getColor(R.color.line))
                }
                word.setTextColor(colour)
                word.text = when {
                    Rules.passwordProblem(p) != 0 -> getString(Rules.passwordProblem(p))
                    else -> getString(listOf(R.string.pw_weak, R.string.pw_okay, R.string.pw_strong)[level])
                }
            }
        })
        findViewById<TextView>(R.id.link_login).setOnClickListener { finish() }
        findViewById<android.view.View>(R.id.back).apply {
            Fx.pressable(this)
            setOnClickListener { finish() }
        }
    }
}
