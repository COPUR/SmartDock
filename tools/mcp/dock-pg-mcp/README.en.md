[中文](README.md) | **English** | [Türkçe](README.tr.md)

# dock-pg-mcp

PostgreSQL query MCP server for SmartDock (stdio, full permissions including DDL).

Allows AI assistants (such as ZCode) to directly query and write to your PostgreSQL database instead of manually typing long psql commands every time.

## Tool List

| Tool | Permissions | Purpose |
|---|---|---|
| `pg_query` | Full permissions | Execute a single SQL statement (SELECT/INSERT/UPDATE/DELETE/DDL/TRUNCATE/DROP), with parameters bound using `$1/$2` |
| `pg_list_tables` | Read-only | List tables, views, materialized views, and partitioned tables in a schema + estimated row counts |
| `pg_describe_table` | Read-only | List complete column definitions (including comments) for a table |

Safety design: `statement_timeout=30s` per connection (prevents slow SQL from hanging); PG error codes translated into plain-language hints (e.g., 42P01 table does not exist → prompts to list tables first); process timezone pinned to `Asia/Shanghai` (prevents naive timestamps from shifting based on the host timezone).

## Build

`dist/` is not committed to git; build once after cloning (Node >= 20.19):

```bash
cd tools/mcp/dock-pg-mcp
npm install
npm run build
```

## Connecting to ZCode

> Store connection details (address/password) only in the gitignored `.zcode/config.json`, never in any git-tracked file.

Create `.zcode/config.json` in the repository root:

```json
{
  "mcp": {
    "servers": {
      "dock-pg": {
        "type": "stdio",
        "command": "node",
        "args": ["<repo-abs-path>\\tools\\mcp\\dock-pg-mcp\\dist\\index.js"],
        "env": {
          "PGHOST": "<your-pg-host>",
          "PGPORT": "5432",
          "PGDATABASE": "<your-db-name>",
          "PGUSER": "<username>",
          "PGPASSWORD": "<password>"
        }
      }
    }
  }
}
```

After saving your changes, **restart the ZCode session**; the new session will connect automatically, and the three tools (including `mcp__dock-pg__pg_query`) will appear.

## Environment Variables

| Variable | Default | Description |
|---|---|---|
| `PGHOST` | `127.0.0.1` | Host |
| `PGPORT` | `5432` | Port |
| `PGDATABASE` | `postgres` | Default database (pass the `database` parameter at call time to temporarily switch to another database on the same instance) |
| `PGUSER` / `PGPASSWORD` | `postgres` / empty | Authentication |
