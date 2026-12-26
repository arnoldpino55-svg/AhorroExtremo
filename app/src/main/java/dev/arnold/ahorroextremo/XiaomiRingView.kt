package dev.arnold.ahorroextremo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.View

/**
 * Xiaomi-style circular progress ring for the Extreme Battery Saver activation screen.
 * Displays "Tiempo restante" and estimated hours/minutes based on current battery percentage.
 */
class XiaomiRingView(context: Context) : View(context) {
    private val dp = context.resources.displayMetrics.density

    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var estimatedText: String = "-- h -- min"
        set(value) {
            field = value
            invalidate()
        }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f * dp
        color = Color.parseColor("#242424")
        strokeCap = Paint.Cap.ROUND
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f * dp
        strokeCap = Paint.Cap.ROUND
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9E9E9E")
        textSize = 13f * dp
        textAlign = Paint.Align.CENTER
    }

    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 26f * dp
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pad = 16f * dp
        val size = minOf(w, h).toFloat() - pad * 2f
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        rect.set(left, top, left + size, top + size)
        arcPaint.shader = SweepGradient(
            w / 2f, h / 2f,
            intArrayOf(
                Color.parseColor("#2979FF"),
                Color.parseColor("#7C4DFF"),
                Color.parseColor("#9C6BFF"),
                Color.parseColor("#2979FF")
            ),
            null
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawOval(rect, trackPaint)
        val sweep = 360f * progress
        if (sweep > 0f) {
            canvas.drawArc(rect, -90f, sweep, false, arcPaint)
        }
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawText("Tiempo restante", cx, cy - 10f * dp, labelPaint)
        canvas.drawText(estimatedText, cx, cy + 24f * dp, timePaint)
    }
}
