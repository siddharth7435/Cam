# Test strategy and evidence rules

**Version:** 1.0 · 2026-12-13

---

## 1. Evidence rules (non-negotiable)

1. **No result without an artefact.** Every claim in a report links to a file path (in this repo or in
   Drive) and a SHA-256.
2. **Distributions, not anecdotes.** Report n, median, p95, and the scenario. "It felt fast" is not data.
3. **Device identity is part of the result.** Every measurement records `Build.FINGERPRINT`, MIUI
   version, app version, and the app's git commit.
4. **Negative results are kept.** A failed probe stays in the report; deleting an inconvenient result is
   a process violation.
5. **Synthetic before real.** Algorithms are validated against synthetic ground truth before being
   judged on photographs, so a bad result can be attributed.
6. **No cross-device borrowing.** A finding measured on another unit (grade C) is labelled as such and
   never presented as our measurement.

## 2. Test levels

| Level | Runs on | Tools | What it proves |
|---|---|---|---|
| L1 Unit | JVM | JUnit 4, coroutines-test | Pure logic: stream planner, state machine, verdict classifier, JSON, budget gate |
| L2 Reference equivalence | JVM | JUnit + binary fixtures | C++ kernel matches Kotlin reference within tolerance |
| L3 Fuzz/robustness | JVM + host | libFuzzer/AFL or property tests | Strip boundaries, odd strides, malformed metadata do not crash the encoder |
| L4 Component (Robolectric) | JVM | Robolectric | MediaStore/EXIF/DNG-writing logic without hardware |
| L5 Instrumented | Device | AndroidX Test, UiAutomator | Camera open/close, permission flows, real MediaStore writes, rotation |
| L6 Device probes | Device | AETHER Diagnose | Hardware capability truth (the capability matrix) |
| L7 Image quality | Device + host analysis | Python/NumPy tooling | MTF, noise, ghosting, colour accuracy |
| L8 Macrobenchmark | Device | androidx.benchmark | Startup, shutter latency, jank, encode throughput |
| L9 Soak/endurance | Device | Scripted capture loops | Stability over 100–500 captures, thermal, memory growth |

## 3. What each gate needs

| Gate | Minimum evidence |
|---|---|
| G0 | Document review by the owner; no unverified claims |
| G1 | Validated diagnostic bundle + filled capability matrix + classifier unit tests |
| G2 | 200-capture soak log; latency distribution; RSS; cold-start trace; DNG opened in a desktop raw editor |
| G3 | 100-capture stability log; 50-capture label audit (0 false positives); MTF comparison; encode distribution |
| G4 | Synthetic metric tables; hand-held A/B results; timing distribution; RAW output review |
| G5 | Blind A/B (≥20 comparisons); UI string audit; metadata audit |
| G6 | Release checklist, hash, reproducible-build log, 7-day trial summary |

## 4. Synthetic fixtures (the backbone)

We cannot get ground truth from the phone, so we manufacture it.

1. **Resolution chart:** generate a high-resolution chart (siemens star, slanted edges, text of varying
   sizes, colour patches) at 24 MP or larger; keep the lossless master.
2. **Degrade:** downsample with a known kernel to 12 MP; apply known sub-pixel shifts (simulate hand
   motion); add Poisson–Gaussian noise matching a measured ISO level; optionally add motion blur.
3. **Reconstruct:** run alignment + merge + SR.
4. **Score:** PSNR/SSIM/MTF50 against the master, plus visual 100 % crops.

Secondary fixture: a **synthetic 3× upscale** (nearest and bilinear) of a 12 MP image, used to prove the
verdict classifier catches upscaling, and a **synthetic remosaic-like** fixture (high-frequency detail
with decorrelated noise) used to prove it does not false-positive.

## 5. Image-quality metrics

| Metric | Definition | Use |
|---|---|---|
| MTF50 | Spatial frequency at 50 % contrast from a slanted edge (ISO 12233 method [C13]) | Real detail vs upscale; SR gain |
| Noise σ | Standard deviation of a high-pass filter on a flat patch | Night mode, denoise |
| Autocorrelation ρ(Δ) | Luma noise correlation at lag Δ | Upscale detection |
| Block residual | Energy at 1/3 Nyquist after 3× box downsample | Upscale detection |
| Ghosting index | Max absolute difference in a moving region vs reference frame | Merge quality |
| ΔE2000 | Colour difference on chart patches | HDR/WB/RAW pipeline |
| Halos | Overshoot energy around high-contrast edges | Sharpening discipline |

Tooling: a `tools/` Python package (NumPy + Pillow), unit-tested on synthetic images, so metrics are
trustworthy before they judge photographs.

## 6. Device test scenarios (owner-run, scripted)

| Scenario | Steps | Records |
|---|---|---|
| S1 Bright chart | Tripod, daylight/5500 K lamp, chart filling frame, 12 MP and 108 MP | MTF, verdict, readout |
| S2 Dim room | Same chart, lamp off, AE default | Verdict, ISO, AecLux, noise |
| S3 Borderline | Sweep exposure until verdict flips | Threshold curve for our unit |
| S4 Hand-held night | 10 shots of a static scene at 1/15 s | Ghosting, sharpness |
| S5 High contrast | Window/backlit scene | HDR recovery, halos |
| S6 Moving subject | Person walking, HDR/night | Ghosting index |
| S7 Endurance | 100 captures, mixed modes | Crashes, provider restarts, thermal, RSS drift |
| S8 Lifecycle | Rotate, background, take a call, split screen | Crash/black preview |
| S9 Storage | Fill storage to < 1 GB | Refusal behaviour, no corrupt files |
| S10 OTA re-run | After any firmware update | Full diagnostic bundle again |

## 7. Reproducibility

- Pin Gradle, AGP, Kotlin, NDK and JDK versions in the version catalog; commit the wrapper.
- Lock dependency versions; record resolved versions in CI output.
- Build with `--no-daemon` in CI; publish JDK/SDK versions with each APK.
- Publish SHA-256 for every APK in the GitHub Release and in `PROJECT_STATUS.md`.
- Document known non-determinism (e.g. signing timestamps) and how it was excluded.
- Every benchmark record includes the commit hash and device fingerprint; a benchmark without both is
  discarded.

## 8. CI plan (GitHub Actions)

```
on: [push, pull_request]
jobs:
  build:
    - setup JDK 17 + Android SDK (pinned)
    - ./gradlew --no-daemon assembleDebug testDebugUnitTest lintDebug
    - dependency + licence report
    - sha256sum app/build/outputs/apk/debug/*.apk
    - upload artefacts (logs, APK, hash)
  python:
    - python -m unittest discover tools/tests
```

Device tests are not in CI (no runner for the physical phone); they are executed by the owner and
their artefacts uploaded to Drive, with the commit hash recorded.

## 9. What "done" means for a test

A test is done when:

1. it fails for the right reason when the behaviour is broken (mutation check, at least once);
2. it is deterministic (no sleeps standing in for synchronisation; virtual time where possible);
3. it records enough context to reproduce (inputs, environment, seeds);
4. its artefact is retained according to §1.

## 10. Anti-patterns explicitly banned

- Screenshots as sole evidence of a metric.
- "Works on my run" without a log.
- Comparing 108 MP crops rendered by the Gallery app (see R-23: display enhancement).
- Reporting a best-case timing.
- Tuning thresholds until a single image passes.
- Declaring a gate passed in a commit message without the artefact path.
