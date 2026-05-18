# MIRA | Yapay Zeka Destekli Minimalist Finansal Asistan
https://mirafinagent-production.up.railway.app/

MIRA, kullanıcıların gelir, gider ve finansal hedeflerini minimalist bir arayüz üzerinden takip etmelerini sağlayan, arka planda Google Gemini LLM API entegrasyonu ile çalışan tam katmanlı (Full-Stack) bir kişisel finans yönetim uygulamasıdır. Kullanıcılar finansal durumlarını sadece grafiklerle değil, doğrudan doğal dil ile konuşarak (AI Chat) güncelleyebilir ve analiz edebilirler.

---

## 🚀 Proje Özellikleri & Mimari Yapı

Uygulama, modern yazılım mühendisliği prensiplerine uygun olarak **Spring Boot (Backend)** ve **Vanilla JS / CSS3 (Frontend)** mimarisi üzerine inşa edilmiştir.

### 🧠 Öne Çıkan Yetenekler
* **Doğal Dil ile Finans Yönetimi (LLM):** Gemini API entegrasyonu sayesinde *"500 TL maaş geliri ve 250 TL yemek gideri yaz"* veya *"Hedef ekle: Macbook Pro 85000 TL"* gibi doğal cümleleri anlar, ayrıştırır ve veritabanına otomatik işler.
* **Güvenli API ve Veri Kalkanı:** Prompt enjeksiyonlarını ve hassas veri sızıntılarını önlemek amacıyla, LLM modeline gönderilen kullanıcı verileri şifre ve kritik değişkenlerden arındırılarak filtrelenir.
* **Gelişmiş Veri Yönetimi (Yedekleme & Geri Yükleme):** Mevcut finansal verileri tek tıkla JSON formatında dışa aktarma (Export) ve mevcut verileri tamamen sıfırlayarak üzerine güvenli yazma (Import/Overwrite) desteği.
* **Çoklu Kullanıcı Desteği (Multi-User Grid):** Her kullanıcının verisi `users.json` veritabanı dosyasında izole edilmiş odalarda saklanır.
* **Dinamik Dashboard ve Canlı UX:** Chart.js entegrasyonu ile harcama dağılımları görselleştirilir. Sohbet paneli açıldığında arayüz karmaşasını önlemek adına yüzen sohbet butonu akıllıca gizlenir/gösterilir.

---

## 🛠️ Kullanılan Teknolojiler

### Backend (Arka Plan)
* **Java 17 & Spring Boot:** RESTful API mimarisi, Controller katmanı ve bağımlılık yönetimi.
* **JSON (org.json):** Hafif ve hızlı dosya tabanlı NoSQL veri modeli.
* **Java HTTP Client:** Gemini API'sine asenkron ve güvenli ham HTTP istek yönetimi.

### Frontend (Arayüz)
* **HTML5 & CSS3 (Custom Variables):** Modern, responsive (mobil uyumlu) ve karanlık tema (dark mode) odaklı minimalist tasarım.
* **Vanilla JavaScript (ES6+):** Harici kütüphane bağımlılığı olmadan temiz DOM manipülasyonu, `Fetch API` ve `FileReader` yönetimi.
* **Chart.js:** Finansal analizi destekleyen interaktif grafik modülleri.

### API Desteği
* Truncgil.com (https://finans.truncgil.com/today.json) - Güncel Döviz Kurları

---

## 📁 Proje Dosya Yapısı

```text
mira-finans/
├── src/
│   ├── main/
│   │   ├── java/com/hastro/mira/
│   │   │   ├── MiraApplication.java    # Spring Boot Başlangıç Noktası
│   │   │   └── MiraController.java     # REST API & LLM Entegrasyon Katmanı
│   │   └── resources/
│   │       ├── static/
│   │       │   └── index.html          # Tek Sayfa (SPA) Frontend Arayüzü
│   │       └── application.properties  # Uygulama Ayarları
├── users.json                          # Dosya Tabanlı NoSQL Veritabanı
├── pom.xml                             # Maven Yönetimi
└── README.md                           # Genel Özet
