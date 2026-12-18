package com.z150x.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The session notification has to say so while the phone's microphone is being passed to Android
 * Auto's Assistant, and go back to the usual text when the Assistant closes it.
 * Screenshots of the open notification shade go to share-test/ui-notif-mic-*.png.
 */
@RunWith(AndroidJUnit4::class)
class MicNoticeNotificationTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @After
    fun stopTheService() {
        AndroidAutoService.onMicrophoneState(false)
        app.startService(Intent(app, AndroidAutoService::class.java).setAction(AndroidAutoService.ACTION_STOP))
        shell("cmd statusbar collapse")
        SystemClock.sleep(1000)
    }

    @Test
    fun notificationSaysWhenTheMicIsOn() {
        ActivityScenario.launch(AboutActivity::class.java).use {
            app.startForegroundService(Intent(app, AndroidAutoService::class.java))
            waitFor("the service to start") { AndroidAutoService.isRunning && sessionTitle() != null }
            assertEquals(app.getString(R.string.notif_aa_title), sessionTitle())

            AndroidAutoService.onMicrophoneState(true)
            waitFor("the microphone notice") { sessionTitle() == app.getString(R.string.notif_mic_on_title) }
            assertEquals(app.getString(R.string.notif_mic_on_text), sessionText())
            shot("ui-notif-mic-on")

            AndroidAutoService.onMicrophoneState(false)
            waitFor("the usual text to come back") { sessionTitle() == app.getString(R.string.notif_aa_title) }
            shot("ui-notif-mic-off")
        }
    }

    private fun session(): Notification? =
        nm.activeNotifications.firstOrNull { it.id == 2 }?.notification

    private fun sessionTitle(): String? = session()?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun sessionText(): String? = session()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun waitFor(what: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (check()) return
            SystemClock.sleep(100)
        }
        assertTrue("timed out waiting for $what (title now: ${sessionTitle()})", check())
    }

    private fun shell(cmd: String) {
        instrumentation.uiAutomation.executeShellCommand(cmd).close()
    }

    private fun shot(name: String) {
        shell("cmd statusbar expand-notifications")
        SystemClock.sleep(1500)
        val bmp = instrumentation.uiAutomation.takeScreenshot()
        val dir = File(app.getExternalFilesDir(null), "share-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shell("cmd statusbar collapse")
        SystemClock.sleep(500)
    }
}
