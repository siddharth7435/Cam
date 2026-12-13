# PROJECT STATUS — AETHER

**Snapshot:** 2026-12-13 · **Branch:** `arena/a11d84d5-cam` · **Phase:** 0 complete, Phase 1 ready to start
**Prepared by:** autonomous founding engineering team
**Repository:** https://github.com/siddharth7435/Cam
**Drive:** https://drive.google.com/drive/folders/1qMSzO8BgYuksOUIeiQnrkCsH_7lpqOw_

---

## 1. One-paragraph state

Phase 0 is complete. The repository now contains a graded research report on 108 MP capture for the
Redmi Note 10 Pro Max, a code-level audit of the external Nona project, a hardware capability matrix in
which every claim carries a confidence level, a diagnostic-APK specification designed to settle the
unknowns, an application architecture, a memory budget, a computational-photography feasibility study,
a technology-stack justification with ADRs, a phased roadmap with measurable gates, a risk register, a
test strategy and the owner-action list. A dependency-free validator for the future diagnostic evidence
bundle is implemented with **28 passing unit tests**. **No camera application code has been written, no
APK has been built, and nothing has been tested on the owner's phone.** That is deliberate.

## 2. What was actually done (with evidence)

| # | Work | Commit | Evidence / verification |
|---|---|---|---|
| 1 | Repository scaffolding: README, Apache-2.0 licence, NOTICE with attribution rules, `.gitignore` | `2fabe15` | commit; `git log` |
| 2 | Research report, graded citations, Nona audit | `fcee358` | `docs/RESEARCH.md`, `docs/CITATIONS.md`, `docs/nona/NONA_AUDIT.md` |
| 3 | Capability matrix, diagnostic APK specification | `85e83c1` | `docs/HARDWARE_CAPABILITY_MATRIX.md`, `docs/DIAGNOSTIC_APP_SPEC.md` |
| 4 | Application architecture, memory and performance budget | `3a68816` | `docs/ARCHITECTURE.md`, `docs/MEMORY_PERFORMANCE_BUDGET.md` |
| 5 | Computational feasibility, tech stack, three ADRs | `0e55a89` | `docs/COMPUTATIONAL_PHOTOGRAPHY.md`, `docs/TECH_STACK.md`, `docs/decisions/` |
| 6 | Roadmap with gates, risk register, test strategy, owner actions | `be0645a` | `docs/ROADMAP.md`, `docs/RISK_REGISTER.md`, `docs/TEST_STRATEGY.md`, `docs/OWNER_ACTIONS.md` |
| 7 | Diagnostic report validator + fixtures + 28 unit tests | `9071e30` | `tools/validate_diagnostic_report.py`, `tools/tests/`, `docs/evidence/2026-12-13-validator-tests.md` |
| 8 | GitHub milestones M0–M6 and 14 issues | — | `gh issue list`, `gh api repos/siddharth7435/Cam/milestones` |
| 9 | Drive `AETHER/` with 8 subfolders and document uploads | — | listed and verified in §5 |

### Verifications that were really performed

- [x] GitHub access: `gh auth status` → logged in as `siddharth7435`; repo permission `ADMIN`;
      default branch `main`; branch `arena/a11d84d5-cam` pushed successfully.
- [x] Repository inspected before changes: single initial commit `b947298`, one 5-byte README.
- [x] Nona project cloned and read at commit `d795d6b8d7f61cd9ad12196e633fed27e50e6457`; licence, build
      files and nine source files examined.
- [x] `python3 -m unittest discover -s tools/tests -v` → **28 tests, OK** (log retained).
- [x] `python3 tools/validate_diagnostic_report.py tools/fixtures/report-example.json` → 0 errors,
      0 warnings, exit 0.
- [x] Google Drive: `AETHER` folder created, 8 subfolders created, uploads verified by listing (§5).

### Things that are NOT done, and are not claimed

- [ ] No Android app, no diagnostic APK, no Gradle project, no CI workflow yet.
- [ ] No capture, no image, no benchmark, no memory measurement, no thermal measurement.
- [ ] Nothing tested on the physical device; no device fingerprint known yet.
- [ ] No Drive-hosted APK exists (the `APK Releases` folder is empty by design).
- [ ] No owner keystore; no release signing.

## 3. Blockers

| ID | Blocker | Blocks | Owner action |
|---|---|---|---|
| B1 | No Android SDK/JDK in the current sandbox, and outbound network is restricted to a few hosts (not `dl.google.com`/`maven.google.com`), so a Gradle/Android build cannot run here | Building the diagnostic APK in-sandbox | Prefer **GitHub Actions** (has Android SDK); alternatively provision a sandbox with SDK access |
| B2 | Physical-device measurements | Capability matrix unknowns, all quality gates | [OWNER_ACTIONS.md](docs/OWNER_ACTIONS.md) A2/A3 |
| B3 | Firmware identity unknown | Vendor-path planning | A1 |
| B4 | Release keystore | Any public APK | A5 (not needed until P6) |

**B1 is a real engineering constraint, not a guess:** `java`, `javac`, `gradle`, `adb` and `sdkmanager`
are absent (`which` returns nothing; `java -version` fails), and `ANDROID_HOME` is unset.

## 4. Next tasks, in order

1. **Set up the Android build path** — either provision a sandbox with the Android SDK and JDK 17, or
   add a GitHub Actions workflow that builds the diagnostic APK and publishes it as a workflow
   artefact. Publish the APK to Drive `AETHER/APK Releases` with a SHA-256.
2. **Implement diagnostic stages D0–D2** (issue #2): scaffold, probe engine, JSON report, static dumps,
   session matrix. Unit tests first.
3. **Implement stages D3–D4** (issue #3): reference captures, 108 MP matrix, verdict classifier, with
   synthetic tests proving the classifier catches a 3× upscale.
4. **Owner runs the APK** (issue #4, owner actions A1–A3); agent validates the bundle, fills the
   capability matrix, updates the research report with the owner's fingerprint.
5. Only then start P2 (camera MVP) — and only if G1 passes.

## 5. Drive archive

Root: https://drive.google.com/drive/folders/1qMSzO8BgYuksOUIeiQnrkCsH_7lpqOw_

| Subfolder | ID | Contents |
|---|---|---|
| Research | `1OtyalAiabFvAGL9RlQ5hAshibO7Kbimh` | **Uploaded & verified:** `AETHER-RESEARCH-v1.0.md` (`16qvkM8eTGIWAXzzh4hjVLfIFHCLSrpfB`, 28 777 B), `AETHER-CITATIONS.md` (`1ef2lWcjMEtlCoJlWEIGhO6dxXBMyFk3b`, 7 184 B). **Pending:** `NONA-AUDIT.md` |
| Hardware Diagnostics | `1cqJfrk9s_xD4ADbbykmX3iIv71jkNXbQ` | **Pending upload:** HARDWARE-CAPABILITY-MATRIX-v1.0.md, DIAGNOSTIC-APP-SPEC-v1.0.md |
| Architecture | `1tIkEN4P0dymFE42guR18nsoaJK111XQr` | **Pending upload:** ARCHITECTURE, MEMORY-PERFORMANCE-BUDGET, TECH-STACK, ADRs 0001–0003 |
| Development Reports | `1QBXVkLowDZ239yTTfe9QWccwNLfU0IwP` | **Pending upload:** PROJECT-STATUS, AGENT-HANDOFF |
| Testing and Benchmarks | `1EQrSMBAO56NJsRdFp6P9wi4QbDZjSPhY` | **Pending upload:** TEST-STRATEGY, validator test evidence, validator source + tests |
| APK Releases | `1bZltlLK0y2i_O0_SXRa4pRpTBPKIFfcy` | *empty — no APK has been built* |
| Documentation | `13IRfC2EgDiQ4WtntPDP_QJQwxUO1pl8_` | **Pending upload:** README, ROADMAP, RISK-REGISTER, OWNER-ACTIONS, COMPUTATIONAL-PHOTOGRAPHY |
| Backups | `1BIExBxZzxXeaR9S_mWGz26-IRiX9wy4h` | **Pending upload:** `AETHER-Foundation-v1.0.zip` (whole Phase 0 pack, 27 files, 116 KB) |

**Important honesty note.** The Drive connector accepted **two** document uploads in this session and
then rate-limited further transfers ("Merge is rate-limiting file uploads"). The folder structure is
fully created and verified (8/8 subfolders, listed by ID). The remaining document uploads and the ZIP
are **queued, not done**. They are not claimed as uploaded anywhere in this repository.

To complete the sync (next session, or after the rate limit clears), run from the repository root:

```bash
# one file per upload; the connector allows a small number per session
# Research:        docs/nona/NONA_AUDIT.md
# Hardware:        docs/HARDWARE_CAPABILITY_MATRIX.md  docs/DIAGNOSTIC_APP_SPEC.md
# Architecture:    docs/ARCHITECTURE.md  docs/MEMORY_PERFORMANCE_BUDGET.md  docs/TECH_STACK.md
#                  docs/decisions/0001-camera2-over-camerax.md  …0002  …0003
# Documentation:   README.md  docs/ROADMAP.md  docs/RISK_REGISTER.md
#                  docs/OWNER_ACTIONS.md  docs/COMPUTATIONAL_PHOTOGRAPHY.md
# Reports:         PROJECT_STATUS.md  AGENT_HANDOFF.md
# Testing:         docs/TEST_STRATEGY.md  docs/evidence/2026-12-13-validator-tests.md
# Backups:         docs/evidence/AETHER-Foundation-v1.0.zip
```

The ZIP is generated (not committed) with SHA-256
`13f7ff6613191bc5f7cb677944772b12df40682864b58e8f015f2e0e5bc0bfed` and a `FILE-MANIFEST.txt` inside.
Regenerate it with the `zip` command documented in `docs/TEST_STRATEGY.md` §7 if it is lost.

## 6. Key technical conclusions (for quick reading)

1. The HM2 is a genuine 108 MP Nonacell sensor; default output is 9-in-1 binned 12 MP.
2. Remosaicing happens inside the vendor HAL. On external evidence it is gated by ISO ≤ 100 and
   `AecLux` ≤ 230 with the torch off, per frame.
3. A 12 000 × 9 000 file dimension is **not** evidence of 108 MP detail — the stock app itself upscales
   in dim light.
4. Full-resolution RAW is probably unavailable; the largest usable RAW is 12 MP.
5. Android 12's `REMOSAIC_REPROCESSING` + `ULTRA_HIGH_RESOLUTION_SENSOR` capabilities may provide a
   standards-based true-108 MP raw path — **unknown on this device, highest-priority probe**.
6. The SoC allows 192 MP single-shot but only 48 MP with multi-frame noise reduction, so multi-frame
   computational work belongs at 12 MP.
7. Diffraction (≈2.55 µm spot vs 0.7 µm pixels) caps useful detail near the 3× crop; 200× is honest
   digital magnification only.

## 7. Drive sync log

| Date | Action | Result |
|---|---|---|
| 2026-12-13 | Created root + 8 subfolders | 9 folders; IDs in §5; verified by `list_files` (8 children under root) |
| 2026-12-13 | Uploaded two research documents | Verified by `list_files` in the Research folder: 2 files, sizes match local files |
| 2026-12-13 | Further uploads (10 documents + ZIP) | **Blocked by connector rate limit**; queued per §5. Retry with one or two files per session |
