@SMD-43 @UC-SMD-07 @SMD-FS-09 @SMD-F24
Feature: SmartDock v2.0.0-i18n tri-lingual CHANGELOG, synchronized version bump, and tagged GitHub release readiness
  As the SmartDock release owner
  I want an automated release readiness gate for v2.0.0-i18n wired into the local-first PR CI pipeline
  So that tri-lingual release notes, stack version manifests, and tagged GitHub release instructions remain synchronized and auditable

  @SMD-43 @release-gate
  Scenario: Local-first PR CI gate enforces tri-lingual v2.0.0-i18n release readiness
    Given "scripts/check_v2_release.py" is wired into "scripts/ci_gate.py"
    When the PR CI verification gate executes against the repository
    Then "VERSION", backend Maven POMs, Spring "smartdock.market.app-version", and "frontend/package.json" all equal "2.0.0-i18n"
    And "CHANGELOG.md", "CHANGELOG.en.md", and "CHANGELOG.tr.md" pass six-pillar completeness, language purity, and README navigation checks
    And tri-lingual tagged-release runbooks under "docs/decisions/" document annotated tag creation and GitHub release publication for "v2.0.0-i18n"

  @SMD-43 @fail-closed
  Scenario: Release readiness gate rejects mismatched versions or incomplete release notes
    Given a candidate tree with version drift or missing localized release sections
    When "scripts/check_v2_release.py" executes
    Then it exits with status code 1 and refuses to emit a release bundle
