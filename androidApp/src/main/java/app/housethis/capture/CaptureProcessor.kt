package app.housethis.capture

import android.os.Build
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import app.housethis.core.capture.CameraIntrinsics
import app.housethis.core.capture.CaptureRecord
import app.housethis.core.capture.DeviceInfo
import app.housethis.core.capture.ExifStamp
import app.housethis.core.capture.HouseThisCompactJson
import app.housethis.core.outline.OutlineAnalyzer
import app.housethis.core.vision.FeatureExtractor
import app.housethis.core.vision.GrayImage
import app.housethis.motion.MotionRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

/** Turns a saved JPEG into a stamped capture: EXIF motion stamp, JSON sidecar, line features, then outline paths. */
class CaptureProcessor(
    private val repository: CaptureRepository,
    private val motion: MotionRecorder,
    private val scope: CoroutineScope,
) {
    private val analysisLock = Mutex()
    private val _inFlight = MutableStateFlow(0)
    val inFlight: StateFlow<Int> = _inFlight.asStateFlow()

    private val _errors = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _errors.asStateFlow()

    private val jobs = mutableMapOf<String, MutableList<Job>>()

    fun submit(id: String, shutterNanos: Long, rotationDegrees: Int, camera: CameraIntrinsics?) = track(id) {
        val record = stamp(id, shutterNanos, rotationDegrees, camera)
        analyze(record)
        analyzeOutline(id)
    }

    /** Re-runs line detection and, if an outline was drawn, its edge paths (committed path is kept). */
    fun reanalyze(record: CaptureRecord) = track(record.id) {
        analyze(record)
        repository.update(record.id) { r -> r.copy(outline = r.outline?.copy(candidates = null)) }
        analyzeOutline(record.id)
    }

    /** Stroke just saved; no-op until the record exists (then [submit] picks it up). */
    fun outlineDrawn(id: String) = track(id) { analyzeOutline(id) }

    /** Retake: stops any work on [id], then removes its image and record. */
    fun discard(id: String) {
        scope.launch {
            synchronized(jobs) { jobs.remove(id).orEmpty() }.forEach { it.cancelAndJoin() }
            repository.discard(id)
        }
    }

    private fun track(id: String, block: suspend () -> Unit) {
        _errors.value = null
        _inFlight.update { it + 1 }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errors.value = e.message ?: e.toString()
            } finally {
                _inFlight.update { it - 1 }
            }
        }
        synchronized(jobs) { jobs.getOrPut(id) { mutableListOf() } += job }
        job.invokeOnCompletion { synchronized(jobs) { jobs[id]?.remove(job) } }
        job.start()
    }

    private suspend fun stamp(id: String, shutterNanos: Long, rotationDegrees: Int, camera: CameraIntrinsics?): CaptureRecord {
        val waitMs = (shutterNanos + MotionRecorder.WINDOW_AFTER_NANOS - SystemClock.elapsedRealtimeNanos()) / 1_000_000
        if (waitMs > 0) delay(waitMs)

        val file = repository.imageFile(id)
        val size = withContext(Dispatchers.IO) { Bitmaps.uprightSize(file) } ?: error("Unreadable image $file")
        val sinceShutterMs = (SystemClock.elapsedRealtimeNanos() - shutterNanos) / 1_000_000
        val record = CaptureRecord(
            id = id,
            imageFile = file.name,
            capturedAtEpochMs = System.currentTimeMillis() - sinceShutterMs,
            device = DeviceInfo(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                os = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            ),
            imageWidth = size.width,
            imageHeight = size.height,
            rotationDegrees = rotationDegrees,
            motion = motion.stamp(shutterNanos),
            camera = camera,
        )

        withContext(Dispatchers.IO) {
            val exifStamp = ExifStamp(
                rotationDegrees = record.rotationDegrees,
                motion = record.motion,
                focalLengthPx = record.focalLengthPx,
            )
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_USER_COMMENT, HouseThisCompactJson.encodeToString(exifStamp))
                setAttribute(ExifInterface.TAG_SOFTWARE, "housethis")
                saveAttributes()
            }
        }
        repository.create(record)
        return record
    }

    private suspend fun analyze(record: CaptureRecord) = analysisLock.withLock {
        val gray = loadGray(record)
        val features = withContext(Dispatchers.Default) {
            FeatureExtractor.extract(gray).scaledTo(record.imageWidth, record.imageHeight)
        }
        repository.update(record.id) { it.copy(features = features) }
    }

    private suspend fun analyzeOutline(id: String) = analysisLock.withLock {
        val record = repository.record(id) ?: return@withLock
        val outline = record.outline?.takeIf { it.candidates == null } ?: return@withLock
        val gray = loadGray(record)
        val features = record.features ?: withContext(Dispatchers.Default) {
            FeatureExtractor.extract(gray).scaledTo(record.imageWidth, record.imageHeight)
        }
        val result = withContext(Dispatchers.Default) {
            OutlineAnalyzer.analyze(
                image = gray,
                scale = gray.width.toDouble() / record.imageWidth,
                stroke = outline.stroke,
                radiusPx = outline.radiusPx,
                attitude = record.attitude,
                focalPx = record.focalLengthPx,
                lines = features.lines,
            )
        }
        repository.update(id) { r ->
            val current = r.outline
            if (current == null || current.stroke != outline.stroke) return@update r
            r.copy(
                features = r.features ?: features,
                outline = current.copy(candidates = result.paths, lines = result.lines, analysisMs = result.elapsedMs),
            )
        }
    }

    private suspend fun loadGray(record: CaptureRecord): GrayImage {
        val bitmap = withContext(Dispatchers.IO) {
            Bitmaps.decodeUpright(repository.imageFile(record), ANALYSIS_MAX_DIMENSION)
        } ?: error("Unreadable image ${record.imageFile}")
        return withContext(Dispatchers.Default) {
            val argb = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(argb, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            bitmap.recycle()
            GrayImage.fromArgb(bitmap.width, bitmap.height, argb)
        }
    }

    companion object {
        const val ANALYSIS_MAX_DIMENSION = 1280
    }
}
