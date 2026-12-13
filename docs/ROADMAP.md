# AETHER roadmap, gates and acceptance criteria

**Version:** 1.0 · 2026-12-13
**Rule:** a phase is complete only when its **gate** is evidenced in the repository and in
`AETHER/Testing and Benchmarks` on Drive. "Looks good on my phone" is not evidence.

Estimates are in *working sessions*, not calendar promises, and are explicitly marked as estimates.

---

## Phase overview

| Phase | Name | Objective | Gate | Est. |
|---|---|---|---|---|
| **P0** | Foundation | Verified repo, Drive, research, capability matrix, architecture, diagnostic spec | G0 (documentation review) | **done** |
| **P1** | Diagnose | Build and run the diagnostic APK on the owner's device; settle the capability matrix | G1 (evidence bundle validates; decisive rows answered) | 3–5 sessions |
| **P2** | Camera MVP | 12 MP photo app: preview, JPEG, manual controls, RAW DNG, memory-safe pipeline | G2 (reliability + latency) | 4–6 sessions |
| **P3** | Real 108 MP | Vendor 108 MP capture with verification, honest labelling, 3× crop | G3 (verdict accuracy + stability) | 4–6 sessions |
| **P4** | Computational | Night/denoise, HDR exposure fusion, RAW develop pipeline | G4 (quality metrics + latency) | 6–10 sessions |
| **P5** | Zoom | 2× SR, crop zoom, labelled Space Zoom UI to 200× | G5 (honesty + measured gain) | 4–6 sessions |
| **P6** | Release polish | Performance, accessibility, onboarding, release signing, docs | G6 (release checklist) | 3–5 sessions |
| **P7** | Video | Deferred; separate design phase | — | not scheduled |
| **P8** | AI | Deferred; requires explicit owner decision and a new policy | — | not scheduled |

---

## P0 — Foundation (complete)

**Delivered**

- Repository with README, licence, notice, `.gitignore`, and 15 documents.
- Research report with graded citations; Nona audit at a pinned commit.
- Hardware capability matrix with explicit confidence levels.
- Diagnostic APK specification with a probe catalogue and report schema.
- Architecture, memory budget, computational feasibility, tech stack, ADRs, risk register, test
  strategy, owner actions, status and handoff documents.
- Drive `AETHER/` with the eight required subfolders, uploads verified.

**Gate G0**

- [x] Every hardware claim has a source or an explicit "Unknown".
- [x] No benchmark, test or build is claimed without an artefact.
- [x] Repo builds nothing yet by design; no camera app code committed.
- [ ] Owner review (this is the human step that closes P0).

---

## P1 — Diagnose (next)

**Objective:** replace every Unknown in the capability matrix with a measured value on the owner's
phone.

**Deliverables**

1. `AETHER Diagnose` APK (stages D0–D5 per [DIAGNOSTIC_APP_SPEC.md](DIAGNOSTIC_APP_SPEC.md) §9).
2. Unit tests (JVM) for report model, validator, stream planner and the verdict classifier on synthetic
   fixtures; CI green.
3. First validated evidence bundle uploaded to Drive (`Hardware Diagnostics`).
4. A filled-in copy of the capability matrix for the owner's firmware, with `Verified (own device)`
   rows.

**Gate G1** — all must hold:

- [ ] APK installs on the device and runs D-01…D-25 without the app crashing.
- [ ] Exported bundle passes `tools/validate_diagnostic_report.py` with zero errors.
- [ ] Report includes `Build.FINGERPRINT`, MIUI version, HAL version, `memoryClass`, and full stream
      tables for at least the public IDs.
- [ ] The four decisive rows are answered or explicitly marked unanswerable:
      D-23 (max-res/remosaic capability), D-31 (108 MP YUV reachable), D-35 (full-size RAW content),
      D-37 (stability).
- [ ] Real-vs-upscaled classifier reaches **100 % correct** on synthetic fixtures (3× upscaled must be
      `UPSCALED`; synthetic genuine must be `REAL`) and produces an `AMBIGUOUS` verdict rather than a
      guess on borderline synthetic cases.
- [ ] At least one 12 MP and one 108 MP capture (if reachable) are analysed with signals recorded,
      with 100 % crops retained.
- [ ] Findings are written into [RESEARCH.md](RESEARCH.md) with the owner's fingerprint attached.

**Risks:** provider crashes; owner time; inability to print a test chart (paper chart PDF provided as
a fallback; any high-contrast printed text works for the first pass).

---

## P2 — Camera MVP (12 MP)

**Objective:** the best simple 12 MP camera this platform can run, with zero crashes and no memory
surprises.

**Scope**

- Camera2 engine, stream planner, state machine, watchdog.
- Compose UI: viewfinder, mode chips (12 MP / RAW), zoom 1×–3× (crop only), AE/AF, exposure
  compensation, shutter, gallery peek, settings.
- JPEG encode via streaming libjpeg-turbo; 12 MP DNG via `DngCreator`.
- MediaStore writes, EXIF, orientation, volume-key shutter, haptics.
- Memory pool + budget gate; `onTrimMemory` handling.

**Gate G2** — all must hold:

- [ ] 200 consecutive 12 MP captures in a scripted scenario: **0 app crashes, 0 lost files,
      0 open-`Image` leaks**.
- [ ] Shutter→file-visible p50 < 800 ms, p95 < 1.5 s (measured, n ≥ 50, reported as a distribution).
- [ ] Peak RSS < 120 MiB in the 12 MP path (measured).
- [ ] Cold start to interactive < 1.5 s; preview ≥ 28 fps sustained on the device.
- [ ] Camera provider restart (induced by opening the camera from another app) recovers automatically
      in < 3 s with no user-visible error beyond a toast.
- [ ] DNG opens in darktable/RawTherapee with correct colour and orientation.
- [ ] Unit tests cover planner and coordinator state machine; CI green; APK hash published.
- [ ] Accessibility pass: 48 dp targets, content descriptions, screen-reader labels on all controls.

---

## P3 — Real 108 MP

**Objective:** the honest 108 MP mode.

**Scope**

- Vendor capability probe + cache (from P1 results).
- 108 MP session implementation behind the vendor SPI (if G1 says it is reachable).
- Verification before save: vendor flag + readout distribution + in-image signal.
- Streaming encode of 12 000 × 9 000.
- 3× mode = centre 4 000 × 3 000 of a verified-real frame.
- Honest fallback: save 12 MP, tell the user why, offer the exposure assist based on **measured**
  thresholds.
- Metadata: `aether.capture`, `aether.source`, `aether.opMode`, `aether.skewMs`.

**Gate G3** — all must hold:

- [ ] 100-capture stability run: app crash-free; provider restarts ≤ 1 per 100 and always recovered.
- [ ] **Zero false "REAL" labels** on a set that includes deliberately forced upscaled captures
      (target: 0/50 false positives; false negatives allowed up to 10 % and must be labelled AMBIGUOUS).
- [ ] On a controlled chart scene in good light, a REAL capture shows measurably higher MTF50 than the
      same scene's 12 MP capture upscaled 3× (margin agreed before the test, ≥ 15 %).
- [ ] 108 MP encode p50 < 4 s, peak RSS < 300 MiB (measured).
- [ ] Every saved 108 MP file's label is reproducible from the evidence bundle.
- [ ] If vendor path is unreachable on the owner's build: the app ships 12 MP-only with an explicit,
      tested explanation and G3 is recorded as **not achievable on this firmware**.

---

## P4 — Computational photography

**Objective:** night and HDR that visibly beat a single frame, with no ghosting surprises.

**Scope:** global alignment, tile merge, temporal denoise, exposure fusion HDR, RAW develop pipeline,
feature flags, per-shot timing metadata.

**Gate G4** — all must hold:

- [ ] Synthetic benchmark: 6-frame merge reduces σ ≥ 1.5× versus single frame at equal exposure, with
      SSIM ≥ 0.98 against the clean reference.
- [ ] Real scene, hand-held, 10 shots: no ghosting flagged by two reviewers in > 1 of 10; capture +
      merge p95 < 5 s.
- [ ] HDR: ≥ 1.5 EV of highlight detail recovered on a controlled high-contrast scene; ΔE (mid-tone
      patches) < 3.
- [ ] RAW pipeline output opens correctly; no maze artefacts at 100 % on a resolution chart.
- [ ] All features can be disabled by flag without affecting P2 quality or latency gates.
- [ ] Memory gate re-verified (peak < 160 MiB in burst mode).

---

## P5 — Zoom and Space Zoom

**Objective:** the most honest zoom UI in any camera app, with real gains where they exist.

**Gate G5**

- [ ] 2× SR on 8-frame input beats Lanczos upsampling of a single frame in a blind A/B (≥ 70 % wins,
      n ≥ 20 comparisons), or is labelled experimental and disabled by default.
- [ ] Every zoom level displays its source (native crop / 108 MP crop / SR / digital) and output
      resolution.
- [ ] At 200×, the UI states "digital magnification — no additional detail"; the saved file is the
      largest honest crop, and metadata records the source.
- [ ] No zoom level can produce a file whose metadata claims optical or sensor detail it does not have.

---

## P6 — Release polish

**Gate G6**

- [ ] Release APK signed with the **owner's** keystore; SHA-256 published; install verified on device.
- [ ] Reproducible build: same commit + toolchain ⇒ identical APK bytes (or a documented, justified
      difference), recorded in the build log.
- [ ] Crash-free sessions ≥ 99.5 % over a 7-day owner trial (self-reported, recorded as such).
- [ ] Battery/temperature: 100 mixed captures without thermal shutdown; documented behaviour.
- [ ] User-facing documentation: quick start, what 108 MP really means, limitations, privacy.
- [ ] Drive `APK Releases` and GitHub Release both carry the APK, hash and release notes.

---

## Milestones (GitHub)

| Milestone | Bundles | Exit |
|---|---|---|
| M0 Foundation | P0 docs | Owner review |
| M1 Device truth | P1 | G1 |
| M2 Reliable camera | P2 | G2 |
| M3 Honest 108 MP | P3 | G3 |
| M4 Computational | P4 | G4 |
| M5 Zoom | P5 | G5 |
| M6 Release | P6 | G6 |

## Sequencing rules

1. No phase starts before the previous gate is *evidenced*, except:
   - UI design work for P2 may start while P1 runs;
   - synthetic-fixture work for P4 may start during P2 (it needs no device).
2. Any change to a gate criterion must be recorded as an ADR with a reason, not edited silently.
3. If a gate fails, the phase stays open and the failure becomes an entry in the risk register.

## Proposed schedule (estimates, not promises)

| | Sessions |
|---|---|
| P1 | 3–5 |
| P2 | 4–6 |
| P3 | 4–6 |
| P4 | 6–10 |
| P5 | 4–6 |
| P6 | 3–5 |
| **Total** | **24–38 working sessions** |

The dominant uncertainty is not coding; it is how much of the vendor behaviour survives on the owner's
firmware, which P1 answers.
