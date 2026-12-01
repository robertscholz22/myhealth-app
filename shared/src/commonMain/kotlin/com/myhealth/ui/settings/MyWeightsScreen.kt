package com.myhealth.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.myhealth.di.rememberVm
import com.myhealth.domain.engine.strength.BarbellWeights
import com.myhealth.domain.engine.strength.DumbbellWeights
import com.myhealth.domain.engine.strength.EquipmentWeights
import com.myhealth.domain.engine.strength.EquipmentWeightsCodec
import com.myhealth.domain.engine.strength.EquipmentWeightsRules
import com.myhealth.domain.engine.strength.LoadLadder
import com.myhealth.domain.engine.strength.LoadLadders
import com.myhealth.domain.engine.strength.PlaceWeights
import com.myhealth.domain.engine.strength.WeightCount
import com.myhealth.domain.model.Equipment
import com.myhealth.domain.model.TrainingPlace
import com.myhealth.domain.repository.ProfileRepository
import com.myhealth.resources.*
import com.myhealth.ui.common.NumberField
import com.myhealth.ui.common.SCREEN_PADDING
import com.myhealth.ui.common.SectionCard
import com.myhealth.ui.common.stringResource
import com.myhealth.ui.strength.formatLoadKg
import com.myhealth.ui.strength.label
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** State of [MyWeightsScreen]: the weights as edited, the place on screen, and whether they save. */
data class MyWeightsUiState(
    val isLoading: Boolean = true,
    val place: TrainingPlace = TrainingPlace.HOME,
    val weights: EquipmentWeights = EquipmentWeights(),
    /** The edited place breaks a limit, so nothing is saved until it is fixed. */
    val invalid: Boolean = false,
)

/**
 * Backs "Settings › My weights" (PLAN §P29). Every valid change is saved at once — like the rest
 * of Settings — by re-reading the profile and replacing only `equipmentWeightsJson`, so a
 * concurrent write (Settings, an AI sync) is never overwritten with stale fields.
 */
class MyWeightsViewModel(private val profileRepo: ProfileRepository) : ViewModel() {

    private val _state = MutableStateFlow(MyWeightsUiState())
    val state: StateFlow<MyWeightsUiState> = _state.asStateFlow()
    private val writes = Mutex()

    init {
        viewModelScope.launch {
            val weights = EquipmentWeightsCodec.decode(profileRepo.getProfile()?.equipmentWeightsJson)
            _state.update { it.copy(isLoading = false, weights = weights) }
        }
    }

    fun selectPlace(place: TrainingPlace) = _state.update { it.copy(place = place, invalid = false) }

    /** Applies [transform] to the place on screen and saves when the result is within the limits. */
    fun edit(transform: (PlaceWeights) -> PlaceWeights) {
        val current = _state.value
        val edited = transform(current.weights.at(current.place))
        val weights = current.weights.with(current.place, edited)
        val invalid = EquipmentWeightsRules.problem(edited) != null
        _state.update { it.copy(weights = weights, invalid = invalid) }
        if (invalid) return
        viewModelScope.launch {
            writes.withLock {
                val profile = profileRepo.getProfile() ?: return@withLock
                val saved = EquipmentWeightsCodec.decode(profile.equipmentWeightsJson)
                // Only the place on screen changes; the other one is kept as stored.
                val merged = saved.with(current.place, edited)
                profileRepo.upsert(profile.copy(equipmentWeightsJson = EquipmentWeightsCodec.encode(merged)))
            }
        }
    }
}

@Composable
fun MyWeightsScreen(modifier: Modifier = Modifier) {
    val vm = rememberVm { g -> MyWeightsViewModel(g.profileRepo) }
    val state by vm.state.collectAsStateWithLifecycle()
    if (state.isLoading) return
    MyWeightsContent(state = state, onSelectPlace = vm::selectPlace, onEdit = vm::edit, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MyWeightsContent(
    state: MyWeightsUiState,
    onSelectPlace: (TrainingPlace) -> Unit,
    onEdit: ((PlaceWeights) -> PlaceWeights) -> Unit,
    modifier: Modifier = Modifier,
) {
    val place = state.weights.at(state.place)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(SCREEN_PADDING),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(Res.string.my_weights_intro),
                    style = MaterialTheme.typography.bodyMedium,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TrainingPlace.entries.forEachIndexed { index, p ->
                        SegmentedButton(
                            selected = p == state.place,
                            onClick = { onSelectPlace(p) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = TrainingPlace.entries.size),
                            label = { Text(p.label()) },
                        )
                    }
                }
                if (state.place == TrainingPlace.GYM) {
                    Text(
                        stringResource(Res.string.my_weights_gym_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.invalid) {
                    Text(
                        stringResource(Res.string.my_weights_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        item(key = "barbell-${state.place}") { BarbellCard(place, onEdit) }
        item(key = "dumbbells-${state.place}") { DumbbellCard(place, onEdit) }
        item(key = "kettlebells-${state.place}") {
            SizedCard(
                title = stringResource(Res.string.my_weights_kettlebells),
                addLabel = stringResource(Res.string.my_weights_add_kettlebell),
                list = place.kettlebells,
                defaultEntry = WeightCount(16.0, 1),
                possible = listOf(null to LoadLadders.of(place, Equipment.KETTLEBELL, 1)),
                onChange = { list -> onEdit { it.copy(kettlebells = list) } },
            )
        }
        item(key = "balls-${state.place}") {
            SizedCard(
                title = stringResource(Res.string.my_weights_balls),
                addLabel = stringResource(Res.string.my_weights_add_ball),
                list = place.medicineBalls,
                defaultEntry = WeightCount(5.0, 1),
                possible = listOf(null to LoadLadders.of(place, Equipment.MEDICINE_BALL, 1)),
                onChange = { list -> onEdit { it.copy(medicineBalls = list) } },
            )
        }
        item(key = "stacks-${state.place}") {
            StackCard(
                title = stringResource(Res.string.my_weights_machines),
                step = place.machineStepKg,
                onChange = { step -> onEdit { it.copy(machineStepKg = step) } },
            )
        }
        item(key = "cables-${state.place}") {
            StackCard(
                title = stringResource(Res.string.my_weights_cables),
                step = place.cableStepKg,
                onChange = { step -> onEdit { it.copy(cableStepKg = step) } },
            )
        }
    }
}

@Composable
private fun BarbellCard(place: PlaceWeights, onEdit: ((PlaceWeights) -> PlaceWeights) -> Unit) {
    val barbell = place.barbell
    KindCard(
        title = stringResource(Res.string.my_weights_barbell),
        on = barbell != null,
        onToggle = { on ->
            onEdit { it.copy(barbell = if (on) BarbellWeights(bars = listOf(EquipmentWeightsRules.DEFAULT_BAR_KG)) else null) }
        },
    ) {
        if (barbell == null) return@KindCard
        SubHeading(stringResource(Res.string.my_weights_bars))
        WeightRows(
            list = barbell.bars.map { WeightCount(it, 1) },
            withCount = false,
            onChange = { rows -> onEdit { it.copy(barbell = barbell.copy(bars = rows.map { r -> r.kg })) } },
        )
        AddButton(stringResource(Res.string.my_weights_add_bar)) {
            onEdit { it.copy(barbell = barbell.copy(bars = barbell.bars + EquipmentWeightsRules.DEFAULT_BAR_KG)) }
        }
        SubHeading(stringResource(Res.string.my_weights_plates))
        WeightRows(barbell.plates, onChange = { rows -> onEdit { it.copy(barbell = barbell.copy(plates = rows)) } })
        AddButton(stringResource(Res.string.my_weights_add_plate)) {
            onEdit { it.copy(barbell = barbell.copy(plates = barbell.plates + WeightCount(5.0, 2))) }
        }
        PossibleLine(null, LoadLadders.of(place, Equipment.BARBELL, 1))
    }
}

@Composable
private fun DumbbellCard(place: PlaceWeights, onEdit: ((PlaceWeights) -> PlaceWeights) -> Unit) {
    val dumbbells = place.dumbbells
    KindCard(
        title = stringResource(Res.string.my_weights_dumbbells),
        on = dumbbells != null,
        onToggle = { on -> onEdit { it.copy(dumbbells = if (on) DumbbellWeights() else null) } },
    ) {
        if (dumbbells == null) return@KindCard
        fun set(d: DumbbellWeights) = onEdit { it.copy(dumbbells = d) }
        SubHeading(stringResource(Res.string.my_weights_fixed))
        WeightRows(dumbbells.fixed, onChange = { set(dumbbells.copy(fixed = it)) })
        AddButton(stringResource(Res.string.my_weights_add_dumbbell)) { set(dumbbells.copy(fixed = dumbbells.fixed + WeightCount(10.0, 2))) }
        SubHeading(stringResource(Res.string.my_weights_handles))
        WeightRows(dumbbells.handles, onChange = { set(dumbbells.copy(handles = it)) })
        AddButton(stringResource(Res.string.my_weights_add_handle)) { set(dumbbells.copy(handles = dumbbells.handles + WeightCount(2.0, 2))) }
        if (dumbbells.handles.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.my_weights_use_barbell_plates),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = dumbbells.useBarbellPlates,
                    onCheckedChange = { set(dumbbells.copy(useBarbellPlates = it)) },
                )
            }
            if (!dumbbells.useBarbellPlates) {
                SubHeading(stringResource(Res.string.my_weights_plates))
                WeightRows(dumbbells.plates, onChange = { set(dumbbells.copy(plates = it)) })
                AddButton(stringResource(Res.string.my_weights_add_plate)) {
                    set(dumbbells.copy(plates = dumbbells.plates + WeightCount(1.25, 4)))
                }
            }
        }
        // Only pairs the owner can make (P29.9): "In pairs: nothing yet" rather than single loads.
        PossibleLine(Res.string.weights_pairs_format, LoadLadders.of(place, Equipment.DUMBBELL, 2, fallBackToOne = false))
        PossibleLine(Res.string.weights_single_format, LoadLadders.of(place, Equipment.DUMBBELL, 1))
    }
}

@Composable
private fun SizedCard(
    title: String,
    addLabel: String,
    list: List<WeightCount>?,
    defaultEntry: WeightCount,
    possible: List<Pair<org.jetbrains.compose.resources.StringResource?, LoadLadder?>>,
    onChange: (List<WeightCount>?) -> Unit,
) {
    KindCard(title = title, on = list != null, onToggle = { on -> onChange(if (on) listOf(defaultEntry) else null) }) {
        if (list == null) return@KindCard
        WeightRows(list, onChange = onChange)
        AddButton(addLabel) { onChange(list + defaultEntry) }
        possible.forEach { (label, ladder) -> PossibleLine(label, ladder) }
    }
}

@Composable
private fun StackCard(title: String, step: Double?, onChange: (Double?) -> Unit) {
    KindCard(title = title, on = step != null, onToggle = { on -> onChange(if (on) 5.0 else null) }) {
        if (step == null) return@KindCard
        NumberField(
            label = stringResource(Res.string.my_weights_step_label),
            value = step,
            onValueChange = { onChange(it ?: 0.0) },
            suffix = "kg",
            decimals = decimalsFor(step),
        )
    }
}

/** A card per kind with its on/off switch in the title row; off = the fixed steps. */
@Composable
private fun KindCard(title: String, on: Boolean, onToggle: (Boolean) -> Unit, content: @Composable () -> Unit) {
    SectionCard(title = title, action = { Switch(checked = on, onCheckedChange = onToggle) }) {
        if (!on) {
            Text(
                stringResource(Res.string.my_weights_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

/**
 * Rows of weight (and pieces); a removed or added row re-keys the whole list so no row inherits
 * another one's half-typed text.
 */
@Composable
private fun WeightRows(list: List<WeightCount>, withCount: Boolean = true, onChange: (List<WeightCount>) -> Unit) {
    list.forEachIndexed { index, entry ->
        key(index, list.size) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    label = stringResource(Res.string.my_weights_weight_label),
                    value = entry.kg,
                    onValueChange = { kg -> onChange(list.toMutableList().also { it[index] = entry.copy(kg = kg ?: 0.0) }) },
                    suffix = "kg",
                    decimals = decimalsFor(entry.kg),
                    isError = entry.kg !in EquipmentWeightsRules.MIN_KG..EquipmentWeightsRules.MAX_KG,
                    modifier = Modifier.weight(1f),
                )
                if (withCount) {
                    NumberField(
                        label = stringResource(Res.string.my_weights_count_label),
                        value = entry.count.toDouble(),
                        onValueChange = { n ->
                            onChange(list.toMutableList().also { it[index] = entry.copy(count = n?.toInt() ?: 0) })
                        },
                        decimals = 0,
                        isError = entry.count !in 1..EquipmentWeightsRules.MAX_COUNT,
                        modifier = Modifier.weight(0.7f),
                    )
                }
                IconButton(onClick = { onChange(list.filterIndexed { i, _ -> i != index }) }) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.my_weights_remove))
                }
            }
        }
    }
}

@Composable
private fun SubHeading(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Default.Add, contentDescription = null)
        Text(label)
    }
}

/** "Possible: 20–97.5 kg in 2.5 kg steps" (or "In pairs: …" with a [label]). */
@Composable
private fun PossibleLine(label: org.jetbrains.compose.resources.StringResource?, ladder: LoadLadder?) {
    val text = when (val s = ladderSummary(ladder)) {
        null -> stringResource(Res.string.weights_none)
        is LadderSummary.Range -> stringResource(
            Res.string.weights_range_format, formatLoadKg(s.min), formatLoadKg(s.max), formatLoadKg(s.step),
        )
        is LadderSummary.Values -> stringResource(Res.string.weights_values_format, s.values.joinToString(", ") { formatLoadKg(it) })
        is LadderSummary.Spread -> stringResource(Res.string.weights_spread_format, formatLoadKg(s.min), formatLoadKg(s.max), s.count)
        is LadderSummary.Every -> stringResource(Res.string.weights_every_format, formatLoadKg(s.step))
    }
    Text(
        stringResource(label ?: Res.string.weights_possible_format, text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** How a [LoadLadder] reads in one line (PLAN §P29's preview); `null` = nothing usable yet. */
sealed interface LadderSummary {
    data class Range(val min: Double, val max: Double, val step: Double) : LadderSummary
    data class Values(val values: List<Double>) : LadderSummary
    data class Spread(val min: Double, val max: Double, val count: Int) : LadderSummary
    data class Every(val step: Double) : LadderSummary
}

fun ladderSummary(ladder: LoadLadder?): LadderSummary? = when (ladder) {
    null -> null
    is LoadLadder.Stepped -> LadderSummary.Every(ladder.step)
    is LoadLadder.Discrete -> {
        val loads = ladder.loads
        val steps = loads.zipWithNext { a, b -> LoadLadder.grams(b) - LoadLadder.grams(a) }.distinct()
        when {
            loads.size >= SUMMARY_RANGE_MIN && steps.size == 1 ->
                LadderSummary.Range(loads.first(), loads.last(), LoadLadder.kg(steps.single()))
            loads.size <= SUMMARY_MAX_VALUES -> LadderSummary.Values(loads)
            else -> LadderSummary.Spread(loads.first(), loads.last(), loads.size)
        }
    }
}

private const val SUMMARY_RANGE_MIN = 4
private const val SUMMARY_MAX_VALUES = 8

/** 0 decimals for 20 kg, 1 for 2.5, 2 for 1.25, 3 for 2.268 — the field shows what was typed. */
fun decimalsFor(kg: Double): Int {
    val grams = LoadLadder.grams(kg)
    return when {
        grams % 1000 == 0L -> 0
        grams % 100 == 0L -> 1
        grams % 10 == 0L -> 2
        else -> 3
    }
}
