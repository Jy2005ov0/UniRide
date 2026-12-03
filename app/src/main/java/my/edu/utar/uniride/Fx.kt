package my.edu.utar.uniride

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import java.util.Locale
import kotlin.math.min

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Small reusable animations. Each one is used on a real screen. */
object Fx {

    fun driverText(ctx: Context, r: Ride): String {
        val base = ctx.getString(R.string.driver_line, r.driverName)
        return if (r.rating > 0) base + String.format(Locale.US, " \u2605%.1f", r.rating) else base
    }


    /** 1. Press feedback: the button shrinks slightly while a finger is down. */
    fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120)
                        .setInterpolator(OvershootInterpolator()).start()
            }
            false
        }
    }

    /** 2. Staggered entrance for list rows. */
    fun staggerIn(v: View, index: Int) {
        v.alpha = 0f
        v.translationY = v.context.dp(24).toFloat()
        v.animate().alpha(1f).translationY(0f)
            .setStartDelay(min(index, 8) * 45L).setDuration(260)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** 3. Shake for a wrong input. */
    fun shake(v: View) {
        ObjectAnimator.ofFloat(v, "translationX", 0f, -16f, 16f, -10f, 10f, -4f, 0f)
            .setDuration(350).start()
    }

    /** 4. Skeleton shimmer while the route loads. Call cancel() on the result. */
    fun shimmer(v: View): Animator {
        val a = ObjectAnimator.ofFloat(v, "alpha", 0.35f, 1f)
        a.duration = 650
        a.repeatCount = ValueAnimator.INFINITE
        a.repeatMode = ValueAnimator.REVERSE
        a.start()
        return a
    }

    /** 5. Number count-up on the impact dashboard. */
    fun countUp(tv: TextView, to: Float, decimals: Int) {
        val a = ValueAnimator.ofFloat(0f, to)
        a.duration = 900
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener {
            tv.text = String.format(Locale.US, "%." + decimals + "f", it.animatedValue as Float)
        }
        a.start()
    }

    /** 6. Fade and slide when switching tabs. */
    fun crossfade(v: View) {
        v.alpha = 0f
        v.translationY = v.context.dp(12).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }

    /** 7. Seat bar fills smoothly. */
    fun progress(bar: android.widget.ProgressBar, to: Int) {
        ObjectAnimator.ofInt(bar, "progress", bar.progress, to).setDuration(500).start()
    }

    /** 8. The success tick is a custom view, see CheckView. */

    private val pastels = intArrayOf(
        0xFFFFD9A8.toInt(), 0xFFD8E8FF.toInt(), 0xFFE7DAFF.toInt(),
        0xFFC9F0DD.toInt(), 0xFFFFD6D6.toInt(), 0xFFFFF0B3.toInt()
    )

    /** Initials (up to two letters) on a pastel square that is always the same colour for a name. */
    fun avatar(tv: TextView, name: String) {
        val parts = name.trim().split(" ").filter { it.isNotEmpty() }
        tv.text = parts.take(2).joinToString("") { it.substring(0, 1).uppercase(Locale.ROOT) }.ifEmpty { "?" }
        val colour = pastels[(name.hashCode() and 0x7fffffff) % pastels.size]
        tv.backgroundTintList = android.content.res.ColorStateList.valueOf(colour)
    }

    /** Small bars, one per seat: filled for seats still free, faded for taken ones. */
    fun seatBars(box: android.widget.LinearLayout, total: Int, left: Int, onRes: Int, offRes: Int, wDp: Int = 14, hDp: Int = 6) {
        box.removeAllViews()
        val ctx = box.context
        for (i in 0 until total) {
            val v = View(ctx)
            v.setBackgroundResource(if (i < left) onRes else offRes)
            val lp = android.widget.LinearLayout.LayoutParams(ctx.dp(wDp), ctx.dp(hDp))
            if (i > 0) lp.marginStart = ctx.dp(4)
            box.addView(v, lp)
        }
    }

    /** "★ 4.5" in sun colour, or nothing when the driver has no ratings yet. */
    /** [full] with [part] coloured and bold, wherever it appears (used for headline and links). */
    fun highlight(full: String, part: String, colour: Int): CharSequence {
        val i = full.indexOf(part)
        if (i < 0 || part.isEmpty()) return full
        val sp = android.text.SpannableString(full)
        sp.setSpan(android.text.style.ForegroundColorSpan(colour), i, i + part.length, 0)
        sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), i, i + part.length, 0)
        return sp
    }

    fun stars(r: Ride): String = if (r.rating > 0) String.format(Locale.US, "\u2605%.1f", r.rating) else ""

    /** Adapter for the From/To place pickers, in the app font. */
    fun places(ctx: Context, names: List<String>): android.widget.ArrayAdapter<String> =
        android.widget.ArrayAdapter(ctx, R.layout.spinner_item, names).apply {
            setDropDownViewResource(R.layout.spinner_dropdown)
        }

    /** "25 min", "5 h" or "2 d" until [ms], in the app's language. */
    fun until(ctx: Context, ms: Long): String {
        val min = ((ms - System.currentTimeMillis()) / 60000L).coerceAtLeast(0).toInt()
        return when {
            min < 60 -> ctx.getString(R.string.dur_min, min)
            min < 48 * 60 -> ctx.getString(R.string.dur_h, min / 60)
            else -> ctx.getString(R.string.dur_d, min / (24 * 60))
        }
    }
}

/** Circle that grows, then a tick that draws itself along its path. */
class CheckView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00897B.toInt() }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val full = Path()
    private val part = Path()
    private var t = 0f

    fun play() {
        val v = ValueAnimator.ofFloat(0f, 1f)
        v.duration = 800
        v.interpolator = DecelerateInterpolator()
        v.addUpdateListener { t = it.animatedValue as Float; invalidate() }
        v.start()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        canvas.drawCircle(cx, cy, r * min(1f, t * 2.5f), ring)
        if (t > 0.4f) {
            val k = (t - 0.4f) / 0.6f
            tick.strokeWidth = r * 0.12f
            full.reset()
            full.moveTo(cx - r * 0.35f, cy + r * 0.02f)
            full.lineTo(cx - r * 0.10f, cy + r * 0.28f)
            full.lineTo(cx + r * 0.38f, cy - r * 0.25f)
            val pm = PathMeasure(full, false)
            part.reset()
            pm.getSegment(0f, pm.length * k, part, true)
            canvas.drawPath(part, tick)
        }
    }
}
