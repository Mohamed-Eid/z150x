package com.z150x.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The weather card on the home screen, shown from a stored reading so the test needs neither a
 * position nor the network: a hot, clear afternoon with strong gusts on the way.
 * The screenshot goes to share-test/ui-home-weather.png.
 */
@RunWith(AndroidJUnit4::class)
class WeatherHomeCardTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private val prefs = app.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private var readingBefore: String? = null
    private var enabledBefore = true

    @Before
    fun storeAReading() {
        readingBefore = prefs.getString("reading", null)
        enabledBefore = Weather.enabled(app)
        // Off and on again drops whatever reading the app is holding in memory.
        Weather.setEnabled(app, false)
        Weather.setEnabled(app, true)
        val now = System.currentTimeMillis()
        val reading = Weather.Reading(
            at = now, tempC = 31.2, feelsC = 33.4, code = 0, isDay = true,
            windKmh = 18.0, gustKmh = 24.0, rainChancePct = 5,
            peakGustKmh = 45.0, peakGustAt = now + 2 * 60 * 60_000L,
        )
        prefs.edit().putString("reading", Weather.encode(reading)).commit()
    }

    @After
    fun putBack() {
        Weather.setEnabled(app, false)
        Weather.setEnabled(app, enabledBefore)
        readingBefore?.let { prefs.edit().putString("reading", it).commit() }
    }

    @Test
    fun showsTheReadingAndItsCaution() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var temp = ""
            val deadline = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < deadline && temp.isEmpty()) {
                scenario.onActivity { temp = it.findViewById<TextView>(R.id.wx_temp).text.toString() }
                if (temp.isEmpty()) SystemClock.sleep(100)
            }
            assertEquals("31°", temp)
            scenario.onActivity { activity ->
                val card = activity.findViewById<View>(R.id.card_weather)
                assertEquals(View.VISIBLE, card.visibility)
                val caution = activity.findViewById<TextView>(R.id.wx_caution)
                assertEquals(View.VISIBLE, caution.visibility)
                assertTrue(caution.text.toString(), caution.text.contains("45"))
                assertTrue(activity.findViewById<TextView>(R.id.wx_sub).text.contains("33"))
                // Bring the card into view for the screenshot.
                var top = 0
                var v: View = card
                while (v.parent is View && v.parent !is NestedScrollView && v.parent !is ScrollView) {
                    top += v.top
                    v = v.parent as View
                }
                (v.parent as? NestedScrollView)?.scrollTo(0, (top + v.top - 300).coerceAtLeast(0))
            }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(600)
            val shot: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
            val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
            File(dir, "ui-home-weather.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
