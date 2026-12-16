package com.z150x.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Color
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * What every surface of the scooter key shares — the key screen, the key on Home, the widget's
 * quick action: whether the phone is paired, the one-line reason a command failed, and the
 * question asked before the phone opens something on the bike.
 */
internal object KeyUi {
    private const val KEY_AUTH_UNLOCK = "auth_unlock"

    fun paired(ctx: Context): Boolean =
        PkeBattery.code(ctx).length >= 8 && PkeCommand.hexToBytes(PkeCommand.mcu(ctx))?.size == 16

    /** Unlocking from outside the app (the widget) asks for the phone's own lock first. On by default. */
    fun authBeforeUnlock(ctx: Context): Boolean =
        ctx.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTH_UNLOCK, true)

    fun setAuthBeforeUnlock(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTH_UNLOCK, on).apply()
    }

    /**
     * What the phone still has to be allowed before it can reach the keyless box: Nearby devices
     * on Android 12+, location before that (where a Bluetooth scan needs it).
     */
    fun missingBlePermissions(ctx: Context): List<String> {
        val wanted = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return wanted.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
    }

    /** One readable line per [PkeCommand.Failure]. */
    fun failureText(ctx: Context, f: PkeCommand.Failure?): String = when (f) {
        PkeCommand.Failure.NO_CODE -> ctx.getString(R.string.pke_fail_no_code)
        PkeCommand.Failure.NO_MCU -> ctx.getString(R.string.key_no_mcu)
        PkeCommand.Failure.NO_PERMISSION -> ctx.getString(R.string.pke_need_nearby)
        PkeCommand.Failure.BLUETOOTH_OFF -> ctx.getString(R.string.pke_bt_off)
        PkeCommand.Failure.NOT_FOUND -> ctx.getString(R.string.pke_fail_not_found)
        PkeCommand.Failure.NO_LINK -> ctx.getString(R.string.pke_fail_not_found)
        PkeCommand.Failure.BLOCKED -> ctx.getString(R.string.pke_fail_blocked)
        PkeCommand.Failure.NO_CHALLENGE -> ctx.getString(R.string.key_no_challenge)
        PkeCommand.Failure.NO_TOKEN -> ctx.getString(R.string.key_mcu_invalid)
        PkeCommand.Failure.NO_ACK -> ctx.getString(R.string.key_no_ack)
        PkeCommand.Failure.REFUSED -> ctx.getString(R.string.key_refused)
        null -> ""
    }

    /** One short question before the phone opens anything on the bike; locking never asks. */
    fun confirm(activity: AppCompatActivity, action: PkeCommand.Action, onOk: () -> Unit) {
        val (title, ok) = when (action) {
            PkeCommand.Action.UNLOCK -> R.string.key_ask_unlock to R.string.key_do_unlock
            PkeCommand.Action.SEAT -> R.string.key_ask_seat to R.string.key_do_seat
            PkeCommand.Action.TANK -> R.string.key_ask_tank to R.string.key_do_tank
            PkeCommand.Action.LOCK -> return onOk()
        }
        val sheet = BottomSheetDialog(activity)
        val v = activity.layoutInflater.inflate(R.layout.sheet_key_confirm, null)
        v.findViewById<TextView>(R.id.sheet_title).setText(title)
        v.findViewById<TextView>(R.id.sheet_ok).apply {
            setText(ok)
            setOnClickListener { sheet.dismiss(); onOk() }
        }
        v.findViewById<View>(R.id.sheet_cancel).setOnClickListener { sheet.dismiss() }
        sheet.setContentView(v)
        // The sheet draws its own rounded surface; the library's container stays out of the way.
        (v.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }
}
