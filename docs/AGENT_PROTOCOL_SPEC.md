# DWIX Remote Ecosystem — Shared Agent & Controller Communication Protocol

**Publisher:** Dwix Labs  
**Protocol Version:** `1.0.0` (`v1`)  
**Applies To:** `DWIX Remote Controller` (Android) ↔ `Backend Services` ↔ `DWIX Remote Agent` (Android)  
**Status:** Canonical Contract (Phase 1 Baseline)

> [!IMPORTANT]
> Both **DWIX Remote Controller** and the future **DWIX Remote Agent** must adhere strictly to this specification. Neither application may hardcode internal assumptions about the other's UI or local storage. All remote video/audio media MUST flow over encrypted WebRTC peer connections—never through Cloud Firestore.

> [!NOTE]
> **Diperbarui (lite):** transport dan identitas kini lewat relay tanpa akun. Bagian Firebase/FCM/Keystore/pairing code
> di bawah ini sudah tidak dipakai; lihat `docs/PAIRING.md`. Bentuk frame dan DTO (v1.0.0) tidak berubah.

---

## 1. Device Registration Schema (Cloud Firestore)

All registered devices belong to a single authenticated Firebase user (`ownerUid`) and are stored under user-scoped Firestore collections to enforce tenant isolation at the database rule level.

### 1.1 Collection Hierarchy

```text
users/{ownerUid}
  ├── profile/meta                         (User account metadata & preferences)
  ├── devices/{deviceId}                   (Registered DWIX Remote Agent device)
  │     ├── status/current                 (Latest telemetry snapshot)
  │     ├── connectionHistory/{eventId}    (Audit trail of online/offline/pairing events)
  │     ├── notifications/{notificationId} (Synced notification metadata - Phase 4)
  │     ├── locations/{locationId}         (Location fixes & history - Phase 4)
  │     └── commands/{commandId}           (Command metadata & state machine - Phase 5)
  └── pairingSessions/{pairingId}          (Short-lived pairing handshake records)
```

### 1.2 `devices/{deviceId}` Document Schema

| Field | Type | Required | Description |
| :--- | :--- | :---: | :--- |
| `deviceId` | `string` (UUIDv4) | Yes | Immutable unique device registration identifier generated during pairing. |
| `ownerUid` | `string` | Yes | Firebase Auth UID of the owning account. |
| `customName` | `string` | Yes | User-assigned friendly label (1–48 chars). |
| `manufacturer` | `string` | Yes | `Build.MANUFACTURER` reported by the Agent. |
| `model` | `string` | Yes | `Build.MODEL` reported by the Agent. |
| `androidVersion` | `string` | Yes | `Build.VERSION.RELEASE` (e.g., `"15"`). |
| `sdkInt` | `number` | Yes | `Build.VERSION.SDK_INT` (e.g., `35`). |
| `agentAppVersion` | `string` | Yes | Installed DWIX Remote Agent semantic version. |
| `protocolVersion` | `string` | Yes | Must be `"1.0.0"` or compatible minor version. |
| `fcmToken` | `string` | No | Current Agent FCM registration token for wake-up signaling. |
| `capabilities` | `array<string>` | Yes | Declared Agent permissions/capabilities (e.g., `["STATUS", "NOTIFICATIONS", "LOCATION", "SCREEN_MIRROR", "CAMERA", "MICROPHONE"]`). |
| `authorizationState` | `string` | Yes | `"AUTHORIZED"` \| `"REVOKED"` \| `"PENDING"`. |
| `devicePublicKey` | `string` | Yes | Base64-encoded EC P-256 public key generated inside Agent Android Keystore. |
| `pairedAt` | `timestamp` (UTC ms) | Yes | Epoch millis when pairing completed. |
| `lastSyncAt` | `timestamp` (UTC ms) | No | Epoch millis of last telemetry or state sync. |
| `revokedAt` | `timestamp` (UTC ms) | No | Epoch millis if device authorization was revoked. |

---

## 2. Authentication Requirements

1. **User Identity (Controller & Agent):**
   - Both apps authenticate against **Firebase Authentication** under the same `ownerUid` (Email/Password or Federated OAuth2).
   - Every HTTPS and WebSocket request from the Controller or Agent MUST include `Authorization: Bearer <firebase_id_token>`.
2. **Device-Level Authorization:**
   - During pairing, the Agent generates an asymmetric key pair (`EC` `secp256r1`) in **Android Keystore** and registers its `devicePublicKey`.
   - Commands and WebRTC signaling messages carry `senderUid`, `targetDeviceId`, and `protocolVersion`.
   - The backend verifies:
     1. Valid, non-expired Firebase ID Token (`uid == ownerUid`).
     2. `devices/{deviceId}.ownerUid == uid`.
     3. `devices/{deviceId}.authorizationState == "AUTHORIZED"`.
3. **Session Expiration & Revocation:**
   - Firebase ID tokens expire every 60 minutes and auto-refresh.
   - Setting `authorizationState = "REVOKED"` immediately invalidates WebSocket sessions, blocks command dispatch, and signals the Agent via FCM/WebSocket to wipe local pairing credentials.
4. **Transport Security:**
   - TLS 1.2+ (prefer TLS 1.3) enforced for all HTTPS (`https://`) and Secure WebSocket (`wss://`) endpoints. Cleartext HTTP is prohibited via `network_security_config.xml`.

---

## 3. Pairing Protocol

Pairing supports two symmetric initiation flows, both anchored to a short-lived `PairingSession` (TTL: **5 minutes**, max **5** failed verification attempts).

### 3.1 Pairing Code Format
- **Alphabet:** Crockford Base32 (`0123456789ABCDEFGHJKMNPQRSTVWXYZ`, excludes `I, L, O, U`).
- **Length:** 8 characters formatted as `XXXX-XXXX` (40 bits of cryptographic entropy via `SecureRandom`).
- **QR / Deep-Link URI Format:**
  `dwix://pair?v=1&sid=<pairingId>&code=<8charCode>&uid=<ownerUidHint>`

### 3.2 Flow A: Controller-Generated Pairing Code
1. Controller generates `pairingId` (UUIDv4), `pairingCode` (`XXXX-XXXX`), `controllerNonce` (32-byte random Base64), and `expiresAt = now + 300_000`.
2. Controller writes `PairingSession` (`state = "AWAITING_AGENT"`, `sha256(pairingCode)`) to backend / local pending store.
3. Operator enters `pairingCode` (or scans QR) on the future **DWIX Remote Agent** signed into the same `ownerUid`.
4. Agent calls `POST /v1/pairing/claim` with `{ pairingId, pairingCode, deviceProfile, devicePublicKey, fcmToken }`.
5. Backend verifies code hash, expiration, and `ownerUid` match; generates `deviceId` (UUIDv4), marks session `"COMPLETED"`, and creates `devices/{deviceId}` with `authorizationState = "AUTHORIZED"`.
6. Controller receives completion via Firestore/WebSocket listener and displays the newly paired device.

### 3.3 Flow B: Agent-Generated Pairing Code (Controller Joins)
1. Agent generates a `PairingSession` (`state = "AWAITING_CONTROLLER"`) and displays `XXXX-XXXX`.
2. Operator enters `pairingCode` and an optional `customName` in **DWIX Remote Controller**.
3. Controller calls `POST /v1/pairing/confirm` with `{ pairingCode, customName }`.
4. Backend links the `deviceId` to `ownerUid` and transitions `state = "COMPLETED"`.

---

## 4. Command Request & Response Formats

### 4.1 Command States (Strict State Machine)

Every command MUST track one of the following 8 states:

| State | Terminal? | Description |
| :--- | :---: | :--- |
| `PENDING` | No | Created by Controller; queued locally or awaiting backend acceptance. |
| `DELIVERED` | No | Dispatched to Agent transport (WebSocket or FCM wake-up confirmed by server). |
| `ACCEPTED` | No | Agent verified signature/authorization and accepted command into its queue. |
| `EXECUTING` | No | Agent is actively running the requested operation. |
| `COMPLETED` | Yes | Agent explicitly confirmed execution succeeded with optional result payload. |
| `FAILED` | Yes | Agent or backend reported an error (`errorCode`, `errorMessage`). |
| `CANCELLED` | Yes | Operator or Controller cancelled the command before completion. |
| `EXPIRED` | Yes | `expiresAt` elapsed before the Agent reached a terminal state. |

> [!CAUTION]
> The Controller MUST NEVER mark a command `COMPLETED` based solely on local dispatch or HTTP 200. Only an explicit Agent confirmation frame (`status = "COMPLETED"`) may transition a command to `COMPLETED`.

### 4.2 Command Types (`commandType`)
- `SYNC_STATUS` — Request immediate telemetry refresh.
- `REQUEST_LOCATION` — Request fresh location fix.
- `SYNC_NOTIFICATIONS` — Request notification backlog sync.
- `START_SCREEN_SHARE` — Request authorized MediaProjection WebRTC session.
- `START_CAMERA_STREAM` — Request authorized camera WebRTC session (`params.lens`: `"FRONT"` | `"REAR"`).
- `SWITCH_CAMERA_LENS` — Switch active camera lens during live session.
- `START_MICROPHONE_STREAM` — Request authorized microphone WebRTC audio session.
- `TERMINATE_SESSION` — Stop an active screen, camera, or mic session (`params.sessionId`).
- `REVOKE_DEVICE` — Instruct Agent to unpair and wipe local keys.

### 4.3 Command Request Envelope (JSON)

```json
{
  "protocolVersion": "1.0.0",
  "commandId": "550e8400-e29b-41d4-a716-446655440000",
  "targetDeviceId": "7f3c1b9e-4c2a-4d5e-9a1b-1234567890ab",
  "issuedByUid": "firebase_uid_here",
  "commandType": "REQUEST_LOCATION",
  "params": {
    "priority": "BALANCED",
    "timeoutMs": 30000
  },
  "createdAt": 1765159200000,
  "expiresAt": 1765159260000,
  "idempotencyKey": "550e8400-e29b-41d4-a716-446655440000"
}
```

### 4.4 Command Status / Response Envelope (JSON)

```json
{
  "protocolVersion": "1.0.0",
  "commandId": "550e8400-e29b-41d4-a716-446655440000",
  "deviceId": "7f3c1b9e-4c2a-4d5e-9a1b-1234567890ab",
  "status": "COMPLETED",
  "updatedAt": 1765159204200,
  "result": {
    "summary": "Location fix acquired",
    "referenceId": "loc_987654"
  },
  "error": null
}
```

Error object structure when `status == "FAILED"`:
```json
{
  "code": "PERMISSION_DENIED",
  "message": "User has not granted location permission on the Agent device.",
  "recoverable": true
}
```

---

## 5. Device Status Synchronization

Sent by the Agent on state change (charging, network transition, low battery), on `SYNC_STATUS` command, or at the active **Monitoring Mode** interval (`POWER_SAVING`: 15 min, `BALANCED`: 3 min, `REAL_TIME`: 15 sec over WebSocket).

```json
{
  "protocolVersion": "1.0.0",
  "deviceId": "7f3c1b9e-4c2a-4d5e-9a1b-1234567890ab",
  "online": true,
  "monitoringMode": "BALANCED",
  "batteryPercent": 82,
  "isCharging": true,
  "chargingSource": "USB_PD",
  "networkType": "WIFI",
  "wifiConnected": true,
  "wifiSsidHash": "sha256_prefix_optional",
  "wifiSignalDbm": -54,
  "storageTotalBytes": 137438953472,
  "storageAvailableBytes": 64424509440,
  "uptimeMillis": 412890000,
  "androidVersion": "15",
  "lastSyncAt": 1765159200000
}
```

---

## 6. Notification Data Format

The Controller **never** reads other apps' notifications directly. The Agent (when explicitly granted `NotificationListenerService` permission by the device owner) forwards sanitized notification records to the backend.

```json
{
  "protocolVersion": "1.0.0",
  "notificationId": "notif_uuid_or_key_hash",
  "deviceId": "7f3c1b9e-4c2a-4d5e-9a1b-1234567890ab",
  "packageName": "com.example.messaging",
  "appName": "Messages",
  "title": "Security Alert",
  "content": "New sign-in detected",
  "category": "msg",
  "postedAt": 1765159195000,
  "isOngoing": false,
  "isSensitiveRedacted": false,
  "isRead": false
}
```

- When user privacy rules redact lock-screen/sensitive content on the Agent, `content` MUST be `null` and `isSensitiveRedacted = true`.
- Marking a notification read on the Controller updates `isRead = true` in `notifications/{notificationId}` and optionally dispatches an acknowledgment event.

---

## 7. Location Data Format

```json
{
  "protocolVersion": "1.0.0",
  "locationId": "loc_987654",
  "deviceId": "7f3c1b9e-4c2a-4d5e-9a1b-1234567890ab",
  "latitude": 13.7563,
  "longitude": 100.5018,
  "accuracyMeters": 12.5,
  "altitudeMeters": 8.0,
  "speedMetersPerSec": 0.0,
  "bearingDegrees": null,
  "provider": "FUSED",
  "recordedAt": 1765159204000
}
```

---

## 8. WebRTC Signaling Requirements (Screen & Camera Streaming)

Media transport uses **WebRTC** (DTLS-SRTP encrypted peer-to-peer or TURN-relayed). Signaling messages travel over the authenticated **WebSocket** channel (`/v1/ws`), NOT Firestore.

### 8.1 Session Preconditions on Agent
- **Screen Mirroring:** Requires active user-approved Android `MediaProjection` consent + visible Foreground Service notification (`FOREGROUND_SERVICE_MEDIA_PROJECTION`).
- **Camera Streaming:** Requires `CAMERA` runtime permission + visible Foreground Service notification (`FOREGROUND_SERVICE_CAMERA`) and Android system privacy indicator. No covert capture is permitted.

### 8.2 Signaling Frame Types
1. `RTC_SESSION_REQUEST` (Controller → Agent): `{ sessionId, sessionType: "SCREEN" | "CAMERA" | "MICROPHONE", qualityProfile: "AUTO" | "LOW" | "MEDIUM" | "HIGH", cameraLens?: "FRONT" | "REAR" }`
2. `RTC_SESSION_READY` / `RTC_SESSION_REJECTED` (Agent → Controller): Agent confirms user/system authorization or returns `REJECTED` with reason (`MEDIA_PROJECTION_DENIED`, `CAMERA_IN_USE`, etc.).
3. `RTC_OFFER` (SDP Offer)
4. `RTC_ANSWER` (SDP Answer)
5. `RTC_ICE_CANDIDATE` (`sdpMid`, `sdpMLineIndex`, `candidate`)
6. `RTC_QUALITY_UPDATE` (`maxBitrateKbps`, `maxFramerate`, `scaleResolutionDownBy`)
7. `RTC_STATS_REPORT` (bitrate, fps, rttMs, packetLossPercent, resolution)
8. `RTC_SESSION_END` (`sessionId`, `reason`: `"USER_ENDED"` | `"AGENT_STOPPED"` | `"TIMEOUT"` | `"NETWORK_LOST"`)

---

## 9. API Endpoints & Event Types

### 9.1 HTTPS REST Endpoints (`/v1`)
| Method | Endpoint | Caller | Purpose |
| :--- | :--- | :--- | :--- |
| `POST` | `/v1/pairing/sessions` | Controller / Agent | Create a short-lived pairing session. |
| `POST` | `/v1/pairing/claim` | Agent | Claim a Controller-generated pairing code and register device. |
| `POST` | `/v1/pairing/confirm` | Controller | Confirm an Agent-generated pairing code. |
| `GET` | `/v1/devices` | Controller | List all authorized devices for `ownerUid`. |
| `PATCH` | `/v1/devices/{deviceId}` | Controller | Update `customName` or monitoring settings. |
| `DELETE` | `/v1/devices/{deviceId}` | Controller | Revoke device authorization. |
| `POST` | `/v1/devices/{deviceId}/commands` | Controller | Submit a validated remote command. |
| `POST` | `/v1/devices/{deviceId}/commands/{commandId}/cancel` | Controller | Cancel a non-terminal command. |
| `GET` | `/v1/webrtc/ice-servers` | Controller / Agent | Fetch ephemeral STUN/TURN credentials. |

### 9.2 WebSocket Channel (`wss://<host>/v1/ws`)
All frames use a uniform envelope:
```json
{
  "protocolVersion": "1.0.0",
  "eventType": "DEVICE_STATUS_UPDATE",
  "messageId": "msg_uuid",
  "timestamp": 1765159200000,
  "payload": {}
}
```
Supported `eventType` values:
- `AUTH_HELLO`, `AUTH_ACK`, `PING`, `PONG`
- `DEVICE_STATUS_UPDATE`, `DEVICE_ONLINE`, `DEVICE_OFFLINE`
- `COMMAND_DISPATCH`, `COMMAND_STATUS_UPDATE`
- `NOTIFICATION_SYNC`, `LOCATION_UPDATE`
- `RTC_SESSION_REQUEST`, `RTC_SESSION_READY`, `RTC_SESSION_REJECTED`, `RTC_OFFER`, `RTC_ANSWER`, `RTC_ICE_CANDIDATE`, `RTC_QUALITY_UPDATE`, `RTC_SESSION_END`

### 9.3 Firebase Cloud Messaging (FCM) Data Payloads
Data-only high/normal priority messages (no automatic popup notifications on Controller during routine activity):
- `WAKE_FOR_COMMAND`: `{ type: "WAKE_FOR_COMMAND", commandId, targetDeviceId }`
- `DEVICE_ATTENTION`: `{ type: "DEVICE_ATTENTION", deviceId, reason }`
- `PAIRING_COMPLETED`: `{ type: "PAIRING_COMPLETED", pairingId, deviceId }`
- `DEVICE_REVOKED`: `{ type: "DEVICE_REVOKED", deviceId }`

---

## 10. Microphone Access with WebRTC or Firebase

1. **Transport Split (Strict Separation):**
   - **Firebase (Firestore + FCM):** Used ONLY for authorization metadata, command lifecycle (`START_MICROPHONE_STREAM` / `TERMINATE_SESSION`), wake-up signaling, and immutable audit logs (`sessions/{sessionId}`). **Never** transmit audio chunks or PCM data through Firestore.
   - **WebRTC (`AudioTrack` / Opus):** Used for all real-time audio streaming, encrypted via DTLS-SRTP.
2. **Consent & Visibility Requirements on Agent:**
   - Agent must hold `android.permission.RECORD_AUDIO`.
   - Agent must start a Foreground Service (`FOREGROUND_SERVICE_MICROPHONE`) displaying a persistent, non-dismissible notification indicating an active remote microphone session, triggering Android's system green microphone privacy indicator.
   - Session auto-terminates on WebSocket disconnect, user tap on the Agent notification "Stop", or `TERMINATE_SESSION` command from the Controller.
3. **Signaling Sequence:**
   - Controller sends `START_MICROPHONE_STREAM` command → Agent verifies permissions & starts Foreground Service → Agent sends `COMMAND_STATUS_UPDATE (ACCEPTED/EXECUTING)` and `RTC_SESSION_READY` → WebRTC `Offer/Answer/ICE` negotiation over `wss://.../v1/ws` → `TERMINATE_SESSION` or `RTC_SESSION_END` tears down `AudioTrack` and releases audio hardware immediately.
