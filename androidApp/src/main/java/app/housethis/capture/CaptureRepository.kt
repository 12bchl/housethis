package app.housethis.capture

import android.content.Context
import app.housethis.core.capture.CaptureRecord
import app.housethis.core.capture.HouseThisJson
import app.housethis.core.capture.ImageNaming
import app.housethis.core.outline.Outline
import app.housethis.core.tagging.GLOBAL_SCOPE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Captures live as `<id>.jpg` + `<id>.json` sidecar in app-specific external storage (pull with adb). */
class CaptureRepository(context: Context) {
    val directory: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "captures").apply { mkdirs() }

    private val _records = MutableStateFlow<List<CaptureRecord>>(emptyList())
    val records: StateFlow<List<CaptureRecord>> = _records.asStateFlow()

    private val writeLock = Mutex()
    private val pendingOutlines = mutableMapOf<String, Outline>()

    fun newCaptureId(): String = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    fun imageFile(id: String) = File(directory, "$id.jpg")

    fun imageFile(record: CaptureRecord) = File(directory, record.imageFile)

    private fun sidecarFile(id: String) = File(directory, "$id.json")

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val loaded = directory.listFiles { f -> f.extension == "json" && f.name != TagRepository.FILE_NAME }.orEmpty().mapNotNull { file ->
            runCatching { HouseThisJson.decodeFromString<CaptureRecord>(file.readText()) }.getOrNull()
        }
        _records.value = loaded.sortedByDescending { it.capturedAtEpochMs }
    }

    fun record(id: String): CaptureRecord? = _records.value.firstOrNull { it.id == id }

    /** First write of a capture: assigns the next `<scope>_<order>` name and picks up an outline drawn before the record existed. */
    suspend fun create(record: CaptureRecord) = writeLock.withLock {
        val name = ImageNaming.next(_records.value.map { it.name }, GLOBAL_SCOPE)
        write(record.copy(name = name, outline = pendingOutlines.remove(record.id) ?: record.outline))
    }

    /** Read-modify-write against the latest stored record, so concurrent edits (name, tags, features) don't clobber each other. */
    suspend fun update(id: String, transform: (CaptureRecord) -> CaptureRecord): CaptureRecord? = writeLock.withLock {
        val current = _records.value.firstOrNull { it.id == id } ?: return@withLock null
        transform(current).also { write(it) }
    }

    /** New swipe replaces any previous outline (candidates and committed path). */
    suspend fun setOutline(id: String, outline: Outline) = writeLock.withLock {
        val current = _records.value.firstOrNull { it.id == id }
        if (current == null) pendingOutlines[id] = outline else write(current.copy(outline = outline))
    }

    suspend fun delete(records: Collection<CaptureRecord>) = writeLock.withLock {
        withContext(Dispatchers.IO) {
            for (record in records) {
                imageFile(record).delete()
                sidecarFile(record.id).delete()
            }
        }
        val ids = records.map { it.id }.toSet()
        _records.update { list -> list.filterNot { it.id in ids } }
    }

    /** Capture by id whether or not its record was written yet. */
    suspend fun discard(id: String) = writeLock.withLock {
        pendingOutlines.remove(id)
        withContext(Dispatchers.IO) {
            imageFile(id).delete()
            sidecarFile(id).delete()
            File(directory, "$id.json.tmp").delete()
        }
        _records.update { list -> list.filterNot { it.id == id } }
    }

    private suspend fun write(record: CaptureRecord) = withContext(Dispatchers.IO) {
        val target = sidecarFile(record.id)
        val tmp = File(directory, "${record.id}.json.tmp")
        tmp.writeText(HouseThisJson.encodeToString(record))
        if (!tmp.renameTo(target)) error("Could not write $target")
        _records.update { list -> (list.filterNot { it.id == record.id } + record).sortedByDescending { it.capturedAtEpochMs } }
    }
}
