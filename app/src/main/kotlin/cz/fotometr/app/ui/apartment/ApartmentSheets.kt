package cz.fotometr.app.ui.apartment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.export.DxfUnit
import cz.fotometr.app.domain.export.ExportFormat
import cz.fotometr.app.domain.export.ExportOptions
import cz.fotometr.app.domain.export.PdfFloorPlanExporter
import cz.fotometr.app.domain.export.PdfPaperSize
import cz.fotometr.app.domain.export.PdfScaleOption
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.common.ChipRow
import cz.fotometr.app.ui.common.EditSheet

@Composable
fun ExportSheet(
    apartment: Apartment,
    options: ExportOptions,
    onOptionsChange: (ExportOptions) -> Unit,
    isWorking: Boolean,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    EditSheet(
        title = stringResource(R.string.export_title),
        onDismiss = onDismiss,
        buttons = {
            if (isWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(
                onClick = onShare,
                enabled = !isWorking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.export_share, options.format.name))
            }
            OutlinedButton(
                onClick = onSave,
                enabled = !isWorking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.export_save, options.format.name))
            }
        }
    ) {
        ExportChips(ExportFormat.entries, options.format, { stringResource(it.label) }) {
            onOptionsChange(options.copy(format = it))
        }
        when (options.format) {
            ExportFormat.PDF -> {
                Text(stringResource(R.string.export_paper), style = MaterialTheme.typography.titleSmall)
                ExportChips(PdfPaperSize.entries, options.paperSize, { it.labelCs }) {
                    onOptionsChange(options.copy(paperSize = it))
                }
                Text(stringResource(R.string.export_scale), style = MaterialTheme.typography.titleSmall)
                ExportChips(PdfScaleOption.entries, options.scaleOption, { it.labelCs }) {
                    onOptionsChange(options.copy(scaleOption = it))
                }
                val used = remember(apartment, options) {
                    PdfFloorPlanExporter.overviewScale(apartment, options.paperSize, options.scaleOption)
                }
                val requested = options.scaleOption.denominator
                Text(
                    text = if (requested != null && requested != used) {
                        stringResource(R.string.export_scale_too_big, requested, used)
                    } else {
                        stringResource(R.string.export_scale_used, used)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ExportFormat.DXF -> {
                Text(stringResource(R.string.export_unit), style = MaterialTheme.typography.titleSmall)
                ExportChips(DxfUnit.entries, options.dxfUnit, { it.labelCs }) {
                    onOptionsChange(options.copy(dxfUnit = it))
                }
            }
        }
    }
}

private val ExportFormat.label: Int
    get() = when (this) {
        ExportFormat.PDF -> R.string.export_pdf
        ExportFormat.DXF -> R.string.export_dxf
    }

@Composable
private fun <T> ExportChips(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    ChipRow {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                modifier = Modifier.height(48.dp)
            )
        }
    }
}

@Composable
fun SharedDoorsSheet(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onLink: (elementA: String, elementB: String) -> Unit,
    onUnlink: (elementId: String) -> Unit
) {
    val doors = apartment.rooms.flatMap { room ->
        room.wallElements.filter { it.type == WallElementType.DOOR }.map { room to it }
    }
    val roomOfDoor = doors.associate { (room, door) -> door.id to room }
    var firstDoorId by remember { mutableStateOf<String?>(null) }

    EditSheet(
        title = stringResource(R.string.shared_doors),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Text(stringResource(R.string.done))
            }
        }
    ) {
        Text(
            text = stringResource(R.string.shared_doors_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        doors.forEach { (room, door) ->
            val partnerRoom = door.linkedElementId?.let { roomOfDoor[it] }
            val isFirst = firstDoorId == door.id
            Surface(
                tonalElevation = if (isFirst) 6.dp else 2.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val width = RoomGeometry.formatLength(door.widthMm.toDouble(), displayUnit)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.shared_doors_item, room.name, door.wallIndex + 1),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (partnerRoom != null) {
                                stringResource(R.string.shared_doors_linked, width, partnerRoom.name)
                            } else {
                                stringResource(R.string.shared_doors_width, width)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (partnerRoom != null) {
                        OutlinedButton(onClick = { onUnlink(door.id) }, modifier = Modifier.height(48.dp)) {
                            Text(stringResource(R.string.shared_doors_unlink))
                        }
                    } else {
                        val first = firstDoorId
                        val pairs = first != null && roomOfDoor[first]?.id != room.id
                        FilledTonalButton(
                            onClick = {
                                if (first != null && pairs) {
                                    onLink(first, door.id)
                                    firstDoorId = null
                                } else {
                                    firstDoorId = if (isFirst) null else door.id
                                }
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(
                                stringResource(
                                    when {
                                        isFirst -> R.string.shared_doors_selected
                                        pairs -> R.string.shared_doors_link
                                        else -> R.string.shared_doors_select
                                    }
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
