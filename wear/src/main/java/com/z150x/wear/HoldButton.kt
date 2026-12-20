package com.z150x.wear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Button

/**
 * One key on the watch. Locking fires on a tap; anything that opens the scooter ([hold]) fires
 * only after the finger has stayed down for [HOLD_MS], with a fill that shows how far the hold
 * has come — a sleeve or a brushed wrist must not open the scooter.
 *
 * The hold is timed against the clock, not with an animator: a watch in power saving switches
 * animations off, and an animator would then finish (and fire) at once.
 */
class HoldButton @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var label: String = ""
        set(v) { field = v; contentDescription = v; invalidate() }
    var icon: Drawable? = null
        set(v) { field = v?.mutate(); invalidate() }
    var fillColor: Int = 0xFF1F1F23.toInt()
        set(v) { field = v; invalidate() }
    var contentColor: Int = Color.WHITE
        set(v) { field = v; invalidate() }

    /** True: fires after a held press. False: fires on a tap. */
    var hold = false

    /** Icon over the label (the two big keys) or beside it (the small ones). */
    var stacked = true
        set(v) { field = v; invalidate() }

    var onFire: (() -> Unit)? = null

    /** A [hold] key was let go too early: the screen says what it wanted instead. */
    var onTooShort: (() -> Unit)? = null

    /** A fixed fill for a still picture of the hold; never set while the key is in use. */
    var preview = 0f
        set(v) { field = v; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val shape = Path()
    private val rect = RectF()

    /** When the press being held began (uptime); 0 while nothing is held. */
    private var downAt = 0L
    private var fired = false

    private val fire = Runnable {
        if (downAt == 0L) return@Runnable
        fired = true
        downAt = 0L
        isPressed = false
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
        onFire?.invoke()
    }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.45f
        if (!enabled) release()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressed = true
                fired = false
                if (hold) {
                    downAt = SystemClock.uptimeMillis()
                    postDelayed(fire, HOLD_MS)
                    // A finger that drifts while holding must not swipe the app away.
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (isPressed && !inside(e)) release()
            MotionEvent.ACTION_UP -> {
                val wasPressed = isPressed
                release()
                if (wasPressed && !hold && inside(e)) performClick()
                else if (wasPressed && hold && !fired) onTooShort?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    /** A tap on a tap key; on a [hold] key only a screen reader's "activate" comes this way. */
    override fun performClick(): Boolean {
        super.performClick()
        onFire?.invoke()
        return true
    }

    private fun inside(e: MotionEvent): Boolean {
        val slop = height * 0.25f
        return e.x >= -slop && e.x <= width + slop && e.y >= -slop && e.y <= height + slop
    }

    private fun release() {
        isPressed = false
        downAt = 0L
        removeCallbacks(fire)
        invalidate()
    }

    private fun held(): Float =
        if (downAt > 0L) ((SystemClock.uptimeMillis() - downAt) / HOLD_MS.toFloat()).coerceIn(0f, 1f) else preview

    /** The largest size up to [size] at which [s] fits [room]; never under 60% of [size]. */
    private fun fit(s: String, size: Float, room: Float): Float {
        text.textSize = size
        val w = text.measureText(s)
        return if (w <= room || w <= 0f) size else (size * room / w).coerceAtLeast(size * 0.6f)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val radius = if (stacked) h * 0.3f else h / 2f

        rect.set(0f, 0f, w, h)
        shape.rewind()
        shape.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = c.save()
        c.clipPath(shape)
        paint.color = fillColor
        c.drawRect(rect, paint)
        val p = held()
        if (p > 0f) {
            paint.color = HELD
            if (rtl) c.drawRect(w - w * p, 0f, w, h, paint) else c.drawRect(0f, 0f, w * p, h, paint)
        } else if (isPressed) {
            paint.color = PRESSED
            c.drawRect(rect, paint)
        }
        c.restoreToCount(save)

        text.color = contentColor
        val ic = icon
        ic?.setTint(contentColor)
        if (stacked) {
            val s = h * 0.34f
            val top = h * 0.17f
            ic?.setBounds(((w - s) / 2f).toInt(), top.toInt(), ((w + s) / 2f).toInt(), (top + s).toInt())
            ic?.draw(c)
            text.textSize = fit(label, h * 0.21f, w * 0.86f)
            val fm = text.fontMetrics
            c.drawText(label, (w - text.measureText(label)) / 2f, h * 0.745f - (fm.ascent + fm.descent) / 2f, text)
        } else {
            val s = h * 0.5f
            val gap = h * 0.14f
            text.textSize = fit(label, h * 0.34f, w * 0.84f - s - gap)
            val tw = text.measureText(label)
            val fm = text.fontMetrics
            val start = (w - (s + gap + tw)) / 2f
            val iconLeft = if (rtl) start + tw + gap else start
            val textLeft = if (rtl) start else start + s + gap
            ic?.setBounds(iconLeft.toInt(), ((h - s) / 2f).toInt(), (iconLeft + s).toInt(), ((h + s) / 2f).toInt())
            ic?.draw(c)
            c.drawText(label, textLeft, h / 2f - (fm.ascent + fm.descent) / 2f, text)
        }
        if (downAt > 0L) postInvalidateOnAnimation()
    }

    companion object {
        /** How long a finger must stay on a key that opens something. */
        const val HOLD_MS = 600L
        private const val HELD = 0x52FFFFFF
        private const val PRESSED = 0x24FFFFFF
    }
}
