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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
