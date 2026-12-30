[中文](README.md) | [English](README.en.md) | **Türkçe**

# SmartDock Backend

Java 21 · Spring Boot 3.5 · Sa-Token · MyBatis-Plus · Redisson · PostgreSQL 17.

## Modüller

| Modül | Sorumluluk |
|---|---|
| `ruoyi-admin` | Başlatma giriş noktası ve çalışma zamanı yapılandırması |
| `ruoyi-modules/ruoyi-dcs` | Mikro çekirdek: görev / gönderim / inceleme / bildirim / istatistik |
| `ruoyi-modules/ruoyi-profile-engine` | Profilleme motoru: olay kaynağı + boyut puanlama + anlık görüntüler |
| `ruoyi-modules/ruoyi-assistant` | AI asistanı: SSE sohbeti + araç SPI + beceri varlıkları |
| `ruoyi-modules/ruoyi-file-security` | Dosya güvenliği: yükleme koruması + inceleme kuyruğu |
| `ruoyi-modules/ruoyi-risk` | Risk kontrolü: olay / kural / beyaz liste / eylem |
| `ruoyi-modules/ruoyi-ai-billing` | Faturalandırma: cüzdan / kredi / model kataloğu |

## Derleme ve Test

```bash
mvn package -DskipTests      # Çıktı: ruoyi-admin/target/ruoyi-admin.jar
mvn test -DskipTests=false   # Tüm birim testleri
```

Veritabanı ilklendirmesi için [script/sql/baseline/README.md](script/sql/baseline/README.tr.md) dosyasına,
varsayılan çalışma zamanı yapılandırması için [ruoyi-admin/src/main/resources/application.yml](ruoyi-admin/src/main/resources/application.yml) dosyasına bakın.

MCP harici araç demo servisinin (`mcp-demo/weather-server.mjs`, sıfır bağımlılık, node ≥ 18) entegrasyonu,
yapılandırma seçenekleri ve güvenlik sınırları için depo kök dizinindeki [docs/usage.md](../docs/usage.tr.md) §5.1 bölümüne bakın.

## Lisans

[RuoYi-Vue-Plus](https://github.com/dromara/RuoYi-Vue-Plus) (MIT) temel alınarak sadeleştirilmiş ve yeniden yapılandırılmıştır;
lisans ve atıf bilgileri için depo kök dizinindeki [LICENSE](../LICENSE), [NOTICE](../NOTICE) ve bu dizindeki `LICENSE` dosyalarına bakın.
