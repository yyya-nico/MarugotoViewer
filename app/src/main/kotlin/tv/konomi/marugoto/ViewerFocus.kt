package tv.konomi.marugoto

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

/** How far the mosaic is magnified around the station being heard when zooming is turned on. */
internal const val SelectionZoom = 1.5f

/** When the mosaic is magnified. [key] is the value saved in the preferences. */
internal enum class ZoomMode(val key: String) {
    /** Never zoom. */
    OFF("off"),
    /** Zoom on the station being heard while it has focus; other tiles show the whole mosaic. */
    SELECTION("selection"),
    /** Stay zoomed while a station is heard and follow the focused tile; only silence zooms out. */
    FOCUS("focus");

    companion object {
        fun fromKey(key: String?): ZoomMode? = entries.firstOrNull { it.key == key }
    }
}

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

internal fun isConfirmKey(key: Int): Boolean = when (key) {
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> true
    else -> false
}

internal fun isViewerKey(key: Int): Boolean = isConfirmKey(key) || ViewerDirection.fromKey(key) != null

/**
 * Returns the transform origin, as fractions of the mosaic, that magnifies [tile] by [SelectionZoom].
 * The center tile sits in the middle of the screen. The eight outer tiles are moved toward the edge
 * instead, so no black shows beside the mosaic and the tile still stays whole on screen.
 */
internal fun zoomPivot(quality: Connection.Quality, tile: Int): Offset {
    val leftEdges = intArrayOf(0, quality.tileWidth, quality.width - quality.tileWidth)
    val centerX = (leftEdges[tile % 3] + quality.tileWidth / 2f) / quality.width
    val centerY = (tile / 3 + 0.5f) / 3
    fun pivot(center: Float): Float {
        // Left (or top) edge of the visible window centered on the tile, kept inside the mosaic.
        // The center tile needs no clamping: its centered window already lies inside.
        val window = (center - 0.5f / SelectionZoom).coerceIn(0f, 1f - 1f / SelectionZoom)
        // A pivot p maps the window edge w to p + (w - p) * zoom; solve that for 0.
        return window * SelectionZoom / (SelectionZoom - 1f)
    }
    return Offset(pivot(centerX), pivot(centerY))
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
