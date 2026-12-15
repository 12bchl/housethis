package app.housethis.core.outline

import app.housethis.core.vision.Point2
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokeStraightenerTest {
    private fun near(p: Point2, x: Float, y: Float, tol: Float) = abs(p.x - x) <= tol && abs(p.y - y) <= tol

    @Test
    fun wobblyLShapeBecomesTwoPieces() {
        val up = (0..40).map { i -> Point2(500f + 15f * sin(i * 0.7f), 1000f - i * 20f) }
        val left = (1..30).map { i -> Point2(500f - i * 15f, 200f + 12f * sin(i * 0.9f)) }
        val pieces = StrokeStraightener.straighten(up + left, radiusPx = 100f)
        assertEquals(3, pieces.size, "got $pieces")
        assertTrue(near(pieces[1], 500f, 200f, 30f), "corner ${pieces[1]}")
    }

    @Test
    fun smallHookAtCornerCollapses() {
        val stroke = listOf(Point2(0f, 1000f), Point2(0f, 300f), Point2(40f, 260f), Point2(0f, 240f), Point2(-600f, 240f))
        val pieces = StrokeStraightener.straighten(stroke, radiusPx = 100f)
        assertEquals(3, pieces.size, "got $pieces")
        assertTrue(near(pieces[1], 10f, 260f, 40f), "corner ${pieces[1]}")
    }

    @Test
    fun straightSwipeStaysOnePiece() {
        val stroke = (0..50).map { Point2(100f + (it % 3) * 4f, it * 30f) }
        assertEquals(2, StrokeStraightener.straighten(stroke, radiusPx = 100f).size)
    }
}
