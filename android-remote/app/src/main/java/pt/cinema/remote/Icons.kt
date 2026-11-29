package pt.cinema.remote

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Ícones desenhados em código (sem emojis nem ficheiros de imagem). */
abstract class LineIcon(private val stroke: Float, color: Int, private val sizeDp: Int = 22) : Drawable() {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color
    }
    override fun getIntrinsicWidth() = (sizeDp * stroke / 2).toInt().coerceAtLeast(1)
    override fun getIntrinsicHeight() = intrinsicWidth
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class PowerIcon(stroke: Float) : LineIcon(stroke, 0xFFFFFFFF.toInt()) {
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
        val cx = bounds.left + w / 2; val cy = bounds.top + h / 2; val r = w * 0.34f
        canvas.drawArc(RectF(cx - r, cy - r + w * 0.04f, cx + r, cy + r + w * 0.04f), -60f, 300f, false, paint)
        canvas.drawLine(cx, cy - r - w * 0.06f, cx, cy, paint)
    }
}

class MuteIcon(stroke: Float) : LineIcon(stroke, 0xFF14121C.toInt()) {
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val x = bounds.left.toFloat(); val y = bounds.top.toFloat()
        val p = Path().apply {
            moveTo(x + w * 0.12f, y + w * 0.38f); lineTo(x + w * 0.30f, y + w * 0.38f); lineTo(x + w * 0.52f, y + w * 0.18f)
            lineTo(x + w * 0.52f, y + w * 0.82f); lineTo(x + w * 0.30f, y + w * 0.62f); lineTo(x + w * 0.12f, y + w * 0.62f); close()
        }
        canvas.drawPath(p, paint)
        canvas.drawLine(x + w * 0.66f, y + w * 0.38f, x + w * 0.88f, y + w * 0.62f, paint)
        canvas.drawLine(x + w * 0.88f, y + w * 0.38f, x + w * 0.66f, y + w * 0.62f, paint)
    }
}

/** Pequeno círculo de cor (marca de cada categoria). */
class Dot(color: Int, private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun draw(canvas: Canvas) {
        canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), size / 2f, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Seta do cursor (Rato). */
class CursorIcon(unit: Float) : Drawable() {
    private val s = unit
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL }
    override fun getIntrinsicWidth() = (20 * s).toInt()
    override fun getIntrinsicHeight() = (20 * s).toInt()
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val x = bounds.left.toFloat(); val y = bounds.top.toFloat()
        val k = w / 24f
        val p = Path().apply {
            moveTo(x + 5 * k, y + 2 * k); lineTo(x + 19 * k, y + 12.5f * k); lineTo(x + 12.8f * k, y + 13.7f * k)
            lineTo(x + 16.4f * k, y + 20.3f * k); lineTo(x + 13.8f * k, y + 21.7f * k); lineTo(x + 10.2f * k, y + 15.1f * k)
            lineTo(x + 5 * k, y + 19.5f * k); close()
        }
        canvas.drawPath(p, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Teclado. */
class KeyboardIcon(stroke: Float) : LineIcon(stroke, 0xFFFFFFFF.toInt()) {
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val x = bounds.left.toFloat(); val y = bounds.top.toFloat()
        canvas.drawRoundRect(RectF(x + w * 0.06f, y + w * 0.26f, x + w * 0.94f, y + w * 0.76f), w * 0.08f, w * 0.08f, paint)
        for (i in 0..3) canvas.drawPoint(x + w * (0.25f + i * 0.167f), y + w * 0.43f, paint)
        canvas.drawLine(x + w * 0.3f, y + w * 0.6f, x + w * 0.7f, y + w * 0.6f, paint)
    }
}

/** Teclado com seta (Rato + Teclado). */
class BothIcon(stroke: Float) : LineIcon(stroke, 0xFFFFFFFF.toInt(), 24) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFFFFFFF.toInt() }
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val x = bounds.left.toFloat(); val y = bounds.top.toFloat()
        canvas.drawRoundRect(RectF(x + w * 0.04f, y + w * 0.38f, x + w * 0.6f, y + w * 0.84f), w * 0.06f, w * 0.06f, paint)
        for (i in 0..2) canvas.drawPoint(x + w * (0.16f + i * 0.14f), y + w * 0.53f, paint)
        canvas.drawLine(x + w * 0.16f, y + w * 0.7f, x + w * 0.46f, y + w * 0.7f, paint)
        val k = w / 30f
        val p = Path().apply {
            moveTo(x + 19 * k, y + 1 * k); lineTo(x + 29 * k, y + 8.5f * k); lineTo(x + 24.6f * k, y + 9.4f * k)
            lineTo(x + 27.2f * k, y + 14.1f * k); lineTo(x + 25.3f * k, y + 15.1f * k); lineTo(x + 22.7f * k, y + 10.4f * k)
            lineTo(x + 19 * k, y + 13.4f * k); close()
        }
        canvas.drawPath(p, fill)
    }
    override fun setColorFilter(colorFilter: ColorFilter?) { super.setColorFilter(colorFilter); fill.colorFilter = colorFilter }
}

/** Estrela do canto do cartão: cheia (favorito) ou só contorno. */
class StarIcon(private val on: Boolean, ink: Int, density: Float) : Drawable() {
    private val sizePx = (22 * density).toInt()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFFFD34D.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND
        strokeWidth = (if (on) 1.2f else 1.7f) * density
        color = if (on) 0xFF5A3A00.toInt() else (ink and 0x00FFFFFF) or 0x99000000.toInt()
    }
    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val cx = bounds.left + w / 2; val cy = bounds.top + w / 2 + w * 0.03f
        val ro = w * 0.46f; val ri = ro * 0.45f
        val p = Path()
        for (k in 0 until 10) {
            val r = if (k % 2 == 0) ro else ri
            val a = Math.toRadians(-90.0 + k * 36.0)
            val x = cx + (r * Math.cos(a)).toFloat(); val y = cy + (r * Math.sin(a)).toFloat()
            if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        if (on) canvas.drawPath(p, fill)
        canvas.drawPath(p, edge)
    }
    override fun setAlpha(alpha: Int) { fill.alpha = alpha; edge.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Lugar vazio a tracejado onde o cartão arrastado vai cair. */
class DashedSlot(density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * density; color = 0x73FFFFFF
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(7 * density, 5 * density), 0f)
    }
    private val r = 18 * density
    override fun draw(canvas: Canvas) {
        val i = paint.strokeWidth / 2
        canvas.drawRoundRect(RectF(bounds.left + i, bounds.top + i, bounds.right - i, bounds.bottom - i), r, r, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Caixote do lixo (contorno) para mandar o cartão para a Reciclagem. */
class TrashIcon(ink: Int, density: Float) : LineIcon(1.8f * density, ink) {
    private val px = (22 * density).toInt()
    override fun getIntrinsicWidth() = px
    override fun getIntrinsicHeight() = px
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val x = bounds.left.toFloat(); val y = bounds.top.toFloat()
        canvas.drawLine(x + w * 0.14f, y + w * 0.26f, x + w * 0.86f, y + w * 0.26f, paint)
        canvas.drawLine(x + w * 0.38f, y + w * 0.26f, x + w * 0.42f, y + w * 0.12f, paint)
        canvas.drawLine(x + w * 0.42f, y + w * 0.12f, x + w * 0.58f, y + w * 0.12f, paint)
        canvas.drawLine(x + w * 0.58f, y + w * 0.12f, x + w * 0.62f, y + w * 0.26f, paint)
        val p = Path().apply {
            moveTo(x + w * 0.22f, y + w * 0.26f); lineTo(x + w * 0.28f, y + w * 0.90f)
            lineTo(x + w * 0.72f, y + w * 0.90f); lineTo(x + w * 0.78f, y + w * 0.26f)
        }
        canvas.drawPath(p, paint)
        canvas.drawLine(x + w * 0.42f, y + w * 0.40f, x + w * 0.43f, y + w * 0.76f, paint)
        canvas.drawLine(x + w * 0.58f, y + w * 0.40f, x + w * 0.57f, y + w * 0.76f, paint)
    }
}

/** Seta circular: recuperar da Reciclagem. */
class RestoreIcon(ink: Int, density: Float) : LineIcon(2f * density, ink) {
    private val px = (22 * density).toInt()
    override fun getIntrinsicWidth() = px
    override fun getIntrinsicHeight() = px
    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat(); val cx = bounds.left + w / 2; val cy = bounds.top + w / 2; val r = w * 0.34f
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 200f, 290f, false, paint)
        val ax = cx + r * Math.cos(Math.toRadians(200.0)).toFloat(); val ay = cy + r * Math.sin(Math.toRadians(200.0)).toFloat()
        canvas.drawLine(ax, ay, ax - w * 0.02f, ay - w * 0.20f, paint)
        canvas.drawLine(ax, ay, ax + w * 0.19f, ay - w * 0.06f, paint)
    }
}
