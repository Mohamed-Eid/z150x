package com.z150x.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * The back button at the top of every screen but Home. A layout only has to include
 * `z_back_button` (or `z_back_button_floating` on a full-bleed screen): once the screen is
 * created, whatever carries `R.id.screen_back` is wired here, so no Activity needs its own
 * listener. Screens built in code use [row] or [floatOver].
 *
 * It goes through the back dispatcher rather than `finish()`, so a screen that intercepts back
 * (to ask about unsaved changes, say) behaves the same from the button as from the gesture.
 */
object BackButton {

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                activity.findViewById<View>(R.id.screen_back)?.let { wire(activity, it) }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** A wired back button for a screen built in code, to add as the first row of [column]. */
    fun row(activity: Activity, column: ViewGroup): View =
        LayoutInflater.from(activity).inflate(R.layout.z_back_button, column, false).also { wire(activity, it) }

    /** A wired back button floating over the top start corner of a full-bleed [root]. */
    fun floatOver(activity: Activity, root: FrameLayout): View =
        LayoutInflater.from(activity).inflate(R.layout.z_back_button_floating, root, false).also {
            root.addView(it)
            wire(activity, it)
        }

    private fun wire(activity: Activity, button: View) {
        button.setOnClickListener {
            (activity as? ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() ?: activity.finish()
        }
        if (button.tag == "floating") keepBelowStatusBar(button)
    }

    /** A floating button sits over edge-to-edge content, so it steps down by the status bar. */
    private fun keepBelowStatusBar(button: View) {
        val base = (button.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: return
        ViewCompat.setOnApplyWindowInsetsListener(button) { v, insets ->
            val top = insets.getInsets(SafeInsets.BARS or WindowInsetsCompat.Type.displayCutout()).top
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                if (lp.topMargin != base + top) { lp.topMargin = base + top; v.layoutParams = lp }
            }
            insets
        }
    }
}
