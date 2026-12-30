[中文](board-skeleton.md) | [English](board-skeleton.en.md) | **Türkçe**

# Karar Sayfası HTML İskeleti (Olduğu Gibi Kopyalayın)

> `AGENTS.md` ana dosyasındaki Katı Kural 10'dan (2026-12-14) içerik ve standartlar değiştirilmeden bütün bölüm halinde taşınmıştır; "kalite kapısından mutlaka geçme" ve "diyagramları gerçek grafik kütüphanesiyle çizme" maddelerinin ikisi ana dosyada kalmıştır.

`<header class="top">` içinde kick (sürüm/tarih/başlanmadı) + h1 + lede + badges → 01 Tam Olarak Neyi Değiştiriyor (öncesi/sonrası iki sütun) → 02 İki Dünya / Fark Tablosu → 03 Açıkça Yapılmayacaklar Listesi → 04 Tıklanabilir Soru Kontrol Listesi (`#q0..#qN` bağlantıları + kartlar) → 05 Tek Tek Sorular (her soru için: `.qsub` ön açıklama + her seçenek için `.opt`/`.oth`+`.tag`+`.why`+`.risk` + seçeneğin ekran görüntüsü) → 06 Yürütme Akışı (STEP, her adımda doğrulama yöntemiyle) → 07 Mühendislik Kırılım Tablosu → 08 Referans Depo Karşılaştırma Tablosu → 09 Bu Depodaki Kaynak Kod Dayanakları → 10 Revizyon Geçmişi → `<footer>` yanıt dizgesi.

Tüm görsellerde `<a class="shot" href="assets-…/x.png" target="_blank"><img …></a>` yapısını kullanın (tıklandığında orijinal boyutta açılabilir olmalıdır) ve görsel açıklamalarını "Numara · Ad | Fark Nerede" biçiminde yazın.
