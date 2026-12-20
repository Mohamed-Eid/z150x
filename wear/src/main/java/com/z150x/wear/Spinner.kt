package com.z150x.wear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * The "talking to the scooter" ring. Turned by the clock rather than by an animator, so it keeps
 * moving on a watch whose power saving has switched animations off (the stock spinner stands
 * still there, and can draw nothing at all).
 */
class Spinner @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF2A2A2F.toInt() }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.brand)
    }

    override fun onDraw(c: Canvas) {
        val d = min(width, height).toFloat()
        if (d <= 0f) return
        val stroke = d * 0.12f
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        val inset = stroke / 2f
        val left = (width - d) / 2f + inset
        val top = (height - d) / 2f + inset
        val right = left + d - stroke
        val bottom = top + d - stroke
        c.drawOval(left, top, right, bottom, track)
        val turn = (SystemClock.uptimeMillis() % TURN_MS) * 360f / TURN_MS
        c.drawArc(left, top, right, bottom, turn - 90f, 100f, false, arc)
        if (isShown) postInvalidateOnAnimation()
    }

    private companion object {
        const val TURN_MS = 1_000L
    }
}
