[中文](redis-8-feature-adoption.md) | **English** | [Türkçe](redis-8-feature-adoption.tr.md)

# Redis 7 -> 8 Release-Notes Diff and Feature-Adoption Record (SMD-39)

- **Upgrade Scope**: `redis:7-alpine` / `redis:7.2.8` -> `redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2` (Redis 8.12.2)
- **Traceability**: `SMD-39` / `UC-SMD-07` / `SMD-FS-07` / `SMD-F21`
- **Verification Gate**: `scripts/check_redis8_adoption.py` (enforced by `scripts/ci_gate.py`)

## 1. Redis 7 -> 8 Release-Notes Diff & Feature-Adoption Matrix

| Redis 8 Capability | Upstream Change Summary (7 -> 8) | SmartDock Decision | Engineering Rationale |
|---|---|---|---|
| **Hash Field Expiration (`HEXPIRE` / `HSETEX` / `HGETEX`)** | Extends hash field TTL support with combined `HSETEX` / `HGETEX` / `HGETDEL` commands for atomic per-field expiration and retrieval inside a single hash key. | **Deferred (Justified No-Adoption for Now)** | SmartDock's `PlusSpringCacheManager` (`RMap` / `RMapCache`) and `PlusSaTokenDao` (`RBucket` with `Duration` TTL) manage expiry through Redisson 3.52.0 abstractions and key-level TTLs. Calling raw `HEXPIRE`/`HSETEX` directly would bypass Redisson's `CompositeCodec` and key-prefix mapping; deferred until Redisson exposes first-class Redis 8 hash-field TTL APIs. |
| **Async I/O Threading & Command Engine (`io-threads`)** | Re-architects I/O threading (`io-threads`) and optimizes core command execution, replication streaming, and AOF rewrite paths for lower p99 tail latency and higher throughput. | **Adopted (Engine Default; `io-threads` kept at default)** | SmartDock benefits automatically from Redis 8's faster single-threaded command loop and AOF efficiency while keeping `io-threads` at default under the 1.0 CPU container budget (`cpus: 1.0` in `deploy/docker-compose.yml`), avoiding thread contention on single-core allocations. |
| **Built-in Data Structures (JSON, Time Series, Probabilistic / Bloom & Cuckoo Filters, Vector Sets & Query Engine)** | Bundles Redis JSON, Time Series, Probabilistic (Bloom/Cuckoo/Top-K), Query Engine, and new Vector Sets (`VADD` / `VSIM`) directly into Redis 8 distribution images. | **Justified No-Adoption** | SmartDock stores durable domain entities, analytics, and embeddings in PostgreSQL 18; Redis is strictly scoped to volatile caching, distributed locks (`RLock`), rate limiting (`RRateLimiter`), and Sa-Token session/refresh-token storage under `maxmemory 256mb` + `volatile-lru`. Loading secondary JSON/vector indexes into Redis would duplicate PostgreSQL 18 storage and pressure the 256 MB memory cap. |
| **Redisson 3.52.0 Wire & Lua Compatibility (`RBucket`, `RLock`, `RRateLimiter`, Sa-Token)** | Preserves RESP2/RESP3 protocol semantics and Lua scripting (`EVAL` / `EVALSHA`) used by Redisson locks, rate limiters, and cache managers. | **Adopted & Verified** | Verified live against `redis:8-alpine` (Redis 8.12.2) with Redisson 3.52.0 covering cache read/write/TTL (`RBucket`), distributed lock mutual exclusion and release (`RLock`), rate-limit permit exhaustion and window reset (`RRateLimiter`), and refresh-token rotation (atomic issuance, old-token invalidation, and TTL preservation). |
| **Persistence & Security (`--requirepass`, `--appendonly yes`, `BGSAVE`)** | Maintains RDB/AOF backward compatibility for upgrades from Redis 7 while supporting multi-part AOF persistence and authenticated client sessions. | **Adopted** | `deploy/docker-compose.yml` enforces `--requirepass`, `--appendonly yes`, `--maxmemory 256mb`, and `--maxmemory-policy volatile-lru`, with authenticated `REDISCLI_AUTH` healthchecks. |

## 2. Compatibility Verification Summary

1. **Compose & Supply-Chain Pinning**: Both `deploy/docker-compose.yml` and `backend/script/docker/docker-compose.yml` pin `redis:8-alpine@sha256:7c001f908c1ff6b7cb87fabf75dce17abea4de0f4a4a1e26d94a43a7c2a4ddb2`, passing both `scripts/check_container_digests.py` and `scripts/check_redis8_adoption.py`.
2. **Live Redis 8 + Redisson 3.52.0 Integration Verification**: Executed against an ephemeral `redis:8-alpine` (Redis 8.12.2) container started with `--requirepass` and `--appendonly yes`:
   - **Cache (`RBucket`)**: Set/get typed objects with TTL, verified expiration and deletion.
   - **Distributed Lock (`RLock`)**: Verified lock acquisition, cross-thread contention rejection (`tryLock` fails while held by another thread), and clean unlock handoff.
   - **Rate Limiting (`RRateLimiter`)**: Verified `trySetRate(RateType.OVERALL, 3, Duration.ofSeconds(2))` allows 3 permits, rejects the 4th, and recovers after the interval.
   - **Refresh-Token Rotation**: Verified Sa-Token-style token/refresh-token key rotation (store old refresh token with TTL, rotate to new refresh token, delete old token immediately so replay fails, confirm new token remains valid with expected TTL).

## 3. Redis 7 -> 8 Operator Upgrade Runbook

1. **Trigger a clean snapshot and back up `deploy/data/redis` while Redis 7 is running**:
   ```bash
   cd /opt/smartdock/deploy
   docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning BGSAVE'
   cp -a data/redis "data/redis-7-bak-$(date +%Y%m%d-%H%M%S)"
   ```
2. **Apply the updated `deploy/docker-compose.yml` (`redis:8-alpine@sha256:...`) and restart Redis**:
   ```bash
   docker compose up -d redis
   docker compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning INFO server | grep redis_version'
   ```
3. **Verify application health**:
   ```bash
   bash scripts/verify.sh
   ```
4. **Rollback**: Stop `redis`, restore the archived `data/redis-7-bak-*` directory to `data/redis` alongside the previous release's `deploy/docker-compose.yml`, and run `docker compose up -d redis`.
