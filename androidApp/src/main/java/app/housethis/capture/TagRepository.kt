package app.housethis.capture

import app.housethis.core.capture.HouseThisJson
import app.housethis.core.tagging.Tag
import app.housethis.core.tagging.TagLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID

/** Tag library in `captures/tags.json`, so one `adb pull` of the captures folder includes it. */
class TagRepository(directory: File) {
    private val file = File(directory, FILE_NAME)
    private val lock = Mutex()
    private val _library = MutableStateFlow(TagLibrary())
    val library: StateFlow<TagLibrary> = _library.asStateFlow()

    /** An unreadable file is set aside as `tags.json.corrupt-<ms>` rather than overwritten by the next tag. */
    suspend fun refresh() = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext
            runCatching { HouseThisJson.decodeFromString<TagLibrary>(file.readText()) }
                .onSuccess { _library.value = it }
                .onFailure { file.renameTo(File(file.parentFile, "$FILE_NAME.corrupt-${System.currentTimeMillis()}")) }
        }
    }

    /** Returns the existing tag when [name] is already used in [scope]. */
    suspend fun obtain(name: String, scope: String): Tag = lock.withLock {
        _library.value.findByName(name, scope)?.let { return@withLock it }
        val tag = Tag(id = UUID.randomUUID().toString(), name = name.trim(), scope = scope)
        val updated = _library.value.withTag(tag)
        withContext(Dispatchers.IO) {
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(HouseThisJson.encodeToString(updated))
            if (!tmp.renameTo(file)) error("Could not write $file")
        }
        _library.value = updated
        tag
    }

    companion object {
        const val FILE_NAME = "tags.json"
    }
}
