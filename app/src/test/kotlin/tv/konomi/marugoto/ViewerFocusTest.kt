package tv.konomi.marugoto

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
