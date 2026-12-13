# Target-device hardware capability matrix

**Device:** Xiaomi Redmi Note 10 Pro Max, M2101K6I (`sweetin`), Snapdragon 732G, 6 GB RAM, stock MIUI
**Version:** 1.0 · 2026-12-13
**Status:** *pre-diagnostic.* No row has been measured on the owner's phone.

Confidence levels:

- **A — Verified (authoritative):** vendor or platform documentation.
- **B — Verified (published specification):** reputable secondary specification.
- **C — Reported (external device):** measured on a *different* unit by a third party; hypothesis only.
- **S — Suspected:** engineering inference from A/B facts plus platform behaviour; no direct evidence.
- **U — Unverified:** no reliable basis; must be probed.
- **N/A — Not applicable / out of scope.**

"Probe" is the ID of the diagnostic-APK probe that will settle the row; see
[DIAGNOSTIC_APP_SPEC.md](DIAGNOSTIC_APP_SPEC.md). "Impact" is what changes in AETHER depending on the
answer.

---

## 1. Device and platform identity

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| SoC | SM7150-AC Snapdragon 732G, 8 nm | A | C1 | D-01 | Baseline performance model |
| CPU | 2× A76-class @2.3 GHz + 6× A55-class @1.8 GHz | A | C1 | D-01 | Encode/stack throughput |
| GPU | Adreno 618 | A | C1 | D-01 | Optional GPU shaders (later) |
| DSP/NPU | Hexagon 688 | A | C1 | D-01 | Not used initially |
| RAM | 6 GB LPDDR4X | B | C14 | D-01 | Memory budget |
| App memory class | Unknown (~192–512 MB typical; largeHeap larger) | U | — | D-02 | Hard budget for buffers |
| Android version on device | Android 13 (expected, MIUI 14 branch) | C | C17 | D-03 | API availability (31+ expected) |
| MIUI build string | Unknown (V14.0.x…) | U | — | D-03 | Vendor tag set, allowlist |
| Camera HAL version | Unknown (HIDL or AIDL; device version 3.x) | U | — | D-04 | Maximum-resolution API support |
| Bootloader / root | Locked; AETHER must not require root | Project rule | — | D-05 | Architecture: no privileged paths |

## 2. Camera topology

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| Public camera IDs | `[0, 1]` (back, front) | C | C19, C22 | D-10 | Enumeration |
| Hidden camera IDs | Up to 9 devices present, 5 public on the audited unit | C | C22 | D-10 | Possible physical access |
| Hidden IDs openable by third-party app | Yes on audited unit | C | C20 | D-11 | Access to UW/macro/depth streams |
| Logical multi-camera on ID 0 | Unknown | U | C3 | D-12 | Fusion / zoom handoff |
| `getPhysicalCameraIds()` non-empty | Unknown | U | C3 | D-12 | Physical stream targeting |
| Main↔ultrawide concurrent streaming | Unknown | U | C3 | D-13 | Fusion, dual capture |
| Sensor sync type (approx vs calibrated) | Unknown | U | C3 | D-13 | Whether fusion is temporally usable |
| Lens facing / orientation / intrinsics | Readable | A | C6 | D-11 | Correct UI, dewarp |
| Physical camera = main on logical ID | Suspected | S | C3 | D-12 | Which ID to capture from |

## 3. Stream and format capabilities

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| Public `SCALER_STREAM_CONFIGURATION_MAP` present | Yes | A | C6 | D-20 | Session planning |
| Public JPEG sizes include 12 MP (4000×3000) | Very likely | B | C19 | D-20 | MVP still capture |
| Public RAW sizes: 4000×3000 only | Reported | C | C20 | D-21 | RAW strategy |
| Public YUV 12000×9000 | **No** | C | C20 | D-21 | Requires vendor path |
| Vendor `xiaomi.scaler.availableStreamConfigurations` present | Reported | C | C20, C22 | D-22 | Vendor path feasibility |
| `org.codeaurora.qcamera3.quadra_cfa.*` present | Reported | C | C22 | D-22 | Remosaic/CFA info |
| `org.quic.camera2.sensormode.info.SensorModeTable` present | Reported | C | C20 | D-22 | Sensor mode list |
| `SENSOR_INFO_BINNING_FACTOR` = [3, 3] | Suspected (Nonacell) | S | C12, C4 | D-23 | Remosaic reprocessing |
| `ULTRA_HIGH_RESOLUTION_SENSOR` capability (16) | **Unknown — decisive** | U | C4 | D-23 | Standards 108 MP path |
| `REMOSAIC_REPROCESSING` capability (17) | **Unknown — decisive** | U | C4 | D-23 | True 108 MP RAW |
| Max-resolution stream map present | Reported absent | C | C20 | D-23 | Same as above |
| `SENSOR_PIXEL_MODE` switchable to MAXIMUM_RESOLUTION | Unknown | U | C4 | D-23 | Same as above |
| Guaranteed stream combinations enumerated | Yes | A | C5 | D-24 | Safe fallback configs |
| Number of simultaneous streams (≥3) | ≥3 | A | C2 | D-24 | Preview + still + analysis |
| `REQUEST_AVAILABLE_CAPABILITIES_RAW` on ID 0 | Suspected yes at 12 MP | C | C20 | D-21 | DNG |
| HEIF still encoding | Platform-dependent | U | — | D-25 | Optional output format |

## 4. Full-resolution 108 MP and remosaicing

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| Sensor native array | 12000×9000, 0.7 µm, 1/1.52" | A | C12 | D-30 | Physics |
| Binned output | 4000×3000 (9-in-1, 2.1 µm) | A | C12 | D-30 | Default mode |
| 12000×9000 YUV obtainable by third-party app | Reported yes via vendor session type | C | C19, C20 | D-31 | Flagship feature |
| Required consumer usage flag | `0x00100000` + CPU read | C | C21 | D-31 | Session config |
| Vendor session types that configure | 0x8005, 0x8007, 0x80f3, 0x80f5 (reported) | C | C20 | D-31 | Op-mode candidate list |
| Vendor session types that crash provider | 0x9004, 0x9007, 0x800b, 0x80f1, 0x9001 (reported) | C | C20 | D-32 | Must be excluded by default |
| Per-frame remosaic verdict tag | `xiaomi.remosaic.detected` | C | C20, C22 | D-33 | Honest labelling |
| Remosaic gate | ISO ≤ 100, AecLux ≤ 230, torch off | C | C23 | D-34 | Capture policy |
| Real-frame readout (rolling-shutter skew) | ≈125 ms vs ≈21 ms binned | C | C21 | D-33 | Physical corroboration |
| 108 MP RAW in full-size session | Reported empty | C | C20 | D-35 | RAW expectation |
| Stock app upscales 12 MP → 12000×9000 in low light | Reported yes | C | C20 | D-36 | User-facing truth |
| Stability over 100 consecutive 108 MP captures | Unknown | U | — | D-37 | Product reliability |
| Thermal throttling of 108 MP mode | Unknown | U | — | D-38 | Duty cycle limits |

## 5. Exposure, focus and manual control

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| `SENSOR_INFO_SENSITIVITY_RANGE` | Reported ~[50, 3200] | C | C19 | D-40 | Manual ISO range |
| `SENSOR_INFO_EXPOSURE_TIME_RANGE` | Reported ~1/1000 s – 1 s | C | C19 | D-40 | Manual shutter |
| `CONTROL_AE_COMPENSATION_RANGE/STEP` | Unknown | U | C6 | D-40 | Exposure slider |
| Manual focus (`LENS_INFO_MINIMUM_FOCUS_DISTANCE`) | Unknown | U | C6 | D-41 | Focus UI |
| `CONTROL_AF_AVAILABLE_MODES` includes OFF/CONTINUOUS/AUTO | likely | A | C6 | D-41 | AF behaviour |
| Manual focus honoured in vendor 108 MP session | Reported needs delayed re-send | C | C20 | D-41 | Capture sequence |
| AWB modes available | likely auto + presets | S | C6 | D-42 | WB UI |
| Torch strength / flash available | Yes (single LED) | B | C14 | D-43 | Flash policy |
| Optical stabilisation | **No OIS** on this model | B | C14 | D-44 | Hand-held stacking assumptions |
| Rolling-shutter skew values | Per-mode constants | C | C21 | D-33 | Motion policy |

## 6. Computational photography enablers

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| MFNR ≤48 MP (ISP-level, vendor) | Yes | A | C1 | — | Vendor night mode exists; not ours |
| 108 MP multi-frame | **No** (ISP ceiling) | A | C1 | D-45 | Single-shot 108 MP only |
| Raw burst at 12 MP sustained rate | ~10–30 fps unknown | U | — | D-46 | Night-mode frame count |
| `SENSOR_INFO_MAX_FRAME_DURATION` / min frame duration | Unknown | U | C6 | D-46 | Exposure limits |
| Gyroscope available for alignment assist | Likely (gyro listed) | B | C14 | D-47 | EIS-style alignment prior |
| Timestamp source (`SENSOR_TIMESTAMP`) monotonic | Yes | A | C6 | D-47 | Frame ordering |
| Lens intrinsics/distortion published | Unknown | U | C3 | D-48 | Dewarp for UW fusion |
| Per-frame `SENSOR_ROLLING_SHUTTER_SKEW` | Yes | A | C6 | D-33 | Motion compensation |
| Hardware JPEG encoder throughput | Unknown | U | — | D-49 | Save latency |
| HEIF/HDR dynamic-range profiles | Unknown | U | — | D-25 | Deferred |

## 7. Performance and environment

| Capability | Expected value | Conf. | Evidence | Probe | Impact |
|---|---|---|---|---|---|
| Peak native memory for 108 MP frame | ≈154.5 MiB YUV (computed) | A (arithmetic) | §MEMORY | D-50 | Streaming design |
| Encode time, 108 MP JPEG q95 | Unknown (multi-second expected) | U | — | D-49 | UX, progress UI |
| Shutter-to-save at 12 MP | Unknown | U | — | D-49 | Responsiveness gate |
| Sustained capture before thermal throttle | Unknown | U | — | D-38 | Burst limits |
| Camera provider restart on bad op mode | Reported possible | C | C20 | D-32 | Crash containment |
| Storage free space on device | Unknown | U | — | D-51 | Refuse capture safely |

## 8. Explicitly out of scope (initially)

| Capability | Status | Note |
|---|---|---|
| 8K video, 4K120 | N/A | SoC supports 4K30; video is a later phase |
| 108 MP RAW without root | **N/A by evidence** | Only if probe D-23 finds capability 17 |
| AI super-resolution / generative fill | **Excluded** | Product rule |
| Cloud processing | **Excluded** | Product rule |
| Root/Magisk/bootloader unlock | **Excluded** | Product rule |
| Other devices | N/A | Code stays device-agnostic where free, but only this model is validated |

---

## 9. The four rows that decide the architecture

If the diagnostic finds any of these, plans change immediately:

1. **D-23 `REMOSAIC_REPROCESSING` + max-resolution map present** → AETHER can produce genuine 108 MP
   RAW through public API. Priority shifts from vendor hacks to a RAW pipeline.
2. **D-31 12000×9000 YUV fails on our build** → 108 MP is unavailable to third-party apps on this
   firmware; product becomes "best 12 MP computational camera" plus honest zoom.
3. **D-35 any full-size RAW buffer is populated** → contradicts the audited report and unlocks a RAW
   108 MP path; re-plan processing.
4. **D-37 vendor path is unstable** → vendor path becomes a guarded "experimental" mode, never default.

Everything else refines quality; these four change direction.
