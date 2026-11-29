package com.z150x.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import java.util.Locale
import kotlin.math.max

/**
 * Draws the picture a rider shares for one ride: the route, the distance, a few numbers and the
 * Z150X mark, on the app's dark ground or over one of the rider's own photos.
 *
 * Everything is drawn here with a [Canvas] at a fixed 1080-wide size, so the picture looks the same
 * on every phone and never depends on what is on screen. No map tiles and no place names: the
 * route's shape is all that is shown of where the ride went.
 */
object TripShareCard {

    class Stat(val label: String, val value: String)

    /** The words on the picture, already in the rider's language. */
    class Text(
        val distance: String,
        val distanceUnit: String,
        val date: String,
        val stats: List<Stat>,
        val footerStart: String,
        val footerEnd: String,
        val routeHidden: String,
        val rtl: Boolean,
    )

    class Fonts(
        /** Always the Latin display face: the "Z150X" mark is not translated. */
        val wordmark: Typeface,
        val display: Typeface,
        val bold: Typeface,
        val regular: Typeface,
    )

    class Palette(
        val ground: Int,
        val panel: Int,
        val outline: Int,
        val primary: Int,
        val secondary: Int,
        val route: Int,
        val routeShade: Int,
    )

    fun text(ctx: Context, trip: Trip, showTopSpeed: Boolean): Text {
        val (hours, minutes) = TripShare.durationParts(trip.movingTimeMs)
        val time = if (hours > 0) {
            ctx.getString(R.string.share_dur_hm, hours, minutes)
        } else {
            ctx.getString(R.string.share_dur_m, minutes)
        }
        val stats = ArrayList<Stat>(MAX_STATS)
        stats += Stat(ctx.getString(R.string.share_stat_time), time)
        stats += Stat(
            ctx.getString(R.string.share_stat_avg),
            ctx.getString(R.string.code_unit_kmh, trip.avgKmh.toString()),
        )
        if (showTopSpeed) {
            stats += Stat(
                ctx.getString(R.string.share_stat_top),
                ctx.getString(R.string.code_unit_kmh, trip.maxKmh.toString()),
            )
        }
        TripWeather.get(ctx, trip.id)?.let { note ->
            val degrees = WeatherText.degrees(note.tempC)
            val sky = WeatherText.sky(ctx, note.code)
            stats += Stat(
                ctx.getString(R.string.share_stat_weather),
                if (sky != null) ctx.getString(R.string.share_weather_value, degrees, sky)
                else ctx.getString(R.string.wx_temp, degrees),
            )
        }
        return Text(
            distance = TripShare.distanceNumber(trip.distanceKm),
            distanceUnit = ctx.getString(R.string.share_unit_km),
            date = trip.dateText(),
            stats = stats,
            footerStart = ctx.getString(R.string.share_footer_bike),
            footerEnd = ctx.getString(R.string.share_footer_app),
            routeHidden = ctx.getString(R.string.share_route_hidden),
            rtl = ctx.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL,
        )
    }

    // The English context below only picks the default font file, which is in the base APK on every
    // install; no language split is needed for it.
    @SuppressLint("AppBundleLocaleChanges")
    fun fonts(ctx: Context): Fonts {
        fun font(c: Context, id: Int, fallback: Typeface): Typeface =
            try { ResourcesCompat.getFont(c, id) ?: fallback } catch (_: Exception) { fallback }
        // In Arabic the same font names resolve to Cairo (res/font-ar). The mark stays in Barlow.
        val latin = ctx.createConfigurationContext(
            Configuration(ctx.resources.configuration).apply { setLocale(Locale.ENGLISH) },
        )
        return Fonts(
            wordmark = font(latin, R.font.barlow_condensed_extrabold_italic, Typeface.DEFAULT_BOLD),
            display = font(ctx, R.font.barlow_condensed_extrabold_italic, Typeface.DEFAULT_BOLD),
            bold = font(ctx, R.font.barlow_bold, Typeface.DEFAULT_BOLD),
            regular = font(ctx, R.font.barlow_medium, Typeface.DEFAULT),
        )
    }

    fun palette(ctx: Context) = Palette(
        ground = ContextCompat.getColor(ctx, R.color.bg),
        panel = ContextCompat.getColor(ctx, R.color.hero),
        outline = ContextCompat.getColor(ctx, R.color.outline),
        primary = ContextCompat.getColor(ctx, R.color.text_primary),
        secondary = ContextCompat.getColor(ctx, R.color.text_secondary),
        route = ContextCompat.getColor(ctx, R.color.brand_orange),
        routeShade = ROUTE_SHADE,
    )

    /**
     * @param segments the parts of the track to draw, from [TripShare.visibleSegments]
     * @param markEnds draw the start and finish dots; off when the ends are hidden, where the dots
     *   would only mark where the track was cut
     * @param photo the rider's own picture to put behind everything, or null for the dark ground
     */
    fun render(
        format: TripShare.Format,
        segments: List<List<TrackPoint>>,
        markEnds: Boolean,
        text: Text,
        fonts: Fonts,
        palette: Palette,
        photo: Bitmap?,
    ): Bitmap {
        val w = format.width
        val h = format.height
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val onPhoto = photo != null
        if (photo != null) {
            drawCover(canvas, photo, w, h)
            drawScrim(canvas, w, h)
        } else {
            canvas.drawColor(palette.ground)
        }
        val quiet = if (onPhoto) ON_PHOTO_QUIET else palette.secondary

        // A story keeps clear of the bars the story apps draw over the top and bottom.
        val story = format == TripShare.Format.STORY
        val insetTop = if (story) 250f else 72f
        val insetBottom = if (story) 200f else 60f
        val startX = if (text.rtl) w - MARGIN else MARGIN
        val endX = if (text.rtl) MARGIN else w - MARGIN
        val alignStart = if (text.rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        val alignEnd = if (text.rtl) Paint.Align.LEFT else Paint.Align.RIGHT
        val contentW = w - 2 * MARGIN

        val headerBase = insetTop + 64f
        val routeTop = insetTop + 110f
        val footerBase = h - insetBottom - 10f
        val dividerY = footerBase - 60f
        val statValueBase = dividerY - 44f
        val statLabelBase = statValueBase - 62f
        val numberBase = statLabelBase - 70f
        val numberSize = if (story) 210f else 190f
        val routeBottom = numberBase - numberSize * 0.8f - 40f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

        // Header: the mark and the date.
        paint.typeface = fonts.wordmark
        paint.textSize = 76f
        paint.color = palette.primary
        paint.textAlign = alignStart
        canvas.drawText(WORDMARK, startX, headerBase, paint)
        paint.typeface = fonts.regular
        paint.textSize = 38f
        paint.color = quiet
        paint.textAlign = alignEnd
        canvas.drawText(text.date, endX, headerBase, paint)

        // Route.
        val box = RectF(MARGIN, routeTop, w - MARGIN, routeBottom)
        if (!onPhoto) {
            paint.style = Paint.Style.FILL
            paint.color = palette.panel
            canvas.drawRoundRect(box, 48f, 48f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = palette.outline
            canvas.drawRoundRect(box, 48f, 48f, paint)
            paint.style = Paint.Style.FILL
        }
        drawRoute(canvas, segments, markEnds, box, palette, onPhoto, text.routeHidden, fonts, quiet)

        // The distance, as large as it goes.
        paint.style = Paint.Style.FILL
        paint.typeface = fonts.display
        paint.textSize = numberSize
        paint.color = palette.primary
        paint.textAlign = alignStart
        canvas.drawText(text.distance, startX, numberBase, paint)
        val numberW = paint.measureText(text.distance)
        paint.textSize = 76f
        paint.color = quiet
        canvas.drawText(
            text.distanceUnit,
            if (text.rtl) startX - numberW - 22f else startX + numberW + 22f,
            numberBase,
            paint,
        )

        // Stats, on a three-column grid for two or three of them and four columns for four.
        val shown = text.stats.take(MAX_STATS)
        val columnW = contentW / shown.size.coerceAtLeast(3)
        // One size for the whole row: the longest label and the longest value set it for all.
        paint.typeface = fonts.regular
        val labelSize = shown.minOfOrNull { fit(paint, it.label, 30f, columnW - 24f) } ?: 30f
        paint.typeface = fonts.bold
        val valueSize = shown.minOfOrNull { fit(paint, it.value, 48f, columnW - 24f) } ?: 48f
        shown.forEachIndexed { i, stat ->
            val x = if (text.rtl) startX - i * columnW else startX + i * columnW
            paint.textAlign = alignStart
            paint.typeface = fonts.regular
            paint.color = quiet
            paint.textSize = labelSize
            canvas.drawText(stat.label, x, statLabelBase, paint)
            paint.typeface = fonts.bold
            paint.color = palette.primary
            paint.textSize = valueSize
            canvas.drawText(stat.value, x, statValueBase, paint)
        }

        // Footer.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (onPhoto) ON_PHOTO_LINE else palette.outline
        canvas.drawLine(MARGIN, dividerY, w - MARGIN, dividerY, paint)
        paint.style = Paint.Style.FILL
        paint.typeface = fonts.regular
        paint.color = quiet
        paint.textSize = 32f
        val footerW = paint.measureText(text.footerStart) + paint.measureText(text.footerEnd)
        if (footerW > contentW - 40f) paint.textSize = 32f * (contentW - 40f) / footerW
        paint.textAlign = alignStart
        canvas.drawText(text.footerStart, startX, footerBase, paint)
        paint.textAlign = alignEnd
        canvas.drawText(text.footerEnd, endX, footerBase, paint)

        return bitmap
    }

    private fun drawRoute(
        canvas: Canvas,
        segments: List<List<TrackPoint>>,
        markEnds: Boolean,
        box: RectF,
        palette: Palette,
        onPhoto: Boolean,
        hiddenText: String,
        fonts: Fonts,
        quiet: Int,
    ) {
        val inset = 84f
        val projector = TripShare.projector(
            segments, box.left + inset, box.top + inset, box.right - inset, box.bottom - inset,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (projector == null) {
            paint.typeface = fonts.regular
            paint.textSize = 40f
            paint.color = quiet
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(hiddenText, box.centerX(), box.centerY() + 14f, paint)
            return
        }
        val path = Path()
        val budget = max(2, MAX_ROUTE_POINTS / segments.size)
        for (segment in segments) {
            val points = TripShare.thin(segment, budget)
            path.moveTo(projector.x(points[0]), projector.y(points[0]))
            for (i in 1 until points.size) path.lineTo(projector.x(points[i]), projector.y(points[i]))
        }
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        // A darker line under the route keeps it readable on any photo.
        paint.strokeWidth = 28f
        paint.color = if (onPhoto) ON_PHOTO_ROUTE_SHADE else palette.routeShade
        canvas.drawPath(path, paint)
        paint.strokeWidth = 12f
        paint.color = palette.route
        canvas.drawPath(path, paint)

        if (!markEnds) return
        val first = segments.first().first()
        val last = segments.last().last()
        // Start is a ring and finish a filled dot: told apart by shape, not only by colour.
        paint.style = Paint.Style.FILL
        paint.color = if (onPhoto) Color.BLACK else palette.panel
        canvas.drawCircle(projector.x(first), projector.y(first), 17f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 7f
        paint.color = palette.primary
        canvas.drawCircle(projector.x(first), projector.y(first), 17f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(projector.x(last), projector.y(last), 20f, paint)
    }

    /** The photo scaled to fill the picture, cropped around its centre. */
    private fun drawCover(canvas: Canvas, photo: Bitmap, w: Int, h: Int) {
        val scale = max(w.toFloat() / photo.width, h.toFloat() / photo.height)
        val srcW = (w / scale).toInt().coerceIn(1, photo.width)
        val srcH = (h / scale).toInt().coerceIn(1, photo.height)
        val left = (photo.width - srcW) / 2
        val top = (photo.height - srcH) / 2
        canvas.drawBitmap(
            photo,
            Rect(left, top, left + srcW, top + srcH),
            Rect(0, 0, w, h),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
    }

    /** Darkens the photo, most where the words sit, so white text reads on a bright sky. */
    private fun drawScrim(canvas: Canvas, w: Int, h: Int) {
        val paint = Paint()
        paint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xB3000000.toInt(), 0x4D000000, 0x66000000, 0xE6000000.toInt()),
            floatArrayOf(0f, 0.28f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    /** [size], or smaller if [value] in the paint's typeface would be wider than [maxWidth]. */
    private fun fit(paint: Paint, value: String, size: Float, maxWidth: Float): Float {
        paint.textSize = size
        val width = paint.measureText(value)
        return if (width > maxWidth && width > 0f) size * maxWidth / width else size
    }

    private const val WORDMARK = "Z150X"
    private const val MARGIN = 72f
    private const val MAX_ROUTE_POINTS = 1200
    private const val MAX_STATS = 4
    private const val ROUTE_SHADE = 0xFF5A1410.toInt()
    private const val ON_PHOTO_QUIET = 0xFFE4E4E7.toInt()
    private const val ON_PHOTO_LINE = 0x66FFFFFF
    private const val ON_PHOTO_ROUTE_SHADE = 0xB3000000.toInt()
}
