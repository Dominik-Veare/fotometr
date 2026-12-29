package cz.fotometr.app.ui.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.RoomMeasuring
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.common.LengthField
import kotlin.math.abs
import kotlin.math.roundToInt

/** Progress of measuring a room wall by wall with a laser or tape. */
data class MeasureProgress(
    val step: Step,
    val measured: Set<Int> = emptySet(),
    val skipped: Set<Int> = emptySet()
) {
    sealed interface Step {
        data class Wall(val index: Int) : Step
        data object Ceiling : Step
        data object Summary : Step
    }

    val currentWall: Int? get() = (step as? Step.Wall)?.index

    fun advance(room: Room, after: Int): MeasureProgress {
        val next = RoomMeasuring.nextWallToMeasure(room, measured, skipped, after)
        return copy(step = if (next != null) Step.Wall(next) else Step.Ceiling)
    }

    companion object {
        fun start(room: Room): MeasureProgress = MeasureProgress(Step.Ceiling).advance(room, after = -1)
    }
}

/** Bottom panel that asks for one wall after another. The walls that follow from others are skipped. */
@Composable
fun MeasurePanel(
    room: Room,
    progress: MeasureProgress,
    displayUnit: DisplayUnit,
    onProgress: (MeasureProgress) -> Unit,
    onUpdateRoom: (Room) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (val step = progress.step) {
            is MeasureProgress.Step.Wall -> {
                val wall = step.index
                val currentMm = RoomGeometry.wallLengthMm(room, wall).roundToInt()
                val remaining = room.vertices.indices.count {
                    it !in progress.measured && it !in progress.skipped
                } - RoomMeasuring.wallsGivenByOthers(room, progress.measured).count { it !in progress.skipped }
                MeasureStep(
                    stepKey = wall,
                    title = stringResource(R.string.measure_wall, wall + 1),
                    note = { valueMm ->
                        val changed = if (valueMm == null || abs(valueMm - currentMm) < 1) {
                            emptySet()
                        } else {
                            RoomMeasuring.wallsChangedBy(room, wall, valueMm.toDouble()) intersect progress.measured
                        }
                        if (changed.isEmpty()) {
                            stringResource(R.string.measure_remaining, remaining.coerceAtLeast(1))
                        } else {
                            stringResource(R.string.measure_changes_other, changed.sorted().joinToString { "${it + 1}" })
                        }
                    },
                    label = stringResource(R.string.room_wall_length),
                    initialMm = currentMm,
                    allowedMm = LengthLimits.WALL,
                    displayUnit = displayUnit,
                    onSkip = { onProgress(progress.copy(skipped = progress.skipped + wall).advance(room, wall)) },
                    onConfirm = { mm ->
                        resizeWallOrExplain(context, room, wall, mm)?.let { updated ->
                            onUpdateRoom(updated)
                            val changed = if (updated === room) emptySet() else RoomMeasuring.wallsChangedBy(room, wall, mm.toDouble())
                            onProgress(
                                progress.copy(measured = progress.measured - changed + wall, skipped = progress.skipped - wall)
                                    .advance(updated, wall)
                            )
                        }
                    },
                    onFinish = onFinish
                )
            }

            MeasureProgress.Step.Ceiling -> MeasureStep(
                stepKey = "ceiling",
                title = stringResource(R.string.room_ceiling_title),
                note = { stringResource(R.string.measure_last) },
                label = stringResource(R.string.room_ceiling_title),
                initialMm = room.ceilingHeightMm,
                allowedMm = LengthLimits.CEILING,
                displayUnit = displayUnit,
                onSkip = { onProgress(progress.copy(step = MeasureProgress.Step.Summary)) },
                onConfirm = { mm ->
                    onUpdateRoom(room.copy(ceilingHeightMm = mm))
                    onProgress(progress.copy(step = MeasureProgress.Step.Summary))
                },
                onFinish = onFinish
            )

            MeasureProgress.Step.Summary -> {
                val given = RoomMeasuring.wallsGivenByOthers(room, progress.measured).sorted()
                Text(stringResource(R.string.measure_done), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (given.isEmpty()) {
                        stringResource(R.string.measure_done_plain)
                    } else {
                        stringResource(
                            R.string.measure_done_check,
                            given.joinToString {
                                "${it + 1}: ${RoomGeometry.formatLength(RoomGeometry.wallLengthMm(room, it), displayUnit)}"
                            }
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = onFinish,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(stringResource(R.string.action_done))
                }
            }
        }
    }
}

@Composable
private fun MeasureStep(
    stepKey: Any,
    title: String,
    note: @Composable (Int?) -> String,
    label: String,
    initialMm: Int,
    allowedMm: IntRange,
    displayUnit: DisplayUnit,
    onSkip: () -> Unit,
    onConfirm: (Int) -> Unit,
    onFinish: () -> Unit
) {
    // One text field serves all steps, so the keyboard stays open between walls.
    val focusRequester = remember { FocusRequester() }
    var valueMm by remember(stepKey, initialMm) { mutableStateOf<Int?>(initialMm) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = note(valueMm),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onFinish, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.measure_stop))
        }
    }
    LengthField(
        label = label,
        valueMm = valueMm,
        onValueChange = { valueMm = it },
        unit = displayUnit,
        allowedMm = allowedMm,
        onDone = { valueMm?.let(onConfirm) },
        inputKey = stepKey,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
    )
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = onSkip,
            modifier = Modifier.heightIn(min = 56.dp)
        ) {
            Text(stringResource(R.string.measure_skip), maxLines = 1, softWrap = false)
        }
        Button(
            onClick = { valueMm?.let(onConfirm) },
            enabled = valueMm != null,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
        ) {
            Text(stringResource(R.string.measure_next))
        }
    }
}
