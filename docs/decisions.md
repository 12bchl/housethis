# Decisions

Newest first. Each entry: what was decided, why, what was rejected. Superseded entries stay; mark them `Superseded by <date/title>`.

## 2026-12-10: Project-local debug keystore

- `androidApp` debug builds sign with repo-root `debug.keystore` (gitignored; copied from the host's Android Studio key) when present.
- Why: container `$HOME` gets wiped -> new debug key -> phone rejects the update; uninstalling would delete captures + tags.

## 2026-12-10: Junction tags bind images

- Global tag library in `captures/tags.json` (`TagLibrary`, `shared/.../tagging/Tags.kt`). `Tag.scope` defaults to `"global"`; reserved for future rooms/scopes.
- Per image: `CaptureRecord.junctionTags = [{tagId, x, y}]`, position in full-res upright pixels, not a junction index -> survives re-analysis and MinLength changes. Tag marker stays at stored position even if no junction is there any more.
- Rules: a tag marks at most one junction per image (re-assigning moves it); a junction holds at most one tag. Same tag on junctions in different images = same physical point (future input to multi-view matching).
- Tag names unique per scope, case-insensitive; "Add" with an existing name reuses that tag.
- UI: Detail screen only for now (not Gallery). Tap within 24 dp of a visible junction or tag marker -> dialog: pick / add / remove.

## 2026-12-10: Image naming

- `CaptureRecord.name` (nullable) = display name; `null` = default = id. Files stay `<id>.jpg/.json`: renaming files would race background analysis and break references.
- Dialog right after shutter: default shown as grey placeholder; OK or dismiss keeps default; typing replaces it.
- Name given before the record is first written is held in `CaptureRepository.pendingNames` and applied on `create`.
- All record mutations go through `CaptureRepository.update` (mutex, read-modify-write on latest record) so analysis results, names and tags don't overwrite each other.

## 2026-12-10: MinLength display filter

- Post-analysis filter, not re-analysis. Slider 0-100% of max(image width, height), default 20%; value kept for the app session across images, not persisted.
- Lines shown iff `length >= minLength`. Junction shown iff both its lines (`lineA`, `lineB`) pass.
- No junction grouping/clustering yet: duplicates are acceptable, user zooms in to pick the exact one.
- Corners untouched by the filter (noisy, revisit later).
- Known limit: LSD fragments long edges (see Open: LSD fragmentation), so a real corner can be hidden when its edges are split into short pieces.

## 2026-12-10: Focused zoom on Detail screen

- Pinch zooms about the gesture centroid; pan clamped so image edges never leave the viewport (centered when smaller). Zooming out always returns to the full image without scrolling.

## Open: LSD fragmentation

Long straight edges come out as several short segments. Causes + levers, in recommended order:
1. `LineSegmentDetector.refine` only does radius reduction, which truncates regions around the seed; the freed pixels become separate short segments. The paper's refine first re-grows with tighter angle tolerance (2x std of angles near the seed), which usually keeps full length. Not yet implemented.
2. Analysis scale/blur: 1280 px, sigma 0.6. Paper uses 0.8 scale, sigma 0.75. Coarser scale or stronger blur suppresses texture/JPEG noise and bridges 1-2 px gaps.
3. `densityThreshold` 0.7 -> lower keeps longer, slightly fatter regions (fewer truncations).
4. Collinear merge after LSD: only way to bridge real occlusions (furniture, frames). Proposed as "Edges" but deferred.
Needs real photos to tune; no captures in repo yet.
