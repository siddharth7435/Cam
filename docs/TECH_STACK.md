# Technology stack: comparison and justification

**Version:** 1.0 · 2026-12-13 · **Status:** decisions proposed; ADRs in [decisions/](decisions/)

Rule used throughout: **a dependency must be justified by a capability we cannot reasonably build, or
a correctness/safety property we cannot reasonably guarantee.** Everything else is written, not
imported.

---

## 1. Language: Kotlin

| Option | Pros | Cons | Verdict |
|---|---|---|---|
| **Kotlin** | Coroutines/Flow for camera orchestration; null-safety; concise Compose; first-class Android support; good JNI ergonomics | Slightly larger runtime than Java; some low-level tricks need care | **Chosen** |
| Java | Zero runtime additions; matches the reference project; very predictable | Verbose concurrency, no structured cancellation; Compose interop weaker | Rejected (used only where Kotlin costs something real) |
| C++ everywhere | Max control of memory/timing | UI and camera API glue would be painful; NDK for UI is a dead end | Rejected except for kernels (see §4) |
| Flutter / React Native | Cross-platform | Not relevant for one device; camera plugins cannot express vendor session types or buffer usage flags | Rejected |

**Concurrency model:** structured coroutines on `Dispatchers.Default`/`IO` for orchestration;
dedicated `HandlerThread` for Camera2 callbacks (the API is callback-based and expects one); no
`GlobalScope`, no unmanaged threads.

## 2. Camera API: Camera2 (not CameraX, not a vendor SDK)

| Option | Pros | Cons | Verdict |
|---|---|---|---|
| **Camera2** | Only public API that exposes `SessionConfiguration` session type, `OutputConfiguration`, `HardwareBuffer` usage flags, per-request vendor keys read/written by name, physical camera streams, RAW and DNG | Verbose; every device quirk is yours; guaranteed combinations must be planned | **Chosen** |
| CameraX | Simple, lifecycle-aware, good defaults | Abstracted session/stream layer; cannot set vendor session types or consumer usage flags; cannot express the 12 000 × 9 000 vendor path; limited physical-camera control | Rejected for capture; its guidance to prefer CameraX "unless your app requires specific low-level features" describes exactly our case [C7] |
| Vendor camera SDK (MIUI) | Would expose the stock pipeline | Not public, not licensed for third-party use, would tie us to one firmware and break the "no vendor privilege" rule | Rejected |
| `MediaRecorder` / `MediaCodec` | Video | Out of scope for this phase | Deferred |

**Consequence:** AETHER implements a small, well-tested Camera2 engine (`:camera-core`) with an
explicit capability model, rather than sprinkling camera calls through the UI.

## 3. UI: Jetpack Compose for chrome + `SurfaceView` for preview

| Option | Pros | Cons | Verdict |
|---|---|---|---|
| **Compose (chrome) + SurfaceView (preview)** | Declarative state for controls; easy theming/animation; preview stays a real camera surface with zero-copy path | Two rendering worlds to keep in sync; recomposition discipline required | **Chosen** |
| Views + XML everywhere | Mature, predictable, no Compose runtime | Slower to build a premium UI; manual state plumbing | Rejected |
| Compose for preview too (TextureView/CameraX preview) | Simpler code | Extra GPU copy per frame, latency, more power, worse for a 30 fps viewfinder on this SoC | Rejected |
| Custom OpenGL engine | Max control | Huge effort, no benefit at this stage | Deferred (could return for GPU preview effects) |

**Performance rules:** preview surface is never recreated on recomposition; camera readouts are
sampled at ≤5 Hz; no allocation in draw paths; baseline profile shipped; macrobenchmark gates in
Phase 2.

## 4. Native code: NDK/C++ for kernels only

| Option | Pros | Cons | Verdict |
|---|---|---|---|
| **C++ (NDK) for encode/merge/demosaic** | Deterministic memory, SIMD (NEON), no GC pauses, streaming JPEG possible | Build complexity, JNI surface to maintain, harder debugging | **Chosen for the hot path** |
| Kotlin/Java only | Simplest | A 154 MiB `byte[]` copy and GC pressure; `YuvImage` encode cannot stream; no practical SIMD | Rejected for 108 MP and merging |
| RenderScript | Was the "easy" parallel path | **Deprecated since Android 12**, AGP support being removed [C9] | Rejected outright |
| GPU via Vulkan/GLES `RenderEffect` | Fast filters | Driver variability on Adreno 618, no compute shader portability guarantees, power cost; complexity for little gain at 12 MP | Deferred |

**JNI surface (planned, deliberately tiny):**

```cpp
// All calls are synchronous, allocation-free after init, and take caller-owned buffers.
int  aether_jpeg_encode_yuv(const AetherYuvFrame* frame, const char* path, int quality);
int  aether_align_translation(const uint8_t* ref, const uint8_t* cur, int w, int h,
                             int* dx_q4, int* dy_q4, float* confidence);
int  aether_merge_tile(const AetherFrameRef* frames, int count, AetherTile* out);
int  aether_demosaic_raw10(const uint16_t* raw, int w, int h, const AetherCcm* ccm,
                           uint8_t* rgb_out);
```

Each function is unit-tested on the JVM side through a thin wrapper with fixed fixtures, and has a
pure-Kotlin reference implementation used in tests for equivalence.

## 5. Image and encoding libraries

| Need | Option | Licence | Verdict |
|---|---|---|---|
| JPEG encode with bounded memory | **libjpeg-turbo** (custom source manager) | IJG/BSD/zlib | **Chosen** |
| Baseline JPEG now (diagnostic only) | `android.graphics.YuvImage` | Platform | Allowed in the diagnostic app; not in the shipping capture path |
| YUV conversion/scale | **libyuv** | BSD-3 | Chosen if needed; may be replaced by our own NEON kernels |
| Alignment/merge primitives | **OpenCV 4.5+** | Apache-2.0 [C11] | **Conditional**: use only if a subset build keeps the APK sane; otherwise implement translation alignment + tiles ourselves (small, testable, no 15–20 MB payload) |
| Demosaic | own implementation (Malvar–He–Cutler) | ours | Chosen |
| DNG writing | `android.hardware.camera2.DngCreator` | Platform [C8] | Chosen |
| Colour management | Platform `ColorSpace` + our matrices | Platform | Chosen |
| HEIF still | Platform `HeifWriter` (video/frames) | Platform | Deferred; JPEG first |

**OpenCV decision (ADR-0002):** start **without** OpenCV. The operations we need first (translation
alignment by phase correlation, tile merge, guided filter, demosaic) are each a few hundred lines of
NEON-friendly C++ with unit tests. Adding OpenCV later is easy; removing it from an APK that already
depends on it is not. Re-evaluate at Phase 4 if rotation/parallax alignment becomes necessary.

## 6. Serialisation and data

| Need | Choice | Why |
|---|---|---|
| Diagnostic report JSON | `kotlinx.serialization` | Compile-time, no reflection, schema-stable, tiny; avoids `org.json` string building |
| Validator | Python 3 stdlib script + unit tests | Runs anywhere, no dependency; validates the same schema the app emits |
| Settings | `DataStore` (Preferences) | Async, no ANR, no SharedPreferences footguns |
| Photo metadata | Platform `ExifInterface` + XMP via `ExifInterface` | Standard, no dependency |
| Logging | ring buffer in memory + file on export | Local only, no analytics |

## 7. Testing

| Level | Tool | Scope |
|---|---|---|
| Unit (JVM) | JUnit 4 + Truth/Kotlin assertions + `kotlinx-coroutines-test` | Stream planner, coordinator state machine, verdict classifier, JSON model, budget gate |
| Reference-kernel equivalence | JUnit + fixed binary fixtures | Kotlin reference vs C++ implementation of demosaic/merge |
| Robolectric | Robolectric | MediaStore/EXIF logic without a device |
| Instrumented | AndroidX Test + `UiAutomator` | Camera open/close, permissions, MediaStore writes |
| Benchmark | `androidx.benchmark` (macrobenchmark) | Startup, shutter latency, jank |
| Diagnostics validator | Python `unittest` | Report schema and internal consistency |

Rationale for JUnit 4 over JUnit 5: the Android tooling path is still JUnit 4-centric; the difference
does not buy us anything here.

## 8. Build and CI

| Item | Choice | Notes |
|---|---|---|
| Build | Gradle (Kotlin DSL) + AGP, version catalog | Pinned versions; wrapper committed |
| JDK | 17 | Matches AGP requirement |
| SDK | `compileSdk` current stable; `minSdk 31` | API 31 is required for the maximum-resolution/remosaic capability path we may use |
| CI | GitHub Actions | `assembleDebug`, unit tests, lint, dependency/licence report, artefact SHA-256 |
| Release | Signed with owner-held keystore | Debug key never distributed |
| Reproducibility | pinned toolchain, locked dependencies, recorded environment, published hashes | See [TEST_STRATEGY.md](TEST_STRATEGY.md) |

## 9. Explicitly rejected dependencies

| Dependency | Why rejected |
|---|---|
| Any ML runtime (TFLite, ONNX, NNAPI wrappers) | AI is out of scope by product policy; adds size, latency and a new failure mode |
| CameraX | Cannot express the vendor session path we need |
| RenderScript | Deprecated [C9] |
| Glide/Picasso/Coil for the capture path | Unnecessary; gallery peek uses platform thumbnails |
| Firebase / Crashlytics / any telemetry SDK | No network policy; privacy |
| Cloud AI APIs | Excluded by product policy |
| ExoPlayer/media3 | Video phase |
| Third-party camera "tuning" blobs | Licensing/legality; we do not ship vendor binaries |

## 10. Risk-weighted summary

The stack is deliberately small: Kotlin + Compose + Camera2 + ~3 native libraries. The two genuine
technical bets are (a) Camera2's undocumented vendor session path still working on the owner's
firmware, and (b) our ability to write a streaming JPEG encoder and merge kernels that are fast enough
on two A76 cores. Both are measurable early (diagnostic APK, Phase 2 benchmarks) and both have
documented fallbacks ([ARCHITECTURE.md](ARCHITECTURE.md) §5).
