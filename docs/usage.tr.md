[中文](usage.md) | [English](usage.en.md) | **Türkçe**

# SmartDock Kullanım Kılavuzu

Üç rolün tam bir gününü izlek alarak tüm özellik giriş noktalarını birbirine bağlar.

## 0. Giriş

**İlk Üretim Kurulumu**: Veritabanında hiçbir hesap yoktur. Tarayıcıda `http://<adres>/bootstrap` adresini açın ve dağıtım sırasında yapılandırılan
`SMARTDOCK_BOOTSTRAP_TOKEN` ile ilk sorumluyu (owner) oluşturun; ilk girişte şifre değişikliği zorunlu tutulur.

İlk girişte veya yönetici şifre sıfırladıktan sonra önce şifre değiştirilmelidir (şifre değiştirme ekranında kapatma düğmesi yoktur); şifre başarıyla değiştirildiğinde sunucu bu hesabın tüm oturumlarını sonlandırır
(mevcut oturum dahil) ve yeniden giriş yapılması için sayfa giriş ekranına döner.

**Demo Veritabanı** (`05_demo_data.optional.sql` yüklü olduğunda) aşağıdaki demo hesap grubunu içerir; tümünün parolası `admin123` şeklindedir:

| Hesap | Rol | Görecekleri |
|---|---|---|
| `admin` | Süper Yönetici | Tüm menüler |
| `user001` | Üye (Zhang San) | Yapılacaklar / Mesajlar / Pano + AI Asistanı |
| `user002` | Üye (Li Si) | Yapılacaklar / Mesajlar / Pano + AI Asistanı |
| `user003` | Üye (Wang Wu) | Yapılacaklar / Mesajlar / Pano + AI Asistanı |

### 0.1 Dağıtım Modu ve İş Modülleri

Çalışma Alanı yetkisine sahip hesaplar giriş yaptıktan sonra varsayılan olarak Ajan Çalışma Alanı'na (`/agent`), diğer hesaplar ise Kurumsal Yönetim Konsolu'na düşer; Çalışma Alanı günlük sohbetleri ve ayar sayfalarını (`/agent/settings`) yönetirken Kurumsal Yönetim Konsolu kapsamlı yönetim ve uzmanlaşmış iş sayfalarının tek adresidir ve her iki ekranın sağ üst köşesinden tek tıkla geçiş yapılabilir.

- **Dağıtım Modu**: Solo (tek kişi) / Shared (küçük ekip) / Org (organizasyon); Çalışma Alanı Ayarları → Dağıtım Modu üzerinden görüntülenir ve değiştirilir.
  Kod değiştirmeden veya veri taşımadan yalnızca hangi yönetim girişlerinin gösterileceğini belirler; yükseltme her zaman yapılabilir, geri düşürme ise kademeli olarak kontrol edilir (üye sayısı, kiracı sayısı ve owner dışındaki roller hedef modun gerektirdiği tüm koşulları sağlıyorsa geçişe izin verilir).
- **İş Modülleri**: Profilleme / Faturalandırma / Risk Kontrolü / Görevler / Dosya Güvenliği olmak üzere beş modüldür; yeni kurulumda varsayılan olarak tümü kapalıdır ve yalnızca çekirdek açık bırakılır.
  Owner veya Platform Yöneticisi bunları Kurumsal Yönetim Konsolu'ndaki "Platform Operasyonları → Platform Ayarları → İş Modülleri" sayfasından açıp kapatır; kapatılan modüllerin menüleri görünmez, eski bağlantılar ise "Özellik Etkin Değil" sayfasına yönlenir.
  Açma/kapatma işlemi verileri silmeden anında geçerli olur, her işlem denetim kaydına alınır ve son "Tümünü Kapat" işleminden önceki kombinasyona geri dönülebilir (sonrasında tekrar değişiklik yapıldıysa elle yeniden açılması gerekir).
  Üyeler salt okunur erişime sahiptir ve talep metnini kopyalayıp owner'a gönderebilir; eski veritabanı yükseltmelerinde anahtar durumları mevcut yetkilendirmelere göre geriye dönük doldurulur.

## 1. Yayınlayıcının (Yönetici / Ekip Lideri) Bir Günü

### 1.1 Görev Oluşturma ve Yayınlama
1. "Görev Merkezi → Görev Yönetimi" → **Yeni Görev** adımlarını izleyin;
2. Başlık / açıklama / son tarih bilgilerini doldurun; **Hedef Üyeler** alanına üye userId değerlerini girin (demo hesapları için
   `9100000001,9100000002,9100000003`, virgülle ayrılmış; hatalı girişler reddedilir);
3. **Bildirim Alanları** bölümüne ihtiyaca göre satır ekleyin: alan adı + tür (Metin / Sayı / Tarih / Tekli Seçim / Çoklu Seçim) + zorunlu bilgisi;
   Tekli Seçim / Çoklu Seçim için aday değerleri de girin (virgülle ayrılmış);
4. "Taslağı Kaydet" → listede yeni satır belirir (Taslak durumu) → **Yayınla** → durum **Toplanıyor** olarak değişir ve üyelere
   `新任务` uygulama içi bildirimi ulaşır.

### 1.2 Toplama Dönemi
- "Veri Panosu" çift perspektifli istatistik kartları: Yayınladığım Görevler (Taslak / Toplanıyor / Kapatıldı) ve Gönderimlerim (Tamamlanacak / İnceleme Bekliyor / Onaylandı / İade Edildi);
- "İnceleme Kuyruğu" üzerinden bekleyen gönderimleri işleyin: **Onayla** veya **İade Et** (iade ederken gerekçe girilmesi zorunludur); **İz Kaydı** geçmiş kararları zaman çizelgesine göre yeniden oynatır;
- Karar verildiği anda göndericiye anında uygulama içi bildirim (Onaylandı / İade Edildi) gönderilir.

### 1.3 Görevi Kapatma
Toplama sona erdiğinde "Kapat" düğmesine tıklayın; inceleme bekleyen gönderimler varsa sistem işlemi engeller, önce incelemeleri tamamlayıp ardından kapatın.

## 2. Üyenin Bir Günü

1. "Yapılacaklarım" = Toplanıyor durumunda olup henüz teslim etmediğim veya iade edilen görevlerdir; **Doldur** düğmesine tıklayın;
2. Detay sayfası alan tanımlarına göre formu oluşturur (zorunlu alan doğrulamasıyla); gönderildikten sonra **İnceleme Bekliyor** durumuna geçer;
3. İade edilen görevler yapılacaklar listesinde yeniden görünür, önceki sürüm "Gönderim Geçmişim" altında korunur; düzenledikten sonra **Yeni Sürüm Gönder** ile iletin;
4. "Mesajlarım" bölümünden bildirimleri (yeni görev / inceleme sonucu) görüntüleyin, satıra tıkladığınızda okundu olarak işaretlenir; üst çubuktaki zil simgesi son 8 bildirimi + okunmamış sayısını gösterir.

## 3. AI Asistanı (Yüzen Düğme)

- Mevcut sayfa + role göre öneriler sunar (ör. üyeler "Yapılacaklarım neler?", yayınlayıcılar "Kimler henüz teslim etmedi?" diye sorar);
- Akışlı (streaming) yanıtlar verir; takip soruları sorulabilir ve sık kullanılan sorular favorilere eklenebilir;
- Web araması ve düşünme kademesi giriş kutusunun yanından açılıp kapatılır (yönetici Key yapılandırdıktan sonra kullanılabilir).

### 3.1 Çalışma Ortamı (Betik Çalıştırma)

"Betik Çalıştır" varsayılan olarak kapalıdır. Yönetici "Yönetim → Çalışma Ortamı ve Depolama" sayfasında "Yeniden Algıla" düğmesine tıklar ve üç adımın tamamı yeşil olduktan sonra
"Asistanın Betik Çalıştırmasına İzin Ver" seçeneğini açar; ardından oturum içinde asistana "betikle çalıştır …" demeniz yeterlidir.

- Betikler tek kullanımlık kum havuzunda (sandbox) çalışır: root dışıdır, yalnızca mevcut oturumun dosyalarını bağlar, süre / bellek sınırlıdır ve biter bitmez kaldırılır;
- İki rotanın yalıtım yetenekleri farklıdır: yerel Docker rotasında `--network none --read-only`, root dışı çalışma, kaldırılmış Linux yetenekleri (capabilities), yetki yükseltme engeli ve 128 süreç üst sınırı bulunur; OpenSandbox hizmet rotasında (açık kaynak projesi [OpenSandbox](https://github.com/opensandbox-group/OpenSandbox), Apache-2.0) root dışı çalışma (sabit imajla), sıfırlanmış sistem yetkileri, 1 CPU / 512 MiB ve 4096 süreç üst sınırı vardır ancak ağ kesme ve salt okunur kök dizin yoktur. Sayfadaki "Sıkılaştırma Kontrol Listesi" her rotanın durumunu olduğu gibi işaretler; yüksek riskli betikler yine de insan incelemesinden geçirilmelidir;
- Varsayılan "Önce Sor" kademesinde yazma işlemleri (dosya değiştirme, mesaj gönderme vb.) onay kartından geçer ve standart araçlar gibi onay tıklaması gerektirir; "Otonom" kademesine geçildiğinde dosya yazma / değiştirme işlemlerine doğrudan izin verilir, "Tam Erişim" kademesi ise yalnızca geri kalan yazma türü araçlara otomatik izin verir (`write_file` / `edit_file` / `list_files` / `doc_toolbox` / `execute` olmak üzere bu 5 araç her kademede onay kartı açar; eski `fileauto` / `auto` / `once` kademeleriyle uyumluluk sürer);
- Anahtar açık olduğu halde durum "Kullanılabilir" değilse ilgili deneme doğrudan çalıştırılmamış sayılır ve **arka uç ana makinesinde yerel çalıştırmaya asla düşürülmez**.

Dağıtım (Windows Docker Desktop + yerel arka uç / Linux Docker Compose), güvenlik duvarı, altı yalıtım duvarı ve sorun giderme için:
bkz. **[sandbox.md](sandbox.tr.md)**.

### 3.2 Uzantı Pazarı ve İnceleme Bekleyen Dosyalar

- **Uzantı Pazarı** (Çalışma Alanı sol kenar çubuğundaki "Uzantı Pazarı"): Yetenek Paketleri / Bağlayıcılar / Temalar olmak üzere üç kategoridir. Kataloğu görüntülemek için yalnızca Çalışma Alanı yetkisi yeterlidir;
  Yetenek Paketleri ve Temalar kiracı bazında kurulur, kurulum / başlatma-durdurma / güncelleme / kaldırma yetkileri uzantı türüne göre denetlenir; Bağlayıcılar ise platform düzeyindedir,
  yalnızca Platform Süper Yöneticisi tarafından kurulur ve kurulduğunda varsayılan olarak devre dışı bir MCP hizmeti oluşturur. Kaldırma işlemi verileri korur (yetenek kullanım istatistikleri ve MCP çağrı denetim kayıtları silinmez).
- **İnceleme Bekleyen Dosyalar**: Çalışma Alanı sol kenar çubuğunda artık girişi bulunmaz (mevcut derin bağlantılar için `/agent/review-inbox` rotası korunur ve Dosya Güvenliği modülü kapalı olsa bile minimal gelen kutusu tutulur); kapsamlı inceleme sayfası Kurumsal Yönetim Konsolu'ndaki "Risk Kontrol Merkezi → Dosya İncelemesi" altındadır. Yükleme denetim kapısına takılan dosyalar, dosya inceleme listesi yetkisiyle erişilen minimal gelen kutusundan onaylanabilir veya reddedilebilir.

### 3.3 Görünüm

Çalışma Alanı sabit olarak ZCode nötr renk paletini kullanır (eski Sıcak Kağıt / Soğuk Gri paletleri kaldırılmıştır ve eski değerler otomatik olarak ZCode'a dönüştürülür); **renk paleti yalnızca Ajan Çalışma Alanı'na uygulanır**,
Kurumsal Yönetim Konsolu ve giriş sayfası olduğu gibi kalır. Çalışma Alanı ayar sayfasındaki "Görünüm" bölümünden tema seçilebilir (Sistemi İzle / Açık / Koyu, varsayılan Açık);
Açık / Koyu seçimi tüm sitede ortak kullanılan bir anahtar olmaya devam eder.

### 3.4 Projeler ve Dosya Paneli

Bir proje paylaşılan bir dosya alanıdır: aynı proje altına birden fazla görev bağlanabilir ve tüm görevler aynı dosya grubunu paylaşır; yeni görevler mevcut projeyi devralabilir.

- **Proje Seçme**: Boş bir yeni görevin üst satırında "Proje Seç ⌄" görünür. Menüyü açarak proje arayabilir, mevcut bir projeyi seçebilir (bu proje içinde yeni bir görev açar),
  klasör yükleyerek proje oluşturup yeni görev başlatabilir veya "Proje dışında çalış (yalnızca soru sor)" seçeneğini işaretleyebilirsiniz. Bir proje görevine girdikten sonra üst satırda mevcut proje adı ile
  "Dosyaları Görüntüle" yer alır ve doğrudan proje değiştirilemez—proje değiştirmek için "Yeni Görev" düğmesine tıklayıp yeniden seçim yapın veya sol kenar çubuğundan başka bir projenin altındaki görevi açın.
- **Klasör Yükleme**: Menünün altındaki yükleme girişine veya sol kenar çubuğundaki "Projeler" başlığının yanındaki `+` simgesine tıklayın; yerel klasörü seçtikten sonra onay penceresi açılır: proje adı varsayılan olarak yerel
  klasör adını alır (1–60 karakter, düzenlenebilir) ve ön kontrol özeti kaç dosyanın yükleneceğini, toplam boyutu, 50 MB kota üst sınırını ve kalan alanı, ayrıca kaç dosyanın hangi nedenle atlandığını listeler
  (gizli dosyalar, 3 katmandan derin dizinler, desteklenmeyen türler, tek başına 10 MB'ı aşan dosyalar, kota aşımı vb.); aynı adlı proje varsa uyarır ancak engellemez. Onaylayıp "Oluştur ve Yüklemeyi Başlat" dedikten sonra
  yükleme penceresi sayfayı kilitlemeden küçültülebilir; ilerleme durumu giriş alanı üst satırında, sol kenar çubuğundaki proje satırında ve sağdaki dosya panelinde eşzamanlı gösterilir; başarısız öğeler listede tutulur
  ve yalnızca başarısız olanlar yeniden denenebilir; aynı adlı dosyalar yeni sürüm (v2) olur. **Yalnızca kopyalar yüklenir, özgün dizin değişmez; alt dizinler düzleştirilir.** Boş dizin seçildiğinde veya dosyaların
  tamamı atlandığında pencerede "Projede yüklenecek dosya yok" yazar ve atlama nedenleri sıralanır.
- **Paylaşılan Dosya Paneli**: Sağ kenar çubuğundaki "Dosyalar" sekmesi proje görevlerinde "Paylaşılan Dosyalar Proje Adı · N adet" ibaresini gösterir ve aynı proje altındaki görevler aynı dosyaları görür;
  önizleme, indirme, silme ve geri dönüşüm kutusundan geri yükleme yapılabilir, değiştirilen dosyaların geçmiş sürümleri korunur. Asistanın işleyip (özetleme, dosya düzenleme, sonuç üretme) geri yazdığı dosyalar da
  buraya düşer.
- **Sol Kenar Çubuğu Proje Ağacı**: Görevleri genişletmek / daraltmak için proje satırına tıklayın; üzerine gelindiğinde (dokunmatik ekranda sürekli görünür) "Daha Fazla / Dosyaları Görüntüle / Yeni Görev" belirir; proje adının üzerine gelindiğinde bilgi kartı açılır
  (konum "Proje Klasörü", dosya sayısı, toplam boyut, güncellenme zamanı); her projede varsayılan olarak 5 görev gösterilir, "Daha Fazla Göster" her tıklamada 5 görev daha açar.
  Arşivlenen projeler salt okunur olarak yeniden oynatılabilir ve istenildiği zaman geri yüklenebilir.
- **Proje Simgesi**: Proje satırındaki "…" menüsü → "Proje Simgesini Değiştir" penceresinde arama, varsayılana sıfırlama, iptal veya uygulama seçenekleriyle "Emoji / Simge" adlı iki sekme bulunur;
  seçim yapıldığında proje satırı, bilgi kartı ve giriş alanı üst satırı eşzamanlı güncellenir. Simgeler Unicode emojilerinden ve açık kaynaklı Lucide simgelerinden (ISC Lisansı) sağlanır.
- **Kotalar**: Tek dosya üst sınırı 10 MB, tek proje 50 MB (paylaşılan dizin başına yalnızca bir kez sayılır) ve hesap başına 500 MB (saklanan sürümler dahil).

### 3.5 Uzmanlar

"Uzman", belirli bir iş türü için önceden yapılandırılmış asistandır: bir kimlik kurgusu (rol, sınırlar, çıktı gereksinimleri), isteğe bağlı model ve akıl yürütme kademesi
ile kullanabileceği araç kapsamından oluşur. Uzmanlar yönetici tarafından oluşturulur ve incelemeci tarafından onaylanır; onaylandıktan sonra aynı kurumdaki tüm üyeler kullanabilir. Sistem üç yerleşik hazır uzmanla gelir
(Sözleşme İnceleme / Haftalık Rapor Asistanı / Mevzuat Soru-Cevap): yöneticiler bunları düzenleyebilir ancak silemez; yapılan değişiklikler sistem tarafından eski haline döndürülmez.

- **Giriş Noktaları**: Çalışma Alanı sol kenar çubuğundaki "Uzmanlar" Uzman Dizini'ni (`/agent/experts`) açar; sohbet giriş kutusunun üzerindeki "Uzman" düğmesi seçiciyi açar.
- **Nasıl Kullanılır** (üç yöntem vardır ve tümü yalnızca yeni görevlerde geçerlidir):
  1. Yeni görevin giriş kutusunda "Uzman" düğmesine tıklayın, kategoriye göre bir uzman bulup tıklayın (giriş kutusunda bu uzmanın küçük etiketi belirir; iptal etmek için `×` simgesine tıklayın),
     ardından ilk mesajı doğrudan gönderdiğinizde görevi bu uzman devralır;
  2. Dizinde fareyi kartın üzerine getirip "Çağır" düğmesine (üyelerde "Kullan" olarak görünür) tıkladığınızda bu uzman seçili olarak yeni göreve dönülür;
  3. Detayları görmek için karta tıklayın: özet, örnek soru kalıpları (her birinin yanında kopyalama düğmesi vardır) ve istem metni (yazar ve yöneticiler tam metni görebilir); paylaşılan ve etkin durumdaki uzmanlarda
     detay görünümündeki adın altında da "Çağır" (üyelerde "Kullan" olarak görünür) yer alır.
- **Uzman Görevleri ile Standart Görevler Arasındaki Fark**: Uzman görevi "inceleme onayının verildiği anda dondurulan yapılandırmaya" göre çalışır. Uzman düzenlendiğinde yeniden incelenmesi gerekir:
  onaylanana kadar açık olan mevcut görevler etkilenmez (önceki yapılandırmayla devam eder); onaylandıktan sonra bir sonraki mesajdan itibaren hem açık görevler hem de yeni görevler
  yeni sürüme geçer (kimlik kurgusu, araçlar, model ve kademe birlikte değişir, eski ile yeni birbirine karışmaz). Mevcut proje klasöründeki `AGENTS.md` dosyasını okuma, dosya yükleme,
  proje ve dosya paneli yetenekleri standart görevlerle aynıdır. Devam eden bir sohbette uzman değiştirilemez: seçiciden başka bir uzman seçildiğinde "Uzman değiştirmek yeni bir oturum başlatır" uyarısı gösterilir.

**Kim Ne Yapabilir**

| Rol | Yapabilecekleri |
|---|---|
| Standart Üye | "Uzman Merkezi" içindeki etkin uzmanları görüntüleme ve sohbette kullanma; dizin sayfasında "Üye Görünümü · Salt Okunur Kullanım" yazar; oluşturamaz, düzenleyemez ve inceleyemez |
| Yönetici ("Alt Ajan" düzenleme yetkisine sahip) | Oluşturma, düzenleme, incelemeye gönderme, geri çekme, devre dışı bırakma / etkinleştirme (toplu işlem dahil) ve taslak silme; yalnızca kendi oluşturduklarını değil kurumundaki tüm uzmanları düzenleyebilir |
| İncelemeci ("Uzman İncelemesi" yetkisine sahip) | "Uzmanlarım → İnceleme Bekliyor" altından onaylama veya reddetme; reddederken yazarın görebileceği bir gerekçe yazılması zorunludur (en fazla 500 karakter) |

İlk aşamada standart üyelerin kendi uzmanlarını oluşturmasına izin verilmez. Varsayılan "Kiracı Yöneticisi" ve "Platform Yöneticisi" rollerinin her ikisi de hem düzenleme hem inceleme yetkisine sahipken,
"Üye" rolünde ikisi de yoktur. Yalnızca inceleme yetkisi verilip düzenleme yetkisi verilmeyen özel roller şu anda "Uzmanlarım" girişini göremediğinden
"İnceleme Bekliyor" sekmesine de giremez; uzman inceleyebilmesi için bu role düzenleme yetkisini de birlikte tanımlayın.

**Durum Akışı**

- Taslak → "Kaydet ve İncelemeye Gönder" → İnceleme Bekliyor → İncelemeci "Onayla" der → **Paylaşıldı** (üyeler dizinde ve seçicide görebilir ve kullanabilir);
  İncelemeci "Reddet" der → Reddedildi (gerekçesi belirtilir; yazar düzeltip yeniden gönderebilir).
- İnceleme Bekliyor durumundaki uzmanı yazarı "Geri Çek" ile yeniden Taslak durumuna döndürebilir.
- Paylaşıldı / Devre Dışı durumundaki bir uzman düzenlenip kaydedildiğinde İnceleme Bekliyor durumuna döner: onaylanana kadar üyeler bu uzmanı geçici olarak kullanamaz, ancak halihazırda onunla çalışan görevler etkilenmez.
- Paylaşıldı ↔ Devre Dışı (dizin kartının altında "Etkin · Aynı Kiracıda Kullanılabilir" / "Devre Dışı", detay penceresindeki anahtarda ise "Etkin / Devre Dışı" yazar):
  devre dışı bırakıldığında üyeler göremez ve bir daha seçemez, açık görevler ise normal şekilde sürer; yeniden etkinleştirmek tekrar inceleme gerektirmez. Yönetici seçicide devre dışı bir uzmana tıkladığında uzman önce etkinleştirilir, ardından seçilir.
- Yalnızca Taslak ve Reddedildi durumundakiler silinebilir ve silme işlemi geri alınamaz. Silinen uzman artık dizinde ve seçicide görünmez; daha önce yayınlanmışsa
  ve onu kullanan görevler varsa bu eski görevler normal şekilde devam eder (o zamanki yapılandırmayı kullanmayı sürdürür), yalnızca yeni görevlerde seçilemez.
- **Eski Görev Açıldığında Giriş Kutusundaki Uzman Etiketi**: Uzmanın güncel adına ve rengine göre gösterilir; uzman artık görebildiğiniz listede değilse
  (üyeler yalnızca Paylaşıldı durumundaki uzmanları görebilir; Devre Dışı / yeni sürümü İnceleme Bekliyor / Reddedildi / Taslak olanları göremez; silinen uzmanları ise kimse göremez) etikette genel "Uzman" ibaresi görünür ve görevin kendisi normal şekilde devam eder.
- **Oluşturma / Düzenleme**: Dizin sayfasının sağ üst köşesindeki "+ Yeni Uzman". Ad ve kimlik kurgusu zorunludur; kategori, avatar rengi (8 hazır renk bloğu), etiketler,
  örnek soru kalıpları, özet, model, akıl yürütme kademesi ve araç kapsamı (Tüm Araçlar / Yalnızca Salt Okunur / Özel Beyaz Liste) isteğe bağlıdır. "Taslağı Kaydet" incelemeye göndermeden kaydeder
  ve üyeler görmez; "Kaydet ve İncelemeye Gönder" incelemeciye iletir. Paylaşıldı / Devre Dışı bir uzman düzenlenirken sayfanın üst kısmında
  "Kaydedildikten sonra İnceleme Bekliyor durumuna dönecektir; onaylanana kadar bu uzman geçici olarak kullanılamaz" uyarısı gösterilir.
  "Özel Beyaz Liste" seçildiğinde asistan yalnızca işaretlenen araçları alır ve yetenek kitaplığını kendiliğinden taramaz (yetenek kataloğu ve yetenek okuma aracı da dahil edilmez);
  uzmanın yeteneklere göre çalışmasını istiyorsanız "Tüm Araçlar" veya "Yalnızca Salt Okunur" seçin. Uzmanlarda işaretlenebilen araçlar, alt ajanlara kıyasla fazladan bir "Belge Araç Kutusu" içerir
  (Word / Excel / PPT / PDF işler ve her seferinde onay kartı açar)—yerleşik üç hazır uzman bu araçla birlikte gelir.

**Dizin Sayfası**: Arama kutusu uzmanları ada, özete ve etiketlere göre bulur; ayrıca "Kaynak (Hazır / Özel)" ve "Kategori" olmak üzere iki filtre bulunur; yöneticilerde bunlara ek olarak üç kontrol daha vardır:
"Durum" filtresi, "Toplu İşlemler ▾" (Toplu Devre Dışı Bırak / Toplu Etkinleştir; sonuçta "Başarılı: N, Başarısız: M" yazar ve başarısız olanların nedenleri tek tek sıralanır)
ve "Uzmanlarım" sekmesi (Oluşturduklarım / İnceleme Bekliyor). İki kişi aynı uzmanı aynı anda düzenlerse daha sonra kaydeden kişi "Az önce başkası değiştirdi, lütfen yenileyip tekrar deneyin" uyarısını görür
(bu düzenleme formundaki ifadedir ve formdaki "Kaydet ve İncelemeye Gönder" akışının tamamında bu şekilde gösterilir; arka ucun özgün mesajı ise "Uzman başkası tarafından değiştirildi, lütfen yenileyip tekrar deneyin" şeklindedir ve inceleme, etkinleştirme/devre dışı bırakma ile "Uzmanlarım" listesindeki gönderme ve geri çekme işlemlerinde bu özgün metin gösterilir); sayfayı yenileyip karşı tarafın değişikliği üzerinden tekrar uygulamanız yeterlidir.

## 4. Kullanıcı Profilleme ve Veri Analizi

"Profilleme ve Analiz" altındaki dört giriş (2026-12-11 UI 1. Parti itibarıyla: Stüdyo / RFM / Segmentasyon birinci düzeye döndü; Motor Operasyonları "Sistem → Çalışma İzleme" altına birleştirildi):

| Menü | Ne İşe Yarar |
|---|---|
| Veri Analizi | Kullanım Özeti / Sayfalar / Huniler / Elde Tutma / Kullanım Detayları; gerçek iş olaylarını okur |
| Kullanıcı Profilleri | Kurumdaki tüm personelin listesini ve profil detaylarını görüntüleme (her boyutun son puanı + geçmiş eğilimi; hiç işlem yapmamış kişiler de listelenir); sayfa içi "Düşük Puan İncelemesi" çekmecesinden eşiğin altındaki özneleri görüp onaylama / reddetme, inceleme eşiğini ve "Davranışı Otomatik Kaydet" anahtarını ayarlama |
| Profil Stüdyosu | Boyut / ağırlık / kapsam yönetişimi |
| Profil RFM / Profil Segmentasyonu | Model çalıştırma ve katmanlama / dinamik ve statik etiket segmentasyonu |

Motor Operasyonları (veri yeniden oynatma / saklama süresi / kimlik birleştirme, motor sağlık denetimi ile üçü bir arada yeniden hesaplama ve protokol Schema / test gönderimi) ve Uyumluluk Merkezi, "Sistem → Çalışma İzleme" altına birleştirilmiştir.

Profilleme ve Analiz aynı birleşik kayıt kaynağını (`profile_event.source = 'dcs'`) okur. Sipariş, tedarik zinciri, mühendislik gibi sistemler bağlanırken
iş kodunun doğrudan olay protokolüne olay göndermesi yeterlidir; boyutlar / modeller / segmentler tüm iş olaylarında ortaklaşa geçerli olur.

(2026-10-28 tek kaynak geçişinden itibaren) Sayfa düzeyindeki "İş Kaynağı" geçişi ve "Kaynak Yönetimi" girişi kullanımdan kaldırılmıştır: kaynak açılır listesi artık profil sayfasında görünmez;
mevcut çok kaynaklı geçmiş veriler kaynağa göre korunmaya ve okunabilir olmaya devam eder.

### 4.0 Sisteminize Profilleme Bağlama

Kapsamlı entegrasyon kılavuzu için bkz. **[profile-integration.md](profile-integration.tr.md)** (modül bağlama için 5 adım, olay numaralandırma kuralları, genel 4 adımlı tasarım yöntemi + çoklu senaryo başvuru tablosu ve 6 yaygın tuzak karşılaştırması); sistemdeki yerleşik "Görev Yönlendirme" demo modülü resmi referans uygulamasıdır. Üç temel nokta:

- Entegrasyon = olay göndermek için iş koduna `ProfileEventPublisher` enjekte etmektir (aynı depodaki Java modülü); Java dışı projeler "Veri Analizi → Veri İçe Aktarma" altından CSV ile geriye dönük kayıt yükler ve bu kayıtlar da aynı olay defterine girer;
- Gönderim yapıldıktan hemen sonra özne profil sayfasında görünür, **ancak puanlama için önce "Profil Stüdyosu" üzerinden boyut yapılandırılmalıdır**: yapılandırılmadığında puan gösterilmez ve "Puanlama kuralı yapılandırılmadı" etiketi düşülür (sahte 50 puan gösterilmez); şablon kartlarından (Aktiflik / Tamamlama Oranı / İçerik Tüketimi / Kayıp Riski) birini seçip tek tıkla ön doldurarak kendi olay adlarınızla değiştirmeniz yeterlidir;
- Önce biçimi doğrulamak isterseniz: "Sistem → Çalışma İzleme → Motor Operasyonları → Motor Yönetimi → Test Gönderimi" ekranına bir JSON olay dizisi yapıştırıp tek kayıt gönderin, ardından "Sonucu görmek için profil sayfasına git" düğmesine tıklayın.

## 4.1 Veri Analizi Merkezi

"Profilleme ve Analiz → Veri Analizi": aynı olay defterinin trafik tarafındaki görünümüdür; ilk sekme **Veri İçe Aktarma**, diğerleri ise analiz sekmeleridir:

| Sekme | Neler Görülebilir |
|---|---|
| **Veri İçe Aktarma** | CSV çevrimdışı ek kayıt yükleme (en fazla 5000 satır, eventUid bazında eş-etkili / idempotent) + genel görünüm (iş kaynakları genelinde olay defterinden doğrudan okuma); harici web sitesi bağlama özelliği 2026-10-23 tarihinde kaldırılmıştır |
| Kullanım Özeti | Kullanım sayısı / kişi sayısı / oturum sayısı / yeni çalışma arkadaşları / tek sayfadan çıkış oranı / ortalama kalma süresi + eğilimler + cihaz / tarayıcı (sayfa görüntüleme göstergeleri yalnızca sayfa izleme kodu eklenmiş verilerde değer üretir) |
| Sayfalar ve Arama | Sayfa görüntüleme sayısı / kişi sayısı / oturum sayısı / oran, arama terimleri sıralaması, olay dağılımı |
| Yol Analizi | Sayfalar arası geçiş yolları (giriş / gidilen / çıkış sayfaları) ve adım detayları |
| Aktiflik Analizi | Günlük aktif ziyaretçi ve olay hacmi eğilimleri |
| Dönüşüm Hunisi | Yerleşik "Ziyaret → Arama → Kayıt" hunisi; yeni oluşturma / düzenleme / silme yapılabilir; ziyaretçi sırasına ve zaman penceresine göre hesaplanır |
| Sürekli Kullanım | İlk görülme gününe göre gruplanmış 7/14/30 günlük tekrar ziyaret ısı tablosu |
| Kullanım Detayları | Oturum listesi (cihaz / tarayıcı / tek sayfadan çıkış filtreli) + olay zaman çizelgesi çekmecesi |
| Özel Analiz | 11 boyut × 4 gösterge (görüntüleme / kişi / oturum / olay sayısı) serbest kombinasyonu |
| Gerçek Zamanlı Pano | Son 5 dakikalık olay akışı ve aktif kullanıcılar |

Demo verisi: ön uç ve arka uç başlatıldıktan sonra `backend/script/demo/seed-internal-ops-demo.js --days 30` komutunu çalıştırın
(kurum içi işbirliği senaryosu kapsamında: 4 gerçek kullanıcının 30 günlük giriş / yayınlama / gönderim / inceleme kayıtları; uid öneki `demo-io-`,
**aynı gün içinde** tekrar çalıştırılabilir ve eventUid bazında eş-etkilidir; gün aşımında veya `--days` değiştirerek yeniden oynatmadan önce `demo-io-`
önekine göre eski demo olaylarını temizleyip öyle yeniden çalıştırın—aksi halde uid aynı kalır ancak içerik kayar), ardından "Veri Analizi → Özetleri Yeniden Oluştur" düğmesine tıklayın.
İş sistemleri olay protokolü (`ProfileEventPublisher`) üzerinden bağlanır, çevrimdışı veriler ise "Veri İçe Aktarma → CSV Ek Kayıt" yolunu izler.

## 5. Yönetici İleri Düzey Yapılandırması

- **AI Tedarikçileri**: Kurumsal Yönetim Konsolu'nda "Platform Operasyonları → Platform Ayarları → AI Modelleri ve Anahtarları" sayfasından her tedarikçinin base_url + API Key bilgilerini girin (sistem kurulduktan sonraki ilk adım),
  ardından model fiyatlarını ve kredi paketlerini yönetin;
- **Değişiklik Günlüğü**: "Değişiklik Günlüğü" menüsü, veritabanı tabanlıdır (`dcs_changelog`). Süper Yönetici yazabilir: önce taslak olarak kaydedilir,
  yalnızca "Yayınla" tıklandığında dışarıya açılır ve hedef kiracıların yöneticilerine bildirim gönderilir; yayınlanmış bir sürüm tekrar düzenlendiğinde yalnızca yeni eklenen kiracılara ek bildirim gider, mevcut kiracılar tekrar rahatsız edilmez.
  Standart roller yalnızca "Yayınlanmış ve listesinde kendi kiracısı bulunan" sürümleri salt okunur olarak görür;
- **Dosya Güvenliği**: OSS yüklemeleri otomatik olarak korumadan geçer (makro / kimlik gizleme / hassas kelimeler), inceleme gerektirenler "Dosya İncelemesi" kuyruğuna düşer;
  beyaz liste ve kategori muafiyetleri Risk Kontrol Merkezi'nden yapılandırılır;
- **Bildirim Eş-Etkililiği (Idempotency)**: İş bildirimleri dedup_key taşır, böylece yinelenen olaylar kullanıcıyı bildirim yağmuruna tutmaz;
- **MCP Harici Araçları**: Bkz. §5.1.

### 5.1 MCP Harici Araçları (Entegrasyon ve Demo)

**Nedir**: Asistan sohbetlerinde harici MCP (Model Context Protocol) hizmetlerinin araçlarını çağırabilme özelliğidir;
`backend/mcp-demo/weather-server.mjs` yerleşik demo hizmetidir (hava durumu sorgulama + eksik şehir için karşı soru sorma), sıfır npm bağımlılığına sahiptir,
node ≥ 18 gerektirir ve STDIO aktarımı kullanır (alt sürecin standart girdi/çıktısı üzerinden iletişim kurar).

**Sunucu Yapılandırma Öğeleri** (application.yml, tümünün varsayılan değeri vardır):

| Yapılandırma | Varsayılan | Açıklama |
|------|------|------|
| `smartdock.mcp.allowed-dirs` | Boş (STDIO kaydını devre dışı bırakır) | STDIO betikleri için izin verilen dizinler (mutlak yol, virgülle ayrılmış, dizin geçişini önler) |
| `smartdock.mcp.allowed-http-hosts` | `localhost,127.0.0.1` | HTTP aktarımı host beyaz listesi |
| `smartdock.mcp.elicit-timeout-seconds` | 300 | Araç karşı sorusunu yanıtlama bekleme üst sınırı (60–540, kırpma = aralık dışı değerler sınır değerlere sabitlenir) |
| `smartdock.mcp.tool-budget-seconds` | 120 | Tekil araç çağrısının kendi yürütme bütçesi (yanıtlama süresi hariç) |

**Kayıt Adımları** (AI Asistanı → Yetenek Merkezi → MCP):

- STDIO örneği: aktarım türü olarak STDIO seçin, komut `node`, betik yolu
  `["<depo-koku>/backend/mcp-demo/weather-server.mjs"]` (JSON dizisi; betik allowed-dirs içinde olmalıdır);
- HTTP örneği: aktarım türü olarak STREAMABLE_HTTP seçin, hizmet adresi `http://127.0.0.1:3000/mcp`
  (host beyaz listede olmalıdır); kimlik doğrulama başlıklarını "İstek Başlıkları" JSON nesnesine girin (değerler şifreli saklanır, listede yalnızca anahtar adları görünür);
- Kaydettikten sonra "Hemen Etkinleştir" seçeneğini açın; aynı adlı araç çakışmasında hizmetin tamamı reddedilir.

**Demo Doğrulaması**: Sohbette "Bugün Pekin'de hava nasıl?" diye sorun → asistan weather aracını çağırır → "Yetenek Merkezi → Denetim → Araç Çağrı Günlükleri"
altında CALL_OK görünür; `ask_weather` aracında şehir eksik olduğunda "Karşı Soru Kartı" (şehir seçme / not ekleme) açılır, gönderildikten sonra araç
sohbeti kesintiye uğratmadan çalışmaya devam eder; süre dolana kadar yanıtlanmazsa otomatik kapanır ve ELICIT_TIMEOUT kaydedilir.

**Devre Dışı Bırakma Tatbikatı**: "Yetenek Merkezi → MCP" ekranında ilgili hizmetin "Etkin" anahtarını kapatmak (veya doğrudan server sürecini durdurmak) = bir sonraki yeni oturumlarda
artık bağlanmaması anlamına gelir, devam eden sohbetler etkilenmez; araç anahtar matrisinde `mcp:<servis-adi>` satırını off olarak ayarlamak aracı yalnızca mevcut kiracı için kapatır.

**Güvenlik Sınırları**: STDIO yalnızca node + dizin beyaz listesine izin verir; HTTP host beyaz listesi uygulanır; istek başlığı değerleri veritabanına AES ile şifrelenerek yazılır,
geri gösterimde yalnızca anahtar adları döndürülür ve yönetim günlüklerine istek gövdesi kaydedilmez; pilot aşamada yalnızca salt okunur hizmetler kabul edilir (read_only her zaman 1'dir), yazma türü araç ek açıklamaları
(readOnlyHint=false veya yazma türü servisler) otomatik olarak onay kartına yönlendirilir; çağrılar kiracı başına 30 çağrı/dk ile sınırlandırılır; tüm eylemler denetim kaydına alınır
(beş kategori: bağlama/çağrı/hız sınırlama/netleştirme) ve denetim kayıtları 90 gün saklanıp otomatik olarak temizlenir.

**Bilinen Kısıtlamalar**: STDIO çalışma zamanı yalnızca node destekler ve istek başlıklarını desteklemez; tek bir çağrıdaki çok turlu netleştirmeler aynı bütçeyi paylaşır;
netleştirme kartları sayfa yenilendiğinde kaybolur (yedek önlem olarak zaman aşımında otomatik kapanır); araç açma/kapama matrisi servis düzeyinde (mcp:servis-adı) kontrol sağlar,
tekil araç düzeyine inmez; readOnlyHint ek açıklaması bildirilmemiş araçlara salt okunur servislerde (pilot aşamasında sabit 1) varsayılan olarak izin verilir
— yazma türü servisleri açmadan önce ek açıklamalar servis bazında tek tek doğrulanmalıdır (ek açıklamalar servisin kendi beyanıdır; yanıltıcı beyanları engelleyen ana güvenlik kapısı sonraki sürümlere planlanmıştır);
istek başlığı şifreleme anahtarı açık kaynak kodla birlikte yayımlanır, koruma kapsamı "veritabanına erişilse bile düz metin görülmez" şeklindedir ve anahtarın yapılandırılabilir hale getirilmesi için iş kaydı açılmıştır.

## 6. Sıkça Sorulan Sorular

- **Girişte clientid boş uyarısı**: Sistemin yerleşik giriş sayfasını kullanarak giriş yapın; doğrudan API çağrısı yaparken ön yüzle aynı clientid istek başlığını ekleyin.
- **Yüklenen ekler incelemeye girmiyor**: Dosya güvenliği ana şalterini ve kategori yapılandırmasını kontrol edin (değerlendirme sırası için mimari dokümanı §4'e bakın).
- **AI Asistanı yanıt vermiyor**: Öncelikle AI yapılandırmasında en az bir sağlayıcıyı etkinleştirin ve Key bilgisini yapılandırın.
