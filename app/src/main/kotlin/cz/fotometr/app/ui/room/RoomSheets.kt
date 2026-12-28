package cz.fotometr.app.ui.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthLimits
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.InteriorElement
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.Point2D
import cz.fotometr.app.ui.common.EditSheet
import cz.fotometr.app.ui.common.LengthField
import cz.fotometr.app.ui.common.RoomNameField
import kotlin.math.abs
import kotlin.math.roundToInt

private val CeilingPresetsMm = listOf(2500, 2600, 2700, 3000)

@Composable
fun RenameRoomDialog(currentName: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.room_rename)) },
        text = { RoomNameField(name = name, onNameChange = { name = it }) },
        confirmButton = {
            TextButton(onClick = { onRename(name.trim()) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
fun CeilingHeightSheet(currentHeightMm: Int, displayUnit: DisplayUnit, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var heightMm by remember(currentHeightMm) { mutableStateOf<Int?>(currentHeightMm) }
    EditSheet(
        title = stringResource(R.string.ceiling_height),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = { heightMm?.let(onSave) },
                enabled = heightMm != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CeilingPresetsMm.forEach { mm ->
                FilterChip(
                    selected = heightMm == mm,
                    onClick = { heightMm = mm },
                    label = {
                        Text(RoomGeometry.formatLength(mm.toDouble(), DisplayUnit.METERS), maxLines = 1, softWrap = false)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
            }
        }
        LengthField(
            label = stringResource(R.string.ceiling_height),
            valueMm = heightMm,
            onValueChange = { heightMm = it },
            unit = displayUnit,
            allowedMm = LengthLimits.CEILING,
            onDone = { heightMm?.let(onSave) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun PillarSheet(
    existing: InteriorElement?,
    defaultCenter: Point2D,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onSave: (InteriorElement) -> Unit,
    onDelete: () -> Unit
) {
    val initial = remember(existing) { existing ?: InteriorElement(center = defaultCenter) }
    var label by remember(initial) { mutableStateOf(initial.label) }
    var shape by remember(initial) { mutableStateOf(initial.shape) }
    var widthMm by remember(initial) { mutableStateOf<Int?>(initial.widthMm) }
    var depthMm by remember(initial) { mutableStateOf<Int?>(initial.depthMm) }
    var rotationDeg by remember(initial) { mutableFloatStateOf(initial.rotationDeg.toFloat()) }
    val circular = shape == PillarShape.CIRCULAR

    fun result(): InteriorElement? {
        val width = widthMm ?: return null
        val depth = if (circular) width else depthMm ?: return null
        return initial.copy(
            label = label.trim().ifEmpty { "Sloup" },
            shape = shape,
            widthMm = width,
            depthMm = depth,
            rotationDeg = if (circular) 0.0 else rotationDeg.toDouble()
        )
    }

    EditSheet(
        title = stringResource(if (existing == null) R.string.pillar_add else R.string.pillar_edit),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = { result()?.let(onSave) },
                enabled = result() != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(if (existing == null) R.string.pillar_add else R.string.action_save))
            }
            if (existing != null) {
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    ) {
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text(stringResource(R.string.element_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillarShape.entries.forEach { s ->
                FilterChip(
                    selected = shape == s,
                    onClick = { shape = s },
                    label = { Text(s.labelCs) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LengthField(
                label = stringResource(if (circular) R.string.diameter else R.string.width),
                valueMm = widthMm,
                onValueChange = { widthMm = it },
                unit = displayUnit,
                allowedMm = LengthLimits.PILLAR,
                modifier = Modifier.weight(1f)
            )
            if (!circular) {
                LengthField(
                    label = stringResource(R.string.depth),
                    valueMm = depthMm,
                    onValueChange = { depthMm = it },
                    unit = displayUnit,
                    allowedMm = LengthLimits.PILLAR,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (!circular) {
            Text(stringResource(R.string.rotation, rotationDeg.roundToInt()), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0f, 45f, 90f, 135f).forEach { deg ->
                    FilterChip(
                        selected = abs(rotationDeg - deg) < 2f,
                        onClick = { rotationDeg = deg },
                        label = { Text("${deg.toInt()}°") },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
            }
            Slider(
                value = rotationDeg,
                onValueChange = { rotationDeg = ((it / 5f).roundToInt() * 5f).coerceIn(0f, 180f) },
                valueRange = 0f..180f,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
