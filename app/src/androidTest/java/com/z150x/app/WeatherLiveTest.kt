package com.z150x.app

import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole weather path for real: the phone's position, the request to Open-Meteo over the app's
 * own HTTP code, reading the answer, storing it, and the home card showing it.
 *
 * Needs a position and the internet, so it is skipped (not failed) where the device has neither.
 * On an emulator give it a position first, e.g. `adb emu geo fix 31.2357 30.0444`.
 */
@RunWith(AndroidJUnit4::class)
class WeatherLiveTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private val prefs = app.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private var readingBefore: String? = null
    private var enabledBefore = true

    @Before
    fun forgetTheLastReading() {
        readingBefore = prefs.getString("reading", null)
        enabledBefore = Weather.enabled(app)
        Weather.setEnabled(app, false)
        Weather.setEnabled(app, true)
    }

    @After
    fun putBack() {
        Weather.setEnabled(app, false)
        Weather.setEnabled(app, enabledBefore)
        readingBefore?.let { prefs.edit().putString("reading", it).commit() }
    }

    /** Asks the GPS for one fix, so the phone has a "last known" position for the app to use. */
    private fun warmUpPosition(): Location? {
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val latch = CountDownLatch(1)
        var fix: Location? = null
        try {
            lm.getCurrentLocation(LocationManager.GPS_PROVIDER, null, app.mainExecutor) {
                fix = it
                latch.countDown()
            }
        } catch (_: SecurityException) {
            return null
        }
        latch.await(20, TimeUnit.SECONDS)
        return fix
    }

    @Test
    fun getsTheWeatherForWhereThePhoneIs() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assumeTrue("no network on this device", cm.activeNetwork != null)

        // The home screen has to be in front: Android gives a background app no position.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            warmUpPosition()
            val position = RideExtras.lastLocation(app, 12 * 60 * 60_000L)
            assumeNotNull(position)

            // Tapping the card asks for a new reading, the way a rider would.
            scenario.onActivity { it.findViewById<View>(R.id.card_weather).performClick() }
            val deadline = SystemClock.uptimeMillis() + 40_000
            while (SystemClock.uptimeMillis() < deadline && Weather.cached(app) == null) SystemClock.sleep(200)

            val reading = Weather.cached(app)
            assertNotNull("no reading within 40 s", reading)
            reading!!
            assertTrue("temperature ${reading.tempC}", reading.tempC in -30.0..60.0)
            assertTrue("wind ${reading.windKmh}", reading.windKmh in 0.0..250.0)
            assertTrue("rain ${reading.rainChancePct}", reading.rainChancePct in 0..100)
            assertTrue(System.currentTimeMillis() - reading.at < 60_000)
            // It is in storage too, not only in memory.
            assertEquals(reading, Weather.decode(prefs.getString("reading", null)!!))

            // A second ask straight away uses the stored reading instead of the network.
            val again = CountDownLatch(1)
            var second: Weather.Outcome? = null
            Weather.refresh(app) {
                second = it
                again.countDown()
            }
            assertTrue(again.await(10, TimeUnit.SECONDS))
            assertEquals(Weather.Outcome.FRESH, second)

            val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
            File(dir, "live.txt").writeText(
                "position ${position!!.latitude},${position.longitude}\n" +
                    "url ${Weather.url(position.latitude, position.longitude)}\n$reading\n",
            )

            var temp = ""
            val shown = SystemClock.uptimeMillis() + 8000
            while (SystemClock.uptimeMillis() < shown && temp.isEmpty()) {
                scenario.onActivity { temp = it.findViewById<TextView>(R.id.wx_temp).text.toString() }
                if (temp.isEmpty()) SystemClock.sleep(100)
            }
            assertEquals("${WeatherText.degrees(reading.tempC)}°", temp)
            instrumentation.waitForIdleSync()
            SystemClock.sleep(600)
            val shot: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
            File(dir, "ui-home-weather-live.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
