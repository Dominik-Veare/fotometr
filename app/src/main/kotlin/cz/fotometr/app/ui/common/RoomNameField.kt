package cz.fotometr.app.ui.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R

private val QuickNames = listOf("Obývák", "Ložnice", "Kuchyně", "Koupelna", "Chodba", "Pokoj", "WC")

/** Room name with one-tap common names. */
@Composable
fun RoomNameField(name: String, onNameChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text(stringResource(R.string.room_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickNames.forEach { preset ->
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
