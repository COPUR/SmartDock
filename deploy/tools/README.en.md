[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Tools Image (deploy/tools)

A "tool room" for the assistant to run scripts: an image preloaded with document and data tools. The security boundary **does not rely on the image**—
walls such as non-root execution, dropped capabilities, memory limits, and process count limits are applied by the sandbox service when spinning up each disposable room (non-root execution and dropped capabilities come built-in via the image's
`USER 65534`; see `deploy/opensandbox/`); network isolation and a read-only root filesystem are not present in this version, and the admin console's "Hardening Checklist" truthfully marks them with ✗.
The image is only responsible for "whether the tools are present and work well."

## What's in the Image

| Category | Contents |
|---|---|
| Base | `python:3.12-slim` (currently based on Debian 13; mirror configurable via `--build-arg BASE_IMAGE=`). **Re-measure "which commands come built into the base" after upgrading the base image's major version**: in `tests/test_whitelist_sync.py`, `BASE_IMAGE_HAS` lists 29 commands probed one by one via `command -v` on the actual image on 2026-12-08, not guessed |
| Office | LibreOffice trio (calc / writer / impress) + core |
| Fonts | Noto Sans CJK (Chinese font; without it, converted text renders as boxes), DejaVu |
| Document tools | pandoc, poppler-utils (pdftotext / pdfinfo), jq |
| Archives | zip, unzip (used by assistant scripts to unpack / pack archives; both are also in the backend allowlist) |
| Other | git, ca-certificates |
| Python libraries | pandas 3.1.2, openpyxl 3.1.5, python-docx 1.2.0, python-pptx 1.0.2 (versions pinned; PyPI stable releases checked on 2026-12-08) |
| Self-check | `/opt/smartdock/check_tools.py`—reports the presence of 13 items one by one; if any item is missing, the overall result is `ok:false` with exit code 1, **never raising an exception** |
| Allowlist reconciliation | `whitelist.txt` is copied from the backend command allowlist (`CommandScreening`), and `tests/test_whitelist_sync.py` ensures both sides match with no duplicates or omissions; if the backend adds a command and the image lags behind, the check turns red |
| Scenarios | `/opt/smartdock/scenarios/`—seven golden scenarios and the batch runner entry point |
| Default user | `65534:65534` (nobody); `WORKDIR /work`; `HOME=/tmp` |

## How to Build

```sh
# Recommended (via compose: stays off by default; built/started only with --profile tools)
cd deploy && docker compose --profile tools build tools

# Or build directly
docker build -t smartdock-tools:1.0 ./tools

# Override mirrors when official registries are slow or unreachable
docker build -t smartdock-tools:1.0 \
  --build-arg BASE_IMAGE=<registry-mirror>/library/python:3.12-slim \
  --build-arg APT_MIRROR=<debian-mirror, e.g. mirrors.aliyun.com/debian> \
  --build-arg PIP_INDEX_URL=<pypi-mirror> ./tools
```

## Self-Check

```sh
docker run --rm smartdock-tools:1.0            # No args -> runs built-in self-check by default
# Admin health-check step 3 also runs python3 /opt/smartdock/check_tools.py inside the image (results appear in the missing-components card)
```

Outputs a single line of JSON: `{"ok":true,"items":[{"key","label","present","version","impact"},...]}`.
13 items: python / pandas / openpyxl / python-docx / python-pptx / libreoffice /
cjk-fonts / pandoc / poppler / jq / git / zip / unzip. **Plus**: every command in `whitelist.txt`
is also checked one by one (reporting one `cmd-<name>` entry for each missing command)—when the allowlist and the image are out of sync, the missing-components card on the page calls them out by name.

## How to Run the Seven Golden Scenarios

Each scenario has its own directory (`scenarios/s0X_*/`) with three standardized entry points:

| Script | Purpose | Convention |
|---|---|---|
| `make.py <root>` | Generates inputs (fixed random seed, fully deterministic data) | Writes `<root>/input/` |
| `solve.py <root>` | Reference solution | Reads `<root>/input/`, writes `<root>/out/`; last line of stdout is JSON `{"rows":n,...}` |
| `verify.py <root>` | Verifies artifacts (recalculates independently or checks against expected.json produced by make) | Exits 0 with exactly one line of JSON on stdout if all pass; exits 1 with a human-readable reason on stderr on failure |

| Scenario | Description | Key Verification Checks |
|---|---|---|
| s04_merge_xlsx | Merge three xlsx files into one sheet (1200+800+500 rows) | Row count = sum of the three sheets; column header order unchanged; 5 sampled rows equal cell by cell |
| s05_docx_to_pdf | docx → PDF with intact Chinese rendering | PDF >1 page (pdfinfo); pdftotext extracts two original Chinese sentences (not boxes) |
| s06_clean_csv | Clean and deduplicate a 5000-row CSV (300 duplicates, 200 rows with nulls, two date formats) | Row count = 4500; no null values; dates normalized to YYYY-MM-DD; full cell-by-cell comparison |
| s07_chunk_aggregate | Chunked aggregation over 100,000 rows × 6 columns | Totals match full in-memory recalculation (tolerance 0.01 yuan); row count, elapsed time, and peak memory (maxrss) written to report |
| s08_swap_pptx_image | Replace an image in a pptx | New image bytes = new image file; position and dimensions identical to the old image (tolerance 0 EMU) |
| s09_docx_table_to_xlsx | Extract a 6-row × 4-column table from docx into xlsx | Row and column counts match; equal cell by cell |
| s10_rename_zip | Batch-rename 12 files with Chinese names + pack into zip | 12 entries in zip, all using the new names; extracted files match byte for byte |

Three ways to run:

```sh
# 1) Run directly inside the image (/work is writable; GOLDEN_ROOT defaults to /work/golden)
docker run --rm -v "$PWD/evidence:/work" smartdock-tools:1.0 \
  python3 /opt/smartdock/scenarios/run_golden.py

# 2) One command on the server (starts a one-off container with the strictest hardening flags; recommended)
./run-on-host.sh smartdock-tools:1.0 /tmp/golden-evidence

# 3) Local development (installing pandas and the other 3 libraries covers most scenarios; s05 needs LibreOffice and runs on the server)
GOLDEN_ROOT=/tmp/golden python scenarios/run_golden.py
```

The post-run report is a single line of JSON: `{"total":7,"passed":n,"failed":m,"items":[...]}`—
row counts and elapsed times come from actual execution; artifacts remain in `GOLDEN_ROOT/out/<scenario>/`; the working files of failed items are preserved in
`GOLDEN_ROOT/work/<scenario>/` for troubleshooting.

## Division of Responsibilities with Backend Unit Tests (Where Items 1–3 Are Verified)

The golden scenarios only cover the seven items 4–10. Items 1–3 (modify a column and save as / full-text replace and save as / extract key points from PDF and save to Word)
are **fixed document actions**, covered by backend unit test `WorkspaceDocToolsTest` and not duplicated here—
the tools image verifies the "script-writing path," while fixed actions verify the "scriptless path," complementing each other.

## Local Development and Testing

```sh
cd deploy/tools && python -m unittest discover -s tests -v
```

`tests/test_scenarios_local.py` (standard-library unittest) runs
make → solve → verify once in a temporary directory for each of the six scenarios 4 / 6 / 7 / 8 / 9 / 10, and verifies that each verify rejects tampered artifacts;
item 5 requires LibreOffice, which is absent locally → automatically skipped (noting that it runs on the server); if pandas or similar packages cannot be imported, they also
skip rather than raise an error. A local run should produce `Ran 21 tests … OK (skipped=5)`: 4 because pandas is not installed
locally, and 1 because LibreOffice is absent locally (`soffice`).

`tests/test_whitelist_sync.py` reconciles allowlist ↔ image: the allowlist matches the backend's `CommandScreening` item by item in the same order,
with no duplicates or omissions; every command is either in `BASE_IMAGE_HAS` (built into the base image, measured on the actual image) or in `APT_PACKAGE_OF`
(a package providing it is present in the Dockerfile's apt-get); no commands removed from the allowlist remain in the mapping table; the allowlist file is actually copied into the image;
and "if a nonexistent command is placed in the allowlist, the self-check must report it and exit 1" (guarding against failure of the self-check itself).
