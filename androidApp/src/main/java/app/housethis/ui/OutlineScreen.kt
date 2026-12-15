package app.housethis.ui

import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.housethis.capture.Bitmaps
import app.housethis.capture.CaptureProcessor
import app.housethis.capture.CaptureRepository
import app.housethis.core.outline.Outline
import app.housethis.core.outline.StrokeStraightener
import app.housethis.core.vision.Point2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Half-width of the swipe band: generous finger, so one quick swipe covers the edge without precision. */
private val BandRadius = 40.dp

/**
 * One unbroken swipe along the wireframe edge. Lifting the finger ends it and shows the straight pieces analysis will
 * follow; Redo clears it. The raw swipe is stored (full-res upright pixels); analysis straightens it the same way.
 * [onRetake] (null when not straight after the shutter) throws the photo away.
 */
@Composable
fun OutlineScreen(
    id: String,
    repository: CaptureRepository,
    processor: CaptureProcessor,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    onRetake: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val file = repository.imageFile(id)
    val image by produceState<Pair<ImageBitmap, Size>?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val size = Bitmaps.uprightSize(file) ?: return@withContext null
            val bitmap = Bitmaps.decodeUpright(file, 2048) ?: return@withContext null
            bitmap.asImageBitmap() to size
        }
    }
    val points = remember(id) { mutableStateListOf<Offset>() }
    var finished by remember(id) { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    val bandRadiusPx = with(LocalDensity.current) { BandRadius.toPx() }
    val pieces = remember(finished, points.size) {
        if (!finished) emptyList() else StrokeStraightener.straighten(points.map { Point2(it.x, it.y) }, bandRadiusPx)
    }

    Column(modifier.fillMaxSize()) {
        Text(
            if (pieces.size >= 2) {
                "${pieces.size - 1} straight piece${if (pieces.size == 2) "" else "s"} (yellow). Redo if the corners are wrong."
            } else {
                "Swipe once along the edge to outline, start to end."
            },
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(12.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            val loaded = image
            if (loaded == null) {
                CircularProgressIndicator()
            } else {
                val (bitmap, size) = loaded
                Canvas(
                    Modifier.fillMaxSize().onSizeChanged { viewSize = it }.pointerInput(id) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            if (finished || points.isNotEmpty()) return@awaitEachGesture
                            points += down.position
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                points += change.position
                                change.consume()
                                if (!change.pressed) break
                            }
                            finished = true
                        }
                    },
                ) {
                    val view = ImageViewport(this.size.width, this.size.height, size.width, size.height)
                    drawImage(
                        bitmap,
                        dstOffset = IntOffset(view.origin.x.roundToInt(), view.origin.y.roundToInt()),
                        dstSize = IntSize((size.width * view.fit).roundToInt(), (size.height * view.fit).roundToInt()),
                    )
                    if (points.isEmpty()) return@Canvas
                    val path = Path().apply {
                        moveTo(points[0].x, points[0].y)
                        for (p in points.drop(1)) lineTo(p.x, p.y)
                    }
                    drawPath(
                        path,
                        Color.White.copy(alpha = 0.3f),
                        style = Stroke(width = 2 * BandRadius.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path,
                        Color.Red.copy(alpha = if (pieces.isEmpty()) 1f else 0.5f),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    for (k in 0 until pieces.size - 1) {
                        drawLine(
                            Color.Yellow,
                            Offset(pieces[k].x, pieces[k].y),
                            Offset(pieces[k + 1].x, pieces[k + 1].y),
                            strokeWidth = 3.dp.toPx(),
                        )
                    }
                    for (p in pieces) drawCircle(Color.Yellow, radius = 5.dp.toPx(), center = Offset(p.x, p.y))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            onRetake?.let { TextButton(onClick = it) { Text("Retake") } }
            TextButton(onClick = onSkip) { Text("Skip") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { points.clear(); finished = false }, enabled = points.isNotEmpty()) { Text("Redo") }
            Button(
                enabled = finished && points.size >= 2,
                onClick = {
                    val size = image?.second ?: return@Button
                    val view = ImageViewport(viewSize.width.toFloat(), viewSize.height.toFloat(), size.width, size.height)
                    val stroke = points.map { view.toImage(it) }.map { Point2(it.x, it.y) }
                    val radius = bandRadiusPx / view.fit
                    scope.launch {
                        repository.setOutline(id, Outline(stroke = stroke, radiusPx = radius))
                        processor.outlineDrawn(id)
                        onDone()
                    }
                },
            ) { Text("OK") }
        }
    }
}
