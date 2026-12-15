package com.z150x.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The scooter key's three screens on a device, without a bike: what the key screen shows before
 * and after pairing, that opening anything asks first, and that the settings screen only arms
 * Apply once there is something to write. Screenshots go to key-test/.
 */
@RunWith(AndroidJUnit4::class)
class KeylessScreensTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private val prefs get() = app.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE)
    private var saved: Map<String, *> = emptyMap<String, Any>()

    /** Each test starts from its own pairing; whatever the device held comes back afterwards. */
    @Before
    fun stash() {
        saved = HashMap(prefs.all)
        prefs.edit().clear().commit()
    }

    @After
    fun restore() {
        prefs.edit().clear().apply {
            for ((k, v) in saved) when (v) {
                is String -> putString(k, v)
                is Boolean -> putBoolean(k, v)
                is Float -> putFloat(k, v)
                is Long -> putLong(k, v)
                is Int -> putInt(k, v)
            }
        }.commit()
    }

    private fun pair() {
        PkeBattery.setCode(app, "12345678")
        PkeCommand.setMcu(app, "00112233445566778899AABBCCDDEEFF")
    }

    private fun shot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(600)
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "key-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun resumed(): List<String> {
        var names = emptyList<String>()
        instrumentation.runOnMainSync {
            names = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).map { it.javaClass.simpleName }
        }
        return names
    }

    private fun text(scenario: ActivityScenario<*>, id: Int): String {
        var t = ""
        scenario.onActivity { t = it.findViewById<TextView>(id).text.toString() }
        return t
    }

    @Test
    fun unpairedLeadsToPairing() {
        ActivityScenario.launch(KeylessActivity::class.java).use { scenario ->
            assertEquals(app.getString(R.string.key_not_paired), text(scenario, R.id.tv_key_state))
            shot("key-unpaired")
            scenario.onActivity { it.findViewById<View>(R.id.btn_lock).performClick() }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(800)
            assertTrue(resumed().contains("KeylessPairingActivity"))
            shot("pairing")
        }
    }

    @Test
    fun pairedShowsTheLastReadingAndAsksBeforeOpening() {
        pair()
        PkeBattery.save(app, PkeBattery.Reading(12.6f, true, System.currentTimeMillis()))
        ActivityScenario.launch(KeylessActivity::class.java).use { scenario ->
            assertEquals(app.getString(R.string.key_state_locked), text(scenario, R.id.tv_key_state))
            assertTrue(text(scenario, R.id.tv_battery_title).isNotEmpty())
            assertEquals(app.getString(R.string.key_batt_ok), text(scenario, R.id.tv_battery_tag))
            shot("key-locked")

            // Opening the seat asks first: the sheet takes the window, the screen stays put.
            scenario.onActivity { it.findViewById<View>(R.id.btn_seat).performClick() }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(800)
            var focused = true
            scenario.onActivity { focused = it.hasWindowFocus() }
            assertFalse(focused)
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            shot("key-confirm-seat")
        }
    }

    @Test
    fun pairedWithALowBatterySaysSo() {
        pair()
        PkeBattery.save(app, PkeBattery.Reading(11.4f, false, System.currentTimeMillis()))
        ActivityScenario.launch(KeylessActivity::class.java).use { scenario ->
            assertEquals(app.getString(R.string.key_state_unlocked), text(scenario, R.id.tv_key_state))
            assertEquals(app.getString(R.string.key_batt_low), text(scenario, R.id.tv_battery_tag))
            assertEquals(app.getString(R.string.key_batt_low_hint), text(scenario, R.id.tv_battery))
            shot("key-unlocked-low")
        }
    }

    @Test
    fun pairingAlreadyDoneShowsTheCodes() {
        pair()
        ActivityScenario.launch(KeylessPairingActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.tv_paired).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.manual_form).visibility)
            }
            assertEquals("12345678", text(scenario, R.id.et_pke_code))
            shot("pairing-done")
        }
    }

    @Test
    fun pairingShowsEachFaceOfTheFlow() {
        PkeBattery.setCode(app, "050223176394404")
        PkeCommand.setMcu(app, "00112233445566778899AABBCCDDEEFF")
        ActivityScenario.launch(KeylessPairingActivity::class.java).use { scenario ->
            fun visible(id: Int): Boolean {
                var v = false
                scenario.onActivity { v = it.findViewById<View>(id).visibility == View.VISIBLE }
                return v
            }
            // Nothing asks for the password up front.
            assertTrue(visible(R.id.sec_start))
            assertFalse(visible(R.id.sec_psw))

            scenario.onActivity { it.preview(KeylessPairingActivity.Section.TRY) }
            assertTrue(visible(R.id.sec_try))
            scenario.onActivity {
                val factory = it.findViewById<View>(R.id.step_factory)
                assertEquals(View.VISIBLE, factory.findViewById<View>(R.id.step_busy).visibility)
                assertEquals(
                    app.getString(R.string.kp_sub_refused),
                    it.findViewById<View>(R.id.step_none).findViewById<TextView>(R.id.step_sub).text.toString(),
                )
                assertEquals(
                    app.getString(R.string.kp_row_codes_sub, "4404"),
                    it.findViewById<View>(R.id.step_codes).findViewById<TextView>(R.id.step_sub).text.toString(),
                )
            }
            shot("pairing-try")

            scenario.onActivity { it.preview(KeylessPairingActivity.Section.PASSWORD) }
            assertTrue(visible(R.id.sec_psw))
            assertEquals(app.getString(R.string.kp_psw_body), text(scenario, R.id.tv_psw_body))
            shot("pairing-password")

            scenario.onActivity { it.preview(KeylessPairingActivity.Section.DONE) }
            assertTrue(visible(R.id.sec_done))
            assertEquals("4404", text(scenario, R.id.tv_stat_code))
            assertEquals(app.getString(R.string.key_state_locked), text(scenario, R.id.tv_stat_state))
            assertEquals(app.getString(R.string.kp_done_factory), text(scenario, R.id.tv_done_sub))
            shot("pairing-done-key")

            // Back from the password goes to the start, not out of the screen.
            scenario.onActivity { it.preview(KeylessPairingActivity.Section.PASSWORD) }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            assertTrue(visible(R.id.sec_start))
        }
    }

    @Test
    fun theBackButtonLeavesTheScreen() {
        // Wired once for every screen by BackButton; the pairing screen stands in for them all.
        ActivityScenario.launch(KeylessPairingActivity::class.java).use { scenario ->
            scenario.onActivity { it.findViewById<View>(R.id.screen_back).performClick() }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(800)
            assertEquals(Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    @Test
    fun settingsOnlyArmApplyWhenThereIsSomethingToWrite() {
        // No pairing, so the read fails at once and nothing is known about the bike.
        ActivityScenario.launch(KeylessSettingsActivity::class.java).use { scenario ->
            SystemClock.sleep(1500)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertFalse(it.findViewById<View>(R.id.btn_apply).isEnabled)
                assertEquals(app.getString(R.string.pke_fail_no_code), it.findViewById<TextView>(R.id.tv_settings_status).text.toString())
            }
            shot("settings-unread")

            // A change on its own is not worth writing blind…
            scenario.onActivity { it.findViewById<View>(R.id.row_ess).performClick() }
            scenario.onActivity { assertFalse(it.findViewById<View>(R.id.btn_apply).isEnabled) }

            // …but the factory defaults are a complete, known set.
            scenario.onActivity { it.findViewById<View>(R.id.btn_defaults).performClick() }
            scenario.onActivity {
                assertTrue(it.findViewById<View>(R.id.btn_apply).isEnabled)
                assertTrue(it.findViewById<View>(R.id.opt_mode0).isSelected)
                assertEquals(app.getString(R.string.key_apply_blind), it.findViewById<TextView>(R.id.tv_apply_note).text.toString())
                assertEquals(
                    app.resources.getQuantityString(R.plurals.key_minutes, 15, 15),
                    it.findViewById<TextView>(R.id.tv_idle_label).text.toString(),
                )
                assertEquals(app.getString(R.string.key_ess_off_note), it.findViewById<TextView>(R.id.tv_ess_note).text.toString())
            }
            shot("settings-defaults")
        }
    }
}
