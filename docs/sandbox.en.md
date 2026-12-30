[中文](sandbox.md) | **English** | [Türkçe](sandbox.tr.md)

# Runtime Environment (Sandbox): Let the Assistant Run Scripts Safely

> This guide covers deployment and usage of the "Run Scripts" capability for **Windows 10/11 (Docker Desktop + native backend)** and **Linux servers (Docker Compose)**.
> For full system deployment, see [deploy.md](deploy.en.md); for how to use the Workbench, see [usage.md](usage.en.md).

## 0. What It Is

<p>
  <a href="https://github.com/opensandbox-group/OpenSandbox" target="_blank" rel="noopener"><img src="images/opensandbox-logo.svg" width="24" height="24" alt="OpenSandbox logo"></a>
  <sub>The OpenSandbox service path uses the open-source project <a href="https://github.com/opensandbox-group/OpenSandbox">OpenSandbox</a> (Apache-2.0, official site: <a href="https://open-sandbox.ai">open-sandbox.ai</a>).</sub>
</p>

There are two runtime paths with different isolation capabilities—distinguish them first:

- **OpenSandbox service path** (covered in §1–§4 of this document): The backend never touches the host's Docker directly; instead, it hands tasks over to a dedicated **OpenSandbox service**. For each request, this service spins up a disposable "sandbox room" (from the tools image), runs the command, streams the output back, and tears the room down.
- **Local Docker path** (when no sandbox service is configured, the backend invokes `docker` commands directly): Includes network isolation, a read-only root filesystem, and a 128-process limit, but requires the backend to have access to the host's Docker (docker CLI / control channel).

Boundaries of the OpenSandbox service path:

- Across the entire machine, only the OpenSandbox service holds the host's `docker.sock`; the backend only sends HTTP requests.
- Sandbox room defaults: non-root (`65534`, via `USER` in the image), all system capabilities cleared, 1 CPU / 512 MiB RAM, and a 4096-process limit.
- **The current version of the OpenSandbox service path lacks two isolation barriers—network isolation and a read-only root filesystem**: the "Hardening Checklist" on the page honestly marks them as ✗, whereas the Local Docker path has both; do not treat it as complete isolation.
- The hardening flags for the Local Docker path are `--network none --read-only --pids-limit 128 --memory 512m --cpus 1 --cap-drop ALL --security-opt no-new-privileges` (`RuntimeExecTool`); do not assume every sandbox shares the missing items of the OpenSandbox path.
- The tools image comes with Python 3.12, pandas / openpyxl / python-docx / python-pptx, LibreOffice, Chinese fonts, pandoc, poppler, jq, git, and zip/unzip.

Starting from §1 below, we cover two deployment topologies for the OpenSandbox service path—pick one first and do not mix them:

| Topology | Where the Backend Runs | Suitable For | Section |
|---|---|---|---|
| Local Windows | Native on port 8090 | Local development and debugging | §2 |
| Linux Server | Docker Compose container | Team / production deployment | §3 |

## 1. Prerequisites for Both Topologies

- Docker Engine 24+ / Docker Compose **v2.24+** (required by `!reset` in the override file; on older Compose versions, start the server separately with `docker run`).
  On Windows, use Docker Desktop and confirm it is set to **Linux containers** (WSL2 backend).
- Port `8080` must be free; for local demos, ≥ 4 GB RAM and ≥ 4 GB free disk space are recommended (the three images total about 3 GB).
- A **host directory** for the sandbox to read and write session files. Examples used in this guide:
  - Windows: `E:\smartdock-sandbox`
  - Linux: `/srv/smartdock/assistant-workspace`
- A random secret key:

  ```bash
  openssl rand -hex 16
  ```

  Write this exact same key into both `api_key` on the server and `SMARTDOCK_RUNTIME_SANDBOX_API_KEY` on the backend—both sides must match character for character.

## 2. Windows 10/11: Docker Desktop + Native Backend (Verified Locally on 2026-12-10)

The layout for this setup is: **the backend runs natively on port 8090, the OpenSandbox server runs in Docker publishing `0.0.0.0:8080`, and execd inside each sandbox connects back to the server via `172.17.0.1:8080`**.

### 2.1 Prepare the Three Images

```bash
docker pull opensandbox/server:release-1.1.0
docker pull sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0
```

The tools image `smartdock-tools:1.0` is **built locally** and is not published to a registry. Pick one of two options:

**A. Copy from a machine that already has the image (verified path in this guide; image ID stays unchanged)**

On the source machine:

```bash
docker save smartdock-tools:1.0 | gzip -1 > smartdock-tools-1.0.tar.gz
```

Copy the file to your local machine, then run:

```bash
docker load -i smartdock-tools-1.0.tar.gz
docker image inspect --format '{{.Id}}' smartdock-tools:1.0
```

Note down the `sha256:...` printed by the last command—you will set it in the backend environment variables later.

> **Docker version difference (verified)**: For the exact same image, `docker image inspect` on Docker 20.10 (test host) displays
> the image config digest (`sha256:f9e980...`), whereas on Docker 29 (local Docker Desktop) it displays the manifest digest
> (`sha256:2d9b47...`). **The image contents are identical, but the backend must be configured with the actual value output by `docker image inspect` on the local machine**;
> otherwise the server will report "Tools image is not on the server".

**B. Rebuild locally (same Dockerfile, produces a different image ID)**

```bash
cd deploy
docker compose --profile tools build tools
docker image inspect --format '{{.Id}}' smartdock-tools:1.0
```

Building requires access to apt and pip repositories; on machines that cannot reach the official mirrors, in `.env` set `TOOLS_APT_MIRROR` / `TOOLS_PIP_INDEX_URL` / `TOOLS_BASE_IMAGE`.

### 2.2 Generate Local Configuration

```bash
cd deploy
cp opensandbox/config.toml.example opensandbox/config.toml
```

Update four places in `opensandbox/config.toml`:

```toml
[server]
host = "0.0.0.0"
port = 8080
api_key = "<random-key-generated-above>"
max_sandbox_timeout_seconds = 14400
# Native backend on Windows reaches the server's host port via 127.0.0.1;
# without this line, the server advertises 172.17.0.1, which the Windows host cannot reach.
eip = "127.0.0.1"

[runtime]
type = "docker"
execd_image = "sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0"

[docker]
network_mode = "bridge"
# Used by execd inside the sandbox container to connect back to the server;
# match the Gateway from `docker network inspect bridge` (Docker Desktop default is 172.17.0.1).
host_ip = "172.17.0.1"

[storage]
# Escape backslashes twice in TOML; parsed path is E:\smartdock-sandbox
allowed_host_paths = ["E:\\smartdock-sandbox"]
```

Create the host directory:

```powershell
New-Item -ItemType Directory -Force E:\smartdock-sandbox
```

> `config.toml` contains a secret key and is already ignored by `deploy/.gitignore`; do not commit it.

### 2.3 Start the Server

```bash
cd deploy
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
```

This override switches the repository's `opensandbox` service from `tools_net` to the default bridge network and publishes `0.0.0.0:8080`.
In the repository's main compose file, `opensandbox` is on an `internal` network and does not publish ports; the backend can reach it via `opensandbox:8080`,
but the sandbox endpoint reported by the server to the backend is `host_ip:port`—because that port is not published to the host,
Step 2 of the three-step health check will time out.

Verify:

```bash
curl http://127.0.0.1:8080/health
# {"status":"healthy"}

# Connect back from a small container on bridge to simulate sandbox execd
docker run --rm --entrypoint sh opensandbox/server:release-1.1.0 -c \
  "python -c \"import urllib.request; print(urllib.request.urlopen('http://172.17.0.1:8080/health', timeout=3).read().decode())\""
# {"status":"healthy"}
```

### 2.4 Firewall: Restrict Port 8080 to Localhost and Docker Bridge

`0.0.0.0:8080` binds to all network interfaces. You **must** block inbound LAN traffic with Windows Firewall (run in an elevated PowerShell):

```powershell
New-NetFirewallRule -DisplayName 'SmartDock OpenSandbox 8080 (block LAN)' `
  -Direction Inbound -Action Block -Protocol TCP -LocalPort 8080 `
  -RemoteAddress LocalSubnet -Profile Any
```

Verify:

- Local `curl http://127.0.0.1:8080/health` still returns 200;
- From another machine on the same LAN, `curl http://<your-lan-ip>:8080/health` times out or is refused;
- Callback connectivity from inside the Docker bridge still returns 200 (see §2.3).

> `LocalSubnet` only blocks the local subnet. If this machine will also connect to public networks or untrusted Wi-Fi, change the rule to
> `-RemoteAddress Any` and re-verify that localhost and the bridge still work, or avoid exposing port 8080 on such networks altogether.

> **Why you cannot bind only to `127.0.0.1`**: We tested `127.0.0.1:8080` locally—while it does keep LAN traffic out, execd inside the sandbox
> fails with `Connection refused` when connecting back from `172.17.0.1:8080`, causing Step 2 of the three-step health check to fail. Therefore, you must use `0.0.0.0` + a firewall rule.

### 2.5 Point the Backend to the Local Server

Set the following before starting the backend (do not hardcode into source files):

```bash
SMARTDOCK_RUNTIME_SANDBOX_URL=http://127.0.0.1:8080
SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<same-as-api_key-in-config.toml>
SMARTDOCK_RUNTIME_SANDBOX_IMAGE=sha256:<output-of-local-docker-image-inspect>
SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=E:\smartdock-sandbox
ASSISTANT_COMPACTION_WORKSPACE_DIR=E:\smartdock-sandbox
```

All three paths must point to the exact same directory:

1. The backend's own session folder root `assistant.compaction.workspace-dir`;
2. The host directory that the backend reports to the server `SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE`;
3. The server's `allowed_host_paths`.

The last two must also match **character for character** (`HOST_WORKSPACE` and the entry in `allowed_host_paths`). After starting the backend, open
"Admin → Runtime & Storage" and click "Re-check":

- Step 1: Can connect to the sandbox service;
- Step 2: Can spin up a sandbox room from the pinned image;
- Step 3: The sandbox room runs properly, and files can pass in and out.

Once all three steps turn green, turn on "Allow assistant to run scripts".

### 2.6 Run Your First Script

In the Workbench, tell the assistant:

> Run `echo hello-from-sandbox` with a script

Expected result: the tool card shows execution inside the sandbox; the output is `hello-from-sandbox`; temporary files for this task appear in the session files directory.
Next, ask it to write a file into the session directory, then verify under `E:\smartdock-sandbox` that the file actually came back.

### 2.7 Six Isolation Barriers Measured Locally (OpenSandbox Service Path, 2026-12-10)

| Barrier | Result | How It Was Measured |
|---|---|---|
| Non-root | ✓ | Inside the sandbox room, `id` = `uid=65534(nobody)` |
| System capabilities cleared | ✓ | `/proc/self/status` shows `CapEff: 0000000000000000` |
| Memory limit | ✓ | cgroup `memory.max` = 536870912 (512 MiB) |
| Process limit | ✓ | cgroup `pids.max` = 4096 |
| Network isolation | ✗ | The sandbox room can resolve DNS and connect to external networks (`www.baidu.com:80` is reachable) |
| Read-only root filesystem | ✗ | In `/proc/mounts`, `/` is mounted `rw` |

> The table above reflects actual measurements for the OpenSandbox service path; on the Local Docker path, network isolation, a read-only root filesystem, and the 128-process limit are enforced by `RuntimeExecTool` via its `docker run` flags.
>
> **Network isolation barrier failed retest on 2026-12-17**: Tested against the official OpenSandbox 1.1.0 egress configuration (`[egress]` sidecar + default-deny `networkPolicy` at creation time) on a CentOS 7 test host running kernel 3.10. The egress sidecar failed to install network rules, and sandbox creation with `networkPolicy` returned HTTP 500. The configuration has been reverted, and both network isolation and read-only root filesystem remain honestly marked as ✗. Per the Q4 fallback plan, we fall back to the safety-net approach of "detect + block by default + audit log on forced enable" (pending future implementation), without claiming the barrier has been closed. The code retains the default-disabled `assistant.runtime.sandbox-network-policy` configuration option; enabling it does not change the reported status.

Additionally, "Backend process cannot access Docker control channel" is **✗** on the local machine: the OS user running the native backend can execute `docker` directly.
This is a known difference of the local development topology; for production, we recommend running the backend inside a container without the Docker CLI installed. The page honestly marks this status.

### 2.8 Troubleshooting

| Symptom | Likely Cause | Fix |
|---|---|---|
| `curl 127.0.0.1:8080/health` is unreachable | Server not running / port conflict | Check `docker ps` and `docker logs smartdock-opensandbox`; run `docker compose ... down` and restart |
| Step 1 passes, Step 2 fails with "Sandbox health check timed out" | Native backend cannot reach the endpoint reported by the server | Confirm `[server] eip = "127.0.0.1"`; confirm `host_ip` is the Gateway of `docker network inspect bridge` |
| Step 2 fails with "Tools image is not on the server" | `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` does not match the actual local image ID | Re-run `docker image inspect --format '{{.Id}}' smartdock-tools:1.0` and use its output |
| Step 2 fails with "Not pinned by digest" | A tag was provided instead of a digest | Must use `sha256:<64-hex-chars>` or `repo@sha256:<64-hex-chars>` |
| Step 3 fails with "File did not return intact" | The three directory settings do not match | Align `workspace-dir`, `HOST_WORKSPACE`, and `allowed_host_paths` |
| Port 8080 is accessible from the LAN | Firewall rule did not take effect | Re-add the rule from §2.4 in an elevated PowerShell; retest from another machine |
| Port 8080 is already in use | Stale container / stale process | Run `docker ps -a` and `netstat -ano` (find the line for 8080), and clean up old instances first |

## 3. Linux Server: Docker Compose

On Linux, we recommend running the backend inside Docker Compose as well; since the backend is in a container and can reach the default bridge gateway directly, `eip` is **not needed**.
The topology verified on our test host is:

- The server container runs on the default **bridge** network and publishes `0.0.0.0:8080`;
- The backend container also runs on bridge, with `SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080`;
- In `config.toml`, `[docker] host_ip = "172.17.0.1"`, and `allowed_host_paths` is the host directory;
- The tools image digest is set in the backend environment variables.

> **Do not copy the repository's default `opensandbox` service verbatim**: it runs with `internal: true` on `tools_net` and publishes no ports;
> the backend can reach it, but the sandbox endpoint reported by the server is `host_ip:port`, which neither the backend nor the sandbox side can reach, causing Step 2 of the three-step health check to time out.
> For a single-host Linux setup, we also recommend using the `deploy/docker-compose.local-sandbox.yml` override (bridge + 8080),
> or starting the server separately using the topology above. Before deploying across multiple hosts or on custom networks in production, run
> `curl http://172.17.0.1:8080/health` inside the backend container to verify callback connectivity first.

### 3.1 Steps

```bash
cd deploy
cp opensandbox/config.toml.example opensandbox/config.toml
# Update api_key and allowed_host_paths; set host_ip to the Gateway from `docker network inspect bridge`;
# do NOT set eip when the backend runs inside a container (let it advertise 172.17.0.1)
```

```bash
# Three required images
docker pull opensandbox/server:release-1.1.0
docker pull sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0
docker compose --profile tools build tools
docker image inspect --format '{{.Id}}' smartdock-tools:1.0
```

```bash
# Start server (bridge network + port 8080)
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
```

Add the following to `deploy/.env`:

```bash
SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080
SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<same-as-config.toml>
SMARTDOCK_RUNTIME_SANDBOX_IMAGE=sha256:<tool-image-id>
SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=/srv/smartdock/assistant-workspace
ASSISTANT_COMPACTION_WORKSPACE_DIR=/srv/smartdock/assistant-workspace
```

Then run `docker compose up -d backend`, go to "Admin → Runtime & Storage", and click "Re-check".

### 3.2 Three Linux-Specific Notes

1. **Directory permissions**: The sandbox room runs as `65534`, so the host directory must be writable by it:

   ```bash
   mkdir -p /srv/smartdock/assistant-workspace
   chown -R 65534:65534 /srv/smartdock/assistant-workspace
   ```

   The backend container user must also be able to write to this directory. By default in Compose, the backend runs as root, which works out of the box; if you change it to non-root,
   put that user and `65534` in the same group, or add an ACL to the directory.

2. **SELinux** (CentOS/RHEL/Fedora): If SELinux is in enforcing mode, bind mounts to the directory will be denied; label the directory for container access:

   ```bash
   chcon -Rt container_file_t /srv/smartdock/assistant-workspace
   # Or append :z to the volume mount in compose
   ```

3. **Firewall**: Only allow localhost, the Docker bridge (`172.17.0.0/16`), and the backend to access port 8080—do not expose it to the public internet.
   `ufw` example:

   ```bash
   # WARNING (FIREWALL): Deny inbound by default and add only required allow rules. If 8080 was previously opened, remove it first: ufw delete allow 8080/tcp
   ufw allow from 172.17.0.0/16 to any port 8080 proto tcp
   ufw allow from 127.0.0.1 to any port 8080 proto tcp
   ```

   Use an equivalent rich rule for `firewalld`. After adding the rule, retest from another machine to confirm it is blocked.

> Rootless Docker has not been tested on this page; it may alter the bridge gateway, port publishing, and the `docker.sock` path.
> When using rootless Docker, start the server per §3.1 first, then verify `curl http://172.17.0.1:8080/health` from inside the backend container;
> if it cannot connect, change `host_ip` to the actual gateway of the rootless network and verify the permissions on `allowed_host_paths`.

## 4. Upgrading and Uninstalling

**Upgrading**:

1. Pull the new server / execd images, and rebuild or copy over the tools image;
2. Update `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` with the new `docker image inspect` output;
3. Run `docker compose ... up -d --force-recreate opensandbox` and restart the backend;
4. Go to the Runtime Environment page, click "Re-check", and re-enable the toggle only after all three steps turn green.

**Uninstalling**:

```bash
cd deploy
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml down
# Omit -v to preserve data volumes; run `down -v` ONLY after confirming you no longer need the data
docker rmi smartdock-tools:1.0 opensandbox/server:release-1.1.0 \
  sandbox-registry.cn-zhangjiakou.cr.aliyuncs.com/opensandbox/execd:release-1.3.0
```

Session files inside the host directory are not deleted automatically; clean them up manually once you confirm they are no longer needed. After invalidating a key, remember to replace both the backend environment variable and
`config.toml` together.

## 5. Security Boundaries (Read Before Enabling)

- **`docker.sock` = host root**: The OpenSandbox server is the only service in this stack that holds it; never mount this socket into any other container.
- **Never expose port 8080 to the public internet**: The API key only protects API endpoints while the health endpoint is anonymously readable; restrict source IPs with a firewall.
- **Scope the host directory strictly to the session folder**: Never set `allowed_host_paths` to `/`, `/home`, or the repository root; list only the single directory that the sandbox needs to read and write.
- **Network isolation and read-only root depend on the path**: The OpenSandbox service path currently lacks network isolation and a read-only root filesystem; the Local Docker path enforces `--network none --read-only` and a 128-process limit. Neither path should be treated as strong isolation suitable for running completely untrusted code; high-risk scripts still require human review.
- **Treat sandbox outputs as untrusted**: All files, scripts, hooks, and configs leaving the sandbox are treated as untrusted data—accept files strictly according to the session folder's existing file-type allowlist, never auto-execute scripts or hooks returned from the sandbox, and never overwrite original uploaded files; for the full three-tier baseline and safeguards, see Item 31 in [Design Trade-offs](design-decisions.en.md).
- **Observability**: Sandbox creation failures, timeouts, exit codes, and returned file counts are recorded in the backend's structured logs; keys and host path details are never logged.
- **Key rotation**: In `config.toml` update `api_key` along with the backend environment variable, then restart both the server and the backend; the old key is immediately invalidated.

### 5.1 Explicit Non-Goals (Out of Scope for This Repository)

The following capabilities exist in OpenSandbox, but this repository currently **does not implement** or integrate them—listed here explicitly so they are not assumed to be available:

- **Multi-tenant sandboxes**: OpenSandbox multi-tenancy (`[tenants]` + namespace isolation) is supported only on Kubernetes and is rejected outright on the Docker path. This repository currently uses the Docker path with a single global runtime master switch; supporting multi-tenant sandboxes would require migrating to Kubernetes, which is out of scope.
- **Credential vault / outbound credential proxy**: Sandboxes currently hold no secrets and install no dependencies at runtime; this repository neither integrates a credential vault nor injects outbound credentials via environment variables—if outbound credentials are ever needed in the future, they will only be injected through a proxy.
- **Pause / resume / snapshot / lease renewal / warm pool**: This repository executes short-lived, one-shot commands that are destroyed immediately upon completion, retaining neither memory nor disk state; we do not implement pause, resume, snapshots, automatic renewal, or a resident warm pool (cold-start latency will be measured first before considering resident sandboxes).
- **Pinned versions**: Currently pinned to OpenSandbox server `release-1.1.0` + execd `release-1.3.0`; version upgrades must be evaluated in a dedicated task rather than bundled opportunistically into unrelated changes.

## 6. Acceptance Checklist

| Check | Command | Expected |
|---|---|---|
| Server is alive | `curl http://127.0.0.1:8080/health` | `{"status":"healthy"}` |
| Sandbox callback | Access `http://172.17.0.1:8080/health` from a bridge container | 200 |
| LAN access blocked | Access `http://<your-ip>:8080/health` from another machine | Timeout / connection refused |
| Image pinned | "Pinned Image" on the Runtime Environment page | `sha256:...` |
| Host directory | "Host Directory" on the Runtime Environment page | Matches `HOST_WORKSPACE` |
| Three-step health check | "Re-check" on the Runtime Environment page | All three steps green, status "Available" |
| File round-trip | Ask the assistant to write a file in the session directory and check the host directory | File exists with identical content |

## 7. Verification Boundaries (Do Not Claim Unverified Setups as Verified)

- **2026-12-10 Local Windows verification**: server `release-1.1.0` + execd `release-1.3.0` + tools `smartdock-tools:1.0`;
  `eip=127.0.0.1`, `host_ip=172.17.0.1`, `0.0.0.0:8080` + Windows Firewall; native backend on 8090; three-step health check all green;
  six isolation barriers as listed in the table above; file round-trip passed.
- **2026-12-09 Test host Linux reference**: same versions of server + execd + tools, server on bridge with `0.0.0.0:8080`,
  backend container using `http://172.17.0.1:8080`; six isolation barriers same as above.
- **Not separately verified**: Linux native backend (theoretically adds `eip=127.0.0.1` just like Windows), rootless Docker,
  SELinux differences across distributions, and the `tools_net` internal network topology in the full compose file (explicitly not recommended for verbatim copying in this guide).
  For these scenarios, probe with the verification commands above first before deciding whether to adjust `host_ip` / `eip` / networking.
