package com.z150x.app

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * «Set up your scooter»: the four things the first-run wizard used to walk every rider through
 * before they saw the app. Now the first run only asks for a language; the rest is this list on
 * Home, done in any order, each step checked off by what the phone can see for itself.
 */
internal object SetupChecklist {
    enum class Item { PERMISSIONS, KEY, ANDROID_AUTO, DASH }

    private const val KEY_ACTIVE = "checklist"
    private const val KEY_AA = "aa_done"

    /** Only riders who came in through the short first run get the list; nobody else is nagged. */
    fun active(ctx: Context): Boolean = Onboarding.prefs(ctx).getBoolean(KEY_ACTIVE, false)

    fun start(ctx: Context) { Onboarding.prefs(ctx).edit().putBoolean(KEY_ACTIVE, true).apply() }

    fun dismiss(ctx: Context) { Onboarding.prefs(ctx).edit().putBoolean(KEY_ACTIVE, false).apply() }

    /** The Android Auto switch can't be read back; a running head unit server proves it. */
    fun markAndroidAuto(ctx: Context) { Onboarding.prefs(ctx).edit().putBoolean(KEY_AA, true).apply() }

    fun done(ctx: Context): Set<Item> = buildSet {
        if (Onboarding.missingPermissions(ctx).isEmpty()) add(Item.PERMISSIONS)
        if (KeyUi.paired(ctx)) add(Item.KEY)
        if (Onboarding.prefs(ctx).getBoolean(KEY_AA, false)) add(Item.ANDROID_AUTO)
        if (BikeMemory.hasSaved(ctx)) add(Item.DASH)
    }

    /** The step to point the rider at: the first one still open. */
    fun next(done: Set<Item>): Item? = Item.values().firstOrNull { it !in done }

    /** The list shows while it is wanted and something is still open. */
    fun visible(active: Boolean, done: Set<Item>): Boolean = active && next(done) != null
}

internal class HomeSetupCard(private val activity: AppCompatActivity, private val card: View) {

    private val rows = listOf(
        Triple(SetupChecklist.Item.PERMISSIONS, R.id.setup_perms, R.string.su_perms to R.string.su_perms_sub),
        Triple(SetupChecklist.Item.KEY, R.id.setup_key, R.string.su_key to R.string.su_key_sub),
        Triple(SetupChecklist.Item.ANDROID_AUTO, R.id.setup_aa, R.string.su_aa to R.string.su_aa_sub),
        Triple(SetupChecklist.Item.DASH, R.id.setup_dash, R.string.su_dash to R.string.su_dash_sub),
    )
    private var probing = false

    init {
        card.findViewById<View>(R.id.btn_setup_hide).setOnClickListener {
            SetupChecklist.dismiss(activity)
            onChanged?.invoke()
        }
        for ((item, rowId, _) in rows) {
            card.findViewById<View>(rowId).setOnClickListener { open(item) }
        }
    }

    /** Home repaints what depends on the list being there (the key's own invitation). */
    var onChanged: (() -> Unit)? = null

    val visible: Boolean get() = card.visibility == View.VISIBLE

    private fun open(item: SetupChecklist.Item) {
        when (item) {
            SetupChecklist.Item.PERMISSIONS -> activity.startActivity(OnboardingActivity.step(activity, 1))
            SetupChecklist.Item.KEY -> activity.startActivity(Intent(activity, KeylessPairingActivity::class.java))
            SetupChecklist.Item.ANDROID_AUTO -> activity.startActivity(OnboardingActivity.step(activity, 2))
            SetupChecklist.Item.DASH -> activity.startActivity(OnboardingActivity.step(activity, 3))
        }
    }

    fun render() {
        val done = SetupChecklist.done(activity)
        val show = SetupChecklist.visible(SetupChecklist.active(activity), done)
        card.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val next = SetupChecklist.next(done)
        card.findViewById<TextView>(R.id.tv_setup_progress).text =
            activity.getString(R.string.su_progress, done.size, rows.size)
        card.findViewById<ProgressBar>(R.id.pb_setup).apply { max = rows.size; progress = done.size }
        rows.forEachIndexed { i, (item, rowId, labels) ->
            val row = card.findViewById<View>(rowId)
            val isDone = item in done
            row.findViewById<TextView>(R.id.setup_num).apply {
                text = (i + 1).toString()
                visibility = if (isDone) View.INVISIBLE else View.VISIBLE
                setBackgroundResource(if (item == next) R.drawable.bg_z_step_num else R.drawable.bg_z_num_dark)
            }
            row.findViewById<View>(R.id.setup_check).visibility = if (isDone) View.VISIBLE else View.GONE
            row.findViewById<TextView>(R.id.setup_title).apply { setText(labels.first); alpha = if (isDone) 0.6f else 1f }
            row.findViewById<TextView>(R.id.setup_sub).apply {
                setText(if (isDone) R.string.su_done else labels.second)
                alpha = if (isDone) 0.6f else 1f
            }
            row.findViewById<View>(R.id.setup_chevron).visibility = if (isDone) View.INVISIBLE else View.VISIBLE
        }
        if (SetupChecklist.Item.ANDROID_AUTO !in done) probeAndroidAuto()
    }

    /** A head unit server that answers means the switch was thrown — tick it without asking. */
    private fun probeAndroidAuto() {
        if (probing || !HeadUnitServer.androidAutoInstalled(activity)) return
        probing = true
        Thread({
            val running = HeadUnitServer.probe(activity) == true
            activity.runOnUiThread {
                probing = false
                if (!running || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                SetupChecklist.markAndroidAuto(activity)
                render()
                onChanged?.invoke()
            }
        }, "setup-probe").start()
    }
}
