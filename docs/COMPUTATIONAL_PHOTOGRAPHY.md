# Computational photography feasibility analysis

**Version:** 1.0 · 2026-12-13 · **Status:** analysis and plan; no algorithm has been run on target hardware
**Hardware envelope:** Snapdragon 732G (2× A76-class + 6× A55-class, Adreno 618, Hexagon 688),
6 GB RAM, Spectra 350 ISP, 108 MP HM2 without OIS [C1, C14].

---

## 0. Feasibility at a glance

| Technique | Verdict | Input we can realistically use | Expected gain | Cost / risk |
|---|---|---|---|---|
| Multi-frame noise reduction (12 MP) | **Feasible, core feature** | 4–8 × YUV 4000×3000 or RAW10 | Noise σ ÷ ≈√N; 2–2.8× at 4–8 frames | Alignment ghosting; 1.5–3 s per shot |
| Exposure fusion HDR | **Feasible** | 3–5 bracketed frames at 12 MP | Recover ~2–4 EV of highlights (scene dependent) | Moving subjects; no ZSL; bracket range limited |
| Single-frame denoise | **Feasible (modest)** | 12 MP YUV/RAW | mild noise reduction without plastic look | Detail loss if aggressive |
| Global alignment | **Feasible** | luma at 1/4 scale | sub-pixel translation | rotation/parallax need more than translation |
| Local alignment (tiles) | **Feasible, limited** | 256×256 tiles | handles slight hand rotation | compute cost; seam artefacts |
| Multi-frame super-resolution (2×) | **Feasible, quality-limited** | 8–16 × 12 MP, sub-pixel shifts | 1.3–1.8× effective linear detail | memory/time; sensitive to motion blur |
| Super-resolution to 108 MP | **Not feasible honestly** | — | none beyond interpolation | would be fabrication |
| Lens-distortion-corrected ultrawide fusion | **Unknown** | 8 MP UW + intrinsics | wider FOV, not detail | requires calibrated sync (probe D-13) |
| RAW develop pipeline (own demosaic/denoise/tone) | **Feasible** | 12 MP RAW10 | full control, clean base for stacking | engineering effort; CPU cost |
| 108 MP multi-frame | **Impossible on this ISP** | — | — | MFNR ceiling is 48 MP [C1] |
| 108 MP RAW (public API) | **Probably impossible** | vendor YUV only | — | probe D-23/D-35 decide |
| 100×–200× "Space Zoom" with real detail | **Impossible** | — | — | permitted only as labelled digital magnification |
| AI upscaling / generative fill | **Excluded by policy** | — | — | not a dependency, not a fallback |

---

## 1. What the sensor and lens actually allow

- 0.7 µm pixels in 3 × 3 groups; binned output behaves as 2.1 µm [C12].
- At f/1.9, the diffraction spot is ≈ 2.44 × 0.55 µm × 1.9 ≈ **2.55 µm**. The binned pixel (2.1 µm) is
  already close to the optical resolution limit, and the full array oversamples it ~3.6×.
- Consequence: the useful information ceiling is roughly a 12 MP image with ~2× headroom for
  multi-frame super-resolution. **108 MP is an oversampled capture, not 108 MP of detail.**
- No OIS [C14]: hand-held frames will have correlated blur, not just translation. Night mode must
  either shorten exposure (more frames, more noise per frame) or accept softness.
- Rolling shutter: reported skew ≈21 ms binned / ≈125 ms remosaiced [C21, C]. Any multi-frame capture
  at 108 MP is useless for stacking; multi-frame only makes sense at 12 MP.

## 2. Input formats and what each is good for

| Input | Bit depth | Linearity | Availability | Use |
|---|---|---|---|---|
| YUV_420_888 8-bit | 8 | No (tone-mapped, denoised, sharpened by ISP) | Public, fast, 12 MP | Preview, quick shots, stacking *if* ISP processing is neutralised (`NOISE_REDUCTION_MODE_OFF`, `EDGE_MODE_OFF`) |
| RAW_SENSOR / RAW10 4000×3000 | 10 | Yes | Public where RAW capability exists | Night, HDR, SR, own tone mapping |
| Vendor YUV 12000×9000 | 8 | No | Vendor session only | 108 MP stills, 3× crop |

**Design consequence:** the computational engine should prefer **RAW10** where the burst rate allows,
and the ISP-neutralised YUV path as the fast fallback. Which is faster must be measured (probe D-46).

## 3. Multi-frame noise reduction (the core feature)

**Why it works:** independent shot noise averages down as 1/√N; fixed-pattern noise is removed by
dark-frame-free temporal differencing; alignment prevents blur from destroying the average.

**Pipeline**

1. Ring buffer of N frames with fixed exposure (AE locked, `CONTROL_AE_LOCK=true`).
2. Reject frames with motion blur above a threshold (variance of Laplacian on a downsampled luma).
3. Global alignment by phase correlation on a 1/4-scale luma (expect translation-dominant motion).
4. Tile merge (256×256, 32 px halo): per-pixel weights from (a) exposure validity (not clipped),
   (b) local variance (prefer sharp), (c) deviation from the reference (reject outliers).
5. Optional detail layer: merge high-frequency bands with median-of-differences to avoid ghosting.
6. Tone map, then encode.

**Expected result:** with 8 frames, σ improves by ≈2.8× in theory, less in practice (alignment error,
clipping, noise correlation). The audited project measured an 8-frame ISO-50 stack at σ = 0.34 versus
0.53 single and 0.84 stock 108 MP on a flat patch [C23, C] — a ≈1.6× improvement over its own single
frame, which is a useful reality check on the theoretical √N.

**Cost:** N × (exposure) + merge. With 1/15 s exposures and 6 frames: ≈0.4 s capture + ≈1.2 s merge
(estimated). Hand-hold limit ≈ 1/15 s at 26 mm without OIS.

**Acceptance metrics (Phase 4):** flat-patch σ reduced ≥ 1.5× versus single frame at equal exposure;
no ghosting above a defined threshold on a static scene with a moving subject; no visible tiles; p95
processing < 5 s.

## 4. Exposure fusion HDR

**Two candidate approaches**

- **Radiance HDR + tone map (Debevec/Mertens):** linearise with the camera response (known or
  estimated), merge, tone map. Better highlight recovery, more risk of halos.
- **Mertens exposure fusion:** weight frames by contrast/saturation/well-exposedness; no radiance
  reconstruction. Robust, cheap, no camera response needed. Recommended first.

**Bracketing on this device:** the AE compensation range is unknown (probe D-40). If it is narrow,
bracket by **manual ISO/shutter** with AE off — which is also what the remosaic gate requires in 108 MP
mode. Bracket at 12 MP only.

**Constraint:** no ZSL at 12 MP RAW possibly, and definitely not at 108 MP [C1]. Hand-held HDR needs
short brackets (≤ 3 frames at ≤ 1/60 s) or a tripod. Motion ghosting must be handled by deghosting
weights, not by hoping.

**Acceptance:** 3-frame bracket recovers ≥ 1.5 EV of highlight detail on a controlled scene with a
measured clipping delta; no visible seams; no colour shift in mid-tones (ΔE < 3 on a colour chart,
to be measured).

## 5. Alignment

- **Global:** phase correlation (FFT) on 1/4-scale luma, sub-pixel peak fit. 20–50 ms estimated.
- **Local:** tile-wise translation search around the global estimate, ±4 px, with a confidence mask.
- **Gyro prior:** use `Sensor.TYPE_GYROSCOPE` (probe D-47) to bound the search and to reject frames
  taken during rapid rotation. Gyro-assisted alignment is standard and cheap.
- **Failure handling:** if alignment residual exceeds a threshold, drop the frame; if fewer than 2
  frames remain, fall back to single-frame processing and say so in metadata.

## 6. Super-resolution (honest version)

**What it can do:** given M frames with sub-pixel shifts and known (or estimated) point-spread, recover
detail beyond the sampling grid of one frame — up to the optical cutoff, not beyond.

**Bounded design:** target **2× linear output** from 12 MP (i.e. 24 MP class), using:
1. registration to 1/4-pixel accuracy;
2. accumulation onto a 2× grid with a kernel matched to the estimated PSF;
3. mild deconvolution (bounded, regularised) + detail-preserving sharpening;
4. explicit quality gate: if registration confidence is low, output 12 MP and label it.

**Honest limits:** no path to 108 MP detail. A 200× zoom is optically empty; SR cannot fill it. Any
"detail" invented beyond the optical cutoff would be hallucination, which is excluded by policy.

**Acceptance:** on a synthetic test (a high-resolution chart downsampled to 12 MP, then reconstructed
from 8 shifted frames), measured MTF50 gain ≥ 1.2× linear, with no ringing above threshold. On real
scenes, a 2× output must beat a Lanczos upsample of the same frame in a blind A/B test by a
pre-registered margin.

## 7. RAW processing (own pipeline)

**Scope:** develop 12 MP RAW10 into a pleasing image, and provide a DNG export.

1. Black-level subtraction and lens-shading correction (from metadata if present; else measured).
2. White balance from `COLOR_CORRECTION_GAINS`.
3. Demosaic: Malvar–He–Cutler (fast, good) as default; optional VNG/AMaZE-class later.
4. Colour matrix (`COLOR_CORRECTION_TRANSFORM` × `SENSOR_FORWARD_MATRIX`) to sRGB/Display P3.
5. Tone curve (filmic, scene-referred), local contrast, chroma denoise, luma denoise (guided filter).
6. Optional multi-frame merge at step 2–3 (linear domain, before demosaic or on a per-channel basis).

**Cost:** 12 MP RAW pipeline in C++/SIMD should be tens to low hundreds of ms per image (estimated);
demosaic + tone map are bandwidth-bound.

**Acceptance:** output DNG opens in darktable/RawTherapee with correct colour; JPEG output has no
visible maze artefacts at 100 %; measured noise/detail better than the ISP's YUV at equal exposure.

## 8. Computational zoom and "Space Zoom"

| Stage | Method | Honest label |
|---|---|---|
| 1×–3× | sensor crop; at 3× use a genuine 108 MP centre crop when available | "Sensor crop" / "108 MP crop" |
| 3×–6× | 2× SR on 12 MP binned frames, or crop from a real 108 MP frame | "Computational" |
| 6×–10× | crop + SR + sharpening, quality decreasing | "Digital (enhanced)" |
| 10×–200× | crop + Lanczos + mild sharpening; preview magnification | "Digital" |

**UI requirement:** the zoom ring shows the source and the output resolution at all times, and the
"digital" badge appears where no new optical detail is added (≈ beyond 6×). 200× is offered as an
*experimental viewfinder magnification* with an explicit note; the captured file is the largest honest
crop (e.g. 12 MP or 3 MP), never a 12 MP grid of invented pixels.

**Why the ceiling exists, numerically:** at 26 mm equivalent, the 1× horizontal field is ≈69°; at
200× it is ≈0.35°. A 4 000 px-wide output then represents a **20-px-wide crop** of the binned 12 MP
frame (60 px from a 12 000 px remosaiced frame) — 200 output pixels per input pixel, i.e. pure
magnification. Even a perfect SR algorithm with infinite frames cannot exceed the lens cutoff, which
is around the 3× crop.

## 9. What we will not build

- Any neural network inference, in any phase covered here. Not as a fallback, not "just for upscaling".
- Multi-frame at 108 MP (impossible within the ISP envelope [C1]).
- HDR at 108 MP (same reason; and the vendor path is single-shot).
- "Lossless zoom" language at any magnification beyond the real 3× crop.
- Beauty filters, sky replacement, object removal.

## 10. Evaluation methodology (applies to every technique)

**Synthetic ground truth.** Take a 24 MP or larger reference image of a chart, downsample it with a
known kernel to 12 MP, shift it to simulate hand motion, add Poisson–Gaussian noise at a known ISO
level, then run the pipeline and compare with the reference: PSNR, SSIM, MTF50, and visual 100 %
crops. This is the only way to claim a quantitative gain without a second physical camera.

**Real-scene A/B.** Same scene, tripod, fixed exposure, five repetitions; blind pairwise preference by
at least two reviewers; report win rate with confidence interval. Small samples must be described as
small.

**Metrics per feature**

| Feature | Primary metric | Secondary |
|---|---|---|
| Night | flat-patch σ; shadow detail MTF | ghosting (difference on a moving region), colour noise |
| HDR | clipped-highlight recovery (EV) | ΔE on chart, halo energy |
| SR | MTF50 gain vs Lanczos | ringing, false texture |
| Denoise | σ vs detail (MTF50) trade-off curve | texture preservation score |
| 108 MP | real-vs-upscaled verdict accuracy | encode time, file size |

**Rules:** report the distribution (n, median, p95), never a single best case; keep raw inputs and
outputs for at least the last run of each gate; publish negative results.

## 11. Sequencing

1. Single-frame 12 MP quality + memory-safe encode (Phase 2).
2. Global alignment + temporal merge, with synthetic validation (Phase 4a).
3. Exposure fusion HDR (Phase 4b).
4. 2× SR with quality gate (Phase 5a).
5. RAW develop pipeline (Phase 4c, can run in parallel with 3).
6. Zoom orchestration and labelling (Phase 5b).

Each stage ships behind a feature flag, with its own gate, and can be disabled without breaking the
camera.
