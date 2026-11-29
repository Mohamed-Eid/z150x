package com.z150x.app

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What a shared ride picture is made of, worked out from a [Trip] without any Android drawing, so
 * it can be unit-tested: which parts of the track may be shown, where they land in the picture, and
 * how the numbers read. [TripShareCard] does the drawing.
 */
object TripShare {

    /** The two picture shapes: a 4:5 post and a 9:16 story. */
    enum class Format(val width: Int, val height: Int) {
        CARD(1080, 1350),
        STORY(1080, 1920),
    }

    /** With "hide start and end" on, nothing closer than this to either end of the ride is drawn. */
    const val HIDE_RADIUS_M = 300.0

    /**
     * The pieces of the track that may be drawn.
     *
     * With [hideEnds], every point within [radiusM] of where the ride started or stopped is left
     * out — a straight-line radius, not the first and last stretch of the path, so a ride that
     * comes back past its own start (home, out, and home again) does not draw the street it began
     * on. That can cut the track into several pieces; a ride that never leaves the radius has none.
     */
    fun visibleSegments(
        points: List<TrackPoint>,
        hideEnds: Boolean,
        radiusM: Double = HIDE_RADIUS_M,
    ): List<List<TrackPoint>> {
        if (points.size < 2) return emptyList()
        if (!hideEnds) return listOf(points)
        val first = points.first()
        val last = points.last()
        val out = ArrayList<List<TrackPoint>>()
        var piece = ArrayList<TrackPoint>()
        for (p in points) {
            if (meters(p, first) <= radiusM || meters(p, last) <= radiusM) {
                if (piece.size >= 2) out.add(piece)
                piece = ArrayList()
            } else {
                piece.add(p)
            }
        }
        if (piece.size >= 2) out.add(piece)
        return out
    }

    /** Great-circle distance in metres. */
    fun meters(a: TrackPoint, b: TrackPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(h)))
    }

    /** Moving time as whole hours and minutes. */
    fun durationParts(movingTimeMs: Long): Pair<Int, Int> {
        val minutes = (movingTimeMs.coerceAtLeast(0) / 60_000).toInt()
        return minutes / 60 to minutes % 60
    }

    /** The headline distance: one decimal below 100 km, none from there up. Western digits. */
    fun distanceNumber(km: Double): String =
        String.format(Locale.US, if (km < 99.95) "%.1f" else "%.0f", km.coerceAtLeast(0.0))

    /**
     * Maps track points into the box ([left], [top])–([right], [bottom]), keeping the route's shape
     * (equirectangular, with cos(latitude) so east–west is not stretched) and centring it.
     * Null when there is nothing to place.
     */
    fun projector(
        segments: List<List<TrackPoint>>,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ): Projector? {
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var count = 0
        for (segment in segments) for (p in segment) {
            minLat = min(minLat, p.lat)
            maxLat = max(maxLat, p.lat)
            minLon = min(minLon, p.lon)
            maxLon = max(maxLon, p.lon)
            count++
        }
        if (count < 2 || right <= left || bottom <= top) return null
        val cosLat = cos(Math.toRadians((minLat + maxLat) / 2)).coerceAtLeast(0.2)
        val spanX = ((maxLon - minLon) * cosLat).coerceAtLeast(1e-7)
        val spanY = (maxLat - minLat).coerceAtLeast(1e-7)
        val boxW = (right - left).toDouble()
        val boxH = (bottom - top).toDouble()
        val scale = min(boxW / spanX, boxH / spanY)
        return Projector(
            minLon = minLon,
            maxLat = maxLat,
            cosLat = cosLat,
            scale = scale,
            originX = left + (boxW - spanX * scale) / 2,
            originY = top + (boxH - spanY * scale) / 2,
        )
    }

    class Projector internal constructor(
        private val minLon: Double,
        private val maxLat: Double,
        private val cosLat: Double,
        private val scale: Double,
        private val originX: Double,
        private val originY: Double,
    ) {
        fun x(p: TrackPoint): Float = (originX + (p.lon - minLon) * cosLat * scale).toFloat()
        fun y(p: TrackPoint): Float = (originY + (maxLat - p.lat) * scale).toFloat()
    }

    /** At most [maxPoints] points, evenly spread, always keeping the first and the last. */
    fun thin(points: List<TrackPoint>, maxPoints: Int): List<TrackPoint> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        return List(maxPoints) { i -> points[(i * step).toInt().coerceIn(0, points.lastIndex)] }
    }

    private const val EARTH_RADIUS_M = 6_371_000.0
}
