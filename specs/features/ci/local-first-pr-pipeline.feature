@PLT-743 @UC-PLT-743 @PLT-FS-743 @PLT-F-743 @UC-SMD-04 @SMD-F08
Feature: SmartDock PRs #1-#5 CI verification and Gate B merge-readiness wave
  As the owner
  I want SmartDock pull requests verified by a free, local-first PR CI pipeline
  So that tests, coverage ratchet, gitleaks, and anonymity gates execute cleanly for Gate B

  Scenario: PR CI runs on free hosted runners
    Given a pull request targets COPUR/SmartDock master
    When the PR workflow triggers
    Then it runs on free hosted runners with minimal permissions and SHA-pinned actions
    And no self-hosted runner or paid service is used

  Scenario: Verification gate enforces tests and security
    Given the verification script runs in CI
    When tests, coverage ratchet, and gitleaks execute
    Then any failure exits non-zero and publishes a clear summary
    And zero tests are skipped or weakened

  Scenario: Strict public-repo anonymity
    Given the PR diff is scanned
    When hygiene checks inspect commits and files
    Then no owner names, emails, or local paths appear
    And attribution NOTICE remains intact
