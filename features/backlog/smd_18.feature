@SMD-18 @kaneo-backlog @UC-SMD-01 @SMD-F02
Feature: Localize AI assistant workspace, HITL approval cards, wallet, sandbox, monitor, profile, and market views
  As a workspace user and tenant administrator
  I want the AI assistant workspace, HITL approval cards, task monitor, wallet and billing, sandbox, profile, and agent marketplace views localized across zh-CN, en-US, and tr-TR
  So that users can operate every workflow in Chinese, English, or Turkish without unexternalized Han template, script, or CSS pseudo-element strings

  @happy
  Scenario: Modular zh_CN, en_US, and tr_TR locale namespaces maintain complete key and placeholder parity
    Given the frontend locale registry registers "zh_CN", "en_US", and "tr_TR"
    And the modular namespaces "workspace", "wallet", "sandbox", "market", "monitor", and "profile" are loaded alongside core shell namespaces
    When the locale parity verifier compares all recursive keys and interpolation placeholders across the three locales
    Then all three locales expose the exact same non-empty key tree and placeholder sets
    And neither "en_US" nor "tr_TR" contains any Han characters

  @happy
  Scenario: Workspace user switches AI assistant, HITL approval cards, wallet, sandbox, monitor, profile, and marketplace views across locales dynamically
    Given an authenticated workspace user starts in "zh_CN" with an active approval gate card, billing notice, sandbox resource summary, and marketplace action bar
    When the user switches the active locale dynamically from "zh_CN" to "en_US" and then to "tr_TR"
    Then the HTML document lang attribute updates from "zh-CN" to "en-US" and "tr-TR"
    And approval card actions, billing notices, budget preview copy, recharge validations, sandbox resource summaries, and marketplace controls translate reactively without reload errors

  @happy
  Scenario: Scoped workspace, HITL, wallet, sandbox, market, monitor, and profile sources contain zero hard-coded Han UI or CSS content literals
    Given the static CJK UI literal guard inspects Vue templates, TypeScript modules, and CSS content pseudo-element rules
    When the guard audits all SMD-18 scoped frontend views and components plus all CSS content rules under the AI assistant workspace
    Then zero hard-coded Han UI literals are reported in any scoped template, script, or style block
    And CSS pseudo-element captions in StatPanel and TurnBlock bind reactive localized values through data attributes or CSS custom properties

  @negative
  Scenario: Invalid locale codes and unexternalized Han UI or CSS content strings fail closed
    Given an unsupported locale code such as "fr_FR" or a contributor diff introducing a hard-coded Han string in a Vue template, TypeScript helper, or CSS content rule
    When the locale validator or static CJK UI literal guard evaluates the input
    Then the invalid locale is rejected with an explicit error without mutating active locale state
    And the static CJK UI literal guard reports exact file and line violations to block unexternalized strings

  @idempotency
  Scenario: Re-applying an active locale or re-running the CJK audit produces identical state without side effects
    Given the active frontend locale is already set to "tr_TR"
    When applyLocale("tr_TR") and the static CJK UI literal guard are executed repeatedly
    Then the active locale, persisted language preference, HTML lang attribute, and audit result remain identical with no duplicate side effects
