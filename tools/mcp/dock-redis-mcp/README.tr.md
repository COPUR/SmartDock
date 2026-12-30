[中文](README.md) | [English](README.en.md) | **Türkçe**

# dock-redis-mcp

SmartDock için Redis hata ayıklama MCP sunucusu (stdio).

Yapay zeka asistanlarının (ZCode vb.) Redis'inizi doğrudan görüntülemesini ve üzerinde işlem yapmasını sağlar: kuyruklarda hata ayıklama, önbellek içeriğini görüntüleme, anahtarları sorgulama.

## Araç Listesi

| Araç | Yetki | Kullanım Amacı |
|---|---|---|
| `redis_command` | Tam yetki | Tek bir Redis komutu çalıştırır (`args` ile argüman dizisi gönderilir, örn. `["GET","mykey"]`) |
| `redis_type` | Salt okunur | Anahtarın türünü + boyutunu (LLEN/SCARD/HLEN/ZCARD/STRLEN) + TTL değerini sorgular |
| `redis_keys` | Salt okunur | Anahtarları desene göre listeler (varsayılan `*`; büyük veritabanlarında tam taramayı önlemek için önek kullanılması önerilir) |
| `redis_get_json` | Salt okunur | Bir string anahtarının değerini alır ve JSON biçimlendirmeyi dener |

## Derleme

`dist/` git'e dahil edilmez; klonladıktan sonra bir kez derleyin (Node >= 20.19):

```bash
cd tools/mcp/dock-redis-mcp
npm install
npm run build
```

## ZCode Entegrasyonu

> Bağlantı bilgileri (adres/parola) yalnızca gitignore kapsamındaki `.zcode/config.json` dosyasına yazılmalı, git tarafından izlenen hiçbir dosyaya kesinlikle yazılmamalıdır.

Depo kök dizinindeki `.zcode/config.json` dosyasına (dock-pg ile aynı `mcp.servers` nesnesinin içine) şunu ekleyin:

```json
"dock-redis": {
  "type": "stdio",
  "command": "node",
  "args": ["<depo-mutlak-yolu>\\tools\\mcp\\dock-redis-mcp\\dist\\index.js"],
  "env": {
    "REDIS_HOST": "<redis-sunucu-adresiniz>",
    "REDIS_PORT": "6379",
    "REDIS_DB": "0"
  }
}
```

Değişikliği yaptıktan sonra **ZCode oturumunu yeniden başlatın**; yeni oturum otomatik olarak bağlanır ve `mcp__dock-redis__redis_command` dahil dört araç görünür.

## Ortam Değişkenleri

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `REDIS_HOST` | `127.0.0.1` | Ana makine |
| `REDIS_PORT` | `6379` | Port |
| `REDIS_DB` | `0` | Varsayılan db indeksi (çağrı sırasında geçici olarak değiştirmek için `db` parametresi verilebilir) |
| `REDIS_PASSWORD` | Boş | Parola varsa girilir |
