@UC-SMD-01 @SMD-F02
Feature: Full frontend UI localization across zh-CN, en-US, and tr-TR
  As a workspace user and tenant administrator
  I want every shell, administration, AI workspace, approval, wallet, sandbox, and marketplace view localized in Chinese, English, and Turkish
  So that users can operate the entire web application without encountering untranslated Chinese strings

  @planned
  Scenario: Tenant administrator signs in and manages system administration views in English
    Given the active frontend locale is set to "en-US"
    When a tenant administrator opens the sign-in screen, authenticates, and navigates through user, role, tenant, and system settings views
    Then the HTML document title, navigation chrome, form labels, and CSS-bound pseudo-element captions render in English
    And zero Han characters appear in any rendered shell or system administration element

  @planned
  Scenario: Workspace user switches AI assistant, approval cards, wallet, sandbox, and marketplace views to Turkish dynamically
    Given an authenticated workspace user is viewing an active AI conversation with a pending approval card in "zh-CN"
    When the user switches the language selector to "tr-TR" and visits the task monitor, wallet ledger, sandbox panel, and agent marketplace
    Then all workspace templates, status badges, approval actions, wallet labels, and marketplace controls update in place to Turkish without reload errors
    And zero unexternalized Han UI literals appear across any rendered view

  @planned
  Scenario: Static CJK UI literal guard rejects an unexternalized Chinese string in frontend source
    Given all 566 frontend source files externalize UI text into modular "zh_CN", "en_US", and "tr_TR" locale namespaces
    When a contributor introduces a hard-coded Han string inside a Vue template, TypeScript module, or CSS content rule
    Then the static CJK UI literal check fails
    And the pull request gate blocks the change until the string is externalized across all three locales
