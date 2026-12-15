package app.housethis.core.vision

import kotlinx.serialization.Serializable
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

// Coordinates: pixel (i, j) covers [i, i+1) x [j, j+1); y grows downward.

@Serializable
data class Point2(val x: Float, val y: Float) {
    val length: Float get() = sqrt(x * x + y * y)
}

@Serializable
data class LineSegment(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val width: Float,
    val logNfa: Float,
) {
    val length: Float get() = sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1))
    val angleRad: Float get() = atan2(y2 - y1, x2 - x1)

    fun scaled(factor: Float) = copy(
        x1 = x1 * factor, y1 = y1 * factor, x2 = x2 * factor, y2 = y2 * factor, width = width * factor,
    )
}

@Serializable
data class ImageFeatures(
    val width: Int,
    val height: Int,
    val lines: List<LineSegment>,
    val elapsedMs: Long = 0,
) {
    val maxDimension: Int get() = max(width, height)

    fun linesAtLeast(minLength: Float): List<LineSegment> = lines.filter { it.length >= minLength }

    fun scaledTo(targetWidth: Int, targetHeight: Int): ImageFeatures {
        val factor = targetWidth.toFloat() / width
        return copy(
            width = targetWidth,
            height = targetHeight,
            lines = lines.map { it.scaled(factor) },
        )
    }

    companion object {
        const val DEFAULT_MIN_LENGTH_FRACTION = 0.2f
    }
}
