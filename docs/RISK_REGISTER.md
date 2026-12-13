# Risk register

**Version:** 1.0 · 2026-12-13 · **Owner of the register:** AETHER engineering team; **escalation:** repository owner
Likelihood / impact: 1 (low) … 5 (high). Score = L × I. Anything ≥ 12 requires an active mitigation
before the next phase gate.

---

## A. Platform and vendor risks (existential to the headline feature)

| ID | Risk | L | I | Score | Mitigation | Early trigger | Status |
|---|---|---|---|---|---|---|---|
| R-01 | The vendor full-size session path does not work on the owner's firmware (regional build differs) | 3 | 5 | **15** | Probe before building (P1); fallback ladder; product must ship as an excellent 12 MP camera | D-31 fails | Open |
| R-02 | A MIUI update removes or changes the vendor tags/session behaviour after release | 3 | 4 | 12 | Capability probe keyed to `Build.FINGERPRINT`; features degrade, never crash; document the dependency | App update note / probe re-run after OTA | Open |
| R-03 | Passing vendor session types crashes the camera provider, affecting other apps | 3 | 4 | 12 | Isolated probe; single attempt per mode; watchdog; never default; mark mode `DO_NOT_USE` after crash | Provider restart logged | Open |
| R-04 | The HAL reports `remosaic.detected=1` for a frame that is actually upscaled (false positive) | 2 | 5 | **10** | Never trust the flag alone: readout-time distribution + in-image autocorrelation; gate requires zero false labels | Disagreement between flag and physical signals | Open |
| R-05 | No 108 MP RAW possible and no standards-based remosaic reprocessing | 4 | 3 | 12 | Accept: RAW offer is 12 MP; do not market 108 MP RAW; keep DNG path | D-23/D-35 negative | Open (expected) |
| R-06 | The remosaic gate (ISO/lux) differs on our unit, making the "assist" unreliable | 3 | 3 | 9 | Measure on device (D-34); never hard-code 230; runtime check per frame | Sweep curve differs | Open |

## B. Correctness and honesty

| ID | Risk | L | I | Score | Mitigation | Signal | Status |
|---|---|---|---|---|---|---|---|
| R-07 | The app labels an upscaled frame as real 108 MP — the one failure the project cannot tolerate | 2 | 5 | **10** | Verdict requires ≥2 independent signals; gate G3 forbids false positives; metadata records evidence | Any label/metadata mismatch in audit | Open |
| R-08 | Multi-frame merging produces ghosted or waxy images that users prefer less than a single frame | 3 | 3 | 9 | Alignment confidence gate; drop frames; A/B tests; feature flag; ship only if it wins | A/B loss | Open |
| R-09 | The "200×" UI is perceived as a claim of detail, damaging trust | 3 | 3 | 9 | Mandatory "digital" labelling, source readout, explanatory copy, no marketing language | Review of UI strings | Open |
| R-10 | EXIF/XMP audit fields are stripped or rewritten by third-party apps, weakening the audit trail | 3 | 2 | 6 | Record in app-private capture journal as well; document limitation | Field study | Open |

## C. Performance and reliability

| ID | Risk | L | I | Score | Mitigation | Signal | Status |
|---|---|---|---|---|---|---|---|
| R-11 | 108 MP encode is far slower than estimated on 2 fast cores, making the mode unusable | 3 | 4 | 12 | Streaming encoder; early benchmark in P2/P3; quality/speed tuning; progress UI; abort with clear message | Encode benchmark > 6 s | Open |
| R-12 | Out-of-memory during 108 MP capture | 2 | 4 | 8 | Single buffer, streaming encode, budget gate, no Java copies, RSS measurement in every gate | Peak RSS > 300 MiB | Open |
| R-13 | Thermal throttling or provider instability under sustained 108 MP capture | 3 | 3 | 9 | Thermal guard; duty-cycle policy; stability loop (D-37/D-38); document limits | Throttle before 20 captures | Open |
| R-14 | Camera2 lifecycle bugs (rotation, backgrounding, multi-window, call interruption) cause black previews or crashes | 3 | 3 | 9 | Explicit state machine; instrumentation tests; 200-capture soak; real-device rotation drills | Crash report / soak failure | Open |
| R-15 | JNI bugs cause native crashes that look like app bugs | 2 | 4 | 8 | Tiny JNI surface; reference implementations + equivalence tests; fuzz strip boundaries; address sanitizer in debug | Native crash | Open |

## D. Product and process

| ID | Risk | L | I | Score | Mitigation | Signal | Status |
|---|---|---|---|---|---|---|---|
| R-16 | Scope creep into video/AI before photography is solid | 3 | 4 | 12 | Roadmap gates; phases P7/P8 unscheduled by design; owner approval required to change | New request mid-phase | Open |
| R-17 | Owner cannot perform device testing (time, trips, no tripod/computer) | 3 | 4 | 12 | Diagnostic is standalone (no PC needed); paper chart PDF; short runbook; every owner action has an alternative | Missed runbook step | Open |
| R-18 | Results depend on one physical unit and cannot be generalised | 3 | 2 | 6 | Document device fingerprint everywhere; never claim generality; keep probes reusable | — | Accepted |
| R-19 | Legal/licensing: adapting MIT/BSD code without attribution, or shipping vendor binaries | 2 | 4 | 8 | NOTICE discipline; no vendor blobs; audit before merge; licence check in CI | Dependency review | Open |
| R-20 | Signing-key handling: debug-signed distribution, or a leaked keystore | 2 | 5 | **10** | Owner-held keystore; no key material in repo; documented rotation | Release checklist | Open |
| R-21 | Firmware/HAL differences make a previously passing test fail after an OTA | 3 | 3 | 9 | Fingerprint-keyed expectations; re-run G1 after any OTA | OTA installed | Open |

## E. Research-specific uncertainty

| ID | Risk | L | I | Score | Mitigation |
|---|---|---|---|---|---|
| R-22 | The audited project's findings are wrong or unit-specific and we plan around them | 3 | 3 | 9 | Treat all grade-C findings as hypotheses; P1 probes every one; record contradictions as findings |
| R-23 | Xiaomi Gallery display enhancement confounds visual comparisons | 3 | 2 | 6 | Compare off-device crops; never judge quality from the Gallery app |
| R-24 | We cannot distinguish "genuine remosaic" from "very good vendor upscaling" with our tests | 2 | 4 | 8 | Use ≥3 signals including physical readout time and MTF on a chart; allow `AMBIGUOUS`; no claim without two agreeing signals |

---

## Top five, in plain language

1. **The vendor path may not exist on this build** (R-01). Answer first, before writing app code.
2. **We might mislabel an upscaled frame** (R-04/R-07). That is the one error that would make the
   product dishonest; the architecture exists to prevent it.
3. **Encoding 108 MP might be too slow** (R-11) on two fast cores. Measure early.
4. **The owner may not be able to run device tests** (R-17). Every test must be quick, standalone and
   documented.
5. **Scope creep into AI/video** (R-16) would stop this from becoming a camera.

## Review cadence

- Re-score after every phase gate.
- Any new gate failure becomes a risk row within the same commit that records the failure.
- No risk may be closed by assertion: closure requires evidence (a probe result, a benchmark, a test).
