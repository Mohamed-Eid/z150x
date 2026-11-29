package com.z150x.app

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.widget.ImageView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens the share screen on a saved ride and drives it: the preview appears, the story shape and
 * the top speed switch redraw it, and "Save to gallery" really puts a picture in the gallery.
 * Screenshots go to share-test/ beside the pictures from [TripShareCardRenderTest].
 */
@RunWith(AndroidJUnit4::class)
class TripShareActivityTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext
    private val tripId = "1796000000777"
    private var localesBefore: LocaleListCompat? = null

    @Before
    fun saveARide() {
        val points = List(400) { i ->
            val t = i / 399.0
            TrackPoint(30.05 - t * 0.25, 31.35 + t * 0.2 + 0.03 * sin(t * 9.0), 1_796_000_000_777L + i * 10_800L, 12f)
        }
        val trip = Trip(tripId, points.first().time, points.last().time, 42_640.0, 72 * 60_000L, 24.2f, points)
        assertTrue(TripStore.save(app, trip))
    }

    @After
    fun cleanUp() {
        TripStore.delete(app, tripId)
        localesBefore?.let { before ->
            instrumentation.runOnMainSync { AppCompatDelegate.setApplicationLocales(before) }
        }
    }

    private fun launch(): ActivityScenario<TripShareActivity> =
        ActivityScenario.launch(
            Intent(app, TripShareActivity::class.java).putExtra("trip_id", tripId),
        )

    private fun waitFor(what: String, timeoutMs: Long = 8000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        throw AssertionError("timed out waiting for $what")
    }

    /** Height of the picture in the preview, or 0 while there is none. */
    private fun previewHeight(scenario: ActivityScenario<TripShareActivity>): Int {
        var h = 0
        scenario.onActivity { h = it.findViewById<ImageView>(R.id.share_preview).drawable?.intrinsicHeight ?: 0 }
        return h
    }

    private fun screenshot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(400)
        val shot: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun galleryPictures(sinceSeconds: Long): List<Long> {
        val ids = ArrayList<Long>()
        app.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? AND ${MediaStore.Images.Media.DATE_ADDED} >= ?",
            arrayOf("z150x-ride-%", sinceSeconds.toString()),
            null,
        )?.use { c -> while (c.moveToNext()) ids += c.getLong(0) }
        return ids
    }

    @Test
    fun previewsRedrawsAndSavesToTheGallery() {
        val startedAt = System.currentTimeMillis() / 1000 - 1
        launch().use { scenario ->
            waitFor("the first preview") { previewHeight(scenario) == TripShare.Format.CARD.height }
            screenshot("ui-card")

            scenario.onActivity {
                it.findViewById<View>(R.id.share_fmt_story).performClick()
                it.findViewById<MaterialSwitch>(R.id.share_top_speed).isChecked = true
            }
            waitFor("the story preview") { previewHeight(scenario) == TripShare.Format.STORY.height }
            screenshot("ui-story")

            scenario.onActivity { it.findViewById<View>(R.id.share_save).performClick() }
            waitFor("the picture in the gallery") { galleryPictures(startedAt).isNotEmpty() }
            val saved = galleryPictures(startedAt)
            assertEquals(1, saved.size)
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, saved[0])
            val size = app.contentResolver.openInputStream(uri)?.use { it.readBytes().size }
            assertNotNull(size)
            assertTrue("saved picture is empty", size!! > 10_000)
            app.contentResolver.delete(uri, null, null)

            scenario.onActivity { it.findViewById<View>(R.id.share_send).performClick() }
            SystemClock.sleep(2500)
            screenshot("ui-share-sheet")
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            SystemClock.sleep(500)
        }
    }

    /** A picture in the gallery for the photo picker to offer: bright sky over darker ground. */
    private fun addGalleryPhoto(): android.net.Uri {
        val bitmap = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint()
        paint.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, 1200f,
            intArrayOf(0xFFBFE3FF.toInt(), 0xFFFFE9B0.toInt(), 0xFF6B5A3C.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        android.graphics.Canvas(bitmap).drawRect(0f, 0f, 1600f, 1200f, paint)
        val values = android.content.ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "z150x-picker-test-${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Z150X-test")
        }
        val uri = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        app.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return uri
    }

    private fun allNodes(root: android.view.accessibility.AccessibilityNodeInfo?): List<android.view.accessibility.AccessibilityNodeInfo> {
        val out = ArrayList<android.view.accessibility.AccessibilityNodeInfo>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null) return
            out += n
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return out
    }

    /**
     * The first photo the system photo picker offers, or null while its grid has not loaded.
     * Grid items are described as "Photo taken on …"; the picker's "Photos" tab is not one of them.
     */
    private fun pickerPhoto(): android.view.accessibility.AccessibilityNodeInfo? {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        if (root.packageName == app.packageName) return null
        val described = allNodes(root).firstOrNull { n ->
            n.contentDescription?.toString().orEmpty().contains("taken", ignoreCase = true)
        } ?: return null
        var n: android.view.accessibility.AccessibilityNodeInfo? = described
        while (n != null && !n.isClickable) n = n.parent
        return n ?: described
    }

    private fun dumpWindow(name: String) {
        val root = instrumentation.uiAutomation.rootInActiveWindow
        val text = allNodes(root).joinToString("\n") { n ->
            "${n.packageName} ${n.className} click=${n.isClickable} text=${n.text} desc=${n.contentDescription}"
        }
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
        File(dir, "$name.txt").writeText(text)
    }

    /** The colour of the preview picture's top-left corner: the dark ground, or a photo. */
    private fun previewCorner(scenario: ActivityScenario<TripShareActivity>): Int {
        var c = 0
        scenario.onActivity {
            val d = it.findViewById<ImageView>(R.id.share_preview).drawable as? android.graphics.drawable.BitmapDrawable
            c = d?.bitmap?.getPixel(4, 4) ?: 0
        }
        return c
    }

    @Test
    fun picksAPhotoFromTheGalleryAndDrawsOverIt() {
        val photo = addGalleryPhoto()
        val startedAt = System.currentTimeMillis() / 1000 - 1
        try {
            launch().use { scenario ->
                waitFor("the first preview") { previewHeight(scenario) == TripShare.Format.CARD.height }
                val ground = TripShareCard.palette(app).ground
                assertEquals(ground, previewCorner(scenario))

                scenario.onActivity { it.findViewById<View>(R.id.share_photo_btn).performClick() }
                try {
                    waitFor("a photo in the system photo picker", 12_000) { pickerPhoto() != null }
                } catch (e: AssertionError) {
                    dumpWindow("picker-window")
                    screenshot("ui-picker-not-found")
                    throw e
                }
                screenshot("ui-picker")
                // The grid can still be settling when it first appears: tap again until the picker
                // has closed and handed the photo back.
                try {
                    waitFor("the photo behind the route", 20_000) {
                        pickerPhoto()?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                        SystemClock.sleep(700)
                        val c = previewCorner(scenario)
                        c != 0 && c != ground
                    }
                } catch (e: AssertionError) {
                    dumpWindow("picker-window")
                    screenshot("ui-picker-stuck")
                    throw e
                }
                var label = ""
                scenario.onActivity { label = it.findViewById<android.widget.TextView>(R.id.share_photo_btn).text.toString() }
                assertEquals(app.getString(R.string.share_photo_remove).lowercase(), label.lowercase())
                screenshot("ui-photo-picked")

                // With a photo the picture is saved as a JPEG.
                scenario.onActivity { it.findViewById<View>(R.id.share_save).performClick() }
                waitFor("the picture in the gallery") { galleryPictures(startedAt).isNotEmpty() }
                val saved = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, galleryPictures(startedAt)[0])
                assertEquals("image/jpeg", app.contentResolver.getType(saved))
                app.contentResolver.delete(saved, null, null)
            }
        } finally {
            app.contentResolver.delete(photo, null, null)
        }
    }

    @Test
    fun opensInArabic() {
        instrumentation.runOnMainSync {
            localesBefore = AppCompatDelegate.getApplicationLocales()
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar-u-nu-latn"))
        }
        launch().use { scenario ->
            waitFor("the first preview") { previewHeight(scenario) == TripShare.Format.CARD.height }
            var rtl = false
            scenario.onActivity { rtl = it.window.decorView.layoutDirection == View.LAYOUT_DIRECTION_RTL }
            assertTrue("screen is not right-to-left in Arabic", rtl)
            screenshot("ui-card-ar")
        }
    }
}
