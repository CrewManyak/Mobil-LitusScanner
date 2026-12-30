# 🛡️ LitusScanner Mobil

**LitusScanner Mobil**, Minecraft AAC / ScreenShare kontrolleri için geliştirilmiş **Android** tabanlı otomatik tarama ve raporlama aracıdır.

---

## ✨ Özellikler

- **Tek Ekran Arayüz:** Onay, tarama ilerlemesi ve sonuç ekranı tek akışta.
- **İki Tarama Modu:** Hızlı tarama ve derin tarama desteği.
- **Detaylı Raporlama:** HTML formatında tam rapor (`rapor.html`) ve paylaşım/kaydetme desteği.
- **Hafif ve Hızlı:** Ekstra kurulum veya karmaşık ayar gerektirmeden doğrudan Android cihazlarda çalışır.
- **Açık Kaynak & Şeffaf:** Tüm tarama süreci kullanıcının onayıyla gerçekleşir ve sonuçlar doğrudan ekranda gösterilir.

---

## 📱 Kurulum (Kullanıcılar İçin)

1. [Releases](../../releases) sayfasından güncel `LitusScanner-Mobil.apk` dosyasını indirin.
2. Cihazınızda **Bilinmeyen Kaynaklardan Uygulama Yükleme** iznini verip APK'yı kurun.
3. Uygulamayı açtığınızda gerekli izinleri onaylayın:
   - **Dosya Erişimi** (Tüm dosyalara erişim)
   - **Kullanım Erişimi** (Uygulama kullanım geçmişi)
   - *(İsteğe bağlı)* Ek klasör seçimi
4. Yetkili tarafından verilen tarama kodunu girin, onay kutusunu işaretleyin ve taramayı başlatın.

---

## 🛠️ Derleme (Geliştiriciler İçin)

### Gereksinimler
- Windows + PowerShell
- Android SDK
- JDK *(R8/D8 uyumluluğu için JDK 17 veya 21 önerilir)*

### Build Komutu
```powershell
powershell -ExecutionPolicy Bypass -File build.ps1 -Sdk "C:\Android\Sdk" -Jdk "C:\Program Files\Java\jdk-17"
```

Derleme tamamlandığında APK dosyası `dist/LitusScanner-Mobil.apk` konumunda oluşturulur.

---

## ⚠️ Bilgilendirme

Bu araç yalnızca **AAC / ScreenShare kontrol süreçlerinde** ve kullanıcının açık onayı ile kullanılmak üzere geliştirilmiştir.
