package app.housethis.core.outline

import app.housethis.core.capture.Attitude
import app.housethis.core.capture.Vec3
import app.housethis.core.vision.GrayImage
import app.housethis.core.vision.Point2
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class OutlineAnalyzerTest {
    private val level = Attitude(Vec3(0.0, -1.0, 0.0), 0)

    private fun image(noise: Float = 3f, value: (Int, Int) -> Float): GrayImage {
        val rnd = Random(7)
        val img = GrayImage(400, 600)
        for (y in 0 until 600) for (x in 0 until 400) img[x, y] = value(x, y) + (rnd.nextFloat() - 0.5f) * 2 * noise
        return img
    }

    /** Bright wall below y=100 and left of x=200. */
    private fun wallCorner(x: Int, y: Int) = if (x < 200 && y >= 100) 180f else 90f

    private val lStroke = listOf(Point2(212f, 580f), Point2(190f, 350f), Point2(210f, 110f), Point2(120f, 92f), Point2(20f, 108f))

    private fun near(v: PathVertex, x: Float, y: Float, tol: Float) = abs(v.x - x) <= tol && abs(v.y - y) <= tol

    @Test
    fun findsCornerOfLShapedEdge() {
        val result = OutlineAnalyzer.analyze(image(value = ::wallCorner), 1.0, lStroke, 45f, level, 500.0, emptyList())
        val best = result.paths.first()
        assertTrue(best.vertices.size == 3, "got ${best.vertices}")
        assertTrue(near(best.vertices[1], 200f, 100f, 2f), "corner ${best.vertices[1]}")
        assertTrue(abs(best.vertices[0].x - 200f) <= 2f && abs(best.vertices[2].y - 100f) <= 2f, "ends ${best.vertices}")
    }

    @Test
    fun worksWithoutGravity() {
        val result = OutlineAnalyzer.analyze(image(value = ::wallCorner), 1.0, lStroke, 45f, null, null, emptyList())
        assertTrue(near(result.paths.first().vertices[1], 200f, 100f, 2f), "got ${result.paths}")
    }

    private val upStroke = listOf(Point2(205f, 580f), Point2(195f, 300f), Point2(205f, 20f))

    @Test
    fun faintStepBeatsLightingRamp() {
        // Ramp of 60 levels across x 210..250 (lamp falloff), faint 8-level step at x=190.
        val img = image { x, _ -> 120f + (if (x >= 190) -8f else 0f) + ((x - 210).coerceIn(0, 40) * 1.5f) }
        val best = OutlineAnalyzer.analyze(img, 1.0, upStroke, 45f, level, 500.0, emptyList()).paths.first()
        assertTrue(best.vertices.all { abs(it.x - 190f) <= 2f }, "got $best")
    }

    @Test
    fun fullLengthFaintEdgeBeatsShortStrongOne() {
        // Faint wall corner at x=200 over the full height, dark poster border at x=220 over the top third only.
        val img = image { x, y -> (if (x >= 200) 110f else 120f) - (if (x >= 220 && y < 200) 80f else 0f) }
        val best = OutlineAnalyzer.analyze(img, 1.0, upStroke, 45f, level, 500.0, emptyList()).paths.first()
        assertTrue(best.vertices.all { abs(it.x - 200f) <= 2f }, "got $best")
    }

    @Test
    fun plumbCreaseBeatsLeaningShadowEdge() {
        // Shadow wedge: boundary leans from x=170 (top) to x=195 (bottom), 25 levels; plumb crease at x=200, 6 levels.
        val img = image { x, y ->
            val shadowEdge = 170 + 25 * y / 600
            when {
                x >= 200 -> 106f
                x >= shadowEdge -> 100f
                else -> 125f
            }
        }
        val best = OutlineAnalyzer.analyze(img, 1.0, upStroke, 45f, level, 500.0, emptyList()).paths.first()
        assertTrue(best.vertices.all { abs(it.x - 200f) <= 2f }, "got $best")
    }

    @Test
    fun parallelCandidatesReachableByJump() {
        val img = image { x, y -> wallCorner(x, y) + if (x >= 225 && y >= 100) 6f else 0f }
        val result = OutlineAnalyzer.analyze(img, 1.0, lStroke, 45f, level, 500.0, emptyList())
        val jumped = result.paths.first().withPieceOnNextParallel(0, result.lines, positive = true)
        assertTrue(jumped != null && abs(jumped.vertices[0].x - 225f) <= 2f, "got $jumped from ${result.lines}")
    }

    @Test
    fun farFractionMeasuresSeparation() {
        val a = listOf(Vec2(0.0, 0.0), Vec2(0.0, 100.0))
        assertTrue(OutlineAnalyzer.farFraction(a, listOf(Vec2(3.0, 0.0), Vec2(3.0, 100.0)), 5.0) == 0.0)
        assertTrue(OutlineAnalyzer.farFraction(a, listOf(Vec2(30.0, 0.0), Vec2(30.0, 100.0)), 5.0) == 1.0)
    }
}
