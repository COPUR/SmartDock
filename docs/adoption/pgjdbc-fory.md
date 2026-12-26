# Dependency Feature-Adoption Record: pgjdbc 42.7.15 & fory-core Removal (SMD-13)

- **Trace**: `UC-SMD-03` / `SMD-FS-03` / `SMD-F09`
- **Owner**: platform team (approved by owner)

## 1. PostgreSQL JDBC Driver (`org.postgresql:postgresql` `42.7.3` -> `42.7.15`)

### Release-notes diff summary (`42.7.3` -> `42.7.15`)
- **Security**: Remediates `CVE-2026-42198` and earlier 42.7.x security fixes (SQL/protocol hardening and safer parameter handling).
- **Compatibility & reliability**: Bug fixes for prepared statement caching, connection pool / PgBouncer transaction-mode compatibility, TLS verification (`sslmode=verify-full`), and SCRAM authentication edge cases.
- **Breaking changes**: None affecting SmartDock's MyBatis-Plus / HikariCP JDBC usage.

### Adoption decision
- **Adopted**: Mandatory security patch (`42.7.15`) pinned in `backend/pom.xml` and enforced via `maven-enforcer-plugin` (`bannedDependencies` excluding `org.postgresql:postgresql:(,42.7.15)`).
- **No-adoption (justified)**: Optional new pgjdbc-specific extension APIs introduced between `42.7.3` and `42.7.15` are not adopted in this security-hygiene card to keep the diff minimal and strictly scoped to `CVE-2026-42198` remediation.

## 2. Apache Fory (`org.apache.fory:fory-core` `0.13.1` -> removed)

### Removal & no-adoption record
- `fory-core` was declared in `ruoyi-common-redis/pom.xml` only for commented-out prototype lines in `RedisConfig.java`; runtime Redis serialization uses `TypedJsonJacksonCodec`.
- Removed `org.apache.fory:fory-core` and the commented Fory lines, and banned `org.apache.fory:fory-core` in `maven-enforcer-plugin` to prevent accidental re-introduction.
