#!/usr/bin/env python3
"""Unit tests for SmartDock SMD-56 upstream conversation-domain security review gate."""

from __future__ import annotations

import pathlib
import shutil

import check_smd56_conversation_security as gate


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]


def test_real_repository_passes_smd56_conversation_security_gate() -> None:
    errors = gate.validate_smd56_conversation_security(REPO_ROOT)
    assert errors == [], f"Expected 0 SMD-56 security review errors, got: {errors}"
    assert gate.main(["--repo-root", str(REPO_ROOT)]) == 0


def test_missing_artifacts_fail_closed(tmp_path: pathlib.Path) -> None:
    errors = gate.validate_smd56_conversation_security(tmp_path)
    assert len(errors) >= 6
    assert any("smd_56.feature" in err for err in errors)
    assert any("ConversationDomainSecurityReviewTest.java" in err for err in errors)
    assert any("conversation-domain-security-review.md" in err for err in errors)
    assert gate.main(["--repo-root", str(tmp_path)]) == 1


def test_weakened_authorization_concurrency_or_share_contract_fails_closed(tmp_path: pathlib.Path) -> None:
    for rel in gate.REQUIRED_FILES:
        src = REPO_ROOT / rel
        dst = tmp_path / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)

    (tmp_path / "features/backlog/smd_56.feature").write_text("Feature: incomplete\n", encoding="utf-8")
    (tmp_path / "docs/decisions/conversation-domain-security-review.en.md").write_text(
        "# incomplete\n", encoding="utf-8"
    )
    (
        tmp_path
        / "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationMetaService.java"
    ).write_text("package com.smartdock.assistant.service;\npublic class ConversationMetaService {}\n", encoding="utf-8")
    (
        tmp_path
        / "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationRewindService.java"
    ).write_text("package com.smartdock.assistant.service;\npublic class ConversationRewindService {}\n", encoding="utf-8")
    (
        tmp_path
        / "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/PublicShareService.java"
    ).write_text("package com.smartdock.assistant.service;\npublic class PublicShareService {}\n", encoding="utf-8")
    (
        tmp_path
        / "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ExpertTeamRunWatcher.java"
    ).write_text("package com.smartdock.assistant.service;\npublic class ExpertTeamRunWatcher {}\n", encoding="utf-8")

    errors = gate.validate_smd56_conversation_security(tmp_path)
    assert any("smd_56.feature missing" in err for err in errors)
    assert any("ConversationMetaService.java missing" in err for err in errors)
    assert any("ConversationRewindService.java missing" in err for err in errors)
    assert any("PublicShareService.java missing" in err for err in errors)
    assert any("ExpertTeamRunWatcher.java missing" in err for err in errors)
    assert any("conversation-domain-security-review.en.md missing" in err for err in errors)
    assert gate.main(["--repo-root", str(tmp_path)]) == 1
