@SMD-24 @UC-SMD-03 @SMD-FS-03 @SMD-F09
Feature: Immutable container image digests across Dockerfiles and Compose manifests
  As a security administrator and platform operator
  I want every container image in Dockerfiles and Docker Compose manifests pinned to an immutable SHA-256 digest
  So that builds and deployments are protected against mutable upstream container tags

  Scenario: Every Dockerfile and Compose service references an immutable SHA-256 image digest
    Given backend, frontend, converter, sandbox Dockerfiles and deployment Compose manifests pin all images by SHA-256 digest
    When the container manifest policy check and Trivy configuration scan inspect all Dockerfiles and Compose files
    Then every "FROM" instruction and Compose "image" entry contains a valid "@sha256:" digest
    And the Trivy configuration scan reports zero unpinned-image findings

  Scenario: Supply-chain lint check rejects a mutable tag-only container image reference
    Given the CI supply-chain lint rule enforces immutable SHA-256 image digests
    When a Dockerfile or Compose manifest specifies a tag-only image such as "nginx:1.27-alpine" without an "@sha256:" digest
    Then the container digest lint check fails with a non-zero exit code
    And flags the unpinned image reference
