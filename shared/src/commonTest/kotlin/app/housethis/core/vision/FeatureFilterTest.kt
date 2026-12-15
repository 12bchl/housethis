package app.housethis.core.vision

import kotlin.test.Test
import kotlin.test.assertEquals

class FeatureFilterTest {
    private val long1 = LineSegment(0f, 0f, 100f, 0f, 1f, 5f)
    private val long2 = LineSegment(0f, 0f, 0f, 80f, 1f, 5f)
    private val short = LineSegment(50f, 50f, 50f, 60f, 1f, 5f)
    private val features = ImageFeatures(width = 200, height = 100, lines = listOf(long1, long2, short))

    @Test
    fun linesFilteredByLength() {
        assertEquals(listOf(long1, long2), features.linesAtLeast(40f))
    }
}
