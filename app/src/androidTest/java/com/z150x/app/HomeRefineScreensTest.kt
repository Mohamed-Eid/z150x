package com.z150x.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Home after the refine: the set-up list for a new rider, the scooter key under the hero, the
 * slide that unlocks, the single onboarding steps, and the widget's quick sheet — all without a
 * bike. Screenshots go to refine-test/.
 */
@RunWith(AndroidJUnit4::class)
class HomeRefineScreensTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private val key get() = app.getSharedPreferences(PkeBattery.PREFS, Context.MODE_PRIVATE)
    private val onboarding get() = Onboarding.prefs(app)
    private var savedKey: Map<String, *> = emptyMap<String, Any>()
    private var savedOnboarding: Map<String, *> = emptyMap<String, Any>()

    @Before
    fun stash() {
        savedKey = HashMap(key.all)
        savedOnboarding = HashMap(onboarding.all)
        key.edit().clear().commit()
        // Past the first run, so Home opens instead of the language question.
        onboarding.edit().clear().putBoolean("done", true).commit()
    }

    @After
    fun restore() {
        for ((prefs, saved) in listOf(key to savedKey, onboarding to savedOnboarding)) {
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
    }

    private fun pair() {
        PkeBattery.setCode(app, "050223176394404")
        PkeCommand.setMcu(app, "00112233445566778899AABBCCDDEEFF")
    }

    private fun shot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(700)
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "refine-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun aNewRiderSeesTheSetupListInsteadOfAWizard() {
        SetupChecklist.start(app)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.card_setup).visibility)
                // The list carries the key step, so the key's own invitation stays out of the way.
                assertEquals(View.GONE, it.findViewById<View>(R.id.card_keyless).visibility)
                val done = SetupChecklist.done(app).size
                assertEquals(app.getString(R.string.su_progress, done, 4), it.findViewById<TextView>(R.id.tv_setup_progress).text.toString())
                assertEquals(
                    app.getString(R.string.su_key),
                    it.findViewById<View>(R.id.setup_key).findViewById<TextView>(R.id.setup_title).text.toString(),
                )
            }
            shot("home-setup-list")

            // «Not now» puts it away and the key's invitation takes its place.
            scenario.onActivity { it.findViewById<View>(R.id.btn_setup_hide).performClick() }
            scenario.onActivity {
                assertEquals(View.GONE, it.findViewById<View>(R.id.card_setup).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.card_keyless).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.btn_home_key_start).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.key_home_actions).visibility)
                assertEquals(app.getString(R.string.kd_setup_title), it.findViewById<TextView>(R.id.tv_home_key_title).text.toString())
            }
            assertFalse(SetupChecklist.active(app))
            shot("home-key-invite")
        }
    }

    @Test
    fun aPairedPhoneHasTheKeyUnderTheHero() {
        pair()
        PkeBattery.save(app, PkeBattery.Reading(12.9f, true, System.currentTimeMillis()))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals(View.GONE, it.findViewById<View>(R.id.card_setup).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.key_home_actions).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.btn_home_key_start).visibility)
                assertEquals(
                    app.getString(R.string.kd_state_volts, app.getString(R.string.key_state_locked), "12.9"),
                    it.findViewById<TextView>(R.id.tv_home_key_state).text.toString(),
                )
            }
            shot("home-key")

            // The seat asks first: the sheet takes the window.
            scenario.onActivity { it.findViewById<View>(R.id.btn_home_seat).performClick() }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(800)
            var focused = true
            scenario.onActivity { focused = it.hasWindowFocus() }
            assertFalse(focused)
            shot("home-key-confirm-seat")
        }
    }

    /** Drags the knob by [fraction] of the track, the way the reading direction says it travels. */
    private fun drag(scenario: ActivityScenario<MainActivity>, fraction: Float) {
        var x0 = 0f; var y = 0f; var dx = 0f
        scenario.onActivity {
            val slide = it.findViewById<View>(R.id.key_home_slide)
            val knob = slide.findViewById<View>(R.id.slide_knob)
            val at = IntArray(2).also { a -> knob.getLocationOnScreen(a) }
            x0 = at[0] + knob.width / 2f
            y = at[1] + knob.height / 2f
            val dir = if (slide.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
            dx = (slide.width - knob.width) * fraction * dir
        }
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, at: Long) {
            val e = MotionEvent.obtain(down, at, action, x, y, 0)
            instrumentation.sendPointerSync(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, x0, down)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, x0 + dx * i / 10f, down + i * 20L)
        send(MotionEvent.ACTION_UP, x0 + dx, down + 240L)
        instrumentation.waitForIdleSync()
    }

    @Test
    fun onlyAFullSlideUnlocks() {
        pair()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var slid = 0
            var tapped = 0
            scenario.onActivity {
                // Stand in for the card's own handlers: this test is about the gesture.
                val slide = it.findViewById<SlideToUnlockView>(R.id.key_home_slide)
                slide.onSlid = { slid++ }
                slide.setOnClickListener { tapped++ }
            }
            SystemClock.sleep(500)
            drag(scenario, 0.4f)
            assertEquals("a short drag must not unlock", 0, slid)
            drag(scenario, 1.0f)
            assertEquals(1, slid)
            assertEquals("a drag is not a tap", 0, tapped)
        }
    }

    @Test
    fun theFirstRunIsOnlyTheLanguage() {
        onboarding.edit().clear().commit()
        ActivityScenario.launch(OnboardingActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.ob_step0).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.ob_step1).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.ob_progress).visibility)
            }
            shot("first-run-language")
        }
    }

    @Test
    fun aStepOpenedFromTheListStandsAlone() {
        ActivityScenario.launch<OnboardingActivity>(OnboardingActivity.step(app, 2)).use { scenario ->
            scenario.onActivity {
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.ob_step2).visibility)
                assertEquals(View.GONE, it.findViewById<View>(R.id.ob_step0).visibility)
                assertEquals(View.VISIBLE, it.findViewById<View>(R.id.ob_aa_status).visibility)
            }
            shot("step-android-auto")
            // «Done» ticks the step and closes it — no march on to the next one.
            scenario.onActivity { it.findViewById<View>(R.id.ob_aa_next).performClick() }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(600)
            assertTrue(SetupChecklist.Item.ANDROID_AUTO in SetupChecklist.done(app))
            assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.state)
        }
        ActivityScenario.launch<OnboardingActivity>(OnboardingActivity.step(app, 1)).use { scenario ->
            scenario.onActivity { assertEquals(View.VISIBLE, it.findViewById<View>(R.id.ob_step1).visibility) }
            shot("step-permissions")
        }
    }

    @Test
    fun theWidgetsQuickSheetSaysHowItWent() {
        pair()
        ActivityScenario.launch<KeyQuickActivity>(KeyQuickActivity.intent(app, PkeCommand.Action.LOCK)).use { scenario ->
            scenario.onActivity {
                assertEquals(app.getString(R.string.kq_locking), it.findViewById<TextView>(R.id.quick_title).text.toString())
            }
            shot("quick-working")
            // No bike in reach: it ends on the reason, with a way to try again.
            val deadline = SystemClock.uptimeMillis() + 45_000
            var ended = false
            while (SystemClock.uptimeMillis() < deadline && !ended) {
                scenario.onActivity { ended = it.findViewById<View>(R.id.quick_retry).visibility == View.VISIBLE }
                if (!ended) SystemClock.sleep(500)
            }
            assertTrue("the sheet never reported a result", ended)
            shot("quick-failed")
        }
    }
}
