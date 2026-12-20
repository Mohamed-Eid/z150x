package com.z150x.wear

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.min

/**
 * Lays the key out on a round watch: every child gets a box measured in hundredths of the
 * screen's diameter, so the same picture fits a 40 mm Galaxy Watch 4 and a larger watch alike,
 * and nothing sits in a corner the round glass cuts off. Mirrored for Arabic.
 *
 *        state · battery        (tap: read the scooter again)
 *      [  Lock  ] [ Unlock ]    (tap)      (hold)
 *        [ Seat ] [ Fuel ]      (hold)     (hold)
 */
class KeyFaceLayout @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    /** left, top, width, height — in hundredths of the diameter, as read left to right. */
    private fun box(id: Int): FloatArray? = when (id) {
        R.id.status -> floatArrayOf(17f, 6f, 66f, 23.5f)
        R.id.btn_lock -> floatArrayOf(8f, 31.5f, 40.5f, 32f)
        R.id.btn_unlock -> floatArrayOf(51.5f, 31.5f, 40.5f, 32f)
        R.id.btn_seat -> floatArrayOf(19f, 67f, 29.5f, 20f)
        R.id.btn_fuel -> floatArrayOf(51.5f, 67f, 29.5f, 20f)
        else -> null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val u = min(w, h) / 100f

        // The status line scales with the watch too (these only ask for a new pass when they change).
        findViewById<TextView>(R.id.state_text)?.setTextSize(TypedValue.COMPLEX_UNIT_PX, 8.6f * u)
        findViewById<TextView>(R.id.state_sub)?.setTextSize(TypedValue.COMPLEX_UNIT_PX, 5.8f * u)
        findViewById<View>(R.id.state_icon)?.let { icon ->
            val size = (8.4f * u).toInt()
            val lp = icon.layoutParams as MarginLayoutParams
            if (lp.width != size) {
                lp.width = size
                lp.height = size
                lp.marginEnd = (2.2f * u).toInt()
                icon.layoutParams = lp
            }
        }

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val b = box(child.id) ?: continue
            child.measure(
                MeasureSpec.makeMeasureSpec((b[2] * u).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((b[3] * u).toInt(), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val d = min(w, h)
        val u = d / 100f
        val ox = (w - d) / 2f
        val oy = (h - d) / 2f
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val box = box(child.id) ?: continue
            val left = if (rtl) 100f - box[0] - box[2] else box[0]
            val x = (ox + left * u).toInt()
            val y = (oy + box[1] * u).toInt()
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }
}
