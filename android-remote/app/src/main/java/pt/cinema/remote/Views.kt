package pt.cinema.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

const val GOLD = 0xFFC9A96E.toInt()
const val BG = 0xFF070707.toInt()
const val SURFACE = 0xFF131313.toInt()
const val SURFACE_2 = 0xFF1B1B1B.toInt()
const val LINE = 0xFF2A2A2A.toInt()
const val TEXT = 0xFFF2EFE9.toInt()
const val MUTED = 0x8CF2EFE9.toInt()

/** Círculo direcional com OK ao centro; manter carregado repete a tecla. */
@SuppressLint("ViewConstructor")
class DPadView(context: Context, private val onKey: (String) -> Unit) : View(context) {

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE }
    private val ringStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = LINE; strokeWidth = 2f * resources.displayMetrics.density
    }
    private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_2 }
    private val centerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = GOLD; strokeWidth = 1.5f * resources.displayMetrics.density
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = TEXT; strokeWidth = 3f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33C9A96E }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GOLD; textAlign = Paint.Align.CENTER; letterSpacing = 0.2f
        textSize = 16f * resources.displayMetrics.scaledDensity
    }

    private var pressed: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val repeater = object : Runnable {
        override fun run() {
            val k = pressed ?: return
            onKey(k)
            handler.postDelayed(this, 110)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val s = min(w, (300 * resources.displayMetrics.density).toInt())
        setMeasuredDimension(w, s)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 6f
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, r, ringStroke)

        val k = pressed
        if (k != null && k != "ENTER") {
            val d = r * 0.68f
            val (gx, gy) = when (k) {
                "UP" -> cx to cy - d
                "DOWN" -> cx to cy + d
                "LEFT" -> cx - d to cy
                else -> cx + d to cy
            }
            canvas.drawCircle(gx, gy, r * 0.3f, glow)
        }

        val cr = r * 0.34f
        canvas.drawCircle(cx, cy, cr, if (k == "ENTER") glow else center)
        canvas.drawCircle(cx, cy, cr, centerStroke)
        canvas.drawText("OK", cx, cy - (label.descent() + label.ascent()) / 2, label)

        val a = r * 0.09f
        val d = r * 0.7f
        drawChevron(canvas, cx, cy - d, a, 0)
        drawChevron(canvas, cx, cy + d, a, 180)
        drawChevron(canvas, cx - d, cy, a, 270)
        drawChevron(canvas, cx + d, cy, a, 90)
    }

    private fun drawChevron(c: Canvas, x: Float, y: Float, a: Float, rot: Int) {
        val p = Path()
        p.moveTo(x - a, y + a / 2)
        p.lineTo(x, y - a / 2)
        p.lineTo(x + a, y + a / 2)
        c.save()
        c.rotate(rot.toFloat(), x, y)
        c.drawPath(p, arrow)
        c.restore()
    }

    private fun zone(x: Float, y: Float): String? {
        val dx = x - width / 2f
        val dy = y - height / 2f
        val r = min(width, height) / 2f
        val dist = hypot(dx, dy)
        if (dist > r) return null
        if (dist < r * 0.34f) return "ENTER"
        return if (abs(dx) > abs(dy)) (if (dx > 0) "RIGHT" else "LEFT") else (if (dy > 0) "DOWN" else "UP")
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val z = zone(e.x, e.y) ?: return false
                pressed = z
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onKey(z)
                if (z != "ENTER") handler.postDelayed(repeater, 420)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressed = null
                handler.removeCallbacks(repeater)
                invalidate()
            }
        }
        return true
    }
}

/** Touchpad: desliza para mover o cursor, toca para clicar, dois dedos para deslizar a página. */
@SuppressLint("ViewConstructor")
class TouchpadView(
    context: Context,
    private val onMove: (Int, Int) -> Unit,
    private val onClick: () -> Unit,
    private val onScroll: (Int) -> Unit,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = LINE; strokeWidth = 2f * density
    }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MUTED; textAlign = Paint.Align.CENTER; textSize = 13f * resources.displayMetrics.scaledDensity
    }
    private val rect = RectF()

    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var accX = 0f
    private var accY = 0f
    private var accScroll = 0f
    private var multi = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (300 * density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(2f, 2f, width - 2f, height - 2f)
        canvas.drawRoundRect(rect, 22 * density, 22 * density, bg)
        canvas.drawRoundRect(rect, 22 * density, 22 * density, stroke)
        canvas.drawText("Desliza para mover · toca para clicar", width / 2f, height / 2f, hint)
        canvas.drawText("Dois dedos para deslizar a página", width / 2f, height / 2f + 22 * density, hint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; downX = e.x; downY = e.y
                downTime = System.currentTimeMillis(); multi = false
                accX = 0f; accY = 0f; accScroll = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true
                lastY = e.getY(0)
            }
            MotionEvent.ACTION_MOVE -> {
                if (multi && e.pointerCount >= 2) {
                    val y = e.getY(0)
                    accScroll += (lastY - y) / density
                    lastY = y
                    val step = (accScroll / 6).toInt()
                    if (step != 0) { onScroll(step); accScroll -= step * 6 }
                } else if (!multi) {
                    accX += (e.x - lastX) * 1.6f / density * 2
                    accY += (e.y - lastY) * 1.6f / density * 2
                    lastX = e.x; lastY = e.y
                    val ix = accX.toInt()
                    val iy = accY.toInt()
                    if (ix != 0 || iy != 0) { onMove(ix, iy); accX -= ix; accY -= iy }
                }
            }
            MotionEvent.ACTION_UP -> {
                val moved = hypot(e.x - downX, e.y - downY) / density
                if (!multi && moved < 8 && System.currentTimeMillis() - downTime < 280) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick()
                }
            }
        }
        return true
    }

    init { setBackgroundColor(Color.TRANSPARENT) }
}
