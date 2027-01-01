@SMD-7 @UC-SMD-07 @SMD-FS-07 @SMD-F-7
Feature: Epic E7 controlled core upgrade sequence and RuoYi-Vue-Plus 6.x no-adoption gate
  As a platform engineer maintaining SmartDock LTS runtimes
  I want an executable feature-adoption manifest and CI verifier governing the core upgrade sequence and independent datastore/bundler tracks
  So that upgrades never skip prerequisites, never drop multi-tenancy, and always document adopted vs no-adoption capabilities

  @SMD-7 @e7-governance
  Scenario: Epic E7 manifest enforces core prerequisite sequence and links completed track verifiers
    Given "docs/decisions/e7-upgrade-gates.yml" declares the core chain ("SMD-34" -> "SMD-35" -> "SMD-36" -> "SMD-37") and independent tracks ("SMD-38", "SMD-39", "SMD-40")
    When "scripts/check_e7_upgrade_gates.py" evaluates the repository
    Then all completed tracks have verified tri-lingual decision records and executable CI gate scripts
    And the RuoYi-Vue-Plus 6.x no-adoption ADR and multi-tenant "TenantHelper.java" invariant pass

  @SMD-7 @fail-closed
  Scenario: Premature core version jump or missing no-adoption ADR is rejected by CI
    Given a repository state violating core sequencing or removing multi-tenant preservation evidence
    When "scripts/check_e7_upgrade_gates.py" runs
    Then the check fails closed with explicit diagnostic errors
