package app.housethis.core.vision

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeatureExtractorTest {
    @Test
    fun rectangleEdgesAppearAsLines() {
        val features = FeatureExtractor.extract(rectangleImage())
        val horizontal = features.lines.filter { abs(it.y1 - it.y2) < 2 && it.length > 100 }
        val vertical = features.lines.filter { abs(it.x1 - it.x2) < 2 && it.length > 80 }
        assertTrue(horizontal.any { abs(it.y1 - 60) < 2 } && horizontal.any { abs(it.y1 - 180) < 2 }, "got ${features.lines}")
        assertTrue(vertical.any { abs(it.x1 - 80) < 2 } && vertical.any { abs(it.x1 - 240) < 2 }, "got ${features.lines}")
    }

    @Test
    fun scalingMapsCoordinatesToFullResolution() {
        val features = FeatureExtractor.extract(rectangleImage())
        val scaled = features.scaledTo(features.width * 4, features.height * 4)
        assertEquals(features.lines.first().x1 * 4, scaled.lines.first().x1)
    }
}
