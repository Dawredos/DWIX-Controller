# DWIX Remote Controller (lite)

Pengendali untuk DWIX Camera. **Tanpa login dan tanpa pairing manual**: kamera yang dibuild dengan
`PAIR_SECRET` + `RELAY_URL` yang sama muncul otomatis. Lihat `docs/PAIRING.md` dan `point.md`.

- `app/`   : aplikasi Android (Kotlin, Compose, Hilt, Room, WebRTC, MapLibre)
- `relay/` : Cloudflare Worker (relay WebSocket + endpoint ICE), identik dengan yang ada di DWIX Camera
- Firebase, Retrofit, dan layanan push sudah dibuang; satu-satunya koneksi adalah WebSocket ke relay.

Build: `./gradlew testDebugUnitTest assembleDebug` (isi `local.properties` dulu, lihat `local.properties.example`).
