package com.z150x.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * With the microphone not allowed, Google Assistant is off and nothing asks for the microphone until
 * the rider switches it on in Settings; Android's question then appears, and allowing it turns voice on.
 * Run after `adb shell pm revoke com.z150x.app android.permission.RECORD_AUDIO` (skipped otherwise).
 * The screenshot of Android's question goes to share-test/ui-settings-voice-ask.png.
 */
@RunWith(AndroidJUnit4::class)
class VoiceSettingAsksForMicTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext

    @Test
    fun switchingOnAsksForTheMicrophone() {
        assumeFalse("the microphone is already allowed", AppSettings.micGranted(app))
        AppSettings.setVoiceAssistant(app, false)
        SystemClock.sleep(200)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity {
                val sw = it.findViewById<MaterialSwitch>(R.id.set_voice)
                assertFalse(sw.isChecked)
                sw.performClick()
            }
            val allow = waitForNode("com.android.permissioncontroller:id/permission_allow_foreground_only_button")
            assertNotNull("Android did not ask for the microphone", allow)
            // Asked, not yet answered: nothing is on.
            assertFalse(AppSettings.voiceReady(app))
            shot("ui-settings-voice-ask")
            allow!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
            val deadline = SystemClock.uptimeMillis() + 5000
            while (SystemClock.uptimeMillis() < deadline && !AppSettings.voiceReady(app)) SystemClock.sleep(100)
            assertTrue(AppSettings.voiceReady(app))
            SystemClock.sleep(500)
            scenario.onActivity { assertTrue(it.findViewById<MaterialSwitch>(R.id.set_voice).isChecked) }
        }
    }

    private fun waitForNode(viewId: String): android.view.accessibility.AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val hit = root?.findAccessibilityNodeInfosByViewId(viewId)?.firstOrNull()
            if (hit != null) return hit
            SystemClock.sleep(200)
        }
        return null
    }

    private fun shot(name: String) {
        SystemClock.sleep(500)
        val bmp = instrumentation.uiAutomation.takeScreenshot()
        val dir = File(app.getExternalFilesDir(null), "share-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
