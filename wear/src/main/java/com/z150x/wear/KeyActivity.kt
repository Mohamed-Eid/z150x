package com.z150x.wear

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.z150x.app.PkeBattery
import com.z150x.app.PkeCommand
import com.z150x.app.WatchKeyWire
import java.util.Locale

/**
 * The scooter key on the wrist: what the scooter last said (locked or not, battery), and the four
 * things the keyless box does. Lock is a tap; unlock, seat and fuel tank need a short hold. The
 * watch talks to the box itself over Bluetooth LE with the phone app's own key code, so the phone
 * can stay in a pocket — or at home.
 *
 * Until the phone has handed the key over, this screen says how to get it and asks the phone.
 */
class KeyActivity : Activity() {

    /** One conversation with the scooter, and the words around it. */
    private enum class Job(val action: PkeCommand.Action?, val working: Int, val done: Int, val failed: Int) {
        LOCK(PkeCommand.Action.LOCK, R.string.working_lock, R.string.done_lock, R.string.failed_lock),
        UNLOCK(PkeCommand.Action.UNLOCK, R.string.working_unlock, R.string.done_unlock, R.string.failed_unlock),
        SEAT(PkeCommand.Action.SEAT, R.string.working_seat, R.string.done_seat, R.string.failed_seat),
        TANK(PkeCommand.Action.TANK, R.string.working_tank, R.string.done_tank, R.string.failed_tank),
        READ(null, R.string.working_read, 0, R.string.failed_read),
    }

    private val ui = Handler(Looper.getMainLooper())
    private var busy = false
    private var looking = false
    private var waiting: Job? = null
    private var hintUntil = 0L

    /** Debug builds only: a fixed state to look at, with no scooter (see [debugExtras]). */
    private var demo: String? = null

    private val closeOverlay = Runnable { hideOverlay() }
    private val redraw = Runnable { if (!busy) render() }

    /** The answer to the Bluetooth question asked in [start]: carry on, or say what is missing. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != ASK_BLUETOOTH) return
        val job = waiting ?: return
        waiting = null
        if (missingPermissions().isEmpty()) start(job) else showFailed(job, permissionText(), autoClose = true)
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(WatchKey.localized(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (debugExtras(firstStart = savedInstanceState == null)) return
        setContentView(R.layout.activity_key)

        key(R.id.btn_lock, R.string.lock, R.drawable.ic_z_lock, R.color.surface_high, hold = false, stacked = true, Job.LOCK)
        key(R.id.btn_unlock, R.string.unlock, R.drawable.ic_z_unlock, R.color.brand, hold = true, stacked = true, Job.UNLOCK)
        key(R.id.btn_seat, R.string.seat, R.drawable.ic_z_seat, R.color.surface, hold = true, stacked = false, Job.SEAT)
        key(R.id.btn_fuel, R.string.fuel, R.drawable.ic_z_fuel, R.color.surface, hold = true, stacked = false, Job.TANK)
        findViewById<View>(R.id.status).setOnClickListener { start(Job.READ) }
        findViewById<View>(R.id.setup_retry).setOnClickListener { lookForKey() }
        render()
    }

    override fun onStart() {
        super.onStart()
        WatchKey.listener = { ui.post(redraw) }
        if (demo == null && !isFinishing) {
            render()
            if (!WatchKey.paired(this)) lookForKey()
        }
    }

    override fun onStop() {
        WatchKey.listener = null
        super.onStop()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun key(id: Int, label: Int, icon: Int, fill: Int, hold: Boolean, stacked: Boolean, job: Job) {
        findViewById<HoldButton>(id).apply {
            this.label = getString(label)
            this.icon = ContextCompat.getDrawable(context, icon)
            fillColor = ContextCompat.getColor(context, fill)
            contentColor = ContextCompat.getColor(context, R.color.text_primary)
            this.hold = hold
            this.stacked = stacked
            onFire = { start(job) }
            onTooShort = { showHoldHint() }
        }
    }

    // ── what is on screen

    private fun render() {
        demo?.let { return renderDemo(it) }
        val paired = WatchKey.paired(this)
        findViewById<View>(R.id.face).visibility = if (paired) View.VISIBLE else View.GONE
        findViewById<View>(R.id.setup).visibility = if (paired) View.GONE else View.VISIBLE
        if (paired) drawState(PkeBattery.last(this))
    }

    private fun drawState(reading: PkeBattery.Reading?) {
        val locked = reading?.locked
        val state = getString(when (locked) {
            true -> R.string.state_locked
            false -> R.string.state_unlocked
            null -> R.string.state_unknown
        })
        findViewById<TextView>(R.id.state_text).text = state
        findViewById<ImageView>(R.id.state_icon).apply {
            setImageResource(when (locked) {
                true -> R.drawable.ic_z_lock
                false -> R.drawable.ic_z_unlock
                null -> R.drawable.ic_z_key
            })
            // An unlocked scooter is the state worth a second look.
            imageTintList = ColorStateList.valueOf(color(if (locked == false) R.color.brand else R.color.text_primary))
        }
        val volts = reading?.volts
        val sub = findViewById<TextView>(R.id.state_sub)
        if (volts == null || SystemClock.uptimeMillis() < hintUntil) {
            sub.setText(R.string.hint_hold)
            sub.setTextColor(color(R.color.text_secondary))
        } else {
            sub.text = getString(R.string.volts, "%.1f".format(Locale.US, volts))
            sub.setTextColor(color(if (volts < LOW_VOLTS) R.color.status_busy else R.color.text_secondary))
        }
        findViewById<View>(R.id.status).contentDescription = "$state. ${sub.text}. ${getString(R.string.state_read_again)}"
    }

    /** A hold key was only tapped: say what it wants, where the battery reading normally sits. */
    private fun showHoldHint() {
        hintUntil = SystemClock.uptimeMillis() + HINT_MS
        findViewById<View>(R.id.face).performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        render()
        ui.removeCallbacks(redraw)
        ui.postDelayed(redraw, HINT_MS + 50)
    }

    // ── talking to the scooter

    private fun missingPermissions(): List<String> {
        val wanted = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return wanted.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun permissionText(): Int =
        if (Build.VERSION.SDK_INT >= 31) R.string.fail_permission else R.string.fail_permission_location

    private fun start(job: Job) {
        if (busy || demo != null) return
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            waiting = job
            requestPermissions(missing.toTypedArray(), ASK_BLUETOOTH)
            return
        }
        busy = true
        showWorking(job)
        val app = applicationContext
        Thread({
            val failure: Int? = if (job.action != null) {
                val r = PkeCommand.send(app, job.action)
                if (r.ok) null else text(r.failure)
            } else {
                val r = PkeBattery.read(app)
                if (r.reading != null) null else text(r.failure)
            }
            ui.post {
                busy = false
                if (isFinishing || isDestroyed) return@post
                if (failure == null) showDone(job, autoClose = true) else showFailed(job, failure, autoClose = true)
            }
        }, "pke-watch").start()
    }

    private fun text(f: PkeCommand.Failure?): Int = when (f) {
        PkeCommand.Failure.NO_CODE, PkeCommand.Failure.NO_MCU -> R.string.fail_no_key
        PkeCommand.Failure.NO_PERMISSION -> permissionText()
        PkeCommand.Failure.BLUETOOTH_OFF -> R.string.fail_bt_off
        PkeCommand.Failure.NOT_FOUND -> R.string.fail_not_found
        PkeCommand.Failure.NO_LINK -> R.string.fail_no_link
        PkeCommand.Failure.BLOCKED -> R.string.fail_blocked
        PkeCommand.Failure.NO_TOKEN -> R.string.fail_codes
        PkeCommand.Failure.REFUSED -> R.string.fail_refused
        PkeCommand.Failure.NO_CHALLENGE, PkeCommand.Failure.NO_ACK, null -> R.string.fail_no_answer
    }

    private fun text(f: PkeBattery.Failure?): Int = when (f) {
        PkeBattery.Failure.NO_CODE -> R.string.fail_no_key
        PkeBattery.Failure.NO_PERMISSION -> permissionText()
        PkeBattery.Failure.BLUETOOTH_OFF -> R.string.fail_bt_off
        PkeBattery.Failure.NOT_FOUND -> R.string.fail_not_found
        PkeBattery.Failure.NO_LINK -> R.string.fail_no_link
        PkeBattery.Failure.BLOCKED -> R.string.fail_blocked
        PkeBattery.Failure.NO_ANSWER, null -> R.string.fail_no_answer
    }

    // ── the sheet over the key: working, done, failed

    private fun overlay(title: Int, body: Int?, icon: Int?, tint: Int) {
        ui.removeCallbacks(closeOverlay)
        findViewById<View>(R.id.overlay).apply {
            visibility = View.VISIBLE
            setOnClickListener(null)
            isClickable = true // keeps a touch from reaching the keys underneath
        }
        findViewById<View>(R.id.overlay_busy).visibility = if (icon == null) View.VISIBLE else View.GONE
        findViewById<ImageView>(R.id.overlay_icon).apply {
            visibility = if (icon == null) View.GONE else View.VISIBLE
            if (icon != null) {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(color(tint))
            }
        }
        findViewById<TextView>(R.id.overlay_title).setText(title)
        findViewById<TextView>(R.id.overlay_body).apply {
            visibility = if (body == null) View.GONE else View.VISIBLE
            if (body != null) setText(body)
        }
    }

    private fun showWorking(job: Job) {
        // The screen stays on for the few seconds the scooter takes to answer.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        overlay(job.working, R.string.working_body, null, R.color.brand)
    }

    private fun showDone(job: Job, autoClose: Boolean) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // A reading has nothing to announce: the state it fetched is the answer.
        if (job == Job.READ) return hideOverlay()
        overlay(job.done, null, R.drawable.ic_z_check, R.color.status_live)
        findViewById<View>(R.id.overlay).performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (autoClose) ui.postDelayed(closeOverlay, DONE_MS)
    }

    private fun showFailed(job: Job, reason: Int, autoClose: Boolean) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        overlay(job.failed, reason, R.drawable.ic_z_alert, R.color.status_error)
        findViewById<View>(R.id.overlay).apply {
            performHapticFeedback(HapticFeedbackConstants.REJECT)
            setOnClickListener { hideOverlay() }
        }
        if (autoClose) ui.postDelayed(closeOverlay, FAILED_MS)
    }

    private fun hideOverlay() {
        ui.removeCallbacks(closeOverlay)
        findViewById<View>(R.id.overlay).visibility = View.GONE
        render()
    }

    // ── before the key has arrived

    private fun lookForKey() {
        if (looking || demo != null) return
        looking = true
        val status = findViewById<TextView>(R.id.setup_status)
        status.setText(R.string.setup_waiting)
        val app = applicationContext
        Thread({
            val asked = WatchKey.fetch(app)
            ui.post {
                looking = false
                if (isFinishing || isDestroyed) return@post
                when (asked) {
                    WatchKey.Asked.HAVE_KEY -> render()
                    WatchKey.Asked.WAITING -> status.setText(R.string.setup_waiting)
                    WatchKey.Asked.NO_PHONE -> status.setText(R.string.setup_no_phone)
                    WatchKey.Asked.UNAVAILABLE -> status.setText(R.string.setup_unavailable)
                }
            }
        }, "watch-key").start()
    }

    // ── debug builds only: states to look at without a scooter, and a key without a phone

    /**
     * `adb shell "am start -n com.z150x.app/com.z150x.wear.KeyActivity …"` (the whole command in
     * double quotes, the QR text in single ones: it is full of semicolons) with any of:
     *  - `--es demo setup|locked|unlocked|holding|working|done|failed` — that screen, nothing sent;
     *  - `--es lang ar|en` — the app's language, as the phone would set it;
     *  - `--es bind '<the scooter's bind QR text>' [--es psw <Bluetooth password>]` — stores a key
     *    without the phone app, to try the watch against a real scooter;
     *  - `--ez forget true` — removes the key.
     * A release build ignores every one of them. True when the screen is being restarted.
     */
    private fun debugExtras(firstStart: Boolean): Boolean {
        if (!BuildConfig.DEBUG) return false
        demo = intent.getStringExtra("demo")
        // Each command acts once: Android hands the same intent back when it restores this screen
        // or reopens it from the recent apps, and a remembered "forget" must not wipe the key again.
        if (!firstStart || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        if (intent.getBooleanExtra("forget", false)) WatchKey.forget(this)
        intent.getStringExtra("bind")?.let { PkeCommand.bindQr(it) }?.let {
            WatchKey.accept(this, WatchKeyWire.Key(it.pke, it.mcu, intent.getStringExtra("psw").orEmpty(), WatchKey.lang(this)))
        }
        val lang = intent.getStringExtra("lang") ?: return false
        if (lang == WatchKey.lang(this)) return false
        WatchKey.setLang(this, lang)
        finish()
        startActivity(intent)
        return true
    }

    private fun renderDemo(state: String) {
        val setup = state == "setup"
        findViewById<View>(R.id.face).visibility = if (setup) View.GONE else View.VISIBLE
        findViewById<View>(R.id.setup).visibility = if (setup) View.VISIBLE else View.GONE
        if (setup) {
            findViewById<TextView>(R.id.setup_status).setText(R.string.setup_waiting)
            return
        }
        val now = System.currentTimeMillis()
        drawState(if (state == "unlocked") PkeBattery.Reading(12.4f, false, now) else PkeBattery.Reading(12.6f, true, now))
        when (state) {
            "holding" -> findViewById<HoldButton>(R.id.btn_unlock).preview = 0.62f
            "working" -> overlay(Job.UNLOCK.working, R.string.working_body, null, R.color.brand)
            "done" -> showDone(Job.UNLOCK, autoClose = false)
            "failed" -> showFailed(Job.UNLOCK, R.string.fail_not_found, autoClose = false)
        }
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private companion object {
        /** Below this the 12 V battery wants attention (the phone app's own line). */
        const val LOW_VOLTS = 11.8f
        const val HINT_MS = 2_500L
        const val DONE_MS = 1_400L
        const val FAILED_MS = 8_000L
        const val ASK_BLUETOOTH = 1
    }
}
