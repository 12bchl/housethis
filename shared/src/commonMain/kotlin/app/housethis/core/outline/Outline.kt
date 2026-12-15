package app.housethis.core.outline

import app.housethis.core.vision.Point2
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

/** User swipe along a wireframe edge (full-res upright pixels) and what analysis made of it. */
@Serializable
data class Outline(
    val stroke: List<Point2>,
    val radiusPx: Float,
    /** Null until analyzed; best first. */
    val candidates: List<OutlinePath>? = null,
    val committed: OutlinePath? = null,
    /** Straight edges found in the band; pieces can jump between parallel ones. */
    val lines: List<CandidateLine> = emptyList(),
    val analysisMs: Long = 0,
)

/** Candidate straight edge in the swipe band; full-res coords of its in-band extent. */
@Serializable
data class CandidateLine(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val score: Float, val plumb: Boolean) {
    val line: Line? get() = Line.through(x1.toDouble(), y1.toDouble(), x2.toDouble(), y2.toDouble())
}

@Serializable
data class PathVertex(val x: Float, val y: Float, val tagId: String? = null)

/** Polyline of straight pieces; vertex 0 and last are path ends, the rest are corners. */
@Serializable
data class OutlinePath(val vertices: List<PathVertex>, val score: Float = 0f) {
    fun withVertexMoved(index: Int, x: Float, y: Float): OutlinePath =
        copy(vertices = vertices.mapIndexed { i, v -> if (i == index) v.copy(x = x, y = y) else v })

    /** Splits piece [index] at its point nearest (x, y); the new vertex becomes a corner the user can drag. */
    fun withVertexInserted(index: Int, x: Float, y: Float): OutlinePath {
        val a = vertices[index]
        val b = vertices[index + 1]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0.5f else (((x - a.x) * dx + (y - a.y) * dy) / len2).coerceIn(0f, 1f)
        val inserted = PathVertex(a.x + t * dx, a.y + t * dy)
        return copy(vertices = vertices.subList(0, index + 1) + inserted + vertices.subList(index + 1, vertices.size))
    }

    /** Drops vertex [index] (its tag too); null if that would leave fewer than 2 vertices. */
    fun withVertexRemoved(index: Int): OutlinePath? =
        if (vertices.size <= 2) null else copy(vertices = vertices.filterIndexed { i, _ -> i != index })

    fun pieceLine(index: Int): Line? {
        val a = vertices[index]
        val b = vertices[index + 1]
        return Line.through(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble())
    }

    /** Moves piece [index] sideways by the component of (dx, dy) normal to it; see [withPieceOn]. */
    fun withPieceShifted(index: Int, dx: Float, dy: Float): OutlinePath {
        val l = pieceLine(index) ?: return this
        val offset = dx * l.nx + dy * l.ny
        return withPieceOn(index, l.copy(px = l.px + l.nx * offset, py = l.py + l.ny * offset))
    }

    /**
     * Puts piece [index] (vertices index..index+1) on [line]. Corners move to where [line] meets the neighbouring
     * pieces, so those keep their direction; free ends project onto [line].
     */
    fun withPieceOn(index: Int, line: Line): OutlinePath {
        val a = endOn(line, index, index - 1) ?: return this
        val b = endOn(line, index + 1, index + 1) ?: return this
        return copy(vertices = vertices.mapIndexed { i, v ->
            when (i) {
                index -> v.copy(x = a.x.toFloat(), y = a.y.toFloat())
                index + 1 -> v.copy(x = b.x.toFloat(), y = b.y.toFloat())
                else -> v
            }
        })
    }

    private fun endOn(line: Line, vertex: Int, neighbourPiece: Int): Vec2? {
        val v = vertices[vertex]
        if (neighbourPiece < 0 || neighbourPiece >= vertices.size - 1) return line.at(line.paramOf(v.x.toDouble(), v.y.toDouble()))
        val other = pieceLine(neighbourPiece) ?: return null
        return line.intersect(other)
    }

    /**
     * Candidate lines within [maxAngleDeg] of piece [index], as signed normal offsets at the piece midpoint,
     * nearest first per side. Lines within [minOffsetPx] count as the piece's own line (near-duplicates).
     */
    fun parallelAlternatives(
        index: Int,
        lines: List<CandidateLine>,
        maxAngleDeg: Double = 3.0,
        minOffsetPx: Double = 8.0,
    ): List<Pair<Double, Line>> {
        val own = pieceLine(index) ?: return emptyList()
        val a = vertices[index]
        val b = vertices[index + 1]
        val mx = (a.x + b.x) / 2.0
        val my = (a.y + b.y) / 2.0
        return lines.mapNotNull { it.line }
            .filter { it.angleTo(own) <= maxAngleDeg * kotlin.math.PI / 180 }
            .map { l ->
                val p = l.at(l.paramOf(mx, my))
                ((p.x - mx) * own.nx + (p.y - my) * own.ny) to l
            }
            .filter { abs(it.first) >= minOffsetPx }
            .sortedBy { it.first }
    }

    /** Piece [index] moved to the nearest alternative on the [positive] normal side, or null if none. */
    fun withPieceOnNextParallel(index: Int, lines: List<CandidateLine>, positive: Boolean): OutlinePath? {
        val alts = parallelAlternatives(index, lines)
        val pick = if (positive) alts.firstOrNull { it.first > 0 } else alts.lastOrNull { it.first < 0 }
        return pick?.let { withPieceOn(index, it.second) }
    }

    /** A tag marks at most one vertex: assigning it here removes it from any other vertex. */
    fun withTag(index: Int, tagId: String?): OutlinePath = copy(vertices = vertices.mapIndexed { i, v ->
        when {
            i == index -> v.copy(tagId = tagId)
            tagId != null && v.tagId == tagId -> v.copy(tagId = null)
            else -> v
        }
    })

    fun nearestVertex(x: Float, y: Float, maxDistance: Float): Int? =
        vertices.indices.filter { hypot(vertices[it].x - x, vertices[it].y - y) <= maxDistance }
            .minByOrNull { hypot(vertices[it].x - x, vertices[it].y - y) }

    fun nearestPiece(x: Float, y: Float, maxDistance: Float): Int? =
        (0 until vertices.size - 1).map { it to distanceToPiece(it, x, y) }
            .filter { it.second <= maxDistance }
            .minByOrNull { it.second }?.first

    private fun distanceToPiece(index: Int, x: Float, y: Float): Float {
        val a = vertices[index]
        val b = vertices[index + 1]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return hypot(a.x + t * dx - x, a.y + t * dy - y)
    }
}

/** Infinite line: point + unit direction. */
data class Line(val px: Double, val py: Double, val dx: Double, val dy: Double) {
    val nx: Double get() = -dy
    val ny: Double get() = dx

    fun at(t: Double) = Vec2(px + t * dx, py + t * dy)

    fun paramOf(x: Double, y: Double) = (x - px) * dx + (y - py) * dy

    fun distanceTo(x: Double, y: Double) = abs((x - px) * nx + (y - py) * ny)

    fun intersect(o: Line): Vec2? {
        val denom = dx * o.dy - dy * o.dx
        if (abs(denom) < 1e-9) return null
        val t = ((o.px - px) * o.dy - (o.py - py) * o.dx) / denom
        return at(t)
    }

    /** Acute angle between the two lines, radians. */
    fun angleTo(o: Line): Double {
        val c = abs(dx * o.dx + dy * o.dy).coerceAtMost(1.0)
        return kotlin.math.acos(c)
    }

    companion object {
        fun through(x1: Double, y1: Double, x2: Double, y2: Double): Line? {
            val len = hypot(x2 - x1, y2 - y1)
            if (len < 1e-9) return null
            return Line(x1, y1, (x2 - x1) / len, (y2 - y1) / len)
        }
    }
}

data class Vec2(val x: Double, val y: Double)
