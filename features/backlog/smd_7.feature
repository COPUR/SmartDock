@SMD-7 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-7 @UC-SMD-07 @SMD-FS-07 @kaneo-backlog
Feature: Epic E7 feature-gated platform and dependency upgrades governance
  As a platform maintainer and security-conscious operator
  I want SmartDock platform and runtime upgrades governed by an explicit RuoYi-Vue-Plus 6.x no-adoption ADR, a strict ordered core chain, and executable feature-adoption gates
  So that every upgrade justifies adopted capabilities or records a no-adoption decision while preserving multi-tenancy and preventing out-of-order runtime drift

  @happy @no-adoption-adr @multi-tenancy
  Scenario: RuoYi-Vue-Plus 6.x exclusion no-adoption ADR and Epic E7 roadmap pass CI verification
    Given tri-lingual Epic E7 platform upgrade and RuoYi-Vue-Plus 6.x exclusion records exist under "docs/decisions/" and are indexed in "docs/decisions/README"
    And multi-tenancy support ("TenantHelper.java") remains intact without adopting RuoYi-Vue-Plus 6.x
    When "scripts/check_e7_upgrade_gates.py" runs directly and through "scripts/ci_gate.py"
    Then the verifier confirms the RuoYi-Vue-Plus 6.x no-adoption decision preserving multi-tenancy
    And confirms the ordered core chain ("SMD-34" -> "SMD-35" Java 25 LTS -> "SMD-36" Spring Boot 4.2 -> "SMD-37" Spring AI 2.1.1) and independent tracks ("SMD-38" PostgreSQL 18, "SMD-39" Redis 8, "SMD-40" Vite 8)

  @happy @ordered-chain
  Scenario: Live build manifests align with Epic E7 upgrade gate statuses
    Given "docs/decisions/e7-upgrade-gates.yml" records completed, no-adoption, and planned tracks with their prerequisite chain and verifiers
    When the verifier cross-checks "backend/pom.xml", "frontend/package.json", "deploy/docker-compose.yml", and registered gate scripts
    Then completed tracks ("SMD-38" PostgreSQL 18 and "SMD-39" Redis 8) match their pinned Compose services, tri-lingual adoption records, and executable verifiers
    And live runtime versions satisfy the strict core prerequisite ordering

  @negative @fail-closed
  Scenario: Out-of-order core upgrades, RuoYi 6.x adoption, or missing adoption records fail closed
    Given a candidate repository tree where Spring Boot 4.2 is enabled on Java 21, Spring AI 2.1.1 is enabled on Spring Boot 3.5, a downstream core card is marked completed before its prerequisite, RuoYi-Vue-Plus 6.x is adopted, "TenantHelper.java" is removed, or a completed track lacks its adoption record
    When "scripts/check_e7_upgrade_gates.py" validates that repository tree
    Then the verifier exits non-zero and reports every violation without modifying repository state

  @idempotency
  Scenario: Re-running Epic E7 upgrade gates is deterministic and side-effect free
    Given the repository already satisfies all Epic E7 feature-adoption and sequencing checks
    When "scripts/check_e7_upgrade_gates.py" executes repeatedly against the same repository tree
    Then every run returns an identical zero-violation report without creating duplicate records or files
