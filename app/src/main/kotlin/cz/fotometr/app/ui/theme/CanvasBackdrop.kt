package cz.fotometr.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 1-tap visual backdrop theme for 2D and 3D room/project canvases.
 */
enum class CanvasBackdropTheme(val labelCs: String) {
    ARCHITECT("Výkres"),
    GARDEN("Tráva & obloha"),
    BLUEPRINT("Modrák");

    fun next(): CanvasBackdropTheme = entries[(ordinal + 1) % entries.size]
}

object CanvasBackdropColors {
    val GardenGrass2D = Color(0xFF4D8B52)
    val GardenFloorGray = Color(0xFFD1D5DB)
    val GardenFloorSelected = Color(0xFFBFDBFE)
    val GardenSkyTop = Color(0xFF3B82F6)
    val GardenSkyHorizon = Color(0xFFBAE6FD)
    val GardenGrassHorizon = Color(0xFF5CA35C)
    val GardenGrassBottom = Color(0xFF356B3A)

    val BlueprintBg2D = Color(0xFF0D2B45)
    val BlueprintFloor = Color(0xFF193D5E)
    val BlueprintFloorSelected = Color(0xFF1E4E79)
    val BlueprintWall = Color(0xFFE2E8F0)
}
