package cz.fotometr.app.ui.common

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import cz.fotometr.app.R
import cz.fotometr.app.domain.geometry.LengthInput
import cz.fotometr.app.domain.geometry.RoomGeometry
import cz.fotometr.app.domain.model.DisplayUnit

/**
 * The only way lengths are typed in the app. Accepts "3,45", "345" or "3450" regardless of the
 * display unit, shows how the number was understood and reports null while it is unusable.
 */
@Composable
fun LengthField(
    label: String,
    valueMm: Int?,
    onValueChange: (Int?) -> Unit,
    unit: DisplayUnit,
    allowedMm: IntRange,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
    /** When it changes while the field is focused, the whole value is selected again. */
    inputKey: Any? = null
) {
    fun parse(text: String) = LengthInput.parse(text, unit, allowedMm)

    var field by remember(unit) { mutableStateOf(TextFieldValue(valueMm?.let { LengthInput.format(it, unit) }.orEmpty())) }
    // The value was changed from outside, for example by a slider or a preset chip.
    if (valueMm != null && parse(field.text) != valueMm) {
        field = TextFieldValue(LengthInput.format(valueMm, unit))
    }

    // Typing right after a tap replaces the old value.
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(focused, inputKey) {
        if (focused) field = field.copy(selection = TextRange(0, field.text.length))
    }

    OutlinedTextField(
        value = field,
        onValueChange = { changed ->
            val textChanged = changed.text != field.text
            field = changed
            if (textChanged) onValueChange(parse(changed.text))
        },
        label = { Text(label, maxLines = 1) },
        suffix = { Text(unit.suffix) },
        isError = valueMm == null,
        supportingText = {
            Text(
                when {
                    valueMm == null -> stringResource(
                        R.string.length_out_of_range,
                        RoomGeometry.formatLength(allowedMm.first.toDouble(), unit),
                        RoomGeometry.formatLength(allowedMm.last.toDouble(), unit)
                    )
                    field.text == LengthInput.format(valueMm, unit) -> ""
                    else -> stringResource(R.string.length_result, "${LengthInput.format(valueMm, unit)} ${unit.suffix}")
                }
            )
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (unit == DisplayUnit.MILLIMETERS) KeyboardType.Number else KeyboardType.Decimal,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next
        ),
        keyboardActions = KeyboardActions(onDone = onDone?.let { action -> { action() } }),
        singleLine = true,
        interactionSource = interactionSource,
        modifier = modifier
    )
}
