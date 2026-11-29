package com.z150x.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Service centres page on a device: every centre in the shipped list is shown, searching
 * narrows it down, and each card has its map and call buttons. Screenshots go to share-test/.
 */
@RunWith(AndroidJUnit4::class)
class ServiceCentresActivityTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext

    private fun shot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        val bitmap: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun listsEveryCentreAndSearches() {
        val expected = ServiceCentreStore.load(app).centres
        assertTrue(expected.size >= 6)
        ActivityScenario.launch(ServiceCentresActivity::class.java).use { scenario ->
            var count = 0
            scenario.onActivity { count = it.findViewById<LinearLayout>(R.id.sc_list).childCount }
            assertEquals(expected.size, count)
            scenario.onActivity { activity ->
                val first = activity.findViewById<LinearLayout>(R.id.sc_list).getChildAt(0)
                assertTrue(first.findViewById<TextView>(R.id.sc_name).text.isNotEmpty())
                assertTrue(first.findViewById<TextView>(R.id.sc_place).text.isNotEmpty())
                assertEquals(View.VISIBLE, first.findViewById<View>(R.id.sc_map).visibility)
                assertEquals(View.VISIBLE, first.findViewById<View>(R.id.sc_call).visibility)
                // No WhatsApp number is in the list yet, so the button is not offered.
                assertEquals(View.GONE, first.findViewById<View>(R.id.sc_whatsapp).visibility)
            }
            shot("ui-centres")

            scenario.onActivity { it.findViewById<EditText>(R.id.sc_search).setText("المعادي") }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val list = activity.findViewById<LinearLayout>(R.id.sc_list)
                assertEquals(1, list.childCount)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.sc_empty).visibility)
            }
            shot("ui-centres-search")

            scenario.onActivity { it.findViewById<EditText>(R.id.sc_search).setText("zzzz") }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals(0, activity.findViewById<LinearLayout>(R.id.sc_list).childCount)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sc_empty).visibility)
            }
        }
    }
}
