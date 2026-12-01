package com.z150x.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat

/**
 * Pairs the phone as the scooter's key, once: scanning the bike's own bind QR fills everything
 * in; the PKE code, MCU ID and optional Bluetooth password from the official app can be typed
 * instead. Either way the screen closes on success and the rider is back at [KeylessActivity].
 */
class KeylessPairingActivity : AppCompatActivity() {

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
        PkeBattery.setCode(this, b.pke)
        PkeCommand.setMcu(this, b.mcu)
        Toast.makeText(this, R.string.key_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_keyless_pairing)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.pairing_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        val pke = PkeBattery.code(this)
        val mcu = PkeCommand.mcu(this)
        findViewById<EditText>(R.id.et_pke_code).setText(pke)
        findViewById<EditText>(R.id.et_mcu).setText(mcu)
        findViewById<EditText>(R.id.et_psw).setText(PkeCommand.psw(this))

        // Already paired: say so, and leave the codes in view for whoever came to change them.
        val paired = pke.length >= 8 && PkeCommand.hexToBytes(mcu)?.size == 16
        findViewById<View>(R.id.tv_paired).visibility = if (paired) View.VISIBLE else View.GONE
        showManual(paired)

        findViewById<View>(R.id.btn_scan).setOnClickListener {
            try { scanLauncher.launch(Intent(this, QrScanActivity::class.java)) } catch (e: Exception) {
                Toast.makeText(this, R.string.key_wrong_qr, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.row_manual).setOnClickListener {
            showManual(findViewById<View>(R.id.manual_form).visibility != View.VISIBLE)
        }
        findViewById<View>(R.id.btn_save).setOnClickListener { save() }
    }

    private fun showManual(open: Boolean) {
        findViewById<View>(R.id.manual_form).visibility = if (open) View.VISIBLE else View.GONE
        // The chevron points down when there is more to open, up when it is open.
        findViewById<View>(R.id.iv_manual_chevron).rotation = if (open) -90f else 90f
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
        finish()
    }
}
