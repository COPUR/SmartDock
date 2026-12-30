[中文](README.md) | [English](README.en.md) | **Türkçe**

# dock-ssh-mcp

SmartDock **bulut sunucusuna özel** SSH MCP sunucusu (stdio). Yapay zeka asistanının `.zcode/config.json` içine girilen kullanıcı adı ve parola (veya özel anahtar) üzerinden bulut sunucusunu yönetmesini sağlar:
bağlantı kontrolü, komut çalıştırma, teslimat paketi yükleme ve günlük/yedek indirme.

> DCS'e ait `dcs-ssh` ile ayrıdır: bu paket yalnızca SmartDock bulut sunucusuna hizmet verir, hiçbir sunucu adresini veya parolayı sabit kodlamaz.
> Kimlik bilgileri yalnızca **gitignored** durumundaki `.zcode/config.json` → `mcp.servers.cloud-ssh.env` içine yazılır ve asla git'e dahil edilmez.

## Araç Listesi

| Araç | İzin | Amaç |
|---|---|---|
| `cloud_info` | Salt okunur | SSH bağlantısını kontrol eder; ana bilgisayar adı / işletim sistemi / Docker / bellek ve disk / saat dilimi / sunucu parmak izini döndürür |
| `cloud_run` | Yazılabilir (tehlikeli komutlar `confirm: true` gerektirir) | Bulut sunucusunda tek bir shell komutu çalıştırır; stdout / stderr / exit döndürür |
| `cloud_upload` | Yazılabilir (uzak dosyaların üzerine yazar) | Yerel dosyayı SFTP ile bulut sunucusuna yükler (teslimat paketi dağıtımı için) |
| `cloud_download` | Uzak salt okunur, yerele yazar | Bulut sunucusundaki dosyayı SFTP ile yerele indirir (günlük/yedek çekmek için) |

Davranış kuralları:
- Komut zaman aşımı varsayılan olarak 120 saniyedir (`timeoutSec` iletilebilir, 5–600 aralığına sınırlandırılır); görüntüleme üst sınırı stdout için 30KB, stderr için 4KB olup aşım durumunda "kesildi" olarak işaretlenir.
- Tehlikeli komutlar (`rm -rf`, `mkfs`, `reboot`, veritabanı silme, Redis temizleme, `docker compose down`, `systemctl stop/disable`, `kill -9` vb.) `confirm: true` olmadan reddedilir.
- Sunucu parmak izi: `CLOUD_SSH_HOST_FINGERPRINT` boş bırakıldığında ilk bağlantıda gerçek `SHA256:...` parmak izi döndürülür (TOFU); doğruladıktan sonra sabitlemek üzere yapılandırmaya geri yazılması önerilir, sonrasında parmak izi uyuşmazsa bağlantı reddedilir.
- Denetim günlüğü: paket kök dizinindeki `audit.log` (yol `CLOUD_SSH_AUDIT_LOG` ile değiştirilebilir), her çağrı için tek satır; `KEY=VALUE` biçimindeki password/token/secret/api_key değerleri otomatik olarak maskelenir, ancak komutların içine düz metin parola **yazmayın**.

## Yapılandırma (Kullanıcı Adı ve Parola Kullanıcı Tarafından Girilir)

Depo kök dizinindeki `.zcode/config.json` içinde, `mcp.servers` altında `cloud-ssh` kaydı zaten mevcuttur; `env` içindeki şu alanları doldurun:

```json
{
  "cloud-ssh": {
    "type": "stdio",
    "command": "node",
    "args": ["D:\\Git\\git-gitee\\smart-dock\\tools\\mcp\\dock-ssh-mcp\\dist\\index.js"],
    "env": {
      "CLOUD_SSH_HOST": "<bulut-sunucu-genel-ip-veya-alan-adi>",
      "CLOUD_SSH_PORT": "22",
      "CLOUD_SSH_USER": "root",
      "CLOUD_SSH_PASSWORD": "<ssh-parolasi>",
      "CLOUD_SSH_KEY_PATH": "",
      "CLOUD_SSH_KEY_PASSPHRASE": "",
      "CLOUD_SSH_HOST_FINGERPRINT": ""
    }
  }
}
```

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `CLOUD_SSH_HOST` | Zorunlu | Bulut sunucusunun genel IP adresi veya alan adı |
| `CLOUD_SSH_PORT` | `22` | SSH portu |
| `CLOUD_SSH_USER` | `root` | SSH kullanıcısı (Ubuntu imajlarında genellikle `ubuntu` olur; `root` kullanılacaksa sshd tarafında izin verildiğinden emin olun) |
| `CLOUD_SSH_PASSWORD` | Boş | Parola ile kimlik doğrulama; özel anahtar ile ikisinden birini kullanın |
| `CLOUD_SSH_KEY_PATH` | Boş | Özel anahtar dosya yolu; doldurulursa öncelikli olarak özel anahtar kullanılır |
| `CLOUD_SSH_KEY_PASSPHRASE` | Boş | Özel anahtar parolası (isteğe bağlı) |
| `CLOUD_SSH_HOST_FINGERPRINT` | Boş | İsteğe bağlı, `SHA256:...`; ayarlandığında sunucu parmak izi doğrulamasını zorunlu kılar |

`.zcode/config.json` güncellendikten sonra yeni MCP araçlarının yüklenmesi için **ZCode oturumunu yeniden açmanız/yüklemeniz** gerekir.

## Derleme

`dist/` git'e dahil edilmez; depoyu klonladıktan sonra bir kez derleyin (Node >= 20.19):

```bash
cd tools/mcp/dock-ssh-mcp
npm install
npm run build
npm test
```

## Güvenlik Hatırlatmaları

- Bu MCP yalnızca yerel makinede stdio üzerinden çalışır ve bulut sunucusunun 22 numaralı portuna dışarıdan bağlantı başlatır; bunun için bulut sunucusunda ek bir port açmayın.
- Parolaları/özel anahtarları yalnızca `.zcode/config.json` içinde tutun; git tarafından izlenen hiçbir dosyaya, sohbet geçmişine, karar sayfalarına veya komut argümanlarına yazmayın.
- Bulut güvenlik grubunda 22 numaralı port için yalnızca kendi kaynak IP adresinize izin vermeniz önerilir; uzun vadede SSH anahtarı ile giriş yapılması daha çok tavsiye edilir.
