package app.housethis.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.min

/** Maps between full-res image pixels and screen: image fitted into the view, then zoomed about (0, 0) and panned. */
class ImageViewport(viewWidth: Float, viewHeight: Float, imageWidth: Int, imageHeight: Int, val zoom: Float = 1f, val pan: Offset = Offset.Zero) {
    val fit = min(viewWidth / imageWidth, viewHeight / imageHeight)
    val origin = Offset((viewWidth - imageWidth * fit) / 2, (viewHeight - imageHeight * fit) / 2)

    /** Screen pixels per image pixel. */
    val pixelScale: Float get() = fit * zoom

    fun toLayout(x: Float, y: Float) = Offset(origin.x + x * fit, origin.y + y * fit)

    fun toScreen(x: Float, y: Float) = pan + toLayout(x, y) * zoom

    fun toImage(screen: Offset): Offset = ((screen - pan) / zoom - origin) / fit
}

/** Pan for one axis: image centered when it fits the viewport, otherwise its edges never leave the viewport edges. */
fun clampPanAxis(pan: Float, zoom: Float, imageExtent: Float, viewport: Float): Float {
    val imageStart = (viewport - imageExtent) / 2 * zoom
    val imageEnd = imageStart + imageExtent * zoom
    return if (imageEnd - imageStart <= viewport) {
        (viewport - imageStart - imageEnd) / 2
    } else {
        pan.coerceIn(viewport - imageEnd, -imageStart)
    }
}
