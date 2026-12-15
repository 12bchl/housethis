# HouseThis

Phone app: photograph rooms/exterior, stamp each photo with motion-sensor data, outline wireframe edges with one swipe.
End goal: dimensioned wireframe of a house from photos + a couple reference measurements.

Status: Android capture, swipe outline -> edge paths -> edit -> corner tagging; in device testing. iOS not started.
Design decisions + open questions: `docs/decisions.md`.

## Layout

Kotlin Multiplatform. Shared logic in pure Kotlin, native UI/camera/sensors per platform.

```
shared/        KMP library (targets: android, jvm, iosArm64, iosSimulatorArm64)
  commonMain/  app.housethis.core
    vision/    GrayImage, filters, LineSegmentDetector (LSD), FeatureExtractor
    outline/   Outline model + path editing, VerticalVanishingPoint, OutlineAnalyzer (swipe -> edge paths)
    capture/   CaptureRecord + MotionStamp + CameraIntrinsics (JSON model), Attitude (gravity -> image), ImageNaming
    tagging/   Tag + TagLibrary (junction tags shared across images)
  commonTest/  runs on JVM: ./gradlew :shared:jvmTest
  jvmMain/     debug/OutlineDebug: re-run outline analysis on pulled captures (see Debugging)
androidApp/    Compose + CameraX + SensorManager
iosApp/        (future) SwiftUI + AVFoundation + CoreMotion, links shared as HouseThisCore.framework
```

Why KMP: reconstruction math (vanishing points, calibration, multi-view geometry) is the hard part and must be written once.
Camera + sensor APIs differ too much per platform to share; those stay native.
Vision is pure Kotlin (no OpenCV) -> same code + tests on every target. Swap in OpenCV/native later only if profiling demands it.

## Build

Requires JDK 21 (exact: Gradle toolchain, no auto-download; Debian: `openjdk-21-jdk-headless`), Android SDK via `ANDROID_HOME` (no `sdk.dir` in `local.properties`: path differs per machine, `~` not expanded).

```
./gradlew :shared:jvmTest              # core unit tests
./gradlew :androidApp:assembleDebug    # androidApp/build/outputs/apk/debug/androidApp-debug.apk
./gradlew :androidApp:lintDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

Debug signing: `debug.keystore` in repo root (gitignored) if present, else `~/.android/debug.keystore`. Keep the repo copy: a different key -> `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, and uninstalling wipes on-device captures.

iOS framework targets only build on macOS (`./gradlew :shared:linkDebugFrameworkIosArm64`); skipped elsewhere.

## Android app

- Camera screen: preview, live pitch/roll readout, horizon line (green within 1 deg of level), shutter.
  UI is portrait-locked; capture rotation follows physical orientation (landscape shots come out upright).
  Images are auto-named `<scope>_<order>` (scope `global` for now; order = 1 + largest existing).
- Outline screen (right after shutter): one unbroken swipe along the wireframe edge, start to end.
  Band 40 dp each side of the finger. Lifting the finger ends the swipe and shows it straightened into pieces (yellow),
  one per edge; Redo if the corners are wrong. Retake deletes the photo and returns to the camera (only right after
  the shutter); Skip keeps it without an outline.
- Detail screen (after OK, or from Captures): pinch zoom anchored at fingers, pan clamped to image.
  1. "Finding edges..." while analysis runs, then up to 4 candidate paths in colors; tap one or cycle "Path n/N"; Use.
  2. Edit: drag a point, or drag a line sideways (its corners slide along the neighbouring lines).
     Tap a line: `<` / `>` jumps it to the next parallel candidate edge; `+ Point` splits it at the tapped spot.
     Tap a point: `- Point` removes it (path keeps >= 2 points). Commit.
  3. Tag: corners + ends shown as purple markers. Tap one -> pick an existing tag (previous image's tags listed first),
     or New (blank = auto `P<n>`). Done gives every untagged corner a new auto tag. Same tag in several images = same point.
  - "Edit path" / "Redraw" reopen a committed path or the swipe. "Lines" chip shows detected LSD lines >= 20% long side.
- Captures screen: thumbnails with name + outline status. Long-press starts multi-select: tap toggles, Select All, Delete (confirmed).

Pull latest capture (host, adb connected): `scripts/pull-latest.sh`
-> `captures/<capture time>/` (`<id>.jpg`, `<id>.json`, `tags.json`) + symlink `captures/latest` to it.
Earlier pulls stay; re-pulling the same capture refreshes its folder. Several devices: `ANDROID_SERIAL=<ip:port> scripts/pull-latest.sh`.
Everything: `adb pull /sdcard/Android/data/app.housethis/files/captures/`

## Debugging

Re-run outline analysis on a pulled capture (repo-root `captures/`, gitignored) and write an overlay PNG
(default `<capture-dir>/outline-<id>.png`)
(band, candidate lines cyan plumb / pink other, paths green/red/blue/yellow).

```
./gradlew :shared:outlineDebug --args="captures/latest"                               # newest capture, stored stroke
./gradlew :shared:outlineDebug --args="captures/latest - out.png 'x,y x,y ...' 300"   # stroke + radius, full-res px
```
Yellow dashed = straightened swipe.
Env overrides: `OUTLINE_MAX_PATHS`, `OUTLINE_EDGE_OFFSET_PX`, `OUTLINE_BLUR_SIGMA`, `OUTLINE_SATURATION`, `OUTLINE_MAX_ANGLE_DEG`,
`OUTLINE_PLUMB_BONUS`, `OUTLINE_CORNER_WEIGHT`.

## Capture data

`captures/tags.json`: `TagLibrary` (`shared/.../tagging/Tags.kt`): `tags` = `{id, name, scope}`, scope `"global"` for now.

Per capture in `captures/`:
- `<id>.jpg`: untouched pixels. EXIF `UserComment` = compact JSON `ExifStamp` (motion + rotation + focal px), `Software` = `housethis`.
- `<id>.json`: full `CaptureRecord` (schema `shared/.../capture/CaptureRecord.kt`, `schemaVersion` = 3; older files load, junction tags dropped).

Key fields:
- `motion.down`: unit vector toward earth, device frame (x right, y up in natural portrait, z out of screen).
- `motion.accelerometer` / `accelerometerWindow`: specific force m/s^2 (Android sign convention: +9.81 on y when upright).
  Window = 200 ms before to 100 ms after shutter press; `stdDev` = hand shake indicator. `gyroscopeWindow` same window.
- `motion.gravity`: fused gravity sensor if present (preferred source for `down`). `motion.rotation`: device->ENU quaternion.
- `rotationDegrees`: clockwise device rotation from portrait at capture (0/90/180/270); maps device frame -> upright image.
- `camera`: focal length mm, sensor size, active array, platform calibration `[fx, fy, cx, cy, s]` + distortion when reported.
- `focalLengthPx`: estimate for the upright image; assumes image spans full sensor long side.
- `name`: auto `<scope>_<order>`; absent = shown as id. Files are always named by id.
- `features`: lines (`x1,y1,x2,y2,width,logNfa`).
  Coordinates in full-res upright pixels; pixel (i, j) covers [i, i+1) x [j, j+1). Computed on a 1280 px downscale.
- `outline`: `stroke` (swipe points) + `radiusPx` (band half-width), `candidates` (paths, best first; absent = not analyzed),
  `lines` (candidate edges in the band: in-band extent, score, `plumb`), `committed` path, `analysisMs`.
  Path = `vertices` `[{x, y, tagId?}]`: first/last = ends, rest = corners.

## Detection

- Lines: LSD (von Gioi et al., IPOL 2012) with a-contrario NFA validation -> few false positives, no tuning per image.
  Simplified: no rectangle-improvement step; low-density regions refined by radius reduction. Min length 2% of long side.
- Outline (`OutlineAnalyzer`, on a 1280 px downscale, blur sigma 0.8):
  - Swipe straightened (`StrokeStraightener`): Douglas-Peucker at 0.3 x band radius, short pieces collapsed,
    turns under 25 deg removed. Each piece = one wireframe edge.
  - Vertical VP: gravity + focal length, then RANSAC over pairs of long LSD lines within 4 deg of it (most inlier length
    within 0.5 deg) + least squares. Gravity roll was off by 1.1 and 1.5 deg on real captures.
  - Per piece: lines within 20 deg / one band radius of it, scored over the piece's span by evidence = max of
    step (|gradient| on the line minus mean |gradient| 2 px to each side) and crease (valley/ridge: opposite gradients
    on both sides), each with consistent polarity, saturated per sample at 6 x median gradient. Ramps (lamp falloff)
    and lines beside an edge score 0; soft shadow boundaries score less than sharp geometric edges; a faint edge over the
    whole piece beats a strong one over part of it. Plumb lines (through the VP, or within 1 deg) x2.
  - Chain: beam search over per-piece candidates; corners = consecutive line intersections, cost grows with squared
    distance from the swipe's corner. Up to 4 paths that differ by > 10 px over >= 10% of their length.
  - JVM: ~300 ms on the 960x1280 samples.
- JVM timing: ~160 ms per 1280x960 frame. Phone: expect a few hundred ms (runs off main thread after capture).

## Next steps (wireframe)

1. Merge collinear fragments; vanishing points from plumb/level line families (gravity gives vertical VP prior).
2. Per-photo camera rotation from VPs + gravity; Manhattan-world room frame.
3. Multi-photo: match junctions across overlapping shots, solve poses + 3D points (bundle adjustment).
4. Scale from user reference measurements (e.g. one wall length, door height).
5. Consider ARCore/ARKit session poses during capture: metric VIO tracking would remove most of step 3.

## License

[PolyForm Noncommercial 1.0.0](LICENSE.md): free for noncommercial use; commercial use requires separate permission.
