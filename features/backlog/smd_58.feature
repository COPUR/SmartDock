@SMD-58 @kaneo-backlog @upstream-defects
Feature: Fix three upstream pre-existing backend test defects quarantined during the upstream sync
  As the SmartDock platform and release owner
  I want the three backend test defects quarantined during the upstream sync (RuntimeExecToolTest / RuntimeExecToolSandboxTest non-root sandbox ownership, WorkspaceStoreTest symlinked session folder returning 404 instead of 400, and WorkspaceJanitorTest directory-order-dependent partial cleanup) resolved in production and test seams
  So that all quarantined tests run unskipped and pass reliably on non-root Linux CI runners without weakening production security

  @happy @unquarantine
  Scenario: All three previously quarantined backend test suites run unskipped and pass on non-root Linux
    Given the repository COPUR/SmartDock running Maven local tests as a non-root user on Linux
    When RuntimeExecToolTest, RuntimeExecToolSandboxTest, WorkspaceStoreTest.aSessionFolderSwappedForALinkIsRefused, and WorkspaceJanitorTest.aCleanupThatFailsHalfwayStaysExpiredAndIsFinishedNextDay execute without quarantine skips
    Then RuntimeExecToolTest and RuntimeExecToolSandboxTest pass using the package-private owner-only permissions seam while production constructors retain fail-closed sandbox chown
    And WorkspaceStore rejects a symlinked session folder with HTTP 400 on read, list, and write without touching the target directory
    And WorkspaceTree walks directory entries in deterministic sorted order so partial cleanup failure deletes b.md before failing on a.md and finishes on the next sweep

  @negative @fail-closed
  Scenario: Production sandbox ownership handover and symlinked session directories fail closed
    Given a POSIX filesystem where non-root chown to uid 65534 is not permitted or a session folder is replaced by a symbolic link
    When RuntimeExecTool.makeSandboxPrivate runs or WorkspaceStore accesses the symlinked session folder
    Then RuntimeExecTool.makeSandboxPrivate throws an IOException rather than silently downgrading permissions
    And WorkspaceStore rejects read, list, and write with status 400 without leaking or mutating external files

  @idempotency
  Scenario: Repeated runs of the un-quarantined backend tests produce deterministic zero-skip results
    Given the SMD-58 fixes and un-quarantined tests are applied
    When the affected test suites run repeatedly on Linux
    Then every execution passes deterministically with zero skipped quarantine assertions and zero leftover temporary files
