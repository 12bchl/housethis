package app.housethis.core.outline

import app.housethis.core.capture.Attitude
import app.housethis.core.vision.LineSegment
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** Homogeneous image point; w = 0 means a direction (vanishing point at infinity). */
data class Homogeneous(val x: Double, val y: Double, val w: Double) {
    /** Unit direction from (px, py) toward this point, or null if (px, py) is the point itself. */
    fun directionFrom(px: Double, py: Double): Vec2? {
        val dx = x - px * w
        val dy = y - py * w
        val len = hypot(dx, dy)
        if (len < 1e-12) return null
        return Vec2(dx / len, dy / len)
    }

    fun scaled(factor: Double) = Homogeneous(x * factor, y * factor, w)

    /** Finite point, or null when at (or practically at) infinity. */
    fun finite(): Vec2? = if (abs(w) < 1e-12) null else Vec2(x / w, y / w)
}

/** Where plumb lines of the scene converge in the image. */
object VerticalVanishingPoint {
    /**
     * From gravity: down vector in camera frame (x right, y down, z forward) projected with focal [focalPx]
     * and principal point at the image center. Camera looks along device -z.
     */
    fun fromGravity(attitude: Attitude, focalPx: Double, width: Int, height: Int): Homogeneous {
        val d = attitude.downInImage
        val dz = -attitude.down.z
        val cx = width / 2.0
        val cy = height / 2.0
        return Homogeneous(focalPx * d.x + cx * dz, focalPx * d.y + cy * dz, dz)
    }

    val IMAGE_DOWN = Homogeneous(0.0, 1.0, 0.0)

    /**
     * RANSAC over pairs of long segments within [toleranceDeg] of [prior]: each pair's intersection is a hypothesis,
     * kept only if its direction at the image center is within [toleranceDeg] of the prior's; the one whose inliers
     * (within [inlierDeg]) have the most total length wins, then least squares on those inliers.
     * Gravity alone was off by 1.1 and 1.5 deg on real captures; a leaning lamp pole once agreed with the bad prior,
     * which an iterative refit followed but total inlier length does not.
     * Keeps the prior with fewer than [minLines] inliers.
     */
    fun refine(
        prior: Homogeneous,
        lines: List<LineSegment>,
        width: Int,
        height: Int,
        toleranceDeg: Double = 4.0,
        inlierDeg: Double = 0.5,
        minLengthFraction: Double = 0.05,
        minLines: Int = 3,
    ): Homogeneous {
        val minLength = minLengthFraction * max(width, height)
        val near = lines.filter { it.length >= minLength && angleToVpDeg(it, prior) <= toleranceDeg }
            .sortedByDescending { it.length }.take(MAX_RANSAC_LINES)
        val cx = width / 2.0
        val cy = height / 2.0
        val priorDir = prior.directionFrom(cx, cy) ?: return prior
        var best: List<LineSegment> = emptyList()
        var bestSupport = 0.0
        for (i in near.indices) for (j in i + 1 until near.size) {
            val vp = intersection(near[i], near[j]) ?: continue
            val dir = vp.directionFrom(cx, cy) ?: continue
            if (acos(abs(dir.x * priorDir.x + dir.y * priorDir.y).coerceAtMost(1.0)) * 180 / PI > toleranceDeg) continue
            val inliers = near.filter { angleToVpDeg(it, vp) <= inlierDeg }
            val support = inliers.sumOf { it.length.toDouble() }
            if (support > bestSupport) {
                bestSupport = support
                best = inliers
            }
        }
        if (best.size < minLines) return prior
        return fit(best, width, height) ?: prior
    }

    private const val MAX_RANSAC_LINES = 60

    private fun intersection(a: LineSegment, b: LineSegment): Homogeneous? {
        val la = doubleArrayOf((a.y1 - a.y2).toDouble(), (a.x2 - a.x1).toDouble(), a.x1.toDouble() * a.y2 - a.x2.toDouble() * a.y1)
        val lb = doubleArrayOf((b.y1 - b.y2).toDouble(), (b.x2 - b.x1).toDouble(), b.x1.toDouble() * b.y2 - b.x2.toDouble() * b.y1)
        val x = la[1] * lb[2] - la[2] * lb[1]
        val y = la[2] * lb[0] - la[0] * lb[2]
        val w = la[0] * lb[1] - la[1] * lb[0]
        val n = sqrt(x * x + y * y + w * w)
        if (n < 1e-12) return null
        return Homogeneous(x / n, y / n, w / n)
    }

    internal fun angleToVpDeg(s: LineSegment, vp: Homogeneous): Double {
        val mx = (s.x1 + s.x2) / 2.0
        val my = (s.y1 + s.y2) / 2.0
        val d = vp.directionFrom(mx, my) ?: return 0.0
        val len = s.length.toDouble()
        val c = abs(((s.x2 - s.x1) * d.x + (s.y2 - s.y1) * d.y) / len).coerceAtMost(1.0)
        return acos(c) * 180 / PI
    }

    private fun fit(segments: List<LineSegment>, width: Int, height: Int): Homogeneous? {
        val cx = width / 2.0
        val cy = height / 2.0
        val s = max(width, height).toDouble()
        val m = Array(3) { DoubleArray(3) }
        for (seg in segments) {
            val p = doubleArrayOf((seg.x1 - cx) / s, (seg.y1 - cy) / s, 1.0)
            val q = doubleArrayOf((seg.x2 - cx) / s, (seg.y2 - cy) / s, 1.0)
            val l = doubleArrayOf(p[1] * q[2] - p[2] * q[1], p[2] * q[0] - p[0] * q[2], p[0] * q[1] - p[1] * q[0])
            val n = hypot(l[0], l[1])
            if (n < 1e-12) continue
            val weight = seg.length / s
            for (i in 0..2) for (j in 0..2) m[i][j] += weight * l[i] * l[j] / (n * n)
        }
        val v = smallestEigenvector(m) ?: return null
        return Homogeneous(v[0] * s + cx * v[2], v[1] * s + cy * v[2], v[2])
    }

    /** Jacobi rotations on a symmetric 3x3 matrix. */
    internal fun smallestEigenvector(input: Array<DoubleArray>): DoubleArray? {
        val a = Array(3) { input[it].copyOf() }
        val v = Array(3) { i -> DoubleArray(3) { j -> if (i == j) 1.0 else 0.0 } }
        repeat(50) {
            var p = 0
            var q = 1
            for ((i, j) in listOf(0 to 2, 1 to 2)) if (abs(a[i][j]) > abs(a[p][q])) { p = i; q = j }
            if (abs(a[p][q]) < 1e-15) return@repeat
            val theta = (a[q][q] - a[p][p]) / (2 * a[p][q])
            val t = (if (theta >= 0) 1.0 else -1.0) / (abs(theta) + sqrt(theta * theta + 1))
            val c = 1 / sqrt(t * t + 1)
            val sn = t * c
            for (k in 0..2) {
                val akp = a[k][p]
                val akq = a[k][q]
                a[k][p] = c * akp - sn * akq
                a[k][q] = sn * akp + c * akq
            }
            for (k in 0..2) {
                val apk = a[p][k]
                val aqk = a[q][k]
                a[p][k] = c * apk - sn * aqk
                a[q][k] = sn * apk + c * aqk
            }
            for (k in 0..2) {
                val vkp = v[k][p]
                val vkq = v[k][q]
                v[k][p] = c * vkp - sn * vkq
                v[k][q] = sn * vkp + c * vkq
            }
        }
        val idx = (0..2).minByOrNull { a[it][it] } ?: return null
        val out = DoubleArray(3) { v[it][idx] }
        return if (out.any { it.isNaN() }) null else out
    }
}
