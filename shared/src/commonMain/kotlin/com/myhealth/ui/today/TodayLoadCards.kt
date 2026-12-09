package com.myhealth.ui.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myhealth.domain.engine.strength.MuscleLoadState
import com.myhealth.domain.model.DailyLoad
import com.myhealth.domain.model.RecoveryBand
import com.myhealth.resources.*
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.StatusPill
import com.myhealth.ui.common.fmtDecimal
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.load.acwrZoneOf
import com.myhealth.ui.load.color
import com.myhealth.ui.load.flagExplanation
import com.myhealth.ui.load.labelRes
import com.myhealth.ui.load.recoveryBandLabel
import com.myhealth.ui.load.todayMuscleLoadHint
import com.myhealth.ui.theme.LocalMyHealthColors

/**
 * Side-by-side Bento pair for Today: Recovery (emphasized hero tile) + Training load (ACWR & ATL/CTL).
 * Both tiles stay equal height so Today stays glanceable without scrolling.
 */
@Composable
internal fun TodayRecoveryAndLoadRow(
    load: DailyLoad?,
    topFlag: String?,
    weeklyTrimp: Double,
    muscleLoad: MuscleLoadState?,
    onOpenLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecoveryTile(
            load = load,
            topFlag = topFlag,
            onOpenLoad = onOpenLoad,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        LoadTile(
            load = load,
            weeklyTrimp = weeklyTrimp,
            muscleLoad = muscleLoad,
            onOpenLoad = onOpenLoad,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

@Composable
private fun RecoveryTile(
    load: DailyLoad?,
    topFlag: String?,
    onOpenLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = LocalMyHealthColors.current
    SectionCard(
        title = stringResource(Res.string.today_recovery_title),
        modifier = modifier.clickable(onClick = onOpenLoad),
        emphasized = load?.recoveryScore != null,
        compact = true,
        action = load?.recoveryScore?.let {
            {
                val (bg, fg, dot) = when (load.recoveryBand) {
                    RecoveryBand.FRESH, RecoveryBand.GOOD -> Triple(ext.positiveContainer, ext.onPositiveContainer, ext.positive)
                    RecoveryBand.MODERATE -> Triple(ext.warningContainer, ext.onWarningContainer, ext.warning)
                    RecoveryBand.FATIGUED, RecoveryBand.STRAINED -> Triple(ext.cautionContainer, ext.onCautionContainer, ext.caution)
                    null -> Triple(
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer,
                        MaterialTheme.colorScheme.secondary,
                    )
                }
                StatusPill(
                    text = recoveryBandLabel(load.recoveryBand),
                    containerColor = bg,
                    contentColor = fg,
                    dotColor = dot,
                )
            }
        },
    ) {
        if (load?.recoveryScore == null) {
            Text(
                text = stringResource(Res.string.today_recovery_no_data),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            return@SectionCard
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${load.recoveryScore}", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "/ 100",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        val subtitle = topFlag?.let { flagExplanation(it) } ?: stringResource(
            Res.string.today_confidence_label,
            fmtDecimal(load.recoveryConfidence * 100, 0),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LoadTile(
    load: DailyLoad?,
    weeklyTrimp: Double,
    muscleLoad: MuscleLoadState?,
    onOpenLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(
        title = stringResource(Res.string.today_load_title),
        modifier = modifier.clickable(onClick = onOpenLoad),
        compact = true,
    ) {
        if (load == null) {
            Text(
                text = stringResource(Res.string.today_load_no_data),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            return@SectionCard
        }
        val zone = acwrZoneOf(load.acwr)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = load.acwr?.let { fmtDecimal(it, 2) } ?: "—",
                style = MaterialTheme.typography.headlineMedium,
                color = zone?.color() ?: MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(Res.string.today_acwr_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val muscleHint = muscleLoad?.let(::todayMuscleLoadHint)?.let { stringResource(it.labelRes()) }
        val metaLine = muscleHint
            ?: "${stringResource(Res.string.today_atl_label)} ${fmtDecimal(load.atl, 0)} · " +
                "${stringResource(Res.string.today_ctl_label)} ${fmtDecimal(load.ctl, 0)} · " +
                "${fmtDecimal(weeklyTrimp, 0)} AU"
        Text(
            text = metaLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
