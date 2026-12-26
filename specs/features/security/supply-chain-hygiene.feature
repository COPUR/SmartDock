@UC-SMD-03 @SMD-F09
Feature: Dependency CVE patching and immutable container image digests
  As a security administrator and platform operator
  I want vulnerable database drivers patched, unused serialization libraries removed, and every container image pinned to an immutable SHA-256 digest
  So that builds and deployments are protected against known CVEs and mutable upstream container tags

  @planned
  Scenario: Backend dependency graph resolves PostgreSQL JDBC 42.7.15 and excludes unused Fory serialization
    Given "postgresql.version" is upgraded to "42.7.15" for CVE-2026-42198 and "fory-core" is removed from "ruoyi-common-redis"
    When the dependency enforcer inspects the resolved multi-module Maven classpath
    Then every backend module resolves "org.postgresql:postgresql:42.7.15" with zero "42.7.3" artifacts
    And "fory-core" and dead commented Fory serialization code are absent while all Redis module tests pass

  @planned
  Scenario: Every Dockerfile and Compose service references an immutable SHA-256 image digest
    Given backend, frontend, converter, sandbox Dockerfiles and deployment Compose manifests pin all images by SHA-256 digest
    When the container manifest policy check and Trivy configuration scan inspect all Dockerfiles and Compose files
    Then every "FROM" instruction and Compose "image" entry contains a valid "@sha256:" digest
    And the Trivy configuration scan reports zero unpinned-image findings

  @planned
  Scenario: Supply-chain lint check rejects a mutable tag-only container image reference
    Given the CI supply-chain lint rule enforces immutable SHA-256 image digests
    When a Dockerfile or Compose manifest specifies a tag-only image such as "nginx:1.27-alpine" without an "@sha256:" digest
    Then the container digest lint check fails with a non-zero exit code
    And flags the unpinned image reference
