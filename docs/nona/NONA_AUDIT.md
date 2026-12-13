# Audit — Nona 108 MP camera for the Redmi Note 10 Pro Max

**Audit date:** 2026-12-13
**Repository:** https://github.com/AbhiramJayasankar/redmi-note-10-pro-max-108mp-camera
**Audited commit:** `d795d6b8d7f61cd9ad12196e633fed27e50e6457` (2026-11-04), 43 commits on `main`
**Licence:** MIT, "Copyright (c) 2026 Abhiram Jayasankar" (verified in `LICENSE`)
**Method:** full clone, source read of all 9 Java files and build scripts, comparison of its claims
against its own dump/log artefacts, and against Android platform documentation.

---

## 1. What the project is

A single-developer Android app (Java, no third-party libraries) that:

- opens camera ID `0` through Camera2 and configures a **12 000 × 9 000 YUV_420_888** output using a
  vendor session type (`0x80f3`) and a fixed-size consumer usage flag (`0x00100000`,
  `GRALLOC_USAGE_RENDERSCRIPT`) [C21, C];
- reads two vendor metadata tags to decide whether the HAL truly remosaiced the frame
  (`xiaomi.remosaic.detected`) and exposes the AE lux index (`com.qti.chi.statsaec.AecLux`) in the UI;
- saves JPEG, 12 MP DNG via `DngCreator`, a "3×" mode that keeps the centre 4 000 × 3 000 of a genuine
  108 MP frame, and refuses to save a fake 108 MP file (an upscaled capture is saved as 12 MP with a
  warning) [C19, C][C23, C];
- ships an adb-driven probe activity (`ProbeActivity`) used to sweep session types, streams, vendor
  tags and per-frame results, plus Python tooling in `tools/` for stacking, comparison and analysis
  [C19, C].

## 2. Licence and compliance

| Item | Finding |
|---|---|
| Licence | MIT, single copyright holder; permissive, compatible with our Apache-2.0 project **with attribution** if code is ever adapted |
| Redistribution | No binary blobs, no vendor SDK, no decompiled Xiaomi code in the repo — vendor constants are recorded as observed numeric values |
| Fonts | Newsreader (SIL OFL) with the OFL text included in `app/src/main/assets/fonts` — compliant |
| Signing | Release build is signed with the **public Android debug key** (`signingConfig = debug`) — convenient, but any such APK can be re-signed/forged by anyone. Not acceptable for AETHER distribution |
| Secrets | No keys or credentials found |
| Attribution | The README credits the font and disclaims affiliation with Xiaomi/Samsung/Qualcomm — reasonable |

**AETHER rule:** do not ship anything signed with a debug key. The owner must hold a private keystore
(see [../OWNER_ACTIONS.md](../OWNER_ACTIONS.md)).

## 3. Build and reproducibility

| Item | Value | Comment |
|---|---|---|
| Language | Java 17 source/target | No Kotlin, no AndroidX dependencies at all |
| AGP / Gradle | AGP 9.4.1 / Gradle 9.8.2 (wrapper included) | Wrapper JAR is committed, so the Gradle version is pinned |
| SDK | `compileSdk 36`, `minSdk 31`, `targetSdk 36` | Requires a recent SDK install |
| Dependencies | **None** beyond the Android framework | Strong reproducibility property |
| Tests | **None** (no unit, instrumentation, or golden-image tests; `results/test2`, `results/test5` are image folders, not tests) | Major gap |
| CI | **None** (no workflows directory) | Build not continuously verified |
| Release artefact | `Nona-1.0.0.apk` via GitHub Releases; no published SHA-256 or reproducible-build instructions in the repo | Cannot verify the released binary matches the source |
| Analysis tooling | Python scripts (`stack_yuv.py`, `compare_dng.py`, `align_raw.py`, `lux_fit.py`, …) committed without pinned environments | Method is inspectable; execution is not pinned |

**Reproducibility verdict:** *method* is highly reproducible (all constants, stream sizes, op modes and
tag names are in the source). *Results* are not independently reproducible without the same device,
and no artefact hashes or CI exist to prove the APK corresponds to the tag.

## 4. Code-level audit

### 4.1 Session construction (`CamController.java`)

- `OP_108 = 0x80f3` passed as `SessionConfiguration` session type — this is the central technique. In
  AOSP, `SESSION_REGULAR` is `0xffffffff`; other values are not part of the public contract. Passing a
  vendor constant works only because the Qualcomm CHI layer interprets it as an operating mode.
- Full-size reader: `ImageReader.newInstance(12000, 9000, YUV_420_888, 1, USAGE_CPU_READ_OFTEN | 0x00100000)`.
- Retry logic drops an auxiliary 4 000 × 3 000 stream if the first configuration attempt fails — a
  sensible concession to the stream-combination table.
- 12 MP path uses plain `ImageReader` with no usage flag; RAW path prefers `RAW_SENSOR` if a
  4 000 × 3 000 size exists, else `RAW10`.

**Assessment.** Correct in structure; the magic constants are undocumented vendor behaviour with no
detection or fallback other than "retry". AETHER should wrap this in a capability probe and a
non-vendor fallback.

### 4.2 Verifying "real 108 MP"

Two independent signals are used:

1. `xiaomi.remosaic.detected == 1` from the capture result;
2. `SENSOR_ROLLING_SHUTTER_SKEW > 60 ms` (`REAL_SKEW_NS = 60_000_000`) at save time, because the app
   observed ~125 ms in remosaiced frames and ~21 ms in binned frames [C21, C].

**Assessment.** This is the project's best engineering idea and its most reusable insight: a
*physical* corroboration of a vendor flag. It is still a heuristic on one unit — the skew value is a
HAL-reported constant that may be fixed per sensor mode and could be stale or wrong. AETHER will
combine it with an in-image statistic (noise autocorrelation) before labelling a file.

### 4.3 Memory handling — the main technical weakness

`Photos.copyYuv(Image)` copies an entire 12 000 × 9 000 frame into a single Java `byte[]` NV21 buffer:

```
Y  : 12 000 × 9 000            = 108 000 000 B
UV : 12 000 × 9 000 / 2        =  54 000 000 B
                                 ------------
                           total  162 000 000 B  ≈ 154.5 MiB
```

Then `new YuvImage(...).compressToJpeg(...)` wraps that array (additional native work, no large copy),
writes to a cache file, then copies to MediaStore. The manifest sets `android:largeHeap="true"`.

**Risks:**

- A single 154 MiB Java allocation on a 6 GB device with a typical large-heap limit is close to the
  cliff; a second concurrent frame guarantees OOM. The app limits `maxImages = 1` on the 108 MP reader,
  which mitigates but does not remove the risk.
- The full-frame copy is avoidable: JPEG can be encoded **row-strip by row-strip** directly from the
  `Image` planes with `libjpeg-turbo` and restart markers, with peak extra memory in the low megabytes.
- Converting to `Bitmap`/ARGB_8888 at this size (432 MB) is never attempted — correctly avoided.

**AETHER decision:** 108 MP is a *streaming* pipeline. See
[../MEMORY_PERFORMANCE_BUDGET.md](../MEMORY_PERFORMANCE_BUDGET.md) §3 and
[../decisions/0002-memory-bounded-jpeg.md](../decisions/0002-memory-bounded-jpeg.md).

### 4.4 Feature claims vs code

| README claim | Code evidence | Audit verdict |
|---|---|---|
| Real 108 MP when ISO ≤ 100 and AecLux ≤ 230 | `Frame.real` from `xiaomi.remosaic.detected`; thresholds surfaced in UI, not hard-coded in capture | Consistent; thresholds are empirical, UI-explained |
| "A 108MP shot that was not remosaiced is saved as a true 12MP picture" | `Photos.downscale3()` averages 3 × 3 blocks of the large frame | Consistent, and a genuinely honest behaviour |
| 3× = centre 4 000 × 3 000 of a real frame | `copyYuv(img, cx, cy, cw, ch)` crops while copying | Consistent; efficient (18 MB copy instead of 162 MB) |
| 12 MP RAW DNG | `DngCreator.writeImage` with `RAW_SENSOR`/`RAW10` | Consistent with API docs [C8] |
| Manual focus fixes in 108 MP mode | Focus re-sent after 12 preview frames (`armFocus`, `ensureManualFocus`) | Consistent with a real HAL quirk; undocumented elsewhere |
| "No root" | Only public Camera2 plus `Key<>` by name and session type hack | Consistent |
| 200× or super-resolution | Not claimed | Absent by design |

### 4.5 Probe design (`ProbeActivity.java`, `Vendor.java`)

`Vendor` reads/writes arbitrary metadata keys by name and type, and dumps
`xiaomi.scaler.availableStreamConfigurations`,
`org.codeaurora.qcamera3.quadra_cfa.availableStreamConfigurations`,
`org.codeaurora.qcamera3.quadra_cfa.qcfa_dimension` and
`org.quic.camera2.sensormode.info.SensorModeTable` [C21, C]. Stream specs are encoded in an
adb-extras mini-language (`priv:1440x1080:p,yuv:12000x9000:r`, `i:opmode=33011`).

**Assessment.** Reusable *concept* (declarative probe matrix, machine-readable output), not reusable
code (adb-intent driving, no structured result file, no schema). AETHER's diagnostic will use a JSON
schema with a validator and in-app export, so evidence survives without a host PC.

## 5. Evidence quality

Strengths:

- Negative results are published, including the ones that contradict the author's earlier hopes
  (the "correction" that all early 108 MP frames were upscaled; the empty RAW buffers).
- Multiple independent signals per claim (noise fingerprint, autocorrelation at lags 3 and 6, readout
  time, stock-app log, file size).
- Raw `dumpsys media.camera` artefacts and sample crops committed.
- Concrete, re-runnable command lines for every experiment.

Weaknesses:

- **One device, one firmware** (MIUI 14.0.1.0.TKFINXM, Android 13). No second unit, no second build.
- No automated tests, no CI, no hashes for released APKs.
- Some conclusions are inferred from one scene (e.g. "the stock app gives you an upscaled frame") and
  generalised in the README more strongly than the data supports.
- The AecLux model is fitted on 55 points in one room; the 230 threshold is exact for that tuning only.
- No measurement of encode time, memory, thermal behaviour, or stability over many captures.
- No attempt at the Android 12 maximum-resolution / remosaic-reprocessing capability path.
- Star count 0, forks 0 at audit time — no community replication to draw on.

## 6. What AETHER adopts

1. **The problem framing:** the file dimension is not the truth; per-frame vendor verdict + physical
   corroboration is.
2. **The measurement methods:** noise fingerprint / autocorrelation, readout-time comparison,
   100 % crop sheets, controlled lux sweeps.
3. **The honest-file principle:** if the frame was not remosaiced, save 12 MP, not a fake 108 MP.
4. **The 3× crop insight:** a genuine 108 MP frame's centre third is a true 3× (78 mm eq.) picture.
5. **Probe-by-matrix methodology**, reimplemented with a schema and validator.

## 7. What AETHER does not adopt

1. **Whole-frame Java copies** for 108 MP data (memory cliff).
2. **Unconditional vendor session types** (no probe, no fallback, no feature flag).
3. **Debug-key signing** for distributed APKs.
4. **Hard-coded remosaic thresholds** (230 / 100) across firmware versions.
5. **Any dependency on the vendor path for basic photography.** 12 MP must work on a stock, documented
   Camera2 path if every vendor tag disappears tomorrow.

## 8. Sources for this audit

- C19 — repository (commit `d795d6b`)
- C20 — `docs/RESEARCH.md` in the repository
- C21 — `app/src/main/java/dev/redmi108/CamController.java`, `Vendor.java`, `Photos.java`
- C22 — `research/dumpsys_media_camera.txt`, `dumpsys_stock_108mp.txt`, `dumpsys_stock_photo12.txt`,
  `dumpsys_stock_pro108_raw.txt`
- C23 — `README.md`, `CHANGELOG.md`

No Nona source code has been copied into AETHER. If any is adapted later, the MIT notice must be
reproduced in `NOTICE` and in the adapted file, per [NOTICE](../../NOTICE).
