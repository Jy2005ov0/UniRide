package my.edu.utar.uniride.ui.ride

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Car
import my.edu.utar.uniride.model.Contact
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp

/** Safety & my info: the user's phone, emergency contact and car, reports sent, and drivers they blocked. */
class SafetyActivity : BaseActivity() {

    private lateinit var db: Db
    private var uid = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uid = Session.userId(this)
        if (uid < 0) {   // guests have no details to keep
            finish()
            return
        }
        setContentView(R.layout.activity_safety)
        db = Db(this)

        val back = findViewById<View>(R.id.back)
        Fx.pressable(back)
        back.setOnClickListener { finish() }

        val phone = findViewById<EditText>(R.id.phone)
        val emName = findViewById<EditText>(R.id.em_name)
        val emPhone = findViewById<EditText>(R.id.em_phone)
        val carModel = findViewById<EditText>(R.id.car_model)
        val carColour = findViewById<EditText>(R.id.car_colour)
        val carPlate = findViewById<EditText>(R.id.car_plate)
        if (savedInstanceState == null) {
            val car = db.getCar(uid)
            carModel.setText(car.model)
            carColour.setText(car.colour)
            carPlate.setText(car.plate)
            val c = db.getContact(uid)
            phone.setText(c.phone)
            emName.setText(c.emName)
            emPhone.setText(c.emPhone)
        }

        val save = findViewById<Button>(R.id.btn_save)
        Fx.pressable(save)
        save.setOnClickListener {
            val c = Contact(phone.text.toString().trim(), emName.text.toString().trim(), emPhone.text.toString().trim())
            val car = Car(carModel.text.toString().trim(), carColour.text.toString().trim(), carPlate.text.toString().trim())
            val err = when {
                c.phone.isNotEmpty() && !Rules.isPhone(c.phone) -> R.string.err_phone
                (c.emName.isEmpty()) != (c.emPhone.isEmpty()) -> R.string.err_em_both
                c.emPhone.isNotEmpty() && !Rules.isPhone(c.emPhone) -> R.string.err_phone
                car.plate.isNotEmpty() && !Rules.isPlate(car.plate) -> R.string.err_plate
                car.plate.isNotEmpty() && car.model.isEmpty() -> R.string.err_car_model
                else -> 0
            }
            val error = findViewById<TextView>(R.id.error)
            if (err != 0) {
                error.setText(err)
                error.visibility = View.VISIBLE
                Fx.shake(save)
                return@setOnClickListener
            }
            error.visibility = View.GONE
            save.isEnabled = false
            Store.saveInfo(this, uid, c, car) { ok ->
                if (isFinishing || isDestroyed) return@saveInfo
                save.isEnabled = true
                if (!ok) {
                    error.setText(R.string.err_cloud)
                    error.visibility = View.VISIBLE
                    Fx.shake(save)
                    return@saveInfo
                }
                carPlate.setText(Rules.plate(car.plate))
                Popup.banner(this, R.string.saved_ok)
            }
        }
        showSafety()
    }

    /** Reports count and the blocked drivers, each with an Unblock button. */
    private fun showSafety() {
        findViewById<TextView>(R.id.reports_sent).text = getString(R.string.reports_sent, db.reportsBy(uid))
        val list = findViewById<LinearLayout>(R.id.blocked_list)
        list.removeAllViews()
        val blocked = db.blockedDrivers(uid)
        findViewById<View>(R.id.no_blocked).visibility = if (blocked.isEmpty()) View.VISIBLE else View.GONE
        for (d in blocked) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
            }
            val avatar = TextView(this, null, 0, R.style.Avatar)
            Fx.avatar(avatar, d.name)
            row.addView(avatar, LinearLayout.LayoutParams(dp(38), dp(38)))
            row.addView(TextView(this).apply {
                text = d.name
                textSize = 15f
                typeface = resources.getFont(R.font.jakarta_bold)
                setTextColor(getColor(R.color.ink))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
            val unblock = TextView(this, null, 0, R.style.Chip).apply {
                setText(R.string.unblock)
                setTextColor(getColor(R.color.ink))
                tag = "unblock_${d.id}"
            }
            Fx.pressable(unblock)
            unblock.setOnClickListener {
                Store.unblock(this, uid, d.id) { ok ->
                    if (isFinishing || isDestroyed) return@unblock
                    Popup.banner(this, if (ok) R.string.unblocked_ok else R.string.err_cloud)
                    showSafety()
                }
            }
            row.addView(unblock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            list.addView(row)
        }
    }
}
