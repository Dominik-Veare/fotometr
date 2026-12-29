package cz.fotometr.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Fotometr's own icon set (24 dp outline icons built from [FotometrIconData]).
 * Each vector is created on first use; all paths are black so `Icon(tint = …)` recolours them.
 */
object FotometrIcons {

    // Navigation & generic actions
    val Back: ImageVector by icon(FotometrIconData.back)
    val Forward: ImageVector by icon(FotometrIconData.forward)
    val Undo: ImageVector by icon(FotometrIconData.undo)
    val Add: ImageVector by icon(FotometrIconData.add)
    val AddElement: ImageVector by icon(FotometrIconData.addElement)
    val Edit: ImageVector by icon(FotometrIconData.edit)
    val More: ImageVector by icon(FotometrIconData.more)
    val Delete: ImageVector by icon(FotometrIconData.delete)
    val Check: ImageVector by icon(FotometrIconData.check)
    val CheckCircle: ImageVector by icon(FotometrIconData.checkCircle)
    val Close: ImageVector by icon(FotometrIconData.close)
    val Copy: ImageVector by icon(FotometrIconData.copy)
    val Save: ImageVector by icon(FotometrIconData.save)
    val Share: ImageVector by icon(FotometrIconData.share)
    val OpenExternal: ImageVector by icon(FotometrIconData.openExternal)
    val Download: ImageVector by icon(FotometrIconData.download)
    val Settings: ImageVector by icon(FotometrIconData.settings)

    // Status
    val Info: ImageVector by icon(FotometrIconData.info)
    val Help: ImageVector by icon(FotometrIconData.help)
    val Warning: ImageVector by icon(FotometrIconData.warning)

    // Project structure
    val Home: ImageVector by icon(FotometrIconData.home)
    val Room: ImageVector by icon(FotometrIconData.room)
    val Apartment: ImageVector by icon(FotometrIconData.apartment)

    // Views
    val ArScan: ImageVector by icon(FotometrIconData.arScan)
    val View3d: ImageVector by icon(FotometrIconData.view3d)
    val View2d: ImageVector by icon(FotometrIconData.view2d)

    // Measuring
    val Ruler: ImageVector by icon(FotometrIconData.ruler)
    val Height: ImageVector by icon(FotometrIconData.height)
    val Diagonal: ImageVector by icon(FotometrIconData.diagonal)

    // Room elements
    val Door: ImageVector by icon(FotometrIconData.door)
    val Window: ImageVector by icon(FotometrIconData.window)
    val Radiator: ImageVector by icon(FotometrIconData.radiator)
    val Niche: ImageVector by icon(FotometrIconData.niche)
    val OtherElement: ImageVector by icon(FotometrIconData.otherElement)
    val Pillar: ImageVector by icon(FotometrIconData.pillar)

    // Outlets
    val Socket: ImageVector by icon(FotometrIconData.socket)
    val Switch: ImageVector by icon(FotometrIconData.switch)
    val Water: ImageVector by icon(FotometrIconData.water)
    val Drain: ImageVector by icon(FotometrIconData.drain)
    val Gas: ImageVector by icon(FotometrIconData.gas)

    // Canvas tools
    val Rotate90: ImageVector by icon(FotometrIconData.rotate90)
    val Snap: ImageVector by icon(FotometrIconData.snap)
    val Palette: ImageVector by icon(FotometrIconData.palette)
    val FocusCenter: ImageVector by icon(FotometrIconData.focusCenter)

    // Photos & notes
    val Camera: ImageVector by icon(FotometrIconData.camera)
    val Gallery: ImageVector by icon(FotometrIconData.gallery)
    val Note: ImageVector by icon(FotometrIconData.note)
    val FlashOn: ImageVector by icon(FotometrIconData.flashOn)
    val FlashOff: ImageVector by icon(FotometrIconData.flashOff)

    // Linking
    val LockOpen: ImageVector by icon(FotometrIconData.lockOpen)
    val Link: ImageVector by icon(FotometrIconData.link)

    // Data
    val Calculate: ImageVector by icon(FotometrIconData.calculate)
    val Restore: ImageVector by icon(FotometrIconData.restore)

    // About
    val Star: ImageVector by icon(FotometrIconData.star)
    val Verified: ImageVector by icon(FotometrIconData.verified)
    val Privacy: ImageVector by icon(FotometrIconData.privacy)
    val Science: ImageVector by icon(FotometrIconData.science)
    val Wand: ImageVector by icon(FotometrIconData.wand)
    val Template: ImageVector by icon(FotometrIconData.template)

    private fun icon(spec: IconSpec): Lazy<ImageVector> =
        lazy(LazyThreadSafetyMode.PUBLICATION) { build(spec) }

    private fun build(spec: IconSpec): ImageVector {
        val builder = ImageVector.Builder(
            name = "Fotometr.${spec.name}",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = FotometrIconData.VIEWPORT,
            viewportHeight = FotometrIconData.VIEWPORT
        )
        val ink = SolidColor(Color.Black)
        spec.strokes.forEach { d ->
            builder.addPath(
                pathData = addPathNodes(d),
                fill = null,
                stroke = ink,
                strokeLineWidth = FotometrIconData.STROKE_WIDTH,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        spec.fills.forEach { d ->
            builder.addPath(pathData = addPathNodes(d), fill = ink)
        }
        return builder.build()
    }
}
