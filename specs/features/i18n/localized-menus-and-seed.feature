@UC-SMD-01 @SMD-F04
Feature: Locale-aware SQL menu labels and seed data
  As a workspace user and tenant administrator
  I want database-driven navigation menus, role names, and seeded reference records delivered in Chinese, English, or Turkish
  So that navigation hierarchies and reference lookups match the selected workspace language on both fresh and migrated databases

  @planned
  Scenario: Navigation menu hierarchy and seeded dictionary labels resolve in English and Turkish
    Given the database contains localized menu and reference seed translations for "zh-CN", "en-US", and "tr-TR"
    When an authenticated user queries the navigation menu tree and seeded dictionary endpoints with "Content-Language: tr_TR" and then "Content-Language: en_US"
    Then the menu hierarchy and reference labels return Turkish strings for "tr_TR" and English strings for "en_US"
    And zero default seeded menu items remain untranslated

  @planned
  Scenario: Fresh SQL bootstrap and incremental migration produce identical localized seed tables
    Given one database instance is initialized from the baseline bootstrap scripts and a second instance is upgraded through incremental SQL migrations
    When localized rows in menu, role, and dictionary seed tables are compared between both databases
    Then both databases contain identical "zh-CN", "en-US", and "tr-TR" translation rows

  @planned
  Scenario: SQL synchronization gate fails when baseline and deployment initdb seed scripts drift
    Given an automated synchronization check guards "backend/script/sql/baseline" and "deploy/sql/initdb"
    When a contributor edits a localized menu seed row in only one of the two SQL directories
    Then the SQL baseline synchronization check fails with a non-zero exit code
    And reports the diverging seed script before merge
