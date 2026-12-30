[中文](README.md) | **English** | [Türkçe](README.tr.md)

# dock-redis-mcp

Redis debugging MCP server (stdio) for SmartDock.

Lets AI assistants (such as ZCode) directly inspect and operate your Redis: debug queues, view cache contents, and query keys.

## Tool List

| Tool | Permissions | Purpose |
|---|---|---|
| `redis_command` | Full access | Execute a single Redis command (pass an argument array via `args`, e.g., `["GET","mykey"]`) |
| `redis_type` | Read-only | Query a key's type + size (LLEN/SCARD/HLEN/ZCARD/STRLEN) + TTL |
| `redis_keys` | Read-only | List keys by pattern (defaults to `*`; use a prefix on large databases to avoid a full scan) |
| `redis_get_json` | Read-only | Get a string key's value and attempt JSON pretty-printing |

## Build

`dist/` is not tracked in git; build once after cloning (Node >= 20.19):

```bash
cd tools/mcp/dock-redis-mcp
npm install
npm run build
```

## ZCode Integration

> Connection details (address/password) must only be written to the gitignored `.zcode/config.json`, never to any git-tracked file.

In `.zcode/config.json` at the repository root (inside the same `mcp.servers` object as dock-pg), add:

```json
"dock-redis": {
  "type": "stdio",
  "command": "node",
  "args": ["<repo-abs-path>\\tools\\mcp\\dock-redis-mcp\\dist\\index.js"],
  "env": {
    "REDIS_HOST": "<your-redis-host>",
    "REDIS_PORT": "6379",
    "REDIS_DB": "0"
  }
}
```

After making the change, **restart the ZCode session**; the new session will connect automatically, and four tools (including `mcp__dock-redis__redis_command`) will appear.

## Environment Variables

| Variable | Default | Description |
|---|---|---|
| `REDIS_HOST` | `127.0.0.1` | Host |
| `REDIS_PORT` | `6379` | Port |
| `REDIS_DB` | `0` | Default db index (pass the `db` parameter at call time to switch temporarily) |
| `REDIS_PASSWORD` | Empty | Set if a password is required |
