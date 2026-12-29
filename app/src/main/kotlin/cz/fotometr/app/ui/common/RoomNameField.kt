package cz.fotometr.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R

/** Room name with one-tap common names. */
@Composable
fun RoomNameField(name: String, onNameChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text(stringResource(R.string.manual_room_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        ChipRow {
            stringArrayResource(R.array.manual_quick_names).forEach { preset ->
                FilterChip(
                    selected = name == preset,
                    onClick = { onNameChange(preset) },
                    label = { Text(preset, maxLines = 1, softWrap = false) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }
    }
}
