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
