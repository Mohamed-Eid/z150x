package com.z150x.app

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * The five settings kept in the bike's keyless box ([PkeParams]): key detection mode, idle
 * power-off, emergency-brake flash, seat double-click and the parking-brake alarm. They are read
 * from the bike when the screen opens; the rider changes what they like and nothing is written
 * until Apply, with the bar at the bottom counting what is still only on the phone.
 *
 * Reading and writing are blocking BLE, so each runs on its own [Thread].
 */
class KeylessSettingsActivity : AppCompatActivity() {

    /** String resource of the BLE work in progress, 0 when idle. */
    private var working = 0

    /** What the box is known to hold: the last successful read or apply; null until then. */
    private var known: PkeParams.Params? = null

    /** Set by "reset to factory": the form then holds values worth writing even without a read. */
    private var armed = false

    private var mode = -1
    private var failure: String? = null
    private var justSaved = false
    private var painting = false

    private lateinit var seek: SeekBar
    private lateinit var swEss: MaterialSwitch
    private lateinit var swSeat: MaterialSwitch
    private lateinit var swBrake: MaterialSwitch

    private val busy get() = working != 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_keyless_settings)
        val bar = findViewById<View>(R.id.key_apply_bar)
        val barBottom = bar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.key_settings_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            // The bar's surface runs to the screen's edge; its button stays above the system bar.
            v.setPadding(b.left, b.top, b.right, 0)
            bar.setPadding(bar.paddingLeft, bar.paddingTop, bar.paddingRight, barBottom + b.bottom)
            insets
        }

        seek = findViewById(R.id.seek_idle)
        swEss = findViewById(R.id.sw_ess)
        swSeat = findViewById(R.id.sw_dblseat)
        swBrake = findViewById(R.id.sw_brake)

        for ((id, m) in MODES) findViewById<View>(id).setOnClickListener { mode = m; edited() }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) = edited()
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        findViewById<View>(R.id.btn_idle_minus).setOnClickListener { seek.progress = (seek.progress - 1).coerceAtLeast(0) }
        findViewById<View>(R.id.btn_idle_plus).setOnClickListener { seek.progress = (seek.progress + 1).coerceAtMost(seek.max) }

        // The whole card is the switch's touch target; the switch itself only shows the state.
        for ((row, sw) in listOf(R.id.row_ess to swEss, R.id.row_dblseat to swSeat, R.id.row_brake to swBrake)) {
            findViewById<View>(row).setOnClickListener { sw.isChecked = !sw.isChecked }
            sw.setOnCheckedChangeListener { _, _ -> edited() }
        }

        findViewById<View>(R.id.btn_defaults).setOnClickListener {
            // Paints the factory defaults on the screen only — nothing is written until Apply.
            armed = true
            justSaved = false
            paint(PkeParams.FACTORY_DEFAULTS)
        }
        findViewById<View>(R.id.btn_settings_reload).setOnClickListener { readSettings() }
        findViewById<View>(R.id.btn_apply).setOnClickListener { applySettings() }

        // Until the bike answers: the official defaults for time and warnings, no mode picked.
        paint(PkeParams.Params(-1, PkeParams.FACTORY_DEFAULTS.idleOffMin, essAlarm = true, dblClickSeat = true, brakeAlarm = true))
        readSettings()
    }

    private fun current() = PkeParams.Params(mode, seek.progress + 1, swEss.isChecked, swSeat.isChecked, swBrake.isChecked)

    /** A control moved under the rider's hand (not while [paint] is setting them). */
    private fun edited() {
        if (painting) return
        justSaved = false
        refresh()
    }

    /** Puts [p] on the controls without counting it as the rider's edit. */
    private fun paint(p: PkeParams.Params) {
        painting = true
        mode = p.mode
        seek.progress = (p.idleOffMin - 1).coerceIn(0, seek.max)
        swEss.isChecked = p.essAlarm
        swSeat.isChecked = p.dblClickSeat
        swBrake.isChecked = p.brakeAlarm
        painting = false
        refresh()
    }

    /** Reads what the box currently holds. */
    private fun readSettings() {
        if (busy) return
        working = R.string.key_settings_reading
        failure = null
        justSaved = false
        refresh()
        Thread({
            val r = PkeParams.read(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                working = 0
                val p = r.params
                known = p
                armed = false
                if (p == null) {
                    failure = settingsFailureText(r.failure)
                    refresh()
                } else {
                    paint(p)
                }
            }
        }, "pke-settings-read").start()
    }

    private fun applySettings() {
        val next = current()
        if (busy || !canApply(next)) return
        working = R.string.key_settings_applying
        failure = null
        refresh()
        Thread({
            val r = PkeParams.apply(this, next)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                working = 0
                if (r.ok) {
                    known = next
                    armed = false
                    justSaved = true
                } else {
                    failure = settingsFailureText(r.failure)
                }
                refresh()
            }
        }, "pke-settings-apply").start()
    }

    /** Writable when it differs from what the bike holds — or, with no read, after a factory reset. */
    private fun canApply(p: PkeParams.Params): Boolean = p.valid && (known?.let { p != it } ?: armed)

    /** How many of the five settings differ from what the bike is known to hold. */
    private fun pending(p: PkeParams.Params): Int {
        val k = known ?: return 0
        return listOf(p.mode != k.mode, p.idleOffMin != k.idleOffMin, p.essAlarm != k.essAlarm,
            p.dblClickSeat != k.dblClickSeat, p.brakeAlarm != k.brakeAlarm).count { it }
    }

    /** Repaints everything that depends on the controls and on what is going on. */
    private fun refresh() {
        val p = current()
        val minutes = resources.getQuantityString(R.plurals.key_minutes, p.idleOffMin, p.idleOffMin)

        for ((id, m) in MODES) findViewById<View>(id).isSelected = m == mode
        findViewById<TextView>(R.id.tv_idle_label).text = minutes
        // The two modes that wait for the idle time say how long that is right now.
        findViewById<TextView>(R.id.tv_mode1_desc).text = getString(R.string.key_mode1_desc, minutes)
        findViewById<TextView>(R.id.tv_mode2_desc).text = getString(R.string.key_mode2_desc, minutes)
        safetyNote(R.id.tv_ess_note, p.essAlarm, R.string.key_ess_off_note)
        safetyNote(R.id.tv_brake_note, p.brakeAlarm, R.string.key_brake_off_note)

        findViewById<View>(R.id.key_settings_body).alpha = if (busy) 0.5f else 1f
        for (id in CONTROLS) findViewById<View>(id).isEnabled = !busy

        val status = findViewById<TextView>(R.id.tv_settings_status)
        val sub = findViewById<View>(R.id.tv_settings_sub)
        val dot = when {
            busy -> R.color.status_busy
            failure != null -> R.color.status_error
            known != null -> R.color.status_live
            else -> R.color.status_idle
        }
        findViewById<View>(R.id.v_settings_dot).backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, dot))
        status.text = when {
            busy -> getString(working)
            failure != null -> failure
            justSaved -> getString(R.string.key_settings_saved)
            known != null -> getString(R.string.key_settings_now)
            else -> getString(R.string.key_apply_need_read)
        }
        sub.visibility = if (!busy && failure == null && known != null) View.VISIBLE else View.GONE

        val changes = pending(p)
        findViewById<View>(R.id.btn_apply).isEnabled = !busy && canApply(p)
        findViewById<TextView>(R.id.tv_apply_note).text = when {
            busy -> getString(working)
            known == null && armed -> getString(R.string.key_apply_blind)
            known == null -> getString(R.string.key_apply_need_read)
            changes > 0 -> resources.getQuantityString(R.plurals.key_changes_pending, changes, changes)
            else -> getString(R.string.key_apply_none)
        }
    }

    /** Both warnings are riding-safety features: say so while on, and what is lost while off. */
    private fun safetyNote(id: Int, on: Boolean, offText: Int) {
        findViewById<TextView>(id).apply {
            setText(if (on) R.string.key_safety_keep_on else offText)
            setTextColor(ContextCompat.getColor(context, if (on) R.color.text_secondary else R.color.status_busy))
        }
    }

    private fun settingsFailureText(f: PkeParams.Failure?): String = when (f) {
        PkeParams.Failure.NO_CODE -> getString(R.string.pke_fail_no_code)
        PkeParams.Failure.NO_PERMISSION -> getString(R.string.pke_need_nearby)
        PkeParams.Failure.BLUETOOTH_OFF -> getString(R.string.pke_bt_off)
        PkeParams.Failure.NOT_FOUND -> getString(R.string.key_settings_read_fail)
        PkeParams.Failure.NO_LINK -> getString(R.string.key_settings_read_fail)
        PkeParams.Failure.BLOCKED -> getString(R.string.pke_fail_blocked)
        PkeParams.Failure.NO_REPLY -> getString(R.string.key_settings_read_fail)
        PkeParams.Failure.BAD_VALUES -> getString(R.string.key_settings_refused)
        PkeParams.Failure.REFUSED -> getString(R.string.key_settings_refused)
        null -> ""
    }

    private companion object {
        val MODES = listOf(R.id.opt_mode0 to 0, R.id.opt_mode1 to 1, R.id.opt_mode2 to 2)
        val CONTROLS = intArrayOf(
            R.id.opt_mode0, R.id.opt_mode1, R.id.opt_mode2, R.id.seek_idle, R.id.btn_idle_minus, R.id.btn_idle_plus,
            R.id.row_ess, R.id.row_dblseat, R.id.row_brake, R.id.sw_ess, R.id.sw_dblseat, R.id.sw_brake,
            R.id.btn_defaults, R.id.btn_settings_reload,
        )
    }
}
