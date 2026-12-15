package app.housethis.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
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
import app.housethis.core.outline.CandidateLine
import app.housethis.core.outline.OutlinePath
import app.housethis.core.outline.StrokeStraightener
import app.housethis.core.tagging.GLOBAL_SCOPE
import app.housethis.core.tagging.Tag
import app.housethis.core.vision.ImageFeatures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private val PlumbColor = Color(0xFF00E5FF)
private val LevelColor = Color(0xFFFFEB3B)
private val OtherLineColor = Color(0xFFFF4081)
private val PathColors = listOf(Color(0xFF00E676), Color(0xFFFF5252), Color(0xFF448AFF), Color(0xFFFFD740))
private val EditColor = Color(0xFF00E676)
private val SelectedPieceColor = Color(0xFFFFD740)
private val TagColor = Color(0xFFE040FB)
private val TouchRadius = 28.dp

/** Path review for one capture: pick a candidate path, edit it, commit, tag its corners. */
@Composable
fun DetailScreen(
    id: String,
    repository: CaptureRepository,
    tags: TagRepository,
    processor: CaptureProcessor,
    onBack: () -> Unit,
    onOutline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val records by repository.records.collectAsStateWithLifecycle()
    val library by tags.library.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id == id }
    val scope = rememberCoroutineScope()
    var draft by remember(id) { mutableStateOf<OutlinePath?>(null) }
    var selection by remember(id) { mutableStateOf<EditSelection?>(null) }
    var selectedCandidate by remember(id) { mutableIntStateOf(0) }
    var tagVertex by remember(id) { mutableStateOf<Int?>(null) }
    var showLines by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text(record?.displayName ?: id, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (record != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
        if (record == null) {
            Text("Capture not found.", Modifier.padding(16.dp))
            return@Column
        }
        val outline = record.outline
        val candidates = outline?.candidates.orEmpty()
        val committed = outline?.committed
        val shown = when {
            draft != null -> Overlay.Editing(draft!!, selection)
            committed != null -> Overlay.Committed(committed)
            candidates.isNotEmpty() -> Overlay.Candidates(candidates, selectedCandidate.coerceIn(candidates.indices))
            else -> Overlay.None
        }

        val file = repository.imageFile(record)
        val bitmap by produceState<ImageBitmap?>(null, file) {
            value = withContext(Dispatchers.IO) { Bitmaps.decodeUpright(file, 2048)?.asImageBitmap() }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image == null) {
                CircularProgressIndicator()
            } else {
                OutlineOverlayImage(
                    bitmap = image,
                    record = record,
                    overlay = shown,
                    showLines = showLines,
                    tagNames = library.tags.associate { it.id to it.name },
                    onTap = { p, tolerance ->
                        when (shown) {
                            is Overlay.Candidates -> candidates.indices
                                .filter { candidates[it].nearestPiece(p.x, p.y, tolerance) != null }
                                .firstOrNull()?.let { selectedCandidate = it }
                            is Overlay.Committed -> committed?.nearestVertex(p.x, p.y, tolerance)?.let { tagVertex = it }
                            is Overlay.Editing -> selection = null
                            Overlay.None -> Unit
                        }
                    },
                    onEdit = { draft = it },
                    onSelect = { selection = it },
                )
            }
        }

        draft?.let { path ->
            EditTools(
                path = path,
                selection = selection,
                lines = outline?.lines.orEmpty(),
                onChange = { edited, newSelection -> draft = edited; selection = newSelection },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                draft != null -> {
                    TextButton(onClick = { draft = null; selection = null }) { Text("Cancel") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        val path = draft ?: return@Button
                        draft = null
                        selection = null
                        scope.launch { repository.update(id) { r -> r.copy(outline = r.outline?.copy(committed = path)) } }
                    }) { Text("Commit") }
                }
                outline == null -> {
                    Text("No outline yet.", Modifier.weight(1f))
                    Button(onClick = onOutline) { Text("Draw outline") }
                }
                outline.candidates == null -> {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Text("Finding edges...", Modifier.weight(1f))
                    TextButton(onClick = onOutline) { Text("Redraw") }
                }
                committed != null -> {
                    TextButton(onClick = { draft = committed }) { Text("Edit path") }
                    TextButton(onClick = onOutline) { Text("Redraw") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        scope.launch {
                            var path: OutlinePath = committed
                            for (i in path.vertices.indices) {
                                if (path.vertices[i].tagId == null) path = path.withTag(i, tags.createAuto(GLOBAL_SCOPE).id)
                            }
                            repository.update(id) { r -> r.copy(outline = r.outline?.copy(committed = path)) }
                            onBack()
                        }
                    }) { Text("Done") }
                }
                candidates.isEmpty() -> {
                    Text("No edge path found.", Modifier.weight(1f))
                    Button(onClick = onOutline) { Text("Redraw") }
                }
                else -> {
                    val sel = selectedCandidate.coerceIn(candidates.indices)
                    TextButton(onClick = { selectedCandidate = (sel + 1) % candidates.size }) {
                        Text("Path ${sel + 1}/${candidates.size}", color = PathColors[sel % PathColors.size])
                    }
                    TextButton(onClick = onOutline) { Text("Redraw") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { draft = candidates[sel] }) { Text("Use") }
                }
            }
        }
        Text(
            hint(shown),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(showLines, { showLines = !showLines }, { Text("Lines") })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { processor.reanalyze(record) }) { Text("Re-analyze") }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Text(describe(record), style = MaterialTheme.typography.bodySmall)
        }
    }

    val vertex = tagVertex
    val committed = record?.outline?.committed
    if (vertex != null && committed != null && vertex in committed.vertices.indices) {
        val previousTagIds = records.firstOrNull { it.capturedAtEpochMs < record.capturedAtEpochMs }
            ?.outline?.committed?.vertices?.mapNotNull { it.tagId }.orEmpty().toSet()
        val scoped = library.inScope(GLOBAL_SCOPE)
        TagVertexDialog(
            tags = scoped.filter { it.id in previousTagIds } + scoped.filterNot { it.id in previousTagIds }.reversed(),
            previousTagIds = previousTagIds,
            currentTagId = committed.vertices[vertex].tagId,
            onPick = { tag -> tagVertex = null; scope.launch { setVertexTag(repository, id, vertex, tag.id) } },
            onCreate = { name ->
                tagVertex = null
                scope.launch {
                    val tag = if (name.isBlank()) tags.createAuto(GLOBAL_SCOPE) else tags.obtain(name, GLOBAL_SCOPE)
                    setVertexTag(repository, id, vertex, tag.id)
                }
            },
            onRemove = { tagVertex = null; scope.launch { setVertexTag(repository, id, vertex, null) } },
            onDismiss = { tagVertex = null },
        )
    }

    if (confirmDelete && record != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${record.displayName}?") },
            text = { Text("The photo and its data are removed from the phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { repository.delete(listOf(record)); onBack() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private suspend fun setVertexTag(repository: CaptureRepository, id: String, vertex: Int, tagId: String?) {
    repository.update(id) { r ->
        val outline = r.outline ?: return@update r
        val path = outline.committed ?: return@update r
        r.copy(outline = outline.copy(committed = path.withTag(vertex, tagId)))
    }
}

private sealed interface EditSelection {
    /** (x, y) = where the piece was touched; "+ Point" inserts there. */
    data class Piece(val index: Int, val x: Float, val y: Float) : EditSelection
    data class Vertex(val index: Int) : EditSelection
}

@Composable
private fun EditTools(
    path: OutlinePath,
    selection: EditSelection?,
    lines: List<CandidateLine>,
    onChange: (OutlinePath, EditSelection?) -> Unit,
) {
    val piece = selection as? EditSelection.Piece
    val vertex = selection as? EditSelection.Vertex
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = piece != null, onClick = {
            path.withPieceOnNextParallel(piece!!.index, lines, positive = false)?.let { onChange(it, piece) }
        }) { Text("<") }
        TextButton(enabled = piece != null, onClick = {
            path.withPieceOnNextParallel(piece!!.index, lines, positive = true)?.let { onChange(it, piece) }
        }) { Text(">") }
        Spacer(Modifier.weight(1f))
        TextButton(enabled = piece != null, onClick = {
            onChange(path.withVertexInserted(piece!!.index, piece.x, piece.y), EditSelection.Vertex(piece.index + 1))
        }) { Text("+ Point") }
        TextButton(enabled = vertex != null && path.vertices.size > 2, onClick = {
            path.withVertexRemoved(vertex!!.index)?.let { onChange(it, null) }
        }) { Text("- Point") }
    }
}

private sealed interface Overlay {
    data object None : Overlay
    data class Candidates(val paths: List<OutlinePath>, val selected: Int) : Overlay
    data class Editing(val path: OutlinePath, val selection: EditSelection?) : Overlay
    data class Committed(val path: OutlinePath) : Overlay
}

private fun hint(overlay: Overlay) = when (overlay) {
    Overlay.None -> "Draw an outline: one swipe along the wireframe edge."
    is Overlay.Candidates -> "Tap a path (or the Path button) to pick it, then Use to edit."
    is Overlay.Editing -> "Drag a point or a line. Tap a line: < > jumps to the next parallel edge, + Point splits it there. " +
        "Tap a point: - Point removes it."
    is Overlay.Committed -> "Tap a corner to link it to an existing tag. Done gives the rest new tags."
}

@Composable
private fun OutlineOverlayImage(
    bitmap: ImageBitmap,
    record: CaptureRecord,
    overlay: Overlay,
    showLines: Boolean,
    tagNames: Map<String, String>,
    onTap: (Offset, Float) -> Unit,
    onEdit: (OutlinePath) -> Unit,
    onSelect: (EditSelection) -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val attitude = record.attitude
    val features = record.features
    val lines = remember(features) {
        features?.linesAtLeast(ImageFeatures.DEFAULT_MIN_LENGTH_FRACTION * features.maxDimension).orEmpty()
    }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = Color.White)
    val currentOverlay by rememberUpdatedState(overlay)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnEdit by rememberUpdatedState(onEdit)
    val currentOnSelect by rememberUpdatedState(onSelect)

    fun viewport(width: Int, height: Int) = ImageViewport(width.toFloat(), height.toFloat(), record.imageWidth, record.imageHeight, zoom, pan)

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
                    val view = viewport(size.width, size.height)
                    currentOnTap(view.toImage(tap), TouchRadius.toPx() / view.pixelScale)
                }
            }
            .pointerInput(record.imageWidth, record.imageHeight) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val editing = currentOverlay as? Overlay.Editing ?: return@awaitEachGesture
                    val view = viewport(size.width, size.height)
                    val start = view.toImage(down.position)
                    val tolerance = TouchRadius.toPx() / view.pixelScale
                    var path = editing.path
                    val vertex = path.nearestVertex(start.x, start.y, tolerance)
                    val piece = if (vertex == null) path.nearestPiece(start.x, start.y, tolerance) else null
                    if (vertex == null && piece == null) return@awaitEachGesture
                    down.consume()
                    currentOnSelect(
                        if (vertex != null) EditSelection.Vertex(vertex) else EditSelection.Piece(piece!!, start.x, start.y),
                    )
                    var total = Offset.Zero
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.positionChange() / view.pixelScale
                        change.consume()
                        if (delta == Offset.Zero) continue
                        total += delta
                        path = if (vertex != null) {
                            path.withVertexMoved(vertex, start.x + total.x, start.y + total.y)
                        } else {
                            path.withPieceShifted(piece!!, delta.x, delta.y)
                        }
                        currentOnEdit(path)
                    }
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
            val view = ImageViewport(size.width, size.height, record.imageWidth, record.imageHeight)
            drawImage(
                bitmap,
                dstOffset = IntOffset(view.origin.x.roundToInt(), view.origin.y.roundToInt()),
                dstSize = IntSize((record.imageWidth * view.fit).roundToInt(), (record.imageHeight * view.fit).roundToInt()),
            )
            if (!showLines) return@Canvas
            val stroke = 1.5.dp.toPx() / zoom
            for (line in lines) {
                val color = when (attitude?.classify(line)) {
                    LineOrientation.PLUMB -> PlumbColor
                    LineOrientation.LEVEL -> LevelColor
                    else -> OtherLineColor
                }
                drawLine(color, view.toLayout(line.x1, line.y1), view.toLayout(line.x2, line.y2), strokeWidth = stroke)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val view = ImageViewport(size.width, size.height, record.imageWidth, record.imageHeight, zoom, pan)
            when (overlay) {
                Overlay.None -> Unit
                is Overlay.Candidates -> {
                    record.outline?.let { StrokeStraightener.straighten(it.stroke, it.radiusPx) }?.let { s ->
                        for (k in 0 until s.size - 1) {
                            drawLine(Color.White.copy(alpha = 0.4f), view.toScreen(s[k].x, s[k].y), view.toScreen(s[k + 1].x, s[k + 1].y), 1.dp.toPx())
                        }
                    }
                    overlay.paths.forEachIndexed { i, p ->
                        if (i != overlay.selected) drawPath(p, view, PathColors[i % PathColors.size].copy(alpha = 0.6f), 1.5.dp.toPx())
                    }
                    drawPath(overlay.paths[overlay.selected], view, PathColors[overlay.selected % PathColors.size], 3.dp.toPx())
                }
                is Overlay.Editing -> {
                    val sel = overlay.selection
                    drawPath(overlay.path, view, EditColor, 2.dp.toPx(), highlight = (sel as? EditSelection.Piece)?.index)
                    overlay.path.vertices.forEachIndexed { i, v ->
                        val center = view.toScreen(v.x, v.y)
                        if (sel is EditSelection.Vertex && sel.index == i) drawCircle(SelectedPieceColor, radius = 7.dp.toPx(), center = center)
                        drawCircle(Color.White, radius = 7.dp.toPx(), center = center, style = Stroke(2.dp.toPx()))
                    }
                    if (sel is EditSelection.Piece) {
                        drawCircle(SelectedPieceColor, radius = 4.dp.toPx(), center = view.toScreen(sel.x, sel.y))
                    }
                }
                is Overlay.Committed -> {
                    drawPath(overlay.path, view, EditColor, 2.dp.toPx())
                    for (v in overlay.path.vertices) {
                        drawTagMarker(textMeasurer, labelStyle, view.toScreen(v.x, v.y), v.tagId?.let { tagNames[it] ?: "?" } ?: "+")
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawPath(path: OutlinePath, view: ImageViewport, color: Color, width: Float, highlight: Int? = null) {
    for (k in 0 until path.vertices.size - 1) {
        val a = path.vertices[k]
        val b = path.vertices[k + 1]
        val c = if (k == highlight) SelectedPieceColor else color
        drawLine(c, view.toScreen(a.x, a.y), view.toScreen(b.x, b.y), if (k == highlight) width * 1.8f else width)
    }
}

private fun DrawScope.drawTagMarker(textMeasurer: TextMeasurer, style: TextStyle, center: Offset, label: String) {
    val radius = 6.dp.toPx()
    drawCircle(TagColor, radius = radius, center = center)
    drawCircle(Color.White, radius = radius, center = center, style = Stroke(1.5.dp.toPx()))
    val text = textMeasurer.measure(label, style)
    val topLeft = center + Offset(radius + 2.dp.toPx(), -text.size.height / 2f)
    drawRect(Color(0x99000000), topLeft, Size(text.size.width.toFloat(), text.size.height.toFloat()))
    drawText(text, topLeft = topLeft)
}

@Composable
private fun TagVertexDialog(
    tags: List<Tag>,
    previousTagIds: Set<String>,
    currentTagId: String?,
    onPick: (Tag) -> Unit,
    onCreate: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tag corner") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New tag (blank = auto)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onCreate(newName) }) { Text("New") }
                }
                if (tags.isEmpty()) Text("No tags yet.", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(tags, key = { it.id }) { tag ->
                        Text(
                            tag.name + if (tag.id in previousTagIds) "  (previous image)" else "",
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

private fun describe(r: CaptureRecord): String = buildString {
    appendLine("image ${r.imageWidth}x${r.imageHeight}, rotation ${r.rotationDegrees} deg")
    r.pitchDeg?.let { appendLine("pitch %+.2f deg, roll %+.2f deg".format(it, r.rollDeg ?: 0.0)) }
    r.motion?.let { m ->
        appendLine("down (device) %.3f, %.3f, %.3f".format(m.down.x, m.down.y, m.down.z))
        m.accelerometerWindow?.let {
            appendLine("accel std %.3f, %.3f, %.3f (n=%d)".format(it.stdDev.x, it.stdDev.y, it.stdDev.z, it.samples))
        }
    } ?: appendLine("no motion stamp")
    r.focalLengthPx?.let { f ->
        appendLine("focal %.0f px, hfov %.1f deg".format(f, r.camera?.horizontalFovDeg(r.imageWidth, r.imageHeight) ?: 0.0))
    }
    r.features?.let { appendLine("${it.lines.size} lines (${it.elapsedMs} ms)") }
    r.outline?.let { o ->
        appendLine("outline: ${o.candidates?.size ?: "?"} paths, ${o.lines.size} candidate lines (${o.analysisMs} ms)")
    }
    appendLine("id ${r.id}")
    append("${r.device.manufacturer} ${r.device.model}, ${r.device.os}")
}
