package com.myhealth.domain.engine.activity

import com.myhealth.domain.model.ActivitySession
import com.myhealth.domain.model.GeoPoint
import com.myhealth.domain.util.NumberFormat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.time.Instant

/** A projected GPS point normalized into `[0, 1] x [0, 1]` with `y = 0` at north (Canvas top). */
data class ProjectedPoint(
    val x: Float,
    val y: Float,
    val sourceIndex: Int,
)

/** One km (or split) tick along the projected polyline. */
data class RouteSplitMarker(
    val km: Int,
    val x: Float,
    val y: Float,
)

/** Result of projecting a GPS track onto an offline Canvas coordinate space. */
data class ProjectedRoute(
    val points: List<ProjectedPoint>,
    val splits: List<RouteSplitMarker>,
    val minLatDeg: Double,
    val maxLatDeg: Double,
    val minLngDeg: Double,
    val maxLngDeg: Double,
)

/**
 * Pure KMP GPS route projection & GPX 1.1 export (Plan 05, Task 5.4).
 *
 * Uses equirectangular-cos(midLat) projection so east-west distances match north-south distances
 * without distorting shapes at northern/southern latitudes, and preserves aspect ratio inside the
 * normalized `[0, 1]` box. Zero Android / Google Maps SDK dependencies.
 */
object RouteProjection {

    private const val E7_SCALE = 1e7
    private const val DEFAULT_MAX_POINTS = 600

    fun project(
        track: List<GeoPoint>,
        distanceMeters: DoubleArray? = null,
        maxPoints: Int = DEFAULT_MAX_POINTS,
    ): ProjectedRoute? {
        val valid = track.withIndex().filter { (_, pt) ->
            pt.latE7 != 0 || pt.lngE7 != 0
        }
        if (valid.size < 2) return null

        val lats = valid.map { it.value.latE7 / E7_SCALE }
        val lngs = valid.map { it.value.lngE7 / E7_SCALE }
        val minLat = lats.min()
        val maxLat = lats.max()
        val minLng = lngs.min()
        val maxLng = lngs.max()

        val midLatRad = ((minLat + maxLat) * 0.5) * (PI / 180.0)
        val cosLat = cos(midLatRad).coerceAtLeast(0.05)

        val spanX = (maxLng - minLng) * cosLat
        val spanY = maxLat - minLat
        val scale = max(spanX, spanY).takeIf { it > 1e-7 } ?: 1.0
        val offsetX = (1.0 - spanX / scale) * 0.5
        val offsetY = (1.0 - spanY / scale) * 0.5

        fun mapPoint(index: Int, pt: GeoPoint): ProjectedPoint {
            val lat = pt.latE7 / E7_SCALE
            val lng = pt.lngE7 / E7_SCALE
            val x = (offsetX + ((lng - minLng) * cosLat) / scale).toFloat().coerceIn(0f, 1f)
            val y = (offsetY + (maxLat - lat) / scale).toFloat().coerceIn(0f, 1f)
            return ProjectedPoint(x = x, y = y, sourceIndex = index)
        }

        val stride = max(1, valid.size / maxPoints.coerceAtLeast(2))
        val sampled = buildList {
            valid.forEachIndexed { idx, (origIndex, pt) ->
                if (idx == 0 || idx == valid.lastIndex || idx % stride == 0) {
                    add(mapPoint(origIndex, pt))
                }
            }
        }

        val splits = buildList {
            if (distanceMeters != null && distanceMeters.size == track.size) {
                var nextKm = 1
                for ((origIndex, pt) in valid) {
                    val d = distanceMeters[origIndex]
                    while (d >= nextKm * 1000.0) {
                        val mapped = mapPoint(origIndex, pt)
                        add(RouteSplitMarker(km = nextKm, x = mapped.x, y = mapped.y))
                        nextKm++
                    }
                }
            }
        }

        return ProjectedRoute(
            points = sampled,
            splits = splits,
            minLatDeg = minLat,
            maxLatDeg = maxLat,
            minLngDeg = minLng,
            maxLngDeg = maxLng,
        )
    }

    /** Generates a standard GPX 1.1 XML string for sharing/exporting an activity's GPS track. */
    fun toGpxXml(session: ActivitySession): String? {
        val streams = session.streams ?: return null
        val track = streams.latLngE7 ?: return null
        if (track.isEmpty()) return null
        val name = xmlEscape(session.title?.takeIf { it.isNotBlank() } ?: session.sportType.name)
        val startIso = Instant.fromEpochMilliseconds(session.startAtMillis).toString()
        val offsets = streams.sampleOffsetsSec
        val alt = streams.altitudeM
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<gpx version=\"1.1\" creator=\"MyHealth\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            append("  <metadata><name>").append(name).append("</name><time>").append(startIso).append("</time></metadata>\n")
            append("  <trk>\n")
            append("    <name>").append(name).append("</name>\n")
            append("    <trkseg>\n")
            track.forEachIndexed { idx, pt ->
                if (pt.latE7 == 0 && pt.lngE7 == 0) return@forEachIndexed
                val lat = NumberFormat.fixed(pt.latE7 / E7_SCALE, 6)
                val lng = NumberFormat.fixed(pt.lngE7 / E7_SCALE, 6)
                append("      <trkpt lat=\"").append(lat).append("\" lon=\"").append(lng).append("\">")
                alt?.getOrNull(idx)?.let { ele ->
                    append("<ele>").append(NumberFormat.fixed(ele, 1)).append("</ele>")
                }
                val offsetSec = offsets.getOrNull(idx) ?: idx
                val ts = Instant.fromEpochMilliseconds(session.startAtMillis + offsetSec * 1_000L).toString()
                append("<time>").append(ts).append("</time>")
                append("</trkpt>\n")
            }
            append("    </trkseg>\n")
            append("  </trk>\n")
            append("</gpx>\n")
        }
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
