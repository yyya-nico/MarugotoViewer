package tv.konomi.marugoto

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerFocusTest {
    private val centers = (0..8).associateWith { index ->
        Offset(160f + 320f * (index % 3), 90f + 180f * (index / 3))
    } + mapOf(9 to Offset(890f, 516f), 10 to Offset(936f, 516f))

    @Test
    fun movesBetweenTheNearestVideoAndButtonsWithSevenStations() {
        val visible = (0..6).toList() + listOf(9, 10)
        assertEquals(9, nearestFocus(centers, visible, 5, ViewerDirection.DOWN))
        assertEquals(5, nearestFocus(centers, visible, 9, ViewerDirection.UP))
        assertEquals(5, nearestFocus(centers, visible, 10, ViewerDirection.UP))
        assertEquals(10, nearestFocus(centers, visible, 9, ViewerDirection.RIGHT))
        assertEquals(9, nearestFocus(centers, visible, 10, ViewerDirection.LEFT))
    }

    @Test
    fun usesTheBottomRightTileWhenPresentAndIgnoresHiddenButtons() {
        val all = centers.keys.sorted()
        assertEquals(8, nearestFocus(centers, all, 5, ViewerDirection.DOWN))
        assertEquals(9, nearestFocus(centers, all, 8, ViewerDirection.DOWN))
        assertEquals(8, nearestFocus(centers, all, 9, ViewerDirection.UP))
        assertNull(nearestFocus(centers, (0..8).toList(), 8, ViewerDirection.DOWN))
    }

    @Test
    fun centersTheMiddleTileAndKeepsOuterTilesInsideTheMosaic() {
        val quality = Connection.Quality.FULL_HD
        fun assertPivot(x: Float, y: Float, tile: Int) {
            val pivot = zoomPivot(quality, tile)
            assertEquals(x, pivot.x, 0.0001f)
            assertEquals(y, pivot.y, 0.0001f)
        }
        assertPivot(0f, 0f, 0)
        assertPivot(0.5f, 0f, 1)
        assertPivot(0.5f, 0.5f, 4)
        assertPivot(1f, 0.5f, 5)
        assertPivot(1f, 1f, 8)
    }

    @Test
    fun keepsTheZoomedTileWholeWithoutBlackEdges() {
        for (quality in Connection.Quality.entries) {
            for (tile in 0..8) {
                val pivot = zoomPivot(quality, tile)
                val left = (if (tile % 3 == 0) 0 else if (tile % 3 == 1) quality.tileWidth
                    else quality.width - quality.tileWidth).toFloat() / quality.width
                val right = left + quality.tileWidth.toFloat() / quality.width
                // Screen position of a mosaic point after scaling around the pivot.
                fun screen(x: Float, origin: Float) = origin + (x - origin) * SelectionZoom
                assertTrue(screen(left, pivot.x) >= -0.001f && screen(right, pivot.x) <= 1.001f)
                assertTrue(screen(0f, pivot.x) <= 0.001f && screen(1f, pivot.x) >= 0.999f)
                assertTrue(screen(0f, pivot.y) <= 0.001f && screen(1f, pivot.y) >= 0.999f)
            }
        }
    }

    @Test
    fun readsSavedZoomModes() {
        assertEquals(ZoomMode.FOCUS, ZoomMode.fromKey("focus"))
        assertEquals(ZoomMode.SELECTION, ZoomMode.fromKey("selection"))
        assertNull(ZoomMode.fromKey(null))
        assertNull(ZoomMode.fromKey("unknown"))
    }
}
