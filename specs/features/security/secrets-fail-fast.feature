@UC-SMD-03 @SMD-F10
Feature: Fail-fast production JWT secret validation and secret-leak baseline
  As a security administrator and platform operator
  I want non-local deployments to abort immediately on missing or default JWT secrets while reading demo and RSA keys strictly from environment variables
  So that SmartDock can never start in production with known sample credentials or tracked cryptographic keys

  @planned
  Scenario: Production profile boots cleanly when strong JWT secret and externalized RSA keys come from environment variables
    Given "SMARTDOCK_JWT_SECRET" is set to a high-entropy secret distinct from the sample default
    And required RSA key material and externalized credentials are supplied through environment variables
    When the backend starts under the "prod" profile
    Then startup secret validation succeeds and the application enters a healthy serving state
    And repository scanning with gitleaks reports zero findings against ".gitleaks.toml"

  @planned
  Scenario: Non-local startup aborts immediately when SMARTDOCK_JWT_SECRET is missing, weak, or equal to the sample default
    Given the backend is configured to run under a non-local profile such as "prod" or "staging"
    When "SMARTDOCK_JWT_SECRET" is empty, below minimum entropy, or equal to the sample placeholder value
    Then application startup aborts before accepting HTTP requests
    And logs an actionable configuration error instructing the operator to set a strong "SMARTDOCK_JWT_SECRET"

  @planned
  Scenario: Secret scan fails when a hardcoded RSA private key or credential literal is committed
    Given tracked configuration files reference only ".env.example" placeholders and environment variables
    When a commit introduces an embedded PEM private key or hardcoded demo password into a tracked file
    Then the gitleaks verification check exits non-zero and blocks the change
