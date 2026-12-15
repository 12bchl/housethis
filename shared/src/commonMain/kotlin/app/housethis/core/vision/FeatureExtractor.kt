package app.housethis.core.vision

import kotlin.time.TimeSource

object FeatureExtractor {
    fun extract(image: GrayImage, params: LineParams = LineParams()): ImageFeatures {
        val start = TimeSource.Monotonic.markNow()
        val lines = LineSegmentDetector.detect(image, params).sortedByDescending { it.length }
        return ImageFeatures(
            width = image.width,
            height = image.height,
            lines = lines,
            elapsedMs = start.elapsedNow().inWholeMilliseconds,
        )
    }
}
