# PROJECT AETHER

A computational-photography camera for Android, engineered around the
**Xiaomi Redmi Note 10 Pro Max** (Samsung HM2 108 MP main sensor, Snapdragon
732G, 6 GB RAM) and built to remain modular for other devices.

AETHER's rule: **real pixels or an honest label.** It never upscales a
12 MP frame and calls it 108 MP, never offers a control the HAL doesn't
support, and records its provenance (mode, frames merged, zoom honesty)
in every saved file's EXIF.

## Decisions locked with the product owner (10-question spec)

| # | Decision |
|---|---|
| 1 | **Minimal Pro interface** — near-black chrome, controls dim when idle, preview dominates |
| 2 | **Strict core modes** — Photo · 108MP · Night · Pro. No filler modes, no placeholders |
| 3 | **108MP is the default mode at launch** (main lens, 1×) |
| 4 | **Smart 108MP** — in very low light AETHER falls back to a binned 12 MP HDR stack and tells you, instead of saving a noisy full-res frame |
| 5 | **Discrete zoom chips** — 0.5×/1×/2×/5×/10×/30×/60×/100×/200× (plus pinch). Beyond 30× is labelled *enhanced crop*, never "optical" |
| 6 | **Full Pro controls where the HAL supports them** — ISO, shutter, manual focus distance, WB presets, EV, RAW+JPEG, live histogram, focus peaking — each gated by the live Camera2 probe |
| 7 | **Always stack** — Photo is a 3-frame HDR bracket merge; Night is a 6-frame aligned stack |
| 8 | **DCIM/Camera + EXIF + in-app gallery strip/viewer** |
| 9 | **Quality at any cost** — multi-second merges are acceptable; processing runs off the UI thread |
| 10 | **Photo-first, basic reliable video** (4K-class via CameraX Recorder, mic when permitted) |

## Modes

- **PHOTO** — 3-frame exposure bracket (−2/0/+2 EV), translation-aligned,
  exposure-weighted merge at a memory-bounded working resolution.
- **108MP** — direct HAL JPEG at the largest size the Camera2 stream map
  exposes (no decode, no upscale). If the HAL only exposes binned sizes,
  the file is honestly tagged `MAXRES` with the true megapixels in EXIF.
- **NIGHT** — 6-frame same-exposure stack, robust-mean merge with motion
  outlier down-weighting, gentle denoise + shadow lift.
- **PRO** — manual ISO/shutter/focus/WB via Camera2Interop (only when the
  HAL reports `MANUAL_SENSOR`), live histogram, edge-peaking overlay,
  and RAW+JPEG dual capture via CameraX 1.5 DNG output when offered.

Tap-to-focus/tap-to-meter, lens cycling (UW/main/tele/macro/front as the
HAL exposes them), and pinch zoom work in all modes.

## Architecture

```
app/src/main/java/com/aether/camera/
  MainActivity.kt          UI + CameraX engine binding + capture flows + video
  CameraCapabilities.kt    Live Camera2 HAL probe (levels, sizes, ranges, RAW)
  ProcessingEngine.kt      Alignment, HDR/robust merge, denoise, unsharp (streaming, bounded memory)
  MediaSaver.kt            MediaStore DCIM/Camera + Movies/AETHER, EXIF injection
  OverlayViews.kt          HistogramView, PeakingView, FocusBoxView
  GalleryActivity.kt       Recent-captures grid + viewer with EXIF info
```

Stack: Kotlin, CameraX 1.5.1 (core/camera2/lifecycle/view/video),
Camera2Interop for manual sensor control, platform MediaStore/EXIF.
No network, no analytics, no ads.

## Building

Requirements: JDK 17, Android SDK platform 35, build-tools 35.

**Android Studio:** open the project, let Gradle sync, Run ▶.

**Command line:**

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

**GitHub Actions:** every push builds `assembleDebug` and uploads the APK
as workflow artifact `aether-apk`; a follow-up job installs it on an
API-35 emulator and launches it as a smoke test. Verified APKs are also
published to Google Drive under `PROJECT AETHER/` (see `DEVLOG.md`).

## Installing on the Redmi Note 10 Pro Max

```bash
adb install AETHER-1.0.0-debug-<sha>.apk
```

Grant camera (and optionally microphone-for-video) permission at first
launch. Photos appear in `DCIM/Camera` like stock captures.

**First thing to do on-device:** tap **INFO** (top-right). It prints the
live HAL probe — hardware level, max JPEG size, manual/RAW support, ISO
and shutter ranges. That output decides which Pro features are real on
your unit; please keep it for the compatibility report.

## Honesty policies

- **108 MP:** AETHER requests the largest HAL JPEG size. Whether true
  12000×9000-class output is exposed to third-party Camera2 on a given
  MIUI/HyperOS build is a HAL decision — AETHER reports the actual
  delivered size in the status line, filename tag and EXIF, and never
  upscales.
- **Zoom > 30×:** labelled enhanced crop in UI and EXIF. Enhancement is a
  conservative unsharp/contrast pass; no detail is fabricated.
- **Unsupported controls** are disabled with the reason shown; nothing is
  simulated.

See [HARDWARE_REPORT.md](HARDWARE_REPORT.md),
[FEATURES.md](FEATURES.md) and [DEVLOG.md](DEVLOG.md).
