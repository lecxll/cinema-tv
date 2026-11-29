package pt.cinema.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * Touchpad para o cursor da TV:
 *  - um dedo arrasta → move o cursor
 *  - um toque → clique; dois toques seguidos → duplo clique (ecrã inteiro nos vídeos)
 *  - dois dedos ↑↓, ou a faixa "DESLIZAR" à direita → desliza a página
 */
@SuppressLint("ViewConstructor")
class Touchpad(
    context: Context,
    private val onMove: (Int, Int) -> Unit,
    private val onClick: () -> Unit,
    private val onScroll: (Int) -> Unit,
) : View(context) {

    var compact = false
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x12FFFFFF }
    private val stripLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1 * d; color = 0x1FFFFFFF }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3F4F8.toInt(); textAlign = Paint.Align.CENTER; textSize = 16 * d; isFakeBoldText = true }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3F3F4F8.toInt(); textAlign = Paint.Align.CENTER; textSize = 13 * d }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3F3F4F8.toInt(); textAlign = Paint.Align.CENTER; textSize = 11 * d }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val stripW get() = 34 * d
    private var lastX = 0f; private var lastY = 0f
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    private var accX = 0f; private var accY = 0f; private var accScroll = 0f
    private var mode = 0 // 0 = mover, 1 = deslizar (2 dedos), 2 = faixa
    private var multi = false
    private var touchX = -1f; private var touchY = -1f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        rect.set(d, d, w - d, h - d)
        fill.shader = RadialGradient(w * 0.3f, h * 0.2f, maxOf(w, h), 0xFF221D44.toInt(), 0xFF120F24.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 24 * d, 24 * d, fill)
        border.shader = LinearGradient(0f, 0f, w, h, Atalhos.hsl(210, 85, 55), Atalhos.hsl(30, 90, 55), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, 24 * d, 24 * d, border)

        // faixa para deslizar
        val sx = w - stripW - 10 * d
        rect.set(sx, 14 * d, sx + stripW, h - 14 * d)
        canvas.drawRoundRect(rect, stripW / 2, stripW / 2, strip)
        canvas.drawRoundRect(rect, stripW / 2, stripW / 2, stripLine)
        canvas.drawText("▲", sx + stripW / 2, 34 * d, small)
        canvas.drawText("▼", sx + stripW / 2, h - 22 * d, small)
        canvas.save(); canvas.rotate(90f, sx + stripW / 2, h / 2)
        canvas.drawText("D E S L I Z A R", sx + stripW / 2, h / 2 + 4 * d, small)
        canvas.restore()

        val cx = (w - stripW - 10 * d) / 2
        if (compact) {
            canvas.drawText("Touchpad · toca no campo da página", cx, h / 2 - 4 * d, hint)
            canvas.drawText("para escrever", cx, h / 2 + 14 * d, hint)
        } else {
            canvas.drawText("Touchpad", cx, h / 2 - 50 * d, title)
            val lines = listOf("Arrasta um dedo → move o cursor", "Um toque → clique", "Dois dedos ↑↓ → desliza a página", "Dois toques → ecrã inteiro")
            lines.forEachIndexed { i, s -> canvas.drawText(s, cx, h / 2 - 16 * d + i * 22 * d, hint) }
        }
        if (touchX >= 0) {
            glow.shader = RadialGradient(touchX, touchY, 36 * d, 0x88FFC46B.toInt(), 0x00FFC46B, Shader.TileMode.CLAMP)
            canvas.drawCircle(touchX, touchY, 36 * d, glow)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y; downX = e.x; downY = e.y; downT = System.currentTimeMillis()
                accX = 0f; accY = 0f; accScroll = 0f; multi = false
                mode = if (e.x > width - stripW - 14 * d) 2 else 0
                touchX = e.x; touchY = e.y; invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; mode = 1; lastY = avgY(e) }
            MotionEvent.ACTION_MOVE -> {
                if (mode == 1 && e.pointerCount >= 2) {
                    val y = avgY(e); scrollBy((lastY - y) / d); lastY = y
                } else if (mode == 2) {
                    scrollBy((e.y - lastY) / d); lastY = e.y
                } else if (mode == 0 && !multi) {
                    accX += (e.x - lastX) * 1.8f / d
                    accY += (e.y - lastY) * 1.8f / d
                    lastX = e.x; lastY = e.y
                    val ix = accX.toInt(); val iy = accY.toInt()
                    if (ix != 0 || iy != 0) { onMove(ix, iy); accX -= ix; accY -= iy }
                }
                touchX = e.x; touchY = e.y; invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val moved = hypot(e.x - downX, e.y - downY) / d
                val now = System.currentTimeMillis()
                if (mode == 0 && !multi && moved < 8 && now - downT < 280) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClick() // dois toques seguidos = duplo clique no site
                }
                touchX = -1f; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { touchX = -1f; invalidate() }
        }
        return true
    }

    private fun avgY(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getY(i); return s / e.pointerCount }

    private fun scrollBy(dyDp: Float) {
        accScroll += dyDp
        val step = (accScroll / 6).toInt()
        if (step != 0) { onScroll(step); accScroll -= step * 6 }
    }
}
