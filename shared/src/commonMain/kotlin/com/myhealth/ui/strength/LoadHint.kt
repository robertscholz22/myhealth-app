package com.myhealth.ui.strength

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.myhealth.domain.engine.strength.LoadBase
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.LoadParts
import com.myhealth.resources.*
import com.myhealth.ui.common.stringResource

/**
 * What the set log says under a load (PLAN §P29 "plate hint"): how to load the bar or the
 * dumbbell handle, what the next heavier implement is, that the load is the heaviest the place
 * allows ([capped] when the stored level is heavier still), or that a typed load cannot be made.
 * Pure, so `LoadHintTest` pins every case; [LoadHintText] only turns it into words.
 */
data class LoadHint(
    /** A bar or a handle: its weight and the plates on each side (none = the bare bar). */
    val parts: LoadParts? = null,
    /** The next heavier load, for implements that are not loaded with plates. */
    val next: Double? = null,
    /** Nothing heavier can be made here. */
    val atTop: Boolean = false,
    /** The level is heavier than the place allows; the load shown is the heaviest possible. */
    val capped: Boolean = false,
    val cappedAt: Double? = null,
    /** The load cannot be made with the weights; the closest loads either side. */
    val off: Boolean = false,
    val offBelow: Double? = null,
    val offAbove: Double? = null,
)

fun loadHintFor(ladder: LoadLadder?, loadKg: Double?, capped: Boolean = false): LoadHint? {
    if (ladder == null || loadKg == null) return null
    val parts = ladder.parts(loadKg)
        ?: return LoadHint(off = true, offBelow = ladder.below(loadKg), offAbove = ladder.above(loadKg))
    val next = ladder.above(loadKg)
    val plated = parts.base == LoadBase.BAR || parts.base == LoadBase.HANDLE
    return LoadHint(
        parts = parts.takeIf { plated },
        next = next.takeIf { !plated },
        atTop = next == null,
        capped = capped,
        cappedAt = ladder.max.takeIf { capped },
    )
}

@Composable
fun LoadHintText(hint: LoadHint, modifier: Modifier = Modifier) {
    val lines = buildList {
        if (hint.off) {
            val nearest = when {
                hint.offBelow != null && hint.offAbove != null ->
                    stringResource(Res.string.load_hint_or_format, formatLoadKg(hint.offBelow), formatLoadKg(hint.offAbove))
                else -> formatLoadKg(hint.offBelow ?: hint.offAbove ?: 0.0)
            }
            add(stringResource(Res.string.load_hint_off_format, nearest))
        }
        hint.parts?.let { p ->
            val base = formatLoadKg(p.baseKg)
            val plates = p.perSide.joinToString(" + ") { formatLoadKg(it) }
            add(
                when {
                    p.base == LoadBase.BAR && p.perSide.isEmpty() -> stringResource(Res.string.load_hint_bar_only_format, base)
                    p.base == LoadBase.BAR -> stringResource(Res.string.load_hint_bar_format, base, plates)
                    p.perSide.isEmpty() -> stringResource(Res.string.load_hint_handle_only_format, base)
                    else -> stringResource(Res.string.load_hint_handle_format, base, plates)
                },
            )
        }
        hint.next?.let { add(stringResource(Res.string.load_hint_next_format, formatLoadKg(it))) }
        if (hint.capped && hint.cappedAt != null) {
            add(stringResource(Res.string.load_hint_capped_format, formatLoadKg(hint.cappedAt)))
        } else if (hint.atTop && !hint.off) {
            add(stringResource(Res.string.load_hint_top))
        }
    }
    if (lines.isEmpty()) return
    Text(
        text = lines.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
