package app.housethis.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.housethis.capture.CaptureProcessor
import app.housethis.capture.CaptureRepository
import app.housethis.capture.TagRepository
import app.housethis.motion.MotionRecorder

/** [fromCapture]: reached straight after the shutter, so leaving returns to the camera rather than the gallery. */
private sealed interface Screen {
    data object Camera : Screen
    data object Gallery : Screen
    data class Outline(val id: String, val fromCapture: Boolean) : Screen
    data class Detail(val id: String, val fromCapture: Boolean) : Screen
}

@Composable
fun HouseThisApp(
    repository: CaptureRepository,
    tags: TagRepository,
    motion: MotionRecorder,
    processor: CaptureProcessor,
    modifier: Modifier = Modifier,
) {
    var screen by remember { mutableStateOf<Screen>(Screen.Camera) }
    fun leave(fromCapture: Boolean) {
        screen = if (fromCapture) Screen.Camera else Screen.Gallery
    }
    BackHandler(enabled = screen != Screen.Camera) {
        when (val s = screen) {
            is Screen.Detail -> leave(s.fromCapture)
            is Screen.Outline -> leave(s.fromCapture)
            else -> screen = Screen.Camera
        }
    }
    when (val s = screen) {
        Screen.Camera -> CameraScreen(
            repository = repository,
            motion = motion,
            processor = processor,
            onOpenGallery = { screen = Screen.Gallery },
            onCaptured = { screen = Screen.Outline(it, fromCapture = true) },
            modifier = modifier,
        )
        Screen.Gallery -> GalleryScreen(
            repository = repository,
            onOpen = { screen = Screen.Detail(it, fromCapture = false) },
            onBack = { screen = Screen.Camera },
            modifier = modifier,
        )
        is Screen.Outline -> OutlineScreen(
            id = s.id,
            repository = repository,
            processor = processor,
            onDone = { screen = Screen.Detail(s.id, s.fromCapture) },
            onSkip = { leave(s.fromCapture) },
            onRetake = if (s.fromCapture) {
                { processor.discard(s.id); screen = Screen.Camera }
            } else {
                null
            },
            modifier = modifier,
        )
        is Screen.Detail -> DetailScreen(
            id = s.id,
            repository = repository,
            tags = tags,
            processor = processor,
            onBack = { leave(s.fromCapture) },
            onOutline = { screen = Screen.Outline(s.id, s.fromCapture) },
            modifier = modifier,
        )
    }
}
