package com.myhealth.ui.training

import com.myhealth.domain.engine.strength.ExerciseRegistry
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.ProgressionDefaults
import com.myhealth.domain.model.ExercisePrescription
import com.myhealth.domain.model.Feedback
import com.myhealth.domain.model.StrengthSetLog
import com.myhealth.domain.model.StrengthWorkout
import com.myhealth.domain.model.StrengthWorkoutExercise
import com.myhealth.ui.strength.SetLogRow
import com.myhealth.ui.strength.formatLoadKg
import kotlinx.serialization.Serializable

/**
 * The session screen's sets (P30), pure and unit-tested (`SessionSetsTest`).
 *
 * Every set of a workout has a **slot**: its position among all the sets of the same exercise,
 * counted down the whole workout. Push-ups as a 1-set warm-up and again as 3 working sets are
 * slots 0 and 1–3. A ticked set is a `strength_set_log` row whose `setIndex` is that slot, so the
 * screen finds its ticks again after the app was closed.
 *
 * A warm-up row (`isWarmup`, owner's decision 2026-12-01) is ticked like any other, but its logs
 * carry the flag, it is never rated and it never sets a level or follows one.
 */

/** What one set asks for or what was done: reps or seconds, load (`null` = bodyweight), and optional RPE. */
@Serializable
data class SetNumbers(
    val reps: Int? = null,
    val seconds: Int? = null,
    val loadKg: Double? = null,
    val rpe: Int? = null,
)

/** One set on the session screen. [logged] is its row once ticked. */
data class SessionSet(
    val exerciseId: String,
    /** The exercise's slot across the whole workout — the log's `setIndex`. */
    val slot: Int,
    /** 0-based within its card: "Set 2" is 1. */
    val number: Int,
    val planned: SetNumbers,
    val logged: StrengthSetLog? = null,
) {
    val ticked: Boolean get() = logged != null

    /** What the row shows: what was done once ticked, else what is planned. */
    val shown: SetNumbers get() = logged?.let { SetNumbers(it.reps, it.seconds, it.loadKg, it.rpe) } ?: planned
}

/** One workout row as a card: its sets in order, plus logs no slot matches any more. */
data class SessionCard(
    /** The row's position in the workout. */
    val index: Int,
    val row: StrengthWorkoutExercise,
    val exerciseName: String,
    val sets: List<SessionSet>,
    /** The exercise's last row in the workout — where logs without a slot are shown. */
    val isLastOfExercise: Boolean,
    /** Sets of this exercise logged in the session that the workout no longer has a slot for
     * (it was edited since); shown ticked under the exercise's last card. */
    val extraLogs: List<StrengthSetLog> = emptyList(),
    /** The exercise's last working (not warm-up) row — where its feedback buttons appear. An
     * exercise that is only a warm-up has none. */
    val ratesExercise: Boolean = isLastOfExercise && !row.isWarmup,
) {
    val exerciseId: String get() = row.exerciseId
    val isWarmup: Boolean get() = row.isWarmup
    val allTicked: Boolean get() = sets.all { it.ticked }
}

/** A set's key for the planned numbers the owner changed during the session ([carryOver]). */
fun slotKey(exerciseId: String, slot: Int): String = "$exerciseId#$slot"

/**
 * What [row] asks for in each set (P29.7): the workout's own numbers; the exercise's level
 * ([prescription]) only fills a load the row does not have, and a bodyweight row stays without
 * one. The same rule the old set log used (`slui04`).
 */
fun plannedNumbers(row: StrengthWorkoutExercise, prescription: ExercisePrescription?): SetNumbers = SetNumbers(
    reps = row.reps ?: prescription?.reps.takeIf { row.seconds == null },
    seconds = row.seconds ?: prescription?.seconds.takeIf { row.reps == null },
    loadKg = if (row.isBodyweight) row.loadKg else row.loadKg ?: prescription?.loadKg,
)

/**
 * The cards of [workout] with [logs] (the session's logged sets) put back on their slots.
 *
 * A log goes to the slot its `setIndex` names. Logs from before P30 can share an index (each row
 * counted from 0); those, sorted by `(setIndex, id)`, take the exercise's next free slots in
 * order. What is still left over is shown under the exercise's last card. [overrides] are planned
 * numbers changed during the session, by [slotKey].
 */
fun sessionCards(
    workout: StrengthWorkout,
    logs: List<StrengthSetLog>,
    prescriptions: Map<String, ExercisePrescription> = emptyMap(),
    overrides: Map<String, SetNumbers> = emptyMap(),
): List<SessionCard> = sessionCardsFromRows(
    rows = workout.exercises,
    logs = logs,
    prescriptions = prescriptions,
    overrides = overrides,
)

/** Builds [SessionCard]s directly from an ordered list of [StrengthWorkoutExercise] rows (Plan 04). */
fun sessionCardsFromRows(
    rows: List<StrengthWorkoutExercise>,
    logs: List<StrengthSetLog>,
    prescriptions: Map<String, ExercisePrescription> = emptyMap(),
    overrides: Map<String, SetNumbers> = emptyMap(),
): List<SessionCard> {
    val ordered = rows.sortedBy { it.orderIndex }
    val slotsOf = mutableMapOf<String, Int>()
    val slotted = ordered.map { row ->
        val base = slotsOf[row.exerciseId] ?: 0
        slotsOf[row.exerciseId] = base + row.sets
        row to (base until base + row.sets)
    }
    val placed = mutableMapOf<String, MutableMap<Int, StrengthSetLog>>()
    val leftOver = mutableMapOf<String, MutableList<StrengthSetLog>>()
    logs.sortedWith(compareBy({ it.setIndex }, { it.id })).forEach { log ->
        val total = slotsOf[log.exerciseId] ?: 0
        val taken = placed.getOrPut(log.exerciseId) { mutableMapOf() }
        if (log.setIndex in 0 until total && log.setIndex !in taken) {
            taken[log.setIndex] = log
        } else {
            leftOver.getOrPut(log.exerciseId) { mutableListOf() } += log
        }
    }
    leftOver.forEach { (exerciseId, list) ->
        val total = slotsOf[exerciseId] ?: 0
        val taken = placed.getOrPut(exerciseId) { mutableMapOf() }
        val iterator = list.iterator()
        while (iterator.hasNext()) {
            val free = (0 until total).firstOrNull { it !in taken } ?: break
            taken[free] = iterator.next()
            iterator.remove()
        }
    }
    val lastRowOf = ordered.withIndex().associate { (index, row) -> row.exerciseId to index }
    val lastWorkingRowOf = ordered.withIndex().filterNot { it.value.isWarmup }.associate { (index, row) -> row.exerciseId to index }
    return slotted.mapIndexed { index, (row, slots) ->
        val planned = plannedNumbers(row, prescriptions[row.exerciseId])
        val last = lastRowOf[row.exerciseId] == index
        SessionCard(
            index = index,
            row = row,
            exerciseName = ExerciseRegistry.byId(row.exerciseId)?.name ?: row.exerciseId,
            sets = slots.mapIndexed { number, slot ->
                SessionSet(
                    exerciseId = row.exerciseId,
                    slot = slot,
                    number = number,
                    planned = overrides[slotKey(row.exerciseId, slot)] ?: planned,
                    logged = placed[row.exerciseId]?.get(slot),
                )
            },
            isLastOfExercise = last,
            extraLogs = if (last) leftOver[row.exerciseId].orEmpty() else emptyList(),
            ratesExercise = lastWorkingRowOf[row.exerciseId] == index,
        )
    }
}

/** Sets ticked and sets in all, extra logs counted as ticked: "18 of 30 sets". */
fun sessionProgress(cards: List<SessionCard>): Pair<Int, Int> {
    val extra = cards.sumOf { it.extraLogs.size }
    return cards.sumOf { c -> c.sets.count { it.ticked } } + extra to cards.sumOf { it.sets.size } + extra
}

/**
 * P31: how long the session took, for the estimate activity of a session finished without a watch
 * recording — first tick to last tick, plus the first set's own work, rounded up. Sets ticked
 * within [MIN_TRACKED_MINUTES] of each other were logged afterwards: then [plannedMin].
 */
fun sessionMinutes(cards: List<SessionCard>, plannedMin: Int): Int {
    val ticks = cards.flatMap { card -> card.sets.mapNotNull { it.logged } + card.extraLogs }.map { it.completedAtMillis }
    val first = ticks.minOrNull() ?: return plannedMin
    val spanMinutes = (ticks.max() - first) / MILLIS_PER_MINUTE
    if (spanMinutes < MIN_TRACKED_MINUTES) return plannedMin
    return (spanMinutes + FIRST_SET_MINUTES).toInt()
}

private const val MILLIS_PER_MINUTE = 60_000L

/** A session whose ticks span less than this was logged at once, not set by set. */
private const val MIN_TRACKED_MINUTES = 5L

/** The first set's own work, before its tick. */
private const val FIRST_SET_MINUTES = 1L

/**
 * The planned numbers after the owner changed [edited] to [numbers]: the card's later sets that
 * are not ticked yet take them too (20 kg on set 2 makes sets 3 and 4 show 20 kg).
 */
fun carryOver(card: SessionCard, edited: SessionSet, numbers: SetNumbers, overrides: Map<String, SetNumbers>): Map<String, SetNumbers> =
    overrides + card.sets
        .filter { it.number > edited.number && !it.ticked }
        .associate { slotKey(it.exerciseId, it.slot) to numbers }

/** How long to rest after a set of [row]: its own rest, else [defaultRestSec] (90 s); 0 = no timer. */
fun restSecondsAfter(
    row: StrengthWorkoutExercise,
    defaultRestSec: Int = StrengthWorkout.DEFAULT_REST_SEC,
): Int? = (row.restSec ?: defaultRestSec).takeIf { it > 0 }

/**
 * Plan 04 Task 4.3: superset-aware rest lookup. If [card] is not the last card in its contiguous
 * `supersetGroup` AND the row did not specify an explicit transition `restSec`, skip rest so the
 * timer fires only once the full round completes.
 */
fun restSecondsAfter(
    card: SessionCard,
    allCards: List<SessionCard>,
    defaultRestSec: Int = StrengthWorkout.DEFAULT_REST_SEC,
): Int? {
    val group = card.row.supersetGroup?.takeIf { it.isNotBlank() }
    if (group != null) {
        val next = allCards.getOrNull(card.index + 1)
        if (next != null && next.row.supersetGroup == group && card.row.restSec == null) {
            return null
        }
    }
    return restSecondsAfter(card.row, defaultRestSec)
}

/**
 * Plan 04 Task 4.3: returns `(currentRound, totalRounds)` for the first card of a superset group,
 * or `null` when [card] does not belong to a superset group.
 */
fun supersetRoundInfo(card: SessionCard, allCards: List<SessionCard>): Pair<Int, Int>? {
    val group = card.row.supersetGroup?.takeIf { it.isNotBlank() } ?: return null
    val peers = allCards.filter { it.row.supersetGroup == group }
    if (peers.size < 2) return null
    val totalRounds = peers.maxOf { it.sets.size }.coerceAtLeast(1)
    val minTicked = peers.minOf { peer -> peer.sets.count { it.ticked } }
    val currentRound = (minTicked + 1).coerceAtMost(totalRounds)
    return currentRound to totalRounds
}

/** The feedback already given for each exercise in the session (the first rated row decides). */
fun sessionRatings(cards: List<SessionCard>): Map<String, Feedback> =
    cards.flatMap { c -> c.sets.mapNotNull { it.logged } + c.extraLogs }
        .filterNot { it.isWarmup }
        .mapNotNull { log -> log.feedback?.let { log.exerciseId to it } }
        .distinctBy { it.first }
        .toMap()

/** The exercises with a working (not warm-up) set logged — or, with [logUnticked], about to be. */
private fun exercisesWithWorkingSets(cards: List<SessionCard>, logUnticked: Boolean): Set<String> =
    cards.filter { c ->
        c.sets.any { it.logged?.isWarmup == false } ||
            c.extraLogs.any { !it.isWarmup } ||
            (logUnticked && !c.isWarmup && c.sets.any { !it.ticked })
    }.map { it.exerciseId }.toSet()

/**
 * The exercises Finish still asks about, in workout order: logged ones without a rating — with
 * [logUnticked] also the ones whose unticked sets are about to be logged as planned. Warm-ups are
 * never asked about.
 */
fun unratedExercises(cards: List<SessionCard>, logUnticked: Boolean): List<SessionCard> {
    val rated = sessionRatings(cards)
    val logged = exercisesWithWorkingSets(cards, logUnticked)
    return cards.filter { it.ratesExercise && it.exerciseId in logged && it.exerciseId !in rated }
}

/** What Finish writes: the unticked sets as planned (when asked) and a rating per logged exercise. */
data class FinishPlan(val extra: List<StrengthSetLog>, val feedback: Map<String, Feedback>)

/**
 * Finish on the session screen (P30). With [logUnticked] every unticked set is logged as shown
 * (the after-the-fact case: nothing ticked, everything done as planned); a warm-up set keeps its
 * flag. Every exercise that ends up with a working set logged gets a rating: the one chosen in the
 * sheet ([chosen]), else the one already given, else Hard — the default the set log always had.
 * Warm-ups get none.
 */
fun finishPlan(
    cards: List<SessionCard>,
    chosen: Map<String, Feedback>,
    logUnticked: Boolean,
    day: Long,
    plannedSessionId: Long,
    nowMillis: Long,
): FinishPlan {
    val extra = if (!logUnticked) {
        emptyList()
    } else {
        cards.flatMap { c -> c.sets.filterNot { it.ticked }.map { c to it } }.map { (card, set) ->
            StrengthSetLog(
                id = 0L,
                day = day,
                plannedSessionId = plannedSessionId,
                exerciseId = set.exerciseId,
                setIndex = set.slot,
                reps = set.planned.reps,
                seconds = set.planned.seconds,
                loadKg = set.planned.loadKg,
                completedAtMillis = nowMillis,
                isWarmup = card.isWarmup,
            )
        }
    }
    val rated = sessionRatings(cards)
    val logged = exercisesWithWorkingSets(cards, logUnticked)
    return FinishPlan(
        extra,
        cards.map { it.exerciseId }.distinct().filter { it in logged }.associateWith { chosen[it] ?: rated[it] ?: Feedback.HARD },
    )
}

/**
 * What the "Next time: …" snackbar describes after Finish: the workout as it will read next time.
 * The number of sets is the row's (the workout keeps it, however many were ticked). Warm-ups do
 * not follow, and an exercise that is in the workout twice as working rows is left out: its rows
 * do not follow the level (P29.7).
 */
fun nextTimeRows(cards: List<SessionCard>): List<SetLogRow> {
    val working = cards.filterNot { it.isWarmup }
    val once = working.groupingBy { it.exerciseId }.eachCount().filterValues { it == 1 }.keys
    return working.filter { it.exerciseId in once }.flatMap { card ->
        List(card.row.sets) { i -> SetLogRow(card.exerciseId, card.exerciseName, i, card.row.reps, card.row.seconds, card.row.loadKg) }
    }
}

/** The load one step up: the next one the weights at this place can make (the same at the top),
 * else + [incrementKg]. */
fun loadStepUp(loadKg: Double?, ladder: LoadLadder?, incrementKg: Double): Double {
    val current = loadKg ?: 0.0
    if (ladder == null) return current + incrementKg
    return ladder.above(current) ?: loadKg ?: ladder.min
}

/** The load one step down: the next lighter one the weights can make (the same at the bottom),
 * else − [incrementKg]; nothing left is bodyweight (`null`). */
fun loadStepDown(loadKg: Double?, ladder: LoadLadder?, incrementKg: Double): Double? {
    val current = loadKg ?: return null
    if (ladder != null) return ladder.below(current) ?: current
    return (current - incrementKg).takeIf { it > 0.0 }
}

/** A set row's numbers: "8 reps · 19.3 kg", "10 reps · 2 × 7.5 kg" (a dumbbell pair), "120 s", "12 reps". */
fun setNumbersLabel(numbers: SetNumbers, exerciseId: String): String {
    val unit = numbers.reps?.let { "$it reps" } ?: numbers.seconds?.let { "$it s" } ?: "–"
    val load = numbers.loadKg?.let { kg ->
        val text = formatLoadKg(kg)
        if (ProgressionDefaults.isPerHand(exerciseId)) " · 2 × $text kg" else " · $text kg"
    }.orEmpty()
    val rpe = numbers.rpe?.let { " · RPE $it" }.orEmpty()
    return unit + load + rpe
}
