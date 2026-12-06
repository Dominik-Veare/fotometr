package cz.fotometr.app.ui.room

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.Room
import kotlin.math.max

private enum class RoomTemplate(val labelCs: String) {
    RECTANGLE("Obdélník"),
    L_SHAPE("Tvar L"),
    T_SHAPE("Tvar T")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualRoomSheet(
    defaultRoomNumber: Int,
    onDismiss: () -> Unit,
    onCreateRoom: (Room) -> Unit
) {
    var template by remember { mutableStateOf(RoomTemplate.RECTANGLE) }
    var name by remember { mutableStateOf("Místnost $defaultRoomNumber") }
    var widthCm by remember { mutableStateOf("400") }
    var heightCm by remember { mutableStateOf("350") }
    var cutWidthCm by remember { mutableStateOf("180") }
    var cutHeightCm by remember { mutableStateOf("150") }
    var ceilingCm by remember { mutableStateOf("250") }

    val quickNames = listOf("Obývák", "Ložnice", "Kuchyně", "Koupelna", "Chodba", "Pokoj")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Ruční vytvoření místnosti", style = MaterialTheme.typography.titleLarge)

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Název místnosti") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickNames.take(4).forEach { preset ->
                    FilterChip(
                        selected = name == preset,
                        onClick = { name = preset },
                        label = { Text(preset) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            Text("Šablona tvaru", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RoomTemplate.entries.forEach { t ->
                    FilterChip(
                        selected = template == t,
                        onClick = { template = t },
                        label = { Text(t.labelCs) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = widthCm,
                    onValueChange = { widthCm = it.filter(Char::isDigit) },
                    label = { Text("Šířka (cm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = heightCm,
                    onValueChange = { heightCm = it.filter(Char::isDigit) },
                    label = { Text("Délka (cm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (template != RoomTemplate.RECTANGLE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = cutWidthCm,
                        onValueChange = { cutWidthCm = it.filter(Char::isDigit) },
                        label = {
                            Text(if (template == RoomTemplate.L_SHAPE) "Výřez šířka (cm)" else "Křídlo šířka (cm)")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cutHeightCm,
                        onValueChange = { cutHeightCm = it.filter(Char::isDigit) },
                        label = {
                            Text(if (template == RoomTemplate.L_SHAPE) "Výřez délka (cm)" else "Křídlo délka (cm)")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            OutlinedTextField(
                value = ceilingCm,
                onValueChange = { ceilingCm = it.filter(Char::isDigit) },
                label = { Text("Výška stropu (cm)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    val wMm = ((widthCm.toIntOrNull() ?: 400).coerceIn(50, 5000)) * 10
                    val hMm = ((heightCm.toIntOrNull() ?: 350).coerceIn(50, 5000)) * 10
                    // Upper bound must never drop below the lower one (rooms under 60 cm would crash coerceIn).
                    val cWMm = ((cutWidthCm.toIntOrNull() ?: 150).coerceIn(30, max(30, (wMm / 10) - 30))) * 10
                    val cHMm = ((cutHeightCm.toIntOrNull() ?: 150).coerceIn(30, max(30, (hMm / 10) - 30))) * 10
                    val ceilMm = ((ceilingCm.toIntOrNull() ?: 250).coerceIn(150, 1000)) * 10
                    val roomName = name.ifBlank { "Místnost $defaultRoomNumber" }
                    val room = when (template) {
                        RoomTemplate.RECTANGLE -> RoomGeometry.createRectangleRoom(roomName, wMm, hMm, ceilMm)
                        RoomTemplate.L_SHAPE -> RoomGeometry.createLShapeRoom(roomName, wMm, hMm, cWMm, cHMm, ceilMm)
                        RoomTemplate.T_SHAPE -> RoomGeometry.createTShapeRoom(roomName, wMm, cHMm, cWMm, hMm, ceilMm)
                    }
                    onCreateRoom(room)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("Vytvořit a upravit v 2D")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
