@UC-SMD-07 @SMD-F24
Feature: SmartDock v2.0.0-i18n tri-lingual changelog, version bump, and release sign-off
  As a self-hosted customer and maintainer
  I want SmartDock v2.0.0-i18n packaged with synchronized Chinese, English, and Turkish changelogs, consistent version metadata, and green verification gates
  So that customers receive an auditable, strictly anonymous tri-lingual release

  @planned
  Scenario: Tri-lingual v2.0.0-i18n changelogs maintain section parity and strict owner anonymity
    Given "v2.0.0-i18n" changelog documents are authored in "zh-CN", "en-US", and "tr-TR"
    When the release documentation parity and anonymity check inspects all three changelogs
    Then each changelog contains matching sections covering localization, security fixes, correctness guarantees, sandbox hardening, observability, and LTS upgrades
    And zero personal names, emails, hostnames, or local filesystem paths appear in any changelog file

  @planned
  Scenario: Version metadata reports 2.0.0-i18n across Maven modules, frontend package, OpenAPI, and deployment manifests
    Given epics E1 through E8 are merged and all version descriptors are bumped to "2.0.0-i18n"
    When the release readiness check inspects Maven POMs, "frontend/package.json", OpenAPI metadata, and deployment manifests alongside the local-first CI gate
    Then every component reports version "2.0.0-i18n" consistently
    And the full local-first CI, coverage, security, and BDD regression gate passes 100 percent green for tag "v2.0.0-i18n"

  @planned
  Scenario: Release sign-off aborts if any version descriptor drifts, an open BLOCKER remains, or a verification gate fails
    Given the release readiness check guards annotated tag "v2.0.0-i18n" and release payload generation
    When a module POM retains an older version string or an open "BLOCKER" or failing CI check is present
    Then release sign-off fails with a non-zero exit code and refuses to mark "v2.0.0-i18n" ready for publication
