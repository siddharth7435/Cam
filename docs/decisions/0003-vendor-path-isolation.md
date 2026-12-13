# ADR 0003 — The vendor 108 MP path is optional, probed and isolated

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [../RESEARCH.md](../RESEARCH.md) §6, [../ARCHITECTURE.md](../ARCHITECTURE.md) §6, [../DIAGNOSTIC_APP_SPEC.md](../DIAGNOSTIC_APP_SPEC.md) §4.4

## Context

On the published evidence for this model, a third-party app can obtain a 12 000 × 9 000 YUV frame
only by (a) using a consumer usage flag that defeats MIUI's size check and (b) passing a vendor
operating mode (e.g. `0x80f3`) as the `SessionConfiguration` session type [C20, C][C21, C]. Both are
undocumented. Some vendor modes reportedly crash the camera provider. A firmware update can remove or
change any of this. Whether the HAL actually remosaiced a given frame is decided per frame by a vendor
tag.

A product whose only path to its headline feature is undocumented vendor behaviour is a product that
breaks on an OTA.

## Decision

1. Treat the vendor path as an **optional acceleration**, never as the foundation.
2. Gate it behind a **runtime capability probe** whose result is cached with the firmware fingerprint
   (probe D-23/D-31/D-32). No vendor constant is used before the probe passes.
3. Isolate all vendor constants, key names and session types in **`:camera-vendor`**, which implements
   a narrow SPI. Deleting that module must leave a working 12 MP camera and DNG export.
4. **Never label a frame 108 MP unless it is verified**: vendor flag corroborated by readout time and
   an in-image signal. Verification precedes file naming and UI text.
5. A provider crash is an expected outcome: watchdog, no retry of a crashing mode in the same session,
   and the mode marked "do not use" until the next app start.
6. If the probe fails, the app **still ships**: 12 MP computational photography plus honest zoom, with
   a clear explanation in Settings of what the device does not allow.

## Consequences

**Positive**

- The product degrades gracefully across firmwares and regional builds.
- The dishonest outcome (a fake 108 MP file) is structurally prevented, not merely discouraged.
- The vendor code is small, reviewable, and removable.

**Negative / accepted costs**

- Two code paths for the flagship mode (vendor 108 MP vs standards/12 MP), more tests.
- The capability probe adds a short first-run step and a cache-invalidation rule on OTA.
- Some users on a build where the probe fails will not get 108 MP even if a hack might work — accepted,
  because an unstable hack is worse than an explained limitation.

## Alternatives considered

1. **Always use the vendor path when available** (reference-project behaviour) — simplest, but couples
   the app to one firmware and silently produces upscaled files in poor light. Rejected.
2. **Never use the vendor path** — safest, but abandons a genuine capability the hardware has and the
   owner asked for. Rejected as a default; retained as the fallback persona.
3. **Root-based unlocking** — explicitly excluded by product rules. Rejected.
