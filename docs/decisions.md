# Decisions

Newest first. Each entry: what was decided, why, what was rejected. Superseded entries stay; mark them `Superseded by <date/title>`.

## 2026-12-15: Swipe outline replaces junction tagging

- Flow: shutter -> Outline screen (one unbroken swipe along the wanted edge, 40 dp band each side) -> Detail: pick a candidate
  path -> edit (drag corner / shift line / jump to next parallel candidate) -> commit -> tag corners -> Done auto-tags the rest.
- Why: junction/corner detection was useless on real photos; LSD output is noisy (poster text). The swipe says where to look and
  where the path starts/ends, which removes most clutter. Paths are straight pieces meeting at line intersections, so corners
  are geometric, not detected points.
- Faint edges (wall corner beside door trim, beige on beige): gravity VP + summed signed gradient along whole plumb lines.
  On the sample the wall edge scores ~1/6 of the trim edge and ranks below poster edges, so it is reachable by `<` / `>`
  jump from the trim edge rather than as its own candidate path. Tune with more captures.
- Gravity VP is off by a constant ~1.1 deg on the sample (all long verticals); refined from LSD lines before use.
- Removed: CornerDetector, JunctionDetector, junction tags, MinLength slider, Image Name dialog.
- Images auto-named `<scope>_<order>` (scope `global`), tags auto-named `P<n>`.
- Schema 3: `outline` added, `junctionTags` dropped; owner OK'd breaking old captures (no migration).
- Rejected: tap-to-select individual detected lines (noise; user preferred swipe); share drive for image transfer (adb pull
  from the container works, sync apps can't read app-private storage).

## 2026-12-15: Outline v2 - straightened swipe, edge evidence, RANSAC VP

- Free path search over all band lines (v1) wandered: 10-corner paths on lighting ramps, cast shadows, poster borders.
  Sample `captures/20261215_150222_029` (inside corner + bulkhead, lamp-lit).
- Now: swipe straightened into pieces on finger-up and shown before OK (owner's idea); one line per piece, chained.
  User fixes the shape with Redo instead of the analyzer guessing it.
- Edge evidence instead of summed gradient: ramps score 0; narrow window (2 px, blur 0.8) favours sharp geometric edges
  over soft shadow boundaries; per-sample saturation so a full-length faint corner beats a partial strong poster edge;
  crease term because a shaded inside corner is a brightness valley with ~0 gradient on the line itself.
- Plumb bonus x2: near-vertical non-plumb edges in rooms were shadows / leaning objects. Only works with a correct VP,
  hence RANSAC: iterative refit followed a leaning lamp pole that happened to agree with a 1.5 deg gravity roll error.
- Known limit: the bulkhead's vertical edge is ~3 gray levels in luma and chroma; found via plumb bonus, ~5-10 px off.
  `>` jumps (min 8 px offset) and point dragging are the fallback.
- Retake on the Outline screen deletes the capture (cancels its analysis jobs first).

## 2026-12-15: Pull layout + path point editing

- `scripts/pull-latest.sh` copies the newest capture into `captures/<capture time>/` and repoints `captures/latest`;
  "latest" in discussion = that symlink, older pulls kept for comparison.
- Edit mode: `+ Point` splits the selected line at the tapped spot (then drag it into a corner); `- Point` removes the selected point.
  Minimum 2 points. Extending past a path end = add a point on the end piece and drag it out.

## 2026-12-15: Captures multi-select

- Long-press a thumbnail enters selection; tap toggles; Select All; Delete with confirmation dialog.

## 2026-12-10: Project-local debug keystore

- `androidApp` debug builds sign with repo-root `debug.keystore` (gitignored; copied from the host's Android Studio key) when present.
- Why: container `$HOME` gets wiped -> new debug key -> phone rejects the update; uninstalling would delete captures + tags.

## 2026-12-10: Junction tags bind images

Superseded by 2026-12-15: Swipe outline replaces junction tagging.

- Global tag library in `captures/tags.json` (`TagLibrary`, `shared/.../tagging/Tags.kt`). `Tag.scope` defaults to `"global"`; reserved for future rooms/scopes.
- Per image: `CaptureRecord.junctionTags = [{tagId, x, y}]`, position in full-res upright pixels, not a junction index -> survives re-analysis and MinLength changes. Tag marker stays at stored position even if no junction is there any more.
- Rules: a tag marks at most one junction per image (re-assigning moves it); a junction holds at most one tag. Same tag on junctions in different images = same physical point (future input to multi-view matching).
- Tag names unique per scope, case-insensitive; "Add" with an existing name reuses that tag.
- UI: Detail screen only for now (not Gallery). Tap within 24 dp of a visible junction or tag marker -> dialog: pick / add / remove.

## 2026-12-10: Image naming

Superseded by 2026-12-15: Swipe outline replaces junction tagging (auto names).

- `CaptureRecord.name` (nullable) = display name; `null` = default = id. Files stay `<id>.jpg/.json`: renaming files would race background analysis and break references.
- Dialog right after shutter: default shown as grey placeholder; OK or dismiss keeps default; typing replaces it.
- Name given before the record is first written is held in `CaptureRepository.pendingNames` and applied on `create`.
- All record mutations go through `CaptureRepository.update` (mutex, read-modify-write on latest record) so analysis results, names and tags don't overwrite each other.

## 2026-12-10: MinLength display filter

Superseded by 2026-12-15: Swipe outline replaces junction tagging (slider removed).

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
