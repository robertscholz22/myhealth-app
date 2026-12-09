package com.myhealth.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import com.myhealth.resources.*
import com.myhealth.ui.common.mathRound
import com.myhealth.ui.common.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.myhealth.domain.engine.load.HrZoneModel
import com.myhealth.domain.model.EventOccurrence
import com.myhealth.domain.model.Intensity
import com.myhealth.domain.model.PlannedSession
import com.myhealth.domain.model.PlannedStatus
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportType
import com.myhealth.domain.model.SuggestedSession
import com.myhealth.ui.calendar.displayName
import com.myhealth.ui.calendar.formatMinuteOfDay
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.SportIcon
import com.myhealth.ui.common.StatusPill
import com.myhealth.ui.theme.LocalMyHealthColors
import com.myhealth.ui.theme.MyHealthTheme
import com.myhealth.ui.training.TargetZoneChip
import com.myhealth.ui.training.WorkoutStructureSection
import com.myhealth.ui.training.formatPaceSecPerKm
import com.myhealth.ui.training.label
import com.myhealth.ui.training.StaleSuggestionsHint
import com.myhealth.ui.training.plannedSessionSubtitle

/**
 * "Today's plan" (PLAN §4.2 Today (Home), section 2), in the three states the day can be in:
 *
 * 1. **Planned sessions exist** — each one with its sport, type, intensity, duration and status,
 *    plus the single action that matters on the day itself: mark it done.
 * 2. **Nothing planned but a proposal is waiting** — the best-scoring suggestion for today from
 *    the latest `PROPOSED` batch, with its leading rationale line and a way into the review.
 * 3. **Neither** — an invitation to generate a week, which opens the training screen.
 *
 * On top of any of the three, [isStale] (POLISH-8) says the open `PROPOSED` batch was generated
 * before the calendar changed: the card then leads with a "Calendar changed — regenerate" hint
 * that opens the training screen, where the suggester actually runs.
 */
@Composable
fun TodayPlanCard(
    planned: List<PlannedSession>,
    suggested: SuggestedSession?,
    isStale: Boolean = false,
    hrZoneModel: HrZoneModel? = null,
    /** P26.5: video workouts by id — their rows get "Watch video" and the workout name. */
    videoWorkouts: Map<Long, com.myhealth.domain.model.StrengthWorkout> = emptyMap(),
    onMarkDone: (Long) -> Unit,
    onReviewSuggestions: () -> Unit,
    onOpenTraining: () -> Unit,
    modifier: Modifier = Modifier,
    /** P30: a tap on a planned row opens its session screen. */
    onOpenSession: (Long) -> Unit = {},
    /** Plan 02: today's calendar events and nearest key event in the next 48 hours. */
    todayEvents: List<EventOccurrence> = emptyList(),
    upcomingKeyEvent: EventOccurrence? = null,
    todayEpochDay: Long = 0L,
    onEditEvent: (eventId: Long, occurrenceDay: Long) -> Unit = { _, _ -> },
) {
    SectionCard(
        title = stringResource(Res.string.today_plan_title),
        modifier = modifier,
        compact = true,
        action = {
            TextButton(
                onClick = onOpenTraining,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(stringResource(Res.string.today_plan_action))
            }
        },
    ) {
        if (isStale) StaleSuggestionsHint(onRegenerate = onOpenTraining)
        if (upcomingKeyEvent != null && todayEpochDay > 0L) {
            val daysAhead = upcomingKeyEvent.occurrenceDay - todayEpochDay
            val label = when (daysAhead) {
                1L -> stringResource(Res.string.today_key_event_tomorrow, upcomingKeyEvent.effectiveTitle)
                2L -> stringResource(Res.string.today_key_event_in_two_days, upcomingKeyEvent.effectiveTitle)
                else -> null
            }
            if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        onEditEvent(upcomingKeyEvent.eventId, upcomingKeyEvent.occurrenceDay)
                    },
                )
            }
        }
        if (todayEvents.isNotEmpty()) {
            todayEvents.forEach { occurrence ->
                TodayEventRow(occurrence) { onEditEvent(occurrence.eventId, occurrence.occurrenceDay) }
            }
        }
        when {
            planned.isNotEmpty() -> planned.forEach { PlannedRow(it, hrZoneModel, onMarkDone, it.workoutId?.let(videoWorkouts::get), onOpenSession) }
            suggested != null -> SuggestedRow(suggested, hrZoneModel, onReviewSuggestions, suggested.workoutId?.let(videoWorkouts::get))
            todayEvents.isEmpty() -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.today_plan_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    FilledTonalButton(
                        onClick = onOpenTraining,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.training_generate_suggestions),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayEventRow(occurrence: EventOccurrence, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistChip(onClick = onClick, label = { Text(occurrence.type.displayName()) })
                Text(
                    text = formatMinuteOfDay(occurrence.effectiveStartMinuteOfDay)
                        ?: stringResource(Res.string.daydetail_all_day),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = occurrence.effectiveTitle,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlannedRow(
    session: PlannedSession,
    hrZoneModel: HrZoneModel?,
    onMarkDone: (Long) -> Unit,
    video: com.myhealth.domain.model.StrengthWorkout? = null,
    onOpen: (Long) -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onOpen(session.id) }.testTag("today_planned_${session.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SportIcon(session.sportType.group, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = session.sessionType.displayName(),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IntensityStatusPill(session.intensity)
            }
            Text(
                text = plannedSessionSubtitle(session, linkedLabel = stringResource(Res.string.training_session_linked)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TargetZoneChip(session.sessionType, hrZoneModel)
            WorkoutStructureSection(session.structureJson)
            video?.let {
                Text(
                    text = stringResource(Res.string.session_workout_format, it.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                it.videoUrl?.let { url -> com.myhealth.ui.strength.WatchVideoButton(url) }
            }
        }
        if (session.status == PlannedStatus.PLANNED) {
            TextButton(onClick = { onMarkDone(session.id) }) { Text(stringResource(Res.string.today_mark_done)) }
        }
    }
}

@Composable
private fun IntensityStatusPill(intensity: Intensity) {
    val ext = LocalMyHealthColors.current
    val (bg, fg) = when (intensity) {
        Intensity.RECOVERY, Intensity.LOW -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        Intensity.MODERATE -> ext.warningContainer to ext.onWarningContainer
        Intensity.HIGH, Intensity.MAX -> ext.cautionContainer to ext.onCautionContainer
    }
    StatusPill(text = intensity.label(), containerColor = bg, contentColor = fg)
}

@Composable
private fun SuggestedRow(
    session: SuggestedSession,
    hrZoneModel: HrZoneModel?,
    onReviewSuggestions: () -> Unit,
    video: com.myhealth.domain.model.StrengthWorkout? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SportIcon(session.sportType.group, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = session.sessionType.displayName(),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IntensityStatusPill(session.intensity)
            }
            Text(
                text = listOfNotNull(
                    stringResource(Res.string.today_suggested_label),
                    session.targetDurationMin?.let { "$it min" },
                    session.targetPaceSecPerKm?.let { formatPaceSecPerKm(it) },
                    "${mathRound(session.estimatedTrimp)} AU",
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TargetZoneChip(session.sessionType, hrZoneModel)
            WorkoutStructureSection(session.structureJson)
            video?.let {
                Text(
                    text = stringResource(Res.string.session_workout_format, it.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                it.videoUrl?.let { url -> com.myhealth.ui.strength.WatchVideoButton(url) }
            }
            session.rationale.firstOrNull()?.let { entry ->
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(onClick = onReviewSuggestions) { Text(stringResource(Res.string.today_review_action)) }
    }
}

@Preview(showBackground = true)
@Composable
private fun TodayPlanCardPreview() {
    MyHealthTheme(dynamicColor = false) {
        TodayPlanCard(
            planned = listOf(
                PlannedSession(
                    id = 1L,
                    planId = 1L,
                    day = 20_710L,
                    startMinuteOfDay = null,
                    sportType = SportType.RUN_OUTDOOR,
                    sessionType = SessionType.TEMPO_RUN,
                    intensity = Intensity.HIGH,
                    targetDurationMin = 50,
                    targetDistanceMeters = 10_000.0,
                    targetPaceSecPerKm = 285,
                    estimatedTrimp = 105.0,
                    description = null,
                    rationale = null,
                    status = PlannedStatus.PLANNED,
                    locked = false,
                    linkedActivityId = null,
                    sourceSuggestionId = null,
                    createdAtMillis = 0L,
                    updatedAtMillis = 0L,
                ),
            ),
            suggested = null,
            onMarkDone = {},
            onReviewSuggestions = {},
            onOpenTraining = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
