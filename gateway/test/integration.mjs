// Tes integrasi: Worker + Durable Object asli (workerd via Miniflare), Firebase/Firestore/FCM ditiru.
import { Miniflare } from "miniflare";
import crypto from "node:crypto";
import assert from "node:assert/strict";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { fromFields, toFields } from "../src/google.js";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const PROJECT = "dwix-test";

// ---- kunci tiruan
const idKeys = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
const idJwk = { ...idKeys.publicKey.export({ format: "jwk" }), kid: "k1", alg: "RS256", use: "sig" };
const saKeys = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
const serviceAccount = {
  client_email: "svc@dwix-test.iam.gserviceaccount.com",
  private_key: saKeys.privateKey.export({ type: "pkcs8", format: "pem" }),
  token_uri: "https://oauth2.googleapis.com/token",
};
const b64u = (b) => Buffer.from(b).toString("base64url");
function idToken(uid, over = {}) {
  const now = Math.floor(Date.now() / 1000);
  const h = b64u(JSON.stringify({ alg: "RS256", kid: "k1", typ: "JWT" }));
  const p = b64u(JSON.stringify({ aud: PROJECT, iss: `https://securetoken.google.com/${PROJECT}`, sub: uid, iat: now - 5, exp: now + 3600, ...over }));
  const sig = crypto.sign("RSA-SHA256", Buffer.from(`${h}.${p}`), idKeys.privateKey);
  return `${h}.${p}.${b64u(sig)}`;
}

// ---- Firestore tiruan
const store = new Map(); // "users/u/devices/d" -> typed fields
const fcmSent = [];
let tokenCalls = 0;
const FS = `/v1/projects/${PROJECT}/databases/(default)/documents`;
function docName(p) { return `projects/${PROJECT}/databases/(default)/documents/${p}`; }
function outbound(req) {
  const url = new URL(req.url);
  const J = (o, s = 200) => new Response(JSON.stringify(o), { status: s, headers: { "content-type": "application/json" } });
  if (url.hostname === "www.googleapis.com" && url.pathname.includes("/jwk/")) return J({ keys: [idJwk] });
  if (url.hostname === "oauth2.googleapis.com") { tokenCalls++; return J({ access_token: "mock-access", expires_in: 3600 }); }
  if (url.hostname === "fcm.googleapis.com") {
    return req.json().then((b) => { fcmSent.push(b.message); return J({ name: "ok" }); });
  }
  if (url.hostname === "firestore.googleapis.com") {
    assert.equal(req.headers.get("authorization"), "Bearer mock-access");
    const rel = decodeURIComponent(url.pathname.slice(FS.length + 1));
    if (req.method === "POST" && rel.endsWith(":runQuery")) {
      return req.json().then((b) => {
        const parent = rel.slice(0, -":runQuery".length);
        const coll = b.structuredQuery.from[0].collectionId;
        const w = b.structuredQuery.where;
        const filters = w.compositeFilter ? w.compositeFilter.filters : [w];
        const out = [];
        for (const [k, v] of store) {
          const parts = k.split("/");
          if (k.startsWith(`${parent}/${coll}/`) && parts.length === parent.split("/").length + 2) {
            const f = fromFields(v);
            if (filters.every((x) => f[x.fieldFilter.field.fieldPath] === fromFields({ a: x.fieldFilter.value }).a)) out.push({ document: { name: docName(k), fields: v } });
          }
        }
        return J(out.length ? out : [{ readTime: "x" }]);
      });
    }
    if (req.method === "GET") {
      if (rel.split("/").length % 2 === 1) {
        const docs = [];
        for (const [k, v] of store) if (k.startsWith(`${rel}/`) && k.split("/").length === rel.split("/").length + 1) docs.push({ name: docName(k), fields: v });
        return J({ documents: docs });
      }
      return store.has(rel) ? J({ name: docName(rel), fields: store.get(rel) }) : J({ error: { code: 404 } }, 404);
    }
    if (req.method === "PATCH") {
      return req.json().then((b) => {
        const mask = url.searchParams.getAll("updateMask.fieldPaths");
        const cur = store.get(rel) || {};
        for (const f of mask.length ? mask : Object.keys(b.fields)) if (f in b.fields) cur[f] = b.fields[f];
        store.set(rel, cur);
        return J({ name: docName(rel), fields: cur });
      });
    }
  }
  return J({ error: "unmocked " + req.url }, 599);
}
const doc = (p) => (store.has(p) ? fromFields(store.get(p)) : null);

const mf = new Miniflare({
  modules: true,
  scriptPath: path.join(root, "src/index.js"),
  modulesRoot: path.join(root, "src"),
  modulesRules: [{ type: "ESModule", include: ["**/*.js"] }],
  compatibilityDate: "2025-06-01",
  durableObjects: { HUB: { className: "Hub", useSQLite: true } },
  bindings: {
    FIREBASE_PROJECT_ID: PROJECT,
    FIREBASE_SERVICE_ACCOUNT: JSON.stringify(serviceAccount),
    TURN_URLS: "turn:turn.example.test:3478",
    TURN_USERNAME: "u",
    TURN_CREDENTIAL: "c",
  },
  outboundService: outbound,
});

const BASE = "http://gw.test";
async function api(method, p, token, body, extra = {}) {
  const res = await mf.dispatchFetch(BASE + p, {
    method,
    headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), "content-type": "application/json", "x-dwix-protocol": "1.0.0", ...extra },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  return { status: res.status, data };
}

class Sock {
  constructor(ws) {
    this.ws = ws; this.frames = []; this.closed = null; this.waiters = [];
    ws.addEventListener("message", (e) => {
      const f = JSON.parse(e.data);
      f.payload = f.payloadJson ? JSON.parse(f.payloadJson) : {};
      this.frames.push(f);
      this.waiters = this.waiters.filter((w) => !w(f));
    });
    ws.addEventListener("close", (e) => { this.closed = e.code; this.waiters.forEach((w) => w(null)); });
  }
  static async open(token) {
    const res = await mf.dispatchFetch(`${BASE}/v1/ws`, { headers: { upgrade: "websocket", authorization: `Bearer ${token}` } });
    if (!res.webSocket) throw new Error(`ws upgrade failed: ${res.status}`);
    res.webSocket.accept();
    return new Sock(res.webSocket);
  }
  send(eventType, payload) {
    this.ws.send(JSON.stringify({ protocolVersion: "1.0.0", eventType, messageId: crypto.randomUUID(), timestamp: Date.now(), payloadJson: JSON.stringify(payload) }));
  }
  waitFor(type, pred = () => true, ms = 4000) {
    const hit = this.frames.find((f) => f.eventType === type && pred(f.payload));
    if (hit) return Promise.resolve(hit);
    return new Promise((resolve, reject) => {
      const t = setTimeout(() => reject(new Error(`timeout waiting for ${type}; got ${this.frames.map((f) => f.eventType).join(",")}`)), ms);
      this.waiters.push((f) => {
        if (f && f.eventType === type && pred(f.payload)) { clearTimeout(t); resolve(f); return true; }
        return false;
      });
    });
  }
  waitClose(ms = 4000) {
    if (this.closed !== null) return Promise.resolve(this.closed);
    return new Promise((resolve, reject) => {
      const t = setTimeout(() => reject(new Error("timeout waiting for close")), ms);
      this.waiters.push((f) => { if (this.closed !== null) { clearTimeout(t); resolve(this.closed); return true; } return false; });
    });
  }
}

let passed = 0;
async function test(name, fn) {
  try { await fn(); passed++; console.log(`  ok   ${name}`); }
  catch (e) { console.error(`  FAIL ${name}\n       ${e.stack || e}`); process.exitCode = 1; }
}

const ALICE = "alice-uid"; const BOB = "bob-uid";
const tA = () => idToken(ALICE);
const tB = () => idToken(BOB);
const sha = (s) => crypto.createHash("sha256").update(s).digest("hex");
const uuid = () => crypto.randomUUID();
const profile = { manufacturer: "Google", model: "Pixel 8", androidVersion: "15", sdkInt: 35, agentAppVersion: "1.0.0", capabilities: ["STATUS", "LOCATION", "SCREEN_MIRROR", "CAMERA", "NOTIFICATIONS"] };
const pubKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE" + "A".repeat(80);
let deviceId; let device2;

console.log("DWIX gateway integration tests");

await test("health + auth rejections", async () => {
  assert.equal((await api("GET", "/healthz")).status, 200);
  assert.equal((await api("GET", "/v1/devices")).status, 401);
  assert.equal((await api("GET", "/v1/devices", "garbage.token.here")).status, 401);
  assert.equal((await api("GET", "/v1/devices", idToken(ALICE, { aud: "other" }))).status, 401);
  assert.equal((await api("GET", "/v1/devices", idToken(ALICE, { exp: 1 }))).status, 401);
  // tanda tangan salah
  const parts = tA().split("."); parts[2] = b64u(crypto.randomBytes(256));
  assert.equal((await api("GET", "/v1/devices", parts.join("."))).status, 401);
  assert.equal((await api("GET", "/v1/devices", tA(), undefined, { "x-dwix-protocol": "2.0.0" })).status, 400);
  assert.equal((await api("GET", "/v1/nothing", tA())).status, 404);
});

await test("Flow A: controller buat sesi, agent claim", async () => {
  const pairingId = uuid(); const code = "9K4M2P7Q";
  let r = await api("POST", "/v1/pairing/sessions", tA(), { protocolVersion: "1.0.0", pairingId, pairingCodeHash: sha(code), controllerNonce: uuid(), targetCustomName: "Tablet Kantor", createdAt: Date.now(), expiresAt: Date.now() + 999999999 });
  assert.equal(r.status, 201);
  assert.ok(doc(`users/${ALICE}/pairingSessions/${pairingId}`).expiresAt <= Date.now() + 5 * 60 * 1000 + 1000, "TTL harus dibatasi 5 menit");
  r = await api("POST", "/v1/pairing/claim", tA(), { pairingId, pairingCode: "0000-0000", deviceProfile: profile, devicePublicKey: pubKey });
  assert.equal(r.status, 403);
  assert.equal(doc(`users/${ALICE}/pairingSessions/${pairingId}`).failedAttempts, 1);
  r = await api("POST", "/v1/pairing/claim", tA(), { pairingId, pairingCode: "9k4m-2p7q", deviceProfile: profile, devicePublicKey: pubKey, fcmToken: "agent-fcm" });
  assert.equal(r.status, 200, JSON.stringify(r.data));
  deviceId = r.data.deviceId;
  assert.equal(r.data.customName, "Tablet Kantor");
  assert.equal(r.data.authorizationState, "AUTHORIZED");
  assert.equal(r.data.ownerUid, ALICE);
  assert.equal(doc(`users/${ALICE}/pairingSessions/${pairingId}`).state, "COMPLETED");
  // klaim ulang harus gagal
  r = await api("POST", "/v1/pairing/claim", tA(), { pairingId, pairingCode: code, deviceProfile: profile, devicePublicKey: pubKey });
  assert.equal(r.status, 404);
});

await test("Flow B: agent buat sesi, controller confirm", async () => {
  const pairingId = uuid(); const code = "ABCD1234";
  let r = await api("POST", "/v1/pairing/sessions", tA(), { pairingId, pairingCodeHash: sha(code), deviceProfile: profile, devicePublicKey: pubKey, fcmToken: "agent2-fcm" });
  assert.equal(r.status, 201);
  assert.equal(r.data.state, "AWAITING_CONTROLLER");
  r = await api("POST", "/v1/pairing/confirm", tA(), { protocolVersion: "1.0.0", pairingCode: "ABCD1234", customName: "HP Ayah" });
  assert.equal(r.status, 200, JSON.stringify(r.data));
  device2 = r.data.deviceId;
  assert.equal(r.data.customName, "HP Ayah");
  assert.ok(fcmSent.some((m) => m.token === "agent2-fcm" && m.data.type === "PAIRING_COMPLETED"));
  // user lain tidak bisa konfirmasi kode ini
  const pid2 = uuid();
  await api("POST", "/v1/pairing/sessions", tA(), { pairingId: pid2, pairingCodeHash: sha("ZZZZ9999"), deviceProfile: profile, devicePublicKey: pubKey });
  r = await api("POST", "/v1/pairing/confirm", tB(), { pairingCode: "ZZZZ9999", customName: "x" });
  assert.equal(r.status, 404);
});

await test("pembatas percobaan: 5 salah -> 429", async () => {
  let last;
  for (let i = 0; i < 6; i++) last = await api("POST", "/v1/pairing/confirm", idToken("carol-uid"), { pairingCode: "11112222", customName: "x" });
  assert.equal(last.status, 429);
});

await test("daftar & ubah perangkat; isolasi antar user", async () => {
  let r = await api("GET", "/v1/devices", tA());
  assert.equal(r.status, 200);
  assert.equal(r.data.length, 2);
  assert.ok(r.data.every((d) => d.deviceId && d.devicePublicKey && d.pairedAt));
  assert.equal((await api("GET", "/v1/devices", tB())).data.length, 0);
  assert.equal((await api("PATCH", `/v1/devices/${deviceId}`, tA(), { customName: "Tablet Baru", monitoringMode: "REAL_TIME" })).status, 204);
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}`).customName, "Tablet Baru");
  assert.equal((await api("PATCH", `/v1/devices/${deviceId}`, tA(), { customName: "" })).status, 400);
  assert.equal((await api("PATCH", `/v1/devices/${deviceId}`, tB(), { customName: "hack" })).status, 404);
});

await test("command ke agent online + state machine + broadcast ke controller", async () => {
  const ctl = await Sock.open(tA());
  ctl.send("AUTH_HELLO", { protocolVersion: "1.0.0" });
  await ctl.waitFor("AUTH_ACK", (p) => p.role === "controller");
  const agent = await Sock.open(tA());
  agent.send("AUTH_HELLO", { protocolVersion: "1.0.0", deviceId });
  await agent.waitFor("AUTH_ACK", (p) => p.role === "agent");
  await ctl.waitFor("DEVICE_ONLINE", (p) => p.deviceId === deviceId);
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}`).online, true);

  const commandId = uuid();
  const now = Date.now();
  const r = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { protocolVersion: "1.0.0", commandId, targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "REQUEST_LOCATION", params: { priority: "BALANCED" }, createdAt: now, expiresAt: now + 60000, idempotencyKey: commandId });
  assert.equal(r.status, 202, JSON.stringify(r.data));
  assert.equal(r.data.status, "DELIVERED");
  const dispatched = await agent.waitFor("COMMAND_DISPATCH", (p) => p.commandId === commandId);
  assert.equal(dispatched.payload.commandType, "REQUEST_LOCATION");
  // idempotensi
  const again = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId, targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "REQUEST_LOCATION", expiresAt: now + 60000 });
  assert.equal(again.data.status, "DELIVERED");
  assert.equal(agent.frames.filter((f) => f.eventType === "COMMAND_DISPATCH" && f.payload.commandId === commandId).length, 1);

  agent.send("COMMAND_STATUS_UPDATE", { commandId, deviceId, status: "ACCEPTED", updatedAt: Date.now() });
  await ctl.waitFor("COMMAND_STATUS_UPDATE", (p) => p.commandId === commandId && p.status === "ACCEPTED");
  agent.send("COMMAND_STATUS_UPDATE", { commandId, deviceId, status: "COMPLETED", updatedAt: Date.now(), result: { summary: "Location fix acquired", referenceId: "loc_1" } });
  const done = await ctl.waitFor("COMMAND_STATUS_UPDATE", (p) => p.commandId === commandId && p.status === "COMPLETED");
  assert.equal(done.payload.result.summary, "Location fix acquired");
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}/commands/${commandId}`).status, "COMPLETED");
  // terminal tak bisa diubah
  agent.send("COMMAND_STATUS_UPDATE", { commandId, deviceId, status: "FAILED", error: { code: "X", message: "y" } });
  await agent.waitFor("ERROR", (p) => p.code === "COMMAND_TERMINAL");
  // agent tak boleh melapor atas nama device lain
  agent.send("COMMAND_STATUS_UPDATE", { commandId, deviceId: device2, status: "COMPLETED" });
  await agent.waitFor("ERROR", (p) => p.code === "DEVICE_MISMATCH");

  // command via WebSocket
  const cid2 = uuid();
  ctl.send("COMMAND_DISPATCH", { commandId: cid2, targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "SYNC_STATUS", params: {}, createdAt: now, expiresAt: Date.now() + 60000, idempotencyKey: cid2 });
  await agent.waitFor("COMMAND_DISPATCH", (p) => p.commandId === cid2);
  await ctl.waitFor("COMMAND_STATUS_UPDATE", (p) => p.commandId === cid2 && p.status === "DELIVERED");

  // validasi gagal lewat WS -> FAILED ke pengirim
  const cid3 = uuid();
  ctl.send("COMMAND_DISPATCH", { commandId: cid3, targetDeviceId: deviceId, issuedByUid: "someone-else", commandType: "SYNC_STATUS", expiresAt: Date.now() + 60000 });
  const failed = await ctl.waitFor("COMMAND_STATUS_UPDATE", (p) => p.commandId === cid3);
  assert.equal(failed.payload.status, "FAILED");
  assert.equal(failed.payload.error.code, "FORBIDDEN");

  // status device, notifikasi, lokasi
  agent.send("DEVICE_STATUS_UPDATE", { deviceId, online: true, monitoringMode: "BALANCED", batteryPercent: 82, isCharging: true, networkType: "WIFI", wifiConnected: true, wifiSignalDbm: -54, storageTotalBytes: 100, storageAvailableBytes: 40, uptimeMillis: 5, androidVersion: "15", lastSyncAt: 1 });
  const st = await ctl.waitFor("DEVICE_STATUS_UPDATE", (p) => p.deviceId === deviceId);
  assert.equal(st.payload.batteryPercent, 82);
  const d = doc(`users/${ALICE}/devices/${deviceId}`);
  assert.equal(d.batteryPercent, 82); assert.equal(d.chargingState, "CHARGING"); assert.equal(d.networkType, "WIFI");
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}/status/current`).batteryPercent, 82);

  agent.send("NOTIFICATION_SYNC", { notificationId: "n1", deviceId, packageName: "com.x", appName: "X", title: "Hi", content: "secret", isSensitiveRedacted: true, postedAt: 5 });
  await ctl.waitFor("NOTIFICATION_SYNC", (p) => p.notificationId === "n1");
  const n = doc(`users/${ALICE}/devices/${deviceId}/notifications/n1`);
  assert.equal(n.content ?? null, null, "konten harus dibuang saat redacted");
  assert.equal(n.isSensitiveRedacted, true);

  agent.send("LOCATION_UPDATE", { locationId: "loc_1", deviceId, latitude: -5.35, longitude: 104.97, accuracyMeters: 12.5, provider: "FUSED", recordedAt: 9 });
  await ctl.waitFor("LOCATION_UPDATE", (p) => p.locationId === "loc_1");
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}/locations/loc_1`).latitude, -5.35);
  agent.send("LOCATION_UPDATE", { locationId: "bad", deviceId, latitude: 999, longitude: 0 });
  await agent.waitFor("ERROR", (p) => p.code === "BAD_LOCATION");

  // signaling WebRTC dua arah
  const sessionId = uuid();
  ctl.send("RTC_SESSION_REQUEST", { sessionId, deviceId, sessionType: "SCREEN", qualityProfile: "AUTO" });
  await agent.waitFor("RTC_SESSION_REQUEST", (p) => p.sessionId === sessionId);
  agent.send("RTC_SESSION_READY", { sessionId, deviceId, accepted: true });
  await ctl.waitFor("RTC_SESSION_READY", (p) => p.sessionId === sessionId);
  agent.send("RTC_OFFER", { sessionId, deviceId, type: "OFFER", sdp: "v=0..." });
  await ctl.waitFor("RTC_OFFER", (p) => p.sdp === "v=0...");
  ctl.send("RTC_ANSWER", { sessionId, deviceId, type: "ANSWER", sdp: "v=0 answer" });
  await agent.waitFor("RTC_ANSWER", (p) => p.sdp === "v=0 answer");
  ctl.send("RTC_ICE_CANDIDATE", { sessionId, deviceId, sdpMid: "0", sdpMLineIndex: 0, candidate: "cand" });
  await agent.waitFor("RTC_ICE_CANDIDATE", (p) => p.candidate === "cand");
  // controller tak boleh sinyal ke device milik user lain / tak dikenal
  ctl.send("RTC_OFFER", { sessionId, deviceId: uuid(), type: "OFFER", sdp: "x" });
  await ctl.waitFor("ERROR", (p) => p.code === "DEVICE_NOT_FOUND");

  // agent putus -> RTC_SESSION_END + DEVICE_OFFLINE
  agent.ws.close(1000, "bye");
  await ctl.waitFor("RTC_SESSION_END", (p) => p.sessionId === sessionId && p.reason === "NETWORK_LOST");
  await ctl.waitFor("DEVICE_OFFLINE", (p) => p.deviceId === deviceId);
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}`).online, false);
  ctl.ws.close(1000, "bye");
});

await test("agent offline: command diantre + FCM wake-up, dikirim saat agent connect; cancel; kapabilitas", async () => {
  fcmSent.length = 0;
  const commandId = uuid(); const now = Date.now();
  let r = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId, targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "SYNC_NOTIFICATIONS", expiresAt: now + 60000 });
  assert.equal(r.status, 202);
  assert.equal(r.data.status, "DELIVERED");
  assert.ok(fcmSent.some((m) => m.token === "agent-fcm" && m.data.type === "WAKE_FOR_COMMAND" && m.data.commandId === commandId));

  const cancelId = uuid();
  r = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId: cancelId, targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "SYNC_STATUS", expiresAt: now + 60000 });
  r = await api("POST", `/v1/devices/${deviceId}/commands/${cancelId}/cancel`, tA());
  assert.equal(r.status, 200); assert.equal(r.data.status, "CANCELLED");
  r = await api("POST", `/v1/devices/${deviceId}/commands/${cancelId}/cancel`, tA());
  assert.equal(r.data.status, "CANCELLED");

  // kapabilitas tak dideklarasikan (MICROPHONE tidak ada di profile)
  r = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId: uuid(), targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "START_MICROPHONE_STREAM", expiresAt: now + 60000 });
  assert.equal(r.status, 422);
  // validasi
  r = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId: uuid(), targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "FORMAT_DISK", expiresAt: now + 60000 });
  assert.equal(r.status, 400);
  r = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId: uuid(), targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "SYNC_STATUS", expiresAt: now - 1 });
  assert.equal(r.status, 400);
  r = await api("POST", `/v1/devices/${deviceId}/commands`, tB(), { commandId: uuid(), targetDeviceId: deviceId, issuedByUid: BOB, commandType: "SYNC_STATUS", expiresAt: now + 60000 });
  assert.equal(r.status, 404, "user lain tak boleh memerintah device ini");

  const agent = await Sock.open(tA());
  agent.send("AUTH_HELLO", { deviceId });
  const got = await agent.waitFor("COMMAND_DISPATCH", (p) => p.commandId === commandId);
  assert.equal(got.payload.commandType, "SYNC_NOTIFICATIONS");
  assert.ok(!agent.frames.some((f) => f.eventType === "COMMAND_DISPATCH" && f.payload.commandId === cancelId), "command yang dibatalkan tak boleh terkirim");
  agent.ws.close(1000, "bye");
});

await test("hello wajib; agent device milik orang lain ditolak", async () => {
  const s = await Sock.open(tA());
  s.send("COMMAND_DISPATCH", {});
  assert.equal(await s.waitClose(), 4401);
  const bobAgent = await Sock.open(tB());
  bobAgent.send("AUTH_HELLO", { deviceId });
  assert.equal(await bobAgent.waitClose(), 4403);
});

await test("revoke: agent diberi tahu & diputus, command berikutnya ditolak", async () => {
  const agent = await Sock.open(tA());
  agent.send("AUTH_HELLO", { deviceId });
  await agent.waitFor("AUTH_ACK");
  fcmSent.length = 0;
  const r = await api("DELETE", `/v1/devices/${deviceId}`, tA());
  assert.equal(r.status, 204);
  const f = await agent.waitFor("COMMAND_DISPATCH", (p) => p.commandType === "REVOKE_DEVICE");
  assert.ok(f);
  assert.equal(await agent.waitClose(), 4403);
  assert.equal(doc(`users/${ALICE}/devices/${deviceId}`).authorizationState, "REVOKED");
  assert.ok(fcmSent.some((m) => m.data.type === "DEVICE_REVOKED"));
  const now = Date.now();
  const c = await api("POST", `/v1/devices/${deviceId}/commands`, tA(), { commandId: uuid(), targetDeviceId: deviceId, issuedByUid: ALICE, commandType: "SYNC_STATUS", expiresAt: now + 60000 });
  assert.equal(c.status, 403);
  const late = await Sock.open(tA());
  late.send("AUTH_HELLO", { deviceId });
  assert.equal(await late.waitClose(), 4403);
  assert.equal((await api("GET", "/v1/devices", tA())).data.length, 1);
});

await test("ice-servers", async () => {
  const r = await api("GET", "/v1/webrtc/ice-servers", tA());
  assert.equal(r.status, 200);
  assert.ok(r.data.iceServers[0].urls.includes("stun:stun.l.google.com:19302"));
  assert.ok(r.data.iceServers.some((s) => s.username === "u" && s.credential === "c"));
  assert.equal(r.data.ttlSeconds, 3600);
});

await test("token akses Google di-cache", async () => {
  assert.ok(tokenCalls <= 2, `token exchange dipanggil ${tokenCalls}x`);
});

await mf.dispose();
console.log(`\n${passed} passed${process.exitCode ? ", with failures" : ""}`);
