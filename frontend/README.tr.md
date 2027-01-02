[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Frontend

Vue 3 + TypeScript + Element Plus + Vite tabanlı, arka uç mikro çekirdek sözleşmeleriyle
bire bir eşleşen tek sayfalık uygulama (sözleşme katmanı [src/api/smartdock/core/](src/api/smartdock/core/) dizinindedir).

## Geliştirme

```bash
npm i
npm run dev        # http://localhost:5188, localhost:8090 adresine yönlendirilir
npx vite --port 5188 --host
npm test           # vitest
npm run build:prod # Çıktı: dist/
```

### Çok Hatlı Paralel Çalıştırma ve Harici Konsol Değişkenleri

- **Paralel geliştirme hatları (`5188–5197` / `8090–8099`)**: Varsayılan tekil portlar `5188` (ön uç) ve `8090` (arka uç, `SMARTDOCK_SERVER_PORT` ile değiştirilebilir) olarak kalır. Paralel çalışma ağaçlarında `VITE_APP_PORT` ve `VITE_API_PROXY_TARGET` ortam değişkenleriyle çakışmasız başlatın:
  ```bash
  VITE_APP_PORT=5189 VITE_API_PROXY_TARGET=http://localhost:8091 npx vite --port 5189 --host --strictPort
  ```
- **Harici izleme / zamanlayıcı konsolları (`VITE_APP_MONITOR_ADMIN`, `VITE_APP_SNAILJOB_ADMIN`)**: `.env.development` ve `.env.production` içinde varsayılan olarak boş (`''`) bırakılır (bağlı olmadığında `<el-empty>` gösterilir). Yalnızca bu konsollar ayrıca dağıtıldığında gitignore kapsamındaki `.env.development.local` / `.env.production.local` veya `npm run build:prod` öncesi derleme ortam değişkenleriyle tanımlayın (bkz. [docs/deploy.tr.md](../docs/deploy.tr.md)).

Giriş hesapları için depo kök dizinindeki [README.md](../README.md) dosyasına bakın. Bu ön uç,
[RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus) (MIT) ön ucu temel alınarak sadeleştirilip yeniden yapılandırılmıştır;
lisans ve atıf bilgileri için kök dizindeki [NOTICE](../NOTICE) ile bu dizindeki `LICENSE.txt` dosyalarına bakın.
