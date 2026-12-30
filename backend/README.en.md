[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Backend

Java 21 · Spring Boot 3.5 · Sa-Token · MyBatis-Plus · Redisson · PostgreSQL 17.

## Modules

| Module | Responsibility |
|---|---|
| `ruoyi-admin` | Startup entry point and runtime configuration |
| `ruoyi-modules/ruoyi-dcs` | Microkernel: tasks / submissions / reviews / notifications / statistics |
| `ruoyi-modules/ruoyi-profile-engine` | Profiling engine: event sourcing + dimension scoring + snapshots |
| `ruoyi-modules/ruoyi-assistant` | AI assistant: SSE chat + tool SPI + skill assets |
| `ruoyi-modules/ruoyi-file-security` | File security: upload guard + review queue |
| `ruoyi-modules/ruoyi-risk` | Risk control: events / rules / whitelists / actions |
| `ruoyi-modules/ruoyi-ai-billing` | Billing: wallet / credits / model catalog |

## Build and Test

```bash
mvn package -DskipTests      # Artifact: ruoyi-admin/target/ruoyi-admin.jar
mvn test -DskipTests=false   # Full unit test suite
```

For database initialization, see [script/sql/baseline/README.md](script/sql/baseline/README.en.md);
for default runtime configuration, see [ruoyi-admin/src/main/resources/application.yml](ruoyi-admin/src/main/resources/application.yml).

For integration, configuration options, and security boundaries of the MCP external tool demo service (`mcp-demo/weather-server.mjs`, zero-dependency, node ≥ 18),
see [docs/usage.md](../docs/usage.en.md) §5.1 in the repository root.

## License

Trimmed and restructured from [RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus) (MIT);
for licensing and attribution, see [LICENSE](../LICENSE) and [NOTICE](../NOTICE) in the repository root directory, and `LICENSE` in this directory.
