# Memory and performance budget — 6 GB device

**Version:** 1.0 · 2026-12-13 · **Status:** design budget. **All timings below are estimates and are
labelled as such; nothing here has been measured on the target device.**

The goal is not "fit in RAM". The goal is that no capture path can *fail* because of memory, and that
the UI never stalls behind image work.

---

## 1. Arithmetic first

Units: 1 MiB = 1 048 576 B. Sizes are per frame unless stated.

| Buffer | Formula | Bytes | MiB |
|---|---|---|---|
| YUV_420_888, 4000×3000 (12 MP) | W·H + 2·(W/2·H/2) | 18 000 000 | 17.2 |
| YUV_420_888, 12000×9000 (108 MP) | W·H + 2·(W/2·H/2) | 162 000 000 | 154.5 |
| RAW10, 4000×3000 | W·H·10/8 | 15 000 000 | 14.3 |
| RAW16, 4000×3000 | W·H·2 | 24 000 000 | 22.9 |
| RAW10, 12000×9000 (if ever possible) | W·H·10/8 | 135 000 000 | 128.7 |
| RAW16, 12000×9000 | W·H·2 | 216 000 000 | 206.0 |
| ARGB_8888 bitmap, 4000×3000 | W·H·4 | 48 000 000 | 45.8 |
| ARGB_8888 bitmap, 12000×9000 | W·H·4 | 432 000 000 | 412.0 |
| float32 accumulator, 4000×3000 | W·H·4 | 48 000 000 | 45.8 |
| float16 accumulator, 4000×3000 | W·H·2 | 24 000 000 | 22.9 |

Two facts follow directly:

1. **A single 108 MP YUV buffer is 154.5 MiB.** Two of them (double buffering, or a preview + still
   pair) is 309 MiB, which is more than most apps' entire heap. Hence `maxImages = 1` and a
   single-frame-in-flight rule.
2. **A 108 MP ARGB bitmap is 412 MiB.** Any design that goes through `Bitmap` at full resolution is
   disqualified before it is written.

> Note: the graphics allocator's buffers are not Java heap, but they are charged to the process RSS.
> `android:largeHeap` [C10] raises the *Java* heap ceiling; it does not create RAM. AETHER will not use
> `largeHeap` as a design assumption; it will query the real limits (`D-02`) and adapt.

## 2. Measured limits we must obtain (probe D-02)

| Value | Why it matters | If small | If large |
|---|---|---|---|
| `ActivityManager.memoryClass` | Java heap ceiling | Cap pool at 2 frames | Keep 3 |
| `ActivityManager.largeMemoryClass` | Ceiling with `largeHeap` | Do not enable | Optional for diagnostics |
| `Runtime.maxMemory()` | Effective ceiling | Budget = 60 % of it | Budget = 300 MiB hard cap |
| `Debug.getNativeHeapAllocatedSize` growth | Native leak detection | Investigate | — |
| `VmHWM` from `/proc/self/status` (if readable) | True peak RSS | — | Used in report |

Design rule: **budget = min(300 MiB, 0.5 × maxMemory-if-Java-only)** with a separate native cap of
200 MiB, and the sum of both never exceeding 350 MiB.

## 3. 108 MP capture path (streaming)

```
ImageReader(12000×9000, YUV_420_888, maxImages=1, usage=CPU_READ_OFTEN|0x00100000)
        │  one Image (≈154.5 MiB, graphics allocator)
        ▼
Native strip encoder (libjpeg-turbo)
   · source manager pulls 16-row strips directly from the three planes (no full copy)
   · YCbCr 4:2:0, restart markers every 16 MCU rows
   · internal buffers ≈ 16 rows × stride × 1.5 ≈ 0.3 MiB + DCT/huffman tables
        │
        ▼
FileOutputStream → cache file → EXIF/XMP → MediaStore commit
   · staging file ≈ 8–25 MiB (scene dependent; unmeasured)
```

**Peak RSS (design):** 154.5 (Image) + ~2 (encoder) + ~25 (file cache/page cache, reclaimable) + 3
(preview) ≈ **185 MiB**, with a hard ceiling of 300 MiB enforced by the budget gate.

**Contrast with the audited approach:** copying the frame into a Java `byte[162_000_000]` adds another
154.5 MiB *inside the Java heap*, on top of the Image, for zero functional benefit. That is the single
most important memory difference between AETHER and the reference project
(see [nona/NONA_AUDIT.md](nona/NONA_AUDIT.md) §4.3).

**Rules:**

- Exactly one 108 MP reader, `maxImages = 1`.
- No preview-sized auxiliary stream in the 108 MP session unless the stream matrix proves it is free
  (each extra surface costs memory and may cost a stream slot).
- The `Image` is closed as soon as the encoder has consumed its last row; the encoder holds no
  reference to it afterwards.
- If the budget gate fails, the capture is refused with an explanation, not attempted with a smaller
  heap.

## 4. 12 MP photo path

| Component | MiB |
|---|---|
| Pool: 3 × YUV 12 MP | 51.5 |
| Encoder strip buffers | 2.0 |
| JPEG staging | 3–6 |
| Thumbnail + UI decode | 2.0 |
| **Peak** | **≈ 60 MiB** |

Comfortable. This is the mode that must never fail.

## 5. 12 MP RAW path

| Component | MiB |
|---|---|
| RAW_SENSOR 4000×3000 | 14.3 (or 22.9 for RAW16) |
| Preview YUV 1440×1080 | 2.2 |
| DNG writer + thumbnail | 2.0 |
| **Peak** | **≈ 20 MiB** |

`DngCreator.writeImage` streams; no extra full copy is required [C8].

## 6. Multi-frame (night / HDR / SR) at 12 MP

Frame budget with a fixed pool of **P** frames and **W** compute workers:

| N frames captured | Pool P | Accumulator | Working set (tiles) | Peak MiB |
|---|---|---|---|---|
| 4 | 4 | 1 × float32 (45.8) | 2 × 2 | 4×17.2 + 45.8 + 4 ≈ **118** |
| 6 | 4 (recycled) | 1 × float32 | 2 × 2 | 4×17.2 + 45.8 + 4 ≈ **118** |
| 8 | 4 (recycled) | 1 × float32 | 2 × 2 | same ≈ **118** |

Key trick: **capture count is decoupled from resident memory.** Frames are merged into the accumulator
as they arrive; only the pool size bounds memory. More frames cost *time*, not RAM. This is what makes
hand-held night mode possible on 6 GB.

Constraint: with only ~2 fast cores, 8 frames is a *time* decision (≈ 8 × exposure + merge), not a
memory decision.

## 7. Concurrency limits (hard)

| Resource | Limit | Enforcement |
|---|---|---|
| Heavy streams (≥12 MP) per session | 1 | Stream planner rejects plans with 2 |
| Sessions configured simultaneously | 1 | Coordinator serialises on camera thread |
| Open `Image` objects | ≤ 2 (one capture + one preview) | Debug assertion at idle = 0 |
| Compute workers | 2 | Fixed pool, bounded queue, drop-newest policy |
| Encoder instances | 1 | Single-threaded encoder queue |
| 108 MP + burst concurrently | forbidden | State machine |
| Java allocations > 8 MiB | forbidden in capture path | Lint rule + code review checklist |
| Bitmaps ≥ 12 MP in capture path | forbidden | Lint rule |

## 8. Timing budget (estimates — must be replaced by measurements)

| Operation | Estimate | Basis | Gate (proposed) |
|---|---|---|---|
| Camera open → first preview frame | 300–900 ms | typical Camera2 behaviour | < 1.5 s |
| 12 MP JPEG shutter → file visible | 250–600 ms | encode ≈ 0.1–0.25 s + I/O | < 800 ms (p50) |
| 108 MP capture (sensor) | 125–250 ms | remosaic readout ≈125 ms reported [C21, C] | recorded |
| 108 MP encode (q95, streaming) | 1.5–3.5 s | ~40–80 MP/s on 2 A76 cores, **estimated** | < 4 s (p50) |
| 6-frame 12 MP night merge | 1.5–3 s | ~0.2 s/frame memory-bound merge, **estimated** | < 5 s |
| Alignment (phase correlation, 1/4 scale) | 20–50 ms/frame | FFT on 1000×750 | < 80 ms/frame |
| Cold app start → interactive | 0.8–1.2 s | Compose + camera init | < 1.5 s |
| Preview steady-state | 30 fps | camera + Compose | no frame drops > 2 % |

Every row above must be replaced with a measured distribution (p50/p95) from `:benchmark` before the
corresponding phase gate can pass. **A number in this table is not a result.**

## 9. Why `RenderScript` and `Bitmap` are not part of this design

- RenderScript is deprecated from Android 12 and support is being removed from the Android Gradle
  plugin [C9]. Using it would start the project on a dead API.
- `Bitmap`/`Canvas` scale operations materialise 4 bytes per pixel. At 108 MP that is 412 MiB, and at
  12 MP it is 45.8 MiB of pure overhead for operations that a tiled native kernel does in place.

## 10. Thermal and endurance considerations

- 108 MP uses a 5 fps sensor mode (reported) [C20, C]; each capture is a burst of sensor activity plus
  seconds of CPU encoding. Sustained 108 MP capture will heat the SoC.
- Policy (to be validated with probe D-38): if thermal status ≥ `MODERATE`, warn; ≥ `SEVERE`, disable
  108 MP and long bursts until cool. Never silently produce lower-quality files without telling the user.
- Battery floor: refuse long exposures and big bursts below 15 %.

## 11. What we will measure, and where it is recorded

| Metric | Tool | Recorded in |
|---|---|---|
| Peak RSS per mode | `Debug.getNativeHeapAllocatedSize`, `VmHWM` | diagnostic bundle + benchmark report |
| Encode throughput (MP/s) | `:benchmark` | Testing and Benchmarks in Drive |
| Shutter-to-save distribution | instrumentation | same |
| Jank (frame overrun %) | `FrameMetrics`/`gfxinfo` | same |
| Thermal status over 100 captures | diagnostic D-37/D-38 | same |
| Crash/restart count | diagnostic | same |

Until those rows exist in a dated report, the corresponding gate is **open**.
