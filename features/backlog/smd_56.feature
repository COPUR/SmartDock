@SMD-56 @kaneo-backlog @conversation-security-review
Feature: Review upstream conversation-domain security fixes carried in by the sync
  As the SmartDock security and platform owner
  I want the upstream conversation-domain concurrency, authorization/privilege, and API contract fixes (PR !60 commit f9a4bb0a / c4727dd3) and expert-team terminal-state reconciliation fix (PR !75 commit e159b4f0) verified against fork regressions
  So that conversation delete, archive, share import, message rollback, and expert-team terminal reconciliation remain fail-closed across cross-user and cross-tenant boundaries

  @happy @authorization-inventory @expert-team
  Scenario: Upstream conversation-domain authorization checks, concurrency locks, and expert-team terminal reconciliation are intact
    Given the repository COPUR/SmartDock synced with upstream PR !60 (f9a4bb0a, c4727dd3) and PR !75 (e159b4f0)
    When the conversation-domain security audit verifies delete, archive, share import, message rollback, and expert-team plan_json terminal-state reconciliation
    Then every upstream authorization check, advisory lock, afterCommit boundary, pagination cap, and plan_json missing-member failure rule is present and covered by executable tests
    And the tri-lingual security review record documents each authorization check and its verifying test class

  @negative @cross-user @cross-tenant @fail-closed
  Scenario: Cross-user and cross-tenant access to conversation delete, archive, share management, and message rollback fails closed
    Given a conversation, message, and share record owned by user 7 in tenant "t1"
    When another user 8 in tenant "t1" or user 7 in another tenant "t2" attempts conversation delete, batch delete, archive, restore, batch restore, delete-all-archived, share revoke/restore/delete/turns, or message rollback preflight/rewind
    Then each cross-user and cross-tenant operation is rejected fail-closed (403 or 404) or scoped strictly to "(tenant_id, user_id)" with zero cross-owner or cross-tenant mutations

  @happy @idempotency @share-import-isolation
  Scenario: Share import returns the new threadId and isolates the owner's conversation across users and tenants
    Given an importable share link created by user 7 in tenant "t1" for conversation 100 with thread "th-original"
    When importer user 8 in tenant "t2" imports the share token
    Then the import creates a brand-new conversation in tenant "t2" owned by user 8 with a fresh "share-" threadId different from "th-original"
    And the ShareImportVo response returns the new conversationId and new threadId without exposing the owner's conversationId, threadId, tenantId, userId, superseded messages, or partial turns
    And re-running the conversation-domain security verification gate produces an identical pass result with zero duplicate state
