package my.edu.utar.uniride

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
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

    /** Big time display, hour buttons 1-12, minutes in steps of 15 and AM/PM. Changes [cal] and calls [done]. */
    fun time(activity: Activity, cal: Calendar, done: () -> Unit) {
        val h24 = cal.get(Calendar.HOUR_OF_DAY)
        var hour = if (h24 % 12 == 0) 12 else h24 % 12          // 1..12
        var minute = (cal.get(Calendar.MINUTE) + 7) / 15 * 15 % 60  // nearest quarter
        var pm = h24 >= 12

        val box = vertical(activity)
        val display = TextView(activity).apply {
            gravity = Gravity.CENTER
            textSize = 42f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(activity.getColor(R.color.teal_dark))
            setPadding(0, activity.dp(10), 0, activity.dp(2))
        }
        box.addView(display, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val hourCells = ArrayList<LinearLayout>()
        val minuteCells = ArrayList<LinearLayout>()
        val ampmCells = ArrayList<LinearLayout>()
        val minutes = listOf(0, 15, 30, 45)
        // AM and PM in the app's language (e.g. 上午 / 下午 in Chinese).
        val ampm = java.text.DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings.toList()

        fun refresh() {
            display.text = String.format(Locale.US, "%d:%02d %s", hour, minute, ampm[if (pm) 1 else 0])
            paintDays(activity, hourCells, hour - 1)
            paintDays(activity, minuteCells, minutes.indexOf(minute))
            paintDays(activity, ampmCells, if (pm) 1 else 0)
        }

        box.addView(section(activity, R.string.hour))
        for (row in 0 until 2) {
            val line = LinearLayout(activity)
            for (col in 0 until 6) {
                val h = row * 6 + col + 1
                val c = cell(activity, null, h.toString(), 44)
                c.setOnClickListener { hour = h; refresh(); bounce(c) }
                hourCells.add(c)
                line.addView(c)
            }
            box.addView(line)
        }

        box.addView(section(activity, R.string.minute))
        val mLine = LinearLayout(activity)
        for (m in minutes) {
            val c = cell(activity, null, String.format(Locale.US, ":%02d", m), 44)
            c.setOnClickListener { minute = m; refresh(); bounce(c) }
            minuteCells.add(c)
            mLine.addView(c)
        }
        box.addView(mLine)

        val pLine = LinearLayout(activity)
        pLine.setPadding(0, activity.dp(10), 0, 0)
        for ((i, text) in ampm.withIndex()) {
            val c = cell(activity, null, text, 44)
            c.setOnClickListener { pm = i == 1; refresh(); bounce(c) }
            ampmCells.add(c)
            pLine.addView(c)
        }
        box.addView(pLine)
        refresh()

        Popup.show(
            activity,
            icon = R.drawable.ic_clock,
            title = activity.getString(R.string.time_title),
            primary = R.string.done,
            onPrimary = {
                cal.set(Calendar.HOUR_OF_DAY, hour % 12 + if (pm) 12 else 0)
                cal.set(Calendar.MINUTE, minute)
                done()
            },
            secondary = R.string.cancel,
            content = box
        )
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

    private fun section(activity: Activity, text: Int) = label(activity, activity.getString(text)).apply {
        setPadding(activity.dp(4), activity.dp(14), 0, activity.dp(6))
        setTypeface(typeface, Typeface.BOLD)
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
