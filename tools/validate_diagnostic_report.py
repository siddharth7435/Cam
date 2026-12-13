#!/usr/bin/env python3
"""Validate an AETHER Diagnose evidence bundle or report.

Schema: aether.diagnose/v1 (see docs/DIAGNOSTIC_APP_SPEC.md section 7).

The validator is intentionally dependency-free (Python 3 standard library only) so it can run on
any machine, including one without the Android toolchain.

Usage
-----
    python tools/validate_diagnostic_report.py path/to/report.json
    python tools/validate_diagnostic_report.py path/to/report.json --bundle path/to/bundle_dir
    python tools/validate_diagnostic_report.py path/to/bundle_dir        # directory containing report.json

Exit codes
----------
    0  report is valid (warnings allowed)
    1  report has validation errors
    2  report could not be read or parsed
    3  report is valid but contains WARNING-only issues and --strict was passed

Design rule: the validator must never invent a fact. It checks structure, enumerations and internal
consistency only. It cannot tell whether a measurement is truthful; it can tell whether a report is
self-contradictory or incomplete.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Iterable

SCHEMA_ID = "aether.diagnose/v1"

PROBE_STATUSES = {
    "PASS",
    "FAIL",
    "UNSUPPORTED",
    "CRASHED",
    "TIMEOUT",
    "SKIPPED",
}

VERDICTS = {"REAL", "UPSCALED", "AMBIGUOUS"}

# A genuine remosaic cannot read out as fast as a binned frame. The threshold is deliberately
# generous: the classifier in the app uses its own distribution-based logic; this is only a
# contradiction check on the *recorded* value.
MIN_REAL_SKEW_NS = 60_000_000

# A 3x upscale leaves correlated noise at lag 3. Below this, "REAL" and the noise signal disagree.
MAX_ACF3_FOR_REAL = 0.30

REQUIRED_TOP_LEVEL = ("schema", "generatedAt", "app", "device", "cameras", "probes")
REQUIRED_DEVICE = ("manufacturer", "model", "device", "fingerprint", "sdkInt")


@dataclass
class Issue:
    level: str  # "error" | "warning"
    path: str
    message: str

    def __str__(self) -> str:
        return f"[{self.level.upper()}] {self.path}: {self.message}"


@dataclass
class Result:
    issues: list[Issue] = field(default_factory=list)

    def error(self, path: str, message: str) -> None:
        self.issues.append(Issue("error", path, message))

    def warning(self, path: str, message: str) -> None:
        self.issues.append(Issue("warning", path, message))

    @property
    def errors(self) -> list[Issue]:
        return [i for i in self.issues if i.level == "error"]

    @property
    def warnings(self) -> list[Issue]:
        return [i for i in self.issues if i.level == "warning"]

    @property
    def ok(self) -> bool:
        return not self.errors


# --------------------------------------------------------------------------------------------- helpers


def _require(mapping: Any, keys: Iterable[str], path: str, result: Result) -> bool:
    if not isinstance(mapping, dict):
        result.error(path, f"expected an object, got {type(mapping).__name__}")
        return False
    ok = True
    for key in keys:
        if key not in mapping:
            result.error(f"{path}.{key}", "required field is missing")
            ok = False
    return ok


def _is_number(value: Any) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool)


# --------------------------------------------------------------------------------------------- checks


def validate_report(report: Any, bundle_dir: Path | None = None) -> Result:
    result = Result()

    if not isinstance(report, dict):
        result.error("$", "report must be a JSON object")
        return result

    _require(report, REQUIRED_TOP_LEVEL, "$", result)

    if report.get("schema") != SCHEMA_ID:
        result.error("$.schema", f"expected {SCHEMA_ID!r}, got {report.get('schema')!r}")

    validate_device(report.get("device"), result)
    validate_app(report.get("app"), result)
    validate_cameras(report.get("cameras"), result)
    probe_artefacts = validate_probes(report.get("probes"), result)
    validate_captures(report.get("captures", []), result)

    if bundle_dir is not None:
        check_artefacts(probe_artefacts, bundle_dir, result)

    return result


def validate_app(app: Any, result: Result) -> None:
    if not _require(app, ("versionName", "versionCode"), "$.app", result):
        return
    if not isinstance(app["versionName"], str) or not app["versionName"]:
        result.error("$.app.versionName", "must be a non-empty string")
    if not isinstance(app["versionCode"], int):
        result.error("$.app.versionCode", "must be an integer")


def validate_device(device: Any, result: Result) -> None:
    if not _require(device, REQUIRED_DEVICE, "$.device", result):
        return
    for key in ("manufacturer", "model", "device", "fingerprint"):
        if not isinstance(device[key], str) or not device[key]:
            result.error(f"$.device.{key}", "must be a non-empty string")
    if not isinstance(device["sdkInt"], int) or device["sdkInt"] < 21:
        result.error("$.device.sdkInt", "must be an integer >= 21")
    for key in ("memoryClassMb", "largeMemoryClassMb", "totalRamMb"):
        if key in device and (not _is_number(device[key]) or device[key] < 0):
            result.error(f"$.device.{key}", "must be a non-negative number")


def validate_cameras(cameras: Any, result: Result) -> None:
    if not isinstance(cameras, list):
        result.error("$.cameras", "must be a list")
        return
    if not cameras:
        result.warning("$.cameras", "no cameras recorded; did the probe run?")
    for index, camera in enumerate(cameras):
        path = f"$.cameras[{index}]"
        if not _require(camera, ("id", "facing", "hardwareLevel"), path, result):
            continue
        if not isinstance(camera["id"], str):
            result.error(f"{path}.id", "must be a string")
        if not isinstance(camera["hardwareLevel"], str):
            result.error(f"{path}.hardwareLevel", "must be a string")
        caps = camera.get("capabilities")
        if caps is not None and not isinstance(caps, list):
            result.error(f"{path}.capabilities", "must be a list of strings")
        sensor = camera.get("sensor")
        if isinstance(sensor, dict):
            array = sensor.get("pixelArray")
            if array is not None and (not isinstance(array, list) or len(array) != 2):
                result.error(f"{path}.sensor.pixelArray", "must be [width, height]")
            binning = sensor.get("binningFactor")
            if binning is not None and (not isinstance(binning, list) or len(binning) != 2):
                result.error(f"{path}.sensor.binningFactor", "must be [m, n]")


def validate_probes(probes: Any, result: Result) -> list[tuple[str, str]]:
    """Validate probes; return (probe_id, artefact_path) pairs for bundle checking."""
    artefacts: list[tuple[str, str]] = []
    if not isinstance(probes, list):
        result.error("$.probes", "must be a list")
        return artefacts
    if not probes:
        result.warning("$.probes", "no probes recorded; the bundle proves nothing")
        return artefacts

    seen: set[str] = set()
    for index, probe in enumerate(probes):
        path = f"$.probes[{index}]"
        if not _require(probe, ("id", "title", "status"), path, result):
            continue
        probe_id = probe["id"]
        if not isinstance(probe_id, str) or not probe_id.startswith("D-") or len(probe_id) != 4:
            result.error(f"{path}.id", "must look like 'D-01'")
        elif probe_id in seen:
            result.warning(f"{path}.id", f"duplicate probe id {probe_id}")
        seen.add(str(probe_id))

        status = probe["status"]
        if status not in PROBE_STATUSES:
            result.error(f"{path}.status", f"must be one of {sorted(PROBE_STATUSES)}, got {status!r}")
        if status == "PASS" and not probe.get("metrics"):
            result.warning(f"{path}.metrics", "a PASS probe should record at least one metric")
        if status in {"FAIL", "CRASHED", "TIMEOUT", "SKIPPED"} and not probe.get("detail"):
            result.warning(f"{path}.detail", f"{status} probe should explain itself")

        probe_artefacts = probe.get("artefacts", [])
        if not isinstance(probe_artefacts, list):
            result.error(f"{path}.artefacts", "must be a list")
            continue
        for artefact in probe_artefacts:
            if not isinstance(artefact, str):
                result.error(f"{path}.artefacts", "entries must be strings")
            else:
                artefacts.append((str(probe_id), artefact))
    return artefacts


def validate_captures(captures: Any, result: Result) -> None:
    if not isinstance(captures, list):
        result.error("$.captures", "must be a list")
        return
    for index, capture in enumerate(captures):
        path = f"$.captures[{index}]"
        if not _require(capture, ("id", "width", "height", "verdict"), path, result):
            continue
        width, height = capture["width"], capture["height"]
        if not isinstance(width, int) or not isinstance(height, int) or width <= 0 or height <= 0:
            result.error(path, "width and height must be positive integers")
            continue

        # Known sensor geometries on this device. Anything else is suspicious, not impossible.
        if (width, height) not in {(12000, 9000), (4000, 3000)}:
            result.warning(path, f"unexpected geometry {width}x{height} (expected 12000x9000 or 4000x3000)")

        verdict = capture["verdict"]
        if verdict not in VERDICTS:
            result.error(f"{path}.verdict", f"must be one of {sorted(VERDICTS)}, got {verdict!r}")
            continue

        signals = capture.get("signals")
        if not isinstance(signals, dict):
            result.error(f"{path}.signals", "signals object is required to justify a verdict")
            continue

        if signals.get("zeroBuffer") is True:
            result.error(f"{path}.signals.zeroBuffer", "a zero-filled buffer cannot support any verdict")
            continue

        acf3 = signals.get("acf3")
        if verdict == "REAL":
            if not _is_number(acf3):
                result.error(f"{path}.signals.acf3", "REAL requires a recorded acf3 value")
            elif acf3 >= MAX_ACF3_FOR_REAL:
                result.error(
                    f"{path}.verdict",
                    f"contradiction: verdict REAL but acf3={acf3} >= {MAX_ACF3_FOR_REAL} (upscale signature)",
                )
            flag = capture.get("remosaicFlag")
            if flag is not None and flag != 1:
                result.error(
                    f"{path}.remosaicFlag",
                    f"contradiction: verdict REAL but vendor remosaic flag is {flag}",
                )
            skew = capture.get("rollingShutterSkewNs")
            if _is_number(skew) and skew < MIN_REAL_SKEW_NS:
                result.warning(
                    f"{path}.rollingShutterSkewNs",
                    f"REAL verdict with skew {skew} ns < {MIN_REAL_SKEW_NS} ns; justify or re-measure",
                )

        if verdict == "UPSCALED":
            if _is_number(acf3) and acf3 < 0.10:
                result.warning(
                    f"{path}.signals.acf3",
                    "UPSCALED verdict with almost no lag-3 correlation; check the classifier",
                )
            if capture.get("remosaicFlag") == 1:
                result.warning(
                    f"{path}.remosaicFlag",
                    "UPSCALED verdict while the vendor flag says remosaiced; physical signals win, log the disagreement",
                )


def check_artefacts(artefacts: list[tuple[str, str]], bundle_dir: Path, result: Result) -> None:
    for probe_id, relative in artefacts:
        if os.path.isabs(relative):
            result.error(f"$.probes[{probe_id}].artefacts", f"artefact path must be bundle-relative: {relative}")
            continue
        target = (bundle_dir / relative).resolve()
        try:
            target.relative_to(bundle_dir.resolve())
        except ValueError:
            result.error(
                f"$.probes[{probe_id}].artefacts",
                f"artefact escapes the bundle directory: {relative}",
            )
            continue
        if not target.is_file():
            result.error(f"$.probes[{probe_id}].artefacts", f"missing artefact file: {relative}")


# ------------------------------------------------------------------------------------------------- CLI


def _load(path: Path) -> Any:
    with path.open("r", encoding="utf-8") as handle:
        return json.load(handle)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate an AETHER Diagnose report or bundle.")
    parser.add_argument("path", type=Path, help="report.json or a bundle directory containing report.json")
    parser.add_argument("--bundle", type=Path, default=None, help="bundle directory for artefact checks")
    parser.add_argument("--strict", action="store_true", help="treat warnings as failure")
    parser.add_argument("--quiet", action="store_true", help="print only the summary line")
    args = parser.parse_args(argv)

    report_path = args.path
    bundle_dir = args.bundle
    if report_path.is_dir():
        bundle_dir = bundle_dir or report_path
        report_path = report_path / "report.json"

    try:
        report = _load(report_path)
    except FileNotFoundError:
        print(f"error: report not found: {report_path}", file=sys.stderr)
        return 2
    except json.JSONDecodeError as exc:
        print(f"error: invalid JSON in {report_path}: {exc}", file=sys.stderr)
        return 2
    except OSError as exc:
        print(f"error: cannot read {report_path}: {exc}", file=sys.stderr)
        return 2

    result = validate_report(report, bundle_dir)

    if not args.quiet:
        for issue in result.issues:
            print(issue)
    summary = f"{len(result.errors)} error(s), {len(result.warnings)} warning(s) in {report_path}"
    print(summary)

    if not result.ok:
        return 1
    if args.strict and result.warnings:
        return 3
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
