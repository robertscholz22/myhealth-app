package com.myhealth.domain.engine.suggest

import com.myhealth.domain.model.PeriodSessionKind
import com.myhealth.domain.model.CycleStatus
import com.myhealth.domain.model.RecoveryBand
import com.myhealth.domain.model.SessionType
import com.myhealth.domain.model.SportGroup
import com.myhealth.domain.model.TrainingPhase

/**
 * Post-pass 7c (0.3.0, owner request): **active recovery on rest days**.
 *
 * The greedy loop (steps 4–6) spends the weekly budget on real sessions and leaves the rest days
 * empty; 7d then puts mobility on them. Recovery runs and spins existed as catalog rows but, as
 * ordinary candidates, they competed with the long run and strength for the same budget and lost —
 * so an athlete with a run cap never saw an easy run on a recovery day. This pass treats them like
 * mobility instead: fillers that keep the day a rest day (C3), cost no budget and no cap.
 *
 * Rules, in order:
 * 1. Only rest days that are not blocked, not the eve of a match or race, and not a `STRAINED`
 *    today (C8) take a filler; those stay mobility-only.
 * 2. **One true rest day per horizon** keeps nothing but mobility: the rest day farthest after the
 *    most recent hard day (a `HIGH`/`MAX` session, a key event, or a completed day with ≥ 200 AU);
 *    ties go to the later day. With a single rest day nothing is placed.
 * 3. Sport: `RECOVERY_RUN` when the run cap allows running (absent cap = unlimited),
 *    `RECOVERY_SPIN` when the cycle cap is above zero or an indoor trainer is available. Neither →
 *    the pass does nothing (pre-0.3.0 behaviour, so `sug28`'s bike-free guard still holds for
 *    profiles without a run).
 * 4. Alternation: consecutive fillers switch sport when both are available; a filler is skipped
 *    (mobility only) when the same session type already sits on an adjacent day (C13's spirit).
 * 5. Cycle (P11.2): on menstrual days 1–2 and in the late-luteal window a spin is preferred over a
 *    run when both are available.
 * 6. P32: with a rowing cap above zero, `RECOVERY_ROW` joins in — see [chooseWithRow].
 *
 * Fillers carry [SuggestionEngine.MOBILITY_SCORE] and `isActiveRecovery = true`; step 7d still adds
 * mobility on top when the profile asks for it.
 */
object ActiveRecovery {

    /** The filler's default duration comes from the catalog row (30 min for both types). */
    internal fun apply(
        grid: SuggestionGrid,
        ctx: ConstraintContext,
        bike: BikeContext,
        phase: TrainingPhase,
        cycleStatusByDay: Map<Long, CycleStatus>,
        isStarterWeek: Boolean,
        row: RowContext = RowContext.NONE,
    ): SuggestionGrid {
        val runAllowed = (ctx.weeklyCaps[SportGroup.RUN] ?: Int.MAX_VALUE) > 0
        val spinAllowed = (ctx.weeklyCaps[SportGroup.CYCLE] ?: 0) > 0 || bike.trainerAvailable
        if (!runAllowed && !spinAllowed && !row.enabled) return grid

        val restDays = grid.days
            .filter {
                it.isRestDay &&
                    !it.isBlocked &&
                    !isEveOfKeyEvent(it.day, ctx) &&
                    !isStrainedToday(it.day, ctx) &&
                    !DisruptionRules.isSickDay(it.day, ctx.overrides)
            }
            .map { it.day }
        if (restDays.size < 2) return grid

        val hardDays = hardDays(grid, ctx)
        val trueRestDay = restDays.maxWith(compareBy({ daysSinceHard(it, hardDays) }, { it }))

        var current = grid
        var lastFiller: SessionType? = null
        for (day in restDays) {
            if (day == trueRestDay) { lastFiller = null; continue }
            // POLISH-42: fillers do not count against the planned sessions' cap (C10) — that is the
            // pinned pre-0.3.0 behaviour — but a sport gets no more fillers a week than its cap.
            // 0.10.3: a period day without "Recovery run/spin" in the user's setting gets no filler.
            val periodOff = PeriodSessionKind.excludedOn(
                cycleStatusByDay[day], SessionType.RECOVERY_RUN, ctx.periodSessionKinds,
            )
            val blockedSports = DisruptionRules.blockedSportsOn(day, ctx.overrides)
            val runFits = runAllowed && SportGroup.RUN !in blockedSports && !periodOff && !capReached(current, day, SportGroup.RUN, ctx)
            val spinFits = spinAllowed && SportGroup.CYCLE !in blockedSports && !periodOff && !capReached(current, day, SportGroup.CYCLE, ctx)
            val rowFits = row.enabled && SportGroup.ROW !in blockedSports && !periodOff && !capReached(current, day, SportGroup.ROW, ctx)
            val type = choose(
                day, runFits, spinFits, lastFiller, cycleStatusByDay[day],
                rowAllowed = rowFits, afterImpact = RowRules.isAfterImpact(day, current, row),
            )
            if (type == null || adjacentHasSameType(current, day, type)) { lastFiller = null; continue }
            val entry = SessionCatalog.entryFor(type) ?: continue
            val cycleDriven = type != SessionType.RECOVERY_RUN && runFits &&
                prefersSpin(cycleStatusByDay[day])
            current = current.place(
                day,
                Candidate(entry, day).asPlacedItem(
                    score = SuggestionEngine.MOBILITY_SCORE,
                    rationale = Rationale.forActiveRecovery(
                        sessionType = type,
                        phase = phase,
                        afterHardDay = daysSinceHard(day, hardDays) == 1L,
                        cycleDriven = cycleDriven,
                        isStarterWeek = isStarterWeek,
                    ),
                ).copy(isActiveRecovery = true),
            )
            lastFiller = type
        }
        return current
    }

    /** True when one more [group] filler would exceed that sport's configured weekly cap. */
    private fun capReached(grid: SuggestionGrid, day: Long, group: SportGroup, ctx: ConstraintContext): Boolean {
        val cap = ctx.weeklyCaps[group]?.takeIf { it > 0 } ?: return false
        return grid.rollingWindows().filter { day in it }.any { window ->
            grid.days.filter { it.day in window }.sumOf { plan -> plan.sessions.count { it.isActiveRecovery && it.sportGroup == group } } + 1 > cap
        }
    }

    /** Which filler a day gets, or null when nothing fits. */
    fun choose(
        day: Long,
        runAllowed: Boolean,
        spinAllowed: Boolean,
        lastFiller: SessionType?,
        cycle: CycleStatus?,
        rowAllowed: Boolean = false,
        afterImpact: Boolean = false,
    ): SessionType? = when {
        rowAllowed -> chooseWithRow(day, runAllowed, spinAllowed, lastFiller, cycle, afterImpact)
        runAllowed && spinAllowed -> when {
            prefersSpin(cycle) -> SessionType.RECOVERY_SPIN
            lastFiller == SessionType.RECOVERY_RUN -> SessionType.RECOVERY_SPIN
            lastFiller == SessionType.RECOVERY_SPIN -> SessionType.RECOVERY_RUN
            day % 2 == 0L -> SessionType.RECOVERY_RUN
            else -> SessionType.RECOVERY_SPIN
        }
        runAllowed -> SessionType.RECOVERY_RUN
        spinAllowed -> SessionType.RECOVERY_SPIN
        else -> null
    }

    /**
     * P32, rule 6: the day after a match, a hard run or a hard leg day the row wins; on the cycle's
     * gentle days a spin, else a row; otherwise the available sports take turns.
     */
    private fun chooseWithRow(
        day: Long,
        runAllowed: Boolean,
        spinAllowed: Boolean,
        lastFiller: SessionType?,
        cycle: CycleStatus?,
        afterImpact: Boolean,
    ): SessionType {
        if (afterImpact) return SessionType.RECOVERY_ROW
        if (prefersSpin(cycle)) return if (spinAllowed) SessionType.RECOVERY_SPIN else SessionType.RECOVERY_ROW
        val options = listOfNotNull(
            SessionType.RECOVERY_RUN.takeIf { runAllowed },
            SessionType.RECOVERY_SPIN.takeIf { spinAllowed },
            SessionType.RECOVERY_ROW,
        )
        val last = options.indexOf(lastFiller)
        return if (last >= 0) options[(last + 1) % options.size] else options[day.mod(options.size)]
    }

    /** P11.2's gentle days: menstrual days 1–2 and the late-luteal window. */
    internal fun prefersSpin(cycle: CycleStatus?): Boolean {
        if (cycle == null) return false
        return cycle.isEarlyMenstrual || cycle.isLateLuteal
    }

    private fun isEveOfKeyEvent(day: Long, ctx: ConstraintContext): Boolean = (day + 1) in ctx.matchOrRaceDays

    /** C8: a `STRAINED` recovery makes today a real rest day — no filler either. */
    private fun isStrainedToday(day: Long, ctx: ConstraintContext): Boolean =
        day == ctx.todayDay && ctx.recoveryBand == RecoveryBand.STRAINED

    /** Days that end in real fatigue: a hard or key-event item on the grid, or a completed ≥ 200 AU day. */
    private fun hardDays(grid: SuggestionGrid, ctx: ConstraintContext): Set<Long> {
        val onGrid = grid.days
            .filter { plan -> plan.sessions.any { it.isHard || it.isKeyEvent } }
            .map { it.day }
        return onGrid.toSet() + ctx.highLoadDays + ctx.matchOrRaceDays
    }

    /** Days since the most recent hard day strictly before [day]; `Long.MAX_VALUE` when none. */
    private fun daysSinceHard(day: Long, hardDays: Set<Long>): Long =
        hardDays.filter { it < day }.maxOrNull()?.let { day - it } ?: Long.MAX_VALUE

    private fun adjacentHasSameType(grid: SuggestionGrid, day: Long, type: SessionType): Boolean =
        grid.entries().any { (otherDay, item) ->
            otherDay != day && kotlin.math.abs(otherDay - day) == 1L && item.sessionType == type
        }
}
