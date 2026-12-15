package com.z150x.app

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Slide to unlock: the knob has to be dragged from the start of the track to its end, so the
 * bike never opens from a stray touch in a pocket — and no question has to be asked first.
 * A plain tap (and a screen reader's activate) is a click instead, for the caller to confirm.
 * It follows the reading direction: in Arabic the knob starts on the right and slides left.
 */
class SlideToUnlockView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    /** The knob reached the end of the track. */
    var onSlid: (() -> Unit)? = null

    private val label: TextView
    private val knob: View
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var onKnob = false
    private var dragging = false
    private var progress = 0f

    init {
        inflate(context, R.layout.view_slide_unlock, this)
        label = findViewById(R.id.slide_label)
        knob = findViewById(R.id.slide_knob)
        setBackgroundResource(R.drawable.bg_z_slide_track)
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.key_unlock)
    }

    /** While a command is on its way: the label says so and the knob doesn't move. */
    fun setBusy(busy: Boolean, text: CharSequence? = null) {
        isEnabled = !busy
        knob.alpha = if (busy) 0.4f else 1f
        label.text = if (busy && text != null) text else context.getString(R.string.kd_slide)
        if (busy) settle(0f, animate = false)
    }

    private fun rtl() = layoutDirection == View.LAYOUT_DIRECTION_RTL

    private fun travel(): Float {
        val lp = knob.layoutParams as MarginLayoutParams
        return (width - knob.width - lp.leftMargin - lp.rightMargin).toFloat().coerceAtLeast(1f)
    }

    private fun place(p: Float) {
        progress = p.coerceIn(0f, 1f)
        knob.translationX = travel() * progress * (if (rtl()) -1f else 1f)
        label.alpha = 1f - progress
    }

    private fun settle(to: Float, animate: Boolean) {
        knob.animate().cancel()
        if (!animate) { place(to); return }
        val from = progress
        knob.animate().setDuration(180).setUpdateListener { place(from + (to - from) * it.animatedFraction) }.start()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                val pad = 12 * resources.displayMetrics.density
                onKnob = e.x >= knob.left + knob.translationX - pad && e.x <= knob.right + knob.translationX + pad
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (e.x - downX) * (if (rtl()) -1f else 1f)
                if (onKnob && !dragging && abs(e.x - downX) > slop) {
                    dragging = true
                    // Home scrolls: once the knob moves, the gesture is the slider's.
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) place(dx / travel())
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    if (progress >= 0.85f) {
                        place(1f)
                        performHapticFeedback(
                            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
                        )
                        onSlid?.invoke()
                        postDelayed({ if (isEnabled) settle(0f, animate = true) }, 350)
                    } else {
                        settle(0f, animate = true)
                    }
                } else if (abs(e.x - downX) <= slop) {
                    performClick()
                }
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                settle(0f, animate = true)
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    /** A tap, or a screen reader's activate: the click listener's to answer, never a slide. */
    override fun performClick(): Boolean = super.performClick()
}
