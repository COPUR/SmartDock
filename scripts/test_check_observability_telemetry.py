"""RED-first unit tests for scripts/check_observability_telemetry.py (SMD-6 / SMD-33)."""

from __future__ import annotations

import pathlib
import shutil
import sys

import pytest

SCRIPTS_DIR = pathlib.Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import check_observability_telemetry as gate  # noqa: E402

REPO_ROOT = SCRIPTS_DIR.parent


def _copy_minimal_observability_tree(tmp_path: pathlib.Path) -> pathlib.Path:
    rel_paths = [
        "backend/pom.xml",
        "backend/ruoyi-admin/pom.xml",
        "backend/ruoyi-admin/src/main/resources/application.yml",
        "backend/ruoyi-admin/src/main/resources/logback-plus.xml",
        "backend/ruoyi-common/ruoyi-common-web/src/main/java/org/dromara/common/web/filter/TraceIdFilter.java",
        "backend/ruoyi-modules/ruoyi-ai-billing/src/main/java/com/smartdock/aibilling/service/AiModelCallTelemetry.java",
        "backend/ruoyi-modules/ruoyi-ai-billing/src/main/java/com/smartdock/service/support/AiChatClientFactory.java",
        "features/backlog/smd_6.feature",
    ]
    for rel in rel_paths:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
    return tmp_path


def test_repo_passes_observability_telemetry_gate_and_is_idempotent():
    first = gate.run_observability_checks(REPO_ROOT)
    second = gate.run_observability_checks(REPO_ROOT)
    assert first == [], f"Expected 0 violations, got: {first}"
    assert second == first


def test_rejects_missing_json_encoder_and_span_id_in_logback(tmp_path: pathlib.Path):
    root = _copy_minimal_observability_tree(tmp_path)
    logback = root / "backend/ruoyi-admin/src/main/resources/logback-plus.xml"
    logback.write_text("<configuration><appender name='console'/></configuration>", encoding="utf-8")

    violations = gate.run_observability_checks(root)
    assert any("JsonEncoder" in v for v in violations)
    assert any("spanId" in v for v in violations)


def test_rejects_missing_opentelemetry_starter_and_p95_p99_config(tmp_path: pathlib.Path):
    root = _copy_minimal_observability_tree(tmp_path)
    admin_pom = root / "backend/ruoyi-admin/pom.xml"
    admin_pom.write_text("<project><dependencies/></project>", encoding="utf-8")
    app_yml = root / "backend/ruoyi-admin/src/main/resources/application.yml"
    app_yml.write_text("management:\n  endpoints:\n    web:\n      exposure:\n        include: health\n", encoding="utf-8")

    violations = gate.run_observability_checks(root)
    assert any("opentelemetry-spring-boot-starter" in v for v in violations)
    assert any("0.95" in v or "0.99" in v for v in violations)
    assert any("OTEL_EXPORTER_OTLP_ENDPOINT" in v for v in violations)


def test_rejects_missing_files_and_ai_telemetry_wiring(tmp_path: pathlib.Path):
    violations = gate.run_observability_checks(tmp_path)
    assert len(violations) >= 5
    assert any("logback-plus.xml" in v for v in violations)
    assert any("AiModelCallTelemetry.java" in v for v in violations)


def test_cli_main_returns_zero_on_repo_and_nonzero_on_empty_dir(
    tmp_path: pathlib.Path, capsys: pytest.CaptureFixture[str]
):
    rc_ok = gate.main(["--repo-root", str(REPO_ROOT)])
    out_ok = capsys.readouterr().out
    assert rc_ok == 0
    assert "OBSERVABILITY_TELEMETRY_OK" in out_ok

    rc_fail = gate.main(["--repo-root", str(tmp_path)])
    err_fail = capsys.readouterr().err
    assert rc_fail == 1
    assert "OBSERVABILITY_TELEMETRY_FAIL" in err_fail
