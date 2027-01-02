#!/usr/bin/env python3
"""CI verification gate for SmartDock SMD-56: upstream conversation-domain security & expert-team fixes review.

Verifies:
1. Gherkin acceptance specification (`features/backlog/smd_56.feature`) covers upstream PR !60 (`f9a4bb0a`,
   `c4727dd3`) authorization/concurrency/contract controls, upstream PR !75 (`e159b4f0`) expert-team terminal
   reconciliation, cross-user & cross-tenant negative isolation, and share import new `threadId` isolation.
2. Upstream production security invariants remain intact in:
   - `ConversationMetaService.java` (delete, archive, restore, batch operations scoped to `tenantId` + `userId` + `delFlag` + affected-row checks D-07)
   - `ConversationRewindService.java` (`selectOwned`, `selectByIdOwned`, `selectLatestUserMessageId`, `acquireThreadSendLock`, `countOtherRunning` D-02, `afterCommit` memory cleanup D-03)
   - `AssistantPublicShareController.java` & `PublicShareService.java` (`StpUtil.checkLogin`, `StpUtil.checkPermission`, `PERMISSION_IMPORT`, `share-` new `threadId`, `ShareImportVo.setThreadId`, `afterCommit` `REQUIRES_NEW` access count D-01)
   - `ExpertTeamRunWatcher.java` & `ExpertTeamRunPolicy.java` (`plannedExpertIds` reconciliation against `NO_START_GRACE_MS` for PR !75 / Issue #1)
3. Dedicated regression test `ConversationDomainSecurityReviewTest.java` and tri-lingual decision review records
   `docs/decisions/conversation-domain-security-review.{md,en.md,tr.md}` exist and contain all required anchors.
"""

from __future__ import annotations

import argparse
import pathlib
import sys


REQUIRED_FILES = (
    "features/backlog/smd_56.feature",
    "docs/decisions/conversation-domain-security-review.md",
    "docs/decisions/conversation-domain-security-review.en.md",
    "docs/decisions/conversation-domain-security-review.tr.md",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/controller/AssistantConversationManageController.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/controller/AssistantPublicShareController.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/controller/AssistantConversationRewindController.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationMetaService.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationRewindService.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationShareService.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/PublicShareService.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/PublicShareAccessRecorder.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ExpertTeamRunWatcher.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/support/ExpertTeamRunPolicy.java",
    "backend/ruoyi-modules/ruoyi-assistant/src/test/java/com/smartdock/assistant/service/ConversationDomainSecurityReviewTest.java",
    "backend/ruoyi-admin/src/test/java/org/dromara/test/deploy/AssistantPublicShareWhitelistGuardTest.java",
)

SOURCE_INVARIANTS: tuple[tuple[str, tuple[str, ...]], ...] = (
    (
        "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationMetaService.java",
        (
            "getTenantId, tenantId",
            "getUserId, userId",
            'getDelFlag, "0"',
            "if (updated == 0)",
            "selectOwned(tenantId, conversationId, userId)",
        ),
    ),
    (
        "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ConversationRewindService.java",
        (
            "acquireThreadSendLock(tenantId, userId, conversation.getThreadId())",
            "countOtherRunning(tenantId, conversation.getThreadId(), userId, null)",
            "selectByIdOwned(tenantId, userId, messageId)",
            "selectLatestUserMessageId(tenantId, conversationId, userId)",
            "afterCommit()",
        ),
    ),
    (
        "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/controller/AssistantPublicShareController.java",
        (
            "StpUtil.checkLogin()",
            "StpUtil.checkPermission(USE_PERMISSION)",
            'setHeader("Cache-Control", "no-store")',
            'setHeader("X-Robots-Tag", "noindex")',
        ),
    ),
    (
        "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/PublicShareService.java",
        (
            '!PERMISSION_IMPORT.equals(share.getPermission())',
            '"share-" + IdWorker.getId()',
            "runLedgerService.ensureConversation(tenantId, userId, threadId, title)",
            "vo.setThreadId(threadId)",
            "recordAccessAfterCommit(share)",
        ),
    ),
    (
        "backend/ruoyi-modules/ruoyi-assistant/src/main/java/com/smartdock/assistant/service/ExpertTeamRunWatcher.java",
        (
            "ExpertTeamRunPolicy.plannedExpertIds(run.getPlanJson())",
            "NO_START_GRACE_MS",
            'statuses.add("failed")',
        ),
    ),
)


def validate_smd56_conversation_security(repo_root: pathlib.Path) -> list[str]:
    errors: list[str] = []
    for rel in REQUIRED_FILES:
        if not (repo_root / rel).is_file():
            errors.append(f"missing required SMD-56 artifact: {rel}")
    if errors:
        return errors

    feature_text = (repo_root / "features/backlog/smd_56.feature").read_text(encoding="utf-8")
    for token in (
        "@SMD-56",
        "cross-user",
        "cross-tenant",
        "threadId",
        "plan_json",
        "ShareImportVo",
    ):
        if token not in feature_text:
            errors.append(f"smd_56.feature missing required token: {token}")

    for rel, tokens in SOURCE_INVARIANTS:
        src_text = (repo_root / rel).read_text(encoding="utf-8")
        name = pathlib.PurePosixPath(rel).name
        for tok in tokens:
            if tok not in src_text:
                errors.append(f"{name} missing upstream security invariant: {tok}")

    for doc_rel in (
        "docs/decisions/conversation-domain-security-review.md",
        "docs/decisions/conversation-domain-security-review.en.md",
        "docs/decisions/conversation-domain-security-review.tr.md",
    ):
        doc_text = (repo_root / doc_rel).read_text(encoding="utf-8")
        doc_name = pathlib.PurePosixPath(doc_rel).name
        for tok in (
            "SMD-56",
            "ConversationMetaService",
            "ConversationRewindService",
            "PublicShareService",
            "ExpertTeamRunWatcher",
            "ShareImportVo",
            "ConversationDomainSecurityReviewTest",
        ):
            if tok not in doc_text:
                errors.append(f"{doc_name} missing required review token: {tok}")

    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Verify SmartDock SMD-56 upstream conversation-domain security fixes"
    )
    parser.add_argument("--repo-root", default=str(pathlib.Path(__file__).resolve().parents[1]))
    args = parser.parse_args(argv)

    errors = validate_smd56_conversation_security(pathlib.Path(args.repo_root).resolve())
    if errors:
        for err in errors:
            print(f"SMD56_CONVERSATION_SECURITY_FAIL: {err}", file=sys.stderr)
        return 1
    print("SMD56_CONVERSATION_SECURITY_OK")
    return 0


if __name__ == "__main__":  # pragma: no cover
    raise SystemExit(main())
