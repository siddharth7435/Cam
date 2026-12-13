"""Unit tests for tools/validate_diagnostic_report.py.

Run with:  python -m unittest discover -s tools/tests -v
"""

from __future__ import annotations

import copy
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout, redirect_stderr
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = TOOLS_DIR.parent
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import validate_diagnostic_report as vdr  # noqa: E402

FIXTURE = TOOLS_DIR / "fixtures" / "report-example.json"


def load_fixture() -> dict:
    with FIXTURE.open("r", encoding="utf-8") as handle:
        return json.load(handle)


def error_paths(report: dict, bundle: Path | None = None) -> list[str]:
    result = vdr.validate_report(report, bundle)
    return [issue.path for issue in result.errors]


def warning_paths(report: dict, bundle: Path | None = None) -> list[str]:
    result = vdr.validate_report(report, bundle)
    return [issue.path for issue in result.warnings]


class ValidReportTests(unittest.TestCase):
    def test_fixture_is_valid(self) -> None:
        result = vdr.validate_report(load_fixture())
        self.assertTrue(result.ok, msg=[str(i) for i in result.issues])
        self.assertEqual([], [str(i) for i in result.warnings])

    def test_fixture_has_no_warnings_about_geometry(self) -> None:
        self.assertNotIn("$.captures[0]", warning_paths(load_fixture()))


class StructureTests(unittest.TestCase):
    def test_missing_top_level_key(self) -> None:
        report = load_fixture()
        del report["probes"]
        self.assertIn("$.probes", error_paths(report))

    def test_wrong_schema_id(self) -> None:
        report = load_fixture()
        report["schema"] = "aether.diagnose/v2"
        self.assertIn("$.schema", error_paths(report))

    def test_report_must_be_object(self) -> None:
        self.assertIn("$", error_paths(["not", "an", "object"]))

    def test_device_requires_fingerprint(self) -> None:
        report = load_fixture()
        del report["device"]["fingerprint"]
        self.assertIn("$.device.fingerprint", error_paths(report))

    def test_camera_requires_id_and_level(self) -> None:
        report = load_fixture()
        del report["cameras"][0]["hardwareLevel"]
        self.assertIn("$.cameras[0].hardwareLevel", error_paths(report))


class ProbeTests(unittest.TestCase):
    def test_bad_status(self) -> None:
        report = load_fixture()
        report["probes"][0]["status"] = "MAYBE"
        self.assertIn("$.probes[0].status", error_paths(report))

    def test_bad_probe_id(self) -> None:
        report = load_fixture()
        report["probes"][0]["id"] = "probe-1"
        self.assertIn("$.probes[0].id", error_paths(report))

    def test_pass_without_metrics_warns(self) -> None:
        report = load_fixture()
        report["probes"][0]["metrics"] = {}
        self.assertIn("$.probes[0].metrics", warning_paths(report))

    def test_skipped_without_detail_warns(self) -> None:
        report = load_fixture()
        report["probes"][2]["detail"] = ""
        self.assertIn("$.probes[2].detail", warning_paths(report))

    def test_duplicate_probe_id_warns(self) -> None:
        report = load_fixture()
        duplicate = copy.deepcopy(report["probes"][0])
        report["probes"].append(duplicate)
        self.assertTrue(any("probes[3]" in p for p in warning_paths(report)))


class CaptureVerdictTests(unittest.TestCase):
    def test_bad_verdict(self) -> None:
        report = load_fixture()
        report["captures"][0]["verdict"] = "REALISH"
        self.assertIn("$.captures[0].verdict", error_paths(report))

    def test_real_with_high_acf3_is_contradiction(self) -> None:
        report = load_fixture()
        report["captures"][0]["signals"]["acf3"] = 0.61
        self.assertIn("$.captures[0].verdict", error_paths(report))

    def test_real_with_zero_vendor_flag_is_contradiction(self) -> None:
        report = load_fixture()
        report["captures"][0]["remosaicFlag"] = 0
        self.assertIn("$.captures[0].remosaicFlag", error_paths(report))

    def test_real_with_short_skew_warns(self) -> None:
        report = load_fixture()
        report["captures"][0]["rollingShutterSkewNs"] = 21_000_000
        self.assertIn("$.captures[0].rollingShutterSkewNs", warning_paths(report))

    def test_zero_buffer_is_an_error(self) -> None:
        report = load_fixture()
        report["captures"][0]["signals"]["zeroBuffer"] = True
        self.assertIn("$.captures[0].signals.zeroBuffer", error_paths(report))

    def test_missing_signals_is_an_error(self) -> None:
        report = load_fixture()
        del report["captures"][0]["signals"]
        self.assertIn("$.captures[0].signals", error_paths(report))

    def test_unexpected_geometry_warns(self) -> None:
        report = load_fixture()
        report["captures"][0]["width"] = 8000
        report["captures"][0]["height"] = 6000
        self.assertTrue(any("captures[0]" in p for p in warning_paths(report)))


class BundleTests(unittest.TestCase):
    def test_missing_artefact_is_an_error(self) -> None:
        report = load_fixture()
        with tempfile.TemporaryDirectory() as tmp:
            paths = error_paths(report, Path(tmp))
            self.assertTrue(any("D-23" in p for p in paths), msg=paths)

    def test_present_artefact_passes(self) -> None:
        report = load_fixture()
        with tempfile.TemporaryDirectory() as tmp:
            bundle = Path(tmp)
            (bundle / "artefacts").mkdir()
            (bundle / "artefacts" / "chars-cam0.json").write_text("{}", encoding="utf-8")
            result = vdr.validate_report(report, bundle)
            self.assertTrue(result.ok, msg=[str(i) for i in result.issues])

    def test_artefact_path_escape_is_an_error(self) -> None:
        report = load_fixture()
        report["probes"][1]["artefacts"] = ["../outside.json"]
        with tempfile.TemporaryDirectory() as tmp:
            result = vdr.validate_report(report, Path(tmp))
            self.assertTrue(any("escape" in i.message for i in result.errors), msg=[str(i) for i in result.issues])


class CliTests(unittest.TestCase):
    def _run(self, *args: str) -> tuple[int, str]:
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = vdr.main(list(args))
        return code, out.getvalue() + err.getvalue()

    def test_cli_valid_report_returns_zero(self) -> None:
        code, output = self._run(str(FIXTURE))
        self.assertEqual(0, code, msg=output)
        self.assertIn("0 error(s)", output)

    def test_cli_invalid_report_returns_one(self) -> None:
        report = load_fixture()
        report["schema"] = "wrong"
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "report.json"
            path.write_text(json.dumps(report), encoding="utf-8")
            code, output = self._run(str(path))
        self.assertEqual(1, code, msg=output)

    def test_cli_missing_file_returns_two(self) -> None:
        code, output = self._run("/nonexistent/report.json")
        self.assertEqual(2, code, msg=output)

    def test_cli_malformed_json_returns_two(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "report.json"
            path.write_text("{ this is not json", encoding="utf-8")
            code, _ = self._run(str(path))
        self.assertEqual(2, code)

    def test_cli_strict_returns_three_on_warnings(self) -> None:
        report = load_fixture()
        report["probes"][0]["metrics"] = {}
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "report.json"
            path.write_text(json.dumps(report), encoding="utf-8")
            code, output = self._run(str(path), "--strict")
        self.assertEqual(3, code, msg=output)

    def test_cli_accepts_bundle_directory(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            bundle = Path(tmp)
            (bundle / "artefacts").mkdir()
            (bundle / "artefacts" / "chars-cam0.json").write_text("{}", encoding="utf-8")
            (bundle / "report.json").write_text(json.dumps(load_fixture()), encoding="utf-8")
            code, output = self._run(str(bundle))
        self.assertEqual(0, code, msg=output)


if __name__ == "__main__":
    unittest.main()
