[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Frontend

Vue 3 + TypeScript + Element Plus + Vite tabanlı, arka uç mikro çekirdek sözleşmeleriyle
bire bir eşleşen tek sayfalık uygulama (sözleşme katmanı [src/api/smartdock/core/](src/api/smartdock/core/) dizinindedir).

## Geliştirme

```bash
npm i
npm run dev        # http://localhost:5188, localhost:8090 adresine yönlendirilir
npm test           # vitest (200 test)
npm run build:prod # Çıktı: dist/
```

Giriş hesapları için depo kök dizinindeki [README.md](../README.tr.md) dosyasına bakın. Bu ön uç,
[RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus) (MIT) ön ucu temel alınarak sadeleştirilip yeniden yapılandırılmıştır;
lisans ve atıf bilgileri için kök dizindeki [NOTICE](../NOTICE) ile bu dizindeki `LICENSE.txt` dosyalarına bakın.
