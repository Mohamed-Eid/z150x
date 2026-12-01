package com.z150x.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * The bike's physical key over the Zontes keyless (PKE 3.0) box: what the bike last reported up
 * top, the battery and the box settings as rows, and lock / unlock / seat / fuel tank in a dock
 * under the thumb. Anything that opens something asks first. Pairing lives in
 * [KeylessPairingActivity] and the five box settings in [KeylessSettingsActivity].
 *
 * The commands ([PkeCommand]) and the battery read-out ([PkeBattery]) are blocking BLE, so each
 * runs on its own [Thread] and reports back on the UI thread.
 */
class KeylessActivity : AppCompatActivity() {

    private var busy = false

    /** The last action's outcome, shown under the state until the next action. */
    private var note: String? = null
    private var noteIsError = false

    /** Why the last battery read failed, shown in its row until the next read. */
    private var batteryNote: String? = null
    private var readingBattery = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_keyless)
        val dock = findViewById<View>(R.id.key_dock)
        val dockBottom = dock.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.keyless_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            // The dock's surface runs to the screen's edge; its buttons stay above the bar.
            v.setPadding(b.left, b.top, b.right, 0)
            dock.setPadding(dock.paddingLeft, dock.paddingTop, dock.paddingRight, dockBottom + b.bottom)
            insets
        }

        findViewById<View>(R.id.btn_pairing).setOnClickListener { openPairing() }
        findViewById<View>(R.id.row_settings).setOnClickListener {
            if (!needsPairing()) startActivity(Intent(this, KeylessSettingsActivity::class.java))
        }
        findViewById<View>(R.id.row_battery).setOnClickListener { if (!needsPairing()) battery() }

        // Locking is the safe direction, so it goes straight through; the rest ask first.
        findViewById<View>(R.id.btn_lock).setOnClickListener { if (!needsPairing()) act(PkeCommand.Action.LOCK) }
        findViewById<View>(R.id.btn_unlock).setOnClickListener { if (!needsPairing()) confirm(PkeCommand.Action.UNLOCK) }
        findViewById<View>(R.id.btn_seat).setOnClickListener { if (!needsPairing()) confirm(PkeCommand.Action.SEAT) }
        findViewById<View>(R.id.btn_tank).setOnClickListener { if (!needsPairing()) confirm(PkeCommand.Action.TANK) }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun paired(): Boolean =
        PkeBattery.code(this).length >= 8 && PkeCommand.hexToBytes(PkeCommand.mcu(this))?.size == 16

    private fun openPairing() = startActivity(Intent(this, KeylessPairingActivity::class.java))

    /** Nothing here works before pairing, so every control leads there until it is done. */
    private fun needsPairing(): Boolean {
        if (paired()) return false
        openPairing()
        return true
    }

    /** One short question before the phone opens anything on the bike. */
    private fun confirm(action: PkeCommand.Action) {
        if (busy) return
        val (title, ok) = when (action) {
            PkeCommand.Action.UNLOCK -> R.string.key_ask_unlock to R.string.key_do_unlock
            PkeCommand.Action.SEAT -> R.string.key_ask_seat to R.string.key_do_seat
            PkeCommand.Action.TANK -> R.string.key_ask_tank to R.string.key_do_tank
            PkeCommand.Action.LOCK -> return act(action)
        }
        val sheet = BottomSheetDialog(this)
        val v = layoutInflater.inflate(R.layout.sheet_key_confirm, null)
        v.findViewById<TextView>(R.id.sheet_title).setText(title)
        v.findViewById<TextView>(R.id.sheet_ok).apply {
            setText(ok)
            setOnClickListener { sheet.dismiss(); act(action) }
        }
        v.findViewById<View>(R.id.sheet_cancel).setOnClickListener { sheet.dismiss() }
        sheet.setContentView(v)
        // The sheet draws its own rounded surface; the library's container stays out of the way.
        (v.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }

    private fun act(action: PkeCommand.Action) {
        if (busy) return
        busy = true
        note = null
        render()
        Thread({
            val r = PkeCommand.send(this, action)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                noteIsError = !r.ok
                note = when {
                    !r.ok -> keyFailureText(r.failure)
                    action == PkeCommand.Action.TANK -> getString(R.string.key_done_tank)
                    action == PkeCommand.Action.SEAT -> getString(R.string.key_done_seat)
                    // Lock and unlock show in the state itself: the command saved a fresh reading.
                    else -> null
                }
                render()
            }
        }, "pke-action").start()
    }

    private fun battery() {
        if (busy) return
        busy = true
        readingBattery = true
        batteryNote = null
        render()
        Thread({
            val r = PkeBattery.read(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                readingBattery = false
                batteryNote = r.failure?.let { batteryFailureText(it) }
                render()
            }
        }, "pke-read").start()
    }

    /** Paints the whole screen from what is stored and what is going on right now. */
    private fun render() {
        val last = PkeBattery.last(this)
        val isPaired = paired()
        val state = findViewById<TextView>(R.id.tv_key_state)
        val status = findViewById<TextView>(R.id.tv_key_status)
        val icon = findViewById<ImageView>(R.id.iv_key_state)

        when {
            !isPaired -> { icon.setImageResource(R.drawable.ic_z_key); state.setText(R.string.key_not_paired) }
            last?.locked == true -> { icon.setImageResource(R.drawable.ic_z_lock); state.setText(R.string.key_state_locked) }
            last?.locked == false -> { icon.setImageResource(R.drawable.ic_z_unlock); state.setText(R.string.key_state_unlocked) }
            else -> { icon.setImageResource(R.drawable.ic_z_key); state.setText(R.string.key_state_unknown) }
        }
        val failed = note != null && noteIsError && !busy
        status.setTextColor(ContextCompat.getColor(this, if (failed) R.color.status_error else R.color.text_secondary))
        status.text = when {
            !isPaired -> getString(R.string.key_not_paired_sub)
            busy && !readingBattery -> getString(R.string.key_working)
            note != null -> note
            last != null -> getString(R.string.key_last_read, timeOf(last.atMs))
            else -> getString(R.string.key_state_unknown_sub)
        }

        renderBattery(last)

        val dock = findViewById<View>(R.id.key_dock)
        dock.alpha = if (busy) 0.5f else 1f
        for (id in intArrayOf(R.id.btn_lock, R.id.btn_unlock, R.id.btn_seat, R.id.btn_tank, R.id.row_battery)) {
            findViewById<View>(id).isEnabled = !busy
        }
    }

    private fun renderBattery(r: PkeBattery.Reading?) {
        val title = findViewById<TextView>(R.id.tv_battery_title)
        val sub = findViewById<TextView>(R.id.tv_battery)
        val tag = findViewById<TextView>(R.id.tv_battery_tag)
        val volts = r?.volts
        val low = volts != null && volts < 12.0f

        title.text = if (volts != null) getString(R.string.key_batt_volts, "%.1f".format(volts)) else getString(R.string.pke_title)
        tag.visibility = if (volts != null) View.VISIBLE else View.GONE
        tag.setText(if (low) R.string.key_batt_low else R.string.key_batt_ok)
        tag.setTextColor(ContextCompat.getColor(this, if (low) R.color.status_busy else R.color.status_live))

        val failed = batteryNote != null && !readingBattery
        sub.setTextColor(ContextCompat.getColor(this, if (failed) R.color.status_error else R.color.text_secondary))
        sub.text = when {
            readingBattery -> getString(R.string.pke_reading)
            batteryNote != null -> batteryNote
            low -> getString(R.string.key_batt_low_hint)
            volts != null -> getString(R.string.key_batt_tap)
            r != null -> getString(R.string.pke_no_volts)
            else -> getString(R.string.key_batt_tap_first)
        }
    }

    private fun timeOf(atMs: Long): String =
        android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(atMs))

    /** One readable line per [PkeCommand.Failure]. */
    private fun keyFailureText(f: PkeCommand.Failure?): String = when (f) {
        PkeCommand.Failure.NO_CODE -> getString(R.string.pke_fail_no_code)
        PkeCommand.Failure.NO_MCU -> getString(R.string.key_no_mcu)
        PkeCommand.Failure.NO_PERMISSION -> getString(R.string.pke_need_nearby)
        PkeCommand.Failure.BLUETOOTH_OFF -> getString(R.string.pke_bt_off)
        PkeCommand.Failure.NOT_FOUND -> getString(R.string.pke_fail_not_found)
        PkeCommand.Failure.NO_LINK -> getString(R.string.pke_fail_not_found)
        PkeCommand.Failure.NO_CHALLENGE -> getString(R.string.key_no_challenge)
        PkeCommand.Failure.NO_TOKEN -> getString(R.string.key_mcu_invalid)
        PkeCommand.Failure.NO_ACK -> getString(R.string.key_no_ack)
        PkeCommand.Failure.REFUSED -> getString(R.string.key_refused)
        null -> ""
    }

    /** One readable line per [PkeBattery.Failure]. */
    private fun batteryFailureText(f: PkeBattery.Failure?): String = when (f) {
        PkeBattery.Failure.NO_CODE -> getString(R.string.pke_fail_no_code)
        PkeBattery.Failure.NO_PERMISSION -> getString(R.string.pke_need_nearby)
        PkeBattery.Failure.BLUETOOTH_OFF -> getString(R.string.pke_bt_off)
        PkeBattery.Failure.NOT_FOUND -> getString(R.string.pke_fail_not_found)
        PkeBattery.Failure.NO_LINK -> getString(R.string.pke_fail_not_found)
        PkeBattery.Failure.NO_ANSWER -> getString(R.string.pke_fail_no_answer)
        null -> ""
    }
}
