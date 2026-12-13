# Evidence: report validator unit tests

Date: 2026-12-13T15:18:26Z
Host: sandbox (linux, python 3.11.2)
Command: python3 -m unittest discover -s tools/tests -v
Commit: 85e83c1 (working tree before tools commit)

```
test_artefact_path_escape_is_an_error (test_validate_diagnostic_report.BundleTests.test_artefact_path_escape_is_an_error) ... ok
test_missing_artefact_is_an_error (test_validate_diagnostic_report.BundleTests.test_missing_artefact_is_an_error) ... ok
test_present_artefact_passes (test_validate_diagnostic_report.BundleTests.test_present_artefact_passes) ... ok
test_bad_verdict (test_validate_diagnostic_report.CaptureVerdictTests.test_bad_verdict) ... ok
test_missing_signals_is_an_error (test_validate_diagnostic_report.CaptureVerdictTests.test_missing_signals_is_an_error) ... ok
test_real_with_high_acf3_is_contradiction (test_validate_diagnostic_report.CaptureVerdictTests.test_real_with_high_acf3_is_contradiction) ... ok
test_real_with_short_skew_warns (test_validate_diagnostic_report.CaptureVerdictTests.test_real_with_short_skew_warns) ... ok
test_real_with_zero_vendor_flag_is_contradiction (test_validate_diagnostic_report.CaptureVerdictTests.test_real_with_zero_vendor_flag_is_contradiction) ... ok
test_unexpected_geometry_warns (test_validate_diagnostic_report.CaptureVerdictTests.test_unexpected_geometry_warns) ... ok
test_zero_buffer_is_an_error (test_validate_diagnostic_report.CaptureVerdictTests.test_zero_buffer_is_an_error) ... ok
test_cli_accepts_bundle_directory (test_validate_diagnostic_report.CliTests.test_cli_accepts_bundle_directory) ... ok
test_cli_invalid_report_returns_one (test_validate_diagnostic_report.CliTests.test_cli_invalid_report_returns_one) ... ok
test_cli_malformed_json_returns_two (test_validate_diagnostic_report.CliTests.test_cli_malformed_json_returns_two) ... ok
test_cli_missing_file_returns_two (test_validate_diagnostic_report.CliTests.test_cli_missing_file_returns_two) ... ok
test_cli_strict_returns_three_on_warnings (test_validate_diagnostic_report.CliTests.test_cli_strict_returns_three_on_warnings) ... ok
test_cli_valid_report_returns_zero (test_validate_diagnostic_report.CliTests.test_cli_valid_report_returns_zero) ... ok
test_bad_probe_id (test_validate_diagnostic_report.ProbeTests.test_bad_probe_id) ... ok
test_bad_status (test_validate_diagnostic_report.ProbeTests.test_bad_status) ... ok
test_duplicate_probe_id_warns (test_validate_diagnostic_report.ProbeTests.test_duplicate_probe_id_warns) ... ok
test_pass_without_metrics_warns (test_validate_diagnostic_report.ProbeTests.test_pass_without_metrics_warns) ... ok
test_skipped_without_detail_warns (test_validate_diagnostic_report.ProbeTests.test_skipped_without_detail_warns) ... ok
test_camera_requires_id_and_level (test_validate_diagnostic_report.StructureTests.test_camera_requires_id_and_level) ... ok
test_device_requires_fingerprint (test_validate_diagnostic_report.StructureTests.test_device_requires_fingerprint) ... ok
test_missing_top_level_key (test_validate_diagnostic_report.StructureTests.test_missing_top_level_key) ... ok
test_report_must_be_object (test_validate_diagnostic_report.StructureTests.test_report_must_be_object) ... ok
test_wrong_schema_id (test_validate_diagnostic_report.StructureTests.test_wrong_schema_id) ... ok
test_fixture_has_no_warnings_about_geometry (test_validate_diagnostic_report.ValidReportTests.test_fixture_has_no_warnings_about_geometry) ... ok
test_fixture_is_valid (test_validate_diagnostic_report.ValidReportTests.test_fixture_is_valid) ... ok

----------------------------------------------------------------------
Ran 28 tests in 0.007s

OK
```
