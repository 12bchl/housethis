package app.housethis.core.capture

import app.housethis.core.outline.Outline
import app.housethis.core.outline.OutlinePath
import app.housethis.core.outline.PathVertex
import app.housethis.core.vision.Point2
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class CaptureRecordTest {
    @Test
    fun roundTripsThroughJson() {
        val record = CaptureRecord(
            id = "IMG_1",
            imageFile = "IMG_1.jpg",
            capturedAtEpochMs = 1,
            device = DeviceInfo("acme", "phone", "android 15"),
            imageWidth = 4000,
            imageHeight = 3000,
            rotationDegrees = 90,
            motion = MotionStamp(
                shutterTimestampNanos = 10, windowStartNanos = 0, windowEndNanos = 20,
                accelerometer = Vec3(9.8, 0.0, 0.0), accelerometerWindow = null, gravity = null,
                gyroscopeWindow = null, rotation = null, down = Vec3(-1.0, 0.0, 0.0),
            ),
            camera = CameraIntrinsics(focalLengthMm = 4.0, sensorWidthMm = 6.4, sensorHeightMm = 4.8),
            name = "global_1",
            outline = Outline(
                stroke = listOf(Point2(1f, 2f), Point2(3f, 4f)),
                radiusPx = 50f,
                committed = OutlinePath(listOf(PathVertex(1f, 2f, "t1"), PathVertex(3f, 4f))),
            ),
        )
        val decoded = HouseThisJson.decodeFromString<CaptureRecord>(HouseThisJson.encodeToString(record))
        assertEquals(record, decoded)
        assertEquals(2500.0, assertNotNull(decoded.focalLengthPx), 1e-9)
    }

    @Test
    fun unnamedShowsId() {
        assertEquals("IMG_1", minimalRecord().displayName)
        assertEquals("global_2", minimalRecord().copy(name = "global_2").displayName)
    }

    private fun minimalRecord() = CaptureRecord(
        id = "IMG_1", imageFile = "IMG_1.jpg", capturedAtEpochMs = 1, device = DeviceInfo("acme", "phone", "android 15"),
        imageWidth = 4000, imageHeight = 3000, rotationDegrees = 0, motion = null, camera = null,
    )

    @Test
    fun calibrationTakesPrecedenceOverPhysicalFocalLength() {
        val cam = CameraIntrinsics(
            focalLengthMm = 4.0, sensorWidthMm = 6.4, sensorHeightMm = 4.8,
            activeArrayWidthPx = 4000, activeArrayHeightPx = 3000,
            calibration = listOf(3000.0, 3000.0, 2000.0, 1500.0, 0.0),
        )
        assertEquals(1500.0, assertNotNull(cam.focalLengthPx(2000, 1500)), 1e-9)
    }

    @Test
    fun windowStatsComputeMeanAndStdDev() {
        val stats = assertNotNull(Vec3Stats.of(listOf(Vec3(1.0, 0.0, 0.0), Vec3(3.0, 0.0, 0.0))))
        assertEquals(Vec3(2.0, 0.0, 0.0), stats.mean)
        assertEquals(1.0, stats.stdDev.x, 1e-12)
    }
}
