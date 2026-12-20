package com.z150x.app

import android.content.Context
import com.z150x.wear.WatchKey

/**
 * The watch's stand-in for the phone's home-screen key widget: the shared key code calls
 * [refresh] whenever the stored key or the last reading changes. On the watch that redraws the
 * key screen if it is open.
 */
object KeyWidget {
    @Suppress("UNUSED_PARAMETER")
    fun refresh(ctx: Context) = WatchKey.changed()
}
