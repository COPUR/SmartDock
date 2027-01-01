@SMD-43 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-43 @UC-SMD-07 @SMD-FS-09 @SMD-F24 @kaneo-backlog
Feature: Publish tri-lingual CHANGELOG, bump version to v2.0.0-i18n, and prepare tagged GitHub release
  As a platform operator, contributor, and release maintainer
  I want SmartDock v2.0.0-i18n documented in Chinese (zh-CN), English (en-US), and Turkish (tr-TR), versioned consistently across backend, frontend, and packaging manifests, and prepared as a deterministic tagged GitHub release bundle
  So that users and operators receive a verifiable, localized Apache-2.0 release package once every quality, security, and correctness gate is green

  @happy @changelog @i18n
  Scenario: Tri-lingual v2.0.0-i18n CHANGELOG documents all six release pillars and links cleanly from localized READMEs
    Given root "CHANGELOG.md" (zh-CN), "CHANGELOG.en.md" (en-US), and "CHANGELOG.tr.md" (tr-TR) exist at the repository root
    When the v2.0.0-i18n release verifier inspects the changelog triplet and documentation navigation
    Then each changelog documents "[2.0.0-i18n]" ("v2.0.0-i18n") covering multi-language support, security fixes, correctness guarantees, sandbox hardening, observability, and LTS/datastore stack upgrades
    And "CHANGELOG.en.md" and "CHANGELOG.tr.md" contain zero untranslated CJK body text outside the language switcher
    And "README.zh.md", "README.en.md", and "README.md" link to their respective localized changelog without breaking same-language i18n link checks

  @happy @version-bump
  Scenario: Repository version is bumped consistently to 2.0.0-i18n across root, Maven, Spring config, frontend, and packaging script
    Given "VERSION", "backend/pom.xml", "backend/ruoyi-common/ruoyi-common-bom/pom.xml", "backend/ruoyi-admin/src/main/resources/application.yml", and "frontend/package.json" declare the release version
    When the v2.0.0-i18n release verifier checks version synchronization
    Then every version manifest resolves identically to "2.0.0-i18n"
    And "deploy/scripts/package.sh" defaults its release archive tag from the root "VERSION" file ("v2.0.0-i18n")

  @happy @github-release-bundle @idempotency
  Scenario: Tagged GitHub release bundle and tri-lingual release runbook are prepared deterministically and idempotently
    Given tri-lingual release preparation records exist under "docs/decisions/v2-0-0-i18n-release.{md,en.md,tr.md}" and are indexed in "docs/decisions/README.{md,en.md,tr.md}"
    When "scripts/check_v2_release.py --write-release-bundle" prepares the "v2.0.0-i18n" GitHub release bundle twice
    Then the first run writes "RELEASE_NOTES_v2.0.0-i18n.md" and "release-manifest.json" with SHA-256 digests, annotated git tag command, and "--verify-tag" GitHub release command without pushing premature tags
    And the second run reports "changed=False" with identical SHA-256 digests and zero duplicate files

  @negative @fail-closed
  Scenario: Release verifier fails closed on version drift, missing changelog pillar, or untranslated CJK leakage
    Given the CI v2.0.0-i18n release gate validates a candidate repository tree
    When any manifest drifts from "2.0.0-i18n", a changelog omits one of the six required release pillars, or CJK text leaks into the English or Turkish changelog
    Then the release verifier exits non-zero and reports every violation without writing partial release bundles
