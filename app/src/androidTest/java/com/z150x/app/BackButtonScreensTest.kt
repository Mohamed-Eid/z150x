package com.z150x.app

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every screen you can walk into from Home carries the back button at its top, on a device.
 * The camera and photo screens need a camera or a saved photo to open, so they are not here.
 * Screenshots go to back-test/.
 */
@RunWith(AndroidJUnit4::class)
class BackButtonScreensTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext

    private val screens: List<Class<out Activity>> = listOf(
        SettingsActivity::class.java,
        GarageActivity::class.java,
        TripActivity::class.java,
        TripsListActivity::class.java,
        ServiceCentresActivity::class.java,
        MaintenanceActivity::class.java,
        DuasActivity::class.java,
        ControlsActivity::class.java,
        ButtonMappingActivity::class.java,
        SetupActivity::class.java,
        ScreenFitActivity::class.java,
        ScreenMarginsActivity::class.java,
        CustomResolutionActivity::class.java,
        AboutActivity::class.java,
        KeylessActivity::class.java,
        KeylessPairingActivity::class.java,
        KeylessSettingsActivity::class.java,
    )

    private fun shot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(700)
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "back-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun everyScreenHasABackButtonAtItsTop() {
        val missing = mutableListOf<String>()
        for (screen in screens) {
            ActivityScenario.launch(screen).use { scenario ->
                instrumentation.waitForIdleSync()
                var ok = false
                scenario.onActivity { activity ->
                    val back = activity.findViewById<View>(R.id.screen_back)
                    val at = IntArray(2)
                    back?.getLocationOnScreen(at)
                    // Shown, tappable, and in the top quarter of the screen.
                    ok = back != null && back.isShown && back.hasOnClickListeners() &&
                        at[1] < activity.resources.displayMetrics.heightPixels / 4
                }
                if (!ok) missing += screen.simpleName
                shot(screen.simpleName)
            }
        }
        assertTrue("no back button at the top of: $missing", missing.isEmpty())
    }
}
