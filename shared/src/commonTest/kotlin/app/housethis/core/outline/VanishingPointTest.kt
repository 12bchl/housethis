package app.housethis.core.outline

import app.housethis.core.capture.Attitude
import app.housethis.core.capture.Vec3
import app.housethis.core.vision.LineSegment
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class VanishingPointTest {
    @Test
    fun levelCameraHasVerticalVpAtInfinity() {
        val vp = VerticalVanishingPoint.fromGravity(Attitude(Vec3(0.0, -1.0, 0.0), 0), 1000.0, 600, 800)
        assertEquals(0.0, vp.w, 1e-12)
        val d = assertNotNull(vp.directionFrom(10.0, 10.0))
        assertEquals(0.0, d.x, 1e-12)
        assertEquals(1.0, d.y, 1e-12)
    }

    @Test
    fun cameraTiltedUpPutsVpBelowImage() {
        val a = 15 * PI / 180
        val vp = VerticalVanishingPoint.fromGravity(Attitude(Vec3(0.0, -cos(a), -sin(a)), 0), 1000.0, 600, 800)
        val p = assertNotNull(vp.finite())
        assertEquals(300.0, p.x, 1e-3)
        assertEquals(400 + 1000 / kotlin.math.tan(a), p.y, 1e-3)
    }

    @Test
    fun refineRemovesRollOffsetFromSegments() {
        val truth = Homogeneous(1200.0, 12000.0, 1.0)
        val segments = (0 until 8).map { k ->
            val x = 100.0 + k * 120
            val d = assertNotNull(truth.directionFrom(x, 100.0))
            LineSegment(x.toFloat(), 100f, (x + d.x * 600).toFloat(), (100 + d.y * 600).toFloat(), 1f, 10f)
        } + LineSegment(0f, 400f, 900f, 420f, 1f, 10f)
        val roll = 1.2 * PI / 180
        val prior = Homogeneous(1200.0 * cos(roll) - 12000.0 * sin(roll), 1200.0 * sin(roll) + 12000.0 * cos(roll), 1.0)
        val refined = VerticalVanishingPoint.refine(prior, segments, 1000, 1200)
        val want = assertNotNull(truth.directionFrom(500.0, 600.0))
        val got = assertNotNull(refined.directionFrom(500.0, 600.0))
        assertEquals(0.0, (atan2(got.x, got.y) - atan2(want.x, want.y)) * 180 / PI, 0.05)
    }

    @Test
    fun leaningOutlierAgreeingWithPriorDoesNotWin() {
        val truth = Homogeneous(800.0, 80000.0, 1.0)
        fun plumb(x: Double, len: Double): LineSegment {
            val d = assertNotNull(truth.directionFrom(x, 500.0))
            return LineSegment(x.toFloat(), 500f, (x + d.x * len).toFloat(), (500 + d.y * len).toFloat(), 1f, 10f)
        }
        val plumbs = listOf(plumb(100.0, 1500.0), plumb(130.0, 1400.0), plumb(800.0, 1300.0), plumb(950.0, 800.0))
        val roll = 1.5 * PI / 180
        val leaning = listOf(1400.0, 1430.0).map { x ->
            LineSegment(x.toFloat(), 500f, (x + 1400 * sin(3 * PI / 180)).toFloat(), (500 + 1400 * cos(3 * PI / 180)).toFloat(), 1f, 10f)
        }
        val prior = Homogeneous(800.0 * cos(roll) - 80000.0 * sin(roll), 800.0 * sin(roll) + 80000.0 * cos(roll), 1.0)
        val refined = VerticalVanishingPoint.refine(prior, plumbs + leaning, 1600, 2000)
        val got = assertNotNull(refined.directionFrom(800.0, 1000.0))
        val want = assertNotNull(truth.directionFrom(800.0, 1000.0))
        assertEquals(0.0, (atan2(got.x, got.y) - atan2(want.x, want.y)) * 180 / PI, 0.05)
    }

    @Test
    fun tooFewInliersKeepsPrior() {
        val prior = VerticalVanishingPoint.IMAGE_DOWN
        val refined = VerticalVanishingPoint.refine(prior, listOf(LineSegment(0f, 0f, 1f, 500f, 1f, 1f)), 600, 800)
        assertEquals(prior, refined)
    }
}
