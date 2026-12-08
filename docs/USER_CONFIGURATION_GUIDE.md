# Panduan Konfigurasi Mandiri (Versi 100% Gratis / Free Tier) — DWIX Remote Controller

Aplikasi sudah saya ubah agar memakai stack **gratis tanpa kartu kredit**:
- **Peta:** **MapLibre + OpenFreeMap (OpenStreetMap)** — **100% gratis & tanpa API key**.
- **STUN WebRTC:** **Google STUN (`stun:stun.l.google.com:19302`) + Cloudflare STUN (`stun:stun.cloudflare.com:3478`)** — sudah terpasang gratis di aplikasi.

Berikut langkah-langkah konfigurasi yang masih perlu Anda siapkan sendiri:

---

## 1. Lingkungan Build (Android Studio / SDK)
1. Install **Android Studio** (termasuk JDK 17 & Android SDK Platform 35).
2. Buka folder proyek ini (`dwix-remote-controller`) di Android Studio. Kalau `gradlew` belum ada, Android Studio akan membuatnya saat Sync.
3. Android Studio otomatis membuat `local.properties` (`sdk.dir=...`).
4. Jalankan `./gradlew testDebugUnitTest` dan `./gradlew assembleDebug`.

---

## 2. Firebase Spark Plan — Gratis (`app/google-services.json`)
1. Buka **Firebase Console** → buat project (gunakan **Spark Plan / Gratis**).
2. Daftarkan package **`com.dwixlabs.remotecontroller`** (dan opsional `com.dwixlabs.remotecontroller.debug`).
3. Unduh `google-services.json` dan simpan di **`app/google-services.json`**.
4. Aktifkan:
   - **Authentication** → Email/Password.
   - **Cloud Firestore** (pasang rules dari `docs/BACKEND_REQUIREMENTS.md`).
   - **Cloud Messaging (FCM)**.

---

## 3. Peta OpenStreetMap (SUDAH GRATIS & OTOMATIS — Tidak Perlu Konfigurasi!)
- Sudah terpasang **MapLibre Native Android (`13.7.1`)** dengan **OpenFreeMap** (`liberty` untuk mode terang & `dark` untuk mode gelap).
- Tidak butuh Google Maps API Key maupun kartu kredit.

---

## 4. Server TURN Gratis untuk WebRTC (Opsional jika NAT/Seluler Ketat)
STUN gratis (`stun.l.google.com:19302` & `stun.cloudflare.com:3478`) sudah aktif otomatis untuk koneksi P2P langsung. Jika perangkat berada di jaringan seluler/CGNAT ketat yang butuh relay TURN:
- **Opsi Paling Praktis — Metered Open Relay (Gratis 20 GB/bulan):**
  1. Daftar gratis di `metered.ca/tools/openrelay/`.
  2. Ambil `turn:` URL, `username`, dan `credential`.
  3. Tambahkan ke `local.properties` (atau kembalikan lewat endpoint `/v1/webrtc/ice-servers`):
     ```properties
     TURN_URL=turn:global.relay.metered.ca:80
     TURN_USERNAME=username_anda
     TURN_CREDENTIAL=credential_anda
     ```
- **Opsi Alternatif:** **Cloudflare Realtime TURN** (gratis jika memakai Cloudflare Realtime SFU) atau self-host **`coturn`** gratis di **Oracle Cloud Always Free ARM VPS**.

---

## 5. Backend Gateway REST + WebSocket (sudah disediakan di folder `gateway/`)
Kode gateway sudah ada: Cloudflare Worker + Durable Object (gratis). Kamu tinggal men-deploy-nya dengan akun Cloudflare dan service account Firebase milikmu.
Ikuti langkah di **`gateway/README.md`**, lalu isi hasilnya ke `local.properties`:
```properties
GATEWAY_BASE_URL=https://dwix-gateway.<subdomain>.workers.dev/v1/
WEBSOCKET_URL=wss://dwix-gateway.<subdomain>.workers.dev/v1/ws
```
TURN juga bisa diatur dari gateway (secret Worker), jadi `TURN_*` di `local.properties` tidak wajib.

---

## 6. Keystore Rilis (`signing.properties`) — Saat Mau Build Release APK/AAB
Salin `signing.properties.example` menjadi `signing.properties` di root proyek dan isi path + password `.jks` keystore Anda.

---

## 7. Aplikasi Pendamping: DWIX Remote Agent
Terakhir, bangun aplikasi **DWIX Remote Agent** di fase berikutnya mengikuti kontrak di `docs/AGENT_PROTOCOL_SPEC.md` agar semua fitur remote bisa terhubung secara live.

---

## 8. Build via Codemagic (mac_mini_m2) + deploy gateway via GitHub
- `codemagic.yaml` di root repo sudah memakai `mac_mini_m2`. Variabel yang perlu diisi di Codemagic (tandai Secret):
  `GOOGLE_SERVICES_JSON_BASE64`, `GATEWAY_BASE_URL` (akhiri `/`), `WEBSOCKET_URL` (`wss://...`),
  opsional `TURN_URL`, `TURN_USERNAME`, `TURN_CREDENTIAL`. Keystore: upload dengan nama referensi `dwix_keystore`.
- `versionCode` otomatis memakai `BUILD_NUMBER` dari Codemagic (default 3 kalau build lokal).
- Gateway: hubungkan repo GitHub ke Cloudflare Workers Builds, Root directory `gateway`, nama Worker `dwix-gateway`.
  Secret `FIREBASE_SERVICE_ACCOUNT` dipasang di dashboard Cloudflare (Settings > Variables and Secrets), bukan di repo.
- Link `dwix://pair?...&code=XXXX-XXXX` yang dibuka di Controller membuka tab Devices dengan kode sudah terisi
  (pengguna tetap menekan tombol kirim sendiri).
