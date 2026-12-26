@UC-SMD-04 @SMD-F07
Feature: Per-module and bundle-wide 85% JaCoCo and Vitest coverage gates
  As a contributor and maintainer
  I want automated test coverage measured and enforced at 85 percent or higher across every backend Maven module, the aggregate backend bundle, and the frontend suite
  So that security, correctness, and platform upgrades cannot merge with untested code paths

  @planned
  Scenario: Unified verification run produces per-module JaCoCo, aggregate backend, and Vitest reports meeting 85 percent coverage
    Given JaCoCo per-module and aggregate reporting and the Vitest coverage provider are configured with 85 percent minimum thresholds
    When the unified verification command completes across backend and frontend suites
    Then every individual backend Maven module, the aggregate backend bundle, and the frontend Vitest suite report at least 85 percent coverage
    And zero pre-existing tests are excluded, weakened, or deleted

  @planned
  Scenario: Backend coverage gate fails when an uncovered class drops one Maven module below 85 percent
    Given aggregate backend bundle coverage remains above 85 percent
    When a contributor adds untested branching code that lowers a single backend Maven module to 84 percent coverage
    Then the JaCoCo verification check fails the build with a non-zero exit status
    And identifies the specific Maven module below the 85 percent floor

  @planned
  Scenario: Frontend coverage gate fails when untested component logic lowers Vitest coverage below 85 percent
    Given the frontend Vitest suite enforces an 85 percent coverage gate
    When a pull request introduces uncovered Vue or TypeScript branches that drop frontend coverage to 83 percent
    Then the Vitest coverage gate exits non-zero and blocks verification
