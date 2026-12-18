package com.z150x.app

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings → Google Assistant (voice commands): the switch follows the stored choice, and switching
 * it off is remembered even though the microphone stays allowed.
 * Screenshots go to share-test/ui-settings-voice-*.png.
 */
@RunWith(AndroidJUnit4::class)
class VoiceSettingTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private var chosenBefore = false
    private var valueBefore = false

    @Before
    fun allowTheMic() {
        chosenBefore = AppSettings.voiceAssistantChosen(app)
        valueBefore = AppSettings.voiceAssistant(app)
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.RECORD_AUDIO)
    }

    @After
    fun putBack() {
        if (chosenBefore) AppSettings.setVoiceAssistant(app, valueBefore)
    }

    @Test
    fun switchFollowsTheChoiceAndOffIsRemembered() {
        AppSettings.setVoiceAssistant(app, true)
        SystemClock.sleep(200)
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity {
                val sw = it.findViewById<MaterialSwitch>(R.id.set_voice)
                assertTrue(sw.isChecked)
                (sw.parent as View).let { row -> row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height * 3), true) }
            }
            shot("ui-settings-voice-on")
            scenario.onActivity { it.findViewById<MaterialSwitch>(R.id.set_voice).performClick() }
            SystemClock.sleep(300)
            assertFalse(AppSettings.voiceAssistant(app))
            assertFalse(AppSettings.voiceReady(app))
            shot("ui-settings-voice-off")
        }
        // Reopened: still off, although the microphone is still allowed.
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { assertFalse(it.findViewById<MaterialSwitch>(R.id.set_voice).isChecked) }
        }
    }

    private fun shot(name: String) {
        SystemClock.sleep(800)
        val bmp = instrumentation.uiAutomation.takeScreenshot()
        val dir = File(app.getExternalFilesDir(null), "share-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
