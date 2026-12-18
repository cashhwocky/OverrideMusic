package dev.overridemusic

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** The slider and player can cross touch slop in different frames. The slider owns
 * every gesture that starts in its hit box, even when the pointer later leaves it.
 */
internal class SeekArea {
    var parent: LayoutCoordinates? = null
    var slider: LayoutCoordinates? = null

    fun contains(position: Offset, margin: Float): Boolean {
        val host = parent?.takeIf { it.isAttached } ?: return false
        val bar = slider?.takeIf { it.isAttached } ?: return false
        return host.localBoundingBoxOf(bar).inflate(margin).contains(position)
    }
}

/**
 * Handle drags after children (especially the seek bar) but before the outer
 * vertical scroll. A downward pull collapses only from the top of the page.
 */
@Composable
internal fun Modifier.playerGestures(scroll: ScrollState? = null, seek: SeekArea? = null): Modifier {
    val m = music
    val mini = scroll == null
    val feedback = LocalHapticFeedback.current
    var drag by remember { mutableStateOf(Offset.Zero) }
    val x by animateFloatAsState(drag.x, spring(.88f, 750f), label = "Track pull")
    val y by animateFloatAsState(drag.y, spring(.88f, 750f), label = "Player pull")
    return testTag(if (mini) "miniPlayer" else "fullPlayer")
        .onGloballyPositioned { seek?.parent = it }
        .pointerInput(scroll, seek, m) {
            val slop = viewConfiguration.touchSlop
            val verticalThreshold = if (mini) 34.dp.toPx() else 68.dp.toPx()
            val horizontalThreshold = 60.dp.toPx()
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false)
                if (seek?.contains(first.position, 6.dp.toPx()) == true) return@awaitEachGesture
                var horizontal: Boolean? = null
                var distance = 0f
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.singleOrNull() ?: break
                        if (change.id != first.id || change.isConsumed) break
                        if (!change.pressed) {
                            val action = horizontal ?: break
                            if (action && abs(distance) >= horizontalThreshold) {
                                feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                m.deck.skip(distance < 0)
                            } else if (!action && (if (mini) -distance else distance) >= verticalThreshold) {
                                m.expanded = mini
                            }
                            break
                        }
                        val delta = change.position - first.position
                        if (horizontal == null) {
                            if (delta.getDistance() <= slop) continue
                            horizontal = abs(delta.x) > abs(delta.y)
                            if (!horizontal && (if (mini) delta.y >= 0 else delta.y <= 0 || scroll!!.value > 0)) break
                        }
                        change.consume()
                        distance = if (horizontal) delta.x else delta.y
                        drag = if (horizontal) Offset(distance * .24f, 0f)
                            else Offset(0f, distance * if (mini) .22f else .52f)
                    }
                } finally { drag = Offset.Zero }
            }
        }
        .graphicsLayer {
            translationX = x
            translationY = y
            alpha = 1f - (abs(x) / size.width.coerceAtLeast(1f)).coerceAtMost(.28f)
        }
}
