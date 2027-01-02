package io.betterstremio.tv.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Moves a page of sections up and down as one picture. The sections are composed once, so that a step only shifts them,
 * and a step taken while the page still moves goes on at its speed instead of starting from a standstill.
 */
class SectionScroll(val state: ScrollState, private val scope: CoroutineScope) {
    private class Place(val top: Float, val height: Int)

    private val places = HashMap<String, Place>()
    private var focused: String? = null
    private var job: Job? = null
    private var velocity = 0f

    fun section(key: String) = Modifier.onPlaced {
        val place = Place(it.positionInParent().y, it.size.height)
        val before = places.put(key, place)
        // A section that loads later above the focused one must not push it away.
        if (key == focused && job?.isActive != true && before != null && before.top != place.top) state.dispatchRawDelta(place.top - before.top)
    }

    /** Puts the section where the first one is when the page opens: below the page's own top padding. */
    fun toTop(key: String) {
        focused = key
        places[key]?.let { glide(it.top) }
    }

    /** Shows the section's end. [padding] is the page's own, at the top and the bottom together. */
    fun toEnd(key: String, padding: Float) {
        focused = key
        places[key]?.let { glide(it.top + it.height + padding - state.viewportSize) }
    }

    private fun glide(to: Float) {
        val target = to.coerceIn(0f, state.maxValue.toFloat())
        val from = velocity
        job?.cancel()
        job = scope.launch {
            var last = state.value.toFloat()
            animate(last, target, from, spring(Spring.DampingRatioNoBouncy, STIFFNESS, 0.5f)) { value, speed ->
                state.dispatchRawDelta(value - last)
                last = value
                velocity = speed
            }
            velocity = 0f
        }
    }

    private companion object {
        /** About 0.35 seconds for a section. */
        const val STIFFNESS = 260f
    }
}

@Composable
fun rememberSectionScroll(): SectionScroll {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    return remember(state) { SectionScroll(state, scope) }
}
