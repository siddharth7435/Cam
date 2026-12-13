# AETHER Research Report — 108 MP capture on the Redmi Note 10 Pro Max

**Version:** 1.0 · **Date:** 2026-12-13 · **Status:** research complete for Phase 0; device verification pending
**Author:** AETHER founding engineering team (autonomous)
**Companions:** [CITATIONS.md](CITATIONS.md) · [HARDWARE_CAPABILITY_MATRIX.md](HARDWARE_CAPABILITY_MATRIX.md) · [nona/NONA_AUDIT.md](nona/NONA_AUDIT.md) · [DIAGNOSTIC_APP_SPEC.md](DIAGNOSTIC_APP_SPEC.md)

---

## 0. Executive summary

1. The phone has a **real 108 MP sensor** — Samsung ISOCELL HM2, 12 000 × 9 000, 0.7 µm, 1/1.52",
   Nonacell (3 × 3 same-colour groups) [C12, A][C15, B]. That part is not in doubt.
2. The sensor is read in a **binned 12 MP mode** by default, where each 3 × 3 group behaves as one
   2.1 µm pixel [C12, A]. Producing a true 108 MP image requires a **remosaic** step that rebuilds a
   regular Bayer pattern from the 3 × 3 groups, consuming roughly 9× the pixel data.
3. Remosaicing is performed **inside the vendor camera stack**, not by the app. On the published
   evidence for this model, a third-party app can reach the full-size *output* only through
   undocumented vendor session types, and the HAL decides **per frame** whether to actually remosaic
   or to simply upscale the 12 MP frame [C20, C][C21, C].
4. The published gate for real remosaicing on the tested unit is unusually specific: **ISO ≤ 100,
   `com.qti.chi.statsaec.AecLux` ≤ 230, torch off** [C23, C]. This is a vendor heuristic, not an
   Android API, and it is not guaranteed on our firmware. It must be re-measured on the owner's device.
5. **Full-resolution RAW is very likely unavailable** to third-party apps on this firmware: the
   12 000 × 9 000 session returns unwritten RAW buffers, and the largest usable RAW is 4 000 × 3 000
   [C20, C]. That finding is external (grade C) and is a **top-priority verification item**.
6. A standards-based path exists that the audited project did **not** fully explore: Android 12's
   `REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR` and
   `REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING` with `SENSOR_INFO_BINNING_FACTOR`, which
   lets a device expose a *regular-Bayer* RAW at maximum resolution by reprocessing the binned RAW
   [C4, A][C5, A]. On a device that advertises these, 108 MP could be produced from RAW by us, with
   no vendor session hacks. AETHER's diagnostic must test this first, because it would change the
   architecture.
7. The Snapdragon 732G / Spectra 350 envelope is **single-frame at 192 MP, multi-frame only up to
   48 MP** [C1, A]. Therefore 108 MP capture is intrinsically single-shot on this SoC: there is no
   vendor multi-frame noise reduction at 108 MP, and AETHER cannot invent one. Multi-frame
   computational work must target **12 MP**, where the ISP and memory budget allow it.
8. **Optical reality limit.** With f/1.9 and 0.55 µm light, the diffraction spot is ≈ 2.55 µm across
   — about 3.6 times the 0.7 µm pixel pitch. The 108 MP array therefore oversamples the lens. A
   3× centre crop of a genuine 108 MP frame (4 000 × 3 000, ≈78 mm equivalent) is real optical detail;
   beyond roughly that, "zoom" is interpolation or computational super-resolution, and at 200× it is
   magnification of an information-poor crop. AETHER will label zoom modes accordingly.
9. The audited Nona project is **MIT-licensed, reproducible in method, and unusually well documented**
   [C19, C][C20, C][C23, C], but its results come from **one unit, one firmware branch**, with no
   automated tests, no CI and no independent replication. AETHER treats it as a hypothesis source.
10. The correct next step is **not** a camera app. It is a **diagnostic APK** that dumps the real
    capability matrix of the owner's device and settles items 3, 5, 6 and 10 with evidence.

---

## 1. Method and evidence rules

**Question.** Can a normal, unrooted, sideloaded Android app on this exact model capture a genuine
108 MP still — and if so, under what conditions, with what quality, with what evidence that it is
genuine, and at what memory cost?

**Approach.**

1. Read the platform contract first (AOSP HAL, Camera2 metadata, stream guarantees) so that vendor
   behaviour can be described as *deviation from a specification* rather than folklore.
2. Read the silicon and sensor documents to establish hard limits (resolution, frame rate, ISP
   concurrency, pixel physics).
3. Audit the only public project that claims results on this model, at the code level, and separate
   its *measurements* from its *interpretations*.
4. Convert every uncertainty into a probe that the diagnostic APK can run on the owner's phone.

**Evidence grades** (see [CITATIONS.md](CITATIONS.md)): A authoritative, B reputable secondary,
C external device evidence, D informal. **No grade C or D statement is treated as a product
requirement.** Items marked **Inference** are ours and state their falsifier.

**What this report does not claim.** It does not claim that any capture path works on the owner's
unit. It does not report benchmark numbers that were not measured. Every number below is either
quoted from a source, or arithmetic whose inputs are shown.

---

## 2. Device identity and firmware

| Property | Value | Confidence |
|---|---|---|
| Market name | Redmi Note 10 Pro Max (India) | B [C14] |
| Model | M2101K6I | B [C14] |
| Codename | `sweetin` (India branch of `sweet`) | D [C17] |
| SoC | Qualcomm SM7150-AC Snapdragon 732G, 8 nm | A [C1] |
| CPU | 2× Kryo 470 Gold (up to 2.3 GHz) + 6× Kryo 470 Silver (1.8 GHz) | A [C1] |
| GPU / DSP | Adreno 618 / Hexagon 688 | A [C1] |
| RAM / storage | 6 GB LPDDR4X / 128 GB UFS 2.2 | B [C14] |
| Display | 6.67" AMOLED 1080 × 2400, 120 Hz | B [C14] |
| Main camera | 108 MP HM2, f/1.9, 26 mm eq., 1/1.52", 0.7 µm, PDAF (Super-PD) | A [C12], B [C14][C15] |
| Other rear | 8 MP f/2.2 118° ultrawide; 5 MP macro; 2 MP depth | B [C14][C16] |
| Front | 16 MP | B [C14] |
| Shipped OS | Android 11 / MIUI 12 | B [C14] |
| Last official branch (reported) | MIUI 14 / Android 13 (V14.0.x.TKF…) | D [C17] |
| Bootloader / root | **locked, not required by AETHER** | Project rule |

**Firmware is a variable, not a constant.** The audited external evidence was gathered on
MIUI 14.0.1.0.TKFINXM / Android 13, locked bootloader [C20, C]. Vendor metadata, the cameraserver
allowlist and the remosaic heuristic can differ between builds and regions. The owner's build string,
security patch and camera HAL version must be recorded verbatim by the diagnostic APK before any
vendor finding is applied.

---

## 3. The sensor: why "108 MP" is often not 108 MP

### 3.1 Physical structure

The HM2 has 12 000 × 9 000 pixels of 0.7 µm [C12, A]. Its colour filter is a **Nonacell** layout: each
3 × 3 group of nine same-colour pixels sits under one microlens, so a group behaves as a 2.1 µm
pixel [C12, A][C15, B]. Consequences:

- **Binned readout (12 MP):** read 4 000 × 3 000 group values. High sensitivity, low read noise,
  fast readout. This is the sane default and what almost every photo uses.
- **Full readout (108 MP):** read all 108 M values, then **remosaic** — infer a standard Bayer
  pattern (2 × 2 RGGB) from the 3 × 3 groups by cross-colour interpolation. The result has genuine
  fine detail only where the *scene* provides it and the *lens* can deliver it.

### 3.2 Why remosaicing is expensive

Remosaicing is a dense, high-bandwidth, noise-amplifying operation. Nona's readout measurement is a
useful handle: rolling-shutter skew stays at ≈20.8 ms for 12 MP frames but rises to ≈125 ms in
genuine 108 MP frames [C20, C][C21, C]. A 12 000 × 9 000 frame also implies roughly 162 MB of YUV
per frame in the app [computed, §4 of MEMORY_PERFORMANCE_BUDGET], versus 18 MB for 12 MP. The vendor
therefore gates it on light level, and the gate is what the app cannot see directly.

### 3.3 What "remosaic" does and does not buy you

- It buys **real spatial samples** at 0.7 µm pitch, which is what allows aggressive cropping.
- It does not beat **diffraction**: at f/1.9, the Airy diameter is ≈ 2.44 × 0.55 µm × 1.9 ≈ 2.55 µm.
  A 0.7 µm pixel grid samples that spot with ≈3.6 pixels across. So an ideal 108 MP frame carries
  roughly (2.55/0.7)² ≈ 13× more pixels than the optics resolve — useful for oversampled resampling,
  not for 13× more detail.
- It does not beat **shot noise**: at ISO 100+ and typical indoor light, 9× smaller pixels collect
  1/9 the photons each. Single-frame 108 MP is inherently a bright-light mode. Nona's own low-light
  crops show 108 MP resolving only "slightly finer edges" than a demosaiced 12 MP RAW, and **not
  clearly better than the stock multi-frame 12 MP JPEG** [C20, C].

**Product consequence.** 108 MP is a *detail/zoom* mode, not a low-light mode. AETHER must present it
that way and must not secretly upscale to satisfy a mode label.

---

## 4. The compute and ISP envelope

From the Qualcomm product brief [C1, A]:

| Camera configuration | Limit |
|---|---|
| Single camera, no MFNR | up to **192 MP** |
| Single camera with MFNR | up to **48 MP** |
| Single camera with MFNR + ZSL @30 fps | up to **36 MP** |
| Dual camera with MFNR/ZSL @30 fps | up to 22 MP per camera |
| ISPs | dual 14-bit Spectra 350 |
| Video | 4K30 HDR10, 1080p120, 720p240 |

**Readings that matter for AETHER:**

- 108 MP capture is inside the *single-shot* budget (192 MP) but **outside every multi-frame budget**
  (48 MP is the MFNR ceiling). Therefore any claim of "multi-frame 108 MP" on this SoC is either
  multi-frame at lower resolution followed by upscaling, or a false claim.
- Multi-frame (night, HDR fusion, denoise, super-resolution) must be built at **12 MP or below**.
  That is not a compromise forced by our engine; it is the platform envelope.
- Zero-shutter-lag at 108 MP is not available. Capture latency at 108 MP must be designed for and
  displayed honestly (shutter press → file saved may be seconds).

---

## 5. Android's camera contract

### 5.1 HAL3 pipeline

Camera HAL3 models the camera as a pipeline: each capture request produces one frame and one result
object, plus 1..N output buffers into configured surfaces; only a small number of surfaces
(≈3) can be configured simultaneously [C2, A]. All stream sizes are fixed at session configuration
time. This is why "just ask for 12 000 × 9 000" fails at configuration time rather than at capture.

### 5.2 Hardware levels and guarantees

Levels are ordered LEGACY < LIMITED < FULL < LEVEL_3; LEVEL_3 adds YUV reprocessing and RAW
capability [C5, A][C6, A]. Guaranteed stream combinations depend on the level, and RAW + JPEG +
preview combinations are only guaranteed at FULL/LEVEL_3 [C5, A][C7, A]. Anything beyond the
guaranteed table is **device-specific** and must be probed, not assumed.

### 5.3 Logical and physical cameras

Android 9+ allows a logical camera to compose several physical cameras; apps can enumerate physical
IDs and target physical streams, but **physical streams are only for non-reprocessing requests and
bayer/monochrome sensors** [C3, A]. On many Xiaomi devices, hidden camera IDs exist behind the public
list; the audited dump shows **9 devices configured, 5 public** on this model [C22, C]. Whether hidden
IDs 2–8 are openable from an ordinary app is device- and version-specific.

### 5.4 The standards path to maximum resolution (Android 12+, API 31)

Two capabilities are directly relevant and were **under-explored** by the audited project:

- `REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR` (value 16): the device supports a
  separate "maximum resolution" pixel mode with its own stream map
  (`SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION`) and request key
  `SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION` [C4, A][C6, A].
- `REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING` (value 17): the device can reprocess a
  `RAW_SENSOR` buffer whose Bayer pattern is the binned pattern described by
  `SENSOR_INFO_BINNING_FACTOR`, into a **regular Bayer pattern at full resolution** [C4, A]. This is
  the standards-blessed way to obtain a genuine 108 MP RAW: capture 4 000 × 3 000 binned RAW with
  binning factor 3 × 3, then reprocess to 12 000 × 9 000.

**Inference (falsifiable):** if this device advertises capability 17, AETHER can obtain a true 108 MP
RAW without any vendor hack, and the entire vendor-op-mode problem becomes optional. If it does not,
the vendor path is the only candidate. *Falsifier:* the diagnostic APK reports capability 16/17
absent on all camera IDs. *External prior:* the audited project reports no maximum-resolution stream
map on its unit [C20, C] — a single observation that must be re-tested.

### 5.5 RAW and DNG

`DngCreator` writes `ImageFormat.RAW_SENSOR` buffers as DNG, with metadata derived from the capture
result or set explicitly [C8, A]. It cannot invent a full-resolution RAW that the HAL does not fill.
RAW exists only where `REQUEST_AVAILABLE_CAPABILITIES_RAW` is advertised and a RAW size is present in
the stream map.

---

## 6. The vendor layer on this device (Xiaomi MIUI + Qualcomm CHI)

This section summarises external evidence from a single unit on MIUI 14 [C20, C][C22, C]. It is the
best available model of why third-party 108 MP behaves as it does, and it is the primary thing the
diagnostic must confirm or refute.

### 6.1 Three gates stand between an app and a 12 000 × 9 000 buffer

1. **Public stream table.** The public `SCALER_STREAM_CONFIGURATION_MAP` reportedly lists RAW only at
   4 000 × 3 000; 12 000 × 9 000 appears only in vendor tables
   (`xiaomi.scaler.availableStreamConfigurations`,
   `org.codeaurora.qcamera3.quadra_cfa.availableStreamConfigurations`) and in the sensor-mode table
   (`org.quic.camera2.sensormode.info.SensorModeTable`, which reportedly has 12 000 × 9 000 @ 5 fps)
   [C20, C].
2. **MIUI cameraserver size allowlist.** `libcameraimpl.so` (`CameraStub::getCustomBestSize`)
   reportedly consults the Xiaomi table only for allowlisted clients (`persist.vendor.camera.privapp.list`
   and the default `com.android.camera`). Other clients get "can't find size … in xiaomi size" and
   AOSP rounding: RAW rejected, YUV silently shrunk. The published bypass is to give the `ImageReader`
   a consumer usage AOSP treats as fixed-size — `GRALLOC_USAGE_RENDERSCRIPT` (`0x00100000`) plus CPU
   read [C20, C][C21, C].
3. **HAL operating mode.** In the regular session type, the Qualcomm CHI override reportedly refuses
   12 000 × 9 000 with `-38` (ENOSYS). The stock app's session types — `0x80f3` (108 MP photo),
   `0x80f5` (Pro 108 MP), `0x8007`, `0x8005` — are accepted when passed as the session type from a
   third-party app; `0x9004`/`0x9007` reportedly crash the camera provider [C20, C][C21, C].

**Assessment.** Passing a vendor constant as `SessionConfiguration` session type is a hack against an
undocumented contract. It can work; it can also disappear in a firmware update, crash the provider,
or be rejected by a future device. AETHER may use it, but only as an *optional accelerated path*
behind a runtime probe, with a clean fallback, and never as the only way to take a photo.

### 6.2 Why RAW is empty in full-size sessions

The published finding is architectural: the full-size (remosaic) use case has **no RAW sink**. When a
12 000 × 9 000 stream is present, every RAW stream in that session returns unwritten buffers, even a
4 000 × 3 000 one; the same RAW stream is filled in a normal session. The remosaic runs inside
`com.qti.node.remosaic`, and only YUV leaves it [C20, C].

The stock app appears to agree with itself here: it disables RAW when 108 MP is selected, and its own
108 MP RAW check reads a vendor table that contains no RAW format [C20, C].

### 6.3 The per-frame remosaic verdict

Two vendor tags carry the state:

- `xiaomi.remosaic.enabled` — request key the stock app sets.
- `xiaomi.remosaic.detected` — **result** key; `1` when the HAL actually remosaiced this frame
  [C20, C][C22, C].

`detected` is the closest thing to ground truth the app can observe, but it is a vendor claim about
its own pipeline. AETHER must not trust it alone: it is corroborated by readout time and by an image
test (§7).

### 6.4 The stock app's upscale fallback

The published stock-app log for a dim 108 MP shot shows `qcfa = false`,
`apply remosaic capture request: false`, a 4 000 × 3 000 surface, then
`VirtualCameraReprocessor: createReprocessSession input[4000x3000] output[12000x9000]` [C20, C]. In
other words the stock app itself, in insufficient light, produced a **GPU-upscaled 12 MP capture
labelled 108 MP**. This is the single most important product fact in this project:

> **The 12 000 × 9 000 file dimension is not evidence of 108 MP detail, not even from the stock app.**

---

## 7. Why the stock Gallery appears to reveal detail when zooming into a 108 MP photo

The owner's observation — "Xiaomi's Gallery reveals detail when zooming into 108MP photographs" — is
the right question, and it has at least four competing explanations. They are not mutually exclusive.

| # | Hypothesis | Prediction if true | How AETHER tests it |
|---|---|---|---|
| H1 | The frame was genuinely remosaiced (bright scene, ISO ≤ 100) | Fine low-contrast detail resolves at 1:1; noise is spatially white at 1 px; readout ≈125 ms | Controlled capture with metadata + noise autocorrelation + MTF on chart [C13] |
| H2 | The frame is an upscaled 12 MP frame, and its apparent detail is sharpening/halo artefact | Detail stops improving past 1/3 scale; 3 px-period block structure; readout ≈21 ms | Noise fingerprint, FFT peak at 1/3 Nyquist, comparison to native 12 MP |
| H3 | Gallery itself applies display-side enhancement (super-resolution, sharpening, AI upscaling) when you pinch in | The *file* is soft but the *display* looks sharpened; a pixel-exact crop shows no additional information | Export the file, inspect at 100 % off-device; compare Gallery render vs exact crop |
| H4 | The photo came from a mode that stacks/implements multi-frame 12 MP then upscales (Night mode, HDR) | Detail is better than single 12 MP in shadows/tonality, but not beyond 12 MP spatial resolution | Compare night-mode 108 MP vs daylight 108 MP vs 12 MP RAW on the same scene |

**Current position.** H2 and H4 are supported by external evidence for dim scenes [C20, C]; H1 is
supported in bright scenes on the tested unit [C23, C]; H3 is **unverified** and is a plausible
contributor to the perceived effect. None of these may be assumed for the owner's device.

**Consequence for the product.** AETHER needs a *capture-time* verdict, not a post-hoc guess: record
the HAL verdict, the readout time, and a cheap in-frame sharpness/noise statistic, then label the file
honestly and tell the user why. The full test protocol is in [TEST_STRATEGY.md](TEST_STRATEGY.md) and
the discriminator design is in [DIAGNOSTIC_APP_SPEC.md](DIAGNOSTIC_APP_SPEC.md).

---

## 8. RAW, DNG and what AETHER can honestly offer

| Offer | Feasibility | Basis |
|---|---|---|
| 12 MP DNG from `RAW_SENSOR` 4 000 × 3 000 | **High** | Public Camera2 + `DngCreator` [C8, A]; reported working on this model [C20, C] |
| 108 MP DNG via vendor full-size session | **Very low** | No RAW sink in the full-size use case [C20, C] |
| 108 MP regular-Bayer RAW via remosaic reprocessing | **Unknown, decisive** | Requires capability 17 + max-resolution map [C4, A]; reported absent on one unit [C20, C] |
| 12 MP RAW + our own demosaic/denoise/tone map | **High** | Pure app-side processing of a standard RAW |
| Stacked 12 MP RAW (night, hand-held) | **Medium-high** | RAW burst ≤48 MP is inside the ISP envelope [C1, A]; alignment cost is the risk |
| 108 MP JPEG/HEIF from vendor YUV | **High, conditional** | Works when vendor path is accepted; quality depends on the ISP's processing, not ours |

**Design principle.** AETHER should own as much of the pipeline as the platform allows, and be explicit
about the parts it cannot own. On this device that means: own the 12 MP RAW path completely; use the
vendor YUV path for 108 MP with verification; never fabricate a 108 MP file.

---

## 9. Exposure, ISO and the remosaic gate

External measurements on MIUI 14.0.1.0.TKFINXM [C20, C][C23, C]:

- Real remosaicing requires **ISO ≤ 100** (100 real, 101 not) **and** `AecLux` ≤ 230
  (229.45 real, 230.73 not), with the **torch off** (always binned).
- `com.qti.chi.statsaec.AecLux` is a Qualcomm auto-exposure **lux index**, higher = darker, clipped to
  roughly 213 (bright) and 365 (dark). It follows both applied exposure and scene brightness; a
  least-squares fit over 55 steady points gave
  `AecLux ≈ 596 − 22.2·EV − 23.7·log2(brightness)` with rms 10, and a quadratic in the same terms
  reaches rms 2.8 [C20, C]. It settles in about 3 frames and closes half the remaining gap per frame.
- Underexposing a lit scene by ~1 EV lowers it by ~9 points, which is why the audited app's "assist"
  can flip the verdict; in a genuinely dark scene it floors at ≈313 and nothing helps [C20, C].

**Interpretation (ours).** The gate is a proxy for "enough light per pixel after 9× subdivision",
expressed as an AE statistic rather than a physical measurement. It is scene- and tuning-dependent,
and MIUI updates can move it. If AETHER implements an equivalent "real 108 MP" assist, it must
**measure the thresholds on our device** and re-check them at runtime rather than hard-code 230.

**Ethical/product constraint.** Underexposing to force remosaic then brightening an 8-bit JPEG in
post produces noisy shadows. AETHER must not silently trade exposure for a mode label; the user sees
the trade and the reason (see the UI requirement in [ARCHITECTURE.md](ARCHITECTURE.md)).

---

## 10. Zoom: what is real, what is crop, what is invention

The main camera is 26 mm equivalent [C14, B]. Using a 12 000 × 9 000 frame:

| Displayed zoom | Source | Equivalent focal length | Honest description |
|---|---|---|---|
| 1× | full 4 000 × 3 000 binned frame (or 12 000 × 9 000 when genuinely remosaiced) | 26 mm | Native |
| 2× | centre 2 000 × 1 500 crop of binned / 6 000 × 4 500 of remosaiced | 52 mm | **Sensor crop**, no invented pixels; resolution drops to 3 MP (binned) or 27 MP (remosaiced) |
| 3× | centre 4 000 × 3 000 of a **genuine** 108 MP frame | 78 mm | **Real optical detail** at 12 MP output — the strongest honest zoom on this phone |
| 3× on a binned frame | upscale of a 1 333 × 1 000 crop | 78 mm | Interpolated; must be labelled |
| 4–6× | multi-frame super-resolution on 12 MP binned frames | 104–156 mm | **Computational**, quality-limited; plausibly some real gain up to ~2× linear beyond binned |
| 8×+ | crop + upscale (+ optional SR) | ≥208 mm | **Magnification**, no new optical information |
| "Space Zoom" up to 200× | tiny crop + upscale | 5 200 mm nominal | **Experimental digital magnification.** At 200× the horizontal field is ≈0.35°, i.e. a **20-pixel-wide crop** of the 4 000 px binned frame (60 px of the 12 000 px remosaiced frame), magnified into a 4 000 px output. No new information is created. Must be visibly labelled "digital", never sold as detail |

**Physics ceiling, stated once:** with a 2.55 µm diffraction spot on a 2.1 µm binned grid, the binned
image is already near the lens limit. Super-resolution can recover a modest factor (typically ≤2×
linear in good conditions) using hand-shake diversity; it cannot manufacture 200×. Any "200×" that
looks sharp is either a different lens, an AI hallucination (explicitly out of scope) or sharpening.

**Requirement.** The viewfinder must state, per zoom level: the physical source (binned sensor /
remosaiced sensor / crop / super-resolution / upscale), the output pixel count, and a "digital" badge
from the point where no new optical detail is being added. No marketing language in the capture path.

---

## 11. Firmware variability and hidden state

Things that can differ on the owner's unit and change conclusions:

1. **Build and region** (V14.0.x.TKFINXM vs others) → vendor tag presence, cameraserver allowlist,
   remosaic heuristic constants.
2. **Hidden camera IDs** — 9 devices configured vs 5 public in the audited dump [C22, C]; opening
   hidden IDs may or may not be permitted.
3. **Sensor mode table** — the claimed 12 000 × 9 000 @5 fps mode may be present but unreachable, or
   absent entirely.
4. **Camera provider stability** — some vendor op modes reportedly crash the provider [C20, C];
   AETHER must treat a provider restart as an expected failure mode, not an exception.
5. **Thermal state** — 108 MP capture at 5 fps sensor mode plus JPEG encode will heat the device;
   sustained bursts may be throttled. Unmeasured.
6. **Concurrent physical cameras** — whether main + ultrawide can stream simultaneously (needed for
   fusion/zoom handoff) is a property of the stream combination table on our unit. Unverified.

Each of these becomes a **probe** in the diagnostic APK, with a recorded value, not an assumption.

---

## 12. Findings summary

| ID | Finding | Grade | Status |
|---|---|---|---|
| F1 | Main sensor is a genuine 108 MP Nonacell HM2; binned output is 12 MP | A | Established |
| F2 | ISP envelope permits 192 MP single-shot, MFNR only ≤48 MP, MFNR+ZSL ≤36 MP | A | Established |
| F3 | Camera2 exposes maximum-resolution and remosaic-reprocessing capabilities from API 31 | A | Established (device support unknown) |
| F4 | Device public stream table exposes RAW only at 4 000 × 3 000 | C | **Must verify** |
| F5 | MIUI cameraserver allowlists full-size requests by client package; bypass via fixed-size consumer usage | C | **Must verify** |
| F6 | Vendor session types 0x80f3/0x80f5/0x8007/0x8005 configure a 12 000 × 9 000 YUV session from a third-party app | C | **Must verify** |
| F7 | Full-size sessions return unwritten RAW buffers; no 108 MP RAW | C | **Must verify** |
| F8 | HAL remosaic verdict is per frame (`xiaomi.remosaic.detected`), gated by ISO ≤100, AecLux ≤230, torch off | C | **Must re-measure** |
| F9 | Stock app itself upscales 12 MP to 12 000 × 9 000 in dim light | C | **Must verify**, high product impact |
| F10 | Genuine remosaic frames show ≈125 ms readout vs ≈21 ms binned | C | **Must verify** |
| F11 | 108 MP single-frame is not better than stock multi-frame 12 MP in dim light | C | Plausible; test in P4 |
| F12 | 8-frame stacking at ISO 50 improves flat-patch noise ~2.5× over stock 108 MP | C | Plausible; reproduce in P4 |
| F13 | Diffraction limits useful detail to roughly the 3× crop, not 200× | A (physics) + our arithmetic | Established |
| F14 | Gallery-side display enhancement may contribute to perceived 108 MP detail | **Unverified** | Test in P1/P3 |

Full capability table with per-item confidence and evidence: [HARDWARE_CAPABILITY_MATRIX.md](HARDWARE_CAPABILITY_MATRIX.md).

---

## 13. Open questions

1. Does the owner's build advertise `ULTRA_HIGH_RESOLUTION_SENSOR` (16) or `REMOSAIC_REPROCESSING` (17)?
   This single answer decides whether AETHER has a standards-based 108 MP RAW path.
2. Does a 12 000 × 9 000 session accept `RAW_SENSOR` **plus** YUV, and does any RAW buffer contain data?
3. What are the real remosaic thresholds on this firmware — and are they ISO/lux, or something else?
4. Can the 8 MP ultrawide stream concurrently with the main camera, and is exposure synchronised
   (`LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE`)? This decides whether fusion/zoom blending is possible.
5. What is the actual peak RSS and wall-clock time for a 108 MP capture + encode on this hardware?
6. Does a genuine 108 MP frame survive the vendor ISP's noise reduction without destroying the
   detail that justifies the mode?
7. Is Xiaomi Gallery applying display-side upscaling (H3)?
8. Which vendor op modes are *stable* over 100 consecutive captures, not just once?
9. Does the device expose `SENSOR_INFO_BINNING_FACTOR` = 3 × 3, and is `SENSOR_PIXEL_MODE` switchable?
10. What is the thermal duty cycle before 108 MP capture degrades or the provider restarts?

Each question maps to a probe in [DIAGNOSTIC_APP_SPEC.md](DIAGNOSTIC_APP_SPEC.md) and a gate in
[ROADMAP.md](ROADMAP.md).

---

## 14. What AETHER will not do

- Will not root, unlock the bootloader, flash firmware, or require Magisk as a prerequisite.
- Will not present an upscaled 12 MP frame as 108 MP detail, in the UI or in metadata.
- Will not use generative AI, cloud inference or paid AI APIs, in any phase covered by this report.
- Will not claim multi-frame 108 MP, 108 MP RAW, or "lossless 200× zoom" unless a probe proves it on
  the owner's unit and a test gate records the evidence.
- Will not copy Nona code without attribution; see [NOTICE](../NOTICE) and
  [nona/NONA_AUDIT.md](nona/NONA_AUDIT.md).
