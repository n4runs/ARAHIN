# ARAHIN

**ARAHIN: Aplikasi AI Side Quest Harian untuk Eksplorasi Kota dengan Verifikasi Misi Berbasis GPS, Kompas Digital, Penghitung Langkah, dan Deteksi Guncangan**

ARAHIN (*Asisten Rute & Arah Interaktif*) adalah aplikasi Android untuk navigasi dan eksplorasi kota. Selain peta dan navigasi biasa, ARAHIN memberi **side quest**: misi kecil di dunia nyata yang dibuat oleh AI (Google Gemini) dari tempat-tempat nyata di sekitar pengguna. Setiap misi dicek otomatis oleh sensor HP, lalu diklaim dengan menggoyang HP.

Dibuat sebagai tugas mata kuliah **Pemrograman Perangkat Bergerak**, dengan menerapkan seluruh materi P02 sampai P05 dan P7 (Maps), ditambah fitur AI dan tiga sensor perangkat.

<p align="center">
  <img src="docs/screenshots/01-splash.png" width="180" alt="Layar pembuka">
  <img src="docs/screenshots/02-peta.png" width="180" alt="Peta dengan strip status, chip kategori, kolom cari, dan tab bawah">
  <img src="docs/screenshots/03-cari-kategori.png" width="180" alt="Hasil chip kategori Kafe, diurutkan dari yang terdekat">
  <img src="docs/screenshots/04-rute.png" width="180" alt="Kartu rute dengan ETA, pilihan moda, MULAI, dan RINGKAS">
</p>
<p align="center">
  <img src="docs/screenshots/05-side-quest.png" width="180" alt="Tiga side quest racikan AI">
  <img src="docs/screenshots/07-chat-ai.png" width="180" alt="Chat asisten AI">
  <img src="docs/screenshots/08-peta-alat.png" width="180" alt="Lembar Peta dan alat: jenis peta, POI, dan alat">
  <img src="docs/screenshots/06-kompas-sensor.png" width="180" alt="Kompas dan sensor">
</p>

---

## Fitur

### Peta & navigasi
- Peta **OpenStreetMap** (osmdroid). Pilihan jenis peta: Otomatis (ikut tema, jadi gelap), Normal, Gelap, Satelit, Hybrid (satelit + label), dan Terrain (topografi).
- **Chip kategori** di atas kolom cari (Makan, Kafe, SPBU, ATM, Minimarket, Apotek, Masjid, RS & Klinik, Hotel): sekali tap langsung muncul daftar tempat terdekat beserta jaraknya. Hasil yang jauh (> 50 km) dipisah di bagian **LEBIH JAUH**, dan ada tombol coba lagi kalau jaringan gagal.
- **Penanda tempat (POI) ala Google Maps**: ikon berwarna per kategori (makan, belanja, kesehatan, bank, ibadah, pendidikan, SPBU, hotel, wisata, taman) beserta namanya. POI disimpan di HP, jadi langsung tampil saat aplikasi dibuka lagi.
- **Rute** mobil, sepeda, dan jalan kaki (OSRM), lengkap dengan ETA dan jam tiba.
- **Navigasi belokan demi belokan** dengan petunjuk suara bahasa Indonesia, deteksi keluar jalur, dan hitung ulang rute otomatis.
- **Lembar Peta & alat** (tombol lapisan di kanan bawah): ganti jenis peta, tampilkan/sembunyikan POI, dan buka alat berikut.
- **Pergi ke koordinat/alamat**: isi lat/lng/zoom atau cari alamat dengan `Geocoder`, lalu jarak dihitung dengan `Location.distanceTo`.
- **Panel info GPS**: koordinat, akurasi, kecepatan, ketinggian, dan jumlah satelit (GNSS).

### AI (Google Gemini)
- **AI Side Quest**: pilih mood dan durasi, lalu AI meracik 3 misi dari tempat nyata di sekitar (Nominatim) dan cuaca saat ini (Open-Meteo). Ada XP, level, streak harian, dan jurnal quest.
- **Pencarian bahasa bebas**: misalnya "kopi enak dekat sini", yang diubah AI jadi pencarian kategori di sekitar lokasi.
- **Input suara** untuk pencarian dan chat.
- **Ringkasan rute** dan tips perjalanan.
- **Chat asisten** yang memahami konteks: lokasi GPS, tujuan, rute, quest aktif, dan tempat favorit.
- **Tanya AI tentang tempat** (di Detail Tempat) dan **Evaluasi AI** per perjalanan (di Riwayat).
- Saat model utama sibuk, aplikasi otomatis pindah ke model cadangan.

### Tiga sensor perangkat
| Sensor | Dipakai untuk |
|---|---|
| **Kompas** (magnetometer + akselerometer) | Tombol kompas di peta (peta berputar mengikuti arah HP), layar Kompas & Sensor dengan panah ke tujuan, syarat quest "menghadap arah tertentu" |
| **Penghitung langkah** (step detector, cadangan akselerometer) | Langkah selama navigasi jalan kaki (disimpan di riwayat), syarat quest "jalan N langkah" |
| **Deteksi goyang** (akselerometer) | Klaim side quest, simpan lokasi cepat (mis. tempat parkir), atau buka asisten AI |

### Data lokal
- **Tempat Favorit**: tambah, edit, hapus, cari, dan urutkan dari yang terdekat.
- **Riwayat Perjalanan**: tercatat otomatis, berisi jarak tempuh GPS, durasi, dan langkah.
- **Pengaturan**: nama, moda default, suara, aksi goyang, dan target langkah.

### Tampilan
Tema **cyberpunk** gelap dengan aksen neon cyan, magenta, dan kuning, kartu dan tombol bersudut terpotong, serta huruf monospace untuk judul. Tata letaknya memakai **dock bawah** supaya semua kontrol mudah dijangkau jempol:

- **Strip status** di atas: akurasi GPS, nama daerah, dan arah hadap. Tap kompasnya untuk memutar peta mengikuti arah HP, tekan lama untuk membuka layar Kompas & Sensor.
- **Dock bawah**: chip kategori, kolom "Mau ke mana?" dengan input suara dan tombol pencarian AI, lalu **tab bawah** Peta · Favorit · Riwayat · Quest · Atur.
- Hasil pencarian dan kartu rute muncul sebagai lembar dari bawah. Kalau layar kecil atau teks diperbesar, isinya bisa digulir sehingga tombol MULAI tidak pernah terdorong keluar layar.
- Peta otomatis memakai gaya gelap agar menyatu dengan tema; peta terang tetap bisa dipilih ("Normal").

---

## Cara menjalankan

### Kebutuhan
- **Android Studio** versi terbaru (proyek memakai Android Gradle Plugin 9.3 dan Gradle 9.5).
- **JDK 21**: pakai JDK bawaan Android Studio, atau atur `JAVA_HOME`.
- HP atau emulator **Android 10 (API 29)** ke atas, dengan koneksi internet.
- (Opsional, untuk fitur AI) **API key Google Gemini**, gratis di <https://aistudio.google.com/apikey>.

### Langkah
1. Clone repo ini, lalu buka foldernya di Android Studio (**File → Open**).
2. Android Studio akan membuat `local.properties` otomatis (berisi `sdk.dir`). Tambahkan API key Gemini di file itu, contohnya ada di [`local.properties.example`](local.properties.example):
   ```properties
   GEMINI_API_KEY=isi_api_key_kamu
   ```
   File `local.properties` sudah diabaikan Git, jadi API key tidak ikut ter-upload.
3. Klik **Sync Now** (atau **File → Sync Project with Gradle Files**).
4. Pilih HP atau emulator, lalu klik **Run ▶**.
5. Izinkan akses **lokasi** dan **aktivitas fisik** (untuk penghitung langkah) saat diminta.

Atau lewat terminal:
```bash
./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

### Tanpa API key
Aplikasi tetap bisa dijalankan: peta, navigasi, POI, sensor, favorit, dan riwayat bekerja normal. Side Quest memakai **quest cadangan** dari tempat nyata di sekitar. Fitur chat dan pencarian AI akan memberi tahu bahwa API key belum diisi.

### Tips emulator
- **Atur lokasi GPS** lewat *Extended Controls → Location*, atau dengan perintah:
  ```bash
  adb emu geo fix 112.7953 -7.2819   # ITS Surabaya (bujur, lintang)
  ```
- **Sensor** (kompas, langkah, goyang) bisa disimulasikan di *Extended Controls → Virtual sensors*, tapi paling meyakinkan dicoba di HP asli.
- **Kalau peta tetap kosong** padahal internet jalan, kemungkinan DNS emulator bermasalah (misalnya laptop memakai DNS khusus). Jalankan emulator dengan:
  ```bash
  emulator -avd <nama_avd> -dns-server 8.8.8.8
  ```

---

## Struktur kode

```
app/src/main/java/com/example/navimaps/
├── MainActivity.java        Peta, pencarian, chip kategori, rute, navigasi, HUD quest, sensor
├── NavBar.java              Tab bawah (Peta · Favorit · Riwayat · Quest · Atur)
├── MaxHeightLayout.java     Wadah lembar bawah yang tingginya dibatasi (bisa digulir)
├── QuestActivity.java       Hub Side Quest (level, XP, gacha quest, jurnal)
├── QuestGenerator.java      Pembuat quest: tempat nyata + cuaca + Gemini
├── FavoritActivity.java     Daftar tempat favorit (ListView)
├── DetailTempatActivity.java Detail tempat + intent implisit + Tanya AI
├── RiwayatActivity.java     Riwayat perjalanan + Evaluasi AI
├── SensorActivity.java      Dasbor kompas, langkah, goyang
├── PengaturanActivity.java  Pengaturan (SharedPreferences)
├── SensorHub.java           Pengelola 3 sensor (SensorManager)
├── PoiLayer.java / PoiDb.java  Penanda tempat (POI) + simpanan lokal
├── GeminiClient.java        Klien Gemini REST (dengan model cadangan)
├── AiChatSheet.java         Panel chat asisten AI
├── DbHelper.java            Database SQLite (tempat, perjalanan, quest)
├── SplashView.java          Layar pembuka
└── ...                      Model, adapter, dialog, helper
```

---

## Sumber data & atribusi

- Peta: © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, gaya Humanitarian (HOT); [OpenTopoMap](https://opentopomap.org); citra satelit © Esri, Maxar, Earthstar Geographics.
- Rute: [OSRM](https://project-osrm.org) via routing.openstreetmap.de.
- Pencarian tempat: [Nominatim](https://nominatim.org) dan [Overpass API](https://overpass-api.de) (data OpenStreetMap).
- Cuaca: [Open-Meteo](https://open-meteo.com).
- AI: [Google Gemini API](https://ai.google.dev).
- Library peta: [osmdroid](https://github.com/osmdroid/osmdroid).

Semua layanan di atas gratis untuk pemakaian ringan. Untuk pemakaian banyak pengguna, ikuti kebijakan penggunaan tiap layanan (misalnya [kebijakan Nominatim](https://operations.osmfoundation.org/policies/nominatim/)).
