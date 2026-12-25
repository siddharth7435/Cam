# AETHER — Hardware Compatibility Report

Target: **Xiaomi Redmi Note 10 Pro Max** (codename family "sweet/sunflower"),
Snapdragon 732G, 6 GB RAM, MIUI/HyperOS depending on unit.

## Sensors (manufacturer spec)

| Camera | Sensor | Notes |
|---|---|---|
| Main | Samsung ISOCELL HM2, 108 MP, ƒ/1.9 | 9-to-1 pixel binning → 12 MP default stills; full-res only via a dedicated mode in the stock app |
| Ultrawide | 8 MP, ƒ/2.2, ~119° | Stock Night mode is main-lens-only |
| Macro | 5 MP, ƒ/2.4 | AF macro, ~2 cm closest focus in reviews |
| Depth | 2 MP | Portrait depth; no stills use in AETHER v1 |
| Front | 16 MP | Fixed focus |

Video (stock): 4K/30 on main, 1080p/60, 720p slow-motion up to 960 fps
(super-steady 1080p30). Sources: Android Central and GizmoTimes reviews of
the device.

## What third-party apps can actually access — and how AETHER handles it

Android does not guarantee that the stock app's vendor pipelines
(MIUI 108 MP mode, Night Mode 2.0 RAW interlacing) are reachable through
Camera2. AETHER therefore **probes the HAL at runtime**
(`CameraCapabilities.kt`, exposed in-app via the INFO button) and adapts:

- **108 MP:** AETHER requests the single largest JPEG size in
  `SCALER_STREAM_CONFIGURATION_MAP` (CameraX `ResolutionSelector` with
  higher-resolution preference). Many Xiaomi HALs expose only binned
  sizes to third-party apps because full-res lives behind vendor session
  configurations. In that case AETHER captures the true exposed maximum
  and labels it honestly (`MAXRES`, actual MP in status line + EXIF).
  It never upscales and calls it 108 MP.
- **Manual ISO/shutter/focus:** enabled only when the camera reports
  `REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR`; ranges are read from
  `SENSOR_INFO_SENSITIVITY_RANGE`, `SENSOR_INFO_EXPOSURE_TIME_RANGE` and
  `LENS_INFO_MINIMUM_FOCUS_DISTANCE`. HyperOS units with LIMITED-level
  cameras simply get AUTO in Pro with the reason shown.
- **RAW:** CameraX 1.5 dual RAW+JPEG output is used only when
  `getImageCaptureCapabilities()` offers it for that camera. DNGs land in
  `DCIM/Camera` next to their JPEGs.
- **Zoom:** `zoomState.maxZoomRatio` from CameraX is the ceiling for real
  crop; chips beyond it clamp to the maximum and anything >30× is
  labelled enhanced crop in UI + EXIF UserComment.

## Platform limits baked into the design

- **Memory:** a decoded 108 MP RGBA bitmap is ~430 MB — AETHER never
  decodes full-res frames. Multi-frame merges decode one frame at a time
  into a streaming accumulator capped at 3000–3500 px long edge
  (documented trade-off: computational modes prioritise a clean merged
  ~7–9 MP result over a fragile 12 MP one on a 6 GB device).
- **Alignment:** bounded integer translation search on a 160 px proxy.
  Rotation/scale/parallax are out of scope for v1 and are the main reason
  Night stacks can soften on aggressive hand movement; the robust-mean
  merge down-weights moving-subject pixels instead of ghosting them.
- **Thermal:** SD732G will throttle under repeated quality-first merges.
  AETHER surfaces "Processing…" honestly and serialises merges on one
  worker thread; per-shot latency of several seconds in Night/HDR is
  expected behaviour, not a hang.
- **Video:** CameraX `Recorder` at the highest available quality; Pro
  manual interop applies to stills sessions, video exposure follows the
  preview session. Cinematic/LOG modes are not exposed by the HAL.

## On-device verification checklist (pending physical unit)

1. INFO probe output (hardware level, max JPEG size, MANUAL_SENSOR, RAW)
2. 108MP mode: delivered file dimensions vs status-line claim
3. PRO: ISO/shutter/focus actually change EXIF + image; RAW DNG opens
4. Night: 6-frame stack completion time + ghosting tolerance handheld
5. Lens cycle: UW/main/macro/front all bind; front fixed-focus metering
6. 4K video finalize + MediaStore visibility in stock Gallery/Files
7. Thermal behaviour after 20 consecutive HDR shots

Until this checklist runs on a physical Redmi Note 10 Pro Max, every
hardware-dependent feature is reported as *implemented, not physically
tested*. See FEATURES.md.
