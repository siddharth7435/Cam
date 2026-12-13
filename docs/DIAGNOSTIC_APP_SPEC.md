# AETHER Diagnose — hardware diagnostic APK specification

**Document version:** 1.0 · 2026-12-13 · **Status:** specification and implementation plan; **not yet built**
**App name (working):** `AETHER Diagnose` · **Package:** `dev.aether.diagnose` · **Deliverable:** sideloadable APK
**Purpose:** replace every "Unknown" cell in [HARDWARE_CAPABILITY_MATRIX.md](HARDWARE_CAPABILITY_MATRIX.md)
with a measured value on the owner's exact device, and produce an evidence bundle that can be reviewed
without the phone.

---

## 1. Goals and non-goals

**Goals**

1. Record device identity, firmware, HAL version and app-visible capability set **verbatim**.
2. Enumerate every camera ID (public and, where permitted, hidden), with full `CameraCharacteristics`.
3. Test which stream/session configurations are actually accepted, including vendor session types and
   the Android 12 maximum-resolution/remosaic-reprocessing capabilities.
4. Capture real frames at 12 MP and (if reachable) 108 MP, and decide **with evidence** whether a
   12 000 × 9 000 frame contains genuine sensor detail or an upscaled 12 MP image.
5. Record timings, memory behaviour and failure modes (including camera-provider restarts).
6. Export a single signed, hash-manifested JSON + artefacts bundle to Drive.

**Non-goals**

- It is **not** a camera app: no gallery, no editing, no share sheet, no photo library writes unless
  the operator opts in.
- No root, no shell, no `dumpsys` from inside the app, no network, no analytics, no ads, no AI.
- No attempt to change vendor state that is not a normal capture request (no firmware writes, no
  property setting, no module loading).
- No claim of quality. It measures capability, not beauty.

## 2. Hard constraints

| Constraint | Rule |
|---|---|
| Root | Not required, not used |
| Network | Manifest contains no `INTERNET` permission. Evidence leaves the phone by user-initiated file share only |
| User data | The app never reads existing photos; it writes only to `Android/data/dev.aether.diagnose/files/` and (opt-in) MediaStore under `Pictures/AETHER Diagnose` |
| Crash containment | Every probe runs in isolation with a timeout; a camera-provider restart is recorded as a **result**, not a crash of the app |
| Privacy | No location, no identifiers, no contact data; device model/firmware only |
| Safety | Thermal and storage guards; abort long probes if battery < 15 % or free space < 1 GB |
| Determinism | Each probe emits a stable ID, result enum (`PASS`/`FAIL`/`UNSUPPORTED`/`CRASHED`/`TIMEOUT`/`SKIPPED`), and free-text detail |

## 3. Architecture

```
┌────────────────────────────────────────────────────────────────────┐
│ Compose UI (single Activity)                                       │
│  Home · Run-all · Per-probe · Results · Export                     │
└───────────────┬────────────────────────────────────────────────────┘
                │ ViewModel (StateFlow)
┌───────────────▼────────────────────────────────────────────────────┐
│ ProbeEngine                                                        │
│  · ProbeRegistry (ordered, dependency-aware)                       │
│  · ProbeRunner: coroutine + timeout + metrics + artefact capture   │
│  · ProviderWatchdog: detects camera provider death/restart         │
└───────┬───────────────────────────────┬────────────────────────────┘
        │                               │
┌───────▼──────────────┐      ┌─────────▼───────────────────────────┐
│ CameraProbe layer    │      │ Analysis layer (in-process)         │
│  CharacteristicsDump │      │  YuvStats (sigma, autocorrelation)  │
│  SessionMatrix       │      │  UpscaleDetector                    │
│  CaptureProbe        │      │  ReadoutClassifier                  │
│  VendorKeys          │      │  FileHasher (SHA-256)               │
└───────┬──────────────┘      └─────────┬───────────────────────────┘
        │                               │
┌───────▼───────────────────────────────▼────────────────────────────┐
│ Report + artefacts                                                  │
│  report.json (schema v1) · logcat ring buffer · sample crops (PNG)   │
│  · manifest.sha256 · single ZIP export                              │
└────────────────────────────────────────────────────────────────────┘
```

**Language/stack:** Kotlin, Jetpack Compose, Camera2, `kotlinx.serialization` (compile-time JSON, no
reflection), no other third-party runtime dependency. This matches the future app stack so probe code
and app code share conventions. See [TECH_STACK.md](TECH_STACK.md).

**Why not adb-only?** A host-driven probe (like the audited project's) is easier to script but requires
a computer, leaves no artefact on the phone, and cannot measure app-visible behaviour such as memory
class or UI-thread stalls. AETHER Diagnose runs standalone *and* accepts an optional adb transcript
for `dumpsys media.camera`, which the app cannot legally read itself.

## 4. Probe catalogue

IDs correspond to the "Probe" column of the capability matrix. Every probe records: `id`, `title`,
`startedAt`, `durationMs`, `status`, `detail`, `metrics{}`, `artefacts[]`.

### 4.1 Identity and environment

| ID | Probe | Method | Pass criterion |
|---|---|---|---|
| D-01 | Device identity | `Build.*`, `ActivityManager.isLowRamDevice`, `Runtime.availableProcessors`, total RAM from `/proc/meminfo` (readable) | Recorded |
| D-02 | Memory envelope | `ActivityManager.memoryClass`, `largeMemoryClass`, `Runtime.maxMemory()`, `Debug.getNativeHeapAllocatedSize` probe | Recorded; used for budget |
| D-03 | Firmware | `Build.DISPLAY`, `Build.FINGERPRINT`, `Build.VERSION.*`, `ro.miui.ui.version.name` (if readable), security patch | Recorded verbatim |
| D-04 | Camera HAL version | From `CameraCharacteristics` keys where exposed; otherwise from owner-supplied `dumpsys media.camera` transcript | Recorded |
| D-05 | Camera permission / exclusivity | Open camera, hold 2 s, close; record eviction/priority messages via `CameraDevice.StateCallback` | Recorded |

### 4.2 Topology

| ID | Probe | Method | Pass criterion |
|---|---|---|---|
| D-10 | Camera ID sweep | `CameraManager.getCameraIdList()`; then attempt `getCameraCharacteristics` for IDs 0..9 | List with per-ID outcome, including `CameraAccessException` |
| D-11 | Open hidden IDs | For each ID: open with 2 s timeout, `createCaptureSession` with a 640×480 PRIV surface, close | Per-ID openable/denied/crash |
| D-12 | Logical/physical relations | `getPhysicalCameraIds()`, `REQUEST_AVAILABLE_CAPABILITIES` flags, `LOGICAL_MULTI_CAMERA_*` keys | Relationship graph recorded |
| D-13 | Concurrent physical streams | Attempt main + ultrawide PRIV streams; also `OutputConfiguration.setPhysicalCameraId` variants | Configured yes/no + failure code |
| D-14 | Lens metadata | Focal length, 35 mm equivalent, aperture, min focus distance, intrinsic calibration, distortion, pose | Recorded |

### 4.3 Capabilities and stream tables

| ID | Probe | Method | Pass criterion |
|---|---|---|---|
| D-20 | Public stream map | `SCALER_STREAM_CONFIGURATION_MAP`: all output/input formats, sizes, min frame durations; `SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION` if present | Full dump |
| D-21 | RAW and YUV inventory | `getOutputSizes(RAW_SENSOR|RAW10|RAW12|RAW_PRIVATE|YUV_420_888|JPEG|PRIVATE)`, `getInputSizes`, `getValidOutputFormatsForInput` | Full dump |
| D-22 | Vendor tables | `xiaomi.scaler.availableStreamConfigurations`, `org.codeaurora.qcamera3.quadra_cfa.*`, `org.quic.camera2.sensormode.info.SensorModeTable`, `xiaomi.remosaic.*`, `com.qti.node.remosaic.*` via `CameraCharacteristics.Key` by name; absent keys recorded as absent | Full dump or `ABSENT` |
| D-23 | **Maximum-resolution / remosaic reprocessing** | `REQUEST_AVAILABLE_CAPABILITIES` contains 16 / 17? `SENSOR_INFO_BINNING_FACTOR`? `SENSOR_PIXEL_MODE` accepted? `getMaxResolutionOutputSizes()`? `SCALER_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP`? | Decisive result recorded |
| D-24 | Guaranteed combinations | `SCALER_MANDATORY_STREAM_COMBINATIONS` (+ max-resolution variant) parsed into readable form; attempt the combinations relevant to AETHER (preview+JPEG, preview+YUV, preview+RAW, preview+YUV+JPEG) | Per-combination accepted/rejected |
| D-25 | HEIF / dynamic range | `HEIF` writer availability probe (write a 1-frame 16×16 HEIF), `REQUEST_AVAILABLE_CAPABILITIES` for `COLOR_SPACE_PROFILES` / `DYNAMIC_RANGE_TEN_BIT` | Recorded (informational) |

### 4.4 Full-resolution experiments (guarded, opt-in)

| ID | Probe | Method | Pass criterion / guard |
|---|---|---|---|
| D-30 | Binned reference capture | 4000×3000 JPEG + YUV + RAW (DNG), fixed ISO/shutter, tripod | Baselines for comparison |
| D-31 | **108 MP YUV matrix** | For each candidate session type `{0x8005, 0x8007, 0x80f3, 0x80f5}` × stream set `{PRIV preview + YUV 12000×9000}`, with `ImageReader` usage `CPU_READ_OFTEN | 0x00100000`: configure, capture 3 frames, verify buffer non-zero, record timing | Configured + non-empty + stable |
| D-32 | Unsafe op-mode census | Attempt the remaining published vendor modes **once each**, behind an explicit warning, with watchdog | Each recorded as `ENOSYS` / `CRASH` / `OK`; never default |
| D-33 | Remosaic verdict + readout | Per frame: `xiaomi.remosaic.detected`, `SENSOR_ROLLING_SHUTTER_SKEW`, `SENSOR_TIMESTAMP`, `SENSOR_EXPOSURE_TIME`, `SENSOR_SENSITIVITY`, `SENSOR_FRAME_DURATION` | Table of verdict vs measured readout |
| D-34 | Exposure/lux sweep | Sweep ISO ∈ {50, 64, 80, 100, 101, 125, 200, 400} × shutter ∈ {1/1000 … 1/30}, torch off/on, recording `AecLux` and verdict per frame | Threshold curve for **our** unit |
| D-35 | Full-size RAW attempt | 12000×9000 YUV + 4000×3000 RAW_SENSOR in one session; also RAW-only; verify buffer content (zero detection) | Non-zero RAW or definitive empty |
| D-36 | Stock-app comparison | Guide the owner to shoot the same scene with the stock app in 108 MP and 12 MP; app imports the files read-only via `MediaStore` picker and analyses crops | Verdict on stock output |
| D-37 | Stability loop | 100 consecutive 108 MP captures (opt-in, thermal-guarded, sampled artefacts) | Failure count, provider restarts, timings |
| D-38 | Thermal behaviour | `PowerManager.getCurrentThermalStatus()` before/after 20 captures + device temperature via `BatteryManager` | Throttle point recorded |

### 4.5 Exposure, focus, controls

| ID | Probe | Method |
|---|---|---|
| D-40 | Exposure envelope | ISO range, exposure range, AE comp range/step, frame duration range, min/max focus distance |
| D-41 | Focus behaviour | Modes available; manual focus in 12 MP and (if reachable) in 108 MP session; whether it needs delayed re-send (replicates audited finding) |
| D-42 | White balance | Available AWB modes, gains reported per frame |
| D-43 | Torch / flash | Torch on/off with verdict recording (expected: remosaic never with torch) |
| D-44 | Stabilisation | OIS presence key, video stabilisation modes (informational) |
| D-45 | Multi-frame at 108 MP | Attempt 2-frame burst in 108 MP session; record frame intervals and whether the HAL remosaics both | Confirms single-shot ceiling |
| D-46 | Burst capability | 12 MP RAW/YUV burst N=20; measure fps, dropped frames, timestamps |
| D-47 | Motion sensors | `SensorManager` gyroscope/accelerometer availability, sampling rates, timestamp clock domain |

### 4.6 Performance

| ID | Probe | Method | Budget |
|---|---|---|---|
| D-49 | Encode timing | Time 12 MP JPEG q95 and (if available) 108 MP JPEG q95, both `YuvImage` (baseline) and streaming encoder (later build) | 12 MP < 800 ms target, 108 MP < 4 s target (to be measured, not assumed) |
| D-50 | Peak memory | Record `Debug.getNativeHeapAllocatedSize`, `Runtime.totalMemory()-freeMemory()`, and `/proc/self/status` VmHWM if readable, around each capture | Peak < 300 MB |
| D-51 | Storage | `StatFs` free space; refuse capture under 1 GB |

## 5. The real-vs-upscaled discriminator (core science)

Dimensions, file size and EXIF are **not** admissible evidence. The diagnostic decides using at least
two independent signals, and records all of them:

**S1 — Readout time (physical).** `SENSOR_ROLLING_SHUTTER_SKEW` and the interval between
`SENSOR_TIMESTAMP` and buffer availability. A genuine full-array readout cannot be as fast as a binned
readout. Implementation: compare distributions (n ≥ 10 frames) between 12 MP and 108 MP sessions and
record median/percentiles, not a single value.

**S2 — Noise fingerprint (statistical).** Capture two frames of a static scene in a fixed exposure.
For a flat patch (auto-selected by local variance), compute:

- per-pixel luminance noise σ;
- spatial autocorrelation at lags 1, 2, 3 and 6 px.

A genuine remosaic has noise decorrelated at ≤1 px. A 3× upscale shows positive correlation at lag 3
and 6 that mirrors the binned frame's lag-1 and lag-2 correlation. **Decision rule:** if
`ρ(3 px) ≥ 0.3` and `ρ(3)/ρ(1)` matches the binned reference within tolerance, classify **UPSCALED**.

**S3 — Block periodicity (spectral).** Downsample the 108 MP luma by 3 with a box filter and compare
with a nearest-neighbour 3× upscale of the same frame's own binned estimate. Upscaled frames show
near-zero residual energy at 1/3-Nyquist; genuine frames retain energy there. Record the metric.

**S4 — Buffer sanity.** Detect all-zero or constant buffers (the reported RAW failure mode) and
partially filled rows (stride bugs).

**S5 — Chart MTF (controlled).** On a printed slanted-edge target under controlled light, compute
MTF50 in cycles/pixel for: 108 MP frame, its 3× downscale, and a native 12 MP frame of the same scene
(ISO 12233 method [C13]). Genuine detail raises MTF at spatial frequencies above the binned Nyquist.

**S6 — Corroboration with the vendor flag.** `xiaomi.remosaic.detected` is recorded and compared with
S1–S3, but never used alone. Report a confusion matrix between flag and physical signals; if they
disagree, the physical signals win and the disagreement is logged as a finding.

**Output:** per capture, `{verdict: REAL|UPSCALED|AMBIGUOUS, signals: {...}, thresholds: {...}}` plus
two 100 % crops (centre and an off-centre patch) as PNG for human review.

## 6. Evidence bundle

```
AETHER-Diagnose-<fingerprint8>-<timestamp>/
  report.json                 # schema v1, see §7
  manifest.sha256             # sha256 of every file, sorted
  logcat.txt                  # ring buffer filtered to camera/AETHER tags
  artefacts/
    chars-cam0.json
    streams-cam0.json
    session-matrix.json
    capture-<id>/frame-000.yuv? (excluded by default; see below)
    capture-<id>/crop-centre.png
    capture-<id>/crop-edge.png
    capture-<id>/thumb.jpg
  notes.md                    # operator notes typed in the app
```

**Size discipline.** Raw frames are **not** exported by default (a 108 MP NV21 dump is ≈154 MiB; six
would exceed practical Drive/upload limits). Default: report + crops + thumbnails (< 20 MB). A
"export full frames" toggle exists for the few captures where byte-exact analysis is needed, and the
app states the size before writing.

## 7. `report.json` schema v1 (abridged)

```json
{
  "schema": "aether.diagnose/v1",
  "generatedAt": "2026-12-13T00:00:00Z",
  "app": { "versionName": "0.1.0", "versionCode": 1 },
  "device": {
    "manufacturer": "Xiaomi", "model": "M2101K6I", "device": "sweetin",
    "fingerprint": "…", "display": "…", "sdkInt": 33, "securityPatch": "…",
    "memoryClassMb": 0, "largeMemoryClassMb": 0, "totalRamMb": 0, "isLowRamDevice": false
  },
  "cameras": [
    { "id": "0", "facing": "BACK", "hardwareLevel": "LEVEL_3",
      "physicalIds": [], "capabilities": ["BACKWARD_COMPATIBLE","RAW","…"],
      "sensor": { "pixelArray": [12000,9000], "activeArray": [12000,9000],
                  "physicalSizeMm": [0,0], "binningFactor": [3,3], "orientation": 90 },
      "lenses": [{ "focalLengthMm": 0.0, "aperture": 0.0 }],
      "streams": { "RAW_SENSOR": [[4000,3000]], "YUV_420_888": [[…]], "JPEG": [[…]] },
      "vendorKeys": { "xiaomi.remosaic.detected": "ABSENT" } }
  ],
  "probes": [
    { "id": "D-23", "title": "Maximum-resolution and remosaic reprocessing",
      "status": "PASS", "durationMs": 12,
      "metrics": { "ultraHighResolutionCapable": false, "remosaicReprocessingCapable": false,
                   "binningFactor": [3,3], "maxResolutionMapPresent": false },
      "artefacts": [], "detail": "…" }
  ],
  "captures": [
    { "id": "108mp-op80f3-01", "width": 12000, "height": 9000, "format": "YUV_420_888",
      "iso": 100, "exposureNs": 0, "aecLux": 0.0, "remosaicFlag": 1,
      "rollingShutterSkewNs": 0, "frameDurationNs": 0, "bytes": 0,
      "signals": { "noiseSigma": 0.0, "acf1": 0.0, "acf3": 0.0, "acf6": 0.0,
                   "blockResidual": 0.0, "zeroBuffer": false },
      "verdict": "AMBIGUOUS" }
  ],
  "environment": { "thermalStatusStart": "NONE", "thermalStatusEnd": "LIGHT",
                   "freeStorageMb": 0, "durationMs": 0 }
}
```

The schema is versioned; the validator in `tools/validate_diagnostic_report.py` enforces required
fields, enum values and internal consistency (e.g. a `PASS` probe that references a missing artefact
fails validation). **A report that does not validate is not evidence.**

## 8. Safety, failure and honesty rules

1. **Never silently retry a crashing op mode.** Record, then mark it `DO_NOT_USE` for the session.
2. **Provider watchdog:** a `CameraDevice.StateCallback.onError`/`onDisconnected` or a configure
   timeout of 8 s ends the probe with `CRASHED`/`TIMEOUT` and reopens the camera after 1.5 s.
3. **No fabricated completeness:** if a probe is skipped (low battery, no tripod scene, no permission),
   it is reported `SKIPPED` with a reason. The UI shows a completion ratio, not a green tick.
4. **Human-readable verdicts:** every capture card shows "Real / Upscaled / Ambiguous" plus *why*
   (which signals fired). The app is allowed to say "I don't know".
5. **No uploads.** Export is a local file the owner chooses to share.

## 9. Implementation plan

| Stage | Scope | Deliverable | Tests |
|---|---|---|---|
| **D0** | Project scaffold: Compose app, probe engine, timeout/watchdog, JSON model + validator, log ring buffer | `AETHER-Diagnose-0.1.0-debug.apk` that dumps D-01…D-25 | Unit tests: JSON round-trip, enum mapping, report validation, timeout behaviour with fake probe |
| **D1** | Characteristics and stream-table dumps for all IDs including hidden | Report with full static matrix | Golden-file tests against a synthetic characteristics fixture |
| **D2** | Session matrix: usage flags, stream sets, vendor session types; configure-only (no capture) | `session-matrix.json` | Fake `CameraDevice` harness; timeout and crash-path tests |
| **D3** | Reference captures 12 MP (JPEG/YUV/RAW) + timing + memory | Baselines + encode timings | Deterministic YUV fixtures for stats code |
| **D4** | 108 MP experiments + discriminator S1–S4 + crops | Verdicts with evidence | Synthetic upscale tests: a 3× nearest/bilinear upscale of a 12 MP fixture **must** be classified UPSCALED; a synthetic genuine remosaic fixture must be classified REAL |
| **D5** | Exposure sweep, stability loop, thermal, export bundle + manifest | Owner-ready APK + first evidence bundle | End-to-end dry run on an emulator for non-camera probes; on-device for the rest |

**Definition of done for the APK:** it installs on the owner's device, runs D-01…D-38 without
crashing the app, exports a validating bundle, and every capability-matrix "Unknown" row is either
answered or explicitly marked unanswerable with a reason.

## 10. Test strategy for the diagnostic app

- **Pure-logic tests** (JVM): JSON serialisation, report validation, verdict classifier on synthetic
  luma arrays (upscaled, genuine-like, zero-buffer, noise-only), stream-table parsing.
- **Fake-camera tests** (JVM): an interface around `CameraDevice`/`CameraCaptureSession` so timeouts,
  configure failures and provider restarts are testable without hardware.
- **On-device smoke test** (owner): run D-01…D-25 first; it is read-only and safe. Full-resolution
  probes require the owner's explicit opt-in and a tripod.
- **Golden evidence:** the first validated bundle becomes the reference for regression when the
  diagnostic is re-run after a MIUI update.

## 11. Owner runbook (what happens on the phone)

1. Copy `AETHER-Diagnose-<version>-debug.apk` to the phone; allow install from the file manager.
2. Grant camera permission; deny everything else (no other permissions are requested).
3. Tap **Run safe probes** (D-01…D-25). ~2 minutes. Nothing is written to the gallery.
4. Optional: put the phone on a tripod facing a printed test chart in good light, then tap
   **Run full-resolution experiments** (D-30…D-35, D-40…D-44). ~10 minutes.
5. Optional: run the stability loop (D-37) with the phone cool and charging.
6. Tap **Export bundle**, share the ZIP to Drive `AETHER/Hardware Diagnostics`.
7. Optional, if a laptop is available: run the three adb commands in
   [OWNER_ACTIONS.md](OWNER_ACTIONS.md#optional-adb-transcript-5-minutes) and add the text file to the
   bundle.

## 12. Risks specific to the diagnostic

| Risk | Mitigation |
|---|---|
| Vendor op mode crashes the camera provider, disturbing other apps | Probe runs only on explicit user action; watchdog; modes attempted once; results persisted before each attempt |
| 108 MP buffers exhaust memory | One reader with `maxImages = 1`, streaming stats, no full-frame Java copies in the diagnostic; peak-memory probe |
| Owner cannot reproduce a controlled scene | Provide a paper chart PDF and a simple "good light, tripod, no window flare" checklist; accept lab-quality variance and record it |
| Report mistaken for product testing | Every report carries `"purpose": "capability probe, not image quality benchmark"` |
| Firmware update invalidates results | Reports embed `Build.FINGERPRINT`; re-run required after any OTA |

---

## 13. Why this comes before the app

The camera app's whole design branches on four answers (matrix §9). Building UI first would mean
guessing those answers, and a guess here becomes either a fake 108 MP claim or a dead feature. The
diagnostic is small (≈2–3 kLOC), testable, safe, and it converts the project's assumptions into data.
