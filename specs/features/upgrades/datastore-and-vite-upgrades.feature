@UC-SMD-07 @SMD-F21
Feature: Feature-gated PostgreSQL 18, Redis 8, and Vite 8 upgrades
  As a self-hosted customer and maintainer
  I want PostgreSQL 18, Redis 8, and Vite 8 adopted behind explicit release-notes diffs and feature-adoption gates
  So that database, cache, and frontend builds run on current major versions without schema, session, or bundle regressions

  @planned
  Scenario: Fresh SQL bootstrap, migrations, localized menus, and durable transactional constraints pass on PostgreSQL 18
    Given the PostgreSQL 17 to 18 release-notes diff, feature-adoption record, and digest-pinned PostgreSQL 18 image are committed
    When baseline initialization, SQL migrations, localized seed queries, durable approvals, idempotency checks, and "realdb" suites execute against PostgreSQL 18
    Then all database bootstrap, migration, and integration assertions pass cleanly

  @planned
  Scenario: Session caching, distributed locks, rate limits, and rotating refresh tokens pass on Redis 8
    Given the Redis 7 to 8 release-notes diff, feature-adoption record, and digest-pinned Redis 8 image are committed
    When Redisson distributed lock, cache, rate-limit, and refresh-token rotation integration tests execute against Redis 8
    Then all Redis-backed session and concurrency suites pass with zero compatibility errors

  @planned
  Scenario: Frontend production build and localized asset chunks succeed on Vite 8 with 85 percent Vitest coverage
    Given the Vite 8 release-notes diff and feature-adoption record are committed with updated lockfile dependencies
    When frozen-lockfile installation, Vite 8 production bundling, and the Vitest coverage suite execute
    Then code-split chunks and "zh-CN", "en-US", and "tr-TR" locale bundles build cleanly with zero broken imports and at least 85 percent coverage

  @planned
  Scenario: Feature-adoption gate rejects a PostgreSQL, Redis, or Vite major upgrade lacking an adoption record
    Given the CI feature-adoption gate tracks major versions for PostgreSQL, Redis, and Vite
    When a manifest upgrades PostgreSQL 18, Redis 8, or Vite 8 without a corresponding release-notes diff and adoption decision record
    Then the CI feature-adoption check exits non-zero and blocks the upgrade
