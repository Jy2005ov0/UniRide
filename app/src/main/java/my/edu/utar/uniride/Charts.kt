package my.edu.utar.uniride

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/** Progress ring for the Impact tab: dark track, lime arc that sweeps in. */
class RingView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = c.getColor(R.color.ink_2); strokeCap = Paint.Cap.ROUND
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = c.getColor(R.color.lime); strokeCap = Paint.Cap.ROUND
    }
    private val box = RectF()
    private var shown = 0f

    /** [fraction] is 0..1 of the goal. */
    fun setProgress(fraction: Float) {
        val to = fraction.coerceIn(0f, 1f)
        ValueAnimator.ofFloat(0f, to).apply {
            duration = 900
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
        shown = to
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = min(width, height) * 0.09f
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        val r = min(width, height) / 2f - stroke
        box.set(width / 2f - r, height / 2f - r, width / 2f + r, height / 2f + r)
        canvas.drawArc(box, 0f, 360f, false, track)
        if (shown > 0f) canvas.drawArc(box, -90f, max(2f, 360f * shown), false, arc)
    }
}

/** Simple bar chart: one bar per week, the last (this week) in lime, labels underneath. */
class BarsView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.ink_3) }
    private val now = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.lime) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c.getColor(R.color.ink_muted); textAlign = Paint.Align.CENTER
        textSize = 11 * resources.displayMetrics.scaledDensity
    }
    private val value = Paint(text).apply { color = 0xFFFFFFFF.toInt() }
    private val nowText = Paint(text).apply { color = c.getColor(R.color.lime) }
    private var values = FloatArray(0)
    private var labels = emptyList<String>()
    private var grow = 1f
    private val rect = RectF()

    fun setData(v: FloatArray, l: List<String>) {
        values = v
        labels = l
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            interpolator = DecelerateInterpolator()
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
        grow = 1f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val gap = width * 0.06f
        val w = (width - gap * (values.size - 1)) / values.size
        val labelH = text.textSize * 1.8f
        val valueH = text.textSize * 1.5f
        val maxH = height - labelH - valueH
        val top = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
        val radius = w * 0.18f
        for (i in values.indices) {
            val x = i * (w + gap)
            val h = max(radius * 2, maxH * (values[i] / top) * grow)
            val bottom = height - labelH
            rect.set(x, bottom - h, x + w, bottom)
            canvas.drawRoundRect(rect, radius, radius, if (i == values.size - 1) now else bar)
            if (values[i] > 0f) canvas.drawText(String.format(java.util.Locale.US, "%.1f", values[i]), x + w / 2, bottom - h - text.textSize * 0.5f, value)
            labels.getOrNull(i)?.let { canvas.drawText(it, x + w / 2, height - text.textSize * 0.3f, if (i == values.size - 1) nowText else text) }
        }
    }
}
