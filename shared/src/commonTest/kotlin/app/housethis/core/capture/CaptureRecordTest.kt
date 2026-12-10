package app.housethis.core.capture

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
            name = "Kitchen",
            junctionTags = listOf(JunctionTag("t1", 12.5f, 30f)),
        )
        val decoded = HouseThisJson.decodeFromString<CaptureRecord>(HouseThisJson.encodeToString(record))
        assertEquals(record, decoded)
        assertEquals(2500.0, assertNotNull(decoded.focalLengthPx), 1e-9)
    }

    @Test
    fun schemaV1JsonDecodesWithoutNameOrTags() {
        val v1 = """{"schemaVersion":1,"id":"IMG_1","imageFile":"IMG_1.jpg","capturedAtEpochMs":1,
            "device":{"manufacturer":"acme","model":"phone","os":"android 15"},
            "imageWidth":4000,"imageHeight":3000,"rotationDegrees":0}"""
        val decoded = HouseThisJson.decodeFromString<CaptureRecord>(v1)
        assertNull(decoded.name)
        assertEquals("IMG_1", decoded.displayName)
        assertEquals(emptyList(), decoded.junctionTags)
    }

    @Test
    fun blankOrDefaultNameMeansUnnamed() {
        val record = minimalRecord()
        assertNull(record.withName("  ").name)
        assertNull(record.withName("IMG_1").name)
        assertEquals("Kitchen", record.withName(" Kitchen ").displayName)
    }

    @Test
    fun tagMovesToNewJunctionAndJunctionHoldsOneTag() {
        val record = minimalRecord()
            .withJunctionTag("a", 10f, 20f)
            .withJunctionTag("b", 30f, 40f)
            .withJunctionTag("a", 50f, 60f)
            .withJunctionTag("c", 30f, 40f)
        assertEquals(listOf(JunctionTag("a", 50f, 60f), JunctionTag("c", 30f, 40f)), record.junctionTags)
        assertEquals("c", record.junctionTagAt(30.2f, 40f)?.tagId)
        assertEquals(listOf(JunctionTag("a", 50f, 60f)), record.withoutJunctionTagAt(30f, 40f).junctionTags)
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
