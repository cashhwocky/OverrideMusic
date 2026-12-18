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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Hit-test once at touch down. A drag can leave the waveform without becoming a swipe. */
internal class SeekArea {
    var dragging = false
        private set

    fun Modifier.reserveWaveform(): Modifier = pointerInput(this@SeekArea) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            dragging = true
            try {
                while (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }) {
                    // Observe only. The Material slider handles seeking and accessibility.
                }
            } finally {
                dragging = false
            }
        }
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
        .pointerInput(scroll, seek, m) {
            val slop = viewConfiguration.touchSlop
            val verticalThreshold = if (mini) 34.dp.toPx() else 68.dp.toPx()
            val horizontalThreshold = 60.dp.toPx()
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false)
                if (BuildConfig.DEBUG) android.util.Log.i("OverrideProbe",
                    "Touch mini=$mini start=${first.position} seek=${seek?.dragging}")
                if (seek?.dragging == true) return@awaitEachGesture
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
