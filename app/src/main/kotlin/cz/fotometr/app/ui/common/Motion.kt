package cz.fotometr.app.ui.common

import android.provider.Settings
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * Single source of truth for app motion: durations, easings and the screen-transition specs.
 * Everything is short (≤ 400 ms including stagger) and never blocks input.
 */
object Motion {
    /** Small state changes: label swaps, quick fades. */
    const val DURATION_SHORT_MS = 150

    /** Screen transitions and list placement. */
    const val DURATION_MEDIUM_MS = 280

    /** Spatial zoom between the apartment overview and a specific room. */
    const val DURATION_ZOOM_MS = 320

    /** Outgoing part of a shared-axis / fade-through transition. */
    const val DURATION_EXIT_MS = 90

    /** One-off entrance of a single element; the whole stagger stays under 400 ms. */
    const val DURATION_ENTER_MS = 250
    const val STAGGER_STEP_MS = 40

    /** Material 3 emphasized easing family. */
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Distance a screen travels in a shared-axis transition. */
    val SharedAxisSlide: Dp = 30.dp

    /** Rise distance of staggered entrance content. */
    val EnterRise: Dp = 16.dp

    /** Instant swap, used when the system "remove animations" setting is on. */
    fun none(): ContentTransform =
        ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)

    /**
     * Shared X axis: the new screen slides in a short distance and fades in while the old one
     * shifts the same way and fades out quickly.
     *
     * @param slidePx signed distance; positive = new content comes from the right
     * (pass a negative value for back navigation or RTL forward navigation).
     */
    fun sharedAxisX(slidePx: Int): ContentTransform {
        val enter = slideInHorizontally(tween(DURATION_MEDIUM_MS, easing = Emphasized)) { slidePx } +
            fadeIn(
                tween(
                    durationMillis = DURATION_MEDIUM_MS - DURATION_EXIT_MS,
                    delayMillis = DURATION_EXIT_MS,
                    easing = EmphasizedDecelerate
                )
            )
        val exit = slideOutHorizontally(tween(DURATION_MEDIUM_MS, easing = Emphasized)) { -slidePx } +
            fadeOut(tween(DURATION_EXIT_MS, easing = EmphasizedAccelerate))
        return ContentTransform(enter, exit, sizeTransform = null)
    }

    /** Fade-through for screens without a spatial relationship. */
    fun fadeThrough(): ContentTransform {
        val enterSpec = tween<Float>(
            durationMillis = DURATION_MEDIUM_MS - DURATION_EXIT_MS,
            delayMillis = DURATION_EXIT_MS,
            easing = EmphasizedDecelerate
        )
        val enter = fadeIn(enterSpec) + scaleIn(enterSpec, initialScale = 0.96f)
        val exit = fadeOut(tween(DURATION_EXIT_MS, easing = EmphasizedAccelerate))
        return ContentTransform(enter, exit, sizeTransform = null)
    }

    /**
     * Spatial zoom from the apartment floor plan into a specific room: the apartment zooms in
     * around [pivot] (the room's normalized position on screen) while the room editor emerges
     * from that same point.
     */
    fun zoomIntoRoom(pivot: TransformOrigin): ContentTransform {
        val enterScale = tween<Float>(DURATION_ZOOM_MS, easing = Emphasized)
        val enterFade = tween<Float>(
            durationMillis = DURATION_ZOOM_MS - DURATION_EXIT_MS,
            delayMillis = DURATION_EXIT_MS / 2,
            easing = EmphasizedDecelerate
        )
        val exitScale = tween<Float>(DURATION_ZOOM_MS, easing = Emphasized)
        val exitFade = tween<Float>(DURATION_MEDIUM_MS / 2, easing = EmphasizedAccelerate)
        return ContentTransform(
            targetContentEnter = scaleIn(enterScale, initialScale = 0.72f, transformOrigin = pivot) + fadeIn(enterFade),
            initialContentExit = scaleOut(exitScale, targetScale = 1.65f, transformOrigin = pivot) + fadeOut(exitFade),
            targetContentZIndex = 1f,
            sizeTransform = null
        )
    }

    /**
     * Spatial zoom back out from a room into the apartment overview: the room shrinks back into
     * [pivot] while the apartment zooms out to its full view.
     */
    fun zoomOutFromRoom(pivot: TransformOrigin): ContentTransform {
        val enterScale = tween<Float>(DURATION_ZOOM_MS, easing = Emphasized)
        val enterFade = tween<Float>(
            durationMillis = DURATION_ZOOM_MS - DURATION_EXIT_MS,
            delayMillis = DURATION_EXIT_MS / 2,
            easing = EmphasizedDecelerate
        )
        val exitScale = tween<Float>(DURATION_ZOOM_MS, easing = Emphasized)
        val exitFade = tween<Float>(DURATION_MEDIUM_MS / 2, easing = EmphasizedAccelerate)
        return ContentTransform(
            targetContentEnter = scaleIn(enterScale, initialScale = 1.45f, transformOrigin = pivot) + fadeIn(enterFade),
            initialContentExit = scaleOut(exitScale, targetScale = 0.72f, transformOrigin = pivot) + fadeOut(exitFade),
            targetContentZIndex = 0f,
            sizeTransform = null
        )
    }

    /** Smooth 2D <-> 3D canvas mode transition inside an apartment or room screen. */
    fun viewModeSwitch(to3D: Boolean, reduceMotion: Boolean): ContentTransform {
        if (reduceMotion) return none()
        val duration = 240
        val enter = fadeIn(tween(duration, easing = EmphasizedDecelerate)) +
            scaleIn(tween(duration, easing = Emphasized), initialScale = if (to3D) 0.93f else 1.05f)
        val exit = fadeOut(tween(DURATION_SHORT_MS, easing = EmphasizedAccelerate)) +
            scaleOut(tween(duration, easing = Emphasized), targetScale = if (to3D) 1.05f else 0.94f)
        return ContentTransform(enter, exit, sizeTransform = null)
    }

    /**
     * Opening a screen that owns a camera / GL surface: the surface itself is never moved or
     * alpha-blended. It appears underneath and the previous screen fades away on top of it.
     */
    fun revealSurfaceScreen(): ContentTransform = ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = fadeOut(tween(DURATION_SHORT_MS, easing = LinearEasing)),
        targetContentZIndex = -1f,
        sizeTransform = null
    )

    /** Leaving a camera / GL surface screen: it stays put while the next screen fades in over it. */
    fun coverSurfaceScreen(): ContentTransform = ContentTransform(
        targetContentEnter = fadeIn(tween(DURATION_SHORT_MS, easing = LinearEasing)),
        // Zero-distance slide: holds the surface in place, untouched, for the duration of the fade.
        initialContentExit = slideOutHorizontally(tween(DURATION_SHORT_MS)) { 0 },
        sizeTransform = null
    )

    /** Fade spec for small in-place content swaps (button labels etc.). */
    fun <T> quick(reduceMotion: Boolean): FiniteAnimationSpec<T> =
        if (reduceMotion) snap() else tween(DURATION_SHORT_MS, easing = Emphasized)

    /** Placement spec for lazy list items; `null` disables the animation. */
    fun itemPlacement(reduceMotion: Boolean): FiniteAnimationSpec<IntOffset>? =
        if (reduceMotion) null else tween(DURATION_MEDIUM_MS, easing = Emphasized)

    /** Appear / disappear spec for lazy list items; `null` disables the animation. */
    fun itemFade(reduceMotion: Boolean): FiniteAnimationSpec<Float>? =
        if (reduceMotion) null else tween(DURATION_SHORT_MS, easing = LinearEasing)
}

/**
 * True when the user turned animations off in system settings (animator duration scale 0),
 * in which case every transition must be instant.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }
}

/**
 * One-off staggered fade + rise. [index] orders the elements; with [visible] already true on
 * first composition (restored state, reduce motion) nothing animates.
 */
@Composable
fun Modifier.staggeredEnter(visible: Boolean, index: Int): Modifier {
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = Motion.DURATION_ENTER_MS,
            delayMillis = index * Motion.STAGGER_STEP_MS,
            easing = Motion.EmphasizedDecelerate
        ),
        label = "staggered_enter"
    )
    return graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * Motion.EnterRise.toPx()
    }
}

/**
 * Swallows all touch input. Used on a screen that is animating out so a stray tap cannot fire
 * its callbacks (e.g. edit a room that has just been deleted).
 */
fun Modifier.blockPointerInput(enabled: Boolean): Modifier =
    if (!enabled) {
        this
    } else {
        pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
    }
