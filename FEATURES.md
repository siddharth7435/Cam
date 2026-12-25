# AETHER — Feature Implementation Checklist

Status legend:
- ✅ **Implemented** — real code path exists (compile-verified via CI once green)
- 🧪 **Implemented, not physically tested** — needs the target device to confirm HAL behaviour
- ◐ **Partial** — working subset, documented limits
- 🔒 **Hardware-gated** — implemented, activates only if the HAL reports support
- ⏳ **Planned** — later milestone

| Feature | Status | Notes |
|---|---|---|
| Camera preview (CameraX, TextureView) | ✅ | FILL_CENTER, all orientations |
| Permission flow (camera/mic/media) | ✅ | Denial state has recovery button |
| Lens switching UW/main/tele/macro/front | 🧪 | Physical cameras preferred over logical; cycle button |
| Tap to focus + meter | ✅ | Focus box overlay, 3 s auto-cancel |
| Pinch zoom + discrete chips to 200× | ✅ | Clamped to HAL max; >30× labelled enhanced |
| PHOTO mode: 3-frame HDR bracket merge | 🧪 | ±2 EV, aligned, exposure-weighted, ≤3000px working res |
| NIGHT mode: 6-frame robust stack | 🧪 | Motion outlier down-weighting, denoise, shadow lift |
| 108MP mode: max HAL JPEG, direct bytes | 🧪 | Never upscaled; honest MAXRES fallback labelling |
| Smart 108MP low-light fallback | 🧪 | Analysis-stream mean-Y < 45 → binned HDR, user notified |
| PRO manual ISO / shutter / focus / WB / EV | 🔒 | Camera2Interop; sliders built from live HAL ranges; AUTO endpoints |
| Live histogram (Pro) | ✅ | From analysis Y plane, ~5 Hz |
| Focus peaking overlay (Pro) | ◐ | Edge-magnitude approximation at preview res, not a depth map |
| RAW+JPEG / RAW DNG capture (Pro) | 🔒 | CameraX 1.5 dual output when HAL offers it |
| Video recording (Recorder, MediaStore) | 🧪 | Highest available quality; audio when mic permitted; REC timer |
| Save to DCIM/Camera, EXIF provenance | ✅ | IS_PENDING writes; mode/frames/zoom honesty in UserComment |
| In-app gallery grid + viewer (EXIF info, open/share) | ✅ | Last 60 captures; originals never modified |
| Capability INFO dialog (live HAL probe) | ✅ | The on-device verification tool |
| GitHub Actions APK build + emulator smoke | ◐ | Build ✅ green repeatedly (run 51815785929 first success). Smoke: attempts 1-2 failed on runner emulator infrastructure (see TEST_REPORT.md), attempt 3 with diagnosed fix in progress |
| Google Drive APK publication | ✅ | APK Releases/AETHER-1.0.0-debug-e106886.apk (verified); docs in Documentation/ |
| GPU-accelerated processing (Vulkan/GL) | ⏳ | v1 is CPU streaming; bounded working res keeps it safe |
| Super-resolution multi-frame | ⏳ | Research item; not claimed in v1 |
| Portrait mode / panorama | ⏳ | Cut by strict-core decision (Q2) |

## Known v1 limits (honest list)

- Computational modes merge at capped working resolution (see HARDWARE_REPORT).
- Alignment is translation-only; severe rotation/hand-motion softens Night stacks.
- WB manual is preset-based; true Kelvin needs a colour transform matrix pipeline (planned).
- Manual interop applies to stills; video follows preview-session exposure.
- 200× capture at full res is crop-only from HAL bytes (no decode ⇒ no enhancement pass); enhancement applies to processed modes.
