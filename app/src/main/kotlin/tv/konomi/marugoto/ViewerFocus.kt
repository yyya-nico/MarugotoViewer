package tv.konomi.marugoto

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

internal enum class ViewerDirection(val horizontal: Boolean, val sign: Int) {
    LEFT(true, -1),
    RIGHT(true, 1),
    UP(false, -1),
    DOWN(false, 1);

    companion object {
        fun fromKey(key: Int): ViewerDirection? = when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> UP
            KeyEvent.KEYCODE_DPAD_DOWN -> DOWN
            else -> null
        }
    }
}

internal fun isViewerKey(key: Int): Boolean = when (key) {
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> true
    else -> ViewerDirection.fromKey(key) != null
}

internal fun nearestFocus(
    centers: Map<Int, Offset>,
    candidates: List<Int>,
    current: Int,
    direction: ViewerDirection,
): Int? {
    val origin = centers[current] ?: return null
    var bestScore = Float.POSITIVE_INFINITY
    var nearest: Int? = null
    for (candidate in candidates) {
        val center = centers[candidate] ?: continue
        val delta = center - origin
        val forward = (if (direction.horizontal) delta.x else delta.y) * direction.sign
        val sideways = abs(if (direction.horizontal) delta.y else delta.x)
        // Wholech weighs perpendicular distance twice as much as distance along the key direction.
        val score = forward + 2 * sideways
        if (forward > 1 && score < bestScore) {
            bestScore = score
            nearest = candidate
        }
    }
    return nearest
}
