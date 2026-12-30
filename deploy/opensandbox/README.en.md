[中文](README.md) | **English** | [Türkçe](README.tr.md)

# Sandbox Service (OpenSandbox)

Production path for the runtime environment ("Run Script" tool) (Runtime & Toolchain board R16-2 / R13, 2026-12-09).

**Who runs what**: Across the entire machine, only this service holds the host's `docker.sock`; the backend does not install a Docker client or connect to the control channel,
and delegates both health checks and script execution to it via the official Java SDK (`com.alibaba.opensandbox:sandbox:1.3.0`).
The image, hardening parameters (non-root / memory limit / process limit / dropping capabilities), mounted directory, and task timeout are all decided by the backend;
this service is only responsible for spinning up sandboxes on request, running commands, streaming output back, and tearing them down when finished.

## Starting the Service

```bash
cd deploy
cp opensandbox/config.toml.example opensandbox/config.toml
# Edit three fields: api_key / allowed_host_paths / (usually keep default) max_sandbox_timeout_seconds
# In .env, set the same key, pinned image digest, and host workspace directory:
#   SMARTDOCK_RUNTIME_SANDBOX_URL=http://172.17.0.1:8080
#   SMARTDOCK_RUNTIME_SANDBOX_API_KEY=<same value as api_key in config.toml>
#   SMARTDOCK_RUNTIME_SANDBOX_IMAGE=sha256:<64-hex-chars>
#   SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE=/absolute-path/assistant-workspace
docker compose --profile tools build tools
docker image inspect --format '{{.Id}}' smartdock-tools:1.0   # Use this output as the digest
docker compose --profile tools -f docker-compose.yml -f docker-compose.local-sandbox.yml up -d opensandbox
```

**Run in bridge mode starting 2026-12-10**: the server moves from `internal`'s `tools_net` to the default bridge network and publishes `0.0.0.0:8080`;
the backend uses `http://172.17.0.1:8080` (the bridge gateway). In the default compose configuration, `http://opensandbox:8080` only fits
the legacy setup where the backend is also on the same internal network; the sandbox endpoint reported by the server to the backend
is `host_ip:port`, which the backend cannot reach when ports are not published, so do not copy it as-is. Do not expose port 8080 to the public internet;
for a native Windows backend, `eip`, firewall rules, and full troubleshooting, see [`docs/sandbox.md`](../../docs/sandbox.en.md).

## Why Pin Images by Digest

Non-root execution (`USER 65534`) and zeroed capabilities (`CapEff=0`) are properties of **the image itself** (defined in the tool image's Dockerfile),
not applied by the server. If you only specify a name like `smartdock-tools:1.0`, the next build or pull could swap in a different image,
causing these two safeguards to fail silently. The backend only accepts the two formats `sha256:<64-hex-chars>` or `<repo>@sha256:<64-hex-chars>`;
if misconfigured, Step 2 of the health check fails immediately and explains how to fix it.

## What to Check When the Health Check Fails

In the Admin Console under "Admin → Runtime & Storage", click "Re-check":

| Step | What the Page Says | Likely Cause |
|--------|-----------|-----------|
| 1 | Cannot connect to sandbox service / key not recognized | Service is not running, address is wrong, or the backend key and `config.toml`'s `api_key` do not match |
| 2 | Tool image is not on the server | `docker compose --profile tools build tools` was not run, or the image name / digest is wrong |
| 2 | Image is not pinned by digest | `SMARTDOCK_RUNTIME_SANDBOX_IMAGE` is specified as a tag |
| 2 | Host path for the session folder is not configured / mounting this host directory is not allowed | `SMARTDOCK_RUNTIME_SANDBOX_HOST_WORKSPACE` is not set, or is not in `allowed_host_paths` |
| 3 | Sandbox test ran, but the file did not come back intact | The host directory and the session folder in the backend container are not the same directory (check the bind mount in compose) |

## Measured Baseline (2026-12-09, Test Machine)

- Matched versions: server `release-1.1.0` + execd `release-1.3.0` + Java SDK `1.3.0`;
- Six safeguards measured inside the sandbox (tested 2026-12-09): non-root ✓ (via `USER 65534` in the tool image), dropped capabilities ✓ (same as above, CapEff all 0),
  memory limit ✓ (512 MiB, though this version also allocates 1 GiB of swap), process limit ✓ (4096, not 128),
  network disabled ✗, read-only root ✗ — the last two are not present in this version, so the "Hardening Checklist" on the page honestly marks them ✗ rather than claiming they exist;
- execd sends a ping/pong every 3 seconds, so silent long-running commands are not misjudged as disconnects due to read timeouts;
- Output truncation, concurrency slots (2), path validation, and orphan cleanup are all on the Java side; the legacy runner agent has been completely removed.
