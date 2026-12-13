# Citations and source grading

All sources were accessed on **2026-12-13** unless stated otherwise. Sources are graded:

- **A — Authoritative primary**: standards bodies, platform documentation, silicon or sensor vendor
  documentation, device vendor firmware metadata.
- **B — Reputable secondary**: established technical press with a documented methodology.
- **C — External device evidence**: measurements, logs or code published by a third party for a
  *different physical unit* of the same model. Useful, never sufficient on its own.
- **D — Informal**: forums, community trackers, social posts. Used only to generate hypotheses.

> Every claim in AETHER documents must point at a source ID below and state the grade. A grade C or D
> source can justify *probing* the device; it can never justify shipping a behaviour.

---

## Platform and silicon

| ID | Grade | Source | Used for |
|---|---|---|---|
| C1 | A | Qualcomm, *Snapdragon 732G Mobile Platform Product Brief* — https://www.qualcomm.com/content/dam/qcomm-martech/dm-assets/documents/qualcomm-snapdragon-732g-mobile-platform-product-brief.pdf | SoC identity; Spectra 350 ISP; dual 14-bit ISP; camera envelope (single 192 MP, 48 MP MFNR, 36 MP MFNR+ZSL @30 fps, dual 22 MP); 4K30 video; Hexagon 688; Adreno 618 |
| C2 | A | Android Open Source Project, *Camera HAL* — https://source.android.com/docs/core/camera/camera3 | HAL3 request→buffer pipeline, ~3 simultaneous surfaces, 1:1 request/frame model, AIDL HAL from Android 13 |
| C3 | A | Android Open Source Project, *Multi-camera support* — https://source.android.com/docs/core/camera/multi-camera | Logical multi-camera capability, physical camera IDs, physical streams limited to non-reprocessing bayer/mono |
| C4 | A | Android Developers, *CameraMetadata* reference — https://developer.android.com/reference/android/hardware/camera2/CameraMetadata | `REQUEST_AVAILABLE_CAPABILITIES_RAW`, `ULTRA_HIGH_RESOLUTION_SENSOR` (API 31, value 16), `REMOSAIC_REPROCESSING` (API 31, value 17), `SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION` |
| C5 | A | Android Developers, *CameraDevice* reference — https://developer.android.com/reference/android/hardware/camera2/CameraDevice | Hardware level ordering LEGACY < LIMITED < FULL < LEVEL_3; guaranteed stream/reprocess combinations; ULTRA_HIGH_RESOLUTION remosaic reprocessing combination |
| C6 | A | Android Developers, *CameraCharacteristics* reference — https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics | `INFO_SUPPORTED_HARDWARE_LEVEL`, `SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION`, `SENSOR_INFO_BINNING_FACTOR`, multi-resolution map |
| C7 | A | Android Developers, *Use multiple camera streams simultaneously* — https://developer.android.com/media/camera/camera2/multiple-camera-streams-simultaneously | Output-type/size/hardware-level compatibility guarantees; official guidance that CameraX is preferred unless low-level Camera2 features are required |
| C8 | A | Android Developers, *DngCreator* reference — https://developer.android.com/reference/android/hardware/camera2/DngCreator | DNG writing from `ImageFormat.RAW_SENSOR`; Adobe DNG 1.4 spec reference |
| C9 | A | Android Developers, *Migrate from RenderScript* — https://developer.android.com/guide/topics/renderscript/migrate | RenderScript deprecated from Android 12; AGP 7.2+ dropping support |
| C10 | A | Android Developers, *`<application>` manifest element* (`android:largeHeap`) — https://developer.android.com/guide/topics/manifest/application-element | Heap-growth behaviour that must not be relied on for 108 MP buffers |
| C11 | A | OpenCV Foundation, *License* — https://opencv.org/license/ | OpenCV 4.5.0+ is Apache-2.0; earlier versions BSD-3 |
| C12 | A | Samsung Semiconductor, *ISOCELL HM2* product page — https://semiconductor.samsung.com/image-sensor/mobile-image-sensor/isocell-hm2/ | 12 000 × 9 000, 0.7 µm pixels, 3×3 pixel grouping as 2.1 µm, Nonacell |
| C13 | A | ISO 12233:2017, *Photography — Electronic still picture imaging — Resolution and spatial frequency responses* (paid standard, referenced not reproduced) | Slanted-edge/MTF method for the real-vs-upscaled test plan |

## Device

| ID | Grade | Source | Used for |
|---|---|---|---|
| C14 | B | GSMArena, *Xiaomi Redmi Note 10 Pro Max* — https://www.gsmarena.com/xiaomi_redmi_note_10_pro_max-10770.php | Model M2101K6I; SM7150 Snapdragon 732G; 6 GB RAM; 108 MP f/1.9 26 mm 1/1.52" 0.7 µm PDAF + 8 MP 118° + 5 MP macro + 2 MP depth; 16 MP front; 5020 mAh; 6.67" 1080×2400 AMOLED 120 Hz |
| C15 | B | GSMArena, *Samsung unveils new 108MP sensor…* (2020-09-15) — https://www.gsmarena.com/samsung_unveils_new_108_mp_sensor_plus_one_48_mp_sensor_for_periscopes_and_ultra_wide_cams-news-45283.php | HM2 is 9-in-1 Nonacell, 1/1.52", Super-PD, up to 3× lossless zoom, 4K120 |
| C16 | B | GSMArena, *Redmi Note 10, 10 Pro and 10 Pro Max debut in India* — https://www.gsmarena.com/redmi_note_10_10_pro_and_10_pro_max_debut_in_india-news-48044.php | Launch: HM2 sales name and 9-in-1 default output; India model = Pro Max |
| C17 | D | Xiaomi firmware trackers (xiaomirom.com listing / hyperosupdate.com) — https://xiaomirom.com/en/download/redmi-note-10-pro-pro-max-sweetin-stable-V14.0.1.0.TKFINXM/ | That MIUI 14 / Android 13 (V14.0.x.TKFxxx) is the last official branch for `sweetin`; **owner must confirm the installed build** |
| C18 | D | Community reports (Reddit r/GCamPort, B4X, DPReview threads) | General hypothesis that many vendors expose only binned resolution to third-party apps; not used as evidence |

## Nona project (external device evidence, grade C)

| ID | Grade | Source | Used for |
|---|---|---|---|
| C19 | C | Nona repository — https://github.com/AbhiramJayasankar/redmi-note-10-pro-max-108mp-camera (audited at commit `d795d6b8d7f61cd9ad12196e633fed27e50e6457`, 43 commits, MIT) | Vendor operating modes, stream configuration technique, remosaic gating, RAW behaviour, stacking results |
| C20 | C | Nona `docs/RESEARCH.md` (same commit) — research log | MIUI cameraserver allowlist, `CameraStub::getCustomBestSize`, op-mode sweep results, AecLux measurements, real-vs-upscaled evidence |
| C21 | C | Nona `app/src/main/java/dev/redmi108/CamController.java` (same commit) | `OP_108 = 0x80f3`; `RS_USAGE = 0x00100000`; `REAL_SKEW_NS = 60 ms`; `ImageReader.newInstance(12000, 9000, YUV_420_888, 1, CPU_READ_OFTEN | 0x100000)` |
| C22 | C | Nona `research/dumpsys_*.txt` (same commit) | `Number of camera devices: 9`, 5 public IDs; vendor tag definitions (`xiaomi.remosaic`, `com.qti.node.remosaic`, `org.codeaurora.qcamera3.quadra_cfa`) |
| C23 | C | Nona `README.md` v1.0.0 (same commit) | Claimed real-108 MP thresholds (ISO ≤ 100, AecLux ≤ 230, torch off), 12 MP RAW limit, 3× crop mode, measured noise figures |

---

## How to cite in AETHER documents

Use the ID in brackets, optionally with the grade: `[C1, A]`. When a statement is an inference
rather than a direct source claim, mark it explicitly: **Inference:** … and state what observation
would falsify it. Never convert a grade C finding into a grade A statement by repetition.
