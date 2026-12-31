**中文** | [English](redis-8-feature-adoption.en.md) | [Türkçe](redis-8-feature-adoption.tr.md)

# Redis 7 -> 8 发行说明差异与特性采纳记录（SMD-39）

- **升级范围**：`redis:7-alpine` / `redis:7.2.8` -> `redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2`（Redis 8.12.2）
- **追踪标识**：`SMD-39` / `UC-SMD-07` / `SMD-FS-07` / `SMD-F21`
- **自动化门禁**：`scripts/check_redis8_adoption.py`（已接入 `scripts/ci_gate.py`）

## 1. Redis 7 -> 8 发行说明差异与特性采纳矩阵

| Redis 8 能力 | 上游变更摘要（7 -> 8） | SmartDock 决策 | 工程依据 |
|---|---|---|---|
| **Hash 字段级过期（`HEXPIRE` / `HSETEX` / `HGETEX`）** | 扩展 Hash 字段级 TTL 能力，新增 `HSETEX` / `HGETEX` / `HGETDEL` 等原子组合命令，可在单个 Hash 键内对字段独立设置过期时间并读写。 | **暂缓采纳（有据推迟）** | SmartDock 的 `PlusSpringCacheManager`（`RMap` / `RMapCache`）与 `PlusSaTokenDao`（`RBucket` + `Duration` TTL）统一通过 Redisson 3.52.0 抽象层管理键过期。直接裸调 `HEXPIRE`/`HSETEX` 会绕过 Redisson 编解码器与键前缀映射，待 Redisson 原生暴露 Redis 8 字段级 TTL API 后再评估。 |
| **异步 I/O 线程与命令引擎优化（`io-threads`）** | 重构 I/O 线程（`io-threads`）并优化核心命令执行、复制流与 AOF 重写路径，降低尾延迟并提升吞吐。 | **采纳（沿用引擎默认；`io-threads` 保持默认）** | SmartDock 直接继承 Redis 8 更快的单线程命令循环与 AOF 效率；在 `deploy/docker-compose.yml` 单核限额（`cpus: 1.0`）下保持默认单线程 I/O，避免多线程争抢 CPU。 |
| **内置数据结构（JSON、Time Series、概率结构 Bloom/Cuckoo、Vector Sets 与 Query Engine）** | 在 Redis 8 发行镜像中直接内置 JSON、时序、布隆/布谷鸟过滤器、查询引擎及 Vector Sets（`VADD` / `VSIM`）。 | **有据不采纳** | SmartDock 的持久化业务数据、分析账本与向量均落 PostgreSQL 18；Redis 严格定位于易失缓存、分布式锁（`RLock`）、限流（`RRateLimiter`）与 Sa-Token 会话/刷新令牌存储，受 `maxmemory 256mb` + `volatile-lru` 约束。在 Redis 内重复维护 JSON/向量索引会挤占 256 MB 内存上限并与 PostgreSQL 18 产生双写复杂度。 |
| **Redisson 3.52.0 协议与 Lua 兼容性（`RBucket`、`RLock`、`RRateLimiter`、Sa-Token）** | 保持 Redisson 分布式锁、限流器与缓存管理器所依赖的 RESP2/RESP3 协议语义与 Lua 脚本（`EVAL` / `EVALSHA`）行为。 | **采纳并实测通过** | 已基于真实 `redis:8-alpine`（Redis 8.12.2）+ Redisson 3.52.0 完成实机验证，覆盖对象缓存与 TTL（`RBucket`）、分布式锁互斥与释放（`RLock`）、限流令牌耗尽与窗口恢复（`RRateLimiter`）以及刷新令牌轮换（原子签发、旧令牌立即失效与 TTL 保持）。 |
| **持久化与安全（`--requirepass`、`--appendonly yes`、`BGSAVE`）** | 兼容 Redis 7 的 RDB/AOF 持久化格式，支持多段 AOF 与口令鉴权健康检查。 | **采纳** | `deploy/docker-compose.yml` 强制开启 `--requirepass`、`--appendonly yes`、`--maxmemory 256mb` 与 `--maxmemory-policy volatile-lru`，并保持 `REDISCLI_AUTH` 鉴权探针。 |

## 2. 兼容性验证摘要

1. **编排与供应链钉版**：`deploy/docker-compose.yml` 与 `backend/script/docker/docker-compose.yml` 均已固定 `redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2`，通过 `scripts/check_container_digests.py` 与 `scripts/check_redis8_adoption.py`。
2. **Redis 8 + Redisson 3.52.0 实机集成验证**：使用与生产一致的 `--requirepass`、`--appendonly yes` 启动临时 `redis:8-alpine`（Redis 8.12.2）容器并实测：
   - **缓存（`RBucket`）**：写入带 TTL 的对象、读取校验、过期/删除一致。
   - **分布式锁（`RLock`）**：验证加锁、跨线程互斥拒绝（持锁期间另一线程 `tryLock` 返回 false）及解锁后接管。
   - **限流（`RRateLimiter`）**：验证 `trySetRate(RateType.OVERALL, 3, Duration.ofSeconds(2))` 允许前 3 次、拒绝第 4 次，并在窗口过期后恢复。
   - **刷新令牌轮换**：验证 Sa-Token 风格令牌轮换（写入带 TTL 的旧刷新令牌、签发新令牌并立即删除旧令牌防重放、校验新令牌 TTL）。

## 3. Redis 7 -> 8 运维升级手册

1. **在 Redis 7 运行期间触发快照并备份 `deploy/data/redis`**：
   ```bash
   cd /opt/smartdock/deploy
   docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning BGSAVE'
   cp -a data/redis "data/redis-7-bak-$(date +%Y%m%d-%H%M%S)"
   ```
2. **应用新版 `deploy/docker-compose.yml`（`redis:8-alpine@sha256:...`）并重启 Redis**：
   ```bash
   docker compose up -d redis
   docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning INFO server | grep redis_version'
   ```
3. **运行统一健康验收**：
   ```bash
   bash scripts/verify.sh
   ```
4. **回滚**：停止 `redis` 容器，将归档的 `data/redis-7-bak-*` 恢复回 `data/redis` 并切回上一版 `deploy/docker-compose.yml`，再执行 `docker compose up -d redis`。
