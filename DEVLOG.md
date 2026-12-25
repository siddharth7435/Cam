# AETHER — Development Log

## 2026-12-25 — Session start (autonomous overnight build)

### Product decisions (owner answers to the 10-question spec)
1. Interface: **Minimal Pro** · 2. Modes: **strict core** (Photo/108MP/Night/Pro)
3. Default: **108MP mode at launch** · 4. **Smart 108MP** with low-light fallback
5. Zoom: **discrete chips**, 200× max, >30× honestly labelled · 6. **Full Pro** controls
7. Processing: **always stack** · 8. **DCIM/Camera + EXIF + gallery**
9. Performance: **quality at any cost** · 10. **Photo-first + basic reliable video**

Conflict resolved: Q3 (108MP default) vs Q4 (smart) — app launches in 108MP
mode; the smart fallback engages per-shot in low light.

### Environment findings
- Empty repo (single initial commit). Sandbox has **no JDK/Android SDK** and
  egress is limited (GitHub/npm/PyPI) → local Gradle builds are impossible
  here. **GitHub Actions is the build machine**: JDK 17 + Android SDK 35
  runners compile `assembleDebug` and upload the APK artifact; an emulator
  job smoke-tests install+launch.
- Gradle wrapper (8.9) jar + scripts fetched from `gradle/gradle` via the
  GitHub API and committed, so any machine can build with `./gradlew`.
- Google Drive connector is enabled; APK publication happens after a green
  CI build (never upload unverified APKs).

### Architecture choices
- **CameraX 1.5.1** over raw Camera2: reliable lifecycle/preview/video, and
  1.5 adds genuine dual **RAW+JPEG DNG** output gated by
  `getImageCaptureCapabilities()`. Manual sensor control via
  **Camera2Interop** (ISO/shutter/focus-distance/AWB), only when the HAL
  reports `MANUAL_SENSOR`.
- 108MP: `ResolutionSelector` aimed at the largest HAL JPEG size; direct
  byte save (no 430 MB decode). If the HAL exposes only binned sizes, the
  result is labelled with its true megapixels — never upscaled.
- Processing: streaming accumulator (one decoded frame resident at a time),
  bounded translation alignment, exposure-weighted HDR merge, robust-mean
  night merge with motion down-weighting. Working-res caps (3000/3500px)
  protect the 6 GB RAM budget.
- Storage: MediaStore `DCIM/Camera`, `IS_PENDING` writes, EXIF UserComment
  provenance on every file.

### Milestones
- MARK I Foundation — code complete, awaiting CI compile + emulator smoke
- MARK II Camera engine — code complete (108MP path, manual, RAW gating, stacks)
- MARK III Computational — merge engine implemented; on-device tuning pending
- MARK IV Premium interface — Minimal Pro UI complete in code
- MARK V Performance/compat — caps + single-worker processing; thermal behaviour needs device
- MARK VI QA/release — pending CI results

### Errors / risks being tracked
- CameraX 1.5 API surface used from docs/blog (RAW_JPEG dual capture,
  Recorder `prepareRecording` signature, `Quality.HIGHEST_AVAILABLE`) —
  CI compile is the arbiter; fixes land as follow-up commits.
- No physical Redmi Note 10 Pro Max in this environment: HAL-dependent
  behaviour is **implemented, not physically tested** until the owner runs
  the INFO probe + checklist in HARDWARE_REPORT.md.

### Next
1. CI build → fix compile errors iteratively (`gh run watch`)
2. Emulator smoke results → fix launch/runtime issues
3. Publish verified APK to Google Drive `PROJECT AETHER/builds/`
4. Owner on-device verification (INFO probe screenshot settles 108MP/RAW/manual reality)

## 2026-12-25 (later) — Green builds, APK publication, smoke-test diagnosis

### CI iterations to first green build
Build failures were diagnosed through a commit-comment log channel
(`.github/scripts/ci_log_comment.py`) because Actions log/artifact
downloads are unreachable from the sandbox. Corrections required by the
real CameraX 1.5.1 API surface (docs describe newer releases):
- `setJpegQuality()` (not `setJpegCompressionQuality`)
- Camera2 ID via `Camera2CameraInfo.from(info).cameraId` (the
  `CameraInfo.cameraId` extension property is CameraX 1.7+)
- `VideoCapture.withOutput(recorder)` already returns the use case
- `VideoRecordEvent.Finalize.hasError()` method; `error` is an Int code,
  cause is separate (`cause`)
- EXIF ISO tag: platform constant `TAG_PHOTOGRAPHIC_SENSITIVITY` does not
  exist — literal `"PhotographicSensitivity"` used
- Hex color literals above `0x7FFFFFFF` are `Long` in Kotlin — `.toInt()`
Also repaired a self-inflicted MainActivity.kt corruption (parallel
same-file edits spliced the tail; truncated + re-patched sequentially,
brace-balance verified). Lesson recorded: never parallel-edit one file.

- Run 51815785929 (933e6f9): **BUILD SUCCESSFUL** — first green APK.
- Runs 51816247207 / 51819300394: assemble green again; APKs published.

### Publication
- Each green build pushes the APK to orphan branch `releases-apk` via git
  (artifact downloads are blocked from the sandbox; git transport works).
- Google Drive `AETHER/APK Releases/AETHER-1.0.0-debug-e106886.apk`
  (4,715,631 bytes; zip integrity verified; classes.dex present).
- Drive `AETHER/Documentation/`: README.md, HARDWARE_REPORT.md,
  FEATURES.md, DEVLOG.md, TEST_REPORT.md.

### Emulator smoke — infrastructure diagnosis (no app code implicated)
- Attempt 1 (51816247207): split-step design — background emulator died
  between steps, `adb wait-for-device` hung, job cancelled at 30 min.
- Attempt 2 (51819300394): single-step design captured the real cause in
  emulator.log: `Unknown AVD name [aether]` — `avdmanager create` had
  failed silently at its interactive hardware-profile prompt. The APK was
  never installed, so the app was never exercised.
- Attempt 3: `--device pixel_6`, full binary paths, `-list-avds`
  verification with fail-fast logging into the smoke log.

### Milestone status
- MARK I Foundation: ✅ compile-verified in CI (on-device pending)
- MARK II Camera engine: ✅ implemented (108MP path, manual, RAW gating, stacks)
- MARK III Computational: ✅ merge engine implemented; on-device tuning pending
- MARK IV Premium interface: ✅ implemented
- MARK V Performance/compat: ◐ bounded-memory design; thermal behaviour needs device
- MARK VI QA/release: ◐ release APK built + published; physical QA = owner checklist

### Owner next steps (physical Redmi Note 10 Pro Max, ~10 minutes)
1. Install APK from Drive `AETHER/APK Releases/`
2. Screenshot the INFO capability probe (settles 108MP/RAW/manual reality)
3. Work through the checklist in HARDWARE_REPORT.md
- Attempt 3 (51821760996): `--device pixel_6` + `-list-avds` verification
  caught `avdmanager create` still dying mid-initialisation (log ends at
  ABI selection). Build job green again (4th consecutive).
- Attempt 4: abandons avdmanager CLI — writes aether.ini/config.ini
  directly (deterministic), verifies with `-list-avds`, fail-fast logging.
- Attempt 4 (51823062286, d172478): **SMOKE OK** — manual AVD config
  worked; APK installed on API-35 emulator, MainActivity launched,
  process alive after 10 s. First end-to-end runtime evidence.
