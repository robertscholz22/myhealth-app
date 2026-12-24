package com.myhealth.ui.activities

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.myhealth.domain.engine.activity.RouteProjection
import com.myhealth.resources.*
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.stringResource
import com.myhealth.domain.model.ActivitySession
import com.myhealth.domain.model.SportGroup
import com.myhealth.ui.common.charts.ChartSeries
import com.myhealth.ui.common.charts.LineChartCard
import com.myhealth.ui.common.charts.invertY
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.theme.PositiveGreen

/** Heart rate against elapsed minutes (PLAN P8.3). */
@Composable
internal fun HrChartCard(activity: ActivitySession) {
    LineChartCard(
        title = stringResource(Res.string.activity_chart_hr_title),
        series = listOf(ChartSeries(name = stringResource(Res.string.activity_chart_hr_series), points = hrPoints(activity.streams))),
        xLabels = minuteAxisLabels(activity.streams),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = stringResource(Res.string.activity_chart_hr_empty),
    )
}

/**
 * Runs get pace (min/km) on an **inverted** axis so a faster kilometre sits higher, rowing the same
 * in min/500 m (P32); everything else gets plain speed in km/h.
 */
@Composable
internal fun PaceOrSpeedChartCard(activity: ActivitySession) {
    val streams = activity.streams
    val distance = streams?.distanceMeters
    val speed = streams?.speedMps
    val isRow = activity.sportGroup == SportGroup.ROW
    val pace = when {
        streams == null || (activity.sportGroup != SportGroup.RUN && !isRow) -> null
        distance != null -> paceSeriesFromStream(streams.sampleOffsetsSec, distance)
        speed != null -> paceSeriesFromSpeed(streams.sampleOffsetsSec, speed)
        else -> null
    }
    if (pace != null) {
        LineChartCard(
            title = stringResource(if (isRow) Res.string.activity_chart_pace_500_title else Res.string.activity_chart_pace_title),
            series = listOf(ChartSeries(name = stringResource(Res.string.activity_chart_pace_series), points = pace.invertY())),
            xLabels = minuteAxisLabels(streams),
            yFormatter = { formatPaceAxis(if (isRow) -it / 2 else -it) },
            emptyMessage = stringResource(if (isRow) Res.string.activity_chart_speed_empty else Res.string.activity_chart_pace_empty),
        )
    } else {
        LineChartCard(
            title = stringResource(Res.string.activity_chart_speed_title),
            series = listOf(ChartSeries(name = stringResource(Res.string.activity_chart_speed_series), points = speedPoints(streams))),
            xLabels = minuteAxisLabels(streams),
            yFormatter = { fmtDecimal(it, 1) },
            emptyMessage = stringResource(Res.string.activity_chart_speed_empty),
        )
    }
}

/** Power over elapsed minutes, when the ride carries a `powerW` stream (PLAN "UI.", P12.4). */
@Composable
internal fun PowerChartCard(activity: ActivitySession) {
    LineChartCard(
        title = stringResource(Res.string.activity_chart_power_title),
        series = listOf(ChartSeries(name = stringResource(Res.string.activity_chart_power_series), points = powerPoints(activity.streams))),
        xLabels = minuteAxisLabels(activity.streams),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = stringResource(Res.string.activity_chart_power_empty),
    )
}

@Composable
internal fun AltitudeChartCard(activity: ActivitySession) {
    LineChartCard(
        title = stringResource(Res.string.activity_chart_altitude_title),
        series = listOf(ChartSeries(name = stringResource(Res.string.activity_chart_altitude_series), points = altitudePoints(activity.streams))),
        xLabels = minuteAxisLabels(activity.streams),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = stringResource(Res.string.activity_chart_altitude_empty),
    )
}

/** Plan 05 (Task 5.4): Cadence chart when `streams.cadenceSpm` is present. */
@Composable
internal fun CadenceChartCard(activity: ActivitySession) {
    val isRow = activity.sportGroup == SportGroup.ROW
    val unit = if (activity.sportGroup == SportGroup.CYCLE) "rpm" else "spm"
    LineChartCard(
        title = stringResource(if (isRow) Res.string.activity_detail_stroke_rate_label else Res.string.activity_chart_cadence_title),
        series = listOf(
            ChartSeries(
                name = "${stringResource(if (isRow) Res.string.activity_detail_stroke_rate_label else Res.string.activity_chart_cadence_series)} ($unit)",
                points = cadencePoints(activity.streams),
            ),
        ),
        xLabels = minuteAxisLabels(activity.streams),
        yFormatter = { fmtDecimal(it, 0) },
        emptyMessage = stringResource(Res.string.activity_chart_cadence_empty),
    )
}

/**
 * Plan 05 (Task 5.4): 100% offline Compose Canvas GPS Route Preview with start/finish markers,
 * km split dots, and an `"Export GPX"` action. Zero Google Maps SDK dependency.
 */
@Composable
internal fun RouteMapCard(
    activity: ActivitySession,
    onExportGpx: (String) -> Unit,
) {
    val track = activity.streams?.latLngE7 ?: return
    val projected = remember(track, activity.streams.distanceMeters) {
        RouteProjection.project(track, activity.streams.distanceMeters)
    } ?: return
    val lineColor = MaterialTheme.colorScheme.primary
    val splitColor = MaterialTheme.colorScheme.secondary
    val finishColor = MaterialTheme.colorScheme.error

    SectionCard(
        title = stringResource(Res.string.activity_chart_route_title),
        action = {
            TextButton(
                onClick = {
                    RouteProjection.toGpxXml(activity)?.let(onExportGpx)
                },
            ) {
                Text(stringResource(Res.string.activity_chart_route_export_gpx))
            }
        },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp),
        ) {
            val pad = 16.dp.toPx()
            val w = (size.width - pad * 2).coerceAtLeast(1f)
            val h = (size.height - pad * 2).coerceAtLeast(1f)
            val path = Path()
            projected.points.forEachIndexed { idx, pt ->
                val px = pad + pt.x * w
                val py = pad + pt.y * h
                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            projected.splits.forEach { split ->
                drawCircle(
                    color = splitColor,
                    radius = 3.dp.toPx(),
                    center = Offset(pad + split.x * w, pad + split.y * h),
                )
            }
            val start = projected.points.first()
            val end = projected.points.last()
            drawCircle(
                color = PositiveGreen,
                radius = 5.dp.toPx(),
                center = Offset(pad + start.x * w, pad + start.y * h),
            )
            drawCircle(
                color = finishColor,
                radius = 5.dp.toPx(),
                center = Offset(pad + end.x * w, pad + end.y * h),
            )
        }
    }
}
