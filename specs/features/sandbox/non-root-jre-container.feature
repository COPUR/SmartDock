@UC-SMD-03 @SMD-F18
Feature: Non-root JRE backend container runtime
  As a security administrator and platform operator
  I want the backend container packaged on a minimal JRE image and executed under an unprivileged non-root user
  So that production containers exclude JDK compiler tooling and eliminate root privilege escalation paths

  @planned
  Scenario: Backend container boots healthy under a non-zero UID on a minimal JRE without JDK binaries
    Given the backend container image is built from a pinned minimal JRE base image with a dedicated unprivileged UID and GID
    When the backend container starts and serves its health probe
    Then the runtime process executes with a non-zero UID and GID
    And the actuator health check reports "UP" while "javac" and "jmap" binaries are absent from the image

  @planned
  Scenario: Trivy image scan reports zero root-user misconfigurations or high-severity vulnerabilities
    Given the production backend JRE container image has been built
    When Trivy runs misconfiguration and vulnerability checks against the image
    Then the scan passes with zero root-user policy violations and zero high or critical vulnerabilities

  @planned
  Scenario: Unprivileged backend runtime denies writes to application JARs and system directories
    Given the backend container is running under its unprivileged non-root user
    When a probe attempts to modify packaged application JAR files or root-owned system directories outside designated temp paths
    Then the filesystem denies the write with a permission error while designated writable work directories continue functioning
