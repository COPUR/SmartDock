[中文](README.md) | **English** | [Türkçe](README.tr.md)

# dock-ssh-mcp

SmartDock SSH MCP server (stdio) **dedicated to the cloud server**. Allows the AI assistant to operate the cloud host using the username and password (or private key) configured in `.zcode/config.json`:
check connectivity, execute commands, upload delivery packages, and download logs/backups.

> Separate from DCS's `dcs-ssh`: this package serves only the SmartDock cloud server and does not hardcode any hosts or passwords.
> Credentials are written only into the **gitignored** `.zcode/config.json` → `mcp.servers.cloud-ssh.env` and are never committed to git.

## Tool List

| Tool | Permission | Purpose |
|---|---|---|
| `cloud_info` | Read-only | Check SSH connectivity and return hostname / OS / Docker / memory & disk / timezone / host fingerprint |
| `cloud_run` | Writable (dangerous commands require `confirm: true`) | Execute a shell command on the cloud server and return stdout / stderr / exit |
| `cloud_upload` | Writable (overwrites remote files) | Upload a local file to the cloud server via SFTP (for deploying delivery packages) |
| `cloud_download` | Remote read-only, local write | Download a file from the cloud server to local via SFTP (for pulling logs/backups) |

Behavioral conventions:
- Command timeout defaults to 120 seconds (`timeoutSec` can be passed, clamped to 5–600); display limits are 30KB for stdout and 4KB for stderr, and output exceeding these limits is marked as "truncated".
- Dangerous commands (`rm -rf`, `mkfs`, `reboot`, dropping databases, flushing Redis, `docker compose down`, `systemctl stop/disable`, `kill -9`, etc.) are rejected without `confirm: true`.
- Host fingerprint: when `CLOUD_SSH_HOST_FINGERPRINT` is left blank, the first connection returns the actual `SHA256:...` fingerprint (TOFU); once verified, it is recommended to write it back into the configuration to pin it, after which any mismatch will reject the connection.
- Audit log: `audit.log` in the package root directory (path can be changed via `CLOUD_SSH_AUDIT_LOG`), one line per call; password/token/secret/api_key values in `KEY=VALUE` form are automatically masked, but **do not** write plaintext passwords in commands.

## Configuration (Username and Password Provided by the User)

Under `mcp.servers` in `.zcode/config.json` at the repository root, the `cloud-ssh` entry already exists; fill in these fields in `env`:

```json
{
  "cloud-ssh": {
    "type": "stdio",
    "command": "node",
    "args": ["D:\\Git\\git-gitee\\smart-dock\\tools\\mcp\\dock-ssh-mcp\\dist\\index.js"],
    "env": {
      "CLOUD_SSH_HOST": "<cloud-server-public-ip-or-domain>",
      "CLOUD_SSH_PORT": "22",
      "CLOUD_SSH_USER": "root",
      "CLOUD_SSH_PASSWORD": "<ssh-password>",
      "CLOUD_SSH_KEY_PATH": "",
      "CLOUD_SSH_KEY_PASSPHRASE": "",
      "CLOUD_SSH_HOST_FINGERPRINT": ""
    }
  }
}
```

| Variable | Default | Description |
|---|---|---|
| `CLOUD_SSH_HOST` | Required | Public IP address or domain name of the cloud server |
| `CLOUD_SSH_PORT` | `22` | SSH port |
| `CLOUD_SSH_USER` | `root` | SSH user (commonly `ubuntu` on Ubuntu images; confirm sshd allows it if using `root`) |
| `CLOUD_SSH_PASSWORD` | Empty | Password authentication; provide either this or a private key |
| `CLOUD_SSH_KEY_PATH` | Empty | Path to private key file; takes precedence if provided |
| `CLOUD_SSH_KEY_PASSPHRASE` | Empty | Private key passphrase (optional) |
| `CLOUD_SSH_HOST_FINGERPRINT` | Empty | Optional, `SHA256:...`; enforces host fingerprint verification when set |

After updating `.zcode/config.json`, **reopen/reload the ZCode session** to load the new MCP tools.

## Build

`dist/` is not tracked in git; build once after cloning (Node >= 20.19):

```bash
cd tools/mcp/dock-ssh-mcp
npm install
npm run build
npm test
```

## Security Reminders

- This MCP server runs locally over stdio only and makes outbound connections to port 22 on the cloud server; do not open any additional ports on the cloud server for it.
- Store passwords/private keys only in `.zcode/config.json`; never write them into any git-tracked files, chat logs, decision pages, or command arguments.
- It is recommended to restrict port 22 in your cloud security group to your own source IP only; SSH key authentication is recommended for long-term use.
