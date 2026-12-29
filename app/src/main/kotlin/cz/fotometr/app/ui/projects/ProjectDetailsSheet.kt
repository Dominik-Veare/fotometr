package cz.fotometr.app.ui.projects

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cz.fotometr.app.R
import cz.fotometr.app.domain.model.Apartment
import cz.fotometr.app.domain.model.JobInfo
import cz.fotometr.app.ui.common.EditSheet
import cz.fotometr.app.ui.icons.FotometrIcons
import java.time.LocalDate

private const val MAX_NOTE_LENGTH = 500
private const val DAY_MS = 24 * 60 * 60 * 1000L
/** The width Material gives the calendar no matter how narrow the screen is, plus the margins. */
private const val CALENDAR_WIDTH_DP = 376f

/** Name of the project and what the header of the PDF says about the job. */
@Composable
fun ProjectDetailsSheet(apartment: Apartment, onDismiss: () -> Unit, onSave: (name: String, job: JobInfo) -> Unit) {
    val job = apartment.job
    var name by rememberSaveable { mutableStateOf(apartment.name) }
    var address by rememberSaveable { mutableStateOf(job.address) }
    var client by rememberSaveable { mutableStateOf(job.client) }
    var dateEpochDay by rememberSaveable { mutableStateOf(job.dateEpochDay) }
    var note by rememberSaveable { mutableStateOf(job.note) }

    EditSheet(
        title = stringResource(R.string.project_details_title),
        onDismiss = onDismiss,
        buttons = {
            Button(
                onClick = {
                    onSave(name, JobInfo(client.trim(), address.trim(), dateEpochDay, note.trim()))
                    onDismiss()
                },
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    ) {
        TextRow(stringResource(R.string.projects_name_label), name, KeyboardCapitalization.Sentences) { name = it }
        TextRow(stringResource(R.string.project_address), address, KeyboardCapitalization.Words) { address = it }
        TextRow(stringResource(R.string.project_client), client, KeyboardCapitalization.Words) { client = it }
        DateRow(dateEpochDay, onChange = { dateEpochDay = it })
        OutlinedTextField(
            value = note,
            onValueChange = { note = it.take(MAX_NOTE_LENGTH) },
            label = { Text(stringResource(R.string.project_note)) },
            minLines = 2,
            maxLines = 6,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun TextRow(label: String, value: String, capitalization: KeyboardCapitalization, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = capitalization),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun DateRow(epochDay: Long?, onChange: (Long?) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val presses = remember { MutableInteractionSource() }
    LaunchedEffect(presses) {
        presses.interactions.collect { if (it is PressInteraction.Release) choosing = true }
    }
    OutlinedTextField(
        value = JobInfo(dateEpochDay = epochDay).dateText ?: stringResource(R.string.project_date_of_export),
        onValueChange = {},
        readOnly = true,
        label = { Text(stringResource(R.string.project_date)) },
        singleLine = true,
        interactionSource = presses,
        trailingIcon = if (epochDay == null) {
            null
        } else {
            {
                IconButton(onClick = { onChange(null) }, modifier = Modifier.size(48.dp)) {
                    Icon(FotometrIcons.Close, contentDescription = stringResource(R.string.project_date_clear))
                }
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
    if (choosing) {
        DateDialog(
            epochDay = epochDay ?: LocalDate.now().toEpochDay(),
            onDismiss = { choosing = false },
            onChoose = {
                onChange(it)
                choosing = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(epochDay: Long, onDismiss: () -> Unit, onChoose: (Long) -> Unit) {
    // The calendar works with midnights in UTC.
    val state = rememberDatePickerState(initialSelectedDateMillis = epochDay * DAY_MS)
    val shrink = (LocalConfiguration.current.screenWidthDp / CALENDAR_WIDTH_DP).coerceAtMost(1f)
    val density = LocalDensity.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalDensity provides Density(density.density * shrink, density.fontScale.coerceAtMost(1.3f))) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.width(360.dp)) {
                Column {
                    DatePicker(
                        state = state,
                        title = null,
                        headline = null,
                        showModeToggle = false,
                        colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        TextButton(
                            onClick = { state.selectedDateMillis?.let { onChoose(Math.floorDiv(it, DAY_MS)) } },
                            enabled = state.selectedDateMillis != null,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.action_ok))
                        }
                    }
                }
            }
        }
    }
}
