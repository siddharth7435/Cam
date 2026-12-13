# ADR 0002 — Memory-bounded streaming JPEG; no OpenCV in the first release

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [../MEMORY_PERFORMANCE_BUDGET.md](../MEMORY_PERFORMANCE_BUDGET.md) §3, [../COMPUTATIONAL_PHOTOGRAPHY.md](../COMPUTATIONAL_PHOTOGRAPHY.md) §5

## Context

A 12 000 × 9 000 YUV_420_888 frame is **154.5 MiB**. The reference implementation copies it into a
single Java `byte[]` and calls `YuvImage.compressToJpeg` (see [../nona/NONA_AUDIT.md](../nona/NONA_AUDIT.md) §4.3).
That doubles resident memory for the frame, puts 154.5 MiB inside the Java heap, and makes a second
concurrent frame fatal. A 108 MP `Bitmap` would be 412 MiB and is not an option at all.

Separately, the computational features (translation alignment, tile merge, demosaic, guided filter)
need either a computer-vision library or our own kernels. OpenCV is Apache-2.0 from 4.5 [C11] but adds
a large native payload and a wide ABI surface for four operations we can write precisely.

## Decision

1. **Encode JPEG with libjpeg-turbo through a custom source manager** that pulls 16-row strips directly
   from the `Image` planes. No full-frame copy, no `Bitmap`, no Java array larger than 8 MiB in the
   capture path.
2. **Do not adopt OpenCV in the first release.** Implement translation alignment (phase correlation),
   tile merge, guided filter and Malvar–He–Cutler demosaic as small, tested C++ kernels. Re-evaluate at
   Phase 4 if rotation/parallax alignment becomes necessary.
3. `YuvImage` remains allowed **only** in the diagnostic APK and in unit-test fixtures.

## Consequences

**Positive**

- 108 MP peak memory ≈185 MiB instead of ≈340 MiB (Image + Java copy).
- Constant-memory encode independent of resolution (strip buffers are ~0.3 MiB).
- A small, auditable native surface with reference implementations for equivalence tests.
- APK stays small (no 15–20 MB vision library).

**Negative / accepted costs**

- We must write and test a JPEG source manager, including restart-marker handling and EXIF insertion.
- Our own alignment/merge code is narrower than OpenCV; exotic motions will need work.
- A bug in the native encoder can produce corrupt files — mitigated by decode-and-verify tests on a
  fixed corpus, and by keeping quality/size within bounds.

**Mitigations**

- Golden-image tests: encode fixture → decode with platform decoder → compare PSNR against reference.
- Fuzz the strip boundary conditions (last partial MCU row, odd strides, `pixelStride=2` vs `1`).
- Keep a Kotlin reference implementation of each kernel for tests only.

## Alternatives considered

1. **`YuvImage` for everything** — simple, but memory-hostile at 108 MP and cannot stream. Rejected for
   the shipping path.
2. **Android `MediaCodec`/`ImageEncoder` for JPEG** — no control over quality/restart markers, and no
   guarantee of memory behaviour. Rejected.
3. **OpenCV `imencode`** — adds the whole library for one function; same memory issue unless it streams
   (it does not, we would still need the copy). Rejected.
