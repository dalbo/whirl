package au.howesthat.whirl.core.ui

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.first

/**
 * Find on page scrolls to the post with the current match; in a long post the match itself could be off screen. Each
 * text holding a current mark reports where the mark is, and the post brings the topmost one into view.
 */
internal class MatchSpots(val style: SpanStyle) {
    /** Per text: its coordinates and the first mark's box within it. */
    val spots = mutableStateMapOf<Any, Pair<LayoutCoordinates, Rect>>()
    var root: LayoutCoordinates? = null

    /** The topmost mark in the post's own coordinates, or null before any is laid out. */
    fun topmost(): Rect? {
        val root = root?.takeIf { it.isAttached } ?: return null
        return spots.values.filter { it.first.isAttached }
            .map { (coords, box) -> box.translate(root.localPositionOf(coords, box.topLeft) - box.topLeft) }
            .minByOrNull { it.top }
    }
}

internal val LocalMatchSpots = compositionLocalOf<MatchSpots?> { null }

/**
 * [content] (a post's blocks) given the modifier for its root. With a current [highlight], once the texts are laid out
 * the first match is brought into view, with a third of the window below it: once per [FindHighlight.step].
 */
@Composable
internal fun BringMatchIntoView(highlight: FindHighlight?, style: SpanStyle?, content: @Composable (Modifier) -> Unit) {
    if (highlight?.current != true || style == null) return content(Modifier)
    val spots = remember(highlight.query, style) { MatchSpots(style) }
    val requester = remember { BringIntoViewRequester() }
    // Room below the match, so it lands in the upper part of the screen rather than on the bottom edge.
    val room = LocalWindowInfo.current.containerSize.height / 3f
    val step = highlight.step
    // Keyed by the step too, so a step that stays on this post (a single match) brings the match into view again.
    LaunchedEffect(spots, step) {
        if (step?.brought == true) return@LaunchedEffect
        snapshotFlow { spots.spots.size }.first { it > 0 }
        // Every text of the post reports in the same layout pass; one frame later they all have.
        withFrameNanos { }
        val box = spots.topmost() ?: return@LaunchedEffect
        // Once per step: marked before the bring, so a drag that cancels it isn't undone when the post comes back.
        step?.brought = true
        requester.bringIntoView(box.copy(bottom = box.bottom + room))
    }
    CompositionLocalProvider(LocalMatchSpots provides spots) {
        content(Modifier.bringIntoViewRequester(requester).onGloballyPositioned { spots.root = it })
    }
}

/** [Text] that reports where its current find mark is, when the post is bringing one into view. */
@Composable
internal fun MarkedText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
) {
    val spots = LocalMatchSpots.current
    val mark = spots?.let { s -> text.spanStyles.firstOrNull { it.item == s.style } }
    if (spots == null || mark == null) {
        Text(text, modifier, color = color, fontWeight = fontWeight, textAlign = textAlign, style = style)
        return
    }
    val key = remember { Any() }
    val layout = remember { arrayOfNulls<TextLayoutResult>(1) }
    DisposableEffect(spots, key) { onDispose { spots.spots.remove(key) } }
    Text(
        text,
        modifier.onGloballyPositioned { coords ->
            val l = layout[0] ?: return@onGloballyPositioned
            val end = mark.end.coerceAtMost(l.layoutInput.text.length)
            if (mark.start < end) spots.spots[key] = coords to l.getPathForRange(mark.start, end).getBounds()
        },
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        style = style,
        onTextLayout = { layout[0] = it },
    )
}
