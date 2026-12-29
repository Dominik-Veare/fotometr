package cz.fotometr.app.ui.room

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.Room
import cz.fotometr.app.ui.common.EditSheet

private const val MAX_NOTE_LENGTH = 500

/**
 * Note and photos of a room. Photos are saved at once and the note when the sheet closes, no matter
 * how. Files of deleted photos stay on the disk until the next start of the app, for undo.
 */
@Composable
fun RoomNotesSheet(
    room: Room,
    displayUnit: DisplayUnit,
    capture: PhotoCapture,
    onDismiss: () -> Unit,
    onUpdateRoom: (Room) -> Unit
) {
    var noteText by rememberSaveable { mutableStateOf(room.note) }

    fun close() {
        onUpdateRoom(room.copy(note = noteText.trim()))
        onDismiss()
    }

    EditSheet(
        title = stringResource(R.string.notes_title),
        onDismiss = ::close,
        buttons = {
            Button(
                onClick = ::close,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.action_done))
            }
        }
    ) {
        OutlinedTextField(
            value = noteText,
            onValueChange = { noteText = it.take(MAX_NOTE_LENGTH) },
            label = { Text(stringResource(R.string.notes_note_label)) },
            minLines = 3,
            maxLines = 8,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
        PhotoStrip(room = room, wallIndex = null, displayUnit = displayUnit, capture = capture, onUpdateRoom = onUpdateRoom)
    }
}
