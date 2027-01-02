[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Frontend

A Vue 3 + TypeScript + Element Plus + Vite single-page application that corresponds
one-to-one with the backend microkernel contracts (contract layer in [src/api/smartdock/core/](src/api/smartdock/core/)).

## Development

```bash
npm i
npm run dev        # http://localhost:5188, proxied to localhost:8090
npx vite --port 5188 --host
npm test           # vitest
npm run build:prod # Output: dist/
```

### Multi-Lane Parallel Runs & External Console Variables

- **Parallel dev lanes (`5188–5197` / `8090–8099`)**: Default single-instance ports remain `5188` (frontend) and `8090` (backend, overridable via `SMARTDOCK_SERVER_PORT`). Launch parallel worktrees without editing tracked env files via `VITE_APP_PORT` and `VITE_API_PROXY_TARGET`:
  ```bash
  VITE_APP_PORT=5189 VITE_API_PROXY_TARGET=http://localhost:8091 npx vite --port 5189 --host --strictPort
  ```
- **External monitor / scheduler consoles (`VITE_APP_MONITOR_ADMIN`, `VITE_APP_SNAILJOB_ADMIN`)**: Left empty (`''`) by default in `.env.development` and `.env.production` so unconfigured deployments render `<el-empty>` rather than broken iframes. Configure per environment via gitignored `.env.development.local` / `.env.production.local` or build-time env vars before `npm run build:prod` (see [docs/deploy.en.md](../docs/deploy.en.md)).

For login credentials, see [README.md](../README.en.md) in the repository root. This frontend is
trimmed and restructured from the [RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus) (MIT) frontend;
for license and attribution, see [NOTICE](../NOTICE) in the root directory and `LICENSE.txt` in this directory.
