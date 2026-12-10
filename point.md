# Yang perlu kamu konfigurasi (DWIX Controller)

Controller dan Camera **harus memakai `RELAY_URL` dan `PAIR_SECRET` yang sama persis**. Setelah itu tidak ada langkah pairing sama sekali.

## 1. Deploy relay (sekali saja, gratis)
Relay sama untuk Camera dan Controller. Kalau sudah deploy dari proyek Camera, **lewati langkah ini**.
```
cd relay
npm install
npx wrangler login
npx wrangler deploy
```
Catat alamat hasilnya, mis. `https://dwix-relay.NAMA-KAMU.workers.dev`.

> Deploy ulang relay dari folder ini (atau dari Camera versi terbaru). Versinya sekarang mengirim `deviceId`
> saat kamera keluar, supaya Controller bisa menandai kamera yang tepat sebagai offline.

## 2. Buat PAIR_SECRET (sekali saja)
```
openssl rand -base64 32 | tr '+/' '-_' | tr -d '='
```
Hasilnya 43 karakter. **Pakai nilai yang sama di Camera dan Controller.**

## 3. Isi konfigurasi build
**Lokal** (`local.properties`, salin dari `local.properties.example`):
```
RELAY_URL=https://dwix-relay.NAMA-KAMU.workers.dev
PAIR_SECRET=<hasil langkah 2>
```
**Codemagic**: ganti `RELAY_URL` di `codemagic.yaml`, lalu tambahkan `PAIR_SECRET` sebagai *Secure variable* di Codemagic UI.
Jangan tulis `PAIR_SECRET` di file yang masuk repo.

## 4. Build dan pasang
```
./gradlew testDebugUnitTest assembleDebug
```
Kode Android ini **belum pernah dikompilasi** (tidak ada Android SDK di tempat saya mengerjakannya). Kalau build merah,
kirim lognya, biasanya perbaikannya kecil.

## 5. Cek
Buka Camera dan Controller di jaringan mana pun. Kamera muncul sendiri di tab Devices. Kalau tidak muncul,
buka Settings: pesan "Relay menolak (HTTP 401)" berarti `PAIR_SECRET` berbeda.

## Catatan
- **Keamanan:** `PAIR_SECRET` tertanam di APK. Aman untuk HP milikmu sendiri; jangan sebar APK dan jaga repo privat.
- **TURN:** kredensial ExpressTURN masih tertulis di `codemagic.yaml` (cadangan). Lebih aman dipindah ke secure variable.
- **Hemat baterai:** Controller hanya tersambung saat aplikasi terbuka atau sesi kamera/layar berjalan.
- Tombol blokir di Devices hanya berlaku di Controller ini; rahasia yang sama tetap membuka ruang. Ganti `PAIR_SECRET` untuk benar-benar memutus.

## Khusus alur GitHub + Codemagic + Cloudflare (tanpa terminal)
- **Relay:** Cloudflare Dashboard -> Workers & Pages -> Create -> Import a repository (GitHub). Root directory: `relay`.
  Deploy command: `npx wrangler deploy`. Deploy dari **satu** repo saja (Camera atau Controller), jangan keduanya.
- **PAIR_SECRET:** Codemagic -> Teams/App -> Environment variables -> buat grup bernama `dwix_secrets`,
  tambahkan `PAIR_SECRET` (centang Secure). Grup yang sama dipakai di app Camera dan app Controller.
- **RELAY_URL:** edit di `codemagic.yaml` kedua repo, lalu commit.
- Repo publik tidak masalah untuk kode, tapi `PAIR_SECRET` jangan pernah di-commit: siapa pun yang tahu nilainya bisa mengontrol kamera.
