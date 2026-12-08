package my.edu.utar.uniride.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ScrollView
import kotlin.math.abs

/**
 * A scrolling sheet that can also be dragged up and down as a whole. A downward drag when its content is
 * scrolled to the top, or any vertical drag while it is slid down, moves the sheet instead of scrolling it,
 * even when the finger starts on a button. It is never taller than [maxPart] of the space it sits in,
 * so some of the map above it always shows.
 */
class SheetScrollView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ScrollView(ctx, attrs) {

    /** Whether the sheet is slid down. */
    var isDown: () -> Boolean = { false }
    /** The finger moved [dy] pixels since it went down. */
    var onDrag: (dy: Float) -> Unit = {}
    /** The finger lifted after a drag of [dy] pixels. */
    var onRelease: (dy: Float) -> Unit = {}
    /** The most of the space it sits in that it takes. */
    var maxPart = 0.68f

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val mode = MeasureSpec.getMode(heightSpec)
        val spec = if (mode == MeasureSpec.UNSPECIFIED) heightSpec
        else MeasureSpec.makeMeasureSpec((MeasureSpec.getSize(heightSpec) * maxPart).toInt(), MeasureSpec.AT_MOST)
        super.onMeasure(widthSpec, spec)
    }

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var startY = 0f
    private var dragging = false

    private fun startsDrag(dy: Float) =
        abs(dy) > slop && ((dy > 0 && scrollY == 0) || isDown())

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { startY = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> if (!dragging && startsDrag(e.rawY - startY)) {
                dragging = true
                return true
            }
        }
        return dragging || super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { startY = e.rawY; dragging = false }
            MotionEvent.ACTION_MOVE -> if (!dragging && startsDrag(e.rawY - startY)) dragging = true
        }
        if (!dragging) return super.onTouchEvent(e)
        val dy = e.rawY - startY
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> onDrag(dy)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; onRelease(dy) }
        }
        return true
    }
}
