@SMD-57 @kaneo-backlog @deployment-config-assessment
Feature: Assess upstream deployment and configuration changes: demo mode, admin console URLs, multi-lane dev ports
  As the SmartDock platform and release owner
  I want upstream deployment and configuration changes from the sync (PR !56 demo mode, 2026-12-29 cleared admin console URLs, PRs #7 & #9 multi-lane dev ports) assessed and documented across Turkish, English, and Chinese deployment guides without executing any live deployment
  So that fork settings in Compose, Dockerfiles, and deploy/.env.example remain intact, monitor/job admin links stay empty by default, demo mode behavior is distinguished from 05_demo_data.optional.sql, and multi-lane local development ports are documented consistently

  @happy @fork-settings @admin-urls @demo-mode @multi-lane
  Scenario: Fork container settings, cleared admin console URLs, demo mode, and multi-lane dev variables are verified and documented
    Given the repository COPUR/SmartDock synced with upstream PR !56, the 2026-12-29 fix batch, and PRs #7 and #9
    When the SMD-57 deployment and configuration assessment check runs without triggering any live deployment
    Then deploy/docker-compose.yml, all Dockerfiles, and deploy/.env.example retain the fork's PostgreSQL 18, Redis 8, SHA-256 image digests, non-default secret templates, and SMARTDOCK_STORAGE_WRITE_FREEZE settings
    And frontend/.env.development and frontend/.env.production keep VITE_APP_MONITOR_ADMIN and VITE_APP_SNAILJOB_ADMIN empty by default with per-environment build-time override guidance
    And demo mode (demo.enabled / DEMO_MODE / DEMO_USERNAME / demo_member / 04:00 daily reset) and its distinction from 05_demo_data.optional.sql are documented across Turkish, English, and Chinese docs
    And multi-lane parallel local run variables (VITE_APP_PORT 5188-5197, VITE_API_PROXY_TARGET, SMARTDOCK_SERVER_PORT 8090-8099) are documented across Turkish, English, and Chinese docs

  @negative @fail-closed
  Scenario: Regressed fork container settings, non-empty admin console defaults, or missing tri-lingual documentation fails closed
    Given a repository snapshot where PostgreSQL 18 or Redis 8 compose digests, empty VITE_APP_MONITOR_ADMIN / VITE_APP_SNAILJOB_ADMIN defaults, or tri-lingual deployment documentation are regressed
    When check_smd56_or_smd57 deployment configuration validation evaluates that snapshot
    Then validation fails closed with explicit error messages and exits non-zero without writing partial state

  @idempotency
  Scenario: Re-running the SMD-57 deployment and configuration assessment gate is idempotent
    Given the SMD-57 assessment documentation and CI verification gate are in place
    When check_smd57_deploy_config.py runs multiple times against the repository
    Then every execution produces identical zero-error output with zero mutated files or deployment side effects
