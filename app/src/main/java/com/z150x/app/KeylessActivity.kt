package com.z150x.app

import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/**
 * The bike's physical key over the Zontes keyless (PKE 3.0) box: pairing once with the bike's own
 * QR (or the PKE code, MCU ID and optional Bluetooth password from the official app), then
 * lock / unlock / fuel tank / seat via [PkeCommand] and the battery read-out via [PkeBattery] —
 * all blocking BLE, so every button runs on its own [Thread] and reports back on the UI thread.
 */
class KeylessActivity : AppCompatActivity() {

    private var busy = false
    private var selectedMode = -1
    private var loaded: PkeParams.Params? = null

    /** The bike's bind QR — the same one the official app scans to add the vehicle. */
    private val scanLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val raw = result.data?.getStringExtra(QrScanActivity.RESULT_QR)
        if (result.resultCode != RESULT_OK || raw == null) return@registerForActivityResult
        val b = PkeCommand.bindQr(raw)
        if (b == null) {
            Toast.makeText(this, R.string.key_wrong_qr, Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        findViewById<EditText>(R.id.et_pke_code)?.setText(b.pke)
        findViewById<EditText>(R.id.et_mcu)?.setText(b.mcu)
        PkeBattery.setCode(this, b.pke)
        PkeCommand.setMcu(this, b.mcu)
        Toast.makeText(this, R.string.key_saved, Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_keyless)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.keyless_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        findViewById<EditText>(R.id.et_pke_code)?.setText(PkeBattery.code(this))
        findViewById<EditText>(R.id.et_mcu)?.setText(PkeCommand.mcu(this))
        findViewById<EditText>(R.id.et_psw)?.setText(PkeCommand.psw(this))

        findViewById<MaterialButton>(R.id.btn_scan).setOnClickListener {
            try { scanLauncher.launch(Intent(this, QrScanActivity::class.java)) } catch (e: Exception) {
                Toast.makeText(this, R.string.key_wrong_qr, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<MaterialButton>(R.id.btn_save).setOnClickListener { save() }

        findViewById<MaterialButton>(R.id.btn_lock).setOnClickListener { act(PkeCommand.Action.LOCK) }
        findViewById<MaterialButton>(R.id.btn_unlock).setOnClickListener { act(PkeCommand.Action.UNLOCK) }
        findViewById<MaterialButton>(R.id.btn_tank).setOnClickListener { act(PkeCommand.Action.TANK) }
        findViewById<MaterialButton>(R.id.btn_seat).setOnClickListener { act(PkeCommand.Action.SEAT) }
        findViewById<MaterialButton>(R.id.btn_battery).setOnClickListener { battery() }

        // Vehicle settings: read what's in the box first, then let the rider change and apply.
        findViewById<MaterialButton>(R.id.btn_mode0).setOnClickListener { pickMode(0) }
        findViewById<MaterialButton>(R.id.btn_mode1).setOnClickListener { pickMode(1) }
        findViewById<MaterialButton>(R.id.btn_mode2).setOnClickListener { pickMode(2) }
        findViewById<android.widget.SeekBar>(R.id.seek_idle).setOnSeekBarChangeListener(
            object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    findViewById<TextView>(R.id.tv_idle_label)?.text = getString(R.string.key_idle_unit, progress + 1)
                }
                override fun onStartTrackingTouch(seek: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(seek: android.widget.SeekBar?) {}
            }
        )
        findViewById<MaterialButton>(R.id.btn_apply).setOnClickListener { applySettings() }
        findViewById<MaterialButton>(R.id.btn_defaults).setOnClickListener {
            // Paints the factory defaults on the card only — nothing is written until Apply.
            selectedMode = PkeParams.FACTORY_DEFAULTS.mode
            loaded = loaded ?: PkeParams.FACTORY_DEFAULTS
            renderSettings(PkeParams.FACTORY_DEFAULTS)
        }
        findViewById<MaterialButton>(R.id.btn_settings_reload).setOnClickListener { readSettings() }

        renderBattery(PkeBattery.last(this))
        renderSettings(loaded)
        readSettings()
    }

    /** Persist the pairing; the MCU ID is normalised to the 32 hex chars the token needs. */
    private fun save() {
        val pke = PkeBattery.cleanCode(findViewById<EditText>(R.id.et_pke_code).text?.toString())
        if (pke.length < 8) {
            Toast.makeText(this, R.string.pke_code_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        val mcu = findViewById<EditText>(R.id.et_mcu).text?.toString()?.trim()?.uppercase().orEmpty()
        if (PkeCommand.hexToBytes(mcu)?.size != 16) {
            Toast.makeText(this, R.string.key_mcu_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        val psw = findViewById<EditText>(R.id.et_psw).text?.toString()?.trim().orEmpty()
        PkeBattery.setCode(this, pke)
        PkeCommand.setMcu(this, mcu)
        PkeCommand.setPsw(this, psw)
        Toast.makeText(this, R.string.key_saved, Toast.LENGTH_SHORT).show()
    }

    private fun act(action: PkeCommand.Action) {
        if (busy) return
        busy = true
        setButtonsEnabled(false)
        findViewById<TextView>(R.id.tv_key_status)?.setText(R.string.key_working)
        Thread({
            val r = PkeCommand.send(this, action)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                setButtonsEnabled(true)
                findViewById<TextView>(R.id.tv_key_status)?.text = when {
                    r.ok -> getString(
                        when (action) {
                            PkeCommand.Action.LOCK -> R.string.pke_locked
                            PkeCommand.Action.UNLOCK -> R.string.pke_unlocked
                            PkeCommand.Action.TANK -> R.string.key_done_tank
                            PkeCommand.Action.SEAT -> R.string.key_done_seat
                        }
                    ) + (r.volts?.let { " · %.1f V".format(it) } ?: "")
                    else -> keyFailureText(r.failure)
                }
            }
        }, "pke-action").start()
    }

    private fun battery() {
        if (busy) return
        busy = true
        setButtonsEnabled(false)
        val out = findViewById<TextView>(R.id.tv_battery)
        out?.setText(R.string.pke_reading)
        Thread({
            val r = PkeBattery.read(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                setButtonsEnabled(true)
                renderBattery(r.reading ?: PkeBattery.last(this))
                if (r.failure != null) out?.text = batteryFailureText(r.failure)
            }
        }, "pke-read").start()
    }

    private fun setButtonsEnabled(on: Boolean) {
        for (id in intArrayOf(
            R.id.btn_lock, R.id.btn_unlock, R.id.btn_tank, R.id.btn_seat, R.id.btn_battery,
            R.id.btn_mode0, R.id.btn_mode1, R.id.btn_mode2, R.id.seek_idle,
            R.id.sw_ess, R.id.sw_dblseat, R.id.sw_brake, R.id.btn_apply, R.id.btn_defaults, R.id.btn_settings_reload,
        )) {
            findViewById<android.view.View>(id)?.isEnabled = on
        }
    }

    private fun renderBattery(r: PkeBattery.Reading?) {
        val out = findViewById<TextView>(R.id.tv_battery) ?: return
        if (r == null) { out.text = ""; return }
        val volts = r.volts
        val lines = mutableListOf<String>()
        if (volts != null) {
            lines += getString(R.string.pke_volts, "%.1f".format(volts))
            if (volts < 12.0f) lines += getString(R.string.pke_low)
        } else {
            lines += getString(R.string.pke_no_volts)
        }
        when (r.locked) {
            true -> lines += getString(R.string.pke_locked)
            false -> lines += getString(R.string.pke_unlocked)
            null -> {}
        }
        val at = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(r.atMs))
        out.text = getString(R.string.pke_result, lines.joinToString("\n"), at)
    }

    // ── vehicle settings (PkeParams)

    private fun pickMode(mode: Int) {
        selectedMode = mode
        highlightMode(mode)
    }

    /** Reads what the box currently holds; the card stays read-only until this succeeds. */
    private fun readSettings() {
        if (busy) return
        busy = true
        setButtonsEnabled(false)
        findViewById<TextView>(R.id.tv_settings_status)?.setText(R.string.key_settings_reading)
        Thread({
            val r = PkeParams.read(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                setButtonsEnabled(true)
                val p = r.params
                if (p == null) {
                    loaded = null
                    findViewById<TextView>(R.id.tv_settings_status)?.text = settingsFailureText(r.failure)
                } else {
                    selectedMode = p.mode
                    loaded = p
                    findViewById<TextView>(R.id.tv_settings_status)?.text = ""
                }
                renderSettings(loaded)
            }
        }, "pke-settings-read").start()
    }

    private fun applySettings() {
        if (busy) return
        val p = loaded ?: return
        val mode = selectedMode.takeIf { it in 0..2 } ?: p.mode
        val next = PkeParams.Params(
            mode,
            findViewById<android.widget.SeekBar>(R.id.seek_idle).progress + 1,
            findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.sw_ess).isChecked,
            findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.sw_dblseat).isChecked,
            findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.sw_brake).isChecked,
        )
        busy = true
        setButtonsEnabled(false)
        findViewById<TextView>(R.id.tv_settings_status)?.setText(R.string.key_settings_applying)
        Thread({
            val r = PkeParams.apply(this, next)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                setButtonsEnabled(true)
                val out = findViewById<TextView>(R.id.tv_settings_status) ?: return@runOnUiThread
                if (r.ok) {
                    loaded = next
                    out.setText(R.string.key_settings_saved)
                } else {
                    out.text = settingsFailureText(r.failure)
                }
            }
        }, "pke-settings-apply").start()
    }

    /** Paints the card from [p] (or leaves it inert and unselectable when null). */
    private fun renderSettings(p: PkeParams.Params?) {
        highlightMode(p?.mode ?: selectedMode)
        findViewById<android.widget.SeekBar>(R.id.seek_idle)?.progress = ((p?.idleOffMin ?: 15) - 1).coerceIn(0, 29)
        findViewById<TextView>(R.id.tv_idle_label)?.text = getString(R.string.key_idle_unit, (p?.idleOffMin ?: 15))
        findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.sw_ess)?.isChecked = p?.essAlarm ?: true
        findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.sw_dblseat)?.isChecked = p?.dblClickSeat ?: true
        findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.sw_brake)?.isChecked = p?.brakeAlarm ?: true
    }

    /** Paint the selected mode in brand color; the rest stay neutral tonal. */
    private fun highlightMode(selected: Int) {
        val onColor = androidx.core.content.ContextCompat.getColor(this, R.color.brand_orange)
        val onText = androidx.core.content.ContextCompat.getColor(this, R.color.on_brand)
        val offColor = androidx.core.content.ContextCompat.getColor(this, R.color.surface_high)
        val offText = androidx.core.content.ContextCompat.getColor(this, R.color.text_primary)
        for ((id, mode) in listOf(R.id.btn_mode0 to 0, R.id.btn_mode1 to 1, R.id.btn_mode2 to 2)) {
            val btn = findViewById<MaterialButton>(id) ?: continue
            val on = mode == selected
            btn.backgroundTintList = android.content.res.ColorStateList.valueOf(if (on) onColor else offColor)
            btn.setTextColor(if (on) onText else offText)
        }
    }

    private fun settingsFailureText(f: PkeParams.Failure?): String = when (f) {
        PkeParams.Failure.NO_CODE -> getString(R.string.pke_fail_no_code)
        PkeParams.Failure.NO_PERMISSION -> getString(R.string.pke_need_nearby)
        PkeParams.Failure.BLUETOOTH_OFF -> getString(R.string.pke_bt_off)
        PkeParams.Failure.NOT_FOUND -> getString(R.string.key_settings_read_fail)
        PkeParams.Failure.NO_LINK -> getString(R.string.key_settings_read_fail)
        PkeParams.Failure.NO_REPLY -> getString(R.string.key_settings_read_fail)
        PkeParams.Failure.BAD_VALUES -> getString(R.string.key_settings_refused)
        PkeParams.Failure.REFUSED -> getString(R.string.key_settings_refused)
        null -> ""
    }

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
