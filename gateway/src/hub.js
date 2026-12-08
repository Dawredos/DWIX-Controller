import { DurableObject } from "cloudflare:workers";
import { Firestore, sendFcm } from "./google.js";
import { HttpError, ID_REGEX, PROTOCOL_VERSION, SAFE_DOC_ID, isObject, protocolMajorOk, sha256Hex } from "./util.js";

const COMMAND_TYPES = new Set([
  "SYNC_STATUS",
  "REQUEST_LOCATION",
  "SYNC_NOTIFICATIONS",
  "START_SCREEN_SHARE",
  "START_CAMERA_STREAM",
  "SWITCH_CAMERA_LENS",
  "START_MICROPHONE_STREAM",
  "TERMINATE_SESSION",
  "REVOKE_DEVICE",
]);
const REQUIRED_CAPABILITY = {
  REQUEST_LOCATION: "LOCATION",
  SYNC_NOTIFICATIONS: "NOTIFICATIONS",
  START_SCREEN_SHARE: "SCREEN_MIRROR",
  START_CAMERA_STREAM: "CAMERA",
  SWITCH_CAMERA_LENS: "CAMERA",
  START_MICROPHONE_STREAM: "MICROPHONE",
};
const RANK = { PENDING: 0, DELIVERED: 1, ACCEPTED: 2, EXECUTING: 3, COMPLETED: 4, FAILED: 4, CANCELLED: 4, EXPIRED: 4 };
const TERMINAL = new Set(["COMPLETED", "FAILED", "CANCELLED", "EXPIRED"]);
const AGENT_STATUSES = new Set(["ACCEPTED", "EXECUTING", "COMPLETED", "FAILED"]);
const CONTROLLER_TO_AGENT = new Set([
  "RTC_SESSION_REQUEST",
  "RTC_OFFER",
  "RTC_ANSWER",
  "RTC_ICE_CANDIDATE",
  "RTC_QUALITY_UPDATE",
  "RTC_SESSION_END",
]);
const AGENT_TO_CONTROLLER = new Set([
  "RTC_SESSION_READY",
  "RTC_SESSION_REJECTED",
  "RTC_OFFER",
  "RTC_ANSWER",
  "RTC_ICE_CANDIDATE",
  "RTC_QUALITY_UPDATE",
  "RTC_STATS_REPORT",
  "RTC_SESSION_END",
]);
const MAX_COMMAND_TTL_MS = 10 * 60 * 1000;
const MAX_FRAME_CHARS = 256 * 1024;
const MAX_QUEUE = 50;
const HELLO_TIMEOUT_MS = 15_000;
const DEVICE_CACHE_MS = 15_000;

const num = (v, d = null) => (typeof v === "number" && Number.isFinite(v) ? v : d);
const str = (v, max = 512) => (typeof v === "string" ? v.slice(0, max) : null);

export class Hub extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.env = env;
    this.fs = new Firestore(env);
    this.deviceCache = new Map(); // `${uid}/${deviceId}` -> { doc, at }
    this.rtcSessions = new Map(); // sessionId -> deviceId
    this.failures = new Map(); // key -> { count, resetAt }
  }

  // ------------------------------------------------------------------ WebSocket entry
  async fetch(request) {
    if (request.headers.get("upgrade") !== "websocket") return new Response("Expected WebSocket", { status: 426 });
    const uid = request.headers.get("x-dwix-uid");
    if (!uid) return new Response("Missing uid", { status: 400 });
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ uid, role: null, deviceId: null, connectedAt: Date.now() });
    const alarm = await this.ctx.storage.getAlarm();
    if (alarm === null) await this.ctx.storage.setAlarm(Date.now() + HELLO_TIMEOUT_MS);
    return new Response(null, { status: 101, webSocket: client });
  }

  async alarm() {
    const now = Date.now();
    let waiting = false;
    for (const ws of this.ctx.getWebSockets()) {
      const att = ws.deserializeAttachment();
      if (att && !att.role) {
        if (now - att.connectedAt >= HELLO_TIMEOUT_MS) {
          try { ws.close(4401, "AUTH_HELLO timeout"); } catch {}
        } else {
          waiting = true;
        }
      }
    }
    if (waiting) await this.ctx.storage.setAlarm(now + HELLO_TIMEOUT_MS);
  }

  async webSocketMessage(ws, message) {
    const att = ws.deserializeAttachment();
    if (!att) return;
    try {
      if (typeof message !== "string") return this.sendError(ws, "BAD_FRAME", "Binary frames are not supported");
      if (message.length > MAX_FRAME_CHARS) {
        ws.close(1009, "Frame too large");
        return;
      }
      let frame;
      try {
        frame = JSON.parse(message);
      } catch {
        return this.sendError(ws, "BAD_FRAME", "Invalid JSON");
      }
      if (!isObject(frame)) return this.sendError(ws, "BAD_FRAME", "Invalid frame");
      const type = String(frame.eventType || "");
      let payloadJson = "{}";
      if (typeof frame.payloadJson === "string") payloadJson = frame.payloadJson;
      else if (frame.payload !== undefined) payloadJson = JSON.stringify(frame.payload);

      if (type === "PING") return this.send(ws, "PONG", "{}");
      if (type === "AUTH_HELLO") return await this.onHello(ws, att, payloadJson);
      if (!att.role) {
        ws.close(4401, "AUTH_HELLO required");
        return;
      }
      let payload;
      try {
        payload = JSON.parse(payloadJson);
      } catch {
        return this.sendError(ws, "BAD_FRAME", "payloadJson is not valid JSON");
      }
      if (!isObject(payload)) return this.sendError(ws, "BAD_FRAME", "payload must be an object");
      if (att.role === "controller") await this.fromController(ws, att, type, payload, payloadJson);
      else await this.fromAgent(ws, att, type, payload);
    } catch (e) {
      if (e instanceof HttpError) this.sendError(ws, e.code, e.message);
      else {
        console.error("ws handler error", e && e.stack ? e.stack : e);
        this.sendError(ws, "INTERNAL", "Internal error");
      }
    }
  }

  async webSocketClose(ws) {
    await this.onSocketGone(ws);
  }

  async webSocketError(ws) {
    await this.onSocketGone(ws);
  }

  async onSocketGone(ws) {
    const att = ws.deserializeAttachment();
    try { ws.close(1000, "bye"); } catch {}
    if (!att || att.role !== "agent" || !att.deviceId) return;
    if (this.agentSockets(att.deviceId, ws).length > 0) return; // masih ada koneksi agent lain
    const now = Date.now();
    for (const [sid, did] of this.rtcSessions) {
      if (did === att.deviceId) {
        this.rtcSessions.delete(sid);
        this.toControllers("RTC_SESSION_END", JSON.stringify({ sessionId: sid, deviceId: att.deviceId, reason: "NETWORK_LOST" }));
      }
    }
    try {
      await this.fs.set(this.fs.path("users", att.uid, "devices", att.deviceId), { online: false, lastSyncAt: now });
    } catch (e) {
      console.warn("offline write failed", e && e.message);
    }
    this.toControllers("DEVICE_OFFLINE", JSON.stringify({ deviceId: att.deviceId, online: false, at: now }));
  }

  // ------------------------------------------------------------------ helpers
  send(ws, eventType, payloadJson) {
    const frame = {
      protocolVersion: PROTOCOL_VERSION,
      eventType,
      messageId: crypto.randomUUID(),
      timestamp: Date.now(),
      payloadJson: typeof payloadJson === "string" ? payloadJson : JSON.stringify(payloadJson),
    };
    try {
      ws.send(JSON.stringify(frame));
      return true;
    } catch {
      return false;
    }
  }

  sendError(ws, code, message) {
    this.send(ws, "ERROR", { code, message });
  }

  sockets(role, exclude) {
    return this.ctx.getWebSockets().filter((w) => {
      if (w === exclude || w.readyState !== 1) return false;
      const a = w.deserializeAttachment();
      return a && a.role === role;
    });
  }

  agentSockets(deviceId, exclude) {
    return this.sockets("agent", exclude).filter((w) => w.deserializeAttachment().deviceId === deviceId);
  }

  toControllers(eventType, payloadJson) {
    for (const w of this.sockets("controller")) this.send(w, eventType, payloadJson);
  }

  async getDevice(uid, deviceId, fresh = false) {
    const key = `${uid}/${deviceId}`;
    const hit = this.deviceCache.get(key);
    if (!fresh && hit && Date.now() - hit.at < DEVICE_CACHE_MS) return hit.doc;
    const doc = await this.fs.get(this.fs.path("users", uid, "devices", deviceId));
    this.deviceCache.set(key, { doc, at: Date.now() });
    return doc;
  }

  async requireAuthorizedDevice(uid, deviceId, fresh = false) {
    if (typeof deviceId !== "string" || !ID_REGEX.test(deviceId)) throw new HttpError(400, "BAD_REQUEST", "Invalid deviceId");
    const doc = await this.getDevice(uid, deviceId, fresh);
    if (!doc || doc.ownerUid !== uid) throw new HttpError(404, "DEVICE_NOT_FOUND", "Device not found");
    if (doc.authorizationState !== "AUTHORIZED") throw new HttpError(403, "DEVICE_NOT_AUTHORIZED", "Device is not authorized");
    return doc;
  }

  // ------------------------------------------------------------------ hello
  async onHello(ws, att, payloadJson) {
    let payload = {};
    try { payload = JSON.parse(payloadJson) || {}; } catch {}
    if (att.role) return this.send(ws, "AUTH_ACK", { role: att.role, uid: att.uid, deviceId: att.deviceId, serverTime: Date.now(), protocolVersion: PROTOCOL_VERSION });
    if (payload.protocolVersion && !protocolMajorOk(payload.protocolVersion)) {
      this.sendError(ws, "PROTOCOL_UNSUPPORTED", "Protocol major version 1 is required");
      ws.close(4400, "protocol");
      return;
    }
    if (typeof payload.deviceId === "string" && payload.deviceId) {
      let device;
      try {
        device = await this.requireAuthorizedDevice(att.uid, payload.deviceId, true);
      } catch (e) {
        this.sendError(ws, e.code || "FORBIDDEN", e.message || "Forbidden");
        ws.close(4403, "device not authorized");
        return;
      }
      for (const old of this.agentSockets(payload.deviceId, ws)) {
        try { old.close(4000, "replaced by newer connection"); } catch {}
      }
      const next = { ...att, role: "agent", deviceId: payload.deviceId };
      ws.serializeAttachment(next);
      this.send(ws, "AUTH_ACK", { role: "agent", uid: att.uid, deviceId: payload.deviceId, serverTime: Date.now(), protocolVersion: PROTOCOL_VERSION });
      const now = Date.now();
      await this.fs.set(this.fs.path("users", att.uid, "devices", payload.deviceId), { online: true, lastOnlineAt: now, lastSyncAt: now });
      this.toControllers("DEVICE_ONLINE", JSON.stringify({ deviceId: payload.deviceId, online: true, at: now }));
      await this.flushPending(ws, att.uid, payload.deviceId, device);
      return;
    }
    ws.serializeAttachment({ ...att, role: "controller" });
    this.send(ws, "AUTH_ACK", { role: "controller", uid: att.uid, serverTime: Date.now(), protocolVersion: PROTOCOL_VERSION });
  }

  // ------------------------------------------------------------------ controller frames
  async fromController(ws, att, type, payload, payloadJson) {
    if (type === "COMMAND_DISPATCH") {
      try {
        await this.submitCommand(att.uid, payload);
      } catch (e) {
        if (!(e instanceof HttpError)) throw e;
        this.send(ws, "COMMAND_STATUS_UPDATE", {
          protocolVersion: PROTOCOL_VERSION,
          commandId: str(payload.commandId, 64) || "unknown",
          deviceId: str(payload.targetDeviceId, 64) || "unknown",
          status: "FAILED",
          updatedAt: Date.now(),
          error: { code: e.code, message: e.message, recoverable: false },
        });
      }
      return;
    }
    if (CONTROLLER_TO_AGENT.has(type)) {
      const deviceId = payload.deviceId;
      await this.requireAuthorizedDevice(att.uid, deviceId);
      const agents = this.agentSockets(deviceId);
      if (type === "RTC_SESSION_REQUEST" && typeof payload.sessionId === "string") this.rtcSessions.set(payload.sessionId, deviceId);
      if (type === "RTC_SESSION_END" && typeof payload.sessionId === "string") this.rtcSessions.delete(payload.sessionId);
      if (!agents.length) {
        if (type === "RTC_SESSION_REQUEST") {
          this.rtcSessions.delete(payload.sessionId);
          this.send(ws, "RTC_SESSION_REJECTED", { sessionId: payload.sessionId, deviceId, accepted: false, reason: "AGENT_OFFLINE" });
        } else {
          this.sendError(ws, "AGENT_OFFLINE", "Device agent is not connected");
        }
        return;
      }
      for (const a of agents) this.send(a, type, payloadJson);
      return;
    }
    this.sendError(ws, "UNSUPPORTED_EVENT", `Event ${type} is not accepted from controllers`);
  }

  // ------------------------------------------------------------------ agent frames
  async fromAgent(ws, att, type, payload) {
    if (payload.deviceId !== undefined && payload.deviceId !== att.deviceId) {
      return this.sendError(ws, "DEVICE_MISMATCH", "deviceId does not match the authenticated agent");
    }
    // Pastikan device belum di-revoke selama koneksi hidup.
    const device = await this.requireAuthorizedDevice(att.uid, att.deviceId).catch(() => null);
    if (!device) {
      ws.close(4403, "device revoked");
      return;
    }
    const base = this.fs.path("users", att.uid, "devices", att.deviceId);
    const now = Date.now();
    switch (type) {
      case "DEVICE_STATUS_UPDATE": {
        const charging = payload.isCharging === true;
        const snapshot = {
          protocolVersion: PROTOCOL_VERSION,
          deviceId: att.deviceId,
          online: payload.online !== false,
          monitoringMode: str(payload.monitoringMode, 32) || "BALANCED",
          batteryPercent: num(payload.batteryPercent),
          isCharging: charging,
          chargingState: charging ? "CHARGING" : "DISCHARGING",
          chargingSource: str(payload.chargingSource, 32),
          networkType: str(payload.networkType, 32) || "UNKNOWN",
          wifiConnected: payload.wifiConnected === true,
          wifiSsidHash: str(payload.wifiSsidHash, 64),
          wifiSignalDbm: num(payload.wifiSignalDbm),
          storageTotalBytes: num(payload.storageTotalBytes),
          storageAvailableBytes: num(payload.storageAvailableBytes),
          uptimeMillis: num(payload.uptimeMillis),
          androidVersion: str(payload.androidVersion, 16) || device.androidVersion,
          lastSyncAt: now,
        };
        const deviceFields = { ...snapshot, lastOnlineAt: now };
        delete deviceFields.protocolVersion;
        delete deviceFields.deviceId;
        delete deviceFields.isCharging;
        await Promise.all([
          this.fs.set(base, stripNull(deviceFields)),
          this.fs.set(`${base}/status/current`, stripNull(snapshot)),
        ]);
        this.toControllers("DEVICE_STATUS_UPDATE", JSON.stringify(stripNull(snapshot)));
        return;
      }
      case "COMMAND_STATUS_UPDATE":
        return this.onAgentCommandStatus(ws, att, payload);
      case "NOTIFICATION_SYNC": {
        const nid = typeof payload.notificationId === "string" && SAFE_DOC_ID.test(payload.notificationId) && payload.notificationId !== "." && payload.notificationId !== ".."
          ? payload.notificationId
          : await sha256Hex(String(payload.notificationId ?? crypto.randomUUID()));
        const redacted = payload.isSensitiveRedacted === true;
        const doc = {
          protocolVersion: PROTOCOL_VERSION,
          notificationId: nid,
          deviceId: att.deviceId,
          packageName: str(payload.packageName, 256) || "",
          appName: str(payload.appName, 128) || "",
          title: str(payload.title, 512),
          content: redacted ? null : str(payload.content, 4096),
          category: str(payload.category, 64),
          postedAt: num(payload.postedAt, now),
          isOngoing: payload.isOngoing === true,
          isSensitiveRedacted: redacted,
        };
        await this.fs.set(`${base}/notifications/${encodeURIComponent(nid)}`, doc); // isRead sengaja tidak ditimpa
        this.toControllers("NOTIFICATION_SYNC", JSON.stringify({ ...doc, isRead: false }));
        return;
      }
      case "LOCATION_UPDATE": {
        const lat = num(payload.latitude);
        const lng = num(payload.longitude);
        if (lat === null || lng === null || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
          return this.sendError(ws, "BAD_LOCATION", "Invalid coordinates");
        }
        const lid = typeof payload.locationId === "string" && SAFE_DOC_ID.test(payload.locationId) ? payload.locationId : crypto.randomUUID();
        const doc = {
          protocolVersion: PROTOCOL_VERSION,
          locationId: lid,
          deviceId: att.deviceId,
          latitude: lat,
          longitude: lng,
          accuracyMeters: num(payload.accuracyMeters, 0),
          altitudeMeters: num(payload.altitudeMeters),
          speedMetersPerSec: num(payload.speedMetersPerSec),
          bearingDegrees: num(payload.bearingDegrees),
          provider: str(payload.provider, 32) || "FUSED",
          recordedAt: num(payload.recordedAt, now),
        };
        await this.fs.set(`${base}/locations/${encodeURIComponent(lid)}`, stripNull(doc));
        this.toControllers("LOCATION_UPDATE", JSON.stringify(stripNull(doc)));
        return;
      }
      default:
        if (AGENT_TO_CONTROLLER.has(type)) {
          const forwarded = { ...payload, deviceId: att.deviceId };
          if (type === "RTC_SESSION_END" && typeof payload.sessionId === "string") this.rtcSessions.delete(payload.sessionId);
          if (type === "RTC_SESSION_REJECTED" && typeof payload.sessionId === "string") this.rtcSessions.delete(payload.sessionId);
          this.toControllers(type, JSON.stringify(forwarded));
          return;
        }
        this.sendError(ws, "UNSUPPORTED_EVENT", `Event ${type} is not accepted from agents`);
    }
  }

  async onAgentCommandStatus(ws, att, payload) {
    const cid = payload.commandId;
    if (typeof cid !== "string" || !ID_REGEX.test(cid)) return this.sendError(ws, "BAD_COMMAND", "Invalid commandId");
    if (!AGENT_STATUSES.has(payload.status)) return this.sendError(ws, "BAD_STATUS", "Agents may only report ACCEPTED, EXECUTING, COMPLETED or FAILED");
    const path = this.fs.path("users", att.uid, "devices", att.deviceId, "commands", cid);
    const cmd = await this.fs.get(path);
    if (!cmd) return this.sendError(ws, "UNKNOWN_COMMAND", "Unknown command for this device");
    if (TERMINAL.has(cmd.status)) return this.sendError(ws, "COMMAND_TERMINAL", `Command already ${cmd.status}`);
    const now = Date.now();
    if (now > cmd.expiresAt) {
      await this.applyStatus(att.uid, att.deviceId, cid, { status: "EXPIRED" });
      this.send(ws, "COMMAND_STATUS_UPDATE", { commandId: cid, deviceId: att.deviceId, status: "EXPIRED", updatedAt: now });
      return;
    }
    if (RANK[payload.status] <= RANK[cmd.status]) return; // duplikat / mundur: abaikan
    const patch = { status: payload.status };
    if (isObject(payload.result)) {
      patch.responseSummary = str(payload.result.summary, 1024);
      patch.resultReferenceId = str(payload.result.referenceId, 256);
    }
    if (payload.status === "FAILED") {
      const err = isObject(payload.error) ? payload.error : {};
      patch.errorCode = str(err.code, 64) || "AGENT_ERROR";
      patch.errorMessage = str(err.message, 1024) || "Agent reported failure";
    }
    await this.applyStatus(att.uid, att.deviceId, cid, patch);
    if (TERMINAL.has(payload.status) || payload.status === "ACCEPTED") await this.dequeue(att.deviceId, cid);
  }

  // ------------------------------------------------------------------ commands
  envelopeOf(doc) {
    return {
      protocolVersion: PROTOCOL_VERSION,
      commandId: doc.commandId,
      deviceId: doc.targetDeviceId,
      status: doc.status,
      updatedAt: doc.updatedAt,
      result: doc.responseSummary || doc.resultReferenceId ? { summary: doc.responseSummary ?? undefined, referenceId: doc.resultReferenceId ?? undefined } : undefined,
      error: doc.errorCode ? { code: doc.errorCode, message: doc.errorMessage || "", recoverable: false } : undefined,
    };
  }

  async applyStatus(uid, deviceId, commandId, patch) {
    const path = this.fs.path("users", uid, "devices", deviceId, "commands", commandId);
    const updatedAt = Date.now();
    await this.fs.set(path, stripNull({ ...patch, updatedAt }));
    const doc = await this.fs.get(path);
    const env = this.envelopeOf(doc);
    this.toControllers("COMMAND_STATUS_UPDATE", JSON.stringify(env));
    return env;
  }

  async submitCommand(uid, body) {
    if (!isObject(body)) throw new HttpError(400, "BAD_REQUEST", "Invalid command");
    if (body.protocolVersion !== undefined && !protocolMajorOk(body.protocolVersion)) throw new HttpError(400, "PROTOCOL_UNSUPPORTED", "Protocol major version 1 is required");
    const { commandId, targetDeviceId, commandType } = body;
    if (typeof commandId !== "string" || !ID_REGEX.test(commandId)) throw new HttpError(400, "BAD_REQUEST", "Invalid commandId");
    if (typeof commandType !== "string" || !COMMAND_TYPES.has(commandType)) throw new HttpError(400, "BAD_REQUEST", "Unknown commandType");
    if (body.issuedByUid !== undefined && body.issuedByUid !== uid) throw new HttpError(403, "FORBIDDEN", "issuedByUid does not match the authenticated user");
    const now = Date.now();
    const expiresAt = num(body.expiresAt);
    if (expiresAt === null || expiresAt <= now) throw new HttpError(400, "COMMAND_EXPIRED", "expiresAt must be in the future");
    if (expiresAt - now > MAX_COMMAND_TTL_MS) throw new HttpError(400, "BAD_REQUEST", "Command TTL is limited to 10 minutes");
    const params = {};
    if (body.params !== undefined) {
      if (!isObject(body.params) || Object.keys(body.params).length > 20) throw new HttpError(400, "BAD_REQUEST", "Invalid params");
      for (const [k, v] of Object.entries(body.params)) {
        if (typeof v !== "string" || v.length > 256 || k.length > 64) throw new HttpError(400, "BAD_REQUEST", "params must be string:string (<=256 chars)");
        params[k] = v;
      }
    }
    const device = await this.requireAuthorizedDevice(uid, targetDeviceId, true);
    const need = REQUIRED_CAPABILITY[commandType];
    if (need && Array.isArray(device.capabilities) && device.capabilities.length && !device.capabilities.includes(need)) {
      throw new HttpError(422, "CAPABILITY_NOT_DECLARED", `Device does not declare the ${need} capability`);
    }
    const path = this.fs.path("users", uid, "devices", targetDeviceId, "commands", commandId);
    const existing = await this.fs.get(path); // idempotensi
    if (existing) return this.envelopeOf(existing);

    await this.fs.set(path, {
      commandId,
      targetDeviceId,
      commandType,
      issuedByUid: uid,
      idempotencyKey: str(body.idempotencyKey, 64) || commandId,
      params,
      status: "PENDING",
      createdAt: now,
      updatedAt: now,
      expiresAt,
    });

    const forwarded = JSON.stringify({
      protocolVersion: PROTOCOL_VERSION,
      commandId,
      targetDeviceId,
      issuedByUid: uid,
      commandType,
      params,
      createdAt: now,
      expiresAt,
      idempotencyKey: str(body.idempotencyKey, 64) || commandId,
    });

    if (commandType === "REVOKE_DEVICE") {
      await this.revokeDevice(uid, targetDeviceId, commandId);
      return this.applyStatus(uid, targetDeviceId, commandId, { status: "DELIVERED" });
    }

    let status = "PENDING";
    const agents = this.agentSockets(targetDeviceId);
    if (agents.length) {
      for (const a of agents) this.send(a, "COMMAND_DISPATCH", forwarded);
      status = "DELIVERED";
    } else {
      await this.enqueue(targetDeviceId, JSON.parse(forwarded));
      if (device.fcmToken) {
        const ok = await sendFcm(this.env, device.fcmToken, { type: "WAKE_FOR_COMMAND", commandId, targetDeviceId });
        if (ok) status = "DELIVERED";
      }
    }
    if (status === "PENDING") {
      const doc = await this.fs.get(path);
      const env = this.envelopeOf(doc);
      this.toControllers("COMMAND_STATUS_UPDATE", JSON.stringify(env));
      return env;
    }
    return this.applyStatus(uid, targetDeviceId, commandId, { status });
  }

  async cancelCommand(uid, deviceId, commandId) {
    await this.requireAuthorizedDevice(uid, deviceId);
    if (typeof commandId !== "string" || !ID_REGEX.test(commandId)) throw new HttpError(400, "BAD_REQUEST", "Invalid commandId");
    const path = this.fs.path("users", uid, "devices", deviceId, "commands", commandId);
    const cmd = await this.fs.get(path);
    if (!cmd) throw new HttpError(404, "COMMAND_NOT_FOUND", "Command not found");
    if (TERMINAL.has(cmd.status)) return this.envelopeOf(cmd);
    await this.dequeue(deviceId, commandId);
    const env = await this.applyStatus(uid, deviceId, commandId, { status: "CANCELLED" });
    for (const a of this.agentSockets(deviceId)) this.send(a, "COMMAND_STATUS_UPDATE", JSON.stringify(env));
    return env;
  }

  async revokeDevice(uid, deviceId, viaCommandId) {
    const path = this.fs.path("users", uid, "devices", deviceId);
    const doc = await this.fs.get(path);
    if (!doc || doc.ownerUid !== uid) throw new HttpError(404, "DEVICE_NOT_FOUND", "Device not found");
    if (doc.authorizationState === "REVOKED") return;
    const now = Date.now();
    await this.fs.set(path, { authorizationState: "REVOKED", online: false, revokedAt: now });
    this.deviceCache.delete(`${uid}/${deviceId}`);
    const revokeCmd = JSON.stringify({
      protocolVersion: PROTOCOL_VERSION,
      commandId: viaCommandId || crypto.randomUUID(),
      targetDeviceId: deviceId,
      issuedByUid: uid,
      commandType: "REVOKE_DEVICE",
      params: {},
      createdAt: now,
      expiresAt: now + 60_000,
      idempotencyKey: viaCommandId || crypto.randomUUID(),
    });
    for (const a of this.agentSockets(deviceId)) {
      this.send(a, "COMMAND_DISPATCH", revokeCmd);
      try { a.close(4403, "device revoked"); } catch {}
    }
    await sendFcm(this.env, doc.fcmToken, { type: "DEVICE_REVOKED", deviceId });
    // Batalkan perintah yang masih menunggu.
    const queue = (await this.ctx.storage.get(`q:${deviceId}`)) || [];
    await this.ctx.storage.delete(`q:${deviceId}`);
    for (const q of queue) {
      try { await this.applyStatus(uid, deviceId, q.commandId, { status: "CANCELLED" }); } catch {}
    }
    this.toControllers("DEVICE_OFFLINE", JSON.stringify({ deviceId, online: false, at: now }));
  }

  async enqueue(deviceId, envelope) {
    const key = `q:${deviceId}`;
    const q = (await this.ctx.storage.get(key)) || [];
    q.push(envelope);
    while (q.length > MAX_QUEUE) q.shift();
    await this.ctx.storage.put(key, q);
  }

  async dequeue(deviceId, commandId) {
    const key = `q:${deviceId}`;
    const q = await this.ctx.storage.get(key);
    if (!q) return;
    const next = q.filter((e) => e.commandId !== commandId);
    if (next.length) await this.ctx.storage.put(key, next);
    else await this.ctx.storage.delete(key);
  }

  async flushPending(ws, uid, deviceId) {
    const key = `q:${deviceId}`;
    const q = (await this.ctx.storage.get(key)) || [];
    if (!q.length) return;
    await this.ctx.storage.delete(key);
    const now = Date.now();
    for (const env of q) {
      if (env.expiresAt <= now) {
        await this.applyStatus(uid, deviceId, env.commandId, { status: "EXPIRED" }).catch(() => {});
        continue;
      }
      this.send(ws, "COMMAND_DISPATCH", JSON.stringify(env));
      const path = this.fs.path("users", uid, "devices", deviceId, "commands", env.commandId);
      const cur = await this.fs.get(path).catch(() => null);
      if (cur && cur.status === "PENDING") await this.applyStatus(uid, deviceId, env.commandId, { status: "DELIVERED" }).catch(() => {});
    }
  }

  // ------------------------------------------------------------------ RPC used by the Worker
  // Error kustom tidak selamat melewati RPC Durable Object, jadi dibungkus {ok}/{err}.
  async guard(fn) {
    try {
      return { ok: await fn() };
    } catch (e) {
      if (e instanceof HttpError) return { err: { status: e.status, code: e.code, message: e.message } };
      throw e;
    }
  }
  async rpcSubmitCommand(uid, body) {
    return this.guard(() => this.submitCommand(uid, body));
  }
  async rpcCancelCommand(uid, deviceId, commandId) {
    return this.guard(() => this.cancelCommand(uid, deviceId, commandId));
  }
  async rpcRevokeDevice(uid, deviceId) {
    return this.guard(async () => {
      await this.revokeDevice(uid, deviceId, null);
      return true;
    });
  }
  async rpcInvalidateDevice(uid, deviceId) {
    this.deviceCache.delete(`${uid}/${deviceId}`);
  }

  // Pembatas percobaan salah (pairing). Mengembalikan true jika masih boleh mencoba.
  async rpcFailureAllowed(key, max, windowMs) {
    const f = this.failures.get(key);
    if (!f || f.resetAt <= Date.now()) return true;
    return f.count < max;
  }
  async rpcRecordFailure(key, windowMs) {
    const now = Date.now();
    const f = this.failures.get(key);
    if (!f || f.resetAt <= now) this.failures.set(key, { count: 1, resetAt: now + windowMs });
    else f.count += 1;
  }
}

function stripNull(obj) {
  const out = {};
  for (const [k, v] of Object.entries(obj)) if (v !== null && v !== undefined) out[k] = v;
  return out;
}
