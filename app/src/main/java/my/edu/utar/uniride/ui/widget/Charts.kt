package my.edu.utar.uniride.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import my.edu.utar.uniride.R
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

/**
 * A tree that grows with the CO2 a user has saved, drawn on a Canvas.
 * [growth] 0 is a seed in the soil, 1 is a full tree in blossom. Changes animate from the last value.
 */
class TreeView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private val soil = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.ink_3) }
    private val bark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A6446.toInt() }
    private val branch = Paint(bark).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val leafDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.emerald_dark) }
    private val leaf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.emerald) }
    private val leafLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.lime) }
    private val blossom = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF7B9C9.toInt() }
    private val seed = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB08560.toInt() }
    private val path = android.graphics.Path()
    private val oval = RectF()
    private var shown = 0f
    private var anim: ValueAnimator? = null
    private var target = 0f

    fun setGrowth(growth: Float) {
        val to = growth.coerceIn(0f, 1f)
        target = to
        anim?.cancel()
        anim = ValueAnimator.ofFloat(if (shown == to) 0f else shown, to).apply {
            duration = 1400
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** Grows the tree again from a seed to where it is now. */
    fun replay() {
        anim?.cancel()
        shown = 0f
        setGrowth(target)
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val g = shown
        val u = min(width, height).toFloat()
        val cx = width / 2f
        val ground = height * 0.88f

        // Soil mound
        oval.set(cx - u * 0.42f, ground - u * 0.05f, cx + u * 0.42f, ground + u * 0.07f)
        canvas.drawOval(oval, soil)

        if (g < 0.06f) {
            // A seed with a tiny shoot.
            oval.set(cx - u * 0.035f, ground - u * 0.045f, cx + u * 0.035f, ground - u * 0.005f)
            canvas.drawOval(oval, seed)
            val t = g / 0.06f
            if (t > 0.2f) leafPair(canvas, cx, ground - u * 0.04f, u * 0.05f * t, u * 0.04f * t)
            return
        }
        if (g < 0.2f) {
            // Sprout: a thin stem with two leaves.
            val t = (g - 0.06f) / 0.14f
            val top = ground - u * (0.08f + 0.14f * t)
            branch.strokeWidth = u * 0.014f
            canvas.drawLine(cx, ground, cx, top, branch)
            leafPair(canvas, cx, top, u * (0.06f + 0.05f * t), u * (0.04f + 0.03f * t))
            return
        }

        // Trunk: a tapered shape that gets taller and thicker.
        val t = (g - 0.2f) / 0.8f
        val h = u * (0.22f + 0.36f * t)
        val base = u * (0.025f + 0.045f * t)
        val top = ground - h
        path.reset()
        path.moveTo(cx - base, ground)
        path.quadTo(cx - base * 0.45f, ground - h * 0.5f, cx - base * 0.35f, top)
        path.lineTo(cx + base * 0.35f, top)
        path.quadTo(cx + base * 0.45f, ground - h * 0.5f, cx + base, ground)
        path.close()
        canvas.drawPath(path, bark)

        // Branches, one pair more at each stage.
        val pairs = (1 + t * 3).toInt().coerceAtMost(3)
        branch.strokeWidth = base * 0.5f
        for (i in 0 until pairs) {
            val y = ground - h * (0.5f + 0.16f * i)
            val len = u * (0.08f + 0.05f * t) * (1f - 0.15f * i)
            canvas.drawLine(cx, y, cx - len, y - len * 0.75f, branch)
            canvas.drawLine(cx, y, cx + len, y - len * 0.75f, branch)
        }

        // Canopy: clusters fade in one by one and swell as the tree grows.
        val r = u * (0.07f + 0.17f * t)
        val count = (3 + t * CANOPY.size).toInt().coerceAtMost(CANOPY.size)
        for (i in 0 until count) {
            val (dx, dy, s) = CANOPY[i]
            val p = when (i % 3) { 0 -> leafDark; 1 -> leaf; else -> leafLight }
            canvas.drawCircle(cx + dx * r, top + dy * r, s * r, p)
        }

        // Blossoms on the last stage.
        if (g >= 0.97f) for ((dx, dy) in BLOSSOMS) canvas.drawCircle(cx + dx * r, top + dy * r, r * 0.09f, blossom)
    }

    private fun leafPair(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        oval.set(x - w, y - h, x, y); canvas.drawOval(oval, leaf)
        oval.set(x, y - h * 1.2f, x + w, y - h * 0.2f); canvas.drawOval(oval, leafLight)
    }

    private companion object {
        /** (dx, dy, size) of each leaf cluster, in canopy radii from the top of the trunk. */
        val CANOPY = listOf(
            Triple(0f, -0.2f, 0.75f), Triple(-0.6f, 0.05f, 0.55f), Triple(0.6f, 0.05f, 0.55f),
            Triple(0f, -0.85f, 0.6f), Triple(-0.85f, -0.45f, 0.5f), Triple(0.85f, -0.45f, 0.5f),
            Triple(-0.35f, -0.6f, 0.45f), Triple(0.4f, -0.65f, 0.45f), Triple(-1.15f, 0.2f, 0.38f),
            Triple(1.15f, 0.2f, 0.38f), Triple(0f, 0.25f, 0.5f)
        )
        val BLOSSOMS = listOf(
            -0.5f to -0.9f, 0.3f to -1.1f, 0.9f to -0.6f, -1.0f to -0.2f, 0.1f to -0.4f,
            -0.3f to 0.1f, 0.7f to 0f, 1.2f to 0.15f, -0.8f to -0.7f
        )
    }
}
