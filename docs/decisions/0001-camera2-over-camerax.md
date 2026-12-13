# ADR 0001 — Use Camera2 directly instead of CameraX

- **Status:** Accepted
- **Date:** 2026-12-13
- **Deciders:** AETHER engineering team (autonomous)
- **Related:** [../TECH_STACK.md](../TECH_STACK.md) §2, [../ARCHITECTURE.md](../ARCHITECTURE.md) §5

## Context

Android offers two supported camera APIs: Camera2 (low-level, since API 21) and CameraX (Jetpack
wrapper). Google recommends CameraX unless an app "requires specific, low-level features from Camera2"
[C7]. AETHER's central feature — obtaining a genuine 12 000 × 9 000 capture on a device whose vendor
camera service restricts that size — requires:

1. a **custom session type**: `SessionConfiguration(sessionType, …)`, where the vendor accepts
   operating modes such as `0x80f3` as the session type (undocumented, device-specific);
2. **consumer usage flags** on the output `ImageReader`
   (`HardwareBuffer.USAGE_CPU_READ_OFTEN | 0x00100000`) to survive MIUI's cameraserver size check;
3. **vendor metadata keys** read/written by name (`xiaomi.remosaic.detected`, `AecLux`, …);
4. **physical camera enumeration** and per-physical stream targeting;
5. **RAW/DNG** control and manual 3A for the computational engine.

## Decision

Implement a dedicated Camera2 engine in `:camera-core`, with a `:camera-vendor` adapter for vendor
extensions. Do not use CameraX.

## Consequences

**Positive**

- Full control of session type, streams, usage flags, request keys, and metadata.
- Direct access to `TotalCaptureResult` for the verification signals (skew, vendor flags).
- No abstraction layer to fight when a device quirk appears.
- The same engine serves the diagnostic APK.

**Negative / accepted costs**

- We own the lifecycle: device open/close, session reconfigure, timeouts, provider restarts,
  orientation, and multi-window.
- We must encode the guaranteed stream-combination rules ourselves (and test them).
- More code and more tests than CameraX. Estimated 1.5–2× the camera-layer effort.

**Mitigations**

- Single camera thread, explicit state machine, hard timeouts, watchdog, and JVM-testable planner.
- A documented fallback ladder so that a rejected configuration degrades instead of failing.
- If, in future, a second device family is supported, a CameraX-based "compatibility" implementation
  can sit behind the same `:camera-core` SPI.

## Alternatives considered

1. **CameraX only** — cannot express (1)–(4). Rejected.
2. **CameraX with an escape hatch to Camera2** — two lifecycles and two state machines on one device;
   complexity without benefit. Rejected.
3. **Vendor SDK** — not public/licensed; would violate the "no vendor privilege" rule. Rejected.
