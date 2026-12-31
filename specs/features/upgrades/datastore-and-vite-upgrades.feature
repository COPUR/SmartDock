@SMD-38 @UC-SMD-07 @SMD-FS-07 @SMD-F21
Feature: Datastore and toolchain upgrades behind a feature-adoption gate
  As a platform operator and security-conscious maintainer
  I want datastore major upgrades governed by a release-notes diff, explicit feature-adoption record, immutable SHA-256 digest pinning, and live schema verification
  So that self-hosted SmartDock upgrades are reproducible, auditable, and regression-free

  @SMD-38 @postgresql-18
  Scenario: PostgreSQL 17 to 18 release-notes diff and feature-adoption gate pass in CI
    Given tri-lingual PostgreSQL 18 feature-adoption records exist under "docs/decisions/" and are indexed in "docs/decisions/README"
    When "scripts/check_pg18_adoption.py" runs directly and through "scripts/ci_gate.py"
    Then the verifier confirms evaluated decisions for "uuidv7()", "io_method", B-tree skip scan, "RETURNING" OLD/NEW aliases, and "/var/lib/postgresql" PGDATA layout
    And confirms "deploy/docker-compose.yml", "deploy/scripts/export-remote-db.sh", "deploy/README", and "docs/deploy" consistently target PostgreSQL 18 with immutable "@sha256:" pinning

  @SMD-38 @postgresql-18 @fail-closed
  Scenario: Feature-adoption verifier fails closed on incomplete records or legacy PostgreSQL 17 configuration
    Given "scripts/check_pg18_adoption.py" validates a candidate repository tree
    When the adoption record omits an evaluated capability or a deployment manifest keeps "postgres:17" or "/var/lib/postgresql/data"
    Then the verifier exits with a non-zero status code and lists each violation

  @SMD-38 @postgresql-18 @realdb
  Scenario: Fresh PostgreSQL 18 bootstrap satisfies schema checklist and realdb persistence tests
    Given an ephemeral "postgres:18-alpine" instance initialized strictly from the eight production "deploy/sql/initdb/" SQL scripts
    When "deploy/sql/verify-schema.sql" and "RunLedgerRealDbTest" execute against the PostgreSQL 18 database
    Then zero schema discrepancies are reported and all realdb persistence assertions pass

  @SMD-39 @redis-8
  Scenario: Redis 7 to 8 release-notes diff and feature-adoption gate pass in CI
    Given tri-lingual Redis 8 feature-adoption records exist under "docs/decisions/" and are indexed in "docs/decisions/README"
    When "scripts/check_redis8_adoption.py" runs directly and through "scripts/ci_gate.py"
    Then the verifier confirms evaluated decisions for "HEXPIRE", "io-threads", built-in data structures (JSON/Vector/Bloom), "Redisson" 3.52.0 ("RLock", "RRateLimiter"), and "appendonly" / "BGSAVE" upgrade guidance
    And confirms "deploy/docker-compose.yml", "backend/script/docker/docker-compose.yml", "docs/deploy", and "README" consistently target Redis 8 with immutable "@sha256:" pinning

  @SMD-39 @redis-8 @fail-closed
  Scenario: Redis 8 feature-adoption verifier fails closed on incomplete records or legacy Redis 7 configuration
    Given "scripts/check_redis8_adoption.py" validates a candidate repository tree
    When the adoption record omits an evaluated capability or a Compose manifest keeps "redis:7" or drops "@sha256:" pinning
    Then the verifier exits with a non-zero status code and lists each violation

  @SMD-39 @redis-8 @realredis
  Scenario: Live Redis 8 container satisfies Redisson cache, distributed lock, rate-limit, and refresh-token rotation verification
    Given an ephemeral "redis:8-alpine" container running with "--requirepass" and "--appendonly yes"
    When Redisson 3.52.0 executes cache, "RLock", "RRateLimiter", and refresh-token rotation integration checks against Redis 8
    Then all assertions pass with zero errors and verified Redisson compatibility
