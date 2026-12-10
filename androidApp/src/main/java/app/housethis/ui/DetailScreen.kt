package app.housethis.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.housethis.capture.Bitmaps
import app.housethis.capture.CaptureProcessor
import app.housethis.capture.CaptureRepository
import app.housethis.capture.TagRepository
import app.housethis.core.capture.CaptureRecord
import app.housethis.core.capture.LineOrientation
import app.housethis.core.tagging.GLOBAL_SCOPE
import app.housethis.core.tagging.Tag
import app.housethis.core.vision.JunctionKind
import app.housethis.core.vision.Point2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PlumbColor = Color(0xFF00E5FF)
private val LevelColor = Color(0xFFFFEB3B)
private val OtherLineColor = Color(0xFFFF4081)
private val CornerColor = Color(0xFF76FF03)
private val LJunctionColor = Color(0xFFFF1744)
private val TJunctionColor = Color(0xFFFF9100)
private val TagColor = Color(0xFFE040FB)
private val TapRadius = 24.dp

private data class OverlayToggles(val lines: Boolean = true, val corners: Boolean = false, val junctions: Boolean = true)

@Composable
fun DetailScreen(
    id: String,
    repository: CaptureRepository,
    tags: TagRepository,
    processor: CaptureProcessor,
    minLengthFraction: Float,
    onMinLengthFractionChange: (Float) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val records by repository.records.collectAsStateWithLifecycle()
    val library by tags.library.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == id }
    val scope = rememberCoroutineScope()
    var toggles by remember { mutableStateOf(OverlayToggles()) }
    var selected by remember(id) { mutableStateOf<Point2?>(null) }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(record?.displayName ?: id, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (record != null) {
                TextButton(onClick = { scope.launch { repository.delete(record); onBack() } }) { Text("Delete") }
            }
        }
        if (record == null) {
            Text("Capture not found.", Modifier.padding(16.dp))
            return@Column
        }

        val minLength = record.features?.let { minLengthFraction * it.maxDimension } ?: 0f
        val file = repository.imageFile(record)
        val bitmap by produceState<ImageBitmap?>(null, file) {
            value = withContext(Dispatchers.IO) { Bitmaps.decodeUpright(file, 2048)?.asImageBitmap() }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image == null) {
                CircularProgressIndicator()
            } else {
                FeatureOverlayImage(
                    bitmap = image,
                    record = record,
                    toggles = toggles,
                    minLength = minLength,
                    tagNames = library.tags.associate { it.id to it.name },
                    selected = selected,
                    onTargetTap = { selected = it },
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(toggles.lines, { toggles = toggles.copy(lines = !toggles.lines) }, { Text("Lines") })
            FilterChip(toggles.junctions, { toggles = toggles.copy(junctions = !toggles.junctions) }, { Text("Junctions") })
            FilterChip(toggles.corners, { toggles = toggles.copy(corners = !toggles.corners) }, { Text("Corners") })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { processor.reanalyze(record) }) { Text("Re-analyze") }
        }
        record.features?.let { f ->
            Text(
                "Min length %d%% (%d px): %d/%d lines, %d/%d junctions".format(
                    (minLengthFraction * 100).roundToInt(), minLength.roundToInt(),
                    f.linesAtLeast(minLength).size, f.lines.size, f.junctionsAtLeast(minLength).size, f.junctions.size,
                ),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Slider(
                value = minLengthFraction,
                onValueChange = onMinLengthFractionChange,
                valueRange = 0f..1f,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        Text(
            "lines: cyan plumb, yellow level, pink other | junctions: red L, orange T | corners: green | tags: purple. " +
                "Tap a junction to tag it.",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
            if (record.features == null) {
                Button(onClick = { processor.reanalyze(record) }) { Text("Analyze") }
            }
            Text(describe(record), style = MaterialTheme.typography.bodySmall)
        }
    }

    val target = selected
    if (target != null && record != null) {
        TagJunctionDialog(
            tags = library.inScope(GLOBAL_SCOPE),
            currentTagId = record.junctionTagAt(target.x, target.y)?.tagId,
            otherImageCount = { tagId -> records.count { r -> r.id != id && r.junctionTags.any { it.tagId == tagId } } },
            onPick = { tag ->
                selected = null
                scope.launch { repository.update(id) { it.withJunctionTag(tag.id, target.x, target.y) } }
            },
            onCreate = { name ->
                selected = null
                scope.launch {
                    val tag = tags.obtain(name, GLOBAL_SCOPE)
                    repository.update(id) { it.withJunctionTag(tag.id, target.x, target.y) }
                }
            },
            onRemove = {
                selected = null
                scope.launch { repository.update(id) { it.withoutJunctionTagAt(target.x, target.y) } }
            },
            onDismiss = { selected = null },
        )
    }
}

/** Maps between full-res image pixels and screen: image fitted into the view, then zoomed about (0, 0) and panned. */
private class ImageViewport(viewWidth: Float, viewHeight: Float, imageWidth: Int, imageHeight: Int, val zoom: Float, val pan: Offset) {
    val fit = min(viewWidth / imageWidth, viewHeight / imageHeight)
    val origin = Offset((viewWidth - imageWidth * fit) / 2, (viewHeight - imageHeight * fit) / 2)

    fun toLayout(x: Float, y: Float) = Offset(origin.x + x * fit, origin.y + y * fit)

    fun toScreen(x: Float, y: Float) = pan + toLayout(x, y) * zoom

    fun toImage(screen: Offset): Offset = ((screen - pan) / zoom - origin) / fit
}

@Composable
private fun FeatureOverlayImage(
    bitmap: ImageBitmap,
    record: CaptureRecord,
    toggles: OverlayToggles,
    minLength: Float,
    tagNames: Map<String, String>,
    selected: Point2?,
    onTargetTap: (Point2) -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val attitude = record.attitude
    val features = record.features
    val lines = remember(features, minLength) { features?.linesAtLeast(minLength).orEmpty() }
    val junctions = remember(features, minLength) { features?.junctionsAtLeast(minLength).orEmpty() }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = Color.White)

    val onTap by rememberUpdatedState { tap: Offset, view: ImageViewport, radiusPx: Float ->
        val p = view.toImage(tap)
        val maxDistance = radiusPx / (view.zoom * view.fit)
        val tagged = record.junctionTags.map { Point2(it.x, it.y) }
        val candidates = tagged + if (toggles.junctions) junctions.map { Point2(it.x, it.y) } else emptyList()
        candidates.filter { hypot(it.x - p.x, it.y - p.y) <= maxDistance }
            .minByOrNull { hypot(it.x - p.x, it.y - p.y) }
            ?.let(onTargetTap)
    }

    Box(
        Modifier.fillMaxSize()
            .pointerInput(record.imageWidth, record.imageHeight) {
                detectTransformGestures { centroid, panChange, zoomChange, _ ->
                    val newZoom = (zoom * zoomChange).coerceIn(1f, 10f)
                    val anchored = centroid - (centroid - pan) * (newZoom / zoom) + panChange
                    val fit = min(size.width.toFloat() / record.imageWidth, size.height.toFloat() / record.imageHeight)
                    pan = Offset(
                        clampPanAxis(anchored.x, newZoom, record.imageWidth * fit, size.width.toFloat()),
                        clampPanAxis(anchored.y, newZoom, record.imageHeight * fit, size.height.toFloat()),
                    )
                    zoom = newZoom
                }
            }
            .pointerInput(record.imageWidth, record.imageHeight) {
                detectTapGestures { tap ->
                    val view = ImageViewport(size.width.toFloat(), size.height.toFloat(), record.imageWidth, record.imageHeight, zoom, pan)
                    onTap(tap, view, TapRadius.toPx())
                }
            },
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
            },
        ) {
            val view = ImageViewport(size.width, size.height, record.imageWidth, record.imageHeight, 1f, Offset.Zero)
            drawImage(
                bitmap,
                dstOffset = IntOffset(view.origin.x.roundToInt(), view.origin.y.roundToInt()),
                dstSize = IntSize((record.imageWidth * view.fit).roundToInt(), (record.imageHeight * view.fit).roundToInt()),
            )
            if (features == null) return@Canvas
            val stroke = 2.dp.toPx() / zoom

            if (toggles.lines) {
                for (line in lines) {
                    val color = when (attitude?.classify(line)) {
                        LineOrientation.PLUMB -> PlumbColor
                        LineOrientation.LEVEL -> LevelColor
                        else -> OtherLineColor
                    }
                    drawLine(color, view.toLayout(line.x1, line.y1), view.toLayout(line.x2, line.y2), strokeWidth = stroke)
                }
            }
            if (toggles.corners) {
                for (c in features.corners) drawCircle(CornerColor, radius = 2.5f * stroke, center = view.toLayout(c.x, c.y))
            }
            if (toggles.junctions) {
                for (j in junctions) {
                    val color = if (j.kind == JunctionKind.L) LJunctionColor else TJunctionColor
                    drawCircle(color, radius = 5f * stroke, center = view.toLayout(j.x, j.y), style = Stroke(stroke))
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val view = ImageViewport(size.width, size.height, record.imageWidth, record.imageHeight, zoom, pan)
            val radius = 5.dp.toPx()
            for (tag in record.junctionTags) {
                val center = view.toScreen(tag.x, tag.y)
                drawCircle(TagColor, radius = radius, center = center)
                drawCircle(Color.White, radius = radius, center = center, style = Stroke(1.5.dp.toPx()))
                val label = textMeasurer.measure(tagNames[tag.tagId] ?: "?", labelStyle)
                val topLeft = center + Offset(radius + 2.dp.toPx(), -label.size.height / 2f)
                drawRect(Color(0x99000000), topLeft, Size(label.size.width.toFloat(), label.size.height.toFloat()))
                drawText(label, topLeft = topLeft)
            }
            selected?.let {
                drawCircle(Color.White, radius = 2.5f * radius, center = view.toScreen(it.x, it.y), style = Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun TagJunctionDialog(
    tags: List<Tag>,
    currentTagId: String?,
    otherImageCount: (String) -> Int,
    onPick: (Tag) -> Unit,
    onCreate: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tag junction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New tag") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onCreate(newName) }, enabled = newName.isNotBlank()) { Text("Add") }
                }
                if (tags.isEmpty()) Text("No tags yet.", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(tags, key = { it.id }) { tag ->
                        val count = otherImageCount(tag.id)
                        Text(
                            "${tag.name}  ($count other image${if (count == 1) "" else "s"})",
                            fontWeight = if (tag.id == currentTagId) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(tag) }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        dismissButton = { if (currentTagId != null) TextButton(onClick = onRemove) { Text("Remove tag") } },
    )
}

/** Pan for one axis: image centered when it fits the viewport, otherwise its edges never leave the viewport edges. */
private fun clampPanAxis(pan: Float, zoom: Float, imageExtent: Float, viewport: Float): Float {
    val imageStart = (viewport - imageExtent) / 2 * zoom
    val imageEnd = imageStart + imageExtent * zoom
    return if (imageEnd - imageStart <= viewport) {
        (viewport - imageStart - imageEnd) / 2
    } else {
        pan.coerceIn(viewport - imageEnd, -imageStart)
    }
}

private fun describe(r: CaptureRecord): String = buildString {
    appendLine("image ${r.imageWidth}x${r.imageHeight}, rotation ${r.rotationDegrees} deg")
    r.pitchDeg?.let { appendLine("pitch %+.2f deg, roll %+.2f deg".format(it, r.rollDeg ?: 0.0)) }
    r.motion?.let { m ->
        appendLine("down (device) %.3f, %.3f, %.3f".format(m.down.x, m.down.y, m.down.z))
        m.accelerometerWindow?.let {
            appendLine("accel mean %.2f, %.2f, %.2f m/s2 (n=%d)".format(it.mean.x, it.mean.y, it.mean.z, it.samples))
            appendLine("accel std %.3f, %.3f, %.3f".format(it.stdDev.x, it.stdDev.y, it.stdDev.z))
        }
        m.gyroscopeWindow?.let {
            appendLine("gyro std %.4f, %.4f, %.4f rad/s".format(it.stdDev.x, it.stdDev.y, it.stdDev.z))
        }
    } ?: appendLine("no motion stamp")
    r.focalLengthPx?.let { f ->
        appendLine("focal %.0f px, hfov %.1f deg".format(f, r.camera?.horizontalFovDeg(r.imageWidth, r.imageHeight) ?: 0.0))
    }
    r.features?.let { f ->
        appendLine("${f.lines.size} lines, ${f.junctions.size} junctions, ${f.corners.size} corners (${f.elapsedMs} ms)")
    }
    appendLine("id ${r.id}")
    append("${r.device.manufacturer} ${r.device.model}, ${r.device.os}")
}
