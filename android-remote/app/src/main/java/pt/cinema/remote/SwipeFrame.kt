package pt.cinema.remote

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Contentor que deteta um deslize horizontal por cima dos atalhos.
 * Deslizar para a esquerda → onSwipe(+1) (página seguinte); para a direita → onSwipe(-1).
 * Os toques normais continuam a chegar aos cartões.
 */
@SuppressLint("ViewConstructor")
class SwipeFrame(context: Context, private val onSwipe: (Int) -> Unit) : FrameLayout(context) {

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minDist = 56 * resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX; val dy = e.y - downY
                if (abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.5f) { dragging = true; return true }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; dragging = true }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX
                if (dragging && abs(dx) > minDist) onSwipe(if (dx < 0) 1 else -1)
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}
