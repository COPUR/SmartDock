[中文](README.md) | [English](README.en.md) | **Türkçe**

# dock-pg-mcp

SmartDock için PostgreSQL sorgu MCP sunucusu (stdio, DDL dahil tam yetki).

Her seferinde uzun psql komutlarını elle yazmak yerine, yapay zeka asistanlarının (ZCode vb.) PostgreSQL veritabanınızda doğrudan sorgulama ve yazma işlemleri yapmasını sağlar.

## Araç Listesi

| Araç | Yetki | Kullanım Amacı |
|---|---|---|
| `pg_query` | Tam yetki | Tek bir SQL ifadesi çalıştırır (SELECT/INSERT/UPDATE/DELETE/DDL/TRUNCATE/DROP); parametreler `$1/$2` ile bağlanır |
| `pg_list_tables` | Salt okunur | Belirli bir şema altındaki tabloları, görünümleri, somutlaştırılmış görünümleri ve bölümlenmiş tabloları + tahmini satır sayılarını listeler |
| `pg_describe_table` | Salt okunur | Belirli bir tablonun tam sütun tanımlarını (yorumlar dahil) listeler |

Güvenlik tasarımı: Bağlantı başına `statement_timeout=30s` uygulanır (yavaş SQL sorgularının takılmasını önler); PG hata kodları anlaşılır ipuçlarına dönüştürülür (örn. 42P01 tablo mevcut değil → önce tabloları listelemeye yönlendirir); süreç saat dilimi `Asia/Shanghai` olarak sabitlenir (naive timestamp değerlerinin ana makine saat dilimine göre kaymasını önler).

## Derleme

`dist/` git'e dahil edilmez; klonladıktan sonra bir kez derleyin (Node >= 20.19):

```bash
cd tools/mcp/dock-pg-mcp
npm install
npm run build
```

## ZCode Entegrasyonu

> Bağlantı bilgilerini (adres/parola) yalnızca gitignore kapsamındaki `.zcode/config.json` dosyasına yazın; git tarafından izlenen hiçbir dosyaya kesinlikle yazmayın.

Depo kök dizininde `.zcode/config.json` oluşturun:

```json
{
  "mcp": {
    "servers": {
      "dock-pg": {
        "type": "stdio",
        "command": "node",
        "args": ["<depo-mutlak-yolu>\\tools\\mcp\\dock-pg-mcp\\dist\\index.js"],
        "env": {
          "PGHOST": "<pg-sunucu-adresiniz>",
          "PGPORT": "5432",
          "PGDATABASE": "<veritabani-adiniz>",
          "PGUSER": "<kullanici-adi>",
          "PGPASSWORD": "<parola>"
        }
      }
    }
  }
}
```

Değişiklikleri tamamladıktan sonra **ZCode oturumunu yeniden başlatın**; yeni oturum otomatik olarak bağlanacak ve `mcp__dock-pg__pg_query` dahil üç araç görünecektir.

## Ortam Değişkenleri

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `PGHOST` | `127.0.0.1` | Ana makine |
| `PGPORT` | `5432` | Bağlantı noktası |
| `PGDATABASE` | `postgres` | Varsayılan veritabanı (çağrı sırasında aynı örnekteki başka bir veritabanına geçici olarak geçmek için `database` parametresi verilebilir) |
| `PGUSER` / `PGPASSWORD` | `postgres` / boş | Kimlik doğrulama |
