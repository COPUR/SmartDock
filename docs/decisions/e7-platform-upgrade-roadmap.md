**中文** | [English](e7-platform-upgrade-roadmap.en.md) | [Türkçe](e7-platform-upgrade-roadmap.tr.md)

# Epic E7：特性采纳门禁驱动的平台与依赖升级治理及 RuoYi-Vue-Plus 6.x 不采纳 ADR（SMD-7 / SMD-34）

- **追溯标识**：`SMD-7` / `SMD-34` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-7`
- **治理分工**：由 Gemini（`agy`）起草，工程负责人（Engineering Lead）于 2026-12-27 审查批准（起草者不自批）
- **自动化验证门禁**：`scripts/check_e7_upgrade_gates.py`（已接入 `scripts/ci_gate.py`），规则清单见 [e7-upgrade-gates.yml](e7-upgrade-gates.yml)

## 1. RuoYi-Vue-Plus 6.x 排除不采纳决策（No-Adoption ADR / SMD-34）

- **决策结论**：**明确不采纳（No-Adoption）上游 RuoYi-Vue-Plus 6.x**，保持当前多租户底座并按核心依赖链独立升级底层 LTS 运行时。
- **核心理由（多租户保留不变量）**：
  1. SmartDock 全栈业务表（画像事件、分析汇总、AI 助手会话/记忆/专家/外接知识库、积分账本）均以 `tenant_id` 与 `TenantHelper` 作为核心隔离边界。
  2. 上游 RuoYi-Vue-Plus 6.x 移除/重构了既有企业级多租户体系；强行跟随 6.x 将破坏 SmartDock 的租户隔离、租户套餐与跨租户管理能力。
  3. CI 门禁持续验证 `backend/pom.xml` 未引入 RuoYi-Vue-Plus 6.x 且 `TenantHelper.java` 保持完整。

## 2. 受控核心升级链（必须严格按序推进，禁止跳级）

每一项升级必须先输出「新旧版本发行说明差异 + 逐项特性采纳/明确不采纳结论」的三语决策记录及自动化 CI 门禁，方可合并：

| 顺序 | 卡片 | 目标升级 | 前置依赖 | 必须评估的平台能力 | 当前状态 |
|---|---|---|---|---|---|
| 1 | `SMD-34` | 排除 RuoYi-Vue-Plus 6.x | — | 保留多租户（`tenant_id`、`TenantHelper`、租户套餐与 AI 租户治理） | **明确不采纳（已记录）** |
| 2 | `SMD-35` | Java 21 -> **Java 25 LTS** | `SMD-34` | JEP 491 虚拟线程去钉扎、JEP 506 Scoped Values、JEP 519 紧凑对象头、分代 GC | 计划中（当前 `pom.xml` 为 Java 21） |
| 3 | `SMD-36` | Spring Boot 3.5 -> **Spring Boot 4.2** | `SMD-35` | 模块化 starters、**Jackson 3** 迁移、**Tomcat/Jetty** 容器选型评估、Spring Framework 7 | 计划中（当前 `3.5.14`） |
| 4 | `SMD-37` | Spring AI 1.1.5 -> **Spring AI 2.1.1** | `SMD-36` | Spring Boot 4.2 兼容对齐、Advisor/工具调用 API 差异、后台任务边界（主链仍归 AgentScope） | 计划中（当前 `1.1.5`） |

> **硬顺序护栏**：CI 门禁拒绝任何越级升级（例如在 Java 21 上提前升级 Spring Boot 4.2，或在 Spring Boot 3.5 上提前升级 Spring AI 2.1.1）。

## 3. 独立升级轨道（同样受特性采纳门禁约束）

| 卡片 | 目标升级 | 采纳/门禁状态 | 证据与 CI 门禁 |
|---|---|---|---|
| `SMD-38` | PostgreSQL 17 -> **PostgreSQL 18** | **已完成** | [postgresql-18-feature-adoption.md](postgresql-18-feature-adoption.md) · `scripts/check_pg18_adoption.py` |
| `SMD-39` | Redis 7 -> **Redis 8** | **已完成** | [redis-8-feature-adoption.md](redis-8-feature-adoption.md) · `scripts/check_redis8_adoption.py` |
| `SMD-40` | Vite 7 -> **Vite 8** | 计划中（当前 `7.3.2`） | 需评估 Rolldown、Lightning CSS 与 Vitest/生产分包兼容性后过门禁 |

## 4. 特性采纳门禁强制要求

1. **禁止盲升版本**：每个升级必须提供三语决策记录（`.md` / `.en.md` / `.tr.md`）并登记于 `docs/decisions/README.*`。
2. **逐项决策**：每项上游核心能力必须写明 **Adopt（采纳）**、**No-Adoption（明确不采纳及理由）** 或 **Deferred（暂缓）**。
3. **自动回归**：升级完成后必须新增独立校验脚本并接入 `scripts/ci_gate.py`，保证本地与免费 CI 一致执行且零测试削弱。
