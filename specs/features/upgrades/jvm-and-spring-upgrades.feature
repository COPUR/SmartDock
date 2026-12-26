@UC-SMD-07 @SMD-F20
Feature: Multi-tenancy preservation ADR and feature-gated Java 25, Spring Boot 4.2, and Spring AI 2.1.1 upgrades
  As a self-hosted customer and maintainer
  I want SmartDock upgraded sequentially to Java 25 LTS, Spring Boot 4.2, and Spring AI 2.1.1 behind feature-adoption gates while rejecting RuoYi-Vue-Plus 6.x
  So that multi-tenancy stays intact on modern supported JVM and Spring releases

  @planned
  Scenario: RuoYi-Vue-Plus 6.x exclusion ADR preserves multi-tenancy while Java 25 LTS compiles and runs cleanly
    Given a justified no-adoption ADR documents excluding RuoYi-Vue-Plus 6.x so multi-tenancy is preserved
    And the Java 21 to Java 25 LTS release-notes diff and feature-adoption record are registered in the governance manifest
    When all backend modules compile with "--release 25" and run on the pinned non-root JRE 25 runtime
    Then multi-tenant isolation tests, all backend test tags, and 85 percent JaCoCo gates pass on JDK 25

  @planned
  Scenario: Backend serves HTTP and SSE traffic on Spring Boot 4.2 with Jackson 3 and modular starters
    Given the Spring Boot 3.5 to 4.2 release-notes diff and feature-adoption record are committed
    And Undertow is replaced by Tomcat or Jetty alongside Jackson 3 "tools.jackson" serializers and Spring Boot 4.2 modular starters
    When the application starts and processes authenticated REST, SSE, MyBatis-Plus, Redis, OpenTelemetry, and actuator requests
    Then all endpoints respond cleanly with zero legacy Undertow or Jackson 2 incompatibilities

  @planned
  Scenario: Assistant chat, streaming, tool callbacks, and model observations pass on Spring AI 2.1.1
    Given the Spring AI 2.1.1 release-notes diff and feature-adoption record are committed on top of Spring Boot 4.2
    When the dependency tree resolves and assistant chat, streaming, tool execution, protocol adapter, and telemetry test suites execute
    Then all Spring AI artifacts resolve to version "2.1.1" with zero deprecated bridge workarounds and at least 85 percent module coverage

  @planned
  Scenario: Feature-adoption gate blocks a JVM or Spring upgrade missing a release-notes diff or adoption record
    Given the CI feature-adoption gate inspects runtime and framework versions declared in build files
    When a pull request bumps Java, Spring Boot, or Spring AI without a matching release-notes diff and feature-adoption or justified no-adoption record
    Then the CI feature-adoption gate fails with a non-zero exit code
