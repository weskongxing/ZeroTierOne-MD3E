package io.legado.app.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.legado.app.ui.theme.LegadoTheme.composeEngine

/** Space occupied by a host's bottom overlay, including its remaining system inset. */
internal val LocalBottomOverlayPadding = compositionLocalOf { 0.dp }

/** Measure and draw into a parent's symmetric padding without changing the space it reserves. */
internal fun Modifier.extendIntoHorizontalPadding(padding: Dp): Modifier {
    if (padding == 0.dp) return this
    return layout { measurable, constraints ->
        val inset = if (constraints.hasBoundedWidth) padding.roundToPx() else 0
        val child = measurable.measure(constraints.offset(horizontal = 2 * inset))
        layout(child.width - 2 * inset, child.height) {
            child.place(-inset, 0)
        }
    }
}

@Composable
fun Modifier.adaptiveHorizontalPadding(): Modifier {
    val horizontal = if (composeEngine == ComposeEngine.Miuix) 12.dp else 16.dp
    return this.padding(horizontal = horizontal)
}

@Composable
fun Modifier.adaptiveHorizontalPaddingTab(): Modifier {
    val start = if (composeEngine == ComposeEngine.Miuix) 12.dp else 0.dp
    val end = if (composeEngine == ComposeEngine.Miuix) 12.dp else 16.dp
    return this.padding(start = start, end = end)
}

@Composable
fun Modifier.adaptiveHorizontalPadding(
    vertical: Dp,
): Modifier {
    val horizontal = if (composeEngine == ComposeEngine.Miuix) 12.dp else 16.dp
    return this.padding(horizontal = horizontal, vertical = vertical)
}

@Composable
fun Modifier.adaptiveVerticalPadding(): Modifier {
    val horizontal = if (composeEngine == ComposeEngine.Miuix) 12.dp else 8.dp
    return this.padding(horizontal = horizontal)
}

@Composable
fun adaptiveHorizonalPadding(): PaddingValues {
    val horizontal = if (composeEngine == ComposeEngine.Miuix) 12.dp else 16.dp
    return PaddingValues(
        horizontal = horizontal
    )
}

@Composable
fun adaptiveContentPaddingOnlyVertical(
    top: Dp,
    bottom: Dp
): PaddingValues {
    val adjustedTop = if (composeEngine == ComposeEngine.Miuix) top + 8.dp else top
    return PaddingValues(
        top = adjustedTop,
        bottom = bottom,
        start = 0.dp,
        end = 0.dp
    )
}

@Composable
fun adaptiveContentPadding(
    top: Dp,
    bottom: Dp
): PaddingValues {
    val horizontal = if (composeEngine == ComposeEngine.Miuix) 12.dp else 16.dp
    val adjustedTop = if (composeEngine == ComposeEngine.Miuix) top + 12.dp else top + 16.dp
    return PaddingValues(
        top = adjustedTop,
        bottom = bottom,
        start = horizontal,
        end = horizontal
    )
}

@Composable
fun adaptiveContentPadding(
    top: Dp,
    bottom: Dp,
    miuixHorizontal: Dp,
    m3Horizontal: Dp
): PaddingValues {
    val horizontal =
        if (composeEngine == ComposeEngine.Miuix) miuixHorizontal else m3Horizontal
    val adjustedTop = if (composeEngine == ComposeEngine.Miuix) top + 12.dp else top + 16.dp
    return PaddingValues(
        top = adjustedTop,
        bottom = bottom,
        start = horizontal,
        end = horizontal
    )
}

@Composable
fun adaptiveContentPadding(
    top: Dp,
    bottom: Dp,
    horizontal: Dp
): PaddingValues {
    val adjustedTop = if (composeEngine == ComposeEngine.Miuix) top + 12.dp else top + 16.dp
    return PaddingValues(
        top = adjustedTop,
        bottom = bottom,
        start = horizontal,
        end = horizontal
    )
}
