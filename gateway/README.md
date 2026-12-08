# DWIX Gateway (Cloudflare Worker + Durable Object)

Backend REST + WebSocket untuk DWIX Remote Controller dan (nanti) DWIX Remote Agent.
Mengikuti `docs/AGENT_PROTOCOL_SPEC.md` dan DTO di app Android. Gratis di Cloudflare Workers Free.

Yang dikerjakan gateway: verifikasi Firebase ID token, pairing (dua arah), dispatch dan state machine command,
antrean command untuk agent offline (+ FCM wake-up), relay signaling WebRTC, sinkron status/notifikasi/lokasi
ke Firestore, revoke device, dan kredensial ICE/TURN.

## Deploy (sekali saja)

1. **Service account Firebase**: Firebase Console > Project settings > Service accounts > *Generate new private key*.
   Simpan file JSON-nya (jangan di-commit, jangan dibagikan).
2. **Install dan login**
   ```bash
   cd gateway
   npm install
   npx wrangler login
   ```
3. **Isi Project ID** di `wrangler.toml` (`FIREBASE_PROJECT_ID`), lihat di Firebase Console > Project settings > General.
4. **Pasang secret service account**
   ```bash
   # macOS / Linux / Git Bash
   npx wrangler secret put FIREBASE_SERVICE_ACCOUNT < service-account.json
   # PowerShell
   Get-Content service-account.json -Raw | npx wrangler secret put FIREBASE_SERVICE_ACCOUNT
   ```
5. **Deploy**
   ```bash
   npx wrangler deploy
   ```
   Outputnya memuat URL seperti `https://dwix-gateway.<subdomain>.workers.dev`.
6. **Cek**: buka `https://dwix-gateway.<subdomain>.workers.dev/healthz` harus menampilkan `{"ok":true,...}`.
7. **Isi `local.properties`** di root proyek Android:
   ```properties
   GATEWAY_BASE_URL=https://dwix-gateway.<subdomain>.workers.dev/v1/
   WEBSOCKET_URL=wss://dwix-gateway.<subdomain>.workers.dev/v1/ws
   ```
   Lalu Sync Gradle dan build ulang aplikasi.

## TURN (opsional, pilih salah satu)

Tanpa TURN, gateway hanya memberi STUN Google dan Cloudflare. Kalau streaming gagal di seluler/CGNAT:

| Opsi | Perintah secret |
|---|---|
| TURN statis (coturn sendiri, dsb.) | `TURN_URLS` (pisah koma), `TURN_USERNAME`, `TURN_CREDENTIAL` |
| Cloudflare Realtime TURN | `CF_TURN_KEY_ID`, `CF_TURN_API_TOKEN` |
| Metered | `METERED_DOMAIN` (mis. `namaapp.metered.live`), `METERED_API_KEY` |

Contoh: `npx wrangler secret put TURN_URLS`. Setelah itu tidak perlu rebuild app, karena app mengambilnya dari `/v1/webrtc/ice-servers`.

## Tes lokal

```bash
npm test
```
Menjalankan Worker + Durable Object asli (workerd) dengan Firebase/Firestore/FCM tiruan: pairing dua arah, command,
state machine, antrean offline, signaling WebRTC, revoke, isolasi antar user.

## Kontrak untuk DWIX Remote Agent

- Login Firebase dengan akun yang sama, lalu buka `wss://.../v1/ws` dengan header `Authorization: Bearer <idToken>`.
- Kirim frame pertama `AUTH_HELLO` dengan payload `{"protocolVersion":"1.0.0","deviceId":"<id dari pairing>"}`.
  Tanpa `deviceId` koneksi dianggap Controller. Tanpa HELLO dalam 15 detik koneksi ditutup.
- Format frame (sesuai app): `{protocolVersion, eventType, messageId, timestamp, payloadJson}` dengan `payloadJson`
  berupa **string JSON**. Gateway juga menerima field `payload` (objek) dari agent, tapi selalu mengirim `payloadJson`.
- Agent boleh mengirim: `DEVICE_STATUS_UPDATE`, `COMMAND_STATUS_UPDATE` (hanya ACCEPTED/EXECUTING/COMPLETED/FAILED),
  `NOTIFICATION_SYNC`, `LOCATION_UPDATE`, `RTC_*` (READY, REJECTED, OFFER, ANSWER, ICE_CANDIDATE, QUALITY_UPDATE, STATS_REPORT, SESSION_END).
- Agent menerima: `COMMAND_DISPATCH`, `RTC_SESSION_REQUEST/OFFER/ANSWER/ICE_CANDIDATE/QUALITY_UPDATE/SESSION_END`,
  `COMMAND_STATUS_UPDATE` (CANCELLED). `REVOKE_DEVICE` datang sebagai `COMMAND_DISPATCH`, lalu koneksi ditutup dengan kode 4403.
- Pairing Flow A: `POST /v1/pairing/claim` `{pairingId, pairingCode, deviceProfile:{manufacturer,model,androidVersion,sdkInt,agentAppVersion,capabilities}, devicePublicKey, fcmToken?}`.
- Pairing Flow B: `POST /v1/pairing/sessions` `{pairingId, pairingCodeHash (sha256 hex dari kode 8 karakter tanpa strip, huruf besar), deviceProfile, devicePublicKey, fcmToken?}`.
  Setelah Controller konfirmasi, agent menerima FCM `PAIRING_COMPLETED`, dan `deviceId` tersimpan di dokumen sesi.
- Kapabilitas yang dikenali: `STATUS, NOTIFICATIONS, LOCATION, SCREEN_MIRROR, CAMERA, MICROPHONE`.
  Command yang butuh kapabilitas tak terdeklarasi ditolak (HTTP 422).

## Batasan yang perlu kamu tahu

- Token Firebase diverifikasi saat koneksi dibuka. Koneksi WebSocket yang sudah hidup tidak diputus ketika token kedaluwarsa
  (revoke device tetap langsung efektif). 
- Command belum ditandatangani kunci perangkat (DTO app belum punya field tanda tangan). `devicePublicKey` hanya disimpan.
- Kuota gratis: Cloudflare Workers 100.000 request/hari, Firestore Spark 20.000 tulis/hari. Mode REAL_TIME (status tiap 15 dtk)
  menulis 2 dokumen per update, jadi cukup berat kalau dibiarkan menyala seharian.
- Data lokasi dan notifikasi belum dipangkas otomatis di Firestore.
