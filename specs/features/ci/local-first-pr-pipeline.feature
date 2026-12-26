@UC-SMD-04 @SMD-F08
Feature: Free local-first pull request CI pipeline
  As a contributor and maintainer
  I want pull requests verified on free standard runners by invoking the exact local-first gate script developers run offline
  So that test, coverage, secret, vulnerability, and governance regressions are blocked automatically without paid CI lock-in

  @planned
  Scenario: Local-first gate script passes identical verification stages locally and in the pull request workflow
    Given the pull request workflow delegates verification to the local-first gate script on a standard free runner with dependency caching
    When a clean pull request runs the gate script
    Then unified backend and frontend tests, 85 percent JaCoCo and Vitest gates, gitleaks secret scanning, Trivy vulnerability and config scans, and manifest checks all pass
    And coverage and security scan summaries are published without invoking any paid external service

  @planned
  Scenario: Pull request gate stays red when an open BLOCKER is recorded under golden principles v4.0
    Given all unit tests and coverage thresholds currently pass
    When an open "BLOCKER" item is recorded in the golden principles v4.0 governance state
    Then the local-first CI gate exits with a non-zero status
    And prevents the pull request from passing until the blocker is resolved

  @planned
  Scenario: Pull request gate fails on leaked credentials or high-severity Trivy findings
    Given gitleaks and Trivy scans execute as mandatory stages inside the local-first gate script
    When a branch introduces a committed credential token or a dependency with a high or critical CVE
    Then the local-first CI gate terminates with a non-zero exit code
    And reports the failing security stage in the summary output
