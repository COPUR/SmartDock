@SMD-24 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-24 @UC-SMD-03 @SMD-FS-03 @SMD-F09 @kaneo-backlog
Feature: Pin all Dockerfile and Docker Compose container images to immutable SHA-256 digests
  As a security administrator and platform operator
  I want every Dockerfile FROM base image and Docker Compose service image pinned to an immutable SHA-256 digest and enforced by CI
  So that deployments are reproducible and protected against mutable upstream container tags

  @happy @supply-chain
  Scenario: Every Dockerfile and Compose service references an immutable SHA-256 image digest
    Given backend, frontend, converter, sandbox Dockerfiles and deployment Compose manifests pin all images by SHA-256 digest
    When the container manifest policy check and Trivy configuration scan inspect all Dockerfiles and Compose files
    Then every "FROM" instruction and Compose "image" entry contains a valid "@sha256:" digest
    And the Trivy configuration scan reports zero critical or unpinned-image findings

  @negative @fail-closed
  Scenario: Supply-chain lint check rejects a mutable tag-only container image reference
    Given the CI supply-chain lint rule enforces immutable SHA-256 image digests
    When a Dockerfile or Compose manifest specifies a tag-only image such as "nginx:1.27-alpine" without an "@sha256:" digest
    Then the container digest lint check fails with a non-zero exit code
    And flags the unpinned image reference without writing partial state

  @idempotency @ci-gate
  Scenario: Re-running the container digest verification gate is deterministic and wired into PR CI
    Given scripts/check_container_digests.py is wired into scripts/ci_gate.py
    When the container digest verification runs twice on the repository
    Then both runs report zero violations and identical checked file counts
