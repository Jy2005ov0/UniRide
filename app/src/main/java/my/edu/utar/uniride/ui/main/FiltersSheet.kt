package my.edu.utar.uniride.ui.main

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.logic.Filters
import my.edu.utar.uniride.logic.Rules
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.ui.widget.SheetScrollView
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp

/**
 * The Filters sheet on Find: when the ride leaves, peak hours, women-only, price, seats, driver
 * rating and sort order. The button shows how many rides the choices leave, as they change.
 */
class FiltersSheet(
    private val activity: Activity,
    start: Filters,
    private val count: (Filters) -> Int,
    private val onApply: (Filters) -> Unit
) {
    private var f = start
    private val dialog = Dialog(activity)
    private val body = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(activity.dp(22), activity.dp(12), activity.dp(22), activity.dp(4))
    }
    // The "Show N rides" button stays at the bottom, below the options, so it is always on screen.
    private val footer = LinearLayout(activity).apply {
        setPadding(activity.dp(22), activity.dp(12), activity.dp(22), activity.dp(22))
    }
    private lateinit var apply: Button

    fun show() {
        build()
        val scroll = SheetScrollView(activity).apply { addView(body) }
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_sheet)
            addView(scroll)
            addView(footer)
        }
        Popup.dragToClose(activity, dialog, scroll, sheet)
        scroll.maxPart = 0.72f   // leaves room for the button below
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.45f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        dialog.show()
        sheet.translationY = activity.dp(300).toFloat()
        sheet.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun build() {
        body.removeAllViews()
        body.addView(View(activity).apply { setBackgroundResource(R.drawable.bg_handle) },
            LinearLayout.LayoutParams(activity.dp(44), activity.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // Title and Reset
        val head = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(activity).apply {
            setText(R.string.filters)
            textSize = 22f
            typeface = activity.resources.getFont(R.font.jakarta_extrabold)
            setTextColor(activity.getColor(R.color.ink))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val reset = TextView(activity).apply {
            setText(R.string.reset)
            textSize = 14f
            typeface = activity.resources.getFont(R.font.jakarta_bold)
            setTextColor(activity.getColor(R.color.emerald_dark))
            gravity = Gravity.CENTER
            minHeight = activity.dp(44)
            setPadding(activity.dp(12), 0, activity.dp(4), 0)
            id = R.id.filters_reset
        }
        Fx.pressable(reset)
        reset.setOnClickListener { f = Filters(type = f.type); build() }
        head.addView(reset)
        body.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = activity.dp(10)
        })

        section(R.string.f_leaving)
        chips(listOf(R.string.f_any_time, R.string.today, R.string.tomorrow_full, R.string.f_this_week), f.leaving) {
            f = f.copy(leaving = it)
        }

        switchRow(R.string.f_peak, R.string.f_peak_sub, f.peakOnly, R.id.filter_peak) { f = f.copy(peakOnly = it) }
        switchRow(R.string.women_only_post, 0, f.womenOnly, R.id.filter_women) { f = f.copy(womenOnly = it) }

        // Price slider
        val priceHead = section(R.string.f_max_price)
        val priceValue = TextView(activity).apply {
            textSize = 13f
            typeface = activity.resources.getFont(R.font.jakarta_bold)
            setTextColor(activity.getColor(R.color.emerald_dark))
        }
        priceHead.addView(priceValue)
        fun showPrice() {
            priceValue.text = if (f.maxCents == 0) activity.getString(R.string.f_any_price)
                else activity.getString(R.string.f_up_to, Rules.rm(f.maxCents))
        }
        showPrice()
        val bar = SeekBar(activity).apply {
            max = Filters.PRICE_STEPS.size - 1
            progress = Filters.PRICE_STEPS.indexOf(f.maxCents).coerceAtLeast(0)
            id = R.id.filter_price
            contentDescription = activity.getString(R.string.f_max_price)
            progressTintList = android.content.res.ColorStateList.valueOf(activity.getColor(R.color.emerald))
            thumbTintList = android.content.res.ColorStateList.valueOf(activity.getColor(R.color.emerald_dark))
            minimumHeight = activity.dp(44)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    f = f.copy(maxCents = Filters.PRICE_STEPS[p]); showPrice(); refreshCount()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        body.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(44)))

        section(R.string.f_seats)
        chips(listOf(R.string.f_any, R.string.f_2plus, R.string.f_3plus), f.minSeats - 1) { f = f.copy(minSeats = it + 1) }

        section(R.string.f_rating)
        val ratings = listOf(0.0, 4.0, 4.5)
        chips(listOf(R.string.f_any, R.string.f_4stars, R.string.f_45stars), ratings.indexOf(f.minRating).coerceAtLeast(0)) {
            f = f.copy(minRating = ratings[it])
        }

        section(R.string.f_sort)
        chips(listOf(R.string.f_best_match, R.string.f_soonest, R.string.f_cheapest), f.sort) { f = f.copy(sort = it) }

        apply = Button(activity, null, 0, R.style.BtnDark).apply {
            id = R.id.filters_apply
            gravity = Gravity.CENTER
        }
        Fx.pressable(apply)
        apply.setOnClickListener {
            if (!dialog.isShowing) return@setOnClickListener
            dialog.dismiss()
            onApply(f)
        }
        footer.removeAllViews()
        footer.addView(apply, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(54)))
        refreshCount()
    }

    private fun refreshCount() {
        val n = count(f)
        apply.text = activity.resources.getQuantityString(R.plurals.show_rides, n, n)
        apply.isEnabled = n > 0
        apply.alpha = if (n > 0) 1f else 0.4f
    }

    /** A small caps heading; returns its row so a value can sit on the right. */
    private fun section(title: Int): LinearLayout {
        val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(activity, null, 0, R.style.Label).apply { setText(title) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = activity.dp(20)
        })
        return row
    }

    /** One row of choice chips; the chosen one is dark. */
    private fun chips(labels: List<Int>, chosen: Int, onPick: (Int) -> Unit) {
        val row = LinearLayout(activity)
        val views = labels.map { label ->
            TextView(activity, null, 0, R.style.Chip).apply { setText(label) }
        }
        fun paint(on: Int) {
            views.forEachIndexed { i, v ->
                v.setBackgroundResource(if (i == on) R.drawable.bg_chip_on else R.drawable.bg_chip_off)
                v.setTextColor(if (i == on) Color.WHITE else activity.getColor(R.color.ink))
            }
        }
        views.forEachIndexed { i, v ->
            Fx.pressable(v)
            v.setOnClickListener { onPick(i); paint(i); refreshCount() }
            row.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = activity.dp(8)
            })
        }
        paint(chosen)
        val scroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = activity.dp(8)
        })
    }

    private fun switchRow(title: Int, sub: Int, on: Boolean, viewId: Int, onChange: (Boolean) -> Unit) {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val sw = Switch(activity).apply {
            id = viewId
            setText(title)
            textSize = 15f
            typeface = activity.resources.getFont(R.font.jakarta_bold)
            setTextColor(activity.getColor(R.color.ink))
            minHeight = activity.dp(44)
            isChecked = on
            thumbTintList = activity.getColorStateList(R.color.switch_thumb_green)
            trackTintList = activity.getColorStateList(R.color.switch_track_green)
            setOnCheckedChangeListener { _, checked -> onChange(checked); refreshCount() }
        }
        box.addView(sw)
        if (sub != 0) box.addView(TextView(activity).apply {
            setText(sub)
            textSize = 12f
            setTextColor(activity.getColor(R.color.text_secondary))
        })
        body.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = activity.dp(14)
        })
    }
}
