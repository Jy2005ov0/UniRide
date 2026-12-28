package my.edu.utar.uniride.ui.widget

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.logic.Review
import my.edu.utar.uniride.logic.Reviews
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.model.Ride
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.Lang
import my.edu.utar.uniride.util.dp
import kotlin.math.min

/**
 * UniRide's own pop-ups, used instead of the system AlertDialog and Toast:
 * a rounded card with a teal icon badge, title, message, optional content and app-styled buttons.
 */
object Popup {

    /**
     * Shows a pop-up. [content] is extra layout placed under the message (for example the star picker).
     * The primary button runs [onPrimary] and closes the pop-up; the secondary one only closes it.
     */
    fun show(
        activity: Activity,
        icon: Int,
        title: CharSequence,
        message: CharSequence? = null,
        primary: Int,
        onPrimary: (() -> Unit)? = null,
        secondary: Int? = null,
        content: View? = null,
        badge: View? = null
    ): Dialog {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LayoutInflater.from(activity).inflate(R.layout.popup, null)

        card.findViewById<ImageView>(R.id.popup_icon).setImageResource(icon)
        if (badge != null) {
            // Replace the round icon with a custom view, such as the animated tick.
            card.findViewById<FrameLayout>(R.id.popup_badge).apply {
                background = null
                removeAllViews()
                addView(badge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        card.findViewById<TextView>(R.id.popup_title).text = title
        if (message != null) {
            card.findViewById<TextView>(R.id.popup_message).apply {
                text = message
                visibility = View.VISIBLE
            }
        }
        if (content != null) {
            card.findViewById<FrameLayout>(R.id.popup_content).apply {
                addView(content)
                visibility = View.VISIBLE
            }
        }

        val btnPrimary = card.findViewById<Button>(R.id.popup_primary)
        btnPrimary.setText(primary)
        Fx.pressable(btnPrimary)
        btnPrimary.setOnClickListener {
            if (!dialog.isShowing) return@setOnClickListener   // ignore a second quick tap
            dialog.dismiss()
            onPrimary?.invoke()
        }
        if (secondary != null) {
            card.findViewById<Button>(R.id.popup_secondary).apply {
                setText(secondary)
                visibility = View.VISIBLE
                setOnClickListener { dialog.cancel() }
            }
        }

        // On a small screen (or with the keyboard open) a tall pop-up scrolls instead of hiding its buttons.
        val scroller = android.widget.ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(card)
        }
        dialog.setContentView(scroller)
        dialog.window?.apply {
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val width = min(activity.resources.displayMetrics.widthPixels - activity.dp(48), activity.dp(400))
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.45f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        dialog.show()
        popIn(card)
        return dialog
    }

    /**
     * A sheet at the bottom of the screen ([dialog] holding [sheet]) that closes when it is dragged down by its
     * handle or, scrolled to the top, by its content; a short drag springs back. Tapping outside closes it too.
     */
    fun dragToClose(activity: Activity, dialog: Dialog, sheet: SheetScrollView, moving: View = sheet) {
        sheet.maxPart = 0.85f
        sheet.isVerticalScrollBarEnabled = false
        dialog.setCanceledOnTouchOutside(true)
        sheet.onDrag = { dy -> moving.translationY = dy.coerceAtLeast(0f) }
        sheet.onRelease = { dy ->
            if (dy > activity.dp(90)) moving.animate().translationY(moving.height.toFloat()).setDuration(180)
                .withEndAction { dialog.dismiss() }.start()
            else moving.animate().translationY(0f).setDuration(180).start()
        }
    }

    /** The card grows slightly and fades in, with a small overshoot. */
    private fun popIn(card: View) {
        card.alpha = 0f
        card.scaleX = 0.85f
        card.scaleY = 0.85f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(OvershootInterpolator(1.4f)).start()
    }

    /** Main button is disabled (faded) until the user makes a choice. */
    fun setPrimaryEnabled(dialog: Dialog, enabled: Boolean) {
        dialog.findViewById<Button>(R.id.popup_primary)?.apply {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.4f
        }
    }

    /** What the rider picked on the rating form: stars (0 = none yet), quick tags and comment. */
    class RateForm(val stars: () -> Int, val tags: () -> List<String>, val comment: () -> String)

    /**
     * Wires up a popup_rate form (five tappable stars, quick tags, comment). [current] is the rider's
     * earlier review (null if none); [onStar] runs each time a star is tapped. Used by the pop-up and the
     * Trip completed page.
     */
    fun bindRate(activity: Activity, content: View, current: Review?, onStar: () -> Unit = {}): RateForm {
        val stars = listOf(R.id.star1, R.id.star2, R.id.star3, R.id.star4, R.id.star5)
            .map { content.findViewById<ImageView>(it) }
        stars.forEachIndexed { i, v -> v.contentDescription = activity.resources.getQuantityString(R.plurals.cd_stars, i + 1, i + 1) }
        val label = content.findViewById<TextView>(R.id.rate_label)
        val more = content.findViewById<View>(R.id.rate_more)
        val comment = content.findViewById<android.widget.EditText>(R.id.rate_comment)
        val counter = content.findViewById<TextView>(R.id.rate_count)
        val words = activity.resources.getStringArray(R.array.rate_labels)
        var chosen = current?.stars ?: 0
        val tags = LinkedHashSet(current?.tags ?: emptyList())

        // Quick tags, three per row.
        val rows = listOf(content.findViewById<LinearLayout>(R.id.tag_row1), content.findViewById<LinearLayout>(R.id.tag_row2))
        Reviews.TAGS.forEachIndexed { i, key ->
            val chip = TextView(activity, null, 0, R.style.Chip).apply {
                text = Reviews.label(activity, key)
                tag = "tag_$key"
                textSize = 12f
                minHeight = activity.dp(38)
                setPadding(activity.dp(6), activity.dp(6), activity.dp(6), activity.dp(6))
            }
            fun paintChip() {
                val on = key in tags
                chip.setBackgroundResource(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                chip.setTextColor(activity.getColor(if (on) R.color.on_ink else R.color.ink))
            }
            paintChip()
            chip.setOnClickListener {
                if (!tags.remove(key)) tags.add(key)
                paintChip()
            }
            Fx.pressable(chip)
            rows[i / 3].addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (i % 3 == 2) 0 else activity.dp(6)
            })
        }
        comment.setText(current?.comment ?: "")
        fun count() { counter.text = activity.getString(R.string.rate_count, comment.length(), Reviews.MAX_COMMENT) }
        count()
        comment.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = count()
        })

        fun paint(animateIndex: Int) {
            for (i in stars.indices) {
                val on = i < chosen
                stars[i].setColorFilter(activity.getColor(if (on) R.color.amber else R.color.line))
            }
            if (chosen > 0) {
                label.text = words[chosen - 1]
                label.setTextColor(activity.getColor(R.color.teal_dark))
                more.visibility = View.VISIBLE
            }
            if (animateIndex >= 0) {
                // The tapped star bounces; the ones before it follow quickly.
                for (i in 0..animateIndex) {
                    val s = stars[i]
                    s.scaleX = 0.6f
                    s.scaleY = 0.6f
                    s.animate().scaleX(1f).scaleY(1f).setStartDelay(i * 35L).setDuration(260)
                        .setInterpolator(OvershootInterpolator(3f)).start()
                }
            }
        }
        for (i in stars.indices) {
            stars[i].setOnClickListener {
                chosen = i + 1
                paint(i)
                onStar()
            }
        }
        paint(-1)
        return RateForm({ chosen }, { tags.toList() }, { comment.text.toString() })
    }

    /**
     * Rate-the-driver pop-up: five tappable stars, then quick tags and an optional comment.
     * [current] is the rider's earlier review (null if none); [onRated] receives stars, tags and comment.
     */
    fun rate(activity: Activity, driverName: String, current: Review?,
             onRated: (Int, List<String>, String) -> Unit) {
        val content = LayoutInflater.from(activity).inflate(R.layout.popup_rate, null)
        var dialog: Dialog? = null
        val form = bindRate(activity, content, current) { dialog?.let { setPrimaryEnabled(it, true) } }
        val d = show(
            activity,
            icon = R.drawable.ic_star,
            title = activity.getString(R.string.rate_title, driverName),
            message = activity.getString(R.string.rate_message, driverName),
            primary = R.string.rate_submit,
            onPrimary = { onRated(form.stars(), form.tags(), form.comment()) },
            secondary = R.string.not_now,
            content = content
        )
        dialog = d
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setPrimaryEnabled(d, form.stars() > 0)
    }

    /**
     * Booking confirmed: the tick draws itself, then a ticket card shows the ride.
     * [onTrips] runs when the user taps "View my trips".
     */
    fun booked(activity: Activity, ride: Ride, onTrips: () -> Unit) {
        val content = LayoutInflater.from(activity).inflate(R.layout.popup_ticket, null)
        content.findViewById<TextView>(R.id.ticket_route).text = ride.origin + " → " + ride.dest
        content.findViewById<TextView>(R.id.ticket_time).text = Rules.whenText(ride.departMs)
        content.findViewById<TextView>(R.id.ticket_driver).text = Fx.driverText(activity, ride)
        content.findViewById<TextView>(R.id.ticket_price).text = Rules.rm(ride.rateCents)
        val check = CheckView(activity)
        show(
            activity,
            icon = R.drawable.ic_check,
            title = activity.getString(R.string.booked_title),
            message = activity.getString(R.string.booked_message),
            primary = R.string.view_trips,
            onPrimary = onTrips,
            secondary = R.string.done,
            content = content,
            badge = check
        )
        check.play()
    }

    /** What the user is about to do, for [rules]. */
    enum class Plan { BOOK, REQUEST, POST, ACCEPT }

    /**
     * A reminder of the ride rules before a rider books a seat or asks for a ride, or a driver posts or accepts
     * one: above all, that nobody can cancel in the last 30 minutes. [onOk] runs only when they agree.
     */
    fun rules(activity: Activity, plan: Plan, priceCents: Int? = null, onOk: () -> Unit) {
        val driver = plan == Plan.POST || plan == Plan.ACCEPT
        // The full list the first time; after that only the rules that cost something (cancel time, price).
        val prefs = activity.getSharedPreferences("rules_seen", android.content.Context.MODE_PRIVATE)
        val short = prefs.getBoolean(plan.name, false)
        val all = buildList {
            add(R.drawable.ic_clock to activity.getString(if (driver) R.string.rules_cancel_driver else R.string.rules_cancel_rider))
            if (driver) {
                add(R.drawable.ic_location to activity.getString(R.string.rules_share))
                add(R.drawable.ic_check to activity.getString(R.string.rules_start))
            } else {
                add(R.drawable.ic_pin to activity.getString(R.string.rules_on_time))
                if (priceCents != null) add(R.drawable.ic_star to activity.getString(R.string.rules_pay, Rules.rm(priceCents)))
            }
            add(R.drawable.ic_shield to activity.getString(R.string.rules_sos))
        }
        val rows = if (short) all.filter { it.first == R.drawable.ic_clock || it.first == R.drawable.ic_star } else all
        val list = LinearLayout(activity).apply {
            id = R.id.rules_list
            orientation = LinearLayout.VERTICAL
        }
        for ((icon, text) in rows) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(0, activity.dp(6), 0, activity.dp(6))
            }
            val badge = ImageView(activity).apply {
                setImageResource(icon)
                setColorFilter(activity.getColor(R.color.emerald))
                background = activity.getDrawable(R.drawable.bg_rules_icon)
                val pad = activity.dp(7)
                setPadding(pad, pad, pad, pad)
            }
            row.addView(badge, LinearLayout.LayoutParams(activity.dp(34), activity.dp(34)))
            row.addView(TextView(activity).apply {
                this.text = text
                textSize = 14f
                setTextColor(activity.getColor(R.color.text_primary))
                typeface = fontOf(activity)
                setLineSpacing(0f, 1.15f)
                setPadding(activity.dp(12), activity.dp(2), 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(row)
        }
        val (title, ok) = when (plan) {
            Plan.BOOK -> R.string.rules_title_book to R.string.rules_ok_book
            Plan.REQUEST -> R.string.rules_title_request to R.string.rules_ok_request
            Plan.POST -> R.string.rules_title_post to R.string.rules_ok_post
            Plan.ACCEPT -> R.string.rules_title_accept to R.string.rules_ok_accept
        }
        show(activity, icon = R.drawable.ic_warning, title = activity.getString(title),
            primary = ok, onPrimary = { prefs.edit().putBoolean(plan.name, true).apply(); onOk() },
            secondary = R.string.cancel, content = list)
    }

    private fun fontOf(activity: Activity) =
        runCatching { activity.resources.getFont(R.font.jakarta) }.getOrNull()

    /** "Off", "15 min before", "1 hour before". */
    fun leadText(activity: Activity, min: Int): String = when {
        min <= 0 -> activity.getString(R.string.remind_off)
        min >= 60 -> activity.resources.getQuantityString(R.plurals.remind_hours, min / 60, min / 60)
        else -> activity.getString(R.string.remind_minutes, min)
    }

    /** A list of options with the chosen one ticked, e.g. the theme or reminder time. */
    fun pick(activity: Activity, icon: Int, title: Int, message: Int?, options: List<String>, chosen: Int,
             tagPrefix: String, onPick: (Int) -> Unit) {
        choices(activity, icon, activity.getString(title), message?.let { activity.getString(it) },
            options.mapIndexed { i, text ->
                Choice(text, if (i == chosen) R.drawable.ic_check else icon,
                    "${tagPrefix}_$i") { onPick(i) }
            })
    }

    /** One row in a [choices] pop-up. [tag] lets tests find the row. */
    class Choice(val text: CharSequence, val icon: Int, val tag: String, val danger: Boolean = false, val action: () -> Unit)

    /**
     * A pop-up with a list of tappable rows, each with an icon. Tapping a row closes the pop-up
     * and runs its action. Danger rows (such as calling 999) are red.
     */
    fun choices(
        activity: Activity,
        icon: Int,
        title: CharSequence,
        message: CharSequence?,
        items: List<Choice>,
        close: Int = R.string.close
    ): Dialog {
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var dialog: Dialog? = null
        for (c in items) {
            val colour = activity.getColor(if (c.danger) R.color.danger else R.color.ink)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dp(16), activity.dp(10), activity.dp(16), activity.dp(10))
                minimumHeight = activity.dp(52)
                setBackgroundResource(if (c.danger) R.drawable.bg_row_danger else R.drawable.bg_chip_off)
                tag = c.tag
                contentDescription = c.text
            }
            row.addView(ImageView(activity).apply {
                setImageResource(c.icon)
                setColorFilter(activity.getColor(if (c.danger) R.color.danger else R.color.emerald))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(activity.dp(20), activity.dp(20)))
            row.addView(TextView(activity).apply {
                text = c.text
                textSize = 14f
                typeface = activity.resources.getFont(R.font.jakarta_bold)
                setTextColor(colour)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = activity.dp(12) })
            Fx.pressable(row)
            row.setOnClickListener {
                if (dialog?.isShowing != true) return@setOnClickListener
                dialog?.dismiss()
                c.action()
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = activity.dp(8)
            })
        }
        dialog = show(activity, icon = icon, title = title, message = message, primary = close, content = list)
        return dialog
    }

    /** The four languages, each written in itself, with a tick on the one in use. */
    fun language(activity: Activity, onChosen: (String) -> Unit) {
        val list = LayoutInflater.from(activity).inflate(R.layout.popup_language, null) as LinearLayout
        val now = Lang.current(activity)
        var dialog: Dialog? = null
        for ((code, name) in Lang.options) {
            val on = code == now
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dp(16), 0, activity.dp(16), 0)
                setBackgroundResource(if (on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                tag = "lang_$code"
                contentDescription = name
            }
            row.addView(TextView(activity).apply {
                text = name
                textSize = 15f
                typeface = activity.resources.getFont(R.font.jakarta_bold)
                setTextColor(activity.getColor(if (on) R.color.lime else R.color.ink))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (on) row.addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(activity.getColor(R.color.lime))
            }, LinearLayout.LayoutParams(activity.dp(20), activity.dp(20)))
            Fx.pressable(row)
            row.setOnClickListener {
                if (dialog?.isShowing != true) return@setOnClickListener
                dialog?.dismiss()
                onChosen(code)
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(52)).apply {
                bottomMargin = activity.dp(8)
            })
        }
        dialog = show(
            activity,
            icon = R.drawable.ic_language,
            title = activity.getString(R.string.language_title),
            primary = R.string.close,
            content = list
        )
    }

    /**
     * Short confirmation banner that slides down from the top of the screen and leaves by itself.
     * Replaces the grey system Toast.
     */
    fun banner(activity: Activity, text: Int) = banner(activity, activity.getString(text))

    fun banner(activity: Activity, text: String) {
        val root = activity.window.decorView as? ViewGroup ?: return
        val banner = LayoutInflater.from(activity).inflate(R.layout.popup_banner, root, false)
        banner.findViewById<TextView>(R.id.banner_text).text = text
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        lp.topMargin = activity.dp(56)
        root.addView(banner, lp)

        banner.alpha = 0f
        banner.translationY = -activity.dp(40).toFloat()
        banner.animate().alpha(1f).translationY(0f).setDuration(280)
            .setInterpolator(DecelerateInterpolator()).start()
        // A timer (not an animation delay) keeps it on screen, so it still shows for 2 seconds
        // when the user has turned animations off in the phone's settings.
        banner.postDelayed({
            banner.animate().alpha(0f).translationY(-activity.dp(20).toFloat())
                .setDuration(220).setInterpolator(AccelerateInterpolator())
                .withEndAction { root.removeView(banner) }.start()
        }, 2100)
    }
}
