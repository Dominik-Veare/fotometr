package cz.fotometr.app.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.CancellationException

private enum class GestureMode { UNDECIDED, DRAG, TRANSFORM }

/**
 * Gestures of the plan canvas. One finger taps or drags, two fingers move, zoom and rotate.
 * A second finger cancels a drag in progress, so pinching never moves a corner by accident.
 * The first tap is reported at once, a quick second tap at the same place as a double tap.
 */
suspend fun PointerInputScope.detectPlanGestures(
    onTap: (Offset) -> Unit,
    onDoubleTap: (Offset) -> Unit = {},
    onDragStart: (Offset) -> Unit,
    onDrag: (delta: Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onTransform: (centroid: Offset, pan: Offset, zoom: Float, rotationDeg: Float) -> Unit,
    onTransformEnd: () -> Unit = {}
) {
    var lastTapTime = Long.MIN_VALUE / 2
    var lastTapPosition = Offset.Zero

    awaitEachGesture {
        val down = awaitFirstDown()
        var mode = GestureMode.UNDECIDED
        var moved = Offset.Zero
        var upTime = down.uptimeMillis
        try {
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    upTime = event.changes.first().uptimeMillis
                    break
                }
                if (pressed.size >= 2) {
                    if (mode == GestureMode.DRAG) onDragCancel()
                    mode = GestureMode.TRANSFORM
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (centroid != Offset.Unspecified) {
                        onTransform(centroid, event.calculatePan(), event.calculateZoom(), event.calculateRotation())
                    }
                    event.changes.forEach { it.consume() }
                } else {
                    val change = pressed.single()
                    val delta = change.positionChange()
                    when (mode) {
                        GestureMode.UNDECIDED -> {
                            moved += delta
                            if (moved.getDistance() > viewConfiguration.touchSlop) {
                                mode = GestureMode.DRAG
                                onDragStart(down.position)
                                onDrag(moved)
                                change.consume()
                            }
                        }
                        GestureMode.DRAG -> if (delta != Offset.Zero) {
                            onDrag(delta)
                            change.consume()
                        }
                        // The remaining finger after a pinch must not start dragging.
                        GestureMode.TRANSFORM -> Unit
                    }
                }
            }
        } catch (e: CancellationException) {
            if (mode == GestureMode.DRAG) onDragCancel()
            throw e
        }

        when (mode) {
            GestureMode.DRAG -> onDragEnd()
            GestureMode.TRANSFORM -> onTransformEnd()
            GestureMode.UNDECIDED -> {
                val isDouble = down.uptimeMillis - lastTapTime <= viewConfiguration.doubleTapTimeoutMillis &&
                    (down.position - lastTapPosition).getDistance() <= viewConfiguration.touchSlop * 4f
                if (isDouble) {
                    lastTapTime = Long.MIN_VALUE / 2
                    onDoubleTap(down.position)
                } else {
                    lastTapTime = upTime
                    lastTapPosition = down.position
                    onTap(down.position)
                }
            }
        }
    }
}
