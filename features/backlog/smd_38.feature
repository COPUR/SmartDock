@SMD-38 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-38 @UC-SMD-07 @SMD-FS-07 @SMD-F21 @kaneo-backlog
Feature: Upgrade PostgreSQL from 17 to 18 behind a feature-adoption gate
  As a platform operator and maintainer
  I want SmartDock self-hosted deployments upgraded from PostgreSQL 17 to PostgreSQL 18 behind a release-notes diff and feature-adoption gate
  So that deployments gain PostgreSQL 18 I/O, indexing, and operational improvements with immutable SHA-256 container pinning and verified schema compatibility

  @happy @feature-adoption
  Scenario: PostgreSQL 17 to 18 release-notes diff and feature-adoption record pass the CI gate
    Given the repository maintains tri-lingual PostgreSQL 18 feature-adoption records under "docs/decisions/"
    When the PostgreSQL 18 feature-adoption gate runs against the repository
    Then the record documents the PostgreSQL 17 to 18 release-notes diff covering "uuidv7()", "io_method" async I/O, B-tree skip scan, "RETURNING" OLD/NEW aliases, and the "/var/lib/postgresql" major-version PGDATA layout
    And every evaluated capability declares an explicit adoption decision or justified deferral aligned with SmartDock's Snowflake "ASSIGN_ID" primary-key contract
    And the tri-lingual decision indexes and deployment guides document the PostgreSQL 17 to 18 dump-and-restore upgrade runbook

  @happy @supply-chain
  Scenario: Deployment Compose manifest and remote backup helper pin PostgreSQL 18 by immutable SHA-256 digest
    Given "deploy/docker-compose.yml" and "deploy/scripts/export-remote-db.sh" configure the self-hosted PostgreSQL container
    When the PostgreSQL 18 upgrade and container digest verifiers inspect deployment manifests and scripts
    Then "deploy/docker-compose.yml" pins "postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5"
    And the PostgreSQL data volume mounts "./data/postgres:/var/lib/postgresql" without the deprecated "/var/lib/postgresql/data" mount point
    And "deploy/scripts/export-remote-db.sh" invokes the same SHA-256-pinned "postgres:18-alpine" image with zero remaining "postgres:17" references

  @negative @fail-closed
  Scenario: Feature-adoption gate rejects missing adoption records, stale PostgreSQL 17 mounts, or unpinned image tags
    Given the CI PostgreSQL 18 feature-adoption gate enforces adoption records and container manifest hygiene
    When a candidate upgrade omits a required release-notes topic, retains "/var/lib/postgresql/data", or leaves an unpinned "postgres:18-alpine" tag
    Then the PostgreSQL 18 feature-adoption gate exits non-zero and reports every violation without modifying repository state

  @bootstrap @realdb
  Scenario: Fresh PostgreSQL 18 bootstrap applies all initdb baselines and passes schema and realdb ledger verification
    Given an isolated PostgreSQL 18 container initialized with the eight default "deploy/sql/initdb/" SQL baselines
    When "deploy/sql/verify-schema.sql" and the "realdb" ledger persistence suite run against PostgreSQL 18
    Then "verify-schema.sql" returns zero missing schema objects and zero default demo accounts
    And the "RunLedgerRealDbTest" realdb suite passes with zero failures and zero skipped tests
