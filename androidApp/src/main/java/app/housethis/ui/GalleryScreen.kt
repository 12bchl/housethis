package app.housethis.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.housethis.capture.Bitmaps
import app.housethis.capture.CaptureRepository
import app.housethis.core.capture.CaptureRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Long-press a thumbnail to start multi-select; tap then toggles. */
@Composable
fun GalleryScreen(
    repository: CaptureRepository,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val records by repository.records.collectAsStateWithLifecycle()
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val selected = selection

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected == null) {
                TextButton(onClick = onBack) { Text("Camera") }
                Text("${records.size} captures", style = MaterialTheme.typography.titleMedium)
            } else {
                TextButton(onClick = { selection = null }) { Text("Cancel") }
                Text("${selected.size} selected", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { selection = records.map { it.id }.toSet() }) { Text("Select All") }
                TextButton(onClick = { confirmDelete = true }, enabled = selected.isNotEmpty()) { Text("Delete") }
            }
        }
        Text(
            repository.directory.absolutePath,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(120.dp),
            modifier = Modifier.fillMaxSize().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(records, key = { it.id }) { record ->
                Thumbnail(
                    file = repository.imageFile(record),
                    record = record,
                    selected = selected?.contains(record.id),
                    onClick = {
                        val current = selection
                        if (current == null) onOpen(record.id) else selection = current.toggle(record.id)
                    },
                    onLongClick = { selection = (selection ?: emptySet()).toggle(record.id) },
                )
            }
        }
    }

    if (confirmDelete && selected != null) {
        val doomed = records.filter { it.id in selected }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${doomed.size} capture${if (doomed.size == 1) "" else "s"}?") },
            text = { Text("The photos and their data are removed from the phone. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    selection = null
                    scope.launch { repository.delete(doomed) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumbnail(file: File, record: CaptureRecord, selected: Boolean?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { Bitmaps.decodeUpright(file, 320)?.asImageBitmap() }
    }
    val border = if (selected == true) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier
    Box(
        Modifier.aspectRatio(1f).background(Color.DarkGray).then(border)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        bitmap?.let { Image(it, contentDescription = record.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (selected != null) {
            Text(
                if (selected) "[x]" else "[ ]",
                color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).background(Color(0x99000000)).padding(4.dp),
            )
        }
        Text(
            record.displayName + "\n" + status(record),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(4.dp),
        )
    }
}

private fun status(record: CaptureRecord): String {
    val outline = record.outline
    return when {
        record.features == null -> "analyzing"
        outline == null -> "no outline"
        outline.committed != null -> "${outline.committed!!.vertices.count { it.tagId != null }} tagged"
        outline.candidates == null -> "finding edges"
        else -> "${outline.candidates!!.size} paths"
    }
}
