package cz.fotometr.app.ui.apartment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room

/** Read-only totals of the whole apartment (floor area, skirting length, paintable wall area) plus a per-room breakdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApartmentSummarySheet(
    apartment: Apartment,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit
) {
    val summary = remember(apartment.rooms) { RoomGeometry.apartmentSummary(apartment) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.summary_title, apartment.name),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TotalRow(stringResource(R.string.summary_floor_area), RoomGeometry.formatArea(summary.floorAreaSqM))
                    TotalRow(stringResource(R.string.summary_perimeter), RoomGeometry.formatLength(summary.perimeterMm, displayUnit))
                    TotalRow(stringResource(R.string.summary_wall_area), RoomGeometry.formatArea(summary.wallAreaSqM))
                    TotalRow(stringResource(R.string.summary_room_count), summary.roomCount.toString())
                }
            }

            if (summary.floorAreaSqM > 0.0 || summary.wallAreaSqM > 0.0) {
                val floorWithWaste = summary.floorAreaSqM * 1.10
                val paintLiters = (summary.wallAreaSqM * 2.0) / 8.0
                val paintFormatted = String.format(java.util.Locale.getDefault(), "%.1f l", paintLiters)
                Text(stringResource(R.string.summary_materials_heading), style = MaterialTheme.typography.titleMedium)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TotalRow(
                            stringResource(R.string.summary_floor_with_waste),
                            RoomGeometry.formatArea(floorWithWaste)
                        )
                        TotalRow(
                            stringResource(R.string.summary_paint_two_coats),
                            paintFormatted
                        )
                    }
                }
            }

            if (apartment.rooms.isNotEmpty()) {
                Text(stringResource(R.string.summary_rooms_heading), style = MaterialTheme.typography.titleMedium)
                apartment.rooms.forEachIndexed { index, room ->
                    if (index > 0) HorizontalDivider()
                    RoomSummaryRow(room = room, displayUnit = displayUnit)
                }
            }

            Text(
                text = stringResource(R.string.summary_wall_area_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TotalRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

@Composable
private fun RoomSummaryRow(room: Room, displayUnit: DisplayUnit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = room.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = RoomGeometry.formatArea(RoomGeometry.netFloorAreaSqM(room)),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Text(
            text = stringResource(
                R.string.summary_room_line,
                RoomGeometry.formatLength(RoomGeometry.perimeterMm(room), displayUnit),
                RoomGeometry.formatArea(RoomGeometry.wallAreaSqM(room)),
                RoomGeometry.formatLength(room.ceilingHeightMm.toDouble(), displayUnit)
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
