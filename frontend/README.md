# SmartDock Frontend

Vue 3 + TypeScript + Element Plus + Vite 单页应用，与后端微核心契约一一对应
（契约层在 [src/api/smartdock/core/](src/api/smartdock/core/)）。

## 开发

```bash
npm i
npm run dev        # http://localhost:5188，代理到 localhost:8090
npx vite --port 5188 --host
npm test           # vitest
npm run build:prod # 产物 dist/
```

### 多路并行开发与外部管理台变量

- **多路并行端口（`5188–5197` / `8090–8099`）**：单路默认保持前端 `5188`、后端 `8090`（后端可通过 `SMARTDOCK_SERVER_PORT` 覆盖）。同一开发机并行启动多个工作树时，用 `VITE_APP_PORT` 与 `VITE_API_PROXY_TARGET` 成对指向对应后端，无需修改受版本控制文件：
  ```bash
  VITE_APP_PORT=5189 VITE_API_PROXY_TARGET=http://localhost:8091 npx vite --port 5189 --host --strictPort
  ```
- **外部监控与调度控制台（`VITE_APP_MONITOR_ADMIN`、`VITE_APP_SNAILJOB_ADMIN`）**：在 `.env.development` 与 `.env.production` 中默认留空（`''`），未部署外部控制台时渲染 `<el-empty>` 空态。按环境接入时，通过已 gitignore 的 `.env.development.local` / `.env.production.local` 或 `npm run build:prod` 构建期环境变量注入（详见 [docs/deploy.md](../docs/deploy.md)）。

登录账号见仓库根 [README.md](../README.zh.md)。本前端基于
[RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus)（MIT）前端裁剪重整，
许可与署名见根目录 [NOTICE](../NOTICE) 与本目录 `LICENSE.txt`。
