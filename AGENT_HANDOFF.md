# AGENT HANDOFF — AETHER

**For:** the next AI agent or engineer picking this up cold.
**As of:** 2026-12-13 · **Branch:** `arena/a11d84d5-cam` · **Phase:** 0 complete, Phase 1 next
**Read time:** 10 minutes. If you only read two sections, read §2 (hard rules) and §7 (traps).

---

## 1. What this project is, in five sentences

AETHER is an Android camera app for one phone: the Xiaomi Redmi Note 10 Pro Max (M2101K6I), which has a
108 MP Samsung ISOCELL HM2 sensor. The hard problem is that the vendor pipeline only produces genuine
108 MP (remosaiced) images under conditions it controls, and otherwise upscales a 12 MP frame — so the
project's core discipline is distinguishing the two and never lying about it. Phase 0 (research,
capability matrix, architecture, plan) is done; Phase 1 is to build a diagnostic APK and run it on the
owner's phone to replace assumptions with measurements. Video and AI are explicitly out of scope until
the still-photography engine is mature.

## 2. Hard rules (do not violate; these are product requirements)

1. **No fake 108 MP.** A 12 000 × 9 000 file may only be labelled real if verification passed. The
   default honest action is to save the true 12 MP image and explain why.
2. **No invented results.** Every number in a report must come from a run whose artefact exists. If you
   have not measured it, write "unmeasured" and say what would measure it.
3. **No AI/cloud.** No generative models, no cloud inference, no paid AI APIs, in any phase covered
   here. This is a product constraint, not a temporary one.
4. **No root, no bootloader unlock, no firmware flashing** as a prerequisite.
5. **Vendor behaviour is optional.** The app must work as a 12 MP camera if every vendor tag
   disappears (ADR-0003).
6. **Secrets never enter Git.** No keystore, passwords or tokens. The release keystore belongs to the
   owner.
7. **No unattributed code copying.** Nona is MIT and *not* vendored; if you adapt its code, update
   `NOTICE` and the source header (see `docs/nona/NONA_AUDIT.md` §7).
8. **Ask the owner only for what a human must do** (phone, keystore, decisions) — see
   `docs/OWNER_ACTIONS.md`.

## 3. Current state

| Item | State |
|---|---|
| Repository | `siddharth7435/Cam`, branch `arena/a11d84d5-cam`, admin access confirmed |
| Docs | 15 documents + 3 ADRs + tooling (see `README.md` map) |
| Code | Only `tools/validate_diagnostic_report.py` and its 28 passing unit tests. **No Android project.** |
| APK | **None built.** Sandbox has no JDK/Android SDK (see §6) |
| Device data | **None.** Owner has not run anything yet |
| GitHub | Milestones M0–M6; 14 issues (#1–#14) |
| Drive | `AETHER/` + 8 subfolders, documents uploaded and verified (`PROJECT_STATUS.md` §5/§7) |

## 4. Facts vs hypotheses (the most important table in this file)

**Established (authoritative sources, cite freely):**

- HM2: 12 000 × 9 000, 0.7 µm, 1/1.52", Nonacell 9-in-1, 2.1 µm binned [C12, C15].
- Snapdragon 732G / Spectra 350: single-shot ≤192 MP, MFNR ≤48 MP, MFNR+ZSL ≤36 MP, dual 22 MP [C1].
- Android HAL3: fixed streams at session configure time, ~3 surfaces, 1:1 request/frame [C2].
- API 31 capabilities: `ULTRA_HIGH_RESOLUTION_SENSOR` (16), `REMOSAIC_REPROCESSING` (17),
  `SENSOR_INFO_BINNING_FACTOR`, max-resolution stream map [C4, C6].
- Hardware levels and guaranteed stream combinations [C5]; DNG from RAW_SENSOR [C8].
- Diffraction: ≈2.55 µm Airy diameter at f/1.9 → 108 MP oversamples the lens ~3.6×.

**Hypotheses from one external unit (grade C — always say so):**

- 108 MP YUV reachable only via vendor session type (`0x80f3`/`0x80f5`/`0x8007`/`0x8005`) plus
  `ImageReader` usage `CPU_READ_OFTEN | 0x00100000`.
- MIUI cameraserver allowlists full-size requests by package; other clients get shrunk/rejected.
- Full-size sessions return unwritten RAW buffers; max usable RAW is 12 MP.
- Per-frame remosaic verdict `xiaomi.remosaic.detected`, gated by ISO ≤ 100, `AecLux` ≤ 230, torch off.
- Real frames read out ≈125 ms; binned ≈21 ms.
- Stock app upscales 12 MP to 12 000 × 9 000 in dim light.

**Unknown until the diagnostic runs:** everything in `docs/HARDWARE_CAPABILITY_MATRIX.md` marked U.

## 5. Decisions already made (do not re-litigate without an ADR)

- Camera2, not CameraX (ADR-0001).
- Memory-bounded streaming JPEG via libjpeg-turbo; no OpenCV initially (ADR-0002).
- Vendor path optional, probed, isolated (ADR-0003).
- Kotlin + Compose (chrome) + `SurfaceView` (preview) + NDK for kernels; no ML runtime.
- `minSdk 31` (needed for the API-31 capability path).
- Diagnostic before app.

## 6. Environment constraints in this sandbox

- **No JDK, no Android SDK, no Gradle, no adb.** `java -version` fails; `ANDROID_HOME` is unset.
- Outbound network is restricted to a small allowlist (`github.com`, `codeload.github.com`,
  `api.github.com`, `registry.npmjs.org`, `pypi.org`, `files.pythonhosted.org`). In particular
  `dl.google.com` / `maven.google.com` are **not** reachable, so a Gradle Android build will fail here
  even if a JDK is installed.
- Therefore: **build the APK in GitHub Actions** (Android SDK preinstalled) or provision a sandbox with
  SDK access. Python 3 is available and is used for the validator and analysis tooling.
- `gh` is authenticated as `siddharth7435`; `git push` works on the current branch.
- Never switch branches, never push to `main`, never rename the current branch.

## 7. Traps (each of these has already cost someone time)

1. **A 12 000 × 9 000 buffer proves nothing.** Verify with at least two independent signals. The stock
   app itself upscales.
2. **`xiaomi.remosaic.detected` is a vendor claim**, not ground truth. Corroborate with readout time and
   an in-image statistic; otherwise a firmware change turns your app into a liar.
3. **Don't hard-code 230 / ISO 100.** Those are measurements from another unit. Re-measure (probe
   D-34) and treat as configuration, not constants.
4. **Don't trust the Gallery app for quality judgements.** It may apply display-side enhancement
   (hypothesis H3, unverified). Always inspect exact 100 % crops off-device.
5. **Don't copy the frame into a Java `byte[]`.** 154.5 MiB per 108 MP frame; stream instead (ADR-0002).
6. **Don't use `Bitmap` at full resolution.** 412 MiB at 108 MP.
7. **Don't use RenderScript.** Deprecated since Android 12, being removed from AGP.
8. **Don't assume guaranteed stream combinations beyond the public tables.** A thrown
   `IllegalArgumentException` at configure time is the normal failure mode.
9. **Don't retry a vendor op mode that crashed the provider.** Mark it `DO_NOT_USE`; recover.
10. **Don't claim multi-frame 108 MP.** The ISP ceiling makes it impossible on this SoC.
11. **Don't sign anything with the debug key** for distribution, and don't ask the owner for keystore
    passwords in chat.
12. **Don't generalise from one unit.** Every report must carry the device fingerprint.
13. **Don't let scope creep in.** Video and AI are unscheduled; a new request needs the owner's
    decision and a roadmap change, not an improvisation.

## 8. Repository map

```
README.md                     project identity and document map
PROJECT_STATUS.md             what is done / blocked / next (update at every phase boundary)
AGENT_HANDOFF.md              this file (update at every handoff)
LICENSE, NOTICE               Apache-2.0; third-party attribution rules
docs/
  RESEARCH.md                 research report, findings F1–F14, open questions
  CITATIONS.md                numbered sources, graded A–D
  HARDWARE_CAPABILITY_MATRIX.md   7 domains, confidence per row, probe IDs, 4 decisive rows
  DIAGNOSTIC_APP_SPEC.md      probe catalogue D-01…D-51, schema v1, plan, runbook
  ARCHITECTURE.md             modules, state machine, stream planner, pipelines, UI
  MEMORY_PERFORMANCE_BUDGET.md     buffer arithmetic, concurrency limits, timing estimates
  COMPUTATIONAL_PHOTOGRAPHY.md     per-technique feasibility and honest limits
  TECH_STACK.md               dependency justification and rejections
  ROADMAP.md                  phases, gates G0–G6, milestones, sequencing
  RISK_REGISTER.md            24 risks, top five
  TEST_STRATEGY.md            evidence rules, test levels, synthetic fixtures, scenarios
  OWNER_ACTIONS.md            the only human-required tasks
  decisions/0001..0003        ADRs
  nona/NONA_AUDIT.md          code-level audit of the external project
  evidence/                   real logs of real runs
tools/
  validate_diagnostic_report.py    dependency-free schema validator
  fixtures/report-example.json    SYNTHETIC example (not evidence)
  tests/test_validate_diagnostic_report.py   28 tests
```

## 9. Immediate next work

**Task A — make the build possible (issue #2 prerequisite).**
Add `.github/workflows/android.yml` that sets up JDK 17 + Android SDK, runs `assembleDebug` and unit
tests, and uploads the APK + SHA-256. Add the Gradle project for the diagnostic app under `diagnose/`
(separate Gradle root or a product flavour; keep the future app's modules separate).

**Task B — implement diagnostic stages D0–D2** (issue #2): probe engine, report model (must validate
against `tools/validate_diagnostic_report.py`), static dumps for all camera IDs, session matrix.

**Task C — implement D3–D4** (issue #3): 12 MP reference captures, 108 MP attempts, classifier signals
S1–S4, synthetic tests (3× upscale must be `UPSCALED`; synthetic genuine must be `REAL`).

**Task D — hand the owner a runbook** (issue #4): build APK → Drive `APK Releases` → owner runs →
bundle in `Hardware Diagnostics` → validate → fill the matrix.

**Definition of Phase 1 done:** gate G1 in `docs/ROADMAP.md` fully checked, with artefacts.

## 10. Evidence discipline

- Every claim links a file and (where relevant) a SHA-256.
- Update `PROJECT_STATUS.md` §2 and §7 when you change anything material.
- Append real test logs to `docs/evidence/`, never fabricate them.
- When a probe contradicts a document, the document is wrong until re-measured; record the
  contradiction as a finding rather than deleting the old text.

## 11. Open questions you may be able to close

- Does the device advertise capability 16/17 and a max-resolution map? (D-23)
- Is any full-size RAW buffer populated? (D-35)
- What are the real remosaic thresholds on this firmware? (D-34)
- Can main + ultrawide stream concurrently with calibrated sync? (D-13)
- Does Xiaomi Gallery apply display-side upscaling? (H3; stock reference set, owner action A4)
- What is the actual 108 MP encode time and peak RSS? (D-49/D-50)

## 12. Updating this file

At the end of your turn: update §3 (state), §4 (facts/hypotheses), §9 (next work), and add any new trap
to §7. Keep it under ~250 lines; move detail into `docs/`.
