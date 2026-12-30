[中文](README.md) | **English** | [Türkçe](README.tr.md)

# SmartDock Frontend

A Vue 3 + TypeScript + Element Plus + Vite single-page application that corresponds
one-to-one with the backend microkernel contracts (contract layer in [src/api/smartdock/core/](src/api/smartdock/core/)).

## Development

```bash
npm i
npm run dev        # http://localhost:5188, proxied to localhost:8090
npm test           # vitest (200 cases)
npm run build:prod # Output: dist/
```

For login credentials, see [README.md](../README.en.md) in the repository root. This frontend is
trimmed and restructured from the [RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus) (MIT) frontend;
for license and attribution, see [NOTICE](../NOTICE) in the root directory and `LICENSE.txt` in this directory.
