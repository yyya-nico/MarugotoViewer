package tv.konomi.marugoto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerFocusTest {
    private val buttons = listOf(9, 10)

    @Test
    fun movesToTheButtonsInsteadOfDiagonalTilesWithSevenStations() {
        val tiles = (0..6).toList()
        // No diagonal jumps between the center tile and the bottom-left tile.
        assertNull(gridFocus(tiles, buttons, 4, ViewerDirection.DOWN))
        assertEquals(9, gridFocus(tiles, buttons, 6, ViewerDirection.RIGHT))
        assertEquals(9, gridFocus(tiles, buttons, 5, ViewerDirection.DOWN))
        assertEquals(5, gridFocus(tiles, buttons, 9, ViewerDirection.UP))
        assertEquals(5, gridFocus(tiles, buttons, 10, ViewerDirection.UP))
        assertEquals(6, gridFocus(tiles, buttons, 9, ViewerDirection.LEFT))
        assertEquals(10, gridFocus(tiles, buttons, 9, ViewerDirection.RIGHT))
        assertEquals(9, gridFocus(tiles, buttons, 10, ViewerDirection.LEFT))
        assertNull(gridFocus(tiles, buttons, 10, ViewerDirection.RIGHT))
    }

    @Test
    fun skipsEmptyTilesAlongTheRowOrColumn() {
        val tiles = listOf(0, 2, 3, 4, 5, 6, 7)
        assertEquals(2, gridFocus(tiles, buttons, 0, ViewerDirection.RIGHT))
        assertEquals(0, gridFocus(tiles, buttons, 2, ViewerDirection.LEFT))
        assertEquals(4, gridFocus(tiles, buttons, 7, ViewerDirection.UP))
        assertNull(gridFocus(tiles, buttons, 4, ViewerDirection.UP))
        assertEquals(9, gridFocus(tiles, buttons, 7, ViewerDirection.RIGHT))
    }

    @Test
    fun putsTheButtonsBelowTheBottomRightTileWhenPresentAndIgnoresHiddenButtons() {
        val all = (0..8).toList()
        assertEquals(8, gridFocus(all, buttons, 5, ViewerDirection.DOWN))
        assertEquals(9, gridFocus(all, buttons, 8, ViewerDirection.DOWN))
        assertEquals(8, gridFocus(all, buttons, 9, ViewerDirection.UP))
        assertNull(gridFocus(all, buttons, 9, ViewerDirection.LEFT))
        assertNull(gridFocus(all, buttons, 8, ViewerDirection.RIGHT))
        assertNull(gridFocus(all, emptyList(), 8, ViewerDirection.DOWN))
        assertNull(gridFocus((0..6).toList(), emptyList(), 6, ViewerDirection.RIGHT))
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
    fun movesOldZoomSettingsToLongPressZoom() {
        assertTrue(readLongPressZoom(true, "off", false))
        assertFalse(readLongPressZoom(false, "focus", true))
        assertFalse(readLongPressZoom(null, "off", true))
        assertTrue(readLongPressZoom(null, "selection", false))
        assertTrue(readLongPressZoom(null, "focus", false))
        assertTrue(readLongPressZoom(null, null, true))
        assertFalse(readLongPressZoom(null, null, false))
    }
}
