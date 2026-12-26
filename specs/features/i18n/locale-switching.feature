@UC-SMD-01 @SMD-F01
Feature: Locale switcher, bundle foundation, and key-parity verification
  As a workspace user and tenant administrator
  I want to switch SmartDock among Chinese, English, and Turkish backed by synchronized locale bundles
  So that UI controls, Element Plus components, and framework messages render consistently without missing translations

  @planned
  Scenario: Default workspace session starts in Chinese and switches cleanly to Turkish
    Given a new browser session opens SmartDock with no stored locale preference
    When the workspace user selects "Turkish (tr-TR)" from the language switcher displaying Chinese, English, and Turkish
    Then the active UI locale and persisted preference update to "tr-TR"
    And Element Plus components switch to the "tr" locale mapping
    And outgoing API requests carry the "Content-Language: tr_TR" header

  @planned
  Scenario: Backend resolves framework messages in English when Content-Language specifies en_US
    Given the workspace user has switched the active locale to "en-US"
    When the client invokes a framework status endpoint with header "Content-Language: en_US"
    Then the response message resolves from the "messages_en_US" bundle
    And the returned message text contains zero Han characters

  @planned
  Scenario: Key-parity gate fails when translation keys diverge or residual Han characters appear in English or Turkish bundles
    Given the canonical "zh-CN" frontend and backend bundles define 118 UI keys and 59 backend message keys
    When a bundle change omits a key from "tr-TR" or leaves a Han character inside an "en-US" translation value
    Then the automated locale key-parity and character-set verification fails with a non-zero status
    And the failure report identifies the mismatched locale bundle and offending key
