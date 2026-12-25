# AETHER — Test Report (2026-12-25 overnight session)

Environment available for testing: GitHub Actions runners (JDK 17,
Android SDK 35) + this sandbox (no JDK/Android SDK, egress limited to
GitHub/npm/PyPI). **No physical Redmi Note 10 Pro Max was available.**
Everything below distinguishes what was genuinely exercised from what
remains for on-device verification.

## Verified ✅

1. **Compilation (real):** `./gradlew assembleDebug` green on GitHub
   Actions — first success run 51815785929 (commit 933e6f9), repeated
   green on 51816247207 (e106886) and 51819300394 (de545c7).
   Lint also runs in CI (non-blocking report).
2. **APK integrity (real):** published APK pulled back from the
   `releases-apk` branch and inspected locally: valid zip (443 entries,
   `testzip` OK), `AndroidManifest.xml` present, `classes.dex`
   9,447,216 bytes, total 4,715,631 bytes — byte-size identical to the
   copy uploaded to Drive `AETHER/APK Releases/`.
3. **CI reproducibility:** identical green result across three separate
   runner builds of successive commits.

## Emulator smoke 🔧 (infrastructure failures, app not exercised)

Goal: install APK on API-35 emulator and confirm the process launches
and survives camera initialisation. Two attempts failed before the APK
was ever installed:

- **Attempt 1** (run 51816247207): emulator started in one step and
  awaited in later steps; the background process did not survive step
  boundaries, `adb wait-for-device` hung, job cancelled at 30 min.
- **Attempt 2** (run 51819300394): single-step design. Captured
  `emulator.log` via commit comment shows the true cause:
  `Unknown AVD name [aether]` — `avdmanager create` had failed silently
  (interactive hardware-profile prompt). Emulator binary itself ran
  (version 37.3.10.0 printed), so PATH/KVM were fine.
- **Attempt 3** (in progress at time of writing): `--device pixel_6`,
  full SDK binary paths, `-list-avds` verification with fail-fast
  logging. Result will be posted as a commit comment on that commit
  and summarised in DEVLOG.md.

Third-party emulator actions were also tried first
(`reactivecircus/android-emulator-action`): GitHub could not resolve
the action repository at all in this environment.

## Implemented but NOT physically tested 🧪

Every hardware-dependent path awaits the target device:
preview binding on the real HAL, lens switching incl. macro/front,
108MP delivered dimensions, HDR/Night burst timing and merge quality,
manual ISO/shutter/focus effects, RAW DNG validity, video recording,
MediaStore visibility in stock gallery apps, thermals under repeated
stacks. The in-app **INFO** probe + checklist in HARDWARE_REPORT.md is
the 10-minute owner verification path.

## Not tested at all (honest gaps)

- No unit/instrumented tests in repo yet (CI gate is compile + lint).
- No tests on Android versions other than compileSdk 35 tooling;
  runtime floor is minSdk 26 by API usage, unexercised below the
  emulator's API 35.
- Processing quality (noise/drag) has no ground-truth captures to
  evaluate against until the owner shoots comparison frames.

## Update — emulator smoke PASSED (attempt 4, run 51823062286)

Manual AVD config (writing aether.ini/config.ini directly, verified via
`-list-avds`) fixed the boot path. The emulator booted, `adb install`
succeeded, `MainActivity` launched via `am start -W`, and the app
process (`pidof com.aether.camera`) was alive 10 s later. This is real
runtime evidence for: installability, permission-flow entry, and
CameraX initialisation against the emulator's virtual camera.
It does **not** validate Redmi HAL behaviour (real 108 MP sizes, manual
sensor ranges, thermals) — that remains the owner's on-device checklist.
