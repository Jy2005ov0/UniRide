package my.edu.utar.uniride.ui.widget

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.util.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Date and time pickers in the UniRide pop-up style, used instead of the system
 * DatePickerDialog and TimePickerDialog when posting a ride.
 */
object Pickers {

    private const val DAYS_AHEAD = 21   // three rows of seven days, starting today

    /** Grid of the next three weeks. Changes [cal]'s date (keeps its time) and calls [done]. */
    fun date(activity: Activity, cal: Calendar, done: () -> Unit) {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val days = (0 until DAYS_AHEAD).map { i ->
            (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, i) }
        }
        var chosen = days.indexOfFirst { sameDay(it, cal) }.coerceAtLeast(0)

        val box = vertical(activity)
        val month = label(activity, "")
        month.setTypeface(month.typeface, Typeface.BOLD)
        month.setTextColor(activity.getColor(R.color.text_primary))
        month.textSize = 15f
        month.setPadding(0, activity.dp(16), 0, activity.dp(8))
        box.addView(month)

        val dayName = SimpleDateFormat("EEE", Locale.getDefault())
        val cells = ArrayList<LinearLayout>()
        for (row in 0 until DAYS_AHEAD / 7) {
            val line = LinearLayout(activity)
            for (col in 0 until 7) {
                val i = row * 7 + col
                val d = days[i]
                val top = if (i == 0) activity.getString(R.string.today) else dayName.format(d.time)
                val cell = cell(activity, top, d.get(Calendar.DAY_OF_MONTH).toString(), 58)
                cell.setOnClickListener {
                    chosen = i
                    paintDays(activity, cells, chosen)
                    month.text = monthText(days[chosen])
                    bounce(cell)
                }
                cells.add(cell)
                line.addView(cell)
            }
            box.addView(line)
        }
        paintDays(activity, cells, chosen)
        month.text = monthText(days[chosen])

        Popup.show(
            activity,
            icon = R.drawable.ic_calendar,
            title = activity.getString(R.string.date_title),
            message = activity.getString(R.string.date_message),
            primary = R.string.done,
            onPrimary = {
                val d = days[chosen]
                cal.set(d.get(Calendar.YEAR), d.get(Calendar.MONTH), d.get(Calendar.DAY_OF_MONTH))
                done()
            },
            secondary = R.string.cancel,
            content = box
        )
    }

    /**
     * Big time display above three scroll wheels, like the iPhone's: hour (1-12), minute (00-59, any
     * minute) and AM/PM. The row in the middle is the chosen one; the display follows the wheels.
     * Changes [cal] and calls [done].
     */
    fun time(activity: Activity, cal: Calendar, done: () -> Unit) {
        val h24 = cal.get(Calendar.HOUR_OF_DAY)
        // AM and PM in the app's language (e.g. 上午 / 下午 in Chinese).
        val ampm = java.text.DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings

        val box = vertical(activity)
        val display = TextView(activity).apply {
            gravity = Gravity.CENTER
            textSize = 42f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(activity.getColor(R.color.teal_dark))
            setPadding(0, activity.dp(10), 0, activity.dp(6))
        }
        box.addView(display, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val hour = wheel(activity, R.string.hour, 1, 12, null, true).apply {
            value = if (h24 % 12 == 0) 12 else h24 % 12
        }
        val minute = wheel(activity, R.string.minute, 0, 59,
            Array(60) { String.format(Locale.US, "%02d", it) }, true).apply { value = cal.get(Calendar.MINUTE) }
        val pm = wheel(activity, R.string.time_ampm, 0, 1, ampm, false).apply {
            value = if (h24 >= 12) 1 else 0
        }

        fun refresh() {
            display.text = String.format(Locale.US, "%d:%02d %s", hour.value, minute.value, ampm[pm.value])
        }
        for (w in listOf(hour, minute, pm)) w.setOnValueChangedListener { _, _, _ -> refresh() }
        refresh()

        // The wheels sit on a light band that marks the chosen row.
        val frame = android.widget.FrameLayout(activity)
        val band = View(activity).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = activity.dp(12).toFloat()
                setColor((activity.getColor(R.color.emerald) and 0x00FFFFFF) or 0x26000000)
            }
        }
        frame.addView(band, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(48), Gravity.CENTER_VERTICAL))
        val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(holder(activity, hour, R.id.time_hour, R.string.hour), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(activity).apply {
            text = ":"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(activity.getColor(R.color.text_primary))
        })
        row.addView(holder(activity, minute, R.id.time_minute, R.string.minute), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(holder(activity, pm, R.id.time_ampm, R.string.time_ampm), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        frame.addView(row, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL))
        box.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        Popup.show(
            activity,
            icon = R.drawable.ic_clock,
            title = activity.getString(R.string.time_title),
            primary = R.string.done,
            onPrimary = {
                cal.set(Calendar.HOUR_OF_DAY, hour.value % 12 + if (pm.value == 1) 12 else 0)
                cal.set(Calendar.MINUTE, minute.value)
                done()
            },
            secondary = R.string.cancel,
            content = box
        )
    }

    /**
     * A frame around a wheel that carries its [id] and name. NumberPicker reports itself to accessibility
     * services through its own nodes, which leave the id and name out, so they go on the frame.
     */
    private fun holder(activity: Activity, wheel: View, id: Int, desc: Int) = android.widget.FrameLayout(activity).apply {
        this.id = id
        contentDescription = activity.getString(desc)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        addView(wheel, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** One scroll wheel from [min] to [max], showing [labels] instead of the numbers when given. */
    private fun wheel(activity: Activity, desc: Int, min: Int, max: Int,
                      labels: Array<String>?, wraps: Boolean) = android.widget.NumberPicker(activity).apply {
        contentDescription = activity.getString(desc)
        minValue = min
        maxValue = max
        if (labels != null) displayedValues = labels
        wrapSelectorWheel = wraps
        // Scroll only: no keyboard pops up when the middle number is tapped.
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            textSize = activity.dp(24).toFloat()
            setTextColor(activity.getColor(R.color.text_primary))
            selectionDividerHeight = 0
        }
    }

    // ---------- building blocks ----------

    private fun vertical(activity: Activity) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
    }

    private fun label(activity: Activity, text: String) = TextView(activity).apply {
        this.text = text
        textSize = 13f
        setTextColor(activity.getColor(R.color.text_secondary))
    }

    /** Rounded cell with an optional small line on top (weekday) and a bigger main line. */
    private fun cell(activity: Activity, top: String?, main: String, heightDp: Int): LinearLayout {
        val c = LinearLayout(activity)
        c.orientation = LinearLayout.VERTICAL
        c.gravity = Gravity.CENTER
        c.isClickable = true
        if (top != null) {
            c.addView(TextView(activity).apply {
                text = top
                textSize = 10f
                gravity = Gravity.CENTER
                maxLines = 1
            })
        }
        c.addView(TextView(activity).apply {
            text = main
            textSize = 16f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
        })
        val lp = LinearLayout.LayoutParams(0, activity.dp(heightDp), 1f)
        val m = activity.dp(3)
        lp.setMargins(m, m, m, m)
        c.layoutParams = lp
        c.tag = top == activity.getString(R.string.today)
        return c
    }

    /** Fills the chosen cell teal; "Today" keeps a light-teal outline when not chosen. */
    private fun paintDays(activity: Activity, cells: List<LinearLayout>, chosen: Int) {
        for ((i, c) in cells.withIndex()) {
            val on = i == chosen
            c.setBackgroundResource(
                when {
                    on -> R.drawable.bg_cell_on
                    c.tag == true -> R.drawable.bg_cell_today
                    else -> R.drawable.bg_cell_off
                }
            )
            for (k in 0 until c.childCount) {
                val t = c.getChildAt(k) as TextView
                val isTop = c.childCount == 2 && k == 0
                t.setTextColor(
                    when {
                        on -> 0xFFFFFFFF.toInt()
                        isTop -> activity.getColor(R.color.text_secondary)
                        else -> activity.getColor(R.color.text_primary)
                    }
                )
            }
        }
    }

    private fun bounce(v: View) {
        v.scaleX = 0.85f
        v.scaleY = 0.85f
        v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(200).start()
    }

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun monthText(d: Calendar): String =
        Rules.localDate("EEEEdMMMMyyyy", d.timeInMillis)
}
