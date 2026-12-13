# Actions that genuinely require the owner

**Version:** 1.0 · 2026-12-13
Everything an autonomous agent can do has been done. The list below contains only actions that require
the physical phone, the owner's account, or a human decision. Each item states **why**, **how long**,
and **what to send back**.

---

## Blocking now (needed before Phase 1 can finish)

### A1. Confirm the exact firmware build (2 minutes)

**Why:** every vendor finding is firmware-specific. The diagnostic records this automatically, but
knowing it now prevents planning around the wrong branch.

**How:** Settings → About phone → MIUI version (tap for details) → copy the version string, Android
version, and Security patch level. Or run on a computer:

```bash
adb shell getprop ro.build.fingerprint
adb shell getprop ro.miui.ui.version.name
adb shell getprop ro.build.version.security_patch
```

**Send back:** the four strings, verbatim.

---

### A2. Install and run `AETHER Diagnose` (15 minutes)

**Why:** the four decisive unknowns (capability matrix §9) can only be measured on the device. This
single run decides whether AETHER ships a genuine 108 MP RAW path, a vendor 108 MP path, or a
best-in-class 12 MP camera.

**How:**

1. Wait for the signed `AETHER-Diagnose-0.1.0-debug.apk` link (will be posted to `AETHER/APK Releases`).
2. Copy the APK to the phone, open it, allow "install unknown apps" for the file manager when MIUI asks.
3. Open AETHER Diagnose → allow **Camera** only. No other permission is requested or needed.
4. Tap **Run safe probes** (D-01 … D-25). ≈2 minutes. It does not write to your gallery.
5. Tap **Export bundle**, then share the ZIP to Google Drive → `AETHER / Hardware Diagnostics`.

**Send back:** confirmation that the ZIP is in Drive (or the file itself).

**If installation fails:** record the error text and MIUI's exact message; do not disable security
features.

---

### A3. Optional but valuable: controlled capture set (30–40 minutes)

**Why:** image-quality gates (G3/G4/G5) need a scene that does not move and light that does not change.
Without it we can only measure capability, not quality.

**How:**

1. Print `AETHER/test-chart/resolution-chart-A4.pdf` (generated in Phase 1) on plain A4 at 100 % scale.
   If a printer is unavailable, any page of dense printed text plus a coin and a ruler works for a
   first pass.
2. Tape it to a wall at eye height, flat, no glare from a window or lamp.
3. Prop the phone on something rigid (books are fine) at ~1 m, square to the chart.
4. In AETHER Diagnose → **Run full-resolution experiments** → follow the on-screen prompts (it will ask
   for 12 MP, then 108 MP, then the exposure sweep).
5. Export the bundle to the same Drive folder.

**Send back:** the bundle, plus one sentence about the lighting ("single ceiling lamp", "daylight from
left window", etc.).

---

### A4. A short "stock app vs AETHER" reference set (15 minutes)

**Why:** to test the hypothesis that Xiaomi's Gallery display enhancement contributes to the perceived
108 MP detail (research hypothesis H3). We need the stock app's own files.

**How:** in the **stock** camera app, on the same tripod scene:

1. Take one 108 MP photo and one 12 MP photo of each of: the chart, a textured object, a page of text.
2. Do not crop or edit them. Do not open them in the Gallery before copying (to avoid any cache effects).
3. Copy the original files (not screenshots) into `AETHER / Hardware Diagnostics / stock-reference/`.

**Send back:** the files and the mode used.

---

## Needed before release (not before Phase 2)

### A5. Provide a release signing keystore (10 minutes + secure storage)

**Why:** the audited reference project distributes APKs signed with the public Android debug key, which
anyone can forge. AETHER must not.

**How (on your own computer, never in chat):**

```bash
keytool -genkeypair -v -keystore aether-release.jks -alias aether \
  -keyalg RSA -keysize 4096 -validity 10000
```

Store the keystore and its passwords somewhere safe (password manager + offline copy). Provide them to
the build only through environment variables / a local `keystore.properties` that is git-ignored.

**Send back:** confirmation that the keystore exists and that you can build with it. **Never send the
password or the file itself through chat.**

---

### A6. Approve the public-release posture (decision, 2 minutes)

**Why:** a camera app that reads a vendor pipeline may attract questions.

**Decide:**

- repository visibility for the source (public is fine — no secrets are in it);
- whether APKs are published on GitHub Releases, Drive, or both;
- the licence/attribution wording you want on the About screen;
- a disclaimer that AETHER is not affiliated with Xiaomi, Samsung or Qualcomm.

---

## Only if a problem appears

### A7. Log capture (5 minutes) — when something fails

```bash
adb logcat -c
# reproduce the failure, then
adb logcat -d > aether-log.txt
```

Filter for `Camera`, `CHI`, `cameraserver`, `AETHER`, `AndroidRuntime`. Send the file.

### A8. Camera service snapshot (5 minutes) — optional, very useful

```bash
adb shell dumpsys media.camera > media-camera.txt
adb shell dumpsys media.camera -v 1 > media-camera-full.txt
```

`dumpsys media.camera` lists device count, public IDs, per-camera static metadata and the vendor tag
definitions — the same evidence the audited project used. The app cannot read this itself (it is a shell
command), so an owner-provided transcript is the only way to get it.

### A9. Battery/thermal observation (passive)

During the first 108 MP session, note whether the phone becomes warm and whether the camera app slows or
the preview stutters. Report in one sentence; the diagnostic records thermal status, but a human
observation catches things the API does not.

---

## What the owner does **not** need to do

- Root, unlock the bootloader, flash firmware, install Magisk or any module.
- Disable MIUI security features, developer options or "MIUI optimisation".
- Grant storage, location, contacts or network permissions.
- Buy anything. No cloud service, no AI subscription, no test equipment beyond a printer (optional).

## How work is reported back

| What | Where |
|---|---|
| Diagnostic bundles | Drive → `AETHER / Hardware Diagnostics` |
| Test charts and reference captures | Drive → `AETHER / Hardware Diagnostics` |
| Build/benchmark reports | Drive → `AETHER / Testing and Benchmarks` |
| Release APKs + hashes | GitHub Releases and Drive → `AETHER / APK Releases` |
| Questions and decisions | GitHub issues in `siddharth7435/Cam` |
