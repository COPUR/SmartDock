@UC-SMD-03 @SMD-F11
Feature: Short-lived 15-30 minute access tokens with refresh rotation
  As a security administrator and workspace user
  I want access tokens capped at 15 to 30 minutes paired with single-use rotating refresh tokens and reuse family revocation
  So that stolen bearer tokens expire quickly while active users remain signed in seamlessly

  @planned
  Scenario: Expired 15-minute access token triggers single-flight refresh rotation during concurrent client requests
    Given an authenticated session holds an access token configured with a 15-minute TTL and an active refresh token in Redis
    When the access token expires and the frontend dispatches three concurrent API requests
    Then the client interceptor executes a single refresh rotation call to obtain a new short-lived access token and rotated refresh token
    And all three pending API requests replay once with the new access token and succeed

  @planned
  Scenario: Explicit logout immediately revokes the active refresh token family
    Given an authenticated user holds a valid access token and rotating refresh token pair
    When the user signs out and a client subsequently attempts to exchange that refresh token
    Then the refresh endpoint rejects the request with HTTP status 401
    And no new access or refresh token is issued

  @planned
  Scenario: Replaying an already-rotated refresh token revokes the entire token family
    Given refresh token "rt-gen-1" has already been rotated to "rt-gen-2" within token family "fam-1001"
    When an attacker or stale client replays the consumed refresh token "rt-gen-1"
    Then reuse detection revokes the entire refresh token family "fam-1001" including "rt-gen-2" in Redis
    And subsequent refresh attempts in family "fam-1001" fail with HTTP status 401 requiring fresh authentication
