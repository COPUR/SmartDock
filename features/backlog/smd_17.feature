@SMD-17 @kaneo-backlog @UC-SMD-01 @SMD-F02
Feature: Localize frontend shell, authentication, layout, and system administration views
  As an English, Turkish, or Chinese administrator or workspace user
  I want the frontend shell, static entry HTML, router titles, request/error interceptors, authentication flows, layout chrome, shared components, and core system administration views localized across zh_CN, en_US, and tr_TR
  So that every user can sign in, navigate the shell, and administer users, roles, tenants, and system settings in their chosen language without encountering untranslated Chinese strings

  @happy
  Scenario: All three locale bundles maintain full key parity and clean translations
    Given the modular locale bundles for "zh_CN", "en_US", and "tr_TR" are loaded
    When the recursive key parity check validates the route, login, register, navbar, shell, auth, layout, and system namespaces
    Then all three locales expose the exact same set of leaf translation keys with non-empty strings
    And neither "en_US" nor "tr_TR" contains untranslated Han characters

  @happy
  Scenario: Shell, authentication, layout, and system administration views localize dynamically without hard-coded Han literals
    Given the active frontend locale is switched to "en_US" or "tr_TR"
    When the shell resolves route titles, HTTP error codes, request interceptor prompts, user invite statuses, and login-name change confirmations
    Then every rendered message matches the active locale with zero Han characters
    And the static CJK UI literal guard reports zero unexternalized Han literals across index.html, ie.html, router, interceptors, login, register, layout, shared shell components, and system administration views

  @negative
  Scenario: Unsupported locale input and unexternalized Han UI literals fail closed
    Given an unsupported locale code such as "xx_YY" or an empty string
    When the locale validator processes the unsupported locale
    Then it is rejected with an explicit error and the active locale state remains unchanged
    And when a contributor adds a hard-coded Han string in a Vue template, TypeScript source file, HTML file, or CSS content rule
    Then the static CJK UI literal guard fails with the exact file path and line number

  @idempotency
  Scenario: Repeated locale application and static CJK literal scans are idempotent
    Given the active frontend locale is already set to "tr_TR"
    When "tr_TR" is applied again and the static CJK UI literal guard runs multiple times
    Then the active locale and document language remain unchanged and repeated scans produce identical results
