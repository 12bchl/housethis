package app.housethis.core.outline

import app.housethis.core.vision.Point2
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.hypot

/** Turns a hand swipe into a few straight pieces: one per wireframe edge the user traced. */
object StrokeStraightener {
    /**
     * Douglas-Peucker at [tolerance] x [radiusPx], then repeatedly: pieces shorter than [minPieceFraction] x [radiusPx]
     * collapse (inner ones to their midpoint, end ones into the neighbour) and turns under [minTurnDeg] straighten out.
     */
    fun straighten(
        stroke: List<Point2>,
        radiusPx: Float,
        tolerance: Double = 0.3,
        minPieceFraction: Double = 0.75,
        minTurnDeg: Double = 25.0,
    ): List<Point2> {
        val pts = stroke.fold(ArrayList<Point2>()) { acc, p -> if (acc.isEmpty() || acc.last() != p) acc += p; acc }
        if (pts.size < 2) return pts
        var out = simplify(pts, tolerance * radiusPx).toMutableList()
        val minPiece = minPieceFraction * radiusPx
        var changed = true
        while (changed && out.size > 2) {
            changed = false
            val shortest = (0 until out.size - 1).minByOrNull { dist(out[it], out[it + 1]) }!!
            if (dist(out[shortest], out[shortest + 1]) < minPiece) {
                when (shortest) {
                    0 -> out.removeAt(1)
                    out.size - 2 -> out.removeAt(out.size - 2)
                    else -> {
                        val a = out[shortest]
                        val b = out[shortest + 1]
                        out[shortest] = Point2((a.x + b.x) / 2, (a.y + b.y) / 2)
                        out.removeAt(shortest + 1)
                    }
                }
                changed = true
                continue
            }
            val flat = (1 until out.size - 1).minByOrNull { turnDeg(out[it - 1], out[it], out[it + 1]) }!!
            if (turnDeg(out[flat - 1], out[flat], out[flat + 1]) < minTurnDeg) {
                out.removeAt(flat)
                changed = true
            }
        }
        if (out.size == 2 && dist(out[0], out[1]) == 0.0) out = mutableListOf(out[0])
        return out
    }

    private fun simplify(pts: List<Point2>, epsilon: Double): List<Point2> {
        val keep = BooleanArray(pts.size)
        keep[0] = true
        keep[pts.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to pts.size - 1)
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            var worst = -1
            var worstDist = epsilon
            for (i in a + 1 until b) {
                val d = segmentDistance(pts[i], pts[a], pts[b])
                if (d > worstDist) { worst = i; worstDist = d }
            }
            if (worst >= 0) {
                keep[worst] = true
                stack.addLast(a to worst)
                stack.addLast(worst to b)
            }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    private fun dist(a: Point2, b: Point2) = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble())

    private fun segmentDistance(p: Point2, a: Point2, b: Point2): Double {
        val dx = (b.x - a.x).toDouble()
        val dy = (b.y - a.y).toDouble()
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(a.x + t * dx - p.x, a.y + t * dy - p.y)
    }

    private fun turnDeg(a: Point2, b: Point2, c: Point2): Double {
        val ux = (b.x - a.x).toDouble()
        val uy = (b.y - a.y).toDouble()
        val vx = (c.x - b.x).toDouble()
        val vy = (c.y - b.y).toDouble()
        val n = hypot(ux, uy) * hypot(vx, vy)
        if (n == 0.0) return 0.0
        return acos(((ux * vx + uy * vy) / n).coerceIn(-1.0, 1.0)) * 180 / PI
    }
}
