@UC-SMD-03 @SMD-F17
Feature: Default isolated local sandbox route and locked-down OpenSandbox egress
  As a security administrator and platform operator
  I want sandbox workloads routed by default to a no-network read-only local sandbox and OpenSandbox locked down to explicit egress allowlists
  So that untrusted agent code cannot exfiltrate data over the network or tamper with container root filesystems

  @planned
  Scenario: Unconfigured sandbox execution runs on the default isolated local route with bounded noexec scratch tmpfs
    Given no explicit sandbox route override is specified for an agent tool execution
    And the gVisor runtime compatibility and overhead evaluation ADR is committed
    When the workload writes temporary calculation data inside the designated scratch directory
    Then execution runs on the isolated local route with "--network=none", read-only root filesystem, and bounded "noexec" scratch tmpfs
    And returns the computed output cleanly

  @planned
  Scenario: Default isolated local sandbox blocks outbound network sockets and root filesystem writes
    Given a sandbox script runs on the default isolated local execution route
    When the script attempts to open an outbound TCP socket or write a file under "/etc" or "/usr"
    Then both the outbound network connection and the root filesystem write fail immediately with permission or network-unreachable errors

  @planned
  Scenario: OpenSandbox blocks unallowlisted outbound egress and root filesystem tampering
    Given OpenSandbox is configured with a read-only root filesystem and a default-deny outbound egress policy
    When a workload routed to OpenSandbox attempts an outbound request to a destination outside the operator allowlist
    Then OpenSandbox blocks the outbound connection and records the denied egress attempt
