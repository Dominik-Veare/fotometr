package cz.fotometr.app.ui.common

import androidx.annotation.StringRes
import cz.fotometr.app.R
import cz.fotometr.app.domain.export.DxfUnit
import cz.fotometr.app.domain.export.PdfPaperSize
import cz.fotometr.app.domain.export.PdfScaleOption
import cz.fotometr.app.domain.model.DisplayUnit
import cz.fotometr.app.domain.model.DoorSwing
import cz.fotometr.app.domain.model.PillarShape
import cz.fotometr.app.domain.model.WallElementType
import cz.fotometr.app.ui.theme.CanvasBackdropTheme

/**
 * Localised labels for domain enums. The domain layer stays free of Android resources; UI code
 * resolves these with `stringResource(x.labelRes())` or `context.getString(x.labelRes())`.
 */
@StringRes
fun DisplayUnit.labelRes(): Int = when (this) {
    DisplayUnit.METERS -> R.string.unit_meters
    DisplayUnit.CENTIMETERS -> R.string.unit_centimeters
    DisplayUnit.MILLIMETERS -> R.string.unit_millimeters
}

@StringRes
fun DxfUnit.labelRes(): Int = when (this) {
    DxfUnit.MILLIMETERS -> R.string.unit_millimeters
    DxfUnit.METERS -> R.string.unit_meters
}

@StringRes
fun WallElementType.labelRes(): Int = when (this) {
    WallElementType.DOOR -> R.string.element_door
    WallElementType.WINDOW -> R.string.element_window
    WallElementType.RADIATOR -> R.string.element_radiator
    WallElementType.NICHE -> R.string.element_niche
    WallElementType.CUSTOM -> R.string.element_custom
}

@StringRes
fun DoorSwing.labelRes(): Int = when (this) {
    DoorSwing.INWARD_LEFT -> R.string.door_swing_inward_left
    DoorSwing.INWARD_RIGHT -> R.string.door_swing_inward_right
    DoorSwing.OUTWARD_LEFT -> R.string.door_swing_outward_left
    DoorSwing.OUTWARD_RIGHT -> R.string.door_swing_outward_right
    DoorSwing.SLIDING -> R.string.door_swing_sliding
}

@StringRes
fun PillarShape.labelRes(): Int = when (this) {
    PillarShape.RECTANGULAR -> R.string.pillar_rectangular
    PillarShape.CIRCULAR -> R.string.pillar_circular
}

@StringRes
fun PdfPaperSize.labelRes(): Int = when (this) {
    PdfPaperSize.A4_LANDSCAPE -> R.string.paper_a4_landscape
    PdfPaperSize.A4_PORTRAIT -> R.string.paper_a4_portrait
    PdfPaperSize.A3_LANDSCAPE -> R.string.paper_a3_landscape
}

/** Fixed scales read the same in every language ("1 : 50"); only AUTO needs a translation. */
@StringRes
fun PdfScaleOption.labelResOrNull(): Int? = if (this == PdfScaleOption.AUTO) R.string.pdf_scale_auto else null

@StringRes
fun CanvasBackdropTheme.labelRes(): Int = when (this) {
    CanvasBackdropTheme.ARCHITECT -> R.string.backdrop_architect
    CanvasBackdropTheme.GARDEN -> R.string.backdrop_garden
    CanvasBackdropTheme.BLUEPRINT -> R.string.backdrop_blueprint
}
