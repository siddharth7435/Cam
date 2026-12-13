# AETHER

**A computational photography camera for the Xiaomi Redmi Note 10 Pro Max (M2101K6I).**

AETHER is an Android camera built photography-first: an honest 108 MP capture path, a memory-safe
multi-frame engine, a minimalist premium UI, and no dependence on generative AI, cloud AI or paid
AI services. Video and AI are deliberately deferred.

| | |
|---|---|
| Target device | Xiaomi Redmi Note 10 Pro Max, model **M2101K6I**, codename `sweetin`, Snapdragon 732G (SM7150-AC), 6 GB RAM, stock MIUI/HyperOS |
| Main sensor | Samsung ISOCELL **HM2** (S5KHM2), 108 MP, 12 000 × 9 000, 0.7 µm, 1/1.52", Nonacell 9-in-1 |
| Deliverable | Sideloadable Android APK |
| Repository | https://github.com/siddharth7435/Cam |
| Drive archive | https://drive.google.com/drive/folders/1qMSzO8BgYuksOUIeiQnrkCsH_7lpqOw_ |
| Current phase | **Phase 0 — research, architecture and hardware diagnostics. No camera application code yet.** |

> **Status honesty.** Nothing in this repository has been tested on the owner's physical phone yet.
> Every hardware claim carries an explicit confidence level in
> [docs/HARDWARE_CAPABILITY_MATRIX.md](docs/HARDWARE_CAPABILITY_MATRIX.md). The one thing that will
> settle them is the diagnostic APK described in
> [docs/DIAGNOSTIC_APP_SPEC.md](docs/DIAGNOSTIC_APP_SPEC.md).

---

## Why this project is hard

The phone has a genuine 108 MP sensor, but the vendor camera stack only exposes the full-resolution
remosaic path under conditions it controls. A third-party app that asks Camera2 for 12 000 × 9 000
is, on the evidence gathered so far, usually handed a 12 MP frame that has been upscaled — with a
108 MP file name. Distinguishing real sensor detail from upscaling is therefore a first-class
product requirement, not a debugging detail.

Three separate layers decide what an app can get:

1. **Public Camera2 stream tables** — what sizes and formats the device advertises.
2. **The vendor camera service and HAL** — MIUI's cameraserver size checks, Qualcomm CHI operating
   modes, and whether the remosaic node runs.
3. **The sensor and ISP budget** — Snapdragon 732G / Spectra 350 can do a single 192 MP still or
   48 MP with multi-frame noise reduction, but not both at once. Multi-frame processing at 108 MP is
   not available; multi-frame processing at 12 MP is.

## Documentation map

| Document | What it answers |
|---|---|
| [PROJECT_STATUS.md](PROJECT_STATUS.md) | What is done, what is blocked, what is next, with evidence |
| [AGENT_HANDOFF.md](AGENT_HANDOFF.md) | Everything the next agent must know to continue safely |
| [docs/RESEARCH.md](docs/RESEARCH.md) | The research report: sensor, ISP, HAL, Xiaomi pipeline, third-party access, remosaicing |
| [docs/HARDWARE_CAPABILITY_MATRIX.md](docs/HARDWARE_CAPABILITY_MATRIX.md) | Every capability with a confidence level and its evidence |
| [docs/nona/NONA_AUDIT.md](docs/nona/NONA_AUDIT.md) | Audit of the Nona 108 MP project: code, licence, method, reproducibility |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Proposed application architecture and data flow |
| [docs/DIAGNOSTIC_APP_SPEC.md](docs/DIAGNOSTIC_APP_SPEC.md) | Diagnostic APK specification and implementation plan |
| [docs/COMPUTATIONAL_PHOTOGRAPHY.md](docs/COMPUTATIONAL_PHOTOGRAPHY.md) | Feasibility of HDR, night, denoise, alignment, super-resolution, zoom |
| [docs/MEMORY_PERFORMANCE_BUDGET.md](docs/MEMORY_PERFORMANCE_BUDGET.md) | Buffer arithmetic and concurrency limits for 6 GB RAM |
| [docs/TECH_STACK.md](docs/TECH_STACK.md) | Language, framework and dependency decisions with justification |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Phases, test gates, milestones, measurable acceptance criteria |
| [docs/RISK_REGISTER.md](docs/RISK_REGISTER.md) | Risks with likelihood, impact, mitigation and trigger |
| [docs/TEST_STRATEGY.md](docs/TEST_STRATEGY.md) | Test levels, evidence retention, reproducibility rules |
| [docs/OWNER_ACTIONS.md](docs/OWNER_ACTIONS.md) | The list of things only the owner can do with the phone |
| [docs/CITATIONS.md](docs/CITATIONS.md) | Numbered sources used by the research documents |
| [docs/decisions/](docs/decisions/) | Architecture decision records |

## Repository conventions

- `docs/` holds durable documents; `tools/` holds analysis and validation scripts (no app code yet).
- `docs/nona/` contains AETHER's own analysis of the third-party Nona project. No Nona source code is
  vendored into this repository.
- Every claim about hardware or firmware carries a confidence level:
  **Verified (authoritative)** · **Verified (external device evidence)** · **Reported (unverified on our device)** · **Suspected** · **Unverified**.
- Benchmarks, test results and APKs are only ever recorded after they have actually run, with the
  evidence path and a hash.
- No credentials, keystores or API keys are committed. The future release keystore is held by the
  owner (see [docs/OWNER_ACTIONS.md](docs/OWNER_ACTIONS.md)).

## Licence

Project code is licensed under Apache-2.0 (see [LICENSE](LICENSE)). Third-party research is cited,
not copied; attribution obligations are tracked in [NOTICE](NOTICE).
