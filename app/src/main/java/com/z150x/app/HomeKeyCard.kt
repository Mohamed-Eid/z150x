package com.z150x.app

import android.content.Intent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * The scooter key on Home. Unlocking is a slide (deliberate, so no question is asked), locking
 * is one tap, the seat and the fuel cap ask first. A phone that isn't the key yet sees one
 * invitation to pair instead. Create it in onCreate: it registers a permission request.
 */
internal class HomeKeyCard(private val activity: AppCompatActivity, private val card: View) {

    private var busy = false
    private var note: String? = null
    private var noteIsError = false

    /** The last command was refused: the note then leads to the pairing test. */
    private var refused = false
    private var pending: PkeCommand.Action? = null

    /** Bluetooth is asked for the first time the key is used, not on the app's first screen. */
    private val permission = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val action = pending
        pending = null
        if (action != null && KeyUi.missingBlePermissions(activity).isEmpty()) send(action)
        else if (action != null) fail(PkeCommand.Failure.NO_PERMISSION)
    }

    private val slide: SlideToUnlockView = card.findViewById(R.id.key_home_slide)

    init {
        card.findViewById<View>(R.id.key_home_head).setOnClickListener {
            when {
                !KeyUi.paired(activity) -> activity.startActivity(Intent(activity, KeylessPairingActivity::class.java))
                refused -> activity.startActivity(KeylessPairingActivity.retest(activity))
                else -> activity.startActivity(Intent(activity, KeylessActivity::class.java))
            }
        }
        slide.onSlid = { act(PkeCommand.Action.UNLOCK) }
        // A tap is not a slide: it gets the same question the key screen asks.
        slide.setOnClickListener { ask(PkeCommand.Action.UNLOCK) }
        card.findViewById<View>(R.id.btn_home_lock).setOnClickListener { act(PkeCommand.Action.LOCK) }
        card.findViewById<View>(R.id.btn_home_seat).setOnClickListener { ask(PkeCommand.Action.SEAT) }
        card.findViewById<View>(R.id.btn_home_tank).setOnClickListener { ask(PkeCommand.Action.TANK) }
    }

    private fun ask(action: PkeCommand.Action) {
        if (!busy) KeyUi.confirm(activity, action) { act(action) }
    }

    private fun act(action: PkeCommand.Action) {
        if (busy) return
        val missing = KeyUi.missingBlePermissions(activity)
        if (missing.isNotEmpty()) {
            pending = action
            permission.launch(missing.toTypedArray())
            return
        }
        send(action)
    }

    private fun send(action: PkeCommand.Action) {
        busy = true
        note = null
        refused = false
        render()
        Thread({
            val r = PkeCommand.send(activity, action)
            activity.runOnUiThread {
                busy = false
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (!r.ok) { fail(r.failure); return@runOnUiThread }
                noteIsError = false
                note = when (action) {
                    PkeCommand.Action.TANK -> activity.getString(R.string.key_done_tank)
                    PkeCommand.Action.SEAT -> activity.getString(R.string.key_done_seat)
                    // Lock and unlock show in the state itself: the command saved a fresh reading.
                    else -> null
                }
                render()
            }
        }, "pke-home").start()
    }

    private fun fail(f: PkeCommand.Failure?) {
        busy = false
        noteIsError = true
        refused = f == PkeCommand.Failure.REFUSED
        note = if (refused) activity.getString(R.string.kd_refused) else KeyUi.failureText(activity, f)
        render()
    }

    /** Paints the card from what is stored and what is going on right now. */
    fun render() {
        val paired = KeyUi.paired(activity)
        val title = card.findViewById<TextView>(R.id.tv_home_key_title)
        val state = card.findViewById<TextView>(R.id.tv_home_key_state)
        val icon = card.findViewById<ImageView>(R.id.iv_home_key)
        card.findViewById<View>(R.id.key_home_actions).visibility = if (paired) View.VISIBLE else View.GONE
        card.findViewById<View>(R.id.btn_home_key_start).visibility = if (paired) View.GONE else View.VISIBLE
        card.findViewById<View>(R.id.iv_home_key_chevron).visibility = if (paired) View.VISIBLE else View.GONE
        state.maxLines = if (note != null) 4 else 2

        if (!paired) {
            icon.setImageResource(R.drawable.ic_z_key)
            title.setText(R.string.kd_setup_title)
            state.setText(R.string.kd_setup_sub)
            state.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            return
        }

        title.setText(R.string.z_keyless)
        val last = PkeBattery.last(activity)
        icon.setImageResource(when (last?.locked) {
            true -> R.drawable.ic_z_lock
            false -> R.drawable.ic_z_unlock
            null -> R.drawable.ic_z_key
        })
        val (text, color) = when {
            busy -> activity.getString(R.string.key_working) to R.color.status_busy
            note != null -> note!! to (if (noteIsError) R.color.status_error else R.color.status_live)
            last?.locked != null -> {
                val word = activity.getString(if (last.locked) R.string.key_state_locked else R.string.key_state_unlocked)
                val line = last.volts?.let {
                    activity.getString(R.string.kd_state_volts, word, "%.1f".format(java.util.Locale.US, it))
                } ?: word
                line to (if (last.locked) R.color.status_live else R.color.status_busy)
            }
            else -> activity.getString(R.string.z_keyless_sub) to R.color.text_secondary
        }
        state.text = text
        state.setTextColor(ContextCompat.getColor(activity, color))

        slide.setBusy(busy, activity.getString(R.string.key_working))
        for (id in listOf(R.id.btn_home_lock, R.id.btn_home_seat, R.id.btn_home_tank)) {
            card.findViewById<View>(id).apply { isEnabled = !busy; alpha = if (busy) 0.5f else 1f }
        }
    }
}
