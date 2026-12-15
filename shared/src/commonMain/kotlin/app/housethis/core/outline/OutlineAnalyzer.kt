package app.housethis.core.outline

import app.housethis.core.capture.Attitude
import app.housethis.core.vision.GrayImage
import app.housethis.core.vision.LineSegment
import app.housethis.core.vision.Point2
import app.housethis.core.vision.gaussianBlur
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.time.TimeSource

data class OutlineParams(
    val blurSigma: Float = 0.8f,
    /**
     * Edge-ness = |normal gradient| on the line minus the mean |normal gradient| this far to either side (analysis px),
     * clamped at 0, signed by the on-line gradient: lighting ramps and lines beside an edge score 0.
     */
    val edgeOffsetPx: Double = 2.0,
    /**
     * Per-sample edge-ness saturates at this x the image's median gradient magnitude, so a long faint edge covering the
     * whole piece beats a short high-contrast one (poster border) covering part of it.
     */
    val saturation: Double = 6.0,
    /** Search window around each straightened piece. */
    val maxAngleDeg: Double = 20.0,
    /** Ends of each piece skipped when scoring, as a fraction of its length (other edges cross there). */
    val endTrim: Double = 0.1,
    val candidatesPerPiece: Int = 6,
    val plumbBonus: Double = 2.0,
    /** Free-search lines this close to the plumb direction also get [plumbBonus]. */
    val plumbToleranceDeg: Double = 1.0,
    val minCornerAngleDeg: Double = 15.0,
    /** Corner cost = this x median best piece score x (distance from swipe corner / band radius)^2. */
    val cornerWeight: Double = 0.5,
    val beamWidth: Int = 64,
    val maxPaths: Int = 4,
    /** Paths count as alternatives only if this fraction of their length lies farther than [distinctPx] from each kept path. */
    val distinctFraction: Double = 0.1,
    /** Full-res pixels. */
    val distinctPx: Double = 10.0,
)

data class OutlineResult(
    val paths: List<OutlinePath>,
    val lines: List<CandidateLine>,
    /** Straightened swipe the paths follow, full-res. */
    val pieces: List<Point2>,
    /** Refined vertical vanishing point, full-res coords; null without gravity. */
    val verticalVp: Homogeneous?,
    val elapsedMs: Long,
)

/**
 * Swipe -> straight pieces ([StrokeStraightener]) -> per piece, the best few straight edges near it -> chain them so
 * consecutive lines meet near the swipe's corners. Edges are scored by edge-ness (gradient peak, not lighting ramps).
 */
object OutlineAnalyzer {
    /**
     * [image] is a downscale of the full-res upright photo by [scale] (analysis px per full-res px).
     * [lines] = full-res detected segments, used to correct the gravity VP. Everything returned is full-res.
     */
    fun analyze(
        image: GrayImage,
        scale: Double,
        stroke: List<Point2>,
        radiusPx: Float,
        attitude: Attitude?,
        focalPx: Double?,
        lines: List<LineSegment>,
        params: OutlineParams = OutlineParams(),
    ): OutlineResult {
        val start = TimeSource.Monotonic.markNow()
        val fullW = (image.width / scale).roundToInt()
        val fullH = (image.height / scale).roundToInt()
        val vpFull = if (attitude != null && focalPx != null) {
            VerticalVanishingPoint.refine(VerticalVanishingPoint.fromGravity(attitude, focalPx, fullW, fullH), lines, fullW, fullH)
        } else {
            null
        }
        val pieces = StrokeStraightener.straighten(stroke, radiusPx)
        fun done(paths: List<OutlinePath>, cands: List<CandidateLine>) =
            OutlineResult(paths, cands, pieces, vpFull, start.elapsedNow().inWholeMilliseconds)
        if (pieces.size < 2) return done(emptyList(), emptyList())

        val run = Run(EdgeField(image.gaussianBlur(params.blurSigma)), vpFull?.scaled(scale), params, radiusPx * scale)
        val corners = pieces.map { Vec2(it.x * scale, it.y * scale) }
        val perPiece = (0 until corners.size - 1).map { k -> run.candidates(corners[k], corners[k + 1]) }
        val inv = 1 / scale
        val kept = ArrayList<List<Vec2>>()
        val paths = ArrayList<OutlinePath>()
        for (c in run.chain(corners, perPiece)) {
            if (paths.size >= params.maxPaths) break
            if (kept.any { farFraction(c.points, it, params.distinctPx * scale) < params.distinctFraction }) continue
            kept += c.points
            paths += OutlinePath(c.points.map { PathVertex((it.x * inv).toFloat(), (it.y * inv).toFloat()) }, c.score.toFloat())
        }
        val candidateLines = perPiece.flatMapIndexed { k, cands ->
            cands.map { c ->
                val a = c.line.at(c.line.paramOf(corners[k].x, corners[k].y))
                val b = c.line.at(c.line.paramOf(corners[k + 1].x, corners[k + 1].y))
                CandidateLine(
                    (a.x * inv).toFloat(), (a.y * inv).toFloat(), (b.x * inv).toFloat(), (b.y * inv).toFloat(),
                    c.score.toFloat(), c.plumb,
                )
            }
        }
        return done(paths, candidateLines)
    }

    internal class EdgeField(img: GrayImage) {
        val width = img.width
        val height = img.height
        val gx = FloatArray(width * height)
        val gy = FloatArray(width * height)

        init {
            val p = img.pixels
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val i = y * width + x
                    gx[i] = (p[y * width + min(x + 1, width - 1)] - p[y * width + max(x - 1, 0)]) / 2
                    gy[i] = (p[min(y + 1, height - 1) * width + x] - p[max(y - 1, 0) * width + x]) / 2
                }
            }
        }

        val medianMagnitude: Double = run {
            val mags = ArrayList<Float>()
            var i = 0
            while (i < gx.size) {
                mags += hypot(gx[i], gy[i])
                i += 7
            }
            mags.sort()
            mags[mags.size / 2].toDouble().coerceAtLeast(0.05)
        }

        /** Bilinear gradient dotted with (nx, ny). */
        fun normal(x: Double, y: Double, nx: Double, ny: Double): Double {
            val fx = x.coerceIn(0.0, width - 1.001)
            val fy = y.coerceIn(0.0, height - 1.001)
            val x0 = fx.toInt()
            val y0 = fy.toInt()
            val ax = fx - x0
            val ay = fy - y0
            val i = y0 * width + x0
            fun lerp(a: FloatArray) =
                (a[i] * (1 - ax) + a[i + 1] * ax) * (1 - ay) + (a[i + width] * (1 - ax) + a[i + width + 1] * ax) * ay
            return lerp(gx) * nx + lerp(gy) * ny
        }
    }

    internal class PieceCandidate(val line: Line, val score: Double, val plumb: Boolean)

    internal class Chain(val points: List<Vec2>, val score: Double)

    private class Run(val field: EdgeField, val vp: Homogeneous?, val params: OutlineParams, val radius: Double) {
        val w = field.width
        val h = field.height
        val cap = params.saturation * field.medianMagnitude

        /**
         * Evidence along [line] between params [ta]..[tb], sampled every [step] px: the larger of
         * step evidence (gradient peaks on the line) and crease evidence (valley/ridge: opposite gradients on both
         * sides, flat on the line, as at a shaded inside corner). Each is summed with its polarity, so it must be
         * consistent along the line, and saturated per sample; [TIE_BREAK] of the raw value orders near-equal lines.
         */
        fun evidence(line: Line, ta: Double, tb: Double, step: Double): Double {
            val (lo, hi) = clip(line, w, h)
            val from = max(min(ta, tb), lo)
            val to = min(max(ta, tb), hi)
            val d = params.edgeOffsetPx
            var stepSum = 0.0
            var creaseSum = 0.0
            var t = from
            while (t <= to) {
                val x = line.px + t * line.dx
                val y = line.py + t * line.dy
                val on = field.normal(x, y, line.nx, line.ny)
                val left = field.normal(x - d * line.nx, y - d * line.ny, line.nx, line.ny)
                val right = field.normal(x + d * line.nx, y + d * line.ny, line.nx, line.ny)
                val peak = abs(on) - (abs(left) + abs(right)) / 2
                if (peak > 0) stepSum += sign(on) * saturate(peak)
                if (left * right < 0) {
                    val crease = min(abs(left), abs(right)) - abs(on)
                    if (crease > 0) creaseSum += sign(right) * saturate(crease)
                }
                t += step
            }
            return max(abs(stepSum), abs(creaseSum)) * step
        }

        private fun saturate(v: Double) = cap * tanh(v / cap) + TIE_BREAK * v

        /** Evidence over the trimmed span of piece a..b projected onto [line]. */
        fun score(line: Line, a: Vec2, b: Vec2, step: Double): Double {
            val ta = line.paramOf(a.x, a.y)
            val tb = line.paramOf(b.x, b.y)
            val trim = params.endTrim * abs(tb - ta)
            return evidence(line, min(ta, tb) + trim, max(ta, tb) - trim, step)
        }

        fun candidates(a: Vec2, b: Vec2): List<PieceCandidate> {
            if (hypot(b.x - a.x, b.y - a.y) < 1e-6) return emptyList()
            val base = atan2(b.y - a.y, b.x - a.x)
            val mid = Vec2((a.x + b.x) / 2, (a.y + b.y) / 2)
            fun lineAt(angle: Double, offset: Double): Line {
                val dx = cos(angle)
                val dy = sin(angle)
                return Line(mid.x - dy * offset, mid.y + dx * offset, dx, dy)
            }

            val coarse = ArrayList<Triple<Double, Double, Double>>()
            val maxAngle = params.maxAngleDeg * PI / 180
            var angle = -maxAngle
            while (angle <= maxAngle + 1e-9) {
                var off = -radius
                while (off <= radius) {
                    coarse += Triple(score(lineAt(base + angle, off), a, b, 2.0), angle, off)
                    off += 1.5
                }
                angle += PI / 180
            }
            coarse.sortByDescending { it.first }
            val seeds = ArrayList<Pair<Double, Double>>()
            for ((_, sa, so) in coarse) {
                if (seeds.size >= 2 * params.candidatesPerPiece) break
                if (seeds.none { abs(it.first - sa) < 2 * PI / 180 && abs(it.second - so) < 4.0 }) seeds += sa to so
            }
            val found = ArrayList<PieceCandidate>()
            for ((sa, so) in seeds) {
                var best: PieceCandidate? = null
                for (da in -4..4) for (dOff in -3..3) {
                    val line = lineAt(base + sa + da * 0.25 * PI / 180, so + dOff * 0.5)
                    val s = score(line, a, b, 1.0)
                    if (best == null || s > best.score) best = PieceCandidate(line, s, plumb = false)
                }
                found += best!!
            }
            found.replaceAll { c -> if (isPlumb(c.line, mid)) PieceCandidate(c.line, c.score * params.plumbBonus, plumb = true) else c }
            found += plumbCandidates(a, b, mid)
            found.sortByDescending { it.score }
            val out = ArrayList<PieceCandidate>()
            for (c in found) {
                if (out.size >= params.candidatesPerPiece) break
                val m = c.line.at(c.line.paramOf(mid.x, mid.y))
                if (out.none { it.line.angleTo(c.line) < PI / 180 && it.line.distanceTo(m.x, m.y) < 3.0 }) out += c
            }
            return out
        }

        private fun isPlumb(line: Line, at: Vec2): Boolean {
            val d = vp?.directionFrom(at.x, at.y) ?: return false
            return line.angleTo(Line(at.x, at.y, d.x, d.y)) <= params.plumbToleranceDeg * PI / 180
        }

        /** Lines through the vertical VP near a roughly plumb piece; wall edges are plumb, so these get [OutlineParams.plumbBonus]. */
        private fun plumbCandidates(a: Vec2, b: Vec2, mid: Vec2): List<PieceCandidate> {
            val v = vp ?: return emptyList()
            val d = v.directionFrom(mid.x, mid.y) ?: return emptyList()
            val piece = Line.through(a.x, a.y, b.x, b.y) ?: return emptyList()
            if (piece.angleTo(Line(mid.x, mid.y, d.x, d.y)) > params.maxAngleDeg * PI / 180) return emptyList()
            val scored = ArrayList<PieceCandidate>()
            var off = -radius
            while (off <= radius) {
                val px = mid.x - d.y * off
                val py = mid.y + d.x * off
                v.directionFrom(px, py)?.let { dir ->
                    val line = Line(px, py, dir.x, dir.y)
                    scored += PieceCandidate(line, score(line, a, b, 1.0) * params.plumbBonus, plumb = true)
                }
                off += 0.5
            }
            return scored.indices.filter { i ->
                (max(0, i - 6)..min(scored.size - 1, i + 6)).all { scored[it].score <= scored[i].score }
            }.map { scored[it] }.sortedByDescending { it.score }.take(params.candidatesPerPiece)
        }

        fun chain(corners: List<Vec2>, perPiece: List<List<PieceCandidate>>): List<Chain> {
            if (perPiece.any { it.isEmpty() }) return emptyList()
            val bests = perPiece.map { c -> c.maxOf { it.score } }.sorted()
            val cornerCost = params.cornerWeight * bests[bests.size / 2]
            val minCorner = params.minCornerAngleDeg * PI / 180

            class Partial(val picks: List<PieceCandidate>, val joints: List<Vec2>, val score: Double)
            var beam = perPiece[0].map { Partial(listOf(it), emptyList(), it.score) }
            for (k in 1 until perPiece.size) {
                val next = ArrayList<Partial>()
                for (p in beam) for (c in perPiece[k]) {
                    val prev = p.picks.last().line
                    if (prev.angleTo(c.line) < minCorner) continue
                    val x = prev.intersect(c.line) ?: continue
                    val off = hypot(x.x - corners[k].x, x.y - corners[k].y) / radius
                    next += Partial(p.picks + c, p.joints + x, p.score + c.score - cornerCost * off * off)
                }
                beam = next.sortedByDescending { it.score }.take(params.beamWidth)
            }
            return beam.map { p ->
                val first = p.picks.first().line
                val last = p.picks.last().line
                val s = first.at(first.paramOf(corners.first().x, corners.first().y))
                val e = last.at(last.paramOf(corners.last().x, corners.last().y))
                Chain(listOf(s) + p.joints + e, p.score)
            }
        }
    }

    private const val TIE_BREAK = 0.05

    /** Fraction of [a]'s length (unit-step samples) farther than [px] from polyline [b]. */
    internal fun farFraction(a: List<Vec2>, b: List<Vec2>, px: Double): Double {
        var total = 0
        var far = 0
        for (k in 0 until a.size - 1) {
            val len = hypot(a[k + 1].x - a[k].x, a[k + 1].y - a[k].y)
            val steps = max(1, len.toInt())
            for (i in 0 until steps) {
                val f = i.toDouble() / steps
                val x = a[k].x + f * (a[k + 1].x - a[k].x)
                val y = a[k].y + f * (a[k + 1].y - a[k].y)
                total++
                if (polylineDistance(x, y, b) > px) far++
            }
        }
        return if (total == 0) 0.0 else far.toDouble() / total
    }

    private fun polylineDistance(x: Double, y: Double, p: List<Vec2>): Double {
        var best = Double.MAX_VALUE
        for (k in 0 until p.size - 1) {
            val dx = p[k + 1].x - p[k].x
            val dy = p[k + 1].y - p[k].y
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (((x - p[k].x) * dx + (y - p[k].y) * dy) / len2).coerceIn(0.0, 1.0)
            best = min(best, hypot(p[k].x + t * dx - x, p[k].y + t * dy - y))
        }
        return best
    }

    /** Parameter range of [line] inside [0, w-1] x [0, h-1]; empty when lo > hi. */
    internal fun clip(line: Line, w: Int, h: Int): Pair<Double, Double> {
        var lo = Double.NEGATIVE_INFINITY
        var hi = Double.POSITIVE_INFINITY
        fun slab(p: Double, d: Double, max: Double) {
            if (abs(d) < 1e-12) {
                if (p < 0 || p > max) { lo = 1.0; hi = 0.0 }
                return
            }
            val a = (0 - p) / d
            val b = (max - p) / d
            lo = max(lo, min(a, b))
            hi = min(hi, max(a, b))
        }
        slab(line.px, line.dx, w - 1.0)
        slab(line.py, line.dy, h - 1.0)
        return lo to hi
    }
}
