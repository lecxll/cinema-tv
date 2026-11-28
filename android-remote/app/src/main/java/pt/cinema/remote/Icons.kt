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
