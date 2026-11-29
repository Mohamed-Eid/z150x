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

    private fun store(code: Int, isDay: Boolean, rain: Int) {
        Weather.setEnabled(app, false)
        Weather.setEnabled(app, true)
        val reading = Weather.Reading(
            at = System.currentTimeMillis(), tempC = 19.4, feelsC = 18.0, code = code, isDay = isDay,
            windKmh = 9.0, gustKmh = 15.0, rainChancePct = rain, peakGustKmh = 15.0, peakGustAt = 0L,
        )
        prefs.edit().putString("reading", Weather.encode(reading)).commit()
    }

    /** Cloud, rain and night each get their own icon; one screenshot per sky. */
    @Test
    fun showsAnIconForEachKindOfSky() {
        for ((name, sky) in listOf("cloud" to Triple(3, true, 10), "rain" to Triple(63, true, 80), "night" to Triple(0, false, 0))) {
            store(sky.first, sky.second, sky.third)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                var temp = ""
                val deadline = SystemClock.uptimeMillis() + 8000
                while (SystemClock.uptimeMillis() < deadline && temp.isEmpty()) {
                    scenario.onActivity { temp = it.findViewById<TextView>(R.id.wx_temp).text.toString() }
                    if (temp.isEmpty()) SystemClock.sleep(100)
                }
                assertEquals("19°", temp)
                scenario.onActivity { activity ->
                    val caution = activity.findViewById<TextView>(R.id.wx_caution)
                    assertEquals(if (name == "rain") View.VISIBLE else View.GONE, caution.visibility)
                    val card = activity.findViewById<View>(R.id.card_weather)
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
                // Only the band with the card: three full screens are not needed to see an icon.
                val band = Bitmap.createBitmap(shot, 0, shot.height / 5, shot.width, shot.height / 4)
                val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
                File(dir, "ui-home-weather-$name.png").outputStream().use { band.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** A saved ride keeps the weather read around it, drops it when deleted, and ignores an old reading. */
    @Test
    fun aSavedRideKeepsTheWeatherAroundIt() {
        store(code = 2, isDay = true, rain = 0)
        val now = System.currentTimeMillis()
        val points = listOf(TrackPoint(30.0, 31.0, now - 600_000, 10f), TrackPoint(30.01, 31.0, now, 10f))
        val fresh = Trip("1796000000888", now - 600_000, now, 1200.0, 600_000, 12f, points)
        val old = Trip("1796000000889", now - 5 * 3_600_000, now - 4 * 3_600_000, 1200.0, 600_000, 12f, points)
        try {
            TripWeather.onTripSaved(app, fresh)
            TripWeather.onTripSaved(app, old)
            val note = TripWeather.get(app, fresh.id)
            assertTrue(note != null)
            assertEquals(19.4, note!!.tempC, 0.001)
            assertEquals(2, note.code)
            assertTrue(TripWeather.get(app, old.id) == null)
            // The picture's words pick the note up as a weather stat.
            val stats = TripShareCard.text(app, fresh, showTopSpeed = false).stats
            assertEquals(3, stats.size)
            assertTrue(stats.last().value, stats.last().value.startsWith("19°"))
            // Deleting the ride deletes its note.
            assertTrue(TripStore.save(app, fresh))
            TripStore.delete(app, fresh.id)
            assertTrue(TripWeather.get(app, fresh.id) == null)
        } finally {
            TripStore.delete(app, fresh.id)
            TripWeather.remove(app, fresh.id)
            TripWeather.remove(app, old.id)
        }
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
                assertTrue(activity.findViewById<TextView>(R.id.wx_feels).text.contains("33"))
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.wx_tiles).visibility)
                assertTrue(activity.findViewById<TextView>(R.id.wx_wind).text.contains("18"))
                assertTrue(activity.findViewById<TextView>(R.id.wx_gust).text.contains("24"))
                assertTrue(activity.findViewById<TextView>(R.id.wx_rain).text.contains("5"))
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
