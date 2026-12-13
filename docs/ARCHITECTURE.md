# AETHER Application Architecture

**Version:** 1.0 (proposed) · 2026-12-13 · **Status:** design for Phase 1+, not implemented
**Scope:** the still-photography application. Video and AI are out of scope (see
[ROADMAP.md](ROADMAP.md)).

---

## 1. Principles

1. **Photography first.** Shutter press to trustworthy file, with the shortest possible path.
2. **Honesty as an architecture property.** The pipeline knows whether a frame was genuinely
   remosaiced, and that knowledge travels with the image to the UI, the file metadata and the share
   sheet. No layer is allowed to "round up" a claim.
3. **One frame in flight.** No design may require holding two full-resolution frames. Buffers are
   budgeted, pooled and released deterministically.
4. **Fallback is a first-class path.** Every vendor-specific capability sits behind a probe and a
   ladder of documented fallbacks. If every vendor tag vanished, the app must still take 12 MP photos
   and DNGs through public Camera2.
5. **No network.** The app has no `INTERNET` permission. Computation is local. AI is absent by policy.
6. **Smooth is a budget, not an adjective.** UI-thread work is bounded; frame drops and jank are
   measured in CI-like on-device benchmark runs, not asserted.
7. **Testable seams.** Camera, clock, encoder and storage are interfaces so orchestration logic can be
   tested on the JVM without a phone.

## 2. Module layout

```
:app                    Compose UI, navigation, DI, permission flow, benchmark entry points
:camera-core            Camera2 engine: device/session lifecycle, stream planning, request building,
                        capture orchestration, state machine. No vendor constants.
:camera-vendor          Xiaomi/Qualcomm adapter: operating modes, vendor metadata keys, remosaic
                        verdict, feature probe + capability cache. Implements :camera-core SPI.
:imaging                Kotlin image logic: tone curves, statistics, verdict classifier, EXIF/XMP,
                        MediaStore writes, tiling orchestration.
:imaging-native         C++/NDK: streaming JPEG encoder, tile-based alignment/merge kernels,
                        YUV→RGB, resampling. Exposed through a narrow JNI surface.
:diagnostics            Probe engine shared with the AETHER Diagnose APK.
:benchmark              Macro/micro benchmarks (startup, shutter latency, encode time, jank).
```

Why modules: they enforce the dependency rule *UI → domain → camera-core ← camera-vendor*, keep the
vendor hack isolated and removable, and let `:imaging` be unit-tested without Android.

## 3. Layering

```
┌──────────────────────────────────────────────────────────────────────┐
│ :app — Compose UI                                                    │
│  Viewfinder (AndroidView → SurfaceView) · zoom ring · mode chips     │
│  exposure/focus controls · status strip · gallery peek · settings    │
└───────────────┬──────────────────────────────────────────────────────┘
                │ ViewModel intents / StateFlow<UiState>
┌───────────────▼──────────────────────────────────────────────────────┐
│ Capture orchestration (domain)                                        │
│  CaptureCoordinator: mode → plan → arm → capture → verify → encode    │
│  → commit → report. Owns the state machine and the memory budget.     │
└───────┬───────────────────────┬───────────────────────┬───────────────┘
        │                       │                       │
┌───────▼──────────┐  ┌─────────▼─────────┐  ┌──────────▼──────────────┐
│ :camera-core     │  │ :camera-vendor    │  │ :imaging / :imaging-    │
│ Camera2 engine   │◄─┤ Xiaomi adapter    │  │ native                  │
│ StreamPlanner    │  │ OpMode registry   │  │ Verdict, encode, stack  │
│ SessionFactory   │  │ VendorKey reader  │  │ Tile pipeline, EXIF     │
└───────┬──────────┘  └───────────────────┘  └──────────┬──────────────┘
        │                                               │
┌───────▼───────────────────────────────────────────────▼──────────────┐
│ Platform: CameraManager · ImageReader · MediaStore · SensorManager    │
└──────────────────────────────────────────────────────────────────────┘
```

## 4. Capture state machine

Every mode runs through one explicit machine. Illegal transitions are programming errors, not silent
fallbacks.

```
IDLE ──openCamera──▶ OPENING ──ok──▶ PREVIEW
  ▲                     │err           │ setMode(plan invalid)
  │                     ▼              ▼
  │                 ERROR ◀────── RECONFIGURING ──ok──▶ PREVIEW
  │                     ▲              │
  │                     │              │ shutter
  │                     │              ▼
  │                 ENCODE ◀── CAPTURING ──timeout──▶ ERROR
  │                     │  ok
  │                     ▼
  └──────────────────── COMMITTING ──▶ PREVIEW
```

Rules:

- `CAPTURING` has a hard timeout per mode (12 MP: 3 s; 108 MP: 8 s; burst: 30 s). Timeout ⇒ release
  buffers, surface a specific error, return to `PREVIEW`; never leave a half-written file.
- A camera provider death is a normal transition to `ERROR → OPENING` with backoff and a user-visible
  note, not a crash.
- Mode changes are serialised on a single camera thread. No two sessions are ever configured at once.

## 5. Stream planning and the fallback ladder

The planner is a pure function: `Mode + Capabilities + Constraints → StreamPlan | Unsupported(reason)`.
It is unit-testable without a camera.

| Mode | Preferred plan | Fallback 1 | Fallback 2 |
|---|---|---|---|
| 12 MP photo | PRIV preview + JPEG 4000×3000 | PRIV + YUV 4000×3000 → own encode | YUV only, no preview flicker (freeze frame) |
| 12 MP RAW | PRIV + RAW_SENSOR 4000×3000 + JPEG preview-size | PRIV + RAW (DNG only, no JPEG) | Unsupported |
| 108 MP (vendor) | PRIV 1440×1080 + YUV 12000×9000 (`usage = CPU_READ_OFTEN|0x00100000`), session type from registry | drop auxiliary 12 MP stream, single 108 MP reader | Unsupported → offer 12 MP + explain why |
| 108 MP (standards path, if probe passes) | PRIV + RAW_SENSOR (max-res map) via remosaic reprocessing | binned RAW + own remosaic? (research only) | falls back to vendor path |
| 3× crop | centre 4000×3000 of a verified-real 108 MP frame, cropped while copying | 12 MP crop upscaled, labelled | — |
| Night / HDR | PRIV + YUV 4000×3000 repeating ring (N frames) | fewer frames | single frame + tone map |
| Space Zoom | 12 MP crop (or real 108 MP crop) + SR/upscale, labelled by source | labelled upscale only | disabled at extreme levels if latency budget fails |

The planner also enforces **stream economics**: at most 3 outputs, at most one "heavy" (≥12 MP) output
at a time, and no RAW + 108 MP combination that the matrix says is unsupported.

## 6. The 108 MP path (vendor, guarded)

```
probe cache ──▶ is vendor full-size supported?
     │ yes                                  │ no
     ▼                                      ▼
configure session(opMode∈registry, PRIV, YUV 12000×9000)   offer 12 MP, explain limitation
     │
     ▼
stream frames → per-frame metadata: remosaic.detected, skew, ISO, AecLux, timestamps
     │
     ▼
verdict = classify(flag, skew p50, in-image signals)   ← :imaging
     │ REAL                            │ UPSCALED / AMBIGUOUS
     ▼                                 ▼
encode full 12000×9000 (streaming)   encode 4000×3000 (reconstruct true detail),
label REAL in UI + metadata          label UPSCALED, tell the user why and what to do
```

Key decisions:

- **Encoding is streaming.** The full YUV frame is never materialised in a Java array. A native source
  manager feeds libjpeg-turbo row strips from the `Image` planes; peak extra memory is a few MiB
  (see [MEMORY_PERFORMANCE_BUDGET.md](MEMORY_PERFORMANCE_BUDGET.md)).
- **Verification precedes saving.** The verdict is computed from metadata already available plus one
  cheap in-image statistic on a sampled subset of rows, so the label is decided before the file is
  named.
- **Metadata carries the truth.** EXIF `UserComment`/XMP contains `aether.capture=REAL|UPSCALED`,
  `aether.source=108MP_REMOSAIC|12MP_BINNED`, `aether.skewMs`, `aether.iso`, `aether.aecLux`,
  `aether.opMode`, `aether.appVersion`. A future AETHER or third-party tool can audit our files.
- **The UI never lies.** If the frame is upscaled, the app says "Saved 12 MP — the camera did not
  remosaic in this light" and offers the assist (underexpose to the measured threshold, or ask for
  more light).

## 7. Multi-frame computational pipeline (12 MP)

```
ring buffer (3 frames, YUV 4000×3000, pooled)  ← repeating request at fixed exposure
        │  shutter
        ▼
frame selection (sharpness, exposure validity)
        │
        ▼
global alignment (phase correlation on luma, downsample 1/4) → translation (+ rotation if needed)
        │
        ▼
tile merge (256×256 tiles, 32 px halo)
   · HDR: exposure fusion weighted by well-exposedness + local contrast
   · Night: alignment-robust temporal denoise + local tone map
   · SR: sub-pixel shift accumulation onto 2× grid (bounded)
        │
        ▼
tile-wise tone map / detail enhancement → single output buffer → encoder
```

Memory: tiles mean peak = tile buffers + one accumulator per worker, not N full frames. Two workers
maximum on this SoC (2 A76 cores); the A55s are left for encode and UI. Full analysis in
[COMPUTATIONAL_PHOTOGRAPHY.md](COMPUTATIONAL_PHOTOGRAPHY.md).

## 8. Threading model

| Thread | Owns | Never does |
|---|---|---|
| Main | Compose, input, state rendering | image work, file I/O, camera calls |
| `camera` HandlerThread | `CameraDevice`, sessions, requests, `CameraCaptureSession` callbacks | encoding, analysis |
| `image` HandlerThread | `ImageReader` callbacks: copy/stream to encoder job, release image promptly | long compute |
| `compute` pool (2 threads, fixed) | alignment/merge/tone map tiles | camera calls, file I/O |
| `io` (coroutines Dispatchers.IO) | MediaStore insert, EXIF, ZIP export | camera calls |

`Image` objects are closed on the `image` thread immediately after the required data is handed off;
a leak detector asserts zero open images at idle in debug builds.

## 9. Memory architecture

- **Buffer pool** for YUV 12 MP frames (≈18 MiB each), fixed capacity 3, `acquire(timeout)` with
  backpressure; capture is refused (with a message) rather than growing the pool.
- **Budget gate** before each capture: `requiredBytes(plan) ≤ availableBudget`, else pick a lower plan
  or refuse. Budget is derived at startup from `memoryClass`/`largeMemoryClass`, native heap
  behaviour and measured headroom (see memory doc).
- **No `Bitmap` for stills.** ARGB_8888 at 4000×3000 is 48 MiB and at 12000×9000 is 432 MiB; both are
  banned in the capture path. Thumbnails are decoded with bounds and subsampling.
- **Streaming encoder** (native) with row-strip source, restart markers, bounded internal buffers.
- **Trim handling:** `onTrimMemory` downgrades pool capacity and cancels speculative work; the app
  never holds a frame it does not need.

## 10. Storage and metadata

- MediaStore insert with `IS_PENDING=1`, write, publish. No direct file paths.
- Directory: `Pictures/AETHER/` (JPEG), `Pictures/AETHER/RAW/` (DNG).
- DNG via `DngCreator` from `RAW_SENSOR` [C8].
- Own sidecar JSON is **not** written next to photos (avoid clutter); the machine-readable record goes
  to app-private storage and is included in the optional "capture report" export.
- EXIF: standard tags plus the `aether.*` audit fields from §6.

## 11. UI architecture

- **Compose for chrome, `SurfaceView` for the viewfinder.** The preview surface must be a real
  surface owned by the camera, not a Compose-drawn texture; `AndroidView` wraps it. Compose state
  updates are throttled: exposure/ISO readouts at 5 Hz, not per frame.
- **Layout:** full-bleed viewfinder; mode chips (12 MP · 108 MP · 3× · RAW · Night · Zoom); a single
  vertical zoom ring with detents at 1×/3×/6× and a labelled free-scrub up to 200×; shutter centred;
  gallery peek left; flip right; a slim status strip that speaks only when it has something true to
  say ("ISO 100 · real 108 MP", "Upscaled — needs more light").
- **Truthful zoom UI:** the ring shows the *source* under the current magnification ("crop",
  "108 MP crop", "SR", "digital") and never claims optical zoom the phone does not have.
- **Performance:** baseline profile generated for the device; no allocation in draw paths; Compose
  recomposition scoped per control; jank measured with `gfxinfo`/FrameMetrics in `:benchmark`.
  Targets: cold start < 1.2 s, preview steady 30 fps, UI jank < 1 % of frames on a 120 Hz panel
  (to be validated, not assumed).
- **Accessibility:** minimum 48 dp targets, content descriptions, haptic shutter, one-handed reach,
  high-contrast mode for sunlight.

## 12. Error and degradation matrix

| Failure | Detection | User-visible behaviour | Data behaviour |
|---|---|---|---|
| Camera provider restart | `onDisconnected`/`onError`, watchdog | "Camera restarted" toast; auto-reopen | No partial file |
| 108 MP configure rejected | Configure callback error / timeout | Silently fall back to 12 MP with a one-time note | 12 MP file, correct label |
| Full-size capture times out | Per-mode timeout | "108 MP capture failed — try 12 MP" | Nothing written |
| RAW buffer empty | Zero-scan of buffer | "RAW unavailable in this mode" | No DNG written |
| Low storage | `StatFs` < 1 GB | Block capture, explain | Nothing written |
| Thermal throttle | `PowerManager.getCurrentThermalStatus` | Reduce burst length / disable 108 MP | Fewer frames |
| Low battery (<15 %) | `BatteryManager` | Disable long exposures/bursts | — |

## 13. Observability

- Local-only structured log ring (last 2 000 events) exportable from Settings.
- Per-capture timing record: configure, first frame, shutter, last frame, encode start/end, commit.
- No telemetry, no crash upload. The owner exports diagnostics when asked.

## 14. Testing seams

```kotlin
interface CameraSessionFactory { suspend fun open(id: String): SessionHandle }
interface FrameSource { suspend fun next(timeoutMs: Long): Frame }
interface Encoder { suspend fun encode(frame: Frame, q: Int, out: OutputStream): EncodeResult }
interface Clock { fun nowNs(): Long }
interface CapabilityStore { fun get(key: CapabilityKey): Capability }
```

With these five interfaces, the coordinator, planner, verdict classifier, encoder orchestration and
error paths are all JVM-testable. Instrumented tests cover the real Camera2 binding and MediaStore.

## 15. Build and release

- Gradle Kotlin DSL, version catalog, JDK 17, `compileSdk` matching the device generation, `minSdk 31`
  (needed for the API-31 capability and session APIs we may use).
- Two flavours: `diagnose` (probe APK) and `app`.
- CI on GitHub Actions: assemble + unit tests + lint + size report; artefacts retained with hashes.
- Signing: debug for internal; **release keystore held by the owner**, injected via environment, never
  committed. See [OWNER_ACTIONS.md](OWNER_ACTIONS.md).
- Reproducibility: pinned Gradle/AGP, dependency lockfile, `--no-daemon`, recorded JDK/SDK versions,
  and a SHA-256 for every published APK.

## 16. Deliberately excluded from this architecture

- Video recording, EIS, audio (Phase 7).
- Any model inference, generative fill, semantic segmentation (policy).
- Cloud sync, accounts, telemetry.
- Root, Magisk modules, bootloader unlock, vendor property writes.
- Multi-device abstraction layers that would obscure the one device we validate.
