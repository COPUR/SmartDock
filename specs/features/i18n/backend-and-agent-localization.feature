@UC-SMD-01 @SMD-F03
Feature: Localized backend messages and runtime agent content loading
  As a workspace user
  I want backend API responses, validation feedback, official catalog entries, and runtime agent packs resolved in my selected language with Chinese fallback
  So that server responses and AI assistant capabilities match my active workspace locale without breaking canonical skill formats

  @planned
  Scenario: Runtime agent packs and official marketplace catalog load Turkish overlays without polluting pack roots
    Given Turkish locale overlays exist outside canonical skill pack roots for expert packs, prompts, skills, and the official marketplace catalog
    When a client requests expert-pack metadata and official catalog listings with header "Content-Language: tr_TR"
    Then the backend returns Turkish titles, descriptions, and prompt overlays containing zero Han characters
    And expert-pack directory enumeration and byte-for-byte canonical skill format checks remain intact

  @planned
  Scenario: Missing optional locale overlay falls back cleanly to canonical Chinese agent content
    Given a custom runtime skill defines canonical "zh-CN" content without an optional "tr-TR" overlay file
    When the runtime loader resolves that skill for a request with header "Content-Language: tr_TR"
    Then the loader returns the canonical "zh-CN" skill content without throwing a lookup error

  @planned
  Scenario: Backend rejects invalid request payload with localized English validation feedback
    Given all backend modules externalize exception, Jakarta validation, and operation messages across "zh_CN", "en_US", and "tr_TR" bundles
    When a client submits an invalid command payload with header "Content-Language: en_US"
    Then the backend rejects the request with HTTP status 400
    And the error message resolves in English with zero Han characters

  @planned
  Scenario: Backend message parity check fails on missing locale keys or Han characters in English or Turkish bundles
    Given backend localization requires identical key sets across "messages_zh_CN", "messages_en_US", and "messages_tr_TR"
    When a backend message key is missing from "messages_tr_TR" or contains a Han character in "messages_en_US"
    Then the backend localization parity verification fails with a non-zero status
