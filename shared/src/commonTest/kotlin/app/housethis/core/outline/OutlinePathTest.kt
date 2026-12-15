package app.housethis.core.outline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OutlinePathTest {
    private val path = OutlinePath(listOf(PathVertex(100f, 500f), PathVertex(100f, 100f, "t"), PathVertex(0f, 50f)))

    private fun assertVertex(x: Float, y: Float, v: PathVertex) {
        assertEquals(x, v.x, 0.01f)
        assertEquals(y, v.y, 0.01f)
    }

    @Test
    fun shiftingPieceSlidesCornerAlongNeighbourAndTranslatesFreeEnd() {
        val shifted = path.withPieceShifted(0, 20f, 7f)
        assertVertex(120f, 500f, shifted.vertices[0])
        assertVertex(120f, 110f, shifted.vertices[1])
        assertVertex(0f, 50f, shifted.vertices[2])
        assertEquals("t", shifted.vertices[1].tagId)
    }

    @Test
    fun insertedVertexSplitsPieceAtNearestPoint() {
        val split = path.withVertexInserted(0, 130f, 300f)
        assertEquals(4, split.vertices.size)
        assertVertex(100f, 300f, split.vertices[1])
        assertEquals(path.vertices[1], split.vertices[2])
        assertVertex(100f, 100f, path.withVertexInserted(0, 0f, -50f).vertices[1])
    }

    @Test
    fun removingVertexKeepsAtLeastTwo() {
        val shorter = assertNotNull(path.withVertexRemoved(1))
        assertEquals(listOf(path.vertices[0], path.vertices[2]), shorter.vertices)
        assertNull(shorter.withVertexRemoved(0))
    }

    @Test
    fun movingVertexKeepsTag() {
        val moved = path.withVertexMoved(1, 90f, 95f)
        assertVertex(90f, 95f, moved.vertices[1])
        assertEquals("t", moved.vertices[1].tagId)
    }

    @Test
    fun jumpsToNearestParallelCandidateOnEitherSide() {
        val lines = listOf(
            CandidateLine(130f, 0f, 130f, 600f, 1f, true),
            CandidateLine(115f, 0f, 115f, 600f, 1f, true),
            CandidateLine(80f, 0f, 80f, 600f, 1f, true),
            CandidateLine(100f, 0f, 100f, 600f, 1f, true),
            CandidateLine(0f, 300f, 600f, 320f, 1f, false),
        )
        val right = assertNotNull(path.withPieceOnNextParallel(0, lines, positive = false))
        val left = assertNotNull(path.withPieceOnNextParallel(0, lines, positive = true))
        val xs = setOf(right.vertices[0].x, left.vertices[0].x)
        assertEquals(setOf(115f, 80f), xs.map { kotlin.math.round(it) }.toSet())
        assertNull(path.withPieceOnNextParallel(0, lines.take(1).map { it.copy(x1 = 300f, x2 = 0f) }, positive = true))
    }

    @Test
    fun tagMovesBetweenVertices() {
        val tagged = path.withTag(0, "t")
        assertEquals(listOf("t", null, null), tagged.vertices.map { it.tagId })
        assertEquals(listOf("t", null, "u"), tagged.withTag(2, "u").vertices.map { it.tagId })
        assertEquals(listOf(null, null, null), tagged.withTag(0, null).vertices.map { it.tagId })
    }

    @Test
    fun picksNearestVertexAndPiece() {
        assertEquals(1, path.nearestVertex(104f, 98f, 10f))
        assertNull(path.nearestVertex(150f, 300f, 10f))
        assertEquals(0, path.nearestPiece(105f, 300f, 10f))
        assertEquals(1, path.nearestPiece(50f, 76f, 10f))
    }

    @Test
    fun linesIntersect() {
        val a = assertNotNull(Line.through(0.0, 0.0, 10.0, 0.0))
        val b = assertNotNull(Line.through(5.0, -5.0, 5.0, 5.0))
        assertEquals(Vec2(5.0, 0.0), a.intersect(b))
        assertNull(a.intersect(a.copy(py = 3.0)))
    }
}
