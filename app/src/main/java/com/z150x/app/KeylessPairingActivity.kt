package com.z150x.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Pairs the phone as the scooter's key. The rider scans the bike's bind QR (or types its two
 * codes), and the app then finds the Bluetooth password by itself: it tries none, then the one
 * the official app sets at bind time. Only a bike that refuses both asks for a password — with a
 * way forward for the rider who doesn't know it.
 */
class KeylessPairingActivity : AppCompatActivity() {

    @VisibleForTesting
    internal enum class Section { START, TRY, PASSWORD, DONE }

    private enum class Mark { WAIT, RUN, OK, NO, OFF }

    private var section = Section.START
    private var running = false

    /** What the rider typed for this trial; blank while the app is trying on its own. */
    private var typed = ""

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
        startTrial("")
    }

    /** Bluetooth is asked for here, when the test needs it — not on the app's first screen. */
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (KeyUi.missingBlePermissions(this).isEmpty()) runTrial() else trialFailed(PkeCommand.Failure.NO_PERMISSION)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_keyless_pairing)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.pairing_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS or androidx.core.view.WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        findViewById<EditText>(R.id.et_pke_code).setText(PkeBattery.code(this))
        findViewById<EditText>(R.id.et_mcu).setText(PkeCommand.mcu(this))

        // Already paired: say so, leave the codes in view, and offer the test again.
        val paired = KeyUi.paired(this)
        findViewById<View>(R.id.tv_paired).visibility = if (paired) View.VISIBLE else View.GONE
        findViewById<View>(R.id.paired_rows).visibility = if (paired) View.VISIBLE else View.GONE
        findViewById<View>(R.id.row_psw_info).visibility = if (paired) View.GONE else View.VISIBLE
        showManual(paired)

        findViewById<View>(R.id.btn_scan).setOnClickListener {
            try { scanLauncher.launch(Intent(this, QrScanActivity::class.java)) } catch (e: Exception) {
                Toast.makeText(this, R.string.key_wrong_qr, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.row_manual).setOnClickListener {
            showManual(findViewById<View>(R.id.manual_form).visibility != View.VISIBLE)
        }
        findViewById<View>(R.id.btn_save).setOnClickListener { if (saveCodes()) startTrial("") }
        findViewById<View>(R.id.row_retest).setOnClickListener { startTrial("") }
        findViewById<View>(R.id.row_change_psw).setOnClickListener { askPassword(refused = false, wrong = false) }

        findViewById<View>(R.id.btn_try_again).setOnClickListener { startTrial(typed) }
        findViewById<View>(R.id.btn_try_later).setOnClickListener {
            Toast.makeText(this, R.string.kp_later_done, Toast.LENGTH_LONG).show()
            finish()
        }
        findViewById<View>(R.id.btn_type_instead).setOnClickListener { if (!running) askPassword(refused = false, wrong = false) }

        val psw = findViewById<EditText>(R.id.et_psw)
        findViewById<View>(R.id.btn_psw_try).setOnClickListener { tryTyped() }
        psw.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { tryTyped(); true } else false
        }
        findViewById<View>(R.id.btn_psw_eye).setOnClickListener {
            val hidden = psw.transformationMethod is PasswordTransformationMethod
            psw.transformationMethod = if (hidden) null else PasswordTransformationMethod.getInstance()
            psw.setSelection(psw.text?.length ?: 0)
        }
        findViewById<View>(R.id.row_skip).setOnClickListener { finish() }

        val auth = findViewById<MaterialSwitch>(R.id.sw_auth)
        auth.isChecked = KeyUi.authBeforeUnlock(this)
        findViewById<View>(R.id.row_auth).setOnClickListener {
            auth.isChecked = !auth.isChecked
            KeyUi.setAuthBeforeUnlock(this, auth.isChecked)
        }
        findViewById<View>(R.id.btn_add_widget).setOnClickListener { addWidget() }
        findViewById<View>(R.id.btn_done).setOnClickListener { finish() }

        // Back steps out of the password and the test to the start; from start and done it leaves.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (section == Section.START || section == Section.DONE || running) finish() else show(Section.START)
            }
        })

        show(Section.START)
        if (paired && intent.getBooleanExtra(EXTRA_RETEST, false) && savedInstanceState == null) startTrial("")
    }

    private fun showManual(open: Boolean) {
        findViewById<View>(R.id.manual_form).visibility = if (open) View.VISIBLE else View.GONE
        // The chevron points down when there is more to open, up when it is open.
        findViewById<View>(R.id.iv_manual_chevron).rotation = if (open) -90f else 90f
    }

    /** Persist the typed codes; the MCU ID is normalised to the 32 hex chars the token needs. */
    private fun saveCodes(): Boolean {
        val pke = PkeBattery.cleanCode(findViewById<EditText>(R.id.et_pke_code).text?.toString())
        if (pke.length < 8) {
            Toast.makeText(this, R.string.pke_code_invalid, Toast.LENGTH_SHORT).show()
            return false
        }
        val mcu = findViewById<EditText>(R.id.et_mcu).text?.toString()?.trim()?.uppercase().orEmpty()
        if (PkeCommand.hexToBytes(mcu)?.size != 16) {
            Toast.makeText(this, R.string.key_mcu_invalid, Toast.LENGTH_SHORT).show()
            return false
        }
        PkeBattery.setCode(this, pke)
        PkeCommand.setMcu(this, mcu)
        hideKeyboard()
        return true
    }

    // ── the four faces of the screen

    @VisibleForTesting
    internal fun show(s: Section) {
        section = s
        findViewById<View>(R.id.sec_start).visibility = if (s == Section.START) View.VISIBLE else View.GONE
        findViewById<View>(R.id.sec_try).visibility = if (s == Section.TRY) View.VISIBLE else View.GONE
        findViewById<View>(R.id.sec_psw).visibility = if (s == Section.PASSWORD) View.VISIBLE else View.GONE
        findViewById<View>(R.id.sec_done).visibility = if (s == Section.DONE) View.VISIBLE else View.GONE
        findViewById<ScrollView>(R.id.pairing_scroll).scrollTo(0, 0)

        // Progress: what is behind the rider is green, where they stand is red.
        val at = when (s) { Section.START -> 0; Section.TRY, Section.PASSWORD -> 1; Section.DONE -> 3 }
        val bars = listOf(R.id.bar_scan to R.id.lbl_scan, R.id.bar_try to R.id.lbl_try, R.id.bar_done to R.id.lbl_done)
        bars.forEachIndexed { i, (bar, label) ->
            val color = when { i < at -> R.color.status_live; i == at -> R.color.brand_orange; else -> R.color.outline }
            findViewById<View>(bar).backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, color))
            findViewById<TextView>(label).setTextColor(
                ContextCompat.getColor(this, if (i <= at) R.color.text_primary else R.color.text_secondary)
            )
        }
    }

    private fun mark(rowId: Int, m: Mark, title: String, sub: String?) {
        val row = findViewById<View>(rowId)
        val icon = row.findViewById<ImageView>(R.id.step_mark)
        row.findViewById<View>(R.id.step_busy).visibility = if (m == Mark.RUN) View.VISIBLE else View.GONE
        icon.visibility = if (m == Mark.RUN) View.INVISIBLE else View.VISIBLE
        when (m) {
            Mark.OK -> {
                icon.setBackgroundResource(R.drawable.bg_z_mark_ok)
                icon.setImageResource(R.drawable.ic_z_check)
                icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
            }
            Mark.NO -> {
                icon.setBackgroundResource(R.drawable.bg_z_mark_off)
                icon.setImageResource(R.drawable.ic_z_close)
                icon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.text_secondary))
            }
            else -> {
                icon.setBackgroundResource(R.drawable.bg_z_mark_wait)
                icon.setImageDrawable(null)
            }
        }
        row.alpha = if (m == Mark.WAIT || m == Mark.OFF) 0.55f else 1f
        row.findViewById<TextView>(R.id.step_title).text = title
        row.findViewById<TextView>(R.id.step_sub).apply {
            text = sub.orEmpty()
            visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
    }

    private fun stageRow(stage: PkeCommand.TryStage): Int = when (stage) {
        PkeCommand.TryStage.FOUND -> R.id.step_found
        PkeCommand.TryStage.NO_PASSWORD -> R.id.step_none
        PkeCommand.TryStage.FACTORY_PASSWORD -> R.id.step_factory
        PkeCommand.TryStage.TYPED -> R.id.step_typed
    }

    private fun stageTitle(stage: PkeCommand.TryStage): String = getString(when (stage) {
        PkeCommand.TryStage.FOUND -> R.string.kp_row_found
        PkeCommand.TryStage.NO_PASSWORD -> R.string.kp_row_none
        PkeCommand.TryStage.FACTORY_PASSWORD -> R.string.kp_row_factory
        PkeCommand.TryStage.TYPED -> R.string.kp_row_typed
    })

    /** The checklist as it stands before anything has been tried. */
    private fun resetRows() {
        val code = PkeBattery.code(this)
        mark(R.id.step_codes, Mark.OK, getString(R.string.kp_row_codes), getString(R.string.kp_row_codes_sub, code.takeLast(4)))
        mark(R.id.step_found, Mark.WAIT, getString(R.string.kp_row_found), null)
        val auto = if (typed.isBlank()) Mark.WAIT else Mark.OFF
        mark(R.id.step_none, auto, getString(R.string.kp_row_none), null)
        mark(R.id.step_factory, auto, getString(R.string.kp_row_factory), getString(R.string.kp_row_factory_sub))
        mark(R.id.step_typed, Mark.WAIT, getString(R.string.kp_row_typed), if (typed.isBlank()) getString(R.string.kp_row_typed_sub) else null)
        note(getString(R.string.kp_safe_note), error = false)
        findViewById<View>(R.id.btn_try_again).visibility = View.GONE
        findViewById<View>(R.id.btn_try_later).visibility = View.GONE
        findViewById<View>(R.id.btn_type_instead).visibility = if (typed.isBlank()) View.VISIBLE else View.GONE
    }

    private fun note(text: String, error: Boolean) {
        findViewById<TextView>(R.id.tv_try_note).apply {
            this.text = text
            setTextColor(ContextCompat.getColor(context, if (error) R.color.status_error else R.color.text_secondary))
            setCompoundDrawablesRelativeWithIntrinsicBounds(if (error) 0 else R.drawable.ic_z_shield, 0, 0, 0)
        }
    }

    // ── the test

    private fun startTrial(password: String) {
        if (running) return
        typed = password
        hideKeyboard()
        resetRows()
        show(Section.TRY)
        val missing = KeyUi.missingBlePermissions(this)
        if (missing.isEmpty()) runTrial() else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun runTrial() {
        if (running) return
        running = true
        val password = typed
        Thread({
            val found = PkeCommand.findPassword(this, password) { stage, state ->
                runOnUiThread { if (!isFinishing && !isDestroyed) onStage(stage, state) }
            }
            runOnUiThread {
                running = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (found.failure) {
                    null -> done(found)
                    PkeCommand.Failure.REFUSED -> askPassword(refused = true, wrong = password.isNotBlank())
                    else -> trialFailed(found.failure)
                }
            }
        }, "pke-pairing").start()
    }

    private fun onStage(stage: PkeCommand.TryStage, state: PkeCommand.TryState) {
        val found = stage == PkeCommand.TryStage.FOUND
        when (state) {
            PkeCommand.TryState.RUNNING -> mark(stageRow(stage), Mark.RUN, stageTitle(stage), if (found) null else getString(R.string.kp_sub_trying))
            PkeCommand.TryState.OK -> mark(
                stageRow(stage), Mark.OK,
                if (found) getString(R.string.kp_row_found_ok) else stageTitle(stage),
                if (found) null else getString(R.string.kp_sub_worked),
            )
            PkeCommand.TryState.REFUSED -> mark(stageRow(stage), Mark.NO, stageTitle(stage), getString(R.string.kp_sub_refused))
        }
    }

    /** Anything but a refusal: the bike wasn't reached, so say why and offer the test again. */
    private fun trialFailed(f: PkeCommand.Failure) {
        show(Section.TRY)
        val text = when (f) {
            PkeCommand.Failure.NOT_FOUND, PkeCommand.Failure.NO_LINK -> getString(R.string.kp_fail_not_found)
            PkeCommand.Failure.NO_CHALLENGE, PkeCommand.Failure.NO_ACK -> getString(R.string.kp_fail_quiet)
            PkeCommand.Failure.NO_PERMISSION ->
                getString(if (android.os.Build.VERSION.SDK_INT >= 31) R.string.pke_need_nearby else R.string.kp_need_location)
            else -> KeyUi.failureText(this, f)
        }
        // Whatever was still spinning stops where it was.
        for (id in listOf(R.id.step_found, R.id.step_none, R.id.step_factory, R.id.step_typed)) {
            val row = findViewById<View>(id)
            if (row.findViewById<View>(R.id.step_busy).visibility == View.VISIBLE) {
                mark(id, Mark.WAIT, row.findViewById<TextView>(R.id.step_title).text.toString(), null)
            }
        }
        note(text, error = true)
        findViewById<View>(R.id.btn_try_again).visibility = View.VISIBLE
        findViewById<View>(R.id.btn_try_later).visibility = View.VISIBLE
        findViewById<View>(R.id.btn_type_instead).visibility = View.GONE
    }

    // ── the password, when the bike wants one

    /** [refused]: the automatic tries were turned down. [wrong]: so was the one just typed. */
    private fun askPassword(refused: Boolean, wrong: Boolean) {
        findViewById<TextView>(R.id.tv_psw_body).setText(
            if (refused && !wrong) R.string.kp_psw_body else R.string.kp_psw_body_typed
        )
        findViewById<TextView>(R.id.tv_psw_note).apply {
            setText(if (wrong) R.string.kp_psw_wrong else R.string.kp_psw_local)
            setTextColor(ContextCompat.getColor(context, if (wrong) R.color.status_error else R.color.text_secondary))
        }
        show(Section.PASSWORD)
    }

    private fun tryTyped() {
        val psw = findViewById<EditText>(R.id.et_psw).text?.toString()?.trim().orEmpty()
        if (psw.isEmpty()) {
            findViewById<EditText>(R.id.et_psw).requestFocus()
            return
        }
        startTrial(psw)
    }

    // ── done

    private fun done(found: PkeCommand.Found) {
        findViewById<TextView>(R.id.tv_done_sub).setText(when (found.stage) {
            PkeCommand.TryStage.NO_PASSWORD -> R.string.kp_done_none
            PkeCommand.TryStage.FACTORY_PASSWORD -> R.string.kp_done_factory
            else -> R.string.kp_done_typed
        })
        findViewById<TextView>(R.id.tv_stat_state).setText(when (found.locked) {
            true -> R.string.key_state_locked
            false -> R.string.key_state_unlocked
            null -> R.string.key_state_unknown
        })
        findViewById<TextView>(R.id.tv_stat_batt).text =
            found.volts?.let { getString(R.string.kp_stat_volts, "%.1f".format(java.util.Locale.US, it)) } ?: "—"
        findViewById<TextView>(R.id.tv_stat_code).text = PkeBattery.code(this).takeLast(4)
        KeyWidget.refresh(this)
        show(Section.DONE)
    }

    /** Asks the launcher to pin the key widget; where it can't, says where to find it. */
    private fun addWidget() {
        val manager = AppWidgetManager.getInstance(this)
        val ok = manager.isRequestPinAppWidgetSupported &&
            runCatching { manager.requestPinAppWidget(ComponentName(this, KeyWidget::class.java), null, null) }.getOrDefault(false)
        if (!ok) Toast.makeText(this, R.string.kp_opt_widget_manual, Toast.LENGTH_LONG).show()
    }

    private fun hideKeyboard() {
        val view = currentFocus ?: return
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    /** For the screen tests: one face of the screen, painted as it looks mid-flow, no bike needed. */
    @VisibleForTesting
    internal fun preview(s: Section) {
        typed = ""
        when (s) {
            Section.START -> show(s)
            Section.TRY -> {
                resetRows()
                onStage(PkeCommand.TryStage.FOUND, PkeCommand.TryState.OK)
                onStage(PkeCommand.TryStage.NO_PASSWORD, PkeCommand.TryState.REFUSED)
                onStage(PkeCommand.TryStage.FACTORY_PASSWORD, PkeCommand.TryState.RUNNING)
                show(s)
            }
            Section.PASSWORD -> askPassword(refused = true, wrong = false)
            Section.DONE -> done(PkeCommand.Found(null, PkeCommand.TryStage.FACTORY_PASSWORD, 12.9f, true))
        }
    }

    companion object {
        /** Open straight into the test (for a paired phone whose command was just refused). */
        const val EXTRA_RETEST = "retest"

        fun retest(ctx: android.content.Context): Intent =
            Intent(ctx, KeylessPairingActivity::class.java).putExtra(EXTRA_RETEST, true)
    }
}
