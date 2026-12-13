package io.legado.app.ui.main

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.get
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneDecoratorStrategy
import androidx.navigation3.scene.SceneDecoratorStrategyScope
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import io.legado.app.domain.model.settings.NavigationAnimationStyle
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import ui.feice.mochi.shape.MochiRoundedRectangle
import kotlin.math.abs
import kotlin.math.roundToInt

private const val UnderPageTravel = 0.25f
private const val DefaultSlideTravel = 0.12f
private const val DefaultDurationMillis = 280
private const val SidePushDurationMillis = 300
private const val ScaleDurationMillis = 300
private const val ScaleFadeMillis = 100
private const val PageCornerSteps = 56
private val PageCornerShapes = List(PageCornerSteps + 1) { step ->
    if (step == 0) RectangleShape else MochiRoundedRectangle((step / 2f).dp)
}

// Emphasized decelerate curve: deterministic finite duration (no 700ms+ spring tail),
// keeping NavDisplay's SeekableTransitionState crisp and reversible without double-easing distortion.
private val StandardNavEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val GestureEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
private val QuickExitEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

@Stable
internal class NavigationTransitionTracker {
    var isForwardRunning by mutableStateOf(false)
        private set
    var pushToken by mutableStateOf(0)
        private set

    fun onPushStarted(animationsEnabled: Boolean) {
        pushToken += 1
        isForwardRunning = animationsEnabled
    }

    fun onPushSettled(token: Int) {
        if (pushToken == token) {
            isForwardRunning = false
        }
    }

    fun clearForward() {
        isForwardRunning = false
    }
}

internal fun AnimatedContentTransitionScope<Scene<NavKey>>.navigationPreset(
    style: NavigationAnimationStyle,
    forward: Boolean,
    layoutDirection: LayoutDirection,
    swipeEdge: Int? = null,
    enabled: Boolean = true,
): ContentTransform {
    if (!enabled) {
        return EnterTransition.None togetherWith ExitTransition.None
    }
    // Derive geometric direction from actual scene stack depth so that if NavDisplay
    // re-evaluates popTransitionSpec on an in-flight forward segment (A -> B),
    // the direction never inverts mid-air and misaligns the two pages.
    val initialDepth = initialState.previousEntries.size
    val targetDepth = targetState.previousEntries.size
    val effectiveForward = when {
        targetDepth > initialDepth -> true
        targetDepth < initialDepth -> false
        else -> forward
    }
    val direction = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
    val predictive = swipeEdge != null && !effectiveForward
    return when (style) {
        NavigationAnimationStyle.Default -> defaultPushTransform(effectiveForward, direction, predictive)
        NavigationAnimationStyle.Miuix -> sidePushTransform(effectiveForward, direction, predictive)
        NavigationAnimationStyle.Scale -> if (effectiveForward) {
            sidePushTransform(true, direction, false)
        } else {
            scaleTransform(direction, swipeEdge)
        }
    }
}

private fun defaultPushTransform(forward: Boolean, direction: Int, predictive: Boolean): ContentTransform {
    val slideSpec = if (predictive) {
        tween<IntOffset>(durationMillis = DefaultDurationMillis, easing = LinearEasing)
    } else {
        tween<IntOffset>(durationMillis = DefaultDurationMillis, easing = StandardNavEasing)
    }
    val enterFadeSpec = if (predictive) {
        tween<Float>(durationMillis = DefaultDurationMillis, easing = LinearEasing)
    } else {
        tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
    }
    val exitFadeSpec = if (predictive) {
        tween<Float>(durationMillis = DefaultDurationMillis, easing = LinearEasing)
    } else {
        tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)
    }
    return if (forward) {
        ContentTransform(
            targetContentEnter = slideInHorizontally(slideSpec) { width ->
                (direction * width * DefaultSlideTravel).roundToInt()
            } + fadeIn(enterFadeSpec),
            initialContentExit = slideOutHorizontally(slideSpec) { width ->
                (-direction * width * DefaultSlideTravel * 0.5f).roundToInt()
            } + fadeOut(tween(durationMillis = 220, delayMillis = 60, easing = FastOutSlowInEasing)),
            targetContentZIndex = 1f,
        )
    } else {
        ContentTransform(
            targetContentEnter = slideInHorizontally(slideSpec) { width ->
                (-direction * width * DefaultSlideTravel * 0.5f).roundToInt()
            } + fadeIn(tween(durationMillis = 180, easing = FastOutSlowInEasing)),
            initialContentExit = slideOutHorizontally(slideSpec) { width ->
                (direction * width * DefaultSlideTravel).roundToInt()
            } + fadeOut(exitFadeSpec),
            targetContentZIndex = 0f,
        )
    }
}

private fun sidePushTransform(forward: Boolean, direction: Int, predictive: Boolean): ContentTransform {
    // NavDisplay seeks predictive back by gesture progress; linear keeps 1:1 finger tracking.
    // Standard transitions use a finite 300ms emphasized curve so currentState settles promptly
    // instead of keeping SeekableTransitionState in-flight for a 700ms+ sub-pixel spring tail.
    val motion = if (predictive) {
        tween<IntOffset>(durationMillis = SidePushDurationMillis, easing = LinearEasing)
    } else {
        tween<IntOffset>(durationMillis = SidePushDurationMillis, easing = StandardNavEasing)
    }
    return if (forward) {
        slideInHorizontally(motion) { width -> direction * width } togetherWith
            slideOutHorizontally(motion) { width -> (-direction * width * UnderPageTravel).roundToInt() }
    } else {
        slideInHorizontally(motion) { width -> (-direction * width * UnderPageTravel).roundToInt() } togetherWith
            slideOutHorizontally(motion) { width -> direction * width }
    }
}

private fun scaleTransform(direction: Int, swipeEdge: Int?): ContentTransform {
    val pivot = TransformOrigin(if (swipeEdge == NavigationEvent.EDGE_LEFT) 0.8f else 0.2f, 0.5f)
    val exit = if (swipeEdge != null) {
        scaleOut(tween(ScaleDurationMillis, easing = GestureEasing), targetScale = 0.85f, transformOrigin = pivot) +
            fadeOut(
                tween(
                    durationMillis = ScaleFadeMillis,
                    delayMillis = ScaleDurationMillis - ScaleFadeMillis,
                    easing = FastOutSlowInEasing,
                ),
            )
    } else {
        scaleOut(tween(ScaleDurationMillis, easing = QuickExitEasing), targetScale = 0.85f, transformOrigin = pivot) +
            slideOutHorizontally(tween(ScaleDurationMillis, easing = QuickExitEasing)) { direction * it }
    }
    return EnterTransition.None togetherWith exit
}

internal class NavigationPageSceneDecorator(
    private val displayLeft: FloatState,
    private val transitionTracker: NavigationTransitionTracker,
) : SceneDecoratorStrategy<NavKey> {
    override fun SceneDecoratorStrategyScope<NavKey>.decorateScene(scene: Scene<NavKey>): Scene<NavKey> {
        if (scene.entries.size != 1 ||
            scene.metadata[NavDisplay.TransitionKey] != null ||
            scene.metadata[NavDisplay.PopTransitionKey] != null ||
            scene.metadata[NavDisplay.PredictivePopTransitionKey] != null
        ) return scene
        return NavigationPageScene(scene, displayLeft, transitionTracker)
    }
}

internal data class NavigationPageScene(
    private val scene: Scene<NavKey>,
    private val displayLeft: FloatState,
    private val transitionTracker: NavigationTransitionTracker,
) : Scene<NavKey> by scene {
    override val content: @Composable () -> Unit = {
        val navTransition = LocalNavAnimatedContentScope.current.transition
        val scenePushToken = remember(scene.key) { transitionTracker.pushToken }
        LaunchedEffect(navTransition, scenePushToken, transitionTracker) {
            if (scenePushToken > 0 && scene.previousEntries.isNotEmpty()) {
                snapshotFlow {
                    navTransition.currentState == EnterExitState.Visible &&
                        navTransition.targetState == EnterExitState.Visible
                }.collect { settled ->
                    if (settled) {
                        transitionTracker.onPushSettled(scenePushToken)
                    }
                }
            }
        }

        val appShell = LocalAppUiConfiguration.current.appShell
        val modifier = if (!appShell.navigationAnimationEnabled) {
            Modifier
        } else {
            when (appShell.navigationAnimationStyle) {
                NavigationAnimationStyle.Default -> Modifier
                NavigationAnimationStyle.Miuix -> Modifier.fillMaxSize().sidePushSurface(displayLeft)
                NavigationAnimationStyle.Scale -> Modifier.fillMaxSize().scalePageCorners()
            }
        }
        Box(modifier, propagateMinConstraints = true) { scene.content() }
    }
}

@Composable
private fun Modifier.scalePageCorners(): Modifier {
    val corner = LocalNavAnimatedContentScope.current.transition.animateFloat(
        transitionSpec = { tween(ScaleDurationMillis, easing = LinearEasing) },
        label = "page-corner-progress",
    ) { state -> if (state == EnterExitState.Visible) 0f else 1f }
    return graphicsLayer { applyPageCorner(corner.value) }
}

private fun GraphicsLayerScope.applyPageCorner(progress: Float) {
    val p = progress.coerceIn(0f, 1f)
    val step = (p * p * (3f - 2f * p) * PageCornerSteps).roundToInt()
    shape = PageCornerShapes[step]
    clip = step > 0
}

@Composable
private fun Modifier.sidePushSurface(displayLeft: FloatState): Modifier {
    val position = remember { mutableFloatStateOf(0f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val direction = if (rtl) -1f else 1f
    val scrimAlpha = if (LegadoTheme.isDark) 0.4f else 0.18f
    return onGloballyPositioned { position.floatValue = it.positionInRoot().x }
        .drawWithCache {
            val shadowWidth = 32.dp.toPx()
            val shadowStops = Array(9) { index ->
                val strength = index / 8f
                strength to Color.Black.copy(alpha = strength * strength * strength)
            }
            val shadow = Brush.horizontalGradient(
                *shadowStops,
                startX = if (rtl) size.width + shadowWidth else -shadowWidth,
                endX = if (rtl) size.width else 0f,
            )
            onDrawWithContent {
                val x = (position.floatValue - displayLeft.floatValue) * direction
                if (x > 0f && size.width > 0f) {
                    drawRect(
                        brush = shadow,
                        topLeft = Offset(if (rtl) size.width else -shadowWidth, 0f),
                        size = Size(shadowWidth, size.height),
                        alpha = 0.14f * (1f - x / size.width).coerceIn(0f, 1f),
                    )
                }
                drawContent()
            }
        }
        .graphicsLayer {
            applyPageCorner(abs(position.floatValue - displayLeft.floatValue) / 14.dp.toPx())
        }
        .drawWithContent {
            drawContent()
            val x = (position.floatValue - displayLeft.floatValue) * direction
            if (x < 0f && size.width > 0f) {
                val covered = (-x / (size.width * UnderPageTravel)).coerceIn(0f, 1f)
                val easedCoverage = covered * covered * (3f - 2f * covered)
                drawRect(Color.Black, alpha = scrimAlpha * easedCoverage)
            }
        }
}
