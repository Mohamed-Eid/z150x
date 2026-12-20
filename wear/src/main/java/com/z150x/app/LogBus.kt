package com.z150x.app

import android.util.Log

/**
 * The watch's stand-in for the phone app's log: the shared key code ([PkeBattery], [PkeCommand])
 * logs through this name. On the watch the lines only go to logcat (`adb logcat -s Z150X:*`);
 * the shared code already masks the PKE code, the challenge and the token before it logs.
 */
object LogBus {
    private const val TAG = "Z150X"

    fun log(msg: String) {
        Log.i(TAG, msg)
    }
}
