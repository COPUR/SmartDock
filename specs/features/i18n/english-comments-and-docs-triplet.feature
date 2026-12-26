@UC-SMD-01 @SMD-F05
Feature: English code comments and tri-lingual documentation triplet
  As an international contributor and self-hosted operator
  I want source, SQL, configuration, and script comments written in English alongside synchronized Chinese, English, and Turkish product documentation
  So that global engineering teams can maintain the codebase and operate SmartDock in any of the three supported languages

  @planned
  Scenario: Comment scanner confirms English-only comments across code, SQL, configs, and scripts without altering Chinese locale assets
    Given Chinese comments across Java, Vue, TypeScript, SQL, configuration, and tooling files have been translated to English
    When the automated comment and AST verification scan runs across the codebase
    Then zero Han characters exist in source, SQL, configuration, or script comments outside allowlisted "zh-CN" locale bundles, agent packs, SQL seed values, and preserved Java test method identifiers
    And zero runtime string literals or "zh-CN" user-facing values are modified

  @planned
  Scenario: Externally tracked tri-lingual documentation triplet passes cross-language link and anonymity checks
    Given the external documentation deliverable is tracked without an automated agent work order
    When the external documentation pull request delivering "zh-CN", "en-US", and "tr-TR" manuals, READMEs, templates, and diagrams is verified
    Then every cross-language navigation link and diagram reference resolves without broken targets
    And zero personal names, emails, hostnames, or local filesystem paths appear anywhere in the documentation triplet

  @planned
  Scenario: Hygiene gate rejects newly introduced Chinese code comments or broken documentation triplet links
    Given the comment hygiene and documentation link verifiers are enabled in verification checks
    When a change adds a Chinese comment to a Java or SQL file or breaks a cross-language link in a translated manual
    Then the verification check fails with a non-zero exit code
    And reports the exact comment location or broken documentation link
