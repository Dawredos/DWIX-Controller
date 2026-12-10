# Pairing bawaan DWIX Controller <-> DWIX Camera

Tidak ada login, kode, QR, maupun key pair. Kedua aplikasi dibuild dengan dua nilai yang sama:

| Nilai | Fungsi |
|---|---|
| `RELAY_URL` | alamat Cloudflare Worker (`relay/`) |
| `PAIR_SECRET` | rahasia bersama 32-64 karakter base64url |

Cara kerja:
1. `roomId = base64url(SHA-256("dwix-room:" + PAIR_SECRET))[0..22]`.
2. Controller membuka `wss://<relay>/v1/room/<roomId>` dengan header `Authorization: Bearer <PAIR_SECRET>` dan `X-Dwix-Role: controller`.
3. Camera melakukan hal yang sama dengan role `agent` dan `X-Dwix-Device-Id`.
4. Begitu keduanya ada di ruang yang sama, Camera mengirim `AGENT_HELLO`; Controller langsung membuat entri perangkat. Tidak ada langkah pairing.
5. Banyak kamera boleh berbagi satu ruang. Perintah memuat `targetDeviceId`; kamera lain mengabaikannya.

Frame yang dipakai: `AGENT_HELLO`, `PEER_PRESENCE` (relay, memuat `deviceId` kamera yang masuk/keluar),
`DEVICE_STATUS_UPDATE`, `LOCATION_UPDATE`, `NOTIFICATION_SYNC`, `COMMAND_DISPATCH`, `COMMAND_STATUS_UPDATE`, dan
sinyal WebRTC (`RTC_SESSION_REQUEST/READY/REJECTED`, `RTC_OFFER`, `RTC_ANSWER`, `RTC_ICE_CANDIDATE`, `RTC_SESSION_END`).

Keamanan: `PAIR_SECRET` tertanam di APK, jadi anggap APK seperti kunci. Jangan bagikan APK ke orang lain dan
jaga repo tetap privat. Ganti `PAIR_SECRET` di kedua aplikasi (build ulang) bila curiga bocor.
