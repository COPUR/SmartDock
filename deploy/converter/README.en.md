[中文](README.md) | **English** | [Türkçe](README.tr.md)

# Document Conversion Worker (Phase 1)

Each container processes only one conversion at a time: claim a job from the backend → download the source file → convert to PDF headlessly with LibreOffice → return the result.
Disabled on the backend by default (`assistant.conversion.enabled=false`); before starting the worker, see the
"Document Conversion (Optional)" section in `docs/deploy.md`.

```bash
cd deploy
docker compose --profile conversion up -d --build
docker compose --profile conversion up -d --scale converter=2
```

Resource and security boundaries are all defined in `docker-compose.yml` under the `converter` service: 3 GB memory / 1.25 CPU /
pids 256 / shm 512 MB / read-only root / tmpfs 1 GB / UID 10001 / dropped capabilities / no privilege escalation / connected only to
`converter_net` (`internal: true`, no external network).

Worker protocol (internal backend API, requires `SMARTDOCK_CONVERTER_TOKEN`; `tests/test_protocol_guard.py` cross-checks each entry against the backend controller source code):

| Method | Path | Purpose |
|---|---|---|
| GET | `/assistant/conversion/internal/claim?workerId=&wait=25` | Long-poll to claim a job; returns `{"task":null}` if none is available |
| POST | `/assistant/conversion/internal/heartbeat` | 10-second heartbeat (includes memory / CPU / today's job count, and renews the lease) |
| GET | `/assistant/conversion/internal/{id}/source?workerId=` | Stream-download the source file |
| POST | `/assistant/conversion/internal/{id}/complete?workerId=` | Return the PDF via multipart (field name `file`) |
| POST | `/assistant/conversion/internal/{id}/fail` | Report failure `{workerId, code, message}` (re-queued if retries remain) |

Environment variables (all configured in `docker-compose.yml` under the `converter` service):

| Variable | Default | Description |
|---|---|---|
| `BACKEND_URL` | `http://backend:8080` | Internal backend address |
| `SMARTDOCK_CONVERTER_TOKEN` | None (required) | Internal token shared with the backend; exit code 2 if missing, exit code 3 if invalid |
| `CONVERTER_WORKER_ID` | Container hostname | Worker ID, also the owner of the job lease |
| `CONVERTER_JOBS_PER_LIFE` | `20` | Number of jobs to complete before exiting for a clean container; `0` = no recycling |
| `CONVERTER_TMP_DIR` | `/tmp` | Temporary directory (tmpfs in the image); only modified by unit tests |

Unit tests (no network, LibreOffice not required):

```bash
cd deploy/converter
python -m unittest discover -s tests -v
```
