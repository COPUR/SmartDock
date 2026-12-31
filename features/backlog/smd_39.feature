@SMD-39 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-39 @UC-SMD-07 @SMD-FS-07 @SMD-F21 @kaneo-backlog
Feature: Upgrade Redis from 7 to 8 behind a feature-adoption gate
  As a platform operator and maintainer
  I want SmartDock caching, distributed locks, rate limiting, and token refresh storage upgraded from Redis 7 to Redis 8 behind a release-notes diff and feature-adoption gate
  So that deployments gain Redis 8 performance and security improvements with immutable SHA-256 container pinning and verified Redisson compatibility

  @happy @feature-adoption
  Scenario: Redis 7 to 8 release-notes diff and feature-adoption record pass the CI gate
    Given the repository maintains tri-lingual Redis 8 feature-adoption records under "docs/decisions/"
    When the Redis 8 feature-adoption gate runs against the repository
    Then the record documents the Redis 7 to 8 release-notes diff covering hash field expiration ("HEXPIRE" / "HSETEX"), I/O threading ("io-threads"), built-in data structures (JSON, Time Series, Probabilistic/Bloom, Vector Sets), "Redisson" 3.52.0 compatibility ("RLock", "RRateLimiter", "RBucket", refresh-token rotation), and "appendonly" / "BGSAVE" upgrade guidance
    And every evaluated capability declares an explicit adoption decision or justified no-adoption rationale
    And the tri-lingual decision indexes and deployment guides document the Redis 7 to 8 upgrade and rollback runbook

  @happy @supply-chain
  Scenario: Compose manifests pin Redis 8 by immutable SHA-256 digest
    Given "deploy/docker-compose.yml" and "backend/script/docker/docker-compose.yml" configure the Redis container
    When the Redis 8 upgrade and container digest verifiers inspect deployment manifests
    Then both Compose manifests pin "redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2"
    And "deploy/docker-compose.yml" enforces "--requirepass" and "--appendonly yes" with zero remaining "redis:7" references
    And "docs/deploy" and root "README" files consistently document "redis:8-alpine" and "Redis 8"

  @negative @fail-closed
  Scenario: Feature-adoption gate rejects missing adoption records, stale Redis 7 manifests, or unpinned image tags
    Given the CI Redis 8 feature-adoption gate enforces adoption records and container manifest hygiene
    When a candidate upgrade omits a required release-notes topic, retains "redis:7-alpine" or "redis:7.2.8", or drops "--appendonly" / "@sha256:" pinning
    Then the Redis 8 feature-adoption gate exits non-zero and reports every violation without modifying repository state

  @idempotency
  Scenario: Re-running the Redis 8 feature-adoption gate is deterministic and side-effect free
    Given the repository already satisfies all Redis 8 feature-adoption and pinning checks
    When the Redis 8 feature-adoption gate runs repeatedly against the same repository tree
    Then every run returns an identical zero-violation report without creating duplicate records or files

  @integration @realredis
  Scenario: Live Redis 8 container passes Redisson cache, distributed lock, rate-limit, and refresh-token rotation verification
    Given an isolated "redis:8-alpine" container started with "--requirepass" and "--appendonly yes"
    When Redisson 3.52.0 executes cache TTL, "RLock" mutual exclusion, "RRateLimiter" permit exhaustion, and refresh-token rotation checks against Redis 8
    Then all cache, distributed lock, rate-limit, and refresh-token rotation assertions pass with zero errors
