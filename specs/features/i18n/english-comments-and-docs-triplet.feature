@SMD-44 @UC-SMD-01 @SMD-FS-01 @SMD-F05
Feature: SmartDock docs PR 6 rework
  Scenario: Out-of-scope frontend copies are removed
    Given PR 6 adds translated copies of the frontend index pages
    When the rework is pushed
    Then frontend/index.en.html, frontend/index.tr.html, frontend/html/ie.en.html and frontend/html/ie.tr.html are not part of the PR

  Scenario: English navigation stays in English
    Given README.en.md and docs/diagrams.en.html
    When a reader follows their doc links and back-links
    Then every link opens the English version

  Scenario: Diagrams and safety comments are translated
    Given embedded Mermaid diagrams, trees and safety comments in English and Turkish docs
    When the rework is pushed
    Then they are translated, including the warning on the destructive purge command in the English deploy guide
    And executable commands are unchanged

  Scenario: Visible UI strings and alt texts are translated
    Given the three interactive HTML pages and the Turkish README.md
    When a reader opens them
    Then lightbox strings, badges and image alt texts are in the page language

  Scenario: Link checks guard the result
    Given the link checks added by this card
    When they run on the English and Turkish README and diagram pages
    Then broken or wrong-language internal links fail the check
