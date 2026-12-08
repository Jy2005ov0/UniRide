package my.edu.utar.uniride.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.min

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
