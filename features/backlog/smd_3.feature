@SMD-3 @UC-SMD-BACKLOG @SMD-FS-BACKLOG @SMD-F-3 @UC-SMD-04 @SMD-F08 @kaneo-backlog
Feature: Epic E3: Free, Local-First Pull Request Continuous Integration
  As the owner of the SMD backlog
  I want Kaneo card SMD-3 delivered as specified
  So that the queued card leaves the backlog with verified behaviour

  @happy
  Scenario: SMD-3 is implemented as described
    Given the repository COPUR/SmartDock at main
    When the change for "Epic E3: Free, Local-First Pull Request Continuous Integration" is applied
    Then the acceptance checks for SMD-3 pass and a pull request to main is opened

  @negative
  Scenario: Invalid or incomplete input for SMD-3 fails closed
    Given an input that violates the rules of "Epic E3: Free, Local-First Pull Request Continuous Integration"
    When the change handles that input
    Then it is rejected with an explicit error and no partial state is written

  @idempotency
  Scenario: Re-running SMD-3 does not duplicate effects
    Given the change for SMD-3 was already applied
    When the same operation runs again
    Then the result is unchanged and no duplicate record, file or pull request is created
