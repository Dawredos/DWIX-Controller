# DWIX Remote Controller — Backend & Infrastructure Requirements

**Publisher:** Dwix Labs  
**Document Version:** `1.0.0`  
**Target Phase:** Phase 3–6 Backend Integration (Scaffolded via Repository Interfaces in Phase 1–2)

---

## 1. Purpose

`DWIX Remote Controller` is designed with **Clean Architecture** and **interface-driven repositories** so that Phase 1–2 operates deterministically using local Room persistence, DataStore preferences, and Android Keystore encryption without fabricating remote Agent connections, while Phase 3–6 plugs in live Firebase, WebSocket, Maps, and WebRTC infrastructure with zero UI rewrites.

---

## 2. Required External Services

### 2.1 Firebase Project Setup
1. Create a Firebase project for **Dwix Labs — DWIX Remote**.
2. Register Android app package ID: `com.dwixlabs.remotecontroller`.
3. Download `google-services.json` and place it at `app/google-services.json` (**do not commit** to version control; see `.gitignore` and `app/google-services.json.template`).
4. Enable:
   - **Firebase Authentication:** Email/Password (and optional Google Sign-In).
   - **Cloud Firestore:** Native mode in target region.
   - **Firebase Cloud Messaging (FCM v1 API):** For wake-up and silent status/attention events.

### 2.2 Firestore Security Rules (Mandatory Minimum)

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    function isSignedIn() {
      return request.auth != null;
    }

    function isOwner(uid) {
      return isSignedIn() && request.auth.uid == uid;
    }

    match /users/{uid} {
      allow read, write: if isOwner(uid);

      match /devices/{deviceId} {
        allow read, write: if isOwner(uid);

        match /{subcollection}/{docId} {
          allow read, write: if isOwner(uid);
        }
      }

      match /pairingSessions/{pairingId} {
        allow read, write: if isOwner(uid);
      }

      // Dipakai app untuk menyimpan controllerFcmToken (users/{uid}/profile/meta).
      match /profile/{docId} {
        allow read, write: if isOwner(uid);
      }
    }
  }
}
```

### 2.3 Real-Time Signaling & Command Gateway (REST + WebSocket)
Because Cloud Firestore is optimized for document state rather than sub-second WebRTC SDP/ICE exchange or high-frequency telemetry, a lightweight stateless gateway (e.g., **Cloud Run + Ktor/Node/Go**) is required for Phase 3–6:
- **HTTPS REST (`/v1/...`)**: Pairing claim/confirm validation, command validation, ephemeral TURN credential minting.
- **WebSocket (`wss://<gateway-domain>/v1/ws`)**: Authenticated with Firebase ID Token, routes `COMMAND_DISPATCH`, `DEVICE_STATUS_UPDATE`, and `RTC_*` signaling frames strictly between devices sharing the same verified `ownerUid`.

### 2.4 STUN / TURN Infrastructure (Phase 6 — Free Options)
- **STUN (Free Built-In):** `stun:stun.l.google.com:19302` and `stun:stun.cloudflare.com:3478` are preconfigured for direct P2P NAT traversal.
- **TURN (Free Tiers / Self-Hosted):**
  - **Metered Open Relay:** Free tier (**20 GB/month**) with `turn:` / `turns:` on ports 80/443 (`local.properties` or `/v1/webrtc/ice-servers`).
  - **Cloudflare Realtime TURN:** Free when paired with Cloudflare Realtime SFU.
  - **Self-Hosted `coturn`:** Deploy on Oracle Cloud Always Free ARM VPS (`$0/month`) with HMAC credentials (`GET /v1/webrtc/ice-servers`).

### 2.5 Maps Integration (Free & Keyless)
- Location page uses **MapLibre Native Android (`13.7.1`)** with **OpenFreeMap** (`https://tiles.openfreemap.org/styles/liberty` and `dark`) powered by OpenStreetMap data.
- **Zero API keys, zero billing accounts, and zero usage fees required.**

---

## 3. Environment & Secret Management

| Secret / Config File | Purpose | Committed to Git? |
| :--- | :--- | :---: |
| `app/google-services.json` | Firebase project configuration | **No** (`.gitignore`) |
| `local.properties` | `sdk.dir`, `GATEWAY_BASE_URL`, `WEBSOCKET_URL`, optional `TURN_*` | **No** (`.gitignore`) |
| `keystore.jks` / `signing.properties` | Release APK/AAB signing credentials | **No** (`.gitignore`) |
| Android Keystore (`DwixMasterKey`) | Local AES-256-GCM encryption of cached tokens & secrets | On-device hardware-backed |

---

## 4. Implementation Status Matrix (Phase Tracking)

| Capability | Phase | Current Status | Notes |
| :--- | :---: | :--- | :--- |
| Gradle project, Hilt, Room, DataStore, Keystore | 1 | **Implemented** | Local foundation ready |
| Material 3 theme (Light/Dark), Dwix Labs branding, adaptive nav | 1 | **Implemented** | Responsive NavigationBar / NavigationRail |
| Operator Auth UI & local Keystore-backed session + Firebase hook | 1 | **Implemented (Local Mode)** | Switches to live Firebase Auth when `google-services.json` is supplied |
| Main Dashboard (metrics, connection status, device cards) | 2 | **Implemented** | Driven by Room `Flow`; zero fabricated devices |
| Device Management & Pairing Code Workflow (generate/enter/rename/revoke/history) | 2 | **Implemented (Local Pending Sync)** | Matches `AGENT_PROTOCOL_SPEC.md` v1.0.0 |
| Firestore & WebSocket real-time device sync | 3 | **Implemented (Awaiting Config)** | Retrofit, OkHttp TLS, WebSocket client, Firestore listeners, and FCM service active when `google-services.json` & gateway URL are supplied |
| Notification Center & Location Monitoring (Map) | 4 | **Implemented (Awaiting Agent)** | Grouped notification search/filter/mark-read + free keyless MapLibre + OpenFreeMap (OpenStreetMap) vector map & history |
| Remote Command Center (8-state machine) | 5 | **Implemented (Awaiting Agent)** | Full 8-state command dispatch, cancellation, expiration sweep, and strict Agent confirmation rule |
| WebRTC Screen Mirroring & Remote Camera | 6 | **Implemented (Awaiting Agent)** | `stream-webrtc-android` PeerConnection client, `SurfaceViewRenderer`, adaptive quality, lens switch, stats, and signaling |
| Security hardening, Doze optimization, release prep | 7 | **Implemented** | Owner-scoped `AuthorizationGuard`, lifecycle/Doze-aware WebSocket shutdown, network-callback reconnect, DB retention pruning, ProGuard/R8 rules, and external `signing.properties` |
