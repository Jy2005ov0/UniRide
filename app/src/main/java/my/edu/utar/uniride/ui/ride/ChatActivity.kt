package my.edu.utar.uniride.ui.ride

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.remote.Live
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Message
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp

/**
 * A ride's chat, for the driver and the riders booked on it (to agree on the exact pick-up spot, say they
 * are running late, and so on). New messages are checked every few seconds while the screen is open.
 */
class ChatActivity : BaseActivity() {

    private lateinit var ride: Ride
    private lateinit var list: LinearLayout
    private var uid = -1L
    private var lastId = 0L
    private var loading = false
    private var lastDay = ""
    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            load()
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)
        uid = Session.userId(this)
        val db = Db(this)
        val r = db.getRide(intent.getLongExtra(EXTRA_RIDE, -1))
        // Only the driver of a ride someone has booked, or a passenger booked on it: never a chat with yourself.
        val allowed = r != null && (db.activeBookingId(r.id, uid) != 0L || (r.driverId == uid && r.seatsTotal > r.seatsLeft))
        if (r == null || Session.isGuest(this) || !allowed) {
            finish()
            return
        }
        ride = r
        list = findViewById(R.id.chat_list)

        val back = findViewById<View>(R.id.back)
        Fx.pressable(back)
        back.setOnClickListener { finish() }
        val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(ride.departMs))
        findViewById<TextView>(R.id.chat_ride).text =
            getString(R.string.chat_ride, ride.origin, ride.dest, Rules.localDate("EEEdMMM", ride.departMs) + " " + time)

        val send = findViewById<View>(R.id.chat_send)
        Fx.pressable(send)
        send.setOnClickListener { send() }

        // Quick replies: the driver and the riders get the lines each side usually needs.
        val quick = findViewById<LinearLayout>(R.id.chat_quick)
        val lines = if (ride.driverId == uid) listOf(R.string.quick_here_driver, R.string.quick_late, R.string.quick_where, R.string.quick_leaving)
                    else listOf(R.string.quick_here_rider, R.string.quick_late, R.string.quick_where, R.string.quick_thanks)
        // Drivers: send the DuitNow / Touch 'n Go details riders pay to (asked once, kept on this phone).
        if (ride.driverId == uid) quick.addView(TextView(this).apply {
            setText(R.string.quick_pay)
            textSize = 13f
            setTextColor(getColor(R.color.emerald_dark))
            setBackgroundResource(R.drawable.bg_tag_mint)
            minHeight = dp(40)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { sendPayDetails() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        for (line in lines) quick.addView(TextView(this).apply {
            setText(line)
            textSize = 13f
            setTextColor(getColor(R.color.ink))
            setBackgroundResource(R.drawable.bg_chip_off)
            minHeight = dp(40)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener {
                findViewById<EditText>(R.id.chat_input).setText(getString(line))
                send()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
    }

    override fun onResume() {
        super.onResume()
        if (::ride.isInitialized) handler.post(poll)
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        super.onPause()
    }

    private fun load() {
        if (loading) return
        loading = true
        Live.messages(this, ride.id, lastId) { got ->
            loading = false
            if (isFinishing || isDestroyed) return@messages
            findViewById<View>(R.id.chat_error).visibility = if (got == null) View.VISIBLE else View.GONE
            if (got == null) return@messages
            for (m in got) if (m.id > lastId) { add(m); lastId = m.id }
            findViewById<View>(R.id.chat_empty).visibility = if (list.childCount == 0) View.VISIBLE else View.GONE
            if (got.isNotEmpty()) scrollDown()
        }
    }

    private fun sendPayDetails() {
        val prefs = getSharedPreferences("pay", MODE_PRIVATE)
        val saved = prefs.getString("id_$uid", "").orEmpty()
        val field = EditText(this).apply {
            setText(saved)
            hint = getString(R.string.pay_hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setSingleLine()
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        my.edu.utar.uniride.ui.widget.Popup.show(this, icon = R.drawable.ic_phone, title = getString(R.string.pay_title),
            message = getString(R.string.pay_explain), primary = R.string.chat_send, content = field,
            secondary = R.string.cancel, onPrimary = {
                val id = field.text.toString().trim()
                if (id.isNotEmpty()) {
                    prefs.edit().putString("id_$uid", id).apply()
                    findViewById<EditText>(R.id.chat_input).setText(getString(R.string.pay_message, id))
                    send()
                }
            })
    }

    private fun send() {
        val input = findViewById<EditText>(R.id.chat_input)
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        val button = findViewById<View>(R.id.chat_send)
        button.isEnabled = false
        Live.send(this, ride.id, uid, text) { ok ->
            if (isFinishing || isDestroyed) return@send
            button.isEnabled = true
            if (ok) {
                input.setText("")
                load()
            } else {
                findViewById<View>(R.id.chat_error).visibility = View.VISIBLE
                Fx.shake(button)
            }
        }
    }

    /** Adds one message: mine on the right in green, others on the left with their name. */
    private fun add(m: Message) {
        val mine = m.senderId == uid
        val day = Rules.localDate("EEEdMMM", m.atMs)
        if (day != lastDay) {
            lastDay = day
            list.addView(TextView(this).apply {
                text = day
                textSize = 12f
                setTextColor(getColor(R.color.text_secondary))
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(4))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(m.atMs))
        val who = when {
            mine -> ""
            m.senderId == ride.driverId -> getString(R.string.chat_driver, m.senderName.ifEmpty { ride.driverName })
            else -> m.senderName.ifEmpty { getString(R.string.chat_rider) }
        }
        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (mine) R.drawable.bg_bubble_me else R.drawable.bg_bubble_other)
            setPadding(dp(14), dp(9), dp(14), dp(8))
            tag = "message"
        }
        if (who.isNotEmpty()) bubble.addView(TextView(this).apply {
            text = who
            textSize = 12f
            setTextColor(getColor(R.color.emerald_dark))
            typeface = resources.getFont(R.font.jakarta_bold)
        })
        bubble.addView(TextView(this).apply {
            text = m.body
            textSize = 15f
            setTextColor(if (mine) 0xFFFFFFFF.toInt() else getColor(R.color.ink))
            setTextIsSelectable(true)
        })
        bubble.addView(TextView(this).apply {
            text = time
            textSize = 11f
            setTextColor(if (mine) 0xCCFFFFFF.toInt() else getColor(R.color.text_secondary))
            gravity = Gravity.END
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            topMargin = dp(6)
            if (mine) leftMargin = dp(56) else rightMargin = dp(56)
        }
        list.addView(bubble, lp)
    }

    private fun scrollDown() {
        val scroll = findViewById<ScrollView>(R.id.chat_scroll)
        scroll.post { scroll.smoothScrollTo(0, list.bottom) }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RIDE = "ride_id"
        private const val POLL_MS = 4_000L
    }
}
