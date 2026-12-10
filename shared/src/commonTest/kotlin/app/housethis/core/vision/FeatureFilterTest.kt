package app.housethis.core.vision

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FeatureFilterTest {
    private val long1 = LineSegment(0f, 0f, 100f, 0f, 1f, 5f)
    private val long2 = LineSegment(0f, 0f, 0f, 80f, 1f, 5f)
    private val short = LineSegment(50f, 50f, 50f, 60f, 1f, 5f)
    private val features = ImageFeatures(
        width = 200,
        height = 100,
        lines = listOf(long1, long2, short),
        corners = emptyList(),
        junctions = listOf(
            Junction(0f, 0f, 0, 1, JunctionKind.L, 90f),
            Junction(50f, 0f, 0, 2, JunctionKind.T, 90f),
        ),
    )

    @Test
    fun junctionNeedsBothLinesAtMinLength() {
        assertEquals(listOf(features.junctions[0]), features.junctionsAtLeast(40f))
        assertEquals(features.junctions, features.junctionsAtLeast(10f))
        assertEquals(emptyList(), features.junctionsAtLeast(90f))
    }

    @Test
    fun linesFilteredByLength() {
        assertEquals(listOf(long1, long2), features.linesAtLeast(40f))
    }

    @Test
    fun picksNearestJunctionWithinRadius() {
        assertEquals(features.junctions[1], features.junctions.nearestTo(40f, 2f, 15f))
        assertNull(features.junctions.nearestTo(25f, 40f, 15f))
    }
}
