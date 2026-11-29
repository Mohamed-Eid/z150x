package com.z150x.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Draws the shared ride picture on a real device in both languages, both shapes, with and without
 * a photo, and keeps the results in the app's files (share-test/) so they can be pulled and looked
 * at: `adb pull /sdcard/Android/data/com.z150x.app/files/share-test`.
 */
@RunWith(AndroidJUnit4::class)
class TripShareCardRenderTest {

    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun localized(tag: String): Context {
        val locale = Locale.forLanguageTag(tag)
        val config = Configuration(app.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return app.createConfigurationContext(config)
    }

    /** A winding ride of a few hundred points, roughly Cairo towards the south-east. */
    private fun ride(): Trip {
        val points = List(400) { i ->
            val t = i / 399.0
            TrackPoint(30.05 - t * 0.25, 31.35 + t * 0.2 + 0.03 * sin(t * 9.0), 1_796_000_000_000L + i * 10_800L, 12f)
        }
        return Trip(
            id = "1796000000000",
            start = points.first().time,
            end = points.last().time,
            distanceMeters = 42_640.0,
            movingTimeMs = 72 * 60_000L,
            maxSpeedMs = 24.2f,
            points = points,
        )
    }

    /** Stands in for a rider's photo: a bright sky over darker ground, the hard case for white text. */
    private fun photo(): Bitmap {
        val bitmap = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val paint = Paint()
        paint.shader = LinearGradient(
            0f, 0f, 0f, 1200f,
            intArrayOf(0xFFBFE3FF.toInt(), 0xFFFFE9B0.toInt(), 0xFF6B5A3C.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        Canvas(bitmap).drawRect(0f, 0f, 1600f, 1200f, paint)
        return bitmap
    }

    private fun draw(
        ctx: Context,
        format: TripShare.Format,
        hideEnds: Boolean,
        topSpeed: Boolean,
        photo: Bitmap?,
        name: String,
    ): Bitmap {
        val trip = ride()
        val bitmap = TripShareCard.render(
            format = format,
            segments = TripShare.visibleSegments(trip.points, hideEnds),
            markEnds = !hideEnds,
            text = TripShareCard.text(ctx, trip, topSpeed),
            fonts = TripShareCard.fonts(ctx),
            palette = TripShareCard.palette(ctx),
            photo = photo,
        )
        val dir = File(app.getExternalFilesDir(null) ?: app.cacheDir, "share-test").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(format.width, bitmap.width)
        assertEquals(format.height, bitmap.height)
        return bitmap
    }

    private fun hasColor(bitmap: Bitmap, color: Int): Boolean {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.any { it == color }
    }

    @Test
    fun drawsEveryVariant() {
        val previous = Locale.getDefault()
        // The ride has a weather note, so the picture carries a weather stat as well.
        TripWeather.put(app, ride().id, 23.6, 1)
        try {
            val route = TripShareCard.palette(app).route
            Locale.setDefault(Locale.ENGLISH)
            val en = localized("en")
            assertTrue(hasColor(draw(en, TripShare.Format.CARD, hideEnds = true, topSpeed = false, photo = null, name = "en-card"), route))
            assertTrue(hasColor(draw(en, TripShare.Format.STORY, hideEnds = false, topSpeed = true, photo = photo(), name = "en-story-photo"), route))

            Locale.setDefault(Locale.forLanguageTag("ar-u-nu-latn"))
            val ar = localized("ar-u-nu-latn")
            assertTrue(hasColor(draw(ar, TripShare.Format.CARD, hideEnds = false, topSpeed = true, photo = null, name = "ar-card"), route))
            assertTrue(hasColor(draw(ar, TripShare.Format.STORY, hideEnds = true, topSpeed = false, photo = photo(), name = "ar-story-photo"), route))
        } finally {
            Locale.setDefault(previous)
            TripWeather.remove(app, ride().id)
        }
    }

    @Test
    fun aRideHiddenEntirelySaysSoInsteadOfDrawingARoute() {
        val en = localized("en")
        val short = ride().let { it.copy(points = it.points.take(3)) }
        val bitmap = TripShareCard.render(
            format = TripShare.Format.CARD,
            segments = TripShare.visibleSegments(short.points, hideEnds = true),
            markEnds = false,
            text = TripShareCard.text(en, short, false),
            fonts = TripShareCard.fonts(en),
            palette = TripShareCard.palette(en),
            photo = null,
        )
        assertTrue(!hasColor(bitmap, TripShareCard.palette(en).route))
    }
}
