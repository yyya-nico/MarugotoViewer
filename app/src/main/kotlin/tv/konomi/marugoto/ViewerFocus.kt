package tv.konomi.marugoto

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

/** How far the mosaic is magnified around the station being heard when zooming is turned on. */
internal const val SelectionZoom = 1.5f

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

/**
 * Returns the transform origin, as fractions of the mosaic, that magnifies [tile] by [SelectionZoom].
 * The view is centered on the tile but clamped to the mosaic, so the edges never show black bars
 * and a corner tile stays whole on screen.
 */
internal fun zoomPivot(quality: Connection.Quality, tile: Int): Offset {
    val centerX = tileLeft(quality, tile) + quality.tileWidth / 2f / quality.width
    val centerY = (tile / 3 + 0.5f) / 3
    fun pivot(center: Float): Float {
        // Left (or top) edge of the visible window, kept inside the mosaic.
        val window = (center - 0.5f / SelectionZoom).coerceIn(0f, 1f - 1f / SelectionZoom)
        // A pivot p maps the window edge w to p + (w - p) * zoom; solve that for 0.
        return window * SelectionZoom / (SelectionZoom - 1f)
    }
    return Offset(pivot(centerX), pivot(centerY))
}

/** Whether [tile] stays wholly on screen when the mosaic is magnified around [pivot]. */
internal fun tileFitsZoom(quality: Connection.Quality, pivot: Offset, tile: Int): Boolean {
    fun screen(position: Float, origin: Float) = origin + (position - origin) * SelectionZoom
    val left = tileLeft(quality, tile)
    val top = (tile / 3) / 3f
    val tolerance = 0.001f
    return screen(left, pivot.x) >= -tolerance &&
        screen(left + quality.tileWidth.toFloat() / quality.width, pivot.x) <= 1f + tolerance &&
        screen(top, pivot.y) >= -tolerance && screen(top + 1f / 3, pivot.y) <= 1f + tolerance
}

private fun tileLeft(quality: Connection.Quality, tile: Int): Float {
    val leftEdges = intArrayOf(0, quality.tileWidth, quality.width - quality.tileWidth)
    return leftEdges[tile % 3].toFloat() / quality.width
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
