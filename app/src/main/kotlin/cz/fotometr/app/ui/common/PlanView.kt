package cz.fotometr.app.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import cz.fotometr.app.domain.geometry.BoundingBox
import cz.fotometr.app.domain.model.Point2D
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How the user moved, zoomed and rotated the plan. The default shows the whole plan. */
data class PlanView(val zoom: Float = 1f, val pan: Offset = Offset.Zero, val rotationDeg: Float = 0f) {

    val isDefault: Boolean
        get() = abs(zoom - 1f) < 0.05f && abs(rotationDeg) < 1f && pan.getDistance() < 8f

    /** Applies a two-finger gesture so that the point between the fingers stays under them. */
    fun transformBy(centroid: Offset, panBy: Offset, zoomBy: Float, rotateByDeg: Float, size: IntSize): PlanView {
        val newZoom = (zoom * zoomBy).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val k = newZoom / zoom
        val rad = Math.toRadians(rotateByDeg.toDouble())
        val c = cos(rad).toFloat() * k
        val s = sin(rad).toFloat() * k
        val center = Offset(size.width / 2f, size.height / 2f)
        val arm = centroid - center - pan
        val turned = Offset(arm.x * c - arm.y * s, arm.x * s + arm.y * c)
        return PlanView(newZoom, centroid + panBy - center - turned, (rotationDeg + rotateByDeg) % 360f)
    }

    /** Fits the plan into the canvas and applies this view. */
    fun transformFor(fit: PlanFit): PlanTransform = PlanTransform(
        scale = fit.scale * zoom,
        centerWorldX = fit.box.centerX.toFloat(),
        centerWorldY = fit.box.centerY.toFloat(),
        screenCenter = Offset(fit.size.width / 2f, fit.size.height / 2f) + pan,
        rotationDeg = rotationDeg
    )

    /** View that shows everything at the same place although the plan is now fitted differently. */
    fun keptFor(before: PlanFit, after: PlanFit): PlanView = copy(
        zoom = zoom * before.scale / after.scale,
        pan = transformFor(before).worldToScreen(Point2D(after.box.centerX, after.box.centerY)) -
            Offset(after.size.width / 2f, after.size.height / 2f)
    )

    private companion object {
        const val MIN_ZOOM = 0.35f
        const val MAX_ZOOM = 6f
    }
}

/** Default placement of the plan: [box] in the middle of the canvas with [paddingPx] around it. */
data class PlanFit(val box: BoundingBox, val size: IntSize, val paddingPx: Float, val minWorldMm: Double) {
    val scale: Float = min(
        max(1f, size.width - paddingPx * 2f) / max(minWorldMm, box.width),
        max(1f, size.height - paddingPx * 2f) / max(minWorldMm, box.height)
    ).toFloat()
}

/** Conversion between plan millimeters and canvas pixels. */
data class PlanTransform(
    val scale: Float,
    val centerWorldX: Float,
    val centerWorldY: Float,
    val screenCenter: Offset,
    val rotationDeg: Float
) {
    private val rad = Math.toRadians(rotationDeg.toDouble())
    private val cosR = cos(rad).toFloat()
    private val sinR = sin(rad).toFloat()

    fun worldToScreen(p: Point2D): Offset = worldToScreen(p.xMm, p.yMm)

    fun worldToScreen(xMm: Double, yMm: Double): Offset {
        val dx = (xMm.toFloat() - centerWorldX) * scale
        val dy = (yMm.toFloat() - centerWorldY) * scale
        return Offset(screenCenter.x + dx * cosR - dy * sinR, screenCenter.y + dx * sinR + dy * cosR)
    }

    fun screenToWorld(s: Offset): Point2D {
        val local = screenDeltaToWorld(s - screenCenter)
        return Point2D(local.xMm + centerWorldX, local.yMm + centerWorldY)
    }

    fun screenDeltaToWorld(delta: Offset): Point2D = Point2D(
        xMm = ((delta.x * cosR + delta.y * sinR) / scale).toDouble(),
        yMm = ((-delta.x * sinR + delta.y * cosR) / scale).toDouble()
    )

    fun worldDirToScreen(ux: Double, uy: Double): Offset =
        Offset((ux * cosR - uy * sinR).toFloat(), (ux * sinR + uy * cosR).toFloat())
}

fun pointToSegmentDistance(p: Offset, a: Offset, b: Offset): Float {
    val d = b - a
    val lengthSq = d.getDistanceSquared()
    if (lengthSq < 1e-4f) return (p - a).getDistance()
    val t = (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / lengthSq).coerceIn(0f, 1f)
    return hypot(p.x - a.x - t * d.x, p.y - a.y - t * d.y)
}
