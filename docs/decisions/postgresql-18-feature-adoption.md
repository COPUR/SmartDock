**中文** | [English](postgresql-18-feature-adoption.en.md) | [Türkçe](postgresql-18-feature-adoption.tr.md)

# PostgreSQL 17 -> 18 发行说明差异与特性采纳记录（SMD-38）

- **升级范围**：`postgres:17-alpine` -> `postgres:18-alpine@sha256:8b91ad9fee480dd9c050dd82285299bd6922db2a7cf19afb00fdb936ec561ce5`（PostgreSQL 18.7）
- **需求追踪**：`SMD-38` / `UC-SMD-07` / `SMD-FS-07` / `SMD-F21`
- **门禁脚本**：`scripts/check_pg18_adoption.py`（已接入 `scripts/ci_gate.py`）

## 1. PostgreSQL 17 -> 18 核心变更对比与采纳决策表

| PostgreSQL 18 特性 | 上游变更摘要（17 -> 18） | SmartDock 决策 | 工程依据与取舍 |
|---|---|---|---|
| **异步 I/O（`io_method`）** | 新增异步 I/O 子系统（`io_method = worker \| io_uring \| sync`，默认 `worker`），显著加速顺序扫描、位图堆扫描与 `VACUUM` 预读。 | **采纳（默认 `io_method=worker`）** | 在标准非特权 Docker 容器内开箱即获异步预读收益，无需放开 `io_uring` 所需的额外 seccomp 或宿主内核特权。 |
| **B-tree Skip Scan（跳跃扫描）与优化器增强** | 当复合 B-tree 索引前导列基数较低且查询未指定前导列等值条件时支持跳跃扫描；生成列默认改为虚拟生成列（Virtual Generated Columns）。 | **采纳（引擎透明升级）** | 直接利好 SmartDock 多租户 `(tenant_id, ...)` 复合索引在后台运维巡检与跨租户统计场景下的执行计划，无需改写现有表结构。 |
| **原生 UUIDv7（`uuidv7()`）** | 内置符合 RFC 9562 的时间有序 `uuidv7()` 函数，无需额外扩展。 | **主键明确不采纳（有据豁免）** | SmartDock 跨栈架构铁律规定主键统一使用 64 位雪花算法 `ASSIGN_ID`（`bigint`），前后端序列化与外键关联均围绕 `bigint` 设计；改用 UUID 主键会破坏契约。`uuidv7()` 仅作为可选外部追踪令牌的数据库函数按需可用。 |
| **`RETURNING` 支持 `OLD` / `NEW` 别名** | `INSERT` / `UPDATE` / `DELETE` / `MERGE` 的 `RETURNING` 子句可单次同时返回变更前（`OLD.*`）与变更后（`NEW.*`）字段值。 | **应用层 SQL 暂缓改写** | 现行 `RunLedgerService` 与画像状态流转 SQL 只需返回终态字段，保持现有写法可完全兼容 MyBatis-Plus Mapper 与 `pgjdbc` 42.7.x；待存量环境全部切至 PostgreSQL 18+ 后再按需用于差量审计查询。 |
| **Docker 主版本目录布局（`/var/lib/postgresql`）与 `pg_upgrade`** | 官方 `postgres:18` / `postgres:18-alpine` 镜像将 `VOLUME` 改为 `/var/lib/postgresql`、默认 `PGDATA=/var/lib/postgresql/18/docker`；继续挂载旧路径 `/var/lib/postgresql/data` 会被入口脚本直接拒绝启动。`pg_upgrade` 现支持跨大版本保留优化器统计信息。 | **采纳（`./data/postgres:/var/lib/postgresql`）** | `deploy/docker-compose.yml` 同步更新为 `./data/postgres:/var/lib/postgresql`，数据自动落入主版本子目录 `18/docker`，后续跨大版本升级可在同一挂载点内直接执行 `pg_upgrade --link`。 |
| **默认开启数据页校验和（`initdb`）** | `initdb` 默认启用数据页校验和（`--data-checksums`），可及早发现底层存储静默损坏。 | **采纳** | 全新部署在容器首次建库时自动开启数据页校验和。 |

## 2. 兼容性实测结论

1. **首启基线建库（`deploy/sql/initdb/`）**：默认挂载的 8 份建库脚本（`00_extensions.sql`、`01_schema.sql`、`02_reference.sql`、`03_identity.sql`、`04_role_menu.sql`、`06_profile_protocol.sql`、`07_analytics.sql`、`08_migrations.sql`）在 `postgres:18-alpine` 全新实例上零报错顺序执行，`05_demo_data.optional.sql` 保持在 `/opt/smartdock/demo/` 不自动注入。
2. **结构自检（`deploy/sql/verify-schema.sql`）**：在 PostgreSQL 18 上返回 0 行缺失项，`public` 与 `agentscope` schema 表清单及 `Asia/Shanghai`（`GMT+8`）时区校验全部通过。
3. **JDBC 与真库持久化（`RunLedgerRealDbTest`）**：在真实 PostgreSQL 18 容器上通过 `pgjdbc` 跑通乐观条件更新、多租户隔离谓词、`COALESCE` 与 `RETURNING` 幂等防双退测试。

## 3. PostgreSQL 17 -> 18 存量库升级操作手册

由于 PostgreSQL 跨大版本磁盘目录格式不兼容，且官方 PostgreSQL 18 容器镜像将数据挂载点从 `/var/lib/postgresql/data` 迁移为 `/var/lib/postgresql`（`18/docker`），**存量 PostgreSQL 17 环境严禁直接原位替换镜像标签启动**。标准导出恢复升级步骤如下：

1. **在原 PostgreSQL 17 容器运行状态下导出一份经校验的全量备份**：
   ```bash
   cd /opt/smartdock/deploy
   bash scripts/backup.sh backups/pre-pg18-upgrade.dump
   ```
2. **停应用与旧数据库容器，并将旧版 PG17 数据目录归档留底**：
   ```bash
   docker compose stop backend converter postgres
   docker compose rm -f postgres
   mv data/postgres "data/postgres-pg17-bak-$(date +%Y%m%d-%H%M%S)"
   mkdir -p data/postgres
   ```
3. **更新至新版 `deploy/docker-compose.yml`（钉死 `postgres:18-alpine@sha256:...` 且挂载 `/var/lib/postgresql`）并拉起 PostgreSQL 18**：
   ```bash
   docker compose up -d postgres
   ```
4. **使用 `pg_restore`（`restore-db.sh --recreate`）全量恢复 `pg_dump` 备份并执行统一验收**：
   ```bash
   bash scripts/restore-db.sh --yes --recreate --no-start backups/pre-pg18-upgrade.dump
   docker compose up -d backend frontend
   bash scripts/verify.sh
   ```
5. **回滚口径**：停容器后将 `data/postgres-pg17-bak-*` 移回 `data/postgres`，配回升级前的 `deploy/docker-compose.yml`，重新 `docker compose up -d` 即可恢复原 PostgreSQL 17 实例。
